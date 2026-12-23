package com.kaspapulse.feed;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "kaspa.feed.enabled", havingValue = "true", matchIfMissing = true)
public class FeedScheduler {
    private final FeedService feed;

    public FeedScheduler(FeedService feed) {
        this.feed = feed;
    }

    @Scheduled(fixedDelayString = "${kaspa.poll-interval-ms:35000}")
    public void poll() {
        feed.pollOnce();
    }
}
