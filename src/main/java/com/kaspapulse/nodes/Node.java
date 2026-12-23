package com.kaspapulse.nodes;

/** One public Kaspa node placed at its public (city-level) location. */
public record Node(String id, String city, String cc, double lat, double lng) {}
