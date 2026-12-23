package com.kaspapulse.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import com.kaspapulse.kaspa.Sink;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BlockPollerTest {
    private static final Sink SINK = new Sink("sink1", 100);

    static class FakeApi implements KaspaApi {
        Sink sink = SINK;
        List<Block> next = List.of();
        List<String> requestedLowHashes = new ArrayList<>();
        RuntimeException failure;

        @Override
        public Sink sink() {
            if (failure != null) throw failure;
            return sink;
        }

        @Override
        public List<Block> blocksAfter(String lowHash) {
            requestedLowHashes.add(lowHash);
            if (failure != null) throw failure;
            return next;
        }
    }

    private static Block block(String hash, long daaScore) {
        return new Block(hash, daaScore, daaScore, 1_700_000_000_000L + daaScore, 1);
    }

    private final FakeApi api = new FakeApi();
    private final BlockPoller poller = new BlockPoller(api);

    @Test
    void firstPollSyncsToSinkWithoutFetchingBlocks() {
        assertThat(poller.poll()).isEmpty();
        assertThat(api.requestedLowHashes).isEmpty();
        assertThat(poller.cursor()).isEqualTo("sink1");
    }

    @Test
    void returnsNewBlocksSortedOldestFirst() {
        poller.poll();
        api.next = List.of(block("b2", 2), block("b1", 1));

        List<Block> got = poller.poll();

        assertThat(api.requestedLowHashes).containsExactly("sink1");
        assertThat(got).extracting(Block::hash).containsExactly("b1", "b2");
    }

    @Test
    void advancesCursorToNewestBlock() {
        poller.poll();
        api.next = List.of(block("b1", 1), block("b2", 2));

        poller.poll();
        api.next = List.of();
        poller.poll();

        assertThat(api.requestedLowHashes).containsExactly("sink1", "b2");
    }

    @Test
    void resetForcesResyncToSink() {
        poller.poll();
        poller.reset();
        api.sink = new Sink("sink2", 200);

        assertThat(poller.poll()).isEmpty();
        assertThat(poller.cursor()).isEqualTo("sink2");
        assertThat(api.requestedLowHashes).isEmpty();
    }

    @Test
    void propagatesApiFailure() {
        api.failure = new IllegalStateException("boom");
        assertThatThrownBy(poller::poll).isInstanceOf(IllegalStateException.class);
    }
}
