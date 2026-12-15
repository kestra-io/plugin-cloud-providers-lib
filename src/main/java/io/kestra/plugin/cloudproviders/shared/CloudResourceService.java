package io.kestra.plugin.cloudproviders.shared;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import io.kestra.core.models.executions.metrics.Counter;
import io.kestra.core.runners.RunContext;
import io.kestra.core.serializers.FileSerde;

import reactor.core.publisher.Flux;
import reactor.util.function.Tuple2;

public final class CloudResourceService {
    public static final int SCHEMA_VERSION = 1;

    private CloudResourceService() {
    }

    // resources must be lazy, so pages stop being fetched once maxResults is reached, and must signal on the subscribing thread.
    public record Scope(String name, Flux<CloudResource> resources) {
    }

    // Emits the "records" counter, which the consuming task must declare with @Metric.
    public static ResourceFetchOutput write(
        RunContext runContext,
        ResourceFilter filter,
        Predicate<CloudResource> isDefault,
        List<Scope> scopes
    ) throws Exception {
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("At least one scope is required to fetch resources.");
        }

        var states = scopes.stream().map(scope -> new ScopeState(scope.name())).toList();
        var tracked = new ArrayList<Flux<CloudResource>>(scopes.size());
        for (var i = 0; i < scopes.size(); i++) {
            tracked.add(track(runContext, scopes.get(i), states.get(i)));
        }

        var rows = Flux.concat(tracked)
            .<CloudResource>handle((resource, sink) -> {
                switch (filter.decide(resource, isDefault.test(resource))) {
                    case KEEP -> sink.next(resource);
                    case EXCLUDE -> sink.next(resource.toExcluded());
                    case DROP -> {
                    }
                }
            });

        var truncated = new AtomicBoolean(false);
        if (filter.maxResults() != null) {
            var max = filter.maxResults();
            rows = rows.index()
                .takeWhile(indexed -> {
                    if (indexed.getT1() < max) {
                        return true;
                    }
                    truncated.set(true);
                    return false;
                })
                .map(Tuple2::getT2);
        }

        var tempFile = runContext.workingDir().createTempFile(".ion").toFile();
        long size;
        try (var output = new BufferedOutputStream(new FileOutputStream(tempFile), FileSerde.BUFFER_SIZE)) {
            size = FileSerde.writeAll(output, rows).block();
        }

        if (states.stream().allMatch(state -> state.status == ResourceFetchOutput.Status.FAILED)) {
            var first = states.getFirst().error;
            states.stream()
                .skip(1)
                .filter(state -> state.error != first)
                .forEach(state -> first.addSuppressed(state.error));
            throw first;
        }

        if (truncated.get()) {
            states.stream()
                .filter(state -> state.status == ResourceFetchOutput.Status.PARTIAL && state.error == null)
                .forEach(state -> state.stopReason = "Stopped because maxResults was reached.");
        }

        var scopeResults = states.stream().map(ScopeState::toResult).toList();
        var isComplete = !truncated.get() && scopeResults.stream().allMatch(result -> result.getStatus() == ResourceFetchOutput.Status.COMPLETE);

        runContext.metric(Counter.of("records", size));
        runContext.logger().info("Wrote {} resources from {} scopes, complete: {}", size, scopes.size(), isComplete);

        return ResourceFetchOutput.builder()
            .uri(runContext.storage().putFile(tempFile))
            .size(size)
            .truncated(truncated.get())
            .complete(isComplete)
            .schemaVersion(SCHEMA_VERSION)
            .scopes(scopeResults)
            .build();
    }

    private static Flux<CloudResource> track(RunContext runContext, Scope scope, ScopeState state) {
        return scope.resources()
            .doOnNext(resource -> state.fetched++)
            .doOnComplete(() -> state.status = ResourceFetchOutput.Status.COMPLETE)
            .onErrorResume(Exception.class, error -> {
                state.status = state.fetched == 0 ? ResourceFetchOutput.Status.FAILED : ResourceFetchOutput.Status.PARTIAL;
                state.error = error;
                state.stopReason = Objects.requireNonNullElse(error.getMessage(), error.getClass().getName());
                runContext.logger().warn("Scope '{}' failed after {} resources were fetched: {}", scope.name(), state.fetched, state.stopReason);
                return Flux.empty();
            });
    }

    // Scopes signal on the subscribing thread one after another, and block() publishes the last writes, so plain fields are enough.
    private static final class ScopeState {
        private final String name;
        // Stays PARTIAL when maxResults cancels the scope before it completes.
        private ResourceFetchOutput.Status status = ResourceFetchOutput.Status.PARTIAL;
        private long fetched;
        private Exception error;
        private String stopReason;

        private ScopeState(String name) {
            this.name = name;
        }

        private ResourceFetchOutput.ScopeResult toResult() {
            return ResourceFetchOutput.ScopeResult.builder()
                .scope(name)
                .status(status)
                .error(stopReason)
                .build();
        }
    }
}
