package com.kaspapulse.nodes;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads the geography data out of the public kasnodes.com geography page:
 * its city list and the country / region / provider / time-zone breakdowns.
 */
public final class KasnodesPage {
    private static final ObjectMapper JSON =
            new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    private KasnodesPage() {}

    public static List<Place> parsePlaces(String html) {
        return parseGeography(html).places();
    }

    public static Geography parseGeography(String html) {
        String payload = KasnodesPayload.decode(html);
        String geoJson = KasnodesPayload.jsonValue(payload, "g", '{');
        if (geoJson != null) return withValidPlaces(read(geoJson, Geography.class));
        String placesJson = KasnodesPayload.jsonValue(payload, "places", '[');
        if (placesJson == null) throw new IllegalArgumentException("places not found in page payload");
        return withValidPlaces(new Geography(
                null,
                readOptional(payload, "countries", CountryStat[].class),
                readOptional(payload, "regions", RegionStat[].class),
                List.of(read(placesJson, Place[].class)),
                providers(payload),
                readOptional(payload, "time_zones", TimeZoneStat[].class)));
    }

    private static Geography withValidPlaces(Geography geography) {
        List<Place> valid = new ArrayList<>();
        for (Place place : geography.places()) {
            if (isValid(place)) valid.add(place);
        }
        return new Geography(
                geography.crawl(),
                geography.countries(),
                geography.regions(),
                valid,
                geography.providers(),
                geography.timeZones());
    }

    private static Map<String, List<ProviderStat>> providers(String payload) {
        String providersJson = KasnodesPayload.jsonValue(payload, "providers", '{');
        if (providersJson == null) return Map.of();
        try {
            return JSON.readValue(
                    providersJson, new TypeReference<Map<String, List<ProviderStat>>>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private static <T> List<T> readOptional(String payload, String key, Class<T[]> type) {
        String json = KasnodesPayload.jsonValue(payload, key, '[');
        if (json == null) return List.of();
        try {
            return List.of(JSON.readValue(json, type));
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static <T> T read(String json, Class<T> type) {
        try {
            return JSON.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("geography data is not valid JSON", e);
        }
    }

    private static boolean isValid(Place place) {
        return place != null && hasLocation(place) && place.nodes() > 0;
    }

    private static boolean hasLocation(Place place) {
        return place.city() != null
                && !place.city().isBlank()
                && place.cc() != null
                && place.cc().length() == 2
                && inRange(place.lat(), 90)
                && inRange(place.lon(), 180);
    }

    private static boolean inRange(double value, double bound) {
        return value >= -bound && value <= bound;
    }
}
