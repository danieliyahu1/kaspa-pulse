package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Polls once per tick, counts what came in, and publishes block events.
 * Single writer: called only from the feed scheduler thread.
 */
@Service
public class FeedService {
    private static final Logger log = LoggerFactory.getLogger(FeedService.class);

    private final BlockPoller poller;
    private final FeedStats stats = new FeedStats();
    private final EventPublisher events;
    private final Clock clock;
    private volatile String state = "connecting";

    public FeedService(KaspaApi api, EventPublisher events, Clock clock) {
        this.poller = new BlockPoller(api);
        this.events = events;
        this.clock = clock;
    }

    public void pollOnce() {
        List<Block> blocks;
        try {
            blocks = poller.poll();
        } catch (RuntimeException e) {
            poller.reset();
            log.warn("kaspa poll failed: {}", e.toString());
            transition("retrying");
            return;
        }
        transition("live");
        if (blocks.isEmpty()) return;
        long now = clock.millis();
        stats.record(blocks, now);
        for (Block block : blocks) events.publish("block", block);
        events.publish("stats", stats.snapshot(now));
    }

    public FeedStatus status() {
        return new FeedStatus(state);
    }

    public StatsView stats() {
        return stats.snapshot(clock.millis());
    }

    private void transition(String next) {
        if (next.equals(state)) return;
        state = next;
        events.publish("status", new FeedStatus(next));
    }
}
