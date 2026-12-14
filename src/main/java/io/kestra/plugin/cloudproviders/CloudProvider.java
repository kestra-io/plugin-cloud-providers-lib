package io.kestra.plugin.cloudproviders;

import com.fasterxml.jackson.annotation.JsonValue;

public enum CloudProvider {
    AWS,
    GCP,
    AZURE;

    @JsonValue
    public String value() {
        return name().toLowerCase();
    }
}
