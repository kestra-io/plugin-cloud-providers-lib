package io.kestra.plugin.cloudproviders.shared;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.kestra.plugin.cloudproviders.shared.ResourceFilter.Decision;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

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
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of()).decide(BUCKET, r -> false), is(Decision.KEEP));
    }

    @Test
    void typeGlobsAreCaseInsensitiveAndExcludeWins() {
        assertThat(filter(List.of("STORAGE.googleapis.com/*"), List.of(), Map.of(), Map.of()).decide(BUCKET, r -> false), is(Decision.KEEP));
        assertThat(filter(List.of("compute.googleapis.com/*"), List.of(), Map.of(), Map.of()).decide(BUCKET, r -> false), is(Decision.DROP));
        assertThat(filter(List.of("*"), List.of("*Bucket"), Map.of(), Map.of()).decide(BUCKET, r -> false), is(Decision.DROP));
    }

    @Test
    void globMetacharactersOtherThanStarAndQuestionMarkAreLiteral() {
        assertThat(ResourceFilter.globMatches("ec2:instance", "ec2:instance"), is(true));
        assertThat(ResourceFilter.globMatches("ec2:i?stance", "ec2:instance"), is(true));
        assertThat(ResourceFilter.globMatches("a.b", "axb"), is(false));
        assertThat(ResourceFilter.globMatches("(.*)", "anything"), is(false));
    }

    @Test
    void starsMatchAnySequenceIncludingEmpty() {
        assertThat(ResourceFilter.globMatches("*role*", "iam:Role"), is(true));
        assertThat(ResourceFilter.globMatches("ec2:*", "ec2:"), is(true));
        assertThat(ResourceFilter.globMatches("*a*b", "xaxxbyb"), is(true));
        assertThat(ResourceFilter.globMatches("*a*b", "xaxxby"), is(false));
        assertThat(ResourceFilter.globMatches("", ""), is(true));
        assertThat(ResourceFilter.globMatches("", "x"), is(false));
    }

    @Test
    void manyStarsDoNotBacktrackExponentially() {
        var glob = "%sX".formatted("*?".repeat(30));

        var isMatch = assertTimeoutPreemptively(Duration.ofSeconds(1),
            () -> ResourceFilter.globMatches(glob, "microsoft.network/networksecuritygroups/securityrules"));

        assertThat(isMatch, is(false));
    }

    @Test
    void labelWithoutValueIsRejected() {
        var labels = new HashMap<String, String>();
        labels.put("env", null);

        var error = assertThrows(IllegalArgumentException.class, () -> filter(List.of(), List.of(), labels, Map.of()));

        assertThat(error.getMessage(), is("labels.env has no value. Set a value or remove the key."));
    }

    @Test
    void defaultResourceIsExcludedUnlessIncluded() {
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of()).decide(BUCKET, r -> true), is(Decision.EXCLUDE));
        assertThat(new ResourceFilter(List.of(), List.of(), true, Map.of(), Map.of(), null).decide(BUCKET, r -> true), is(Decision.KEEP));
    }

    @Test
    void typeFilterWinsOverDefaultExclusion() {
        assertThat(filter(List.of("compute*"), List.of(), Map.of(), Map.of()).decide(BUCKET, r -> true), is(Decision.DROP));
    }

    @Test
    void labelsRequireEveryPairWithSameValue() {
        assertThat(filter(List.of(), List.of(), Map.of("env", "prod", "team", "data"), Map.of()).decide(BUCKET, r -> false), is(Decision.KEEP));
        assertThat(filter(List.of(), List.of(), Map.of("env", "dev"), Map.of()).decide(BUCKET, r -> false), is(Decision.EXCLUDE));
        assertThat(filter(List.of(), List.of(), Map.of("owner", "x"), Map.of()).decide(BUCKET, r -> false), is(Decision.EXCLUDE));
    }

    @Test
    void anyExcludeLabelPairExcludes() {
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of("env", "prod")).decide(BUCKET, r -> false), is(Decision.EXCLUDE));
        assertThat(filter(List.of(), List.of(), Map.of(), Map.of("env", "dev", "other", "x")).decide(BUCKET, r -> false), is(Decision.KEEP));
    }

    @Test
    void typesAreTrimmedAndKeepTheirCase() {
        var typeFilter = filter(List.of(" storage.googleapis.com/Bucket "), List.of("EC2:*"), Map.of(), Map.of());

        assertThat(typeFilter.includeTypes(), is(List.of("storage.googleapis.com/Bucket")));
        assertThat(typeFilter.excludeTypes(), is(List.of("EC2:*")));
        assertThat(typeFilter.matchesType("STORAGE.googleapis.com/bucket"), is(true));
        assertThat(typeFilter.matchesType("ec2:instance"), is(false));
        assertThat(typeFilter.matchesType(null), is(false));
    }

    @Test
    void blankTypeEntryIsRejected() {
        var includeError = assertThrows(IllegalArgumentException.class, () -> filter(List.of("s3:bucket", " "), List.of(), Map.of(), Map.of()));
        var excludeError = assertThrows(IllegalArgumentException.class, () -> filter(List.of(), List.of(""), Map.of(), Map.of()));

        assertThat(includeError.getMessage(), is("includeTypes contains a blank entry, which matches no resource type. Remove it or set a type."));
        assertThat(excludeError.getMessage(), is("excludeTypes contains a blank entry, which matches no resource type. Remove it or set a type."));
    }
}
