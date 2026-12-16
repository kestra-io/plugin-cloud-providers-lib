package io.kestra.plugin.cloudproviders.shared;

import java.net.URI;
import java.util.List;

import io.kestra.core.models.tasks.Output;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

@Builder
@Getter
public class ResourceFetchOutput implements Output {
    @Schema(title = "URI of the Ion file with one record per resource")
    private final URI uri;

    @Schema(
        title = "Number of records written",
        description = """
            Includes the ID-only rows of excluded resources."""
    )
    private final Long size;

    @Schema(title = "Whether `maxResults` stopped the fetch before the end")
    private final Boolean truncated;

    @Schema(
        title = "Whether every scope was fully fetched",
        description = """
            When `false`, a resource missing from the file may still exist: do not treat it as deleted.
            Covers only the types kept by `includeTypes` and `excludeTypes`: resources of other types are never written."""
    )
    private final Boolean complete;

    @Schema(title = "Version of the record format")
    private final Integer schemaVersion;

    @Schema(title = "Result of each fetched scope")
    private final List<ScopeResult> scopes;

    @Builder
    @Getter
    public static class ScopeResult {
        @Schema(
            title = "Scope",
            description = """
                AWS view ARN, GCP project, folder or organization, or Azure subscription ID."""
        )
        private final String scope;

        @Schema(
            title = "Fetch status of the scope",
            description = """
                `COMPLETE`: every resource was read.
                `PARTIAL`: an error or `maxResults` stopped the scope after it started, or `maxResults` was reached before it started.
                `FAILED`: an error happened before any resource was read."""
        )
        private final Status status;

        @Schema(title = "Why the scope was not fully fetched")
        private final String error;
    }

    public enum Status {
        COMPLETE,
        PARTIAL,
        FAILED
    }
}
