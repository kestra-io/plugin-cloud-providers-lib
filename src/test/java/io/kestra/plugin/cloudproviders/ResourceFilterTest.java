package io.kestra.plugin.cloudproviders;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.kestra.plugin.cloudproviders.ResourceFilter.Decision;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResourceFilterTest {

    private static final CloudResource BUCKET = CloudResource.builder()
        .provider(CloudProvider.GCP)
        .id("//storage.googleapis.com/projects/_/buckets/data")
        .type("storage.googleapis.com/Bucket")
        .labels(Map.of("env", "prod", "team", "data"))
        .build();

    private static ResourceFilter filter(List<String> includeTypes, List<String> excludeTypes, Map<String, String> labels, Map<String, String> excludeLabels) {
        return new ResourceFilter(includeTypes, excludeTypes, false, labels, excludeLabels, null);
    }

    @Test
    void emptyFilterKeepsEverything() {
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of()).decide(BUCKET, false), is(Decision.KEEP));
    }

    @Test
    void typeGlobsAreCaseInsensitiveAndExcludeWins() {
        assertThat(filter(List.of("STORAGE.googleapis.com/*"), List.of(), Map.of(), Map.of()).decide(BUCKET, false), is(Decision.KEEP));
        assertThat(filter(List.of("compute.googleapis.com/*"), List.of(), Map.of(), Map.of()).decide(BUCKET, false), is(Decision.DROP));
        assertThat(filter(List.of("*"), List.of("*Bucket"), Map.of(), Map.of()).decide(BUCKET, false), is(Decision.DROP));
    }

    @Test
    void globMetacharactersOtherThanStarAndQuestionMarkAreLiteral() {
        assertThat(ResourceFilter.globMatches("ec2:instance", "ec2:instance"), is(true));
        assertThat(ResourceFilter.globMatches("ec2:i?stance", "ec2:instance"), is(true));
        assertThat(ResourceFilter.globMatches("a.b", "axb"), is(false));
        assertThat(ResourceFilter.globMatches("(.*)", "anything"), is(false));
        assertThat(ResourceFilter.globMatches("*", null), is(false));
    }

    @Test
    void defaultResourceIsExcludedUnlessIncluded() {
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of()).decide(BUCKET, true), is(Decision.EXCLUDE));
        assertThat(new ResourceFilter(List.of(), List.of(), true, Map.of(), Map.of(), null).decide(BUCKET, true), is(Decision.KEEP));
    }

    @Test
    void typeFilterWinsOverDefaultExclusion() {
        assertThat(filter(List.of("compute*"), List.of(), Map.of(), Map.of()).decide(BUCKET, true), is(Decision.DROP));
    }

    @Test
    void labelsRequireEveryPairWithSameValue() {
        assertThat(filter(List.of(), List.of(), Map.of("env", "prod", "team", "data"), Map.of()).decide(BUCKET, false), is(Decision.KEEP));
        assertThat(filter(List.of(), List.of(), Map.of("env", "dev"), Map.of()).decide(BUCKET, false), is(Decision.EXCLUDE));
        assertThat(filter(List.of(), List.of(), Map.of("owner", "x"), Map.of()).decide(BUCKET, false), is(Decision.EXCLUDE));
    }

    @Test
    void anyExcludeLabelPairExcludes() {
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of("env", "prod")).decide(BUCKET, false), is(Decision.EXCLUDE));
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of("env", "dev", "other", "x")).decide(BUCKET, false), is(Decision.KEEP));
    }

    @Test
    void maxResultsBelowOneIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ResourceFilter(List.of(), List.of(), false, Map.of(), Map.of(), 0));
    }
}
