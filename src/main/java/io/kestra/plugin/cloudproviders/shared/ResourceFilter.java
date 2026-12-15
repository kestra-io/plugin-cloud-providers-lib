package io.kestra.plugin.cloudproviders.shared;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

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
    enum Decision {
        KEEP,
        EXCLUDE,
        DROP
    }

    public ResourceFilter {
        includeTypes = normalizeTypes("includeTypes", includeTypes);
        excludeTypes = normalizeTypes("excludeTypes", excludeTypes);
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

    // Case is kept, since some providers match exact types case-sensitively server-side.
    private static List<String> normalizeTypes(String property, List<String> types) {
        types.forEach(type -> {
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("%s contains a blank entry, which matches no resource type. Remove it or set a type.".formatted(property));
            }
        });
        return types.stream().map(String::strip).toList();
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
        if (type == null) {
            return false;
        }
        if (!includeTypes.isEmpty() && includeTypes.stream().noneMatch(glob -> globMatches(glob, type))) {
            return false;
        }
        return excludeTypes.stream().noneMatch(glob -> globMatches(glob, type));
    }

    // isDefault is tested only on resources of a kept type.
    Decision decide(CloudResource resource, Predicate<CloudResource> isDefault) {
        if (!matchesType(resource.getType())) {
            return Decision.DROP;
        }
        if (!includeDefaults && isDefault.test(resource)) {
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
    static boolean globMatches(String rawGlob, String rawValue) {
        var glob = rawGlob.toLowerCase(Locale.ROOT);
        var value = rawValue.toLowerCase(Locale.ROOT);
        var gi = 0;
        var vi = 0;
        var star = -1;
        var mark = 0;
        while (vi < value.length()) {
            if (gi < glob.length() && (glob.charAt(gi) == '?' || glob.charAt(gi) == value.charAt(vi))) {
                gi++;
                vi++;
            } else if (gi < glob.length() && glob.charAt(gi) == '*') {
                star = gi++;
                mark = vi;
            } else if (star != -1) {
                gi = star + 1;
                vi = ++mark;
            } else {
                return false;
            }
        }
        while (gi < glob.length() && glob.charAt(gi) == '*') {
            gi++;
        }
        return gi == glob.length();
    }
}
