package io.kestra.plugin.cloudproviders.shared;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import io.kestra.core.junit.annotations.KestraTest;
import io.kestra.core.runners.RunContext;
import io.kestra.core.runners.RunContextFactory;
import io.kestra.core.serializers.FileSerde;
import io.kestra.plugin.cloudproviders.shared.ResourceFetchOutput.Status;

import jakarta.inject.Inject;
import reactor.core.publisher.Flux;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@KestraTest
class CloudResourceServiceTest {
    private static final ResourceFilter NO_FILTER = new ResourceFilter(List.of(), List.of(), false, Map.of(), Map.of(), null);

    @Inject
    private RunContextFactory runContextFactory;

    private static CloudResource resource(String id) {
        return CloudResource.builder()
            .provider(CloudProvider.AWS)
            .id(id)
            .type("ec2:instance")
            .name(id)
            .account("123456789012")
            .region("eu-west-1")
            .labels(Map.of("env", "prod"))
            .createdAt(Instant.parse("2026-01-02T03:04:05Z"))
            .properties(Map.of("subnetId", "subnet-1", "securityGroups", List.of("sg-1", "sg-2")))
            .build();
    }

    private static List<CloudResource> read(RunContext runContext, ResourceFetchOutput output) throws IOException {
        try (var input = runContext.storage().getFile(output.getUri())) {
            return FileSerde.readAll(input, CloudResource.class).collectList().block();
        }
    }

    @Test
    void writesEveryRecordWithTheSharedContract() throws Exception {
        var runContext = runContextFactory.of();

        var output = CloudResourceService.write(runContext, NO_FILTER, r -> false, List.of(
            new CloudResourceService.Scope("view-a", Flux.just(resource("arn:1"), resource("arn:2")))
        ));

        assertThat(output.getSize(), is(2L));
        assertThat(output.getComplete(), is(true));
        assertThat(output.getTruncated(), is(false));
        assertThat(output.getSchemaVersion(), is(CloudResourceService.SCHEMA_VERSION));
        assertThat(output.getScopes().getFirst().getStatus(), is(Status.COMPLETE));
        assertThat(read(runContext, output), contains(resource("arn:1"), resource("arn:2")));
    }

    @Test
    void filteredResourceBecomesIdOnlyRowAndDroppedTypeIsNotWritten() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of("ec2:*"), List.of(), false, Map.of(), Map.of(), null);
        var otherType = resource("arn:bucket").toBuilder().type("s3:bucket").build();

        var output = CloudResourceService.write(runContext, filter, r -> r.getId().equals("arn:default"), List.of(
            new CloudResourceService.Scope("view-a", Flux.just(resource("arn:1"), resource("arn:default"), otherType))
        ));

        var rows = read(runContext, output);
        assertThat(rows, hasSize(2));
        var excluded = rows.get(1);
        assertThat(excluded.isExcluded(), is(true));
        assertThat(excluded.getId(), is("arn:default"));
        assertThat(excluded.getType(), is("ec2:instance"));
        assertThat(excluded.getProperties(), is(Map.of()));
        assertThat(excluded.getLabels(), is(Map.of()));
        assertThat(excluded.getCreatedAt(), nullValue());
    }

    @Test
    void maxResultsTruncatesAndStopsReadingTheSource() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of(), List.of(), false, Map.of(), Map.of(), 2);
        var emitted = new AtomicInteger();
        var neverRead = Flux.<CloudResource>defer(() -> {
            throw new AssertionError("The second scope must not be fetched once maxResults is reached.");
        });

        var output = CloudResourceService.write(runContext, filter, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.range(0, 1_000).map(i -> resource("arn:%d".formatted(i))).doOnNext(r -> emitted.incrementAndGet())),
            new CloudResourceService.Scope("b", neverRead)
        ));

        assertThat(emitted.get(), is(2));
        assertThat(output.getSize(), is(2L));
        assertThat(output.getTruncated(), is(true));
        assertThat(output.getComplete(), is(false));
        assertThat(output.getScopes().getFirst().getStatus(), is(Status.PARTIAL));
        assertThat(output.getScopes().get(1).getStatus(), is(Status.PARTIAL));
        assertThat(output.getScopes().get(1).getError(), is("Stopped because maxResults was reached."));
    }

    @Test
    void maxResultsStopsPagingWhenTheRemainingResourcesAreDropped() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of("ec2:instance"), List.of(), false, Map.of(), Map.of(), 2);
        var pagesFetched = new AtomicInteger();
        var bucketPages = Flux.range(0, 9)
            .doOnNext(page -> pagesFetched.incrementAndGet())
            .concatMapIterable(page -> List.of(resource("arn:b%d".formatted(page)).toBuilder().type("s3:bucket").build()), 1);

        var output = CloudResourceService.write(runContext, filter, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.just(resource("arn:1"), resource("arn:2")).concatWith(bucketPages))
        ));

        assertThat(output.getSize(), is(2L));
        assertThat(output.getTruncated(), is(true));
        assertThat(pagesFetched.get(), is(0));
    }

    @Test
    void maxResultsReachedAtTheLastRowIsReportedTruncated() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of(), List.of(), false, Map.of(), Map.of(), 2);

        var output = CloudResourceService.write(runContext, filter, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.just(resource("arn:1"), resource("arn:2"))),
            new CloudResourceService.Scope("b", Flux.just(resource("arn:3")))
        ));

        assertThat(output.getSize(), is(2L));
        assertThat(output.getTruncated(), is(true));
        assertThat(output.getComplete(), is(false));
        assertThat(output.getScopes().get(1).getError(), is("Stopped because maxResults was reached."));
    }

    @Test
    void fewerRowsThanMaxResultsIsNotTruncated() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of(), List.of(), false, Map.of(), Map.of(), 3);

        var output = CloudResourceService.write(runContext, filter, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.just(resource("arn:1"), resource("arn:2")))
        ));

        assertThat(output.getTruncated(), is(false));
        assertThat(output.getComplete(), is(true));
    }

    @Test
    void isDefaultIsNotTestedOnDroppedTypesAndItsErrorFailsOnlyItsScope() throws Exception {
        var runContext = runContextFactory.of();
        var filter = new ResourceFilter(List.of("ec2:instance"), List.of(), false, Map.of(), Map.of(), null);
        var bucket = resource("arn:bucket").toBuilder().type("s3:bucket").build();
        Predicate<CloudResource> isDefault = resource -> {
            if (!resource.getType().equals("ec2:instance") || resource.getId().equals("arn:bad")) {
                throw new IllegalStateException("unexpected resource %s".formatted(resource.getId()));
            }
            return false;
        };

        var output = CloudResourceService.write(runContext, filter, isDefault, List.of(
            new CloudResourceService.Scope("a", Flux.just(resource("arn:1"), bucket, resource("arn:bad"))),
            new CloudResourceService.Scope("b", Flux.just(resource("arn:2")))
        ));

        assertThat(read(runContext, output).stream().map(CloudResource::getId).toList(), contains("arn:1", "arn:2"));
        assertThat(output.getScopes().getFirst().getStatus(), is(Status.PARTIAL));
        assertThat(output.getScopes().getFirst().getError(), is("unexpected resource arn:bad"));
        assertThat(output.getScopes().get(1).getStatus(), is(Status.COMPLETE));
    }

    @Test
    void failingScopeIsReportedAndOthersStillWritten() throws Exception {
        var runContext = runContextFactory.of();

        var output = CloudResourceService.write(runContext, NO_FILTER, r -> false, List.of(
            new CloudResourceService.Scope("broken", Flux.just(resource("arn:1")).concatWith(Flux.error(new IllegalStateException("Throttled.")))),
            new CloudResourceService.Scope("denied", Flux.error(new SecurityException("Access denied."))),
            new CloudResourceService.Scope("ok", Flux.just(resource("arn:2")))
        ));

        assertThat(output.getSize(), is(2L));
        assertThat(output.getComplete(), is(false));
        assertThat(output.getScopes().getFirst().getStatus(), is(Status.PARTIAL));
        assertThat(output.getScopes().getFirst().getError(), is("Throttled."));
        assertThat(output.getScopes().get(1).getStatus(), is(Status.FAILED));
        assertThat(output.getScopes().get(1).getError(), is("Access denied."));
        assertThat(output.getScopes().get(2).getStatus(), is(Status.COMPLETE));
    }

    @Test
    void everyScopeFailingFailsTheTask() {
        var runContext = runContextFactory.of();

        var error = assertThrows(SecurityException.class, () -> CloudResourceService.write(runContext, NO_FILTER, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.error(new SecurityException("Access denied on a."))),
            new CloudResourceService.Scope("b", Flux.error(new IllegalStateException("Access denied on b.")))
        )));

        assertThat(error.getMessage(), is("Access denied on a."));
        assertThat(error.getSuppressed().length, is(1));
    }

    @Test
    void sameErrorInEveryScopeIsThrownWithoutSelfSuppression() {
        var runContext = runContextFactory.of();
        var shared = new IllegalStateException("Client creation failed.");

        var error = assertThrows(IllegalStateException.class, () -> CloudResourceService.write(runContext, NO_FILTER, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.error(shared)),
            new CloudResourceService.Scope("b", Flux.error(shared))
        )));

        assertThat(error, is(shared));
    }

    @Test
    void errorWithoutMessageReportsItsType() throws Exception {
        var runContext = runContextFactory.of();

        var output = CloudResourceService.write(runContext, NO_FILTER, r -> false, List.of(
            new CloudResourceService.Scope("a", Flux.error(new NullPointerException())),
            new CloudResourceService.Scope("b", Flux.just(resource("arn:1")))
        ));

        assertThat(output.getScopes().getFirst().getError(), is("java.lang.NullPointerException"));
    }

    @Test
    void noScopeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> CloudResourceService.write(runContextFactory.of(), NO_FILTER, r -> false, List.of()));
    }
}
