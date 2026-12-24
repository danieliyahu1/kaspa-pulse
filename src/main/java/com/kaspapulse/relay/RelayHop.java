package com.kaspapulse.relay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** One city that announced a sampled block, with how long after the first announcer it heard it. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelayHop(String label, String countryCode, double lat, double lng, double deltaMs, int count) {}
