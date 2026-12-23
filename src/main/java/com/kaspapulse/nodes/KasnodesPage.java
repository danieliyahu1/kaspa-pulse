package com.kaspapulse.nodes;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the city list out of the public kasnodes.com geography page.
 * The page is a Next.js app; the data sits in its streamed payload chunks.
 */
public final class KasnodesPage {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PUSH =
            Pattern.compile("self\\.__next_f\\.push\\(\\[1,\"([\\s\\S]*?)\"\\]\\)");
    private static final String PLACES_KEY = "\"places\":[";

    private KasnodesPage() {}

    public static List<Place> parsePlaces(String html) {
        String blob = decodedPayload(html);
        Place[] places;
        try {
            places = JSON.readValue(placesArray(blob), Place[].class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("places array is not valid JSON", e);
        }
        List<Place> valid = new ArrayList<>();
        for (Place place : places) {
            if (isValid(place)) valid.add(place);
        }
        return valid;
    }

    private static String decodedPayload(String html) {
        Matcher matcher = PUSH.matcher(html);
        StringBuilder payload = new StringBuilder();
        while (matcher.find()) {
            String chunk = decodeChunk(matcher.group(1));
            if (chunk != null) payload.append(chunk);
        }
        return payload.toString();
    }

    private static String decodeChunk(String raw) {
        try {
            return JSON.readValue("\"" + raw + "\"", String.class);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String placesArray(String payload) {
        int key = payload.indexOf(PLACES_KEY);
        if (key < 0) throw new IllegalArgumentException("places not found in page payload");
        int start = payload.indexOf('[', key);
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
            } else if (c == '[') {
                depth++;
            } else if (c == ']' && --depth == 0) {
                return payload.substring(start, i + 1);
            }
        }
        throw new IllegalArgumentException("unterminated places array");
    }

    private static boolean isValid(Place place) {
        return place != null
                && place.city() != null
                && !place.city().isBlank()
                && place.cc() != null
                && place.cc().length() == 2
                && place.lat() >= -90 && place.lat() <= 90
                && place.lon() >= -180 && place.lon() <= 180
                && place.nodes() > 0;
    }
}
