package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** A hosting provider (ASN) and how many public nodes it hosts. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProviderStat(String name, String asn, int nodes) {}
