package com.kaspapulse.wrpc;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "kaspa.wrpc.enabled", havingValue = "true", matchIfMissing = true)
public class WrpcConnectionJob {
    private final WrpcFeed feed;

    public WrpcConnectionJob(WrpcFeed feed) {
        this.feed = feed;
    }

    @Scheduled(fixedDelayString = "${kaspa.wrpc.reconnect-interval-ms:5000}")
    public void tick() {
        feed.ensureConnected();
    }
}
