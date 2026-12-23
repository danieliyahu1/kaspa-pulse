package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import java.util.ArrayDeque;
import java.util.List;

/**
 * Session counters plus a five-second sliding window over block timestamps
 * for the live blocks-per-second rate. Using block time (not arrival time)
 * keeps the rate honest when blocks arrive in batches.
 */
public class FeedStats {
    static final long WINDOW_MS = 5_000;

    private final ArrayDeque<Long> arrivals = new ArrayDeque<>();
    private long blocks;
    private long txs;

    public synchronized void record(List<Block> newBlocks) {
        for (Block block : newBlocks) {
            blocks++;
            txs += block.txCount();
            arrivals.addLast(block.timestamp());
        }
        prune();
    }

    public synchronized StatsView snapshot() {
        prune();
        return new StatsView(blocks, txs, arrivals.size() / (WINDOW_MS / 1000.0));
    }

    private void prune() {
        if (arrivals.isEmpty()) return;
        long cutoff = arrivals.peekLast() - WINDOW_MS;
        while (!arrivals.isEmpty() && arrivals.peekFirst() <= cutoff) arrivals.removeFirst();
    }
}
