package com.kaspapulse.kaspa;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.web.client.RestClient;

/** api.kaspa.org over HTTP. */
public class HttpKaspaApi implements KaspaApi {
    private final RestClient http;
    private final ObjectMapper json;

    public HttpKaspaApi(RestClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    @Override
    public Sink sink() {
        return KaspaJson.parseSink(read(http.get().uri("/info/blockdag").retrieve().body(String.class)));
    }

    @Override
    public List<Block> blocksAfter(String lowHash) {
        String body = http.get()
                .uri(uri -> uri.path("/blocks")
                        .queryParam("lowHash", lowHash)
                        .queryParam("includeBlocks", true)
                        .queryParam("includeTransactions", false)
                        .build())
                .retrieve()
                .body(String.class);
        return KaspaJson.parseBlocks(read(body));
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
