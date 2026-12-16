package io.kestra.plugin.cloudproviders.shared;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

class CloudResourceTest {

    @Test
    void blankRegionAndNullMapsAreNormalized() {
        var resource = CloudResource.builder()
            .id("x")
            .region("")
            .labels(null)
            .properties(null)
            .build();

        assertThat(resource.getRegion(), nullValue());
        assertThat(resource.getLabels(), is(Map.of()));
        assertThat(resource.getProperties(), is(Map.of()));
    }
}
