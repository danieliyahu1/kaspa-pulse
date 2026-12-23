package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import org.springframework.stereotype.Service;

/**
 * Feed state for the session: tracks the stream status, counts blocks, and
 * publishes every accepted block to the subscribers.
 */
@Service
public class FeedService {
    private final FeedStats stats = new FeedStats();
    private final EventPublisher events;
    private volatile String state = "connecting";

    public FeedService(EventPublisher events) {
        this.events = events;
    }

    public void onConnected() {
        transition("live");
    }

    public void onDisconnected() {
        transition("retrying");
    }

    public void onBlock(Block block) {
        stats.record(block);
        events.publish("block", block);
        events.publish("stats", stats.snapshot());
    }

    public FeedStatus status() {
        return new FeedStatus(state);
    }

    public StatsView stats() {
        return stats.snapshot();
    }

    private void transition(String next) {
        synchronized (this) {
            if (next.equals(state)) return;
            state = next;
        }
        events.publish("status", new FeedStatus(next));
    }
}
