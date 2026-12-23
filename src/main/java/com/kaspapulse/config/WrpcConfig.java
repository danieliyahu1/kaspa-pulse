package com.kaspapulse.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.feed.FeedService;
import com.kaspapulse.wrpc.JdkWrpcConnector;
import io.micrometer.core.instrument.MeterRegistry;
import com.kaspapulse.wrpc.WrpcEndpoints;
import com.kaspapulse.wrpc.WrpcFeed;
import com.kaspapulse.wrpc.WrpcProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(WrpcProperties.class)
public class WrpcConfig {

    @Bean
    public WrpcEndpoints wrpcEndpoints(
            RestClient.Builder builder, ObjectMapper json, WrpcProperties properties) {
        return new WrpcEndpoints(builder.build(), json, properties.url(), properties.resolvers());
    }

    @Bean
    public WrpcFeed.Connector wrpcConnector() {
        return new JdkWrpcConnector();
    }

    @Bean(destroyMethod = "close")
    public WrpcFeed wrpcFeed(
            WrpcEndpoints endpoints, WrpcFeed.Connector connector, FeedService feed, MeterRegistry registry) {
        return new WrpcFeed(endpoints, connector, feed, registry);
    }
}
