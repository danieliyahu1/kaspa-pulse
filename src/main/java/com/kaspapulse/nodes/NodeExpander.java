package com.kaspapulse.nodes;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns city counts into one dot per node. Nodes in the same city are spread
 * on a small golden-angle spiral so each dot is visible on its own.
 */
public final class NodeExpander {
    private static final double GOLDEN_ANGLE = 2.399963229728653;
    private static final double RADIUS_STEP = 0.055;

    private NodeExpander() {}

    public static List<Node> expand(List<Place> places) {
        List<Node> nodes = new ArrayList<>();
        for (Place place : places) {
            int count = Math.max(1, place.nodes());
            for (int i = 0; i < count; i++) {
                double angle = i * GOLDEN_ANGLE;
                double radius = RADIUS_STEP * Math.sqrt(i);
                nodes.add(new Node(
                        place.cc() + "-" + place.city() + "-" + nodes.size(),
                        place.city(),
                        place.cc(),
                        round4(place.lat() + radius * Math.sin(angle)),
                        round4(place.lon() + radius * Math.cos(angle) * 1.6)));
            }
        }
        return nodes;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
