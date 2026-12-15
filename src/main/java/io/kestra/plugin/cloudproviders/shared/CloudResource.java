package io.kestra.plugin.cloudproviders.shared;

import java.time.Instant;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

// The Ion contract shared by the AWS, GCP and Azure Fetch tasks: bump CloudResourceService.SCHEMA_VERSION on any change.
@Value
public class CloudResource {
    @Schema(title = "Cloud provider")
    CloudProvider provider;

    @Schema(
        title = "Canonical unique ID",
        description = """
            AWS ARN, GCP full resource name or lowercased Azure resource ID."""
    )
    String id;

    @Schema(title = "Provider native resource type")
    String type;

    @Schema(title = "Display name")
    String name;

    @Schema(
        title = "Account",
        description = """
            AWS account ID, GCP project number or Azure subscription ID."""
    )
    String account;

    @Schema(
        title = "Region or location",
        description = """
            `null` for global resources."""
    )
    String region;

    @Schema(title = "Tags or labels")
    Map<String, String> labels;

    @Schema(
        title = "Creation time",
        description = """
            Only set when the provider exposes it."""
    )
    Instant createdAt;

    @Schema(
        title = "Raw provider attributes",
        description = """
            Keeps the IDs of related resources, from which the dependency graph is built."""
    )
    Map<String, Object> properties;

    @Schema(
        title = "Whether the resource was excluded by a filter",
        description = """
            An excluded resource is kept as an ID-only row, so a consumer can tell a filtered resource from a deleted one."""
    )
    boolean excluded;

    @Builder(toBuilder = true)
    @Jacksonized
    private CloudResource(
        CloudProvider provider,
        String id,
        String type,
        String name,
        String account,
        String region,
        Map<String, String> labels,
        Instant createdAt,
        Map<String, Object> properties,
        boolean excluded
    ) {
        this.provider = provider;
        this.id = id;
        this.type = type;
        this.name = name;
        this.account = account;
        this.region = region == null || region.isBlank() ? null : region;
        this.labels = labels == null ? Map.of() : labels;
        this.createdAt = createdAt;
        this.properties = properties == null ? Map.of() : properties;
        this.excluded = excluded;
    }

    CloudResource toExcluded() {
        return CloudResource.builder()
            .provider(provider)
            .id(id)
            .type(type)
            .account(account)
            .region(region)
            .excluded(true)
            .build();
    }
}
