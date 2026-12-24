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
        List<Node> nodes,
        List<CountryStat> countryStats,
        List<RegionStat> regionStats,
        List<ProviderStat> providers,
        List<TimeZoneStat> timeZones) {

    public NodeCatalog {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        countryStats = countryStats == null ? List.of() : List.copyOf(countryStats);
        regionStats = regionStats == null ? List.of() : List.copyOf(regionStats);
        providers = providers == null ? List.of() : List.copyOf(providers);
        timeZones = timeZones == null ? List.of() : List.copyOf(timeZones);
    }

    public static NodeCatalog fromGeography(
            Geography geography, String updatedAt, String source, String sourceUrl) {
        List<Place> places = geography.places();
        List<Node> nodes = NodeExpander.expand(places);
        int countries = (int) places.stream().map(Place::cc).distinct().count();
        return new NodeCatalog(
                source,
                sourceUrl,
                updatedAt,
                places.size(),
                countries,
                nodes.size(),
                nodes,
                geography.countries(),
                geography.regions(),
                geography.worldwideProviders(),
                geography.timeZones());
    }
}
