package com.kaspapulse.wrpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * Finds a wRPC JSON endpoint to talk to: either the configured URL or a
 * public node handed out by one of the Kaspa Public Node Network resolvers.
 */
public class WrpcEndpoints {
    private static final Logger log = LoggerFactory.getLogger(WrpcEndpoints.class);
    private static final String RESOLVER_PATH = "/v2/kaspa/mainnet/any/wrpc/borsh";

    private final RestClient http;
    private final ObjectMapper json;
    private final String fixedUrl;
    private final List<String> resolvers;

    public WrpcEndpoints(RestClient http, ObjectMapper json, String fixedUrl, List<String> resolvers) {
        this.http = http;
        this.json = json;
        this.fixedUrl = fixedUrl == null ? "" : fixedUrl.trim();
        this.resolvers = resolvers == null ? List.of() : List.copyOf(resolvers);
    }

    public Optional<String> resolve() {
        if (!fixedUrl.isEmpty()) return Optional.of(fixedUrl);
        for (String resolver : resolvers) {
            Optional<String> url = askResolver(resolver);
            if (url.isPresent()) return url;
        }
        return Optional.empty();
    }

    private Optional<String> askResolver(String resolver) {
        try {
            String body = http.get()
                    .uri(resolver.replaceAll("/+$", "") + RESOLVER_PATH)
                    .retrieve()
                    .body(String.class);
            JsonNode descriptor = json.readTree(body);
            String url = descriptor.path("url").asText("");
            if (url.isBlank()) return Optional.empty();
            return Optional.of(url.replace("/wrpc/borsh", "/wrpc/json"));
        } catch (Exception e) {
            log.warn("resolver {} failed: {}", resolver, e.toString());
            return Optional.empty();
        }
    }
}
