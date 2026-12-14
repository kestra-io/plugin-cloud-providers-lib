package io.kestra.plugin.cloudproviders;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import io.kestra.core.models.executions.metrics.Counter;
import io.kestra.core.runners.RunContext;
import io.kestra.core.serializers.FileSerde;

import reactor.core.publisher.Flux;

/**
 * Filters the resources of every scope and writes them as one Ion file in internal storage.
 */
public final class CloudResourceWriter {
    public static final int SCHEMA_VERSION = 1;

    private CloudResourceWriter() {
    }

    /**
     * @param resources must be lazy (for example {@code Flux.defer} or a paginator), so pages stop being fetched once
     *                  {@code maxResults} is reached
     */
    public record Scope(String name, Flux<CloudResource> resources) {
    }

    /**
     * Scopes are fetched one after the other. A scope that fails is reported in the output and the next one is fetched.
     *
     * @param isDefault tells which resources are default or auto-created for this provider
     * @throws Exception the error of the first scope when every scope failed
     */
    public static FetchOutput write(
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
        for (int i = 0; i < scopes.size(); i++) {
            tracked.add(track(runContext, scopes.get(i), states.get(i)));
        }

        Flux<CloudResource> rows = Flux.concat(tracked)
            .handle((resource, sink) -> {
                switch (filter.decide(resource, isDefault.test(resource))) {
                    case KEEP -> sink.next(resource);
                    case EXCLUDE -> sink.next(resource.toExcluded());
                    case DROP -> {
                    }
                }
            });

        var truncated = new AtomicBoolean(false);
        if (filter.maxResults() != null) {
            long max = filter.maxResults();
            rows = rows.index()
                .takeWhile(indexed -> {
                    if (indexed.getT1() < max) {
                        return true;
                    }
                    truncated.set(true);
                    return false;
                })
                .map(indexed -> indexed.getT2());
        }

        var tempFile = runContext.workingDir().createTempFile(".ion").toFile();
        long size;
        try (var output = new BufferedOutputStream(new FileOutputStream(tempFile), FileSerde.BUFFER_SIZE)) {
            size = FileSerde.writeAll(output, rows).block();
        }

        if (states.stream().allMatch(state -> state.status == FetchOutput.Status.FAILED)) {
            var first = states.getFirst().error;
            states.stream().skip(1).forEach(state -> first.addSuppressed(state.error));
            if (first instanceof Exception exception) {
                throw exception;
            }
            throw (Error) first;
        }

        var scopeResults = states.stream().map(ScopeState::toResult).toList();
        boolean isComplete = !truncated.get() && scopeResults.stream().allMatch(result -> result.getStatus() == FetchOutput.Status.COMPLETE);

        runContext.metric(Counter.of("records", size));
        runContext.logger().info("Wrote {} resources from {} scopes, complete: {}", size, scopes.size(), isComplete);

        return FetchOutput.builder()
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
            .doOnComplete(() -> state.status = FetchOutput.Status.COMPLETE)
            .onErrorResume(error -> {
                state.status = state.fetched == 0 ? FetchOutput.Status.FAILED : FetchOutput.Status.PARTIAL;
                state.error = error;
                runContext.logger().warn("Failed to fetch resources of scope '{}' after {} resources: {}", scope.name(), state.fetched, error.getMessage());
                return Flux.empty();
            });
    }

    // Scopes run sequentially on the calling thread, so plain fields are enough.
    private static final class ScopeState {
        private final String name;
        // Stays PARTIAL when maxResults cancels the scope before it completes.
        private FetchOutput.Status status = FetchOutput.Status.PARTIAL;
        private long fetched;
        private Throwable error;

        private ScopeState(String name) {
            this.name = name;
        }

        private FetchOutput.ScopeResult toResult() {
            return FetchOutput.ScopeResult.builder()
                .scope(name)
                .status(status)
                .error(error == null ? null : error.getMessage())
                .build();
        }
    }
}
