package com.kaspapulse.nodes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;

/** The geography crawl behind the public-node map: places plus country, region, provider and time-zone breakdowns. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Geography(
        Crawl crawl,
        List<CountryStat> countries,
        List<RegionStat> regions,
        List<Place> places,
        Map<String, List<ProviderStat>> providers,
        List<TimeZoneStat> timeZones) {

    public Geography {
        countries = countries == null ? List.of() : List.copyOf(countries);
        regions = regions == null ? List.of() : List.copyOf(regions);
        places = places == null ? List.of() : List.copyOf(places);
        providers = providers == null ? Map.of() : Map.copyOf(providers);
        timeZones = timeZones == null ? List.of() : List.copyOf(timeZones);
    }

    /** The worldwide provider ranking, largest first. */
    public List<ProviderStat> worldwideProviders() {
        return providers.getOrDefault("Worldwide", List.of());
    }

    /** When the crawl finished, as reported by kasnodes.com, or null for older snapshots. */
    public String finishedAt() {
        return crawl == null ? null : crawl.finishedAt();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Crawl(String finishedAt) {}
}
