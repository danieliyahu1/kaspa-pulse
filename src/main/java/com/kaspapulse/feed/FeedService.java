package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;

/**
 * Feed state for the session: tracks the stream status, counts blocks, and
 * publishes every accepted block to the subscribers.
 */
@Service
public class FeedService {
    private final FeedStats stats = new FeedStats();
    private final EventPublisher events;
    private final Counter blocks;
    private final Counter transactions;
    private volatile String state = "connecting";

    public FeedService(EventPublisher events, MeterRegistry registry) {
        this.events = events;
        this.blocks = Counter.builder("kaspa.pulse.blocks")
                .description("Accepted blocks published to subscribers")
                .register(registry);
        this.transactions = Counter.builder("kaspa.pulse.transactions")
                .description("Transactions contained in accepted blocks")
                .register(registry);
        Gauge.builder("kaspa.pulse.blocks.per.second", stats, s -> s.snapshot().blocksPerSecond())
                .description("Accepted blocks per second over the last five seconds of block time")
                .register(registry);
    }

    public void onConnected() {
        transition("live");
    }

    public void onDisconnected() {
        transition("retrying");
    }

    public void onBlock(Block block) {
        stats.record(block);
        blocks.increment();
        transactions.increment(block.txCount());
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
