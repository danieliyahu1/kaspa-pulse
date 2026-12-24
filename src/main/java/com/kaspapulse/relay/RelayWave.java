package com.kaspapulse.relay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * One sampled block: where it was heard first (origin) and every announcing city with its delay.
 * Measured by kasnodes.com sensors watching public nodes; not part of the block itself.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelayWave(
        String blockHash,
        String observedAt,
        String sensorId,
        int totalAnnouncers,
        double p50Ms,
        double p90Ms,
        double p99Ms,
        double within100msPct,
        String originRegion,
        double originLat,
        double originLng,
        List<RelayHop> hops) {

    public RelayWave {
        hops = hops == null ? List.of() : List.copyOf(hops);
    }
}
