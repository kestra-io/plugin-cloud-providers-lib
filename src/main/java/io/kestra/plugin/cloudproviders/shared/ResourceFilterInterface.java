package io.kestra.plugin.cloudproviders.shared;

import java.util.List;
import java.util.Map;

import io.kestra.core.models.annotations.PluginProperty;
import io.kestra.core.models.property.Property;

import io.swagger.v3.oas.annotations.media.Schema;

public interface ResourceFilterInterface {
    @Schema(
        title = "Resource types to fetch",
        description = """
            Provider native types. Supports `*` and `?` globs, case-insensitive. When empty, every type is fetched."""
    )
    @PluginProperty(group = "processing")
    Property<List<String>> getIncludeTypes();

    @Schema(
        title = "Resource types to skip",
        description = """
            Provider native types. Supports `*` and `?` globs, case-insensitive. Applied after `includeTypes`. Skipped resources are not written."""
    )
    @PluginProperty(group = "processing")
    Property<List<String>> getExcludeTypes();

    @Schema(
        title = "Whether to include default and auto-created resources",
        description = """
            Default networks, service-linked roles and platform-managed resources. When `false`, they are written as ID-only rows with `excluded: true`.""",
        defaultValue = "false"
    )
    @PluginProperty(group = "processing")
    Property<Boolean> getIncludeDefaults();

    @Schema(
        title = "Labels a resource must have",
        description = """
            A resource must carry all these tags or labels with the same values. Other resources are written as ID-only rows with `excluded: true`."""
    )
    @PluginProperty(group = "processing")
    Property<Map<String, String>> getLabels();

    @Schema(
        title = "Labels that exclude a resource",
        description = """
            A resource carrying any of these tags or labels with the same value is written as an ID-only row with `excluded: true`."""
    )
    @PluginProperty(group = "processing")
    Property<Map<String, String>> getExcludeLabels();

    @Schema(
        title = "Maximum number of rows to write",
        description = """
            Safety cap on the rows written, excluded ID-only rows included. Minimum 1. When unset, every resource is written.
            When reached, the fetch stops on that row and the output reports `truncated: true` and `complete: false`, also when no resource was left."""
    )
    @PluginProperty(group = "processing")
    Property<Integer> getMaxResults();
}
