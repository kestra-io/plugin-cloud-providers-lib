package io.kestra.plugin.cloudproviders.shared;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.kestra.core.junit.annotations.KestraTest;
import io.kestra.core.models.property.Property;
import io.kestra.core.runners.RunContextFactory;

import jakarta.inject.Inject;
import lombok.Builder;
import lombok.Getter;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@KestraTest
class ResourceFilterRenderTest {
    @Inject
    private RunContextFactory runContextFactory;

    @Builder
    @Getter
    private static class Options implements ResourceFilterInterface {
        private Property<List<String>> includeTypes;
        private Property<List<String>> excludeTypes;
        private Property<Boolean> includeDefaults;
        private Property<Map<String, String>> labels;
        private Property<Map<String, String>> excludeLabels;
        private Property<Integer> maxResults;
    }

    @Test
    void unsetPropertiesGiveAnOpenFilter() throws Exception {
        var filter = ResourceFilter.of(runContextFactory.of(), Options.builder().build());

        assertThat(filter.includeTypes(), is(List.of()));
        assertThat(filter.excludeTypes(), is(List.of()));
        assertThat(filter.includeDefaults(), is(false));
        assertThat(filter.labels(), is(Map.of()));
        assertThat(filter.excludeLabels(), is(Map.of()));
        assertThat(filter.maxResults(), nullValue());
    }

    @Test
    void expressionsAreRendered() throws Exception {
        var runContext = runContextFactory.of(Map.of("type", "ec2:instance", "env", "prod"));
        var options = Options.builder()
            .includeTypes(Property.ofExpression("{{ [type] }}"))
            .labels(Property.ofExpression("""
                {"env": "{{ env }}"}"""))
            .maxResults(Property.ofExpression("{{ 5 }}"))
            .build();

        var filter = ResourceFilter.of(runContext, options);

        assertThat(filter.includeTypes(), is(List.of("ec2:instance")));
        assertThat(filter.labels(), is(Map.of("env", "prod")));
        assertThat(filter.maxResults(), is(5));
    }

    @Test
    void typeRenderedFromAnEmptyExpressionIsRejected() {
        var options = Options.builder().includeTypes(Property.ofExpression("{{ [''] }}")).build();

        var error = assertThrows(IllegalArgumentException.class, () -> ResourceFilter.of(runContextFactory.of(), options));

        assertThat(error.getMessage(), is("includeTypes contains a blank entry, which matches no resource type. Remove it or set a type."));
    }

    @Test
    void zeroMaxResultsIsRejected() {
        var options = Options.builder().maxResults(Property.ofValue(0)).build();

        var error = assertThrows(IllegalArgumentException.class, () -> ResourceFilter.of(runContextFactory.of(), options));

        assertThat(error.getMessage(), is("maxResults must be at least 1, got 0."));
    }
}
