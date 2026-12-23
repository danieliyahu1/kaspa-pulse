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
    static class FakeApi implements KaspaApi {
        Sink sink = new Sink("sink1", 100);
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
    }

    @Test
    void secondPollFetchesFromTheSyncedSinkAndReturnsBlocksSortedOldestFirst() {
        poller.poll();
        api.sink = new Sink("sink2", 200);
        api.next = List.of(block("b2", 2), block("b1", 1));

        List<Block> got = poller.poll();

        assertThat(api.requestedLowHashes).containsExactly("sink1");
        assertThat(got).extracting(Block::hash).containsExactly("b1", "b2");
    }

    @Test
    void pollsFromTheSinkOfTwoPollsAgo() {
        poller.poll();
        for (int i = 2; i <= 5; i++) {
            api.sink = new Sink("sink" + i, i * 100L);
            poller.poll();
        }

        assertThat(api.requestedLowHashes).containsExactly("sink1", "sink1", "sink2", "sink3");
    }

    @Test
    void neverReturnsTheSameBlockTwice() {
        poller.poll();
        api.next = List.of(block("b1", 1), block("b2", 2));
        poller.poll();
        api.sink = new Sink("sink3", 300);
        api.next = List.of(block("b1", 1), block("b2", 2), block("b3", 3));

        List<Block> second = poller.poll();

        assertThat(second).extracting(Block::hash).containsExactly("b3");
    }

    @Test
    void resetForcesResyncToSinkAndAllowsOldBlocksAgain() {
        poller.poll();
        api.next = List.of(block("b1", 1));
        poller.poll();
        poller.reset();
        api.sink = new Sink("sink2", 200);
        api.next = List.of(block("b1", 1));

        assertThat(poller.poll()).isEmpty();
        List<Block> afterResync = poller.poll();

        assertThat(api.requestedLowHashes).containsExactly("sink1", "sink2");
        assertThat(afterResync).extracting(Block::hash).containsExactly("b1");
    }

    @Test
    void forgetsTheOldestHashesWhenTheSeenSetGrowsTooLarge() {
        poller.poll();
        List<Block> many = new ArrayList<>();
        for (int i = 0; i < 10_006; i++) many.add(block("b" + i, i));
        api.next = many;

        List<Block> first = poller.poll();
        api.sink = new Sink("sink3", 300);
        List<Block> second = poller.poll();

        assertThat(first).hasSize(10_006);
        assertThat(second).hasSize(5_000);
        assertThat(second.getFirst().hash()).isEqualTo("b0");
        assertThat(second.getLast().hash()).isEqualTo("b4999");
    }

    @Test
    void propagatesApiFailure() {
        api.failure = new IllegalStateException("boom");

        assertThatThrownBy(poller::poll).isInstanceOf(IllegalStateException.class);
    }
}
