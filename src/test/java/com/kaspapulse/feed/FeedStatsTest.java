package com.kaspapulse.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.kaspapulse.kaspa.Block;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedStatsTest {
    private final FeedStats stats = new FeedStats();

    private static Block block(int txCount) {
        return new Block("h", 1, 1, 1, txCount);
    }

    @Test
    void countsBlocksAndTransactions() {
        stats.record(List.of(block(2), block(3)), 1000);
        stats.record(List.of(block(1)), 1500);

        StatsView view = stats.snapshot(1500);

        assertThat(view.blocks()).isEqualTo(3);
        assertThat(view.txs()).isEqualTo(6);
    }

    @Test
    void computesBlocksPerSecondOverRecentWindow() {
        stats.record(List.of(block(1)), 1000);
        stats.record(List.of(block(1)), 2000);
        stats.record(List.of(block(1)), 3000);

        assertThat(stats.snapshot(3000).blocksPerSecond()).isCloseTo(1.0, within(1e-6));
        assertThat(stats.snapshot(9100).blocksPerSecond()).isZero();
    }

    @Test
    void rateIsZeroWithoutAtLeastTwoSamplesInWindow() {
        assertThat(stats.snapshot(0).blocksPerSecond()).isZero();

        stats.record(List.of(block(1), block(1)), 1000);

        assertThat(stats.snapshot(1000).blocksPerSecond()).isZero();
    }
}
