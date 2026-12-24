package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Public-node count for one UTC offset band. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TimeZoneStat(int utcOffsetH, int nodes) {}
