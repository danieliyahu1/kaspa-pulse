package com.kaspapulse.relay;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.kaspapulse.nodes.KasnodesPayload;
import java.util.List;

/** Reads the block-relay measurements out of the public kasnodes.com relay page. */
public final class RelayPage {
    private static final ObjectMapper JSON =
            new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    private RelayPage() {}

    public static RelayData parse(String html) {
        String payload = KasnodesPayload.decode(html);
        String countriesJson = KasnodesPayload.jsonValue(payload, "countries", '[');
        String wavesJson = KasnodesPayload.jsonValue(payload, "waves", '[');
        if (countriesJson == null && wavesJson == null) {
            throw new IllegalArgumentException("relay data not found in page payload");
        }
        return new RelayData(
                countriesJson == null ? List.of() : List.of(read(countriesJson, RelayCountry[].class)),
                wavesJson == null ? List.of() : List.of(read(wavesJson, RelayWave[].class)));
    }

    private static <T> T read(String json, Class<T> type) {
        try {
            return JSON.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("relay data is not valid JSON", e);
        }
    }

    public record RelayData(List<RelayCountry> countries, List<RelayWave> waves) {}
}
