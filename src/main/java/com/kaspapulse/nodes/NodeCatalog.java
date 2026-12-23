package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/** The public-node list served to the browser and stored as the bundled snapshot. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NodeCatalog(
        String source,
        String sourceUrl,
        String updatedAt,
        int places,
        int countries,
        int count,
        List<Node> nodes) {

    public static NodeCatalog fromPlaces(
            List<Place> places, String updatedAt, String source, String sourceUrl) {
        List<Node> nodes = NodeExpander.expand(places);
        int countries = (int) places.stream().map(Place::cc).distinct().count();
        return new NodeCatalog(source, sourceUrl, updatedAt, places.size(), countries, nodes.size(), nodes);
    }
}
