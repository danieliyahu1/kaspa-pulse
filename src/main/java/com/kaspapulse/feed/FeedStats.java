package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import java.util.ArrayDeque;
import java.util.List;

/** Session counters plus a sliding window for the live blocks-per-second rate. */
public class FeedStats {
    static final long WINDOW_MS = 5_000;

    private final ArrayDeque<Long> arrivals = new ArrayDeque<>();
    private long blocks;
    private long txs;

    public synchronized void record(List<Block> newBlocks, long nowMs) {
        for (Block block : newBlocks) {
            blocks++;
            txs += block.txCount();
            arrivals.addLast(nowMs);
        }
        prune(nowMs);
    }

    public synchronized StatsView snapshot(long nowMs) {
        prune(nowMs);
        return new StatsView(blocks, txs, blocksPerSecond());
    }

    private double blocksPerSecond() {
        if (arrivals.size() < 2) return 0;
        long span = arrivals.getLast() - arrivals.getFirst();
        if (span <= 0) return 0;
        return (arrivals.size() - 1) * 1000.0 / span;
    }

    private void prune(long nowMs) {
        while (!arrivals.isEmpty() && arrivals.peekFirst() < nowMs - WINDOW_MS) arrivals.removeFirst();
    }
}
