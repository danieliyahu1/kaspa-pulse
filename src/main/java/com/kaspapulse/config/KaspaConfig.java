package com.kaspapulse.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.kaspa.HttpKaspaApi;
import com.kaspapulse.kaspa.KaspaApi;
import com.kaspapulse.nodes.PageFetcher;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class KaspaConfig {

    @Bean
    public KaspaApi kaspaApi(
            RestClient.Builder builder,
            ObjectMapper json,
            @Value("${kaspa.api-url:https://api.kaspa.org}") String apiUrl) {
        return new HttpKaspaApi(builder.baseUrl(apiUrl).build(), json);
    }

    @Bean
    public PageFetcher pageFetcher(RestClient.Builder builder) {
        RestClient http = builder.build();
        return url -> http.get()
                .uri(url)
                .header("user-agent", "kaspa-pulse")
                .retrieve()
                .body(String.class);
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
