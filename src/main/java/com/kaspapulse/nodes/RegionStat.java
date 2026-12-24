package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** Public-node count for one world region, with the top countries in it. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RegionStat(String name, int nodes, int countries, int change24h, List<String> top) {
    public RegionStat {
        top = top == null ? List.of() : List.copyOf(top);
    }
}
