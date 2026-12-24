package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Public-node count and 24h change for one country, from the kasnodes.com geography crawl. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CountryStat(String cc, String country, int nodes, int change24h) {}
