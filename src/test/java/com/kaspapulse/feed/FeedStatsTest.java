package com.kaspapulse.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.kaspapulse.kaspa.Block;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedStatsTest {
    private final FeedStats stats = new FeedStats();

    private static Block block(long timestampMs, int txCount) {
        return new Block("h", 1, 1, timestampMs, txCount);
    }

    private static List<Block> blocks(long timestampMs, int count) {
        List<Block> list = new ArrayList<>();
        for (int i = 0; i < count; i++) list.add(block(timestampMs, 1));
        return list;
    }

    @Test
    void countsBlocksAndTransactions() {
        stats.record(List.of(block(1000, 2), block(1100, 3)));
        stats.record(List.of(block(2000, 1)));

        StatsView view = stats.snapshot();

        assertThat(view.blocks()).isEqualTo(3);
        assertThat(view.txs()).isEqualTo(6);
        assertThat(view.blocksPerSecond()).isCloseTo(3 / 5.0, within(1e-6));
    }

    @Test
    void steadyTenBlocksPerSecondReadsAsTen() {
        for (int second = 1; second <= 10; second++) {
            stats.record(blocks(second * 1000L, 10));
        }

        assertThat(stats.snapshot().blocksPerSecond()).isCloseTo(10.0, within(1e-6));
    }

    @Test
    void blocksOlderThanFiveSecondsOfBlockTimeArePruned() {
        stats.record(blocks(1000, 5));
        stats.record(List.of(block(6001, 1)));

        assertThat(stats.snapshot().blocksPerSecond()).isCloseTo(1 / 5.0, within(1e-6));
    }

    @Test
    void zeroWithoutSamples() {
        assertThat(stats.snapshot().blocksPerSecond()).isZero();
    }
}
