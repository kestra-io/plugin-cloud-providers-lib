package io.kestra.plugin.cloudproviders;

import java.time.Instant;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

/**
 * One resource found by a provider {@code Fetch} task, written as one Ion record. The field set is the contract shared by
 * the AWS, GCP and Azure plugins: change it only together with {@link CloudResourceWriter#SCHEMA_VERSION}.
 */
@Value
@Builder(toBuilder = true)
@Jacksonized
public class CloudResource {
    @Schema(title = "Cloud provider")
    CloudProvider provider;

    @Schema(title = "Canonical unique ID", description = "AWS ARN, GCP full resource name or lowercased Azure resource ID.")
    String id;

    @Schema(title = "Provider native resource type")
    String type;

    @Schema(title = "Display name")
    String name;

    @Schema(title = "Account", description = "AWS account ID, GCP project ID or Azure subscription ID.")
    String account;

    @Schema(title = "Region or location", description = "Empty for global resources.")
    String region;

    @Schema(title = "Tags or labels")
    @Builder.Default
    Map<String, String> labels = Map.of();

    @Schema(title = "Creation time", description = "Only set when the provider exposes it.")
    Instant createdAt;

    @Schema(title = "Raw provider attributes", description = "Keeps the IDs of related resources, from which the dependency graph is built.")
    @Builder.Default
    Map<String, Object> properties = Map.of();

    @Schema(
        title = "Whether the resource was excluded by a filter",
        description = "An excluded resource is kept as an ID-only row, so a consumer can tell a filtered resource from a deleted one."
    )
    boolean excluded;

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
