package com.kaspapulse.wrpc;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kaspa.wrpc")
public record WrpcProperties(String url, List<String> resolvers) {}
