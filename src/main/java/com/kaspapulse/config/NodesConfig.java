package com.kaspapulse.config;

import com.kaspapulse.nodes.PageFetcher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class NodesConfig {

    @Bean
    public PageFetcher pageFetcher(RestClient.Builder builder) {
        RestClient http = builder.build();
        return url -> http.get()
                .uri(url)
                .header("user-agent", "kaspa-pulse")
                .retrieve()
                .body(String.class);
    }
}
