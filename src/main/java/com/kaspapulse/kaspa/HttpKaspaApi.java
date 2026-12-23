package com.kaspapulse.kaspa;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

/**
 * api.kaspa.org over HTTP. An optional Bearer API token raises the rate limit;
 * without one the public bucket only refills about 25 cost units per minute.
 */
public class HttpKaspaApi implements KaspaApi {
    private final RestClient http;
    private final ObjectMapper json;
    private final String apiKey;

    public HttpKaspaApi(RestClient http, ObjectMapper json) {
        this(http, json, "");
    }

    public HttpKaspaApi(RestClient http, ObjectMapper json, String apiKey) {
        this.http = http;
        this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    @Override
    public Sink sink() {
        return KaspaJson.parseSink(read(http.get().uri("/info/blockdag").headers(this::authorize)
                .retrieve().body(String.class)));
    }

    @Override
    public List<Block> blocksAfter(String lowHash) {
        String body = http.get()
                .uri(uri -> uri.path("/blocks")
                        .queryParam("lowHash", lowHash)
                        .queryParam("includeBlocks", true)
                        .queryParam("includeTransactions", false)
                        .build())
                .headers(this::authorize)
                .retrieve()
                .body(String.class);
        return KaspaJson.parseBlocks(read(body));
    }

    private void authorize(HttpHeaders headers) {
        if (!apiKey.isEmpty()) headers.setBearerAuth(apiKey);
    }

    private JsonNode read(String body) {
        if (body == null) throw new IllegalStateException("empty response from Kaspa API");
        try {
            return json.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("invalid JSON from Kaspa API", e);
        }
    }
}
