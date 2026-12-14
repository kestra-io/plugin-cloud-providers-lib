package io.kestra.plugin.cloudproviders;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import io.kestra.core.exceptions.IllegalVariableEvaluationException;
import io.kestra.core.runners.RunContext;

/**
 * Rendered {@link ResourceFilterInterface} values and the matching rules every provider applies the same way.
 *
 * @param maxResults {@code null} when there is no cap
 */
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
        labels = Map.copyOf(labels);
        excludeLabels = Map.copyOf(excludeLabels);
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

    /**
     * Only checks {@code includeTypes} and {@code excludeTypes}, for providers that list resources type by type.
     */
    public boolean matchesType(String type) {
        if (!includeTypes.isEmpty() && includeTypes.stream().noneMatch(glob -> globMatches(glob, type))) {
            return false;
        }
        return excludeTypes.stream().noneMatch(glob -> globMatches(glob, type));
    }

    /**
     * @param isDefault whether the provider considers the resource default or auto-created
     */
    public Decision decide(CloudResource resource, boolean isDefault) {
        if (!matchesType(resource.getType())) {
            return Decision.DROP;
        }
        if (isDefault && !includeDefaults) {
            return Decision.EXCLUDE;
        }
        var resourceLabels = resource.getLabels();
        boolean hasAllLabels = labels.entrySet().stream()
            .allMatch(label -> label.getValue().equals(resourceLabels.get(label.getKey())));
        boolean hasExcludedLabel = excludeLabels.entrySet().stream()
            .anyMatch(label -> label.getValue().equals(resourceLabels.get(label.getKey())));
        return hasAllLabels && !hasExcludedLabel ? Decision.KEEP : Decision.EXCLUDE;
    }

    static boolean globMatches(String glob, String value) {
        if (value == null) {
            return false;
        }
        var regex = new StringBuilder();
        for (String literal : glob.split("((?<=[*?])|(?=[*?]))")) {
            switch (literal) {
                case "*" -> regex.append(".*");
                case "?" -> regex.append('.');
                default -> regex.append(Pattern.quote(literal));
            }
        }
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(value).matches();
    }
}
