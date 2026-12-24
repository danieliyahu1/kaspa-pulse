package com.kaspapulse.relay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** Block-relay measurements served to the browser and stored as the bundled snapshot. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelaySnapshot(
        String source,
        String sourceUrl,
        String updatedAt,
        List<RelayCountry> countries,
        List<RelayWave> waves) {

    public RelaySnapshot {
        countries = countries == null ? List.of() : List.copyOf(countries);
        waves = waves == null ? List.of() : List.copyOf(waves);
    }
}
