package io.kestra.plugin.cloudproviders.shared;

import java.util.List;
import java.util.Map;
import java.util.Locale;

import io.kestra.core.exceptions.IllegalVariableEvaluationException;
import io.kestra.core.runners.RunContext;

public record ResourceFilter(
    List<String> includeTypes,
    List<String> excludeTypes,
    boolean includeDefaults,
    Map<String, String> labels,
    Map<String, String> excludeLabels,
    Integer maxResults
) {
    public enum Decision {
        KEEP,
        EXCLUDE,
        DROP
    }

    public ResourceFilter {
        includeTypes = List.copyOf(includeTypes);
        excludeTypes = List.copyOf(excludeTypes);
        labels = copyLabels("labels", labels);
        excludeLabels = copyLabels("excludeLabels", excludeLabels);
        if (maxResults != null && maxResults < 1) {
            throw new IllegalArgumentException("maxResults must be at least 1, got %d.".formatted(maxResults));
        }
    }

    public static ResourceFilter of(RunContext runContext, ResourceFilterInterface task) throws IllegalVariableEvaluationException {
        return new ResourceFilter(
            runContext.render(task.getIncludeTypes()).asList(String.class),
            runContext.render(task.getExcludeTypes()).asList(String.class),
            runContext.render(task.getIncludeDefaults()).as(Boolean.class).orElse(false),
            runContext.render(task.getLabels()).asMap(String.class, String.class),
            runContext.render(task.getExcludeLabels()).asMap(String.class, String.class),
            runContext.render(task.getMaxResults()).as(Integer.class).orElse(null)
        );
    }

    private static Map<String, String> copyLabels(String property, Map<String, String> labels) {
        labels.forEach((key, value) -> {
            if (value == null) {
                throw new IllegalArgumentException("%s.%s has no value. Set a value or remove the key.".formatted(property, key));
            }
        });
        return Map.copyOf(labels);
    }

    public boolean matchesType(String type) {
        if (!includeTypes.isEmpty() && includeTypes.stream().noneMatch(glob -> globMatches(glob, type))) {
            return false;
        }
        return excludeTypes.stream().noneMatch(glob -> globMatches(glob, type));
    }

    public Decision decide(CloudResource resource, boolean isDefault) {
        if (!matchesType(resource.getType())) {
            return Decision.DROP;
        }
        if (isDefault && !includeDefaults) {
            return Decision.EXCLUDE;
        }
        var resourceLabels = resource.getLabels();
        var hasAllLabels = labels.entrySet().stream()
            .allMatch(label -> label.getValue().equals(resourceLabels.get(label.getKey())));
        var hasExcludedLabel = excludeLabels.entrySet().stream()
            .anyMatch(label -> label.getValue().equals(resourceLabels.get(label.getKey())));
        return hasAllLabels && !hasExcludedLabel ? Decision.KEEP : Decision.EXCLUDE;
    }

    // Linear wildcard match: a glob translated to a regex backtracks exponentially on inputs like "*?*?*?X".
    static boolean globMatches(String glob, String value) {
        if (value == null) {
            return false;
        }
        var g = glob.toLowerCase(Locale.ROOT);
        var v = value.toLowerCase(Locale.ROOT);
        var gi = 0;
        var vi = 0;
        var star = -1;
        var mark = 0;
        while (vi < v.length()) {
            if (gi < g.length() && (g.charAt(gi) == '?' || g.charAt(gi) == v.charAt(vi))) {
                gi++;
                vi++;
            } else if (gi < g.length() && g.charAt(gi) == '*') {
                star = gi++;
                mark = vi;
            } else if (star != -1) {
                gi = star + 1;
                vi = ++mark;
            } else {
                return false;
            }
        }
        while (gi < g.length() && g.charAt(gi) == '*') {
            gi++;
        }
        return gi == g.length();
    }
}
