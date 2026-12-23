package com.kaspapulse.nodes;

/** A city with public Kaspa nodes, as reported by the node directory. */
public record Place(String city, String cc, double lat, double lon, int nodes) {}
