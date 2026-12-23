package com.kaspapulse.feed;

import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import java.util.Comparator;
import java.util.List;

/**
 * Remembers the last accepted block and fetches what came after it.
 * Single writer: called only from the feed scheduler thread.
 */
public class BlockPoller {
    private final KaspaApi api;
    private String cursor;

    public BlockPoller(KaspaApi api) {
        this.api = api;
    }

    /** First call syncs to the sink; later calls return new accepted blocks, oldest first. */
    public List<Block> poll() {
        if (cursor == null) {
            cursor = api.sink().hash();
            return List.of();
        }
        List<Block> blocks = api.blocksAfter(cursor).stream()
                .sorted(Comparator.comparingLong(Block::daaScore))
                .toList();
        if (!blocks.isEmpty()) cursor = blocks.getLast().hash();
        return blocks;
    }

    /** Forget the cursor so the next poll re-syncs to the sink. */
    public void reset() {
        cursor = null;
    }

    public String cursor() {
        return cursor;
    }
}
