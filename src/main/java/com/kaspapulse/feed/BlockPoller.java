package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import com.kaspapulse.kaspa.Sink;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks the network's accepted blocks between polls.
 *
 * <p>Each poll reads the current sink and asks for the blocks after the sink of two
 * polls ago. The lag catches blocks that were mined in parallel with the previous
 * sink; the seen-set drops the overlap between consecutive answers.
 *
 * <p>Single writer: called only from the feed scheduler thread.
 */
public class BlockPoller {
    private static final int SINK_HISTORY = 3;
    private static final int SEEN_LIMIT = 10_000;
    private static final int SEEN_KEEP = 5_000;

    private final KaspaApi api;
    private final Deque<String> sinks = new ArrayDeque<>();
    private final Set<String> seen = new LinkedHashSet<>();
    private boolean synced;

    public BlockPoller(KaspaApi api) {
        this.api = api;
    }

    /** First call syncs to the current sink; later calls return the never-seen blocks, oldest first. */
    public List<Block> poll() {
        Sink sink = api.sink();
        if (!synced) {
            synced = true;
            sinks.clear();
            seen.clear();
            sinks.addLast(sink.hash());
            return List.of();
        }
        sinks.addLast(sink.hash());
        if (sinks.size() > SINK_HISTORY) sinks.removeFirst();

        List<Block> blocks = api.blocksAfter(sinks.peekFirst()).stream()
                .sorted(Comparator.comparingLong(Block::daaScore))
                .toList();
        List<Block> fresh = blocks.stream().filter(b -> remember(b.hash())).toList();
        if (seen.size() > SEEN_LIMIT) pruneSeen();
        return fresh;
    }

    /** Forget everything so the next poll re-syncs to the sink. */
    public void reset() {
        synced = false;
        sinks.clear();
        seen.clear();
    }

    private boolean remember(String hash) {
        return seen.add(hash);
    }

    private void pruneSeen() {
        Iterator<String> oldest = seen.iterator();
        for (int i = 0; i < SEEN_KEEP && oldest.hasNext(); i++) {
            oldest.next();
            oldest.remove();
        }
    }
}
