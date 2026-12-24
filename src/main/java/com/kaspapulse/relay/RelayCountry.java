package com.kaspapulse.relay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Per-country block relay spread: median delay, share within 50 ms, p90 tail and block completeness. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelayCountry(
        String name,
        String cc,
        int nodes,
        double medianMs,
        double fastPct,
        double p90Ms,
        double completenessPct) {}
