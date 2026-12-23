package com.kaspapulse.feed;

import static org.assertj.core.api.Assertions.assertThat;

import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import com.kaspapulse.kaspa.Sink;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FeedServiceTest {
    record Published(String name, Object data) {}

    static class RecordingPublisher implements EventPublisher {
        final List<Published> events = new ArrayList<>();

        @Override
        public void publish(String name, Object data) {
            events.add(new Published(name, data));
        }

        List<Object> dataFor(String name) {
            return events.stream().filter(e -> e.name().equals(name)).map(Published::data).toList();
        }
    }

    static class FakeApi implements KaspaApi {
        Sink sink = new Sink("sink1", 100);
        List<Block> next = List.of();
        RuntimeException failure;

        @Override
        public Sink sink() {
            if (failure != null) throw failure;
            return sink;
        }

        @Override
        public List<Block> blocksAfter(String lowHash) {
            if (failure != null) throw failure;
            return next;
        }
    }

    private final FakeApi api = new FakeApi();
    private final RecordingPublisher publisher = new RecordingPublisher();
    private final Clock clock = Clock.fixed(Instant.ofEpochMilli(10_000), ZoneOffset.UTC);
    private final FeedService feed = new FeedService(api, publisher, clock);

    @Test
    void startsInConnectingState() {
        assertThat(feed.status()).isEqualTo(new FeedStatus("connecting"));
        assertThat(feed.stats().blocks()).isZero();
    }

    @Test
    void firstPollGoesLiveWithoutPublishingBlocks() {
        feed.pollOnce();

        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
        assertThat(publisher.events).containsExactly(new Published("status", new FeedStatus("live")));
    }

    @Test
    void publishesEveryNewAcceptedBlockAndUpdatedStats() {
        feed.pollOnce();
        api.next = List.of(
                new Block("h1", 101, 101, 1, 2),
                new Block("h2", 102, 102, 2, 3));

        feed.pollOnce();

        assertThat(publisher.dataFor("block"))
                .containsExactly(
                        new Block("h1", 101, 101, 1, 2),
                        new Block("h2", 102, 102, 2, 3));
        assertThat(publisher.dataFor("stats")).containsExactly(new StatsView(2, 5, 0.0));
        assertThat(feed.stats()).isEqualTo(new StatsView(2, 5, 0.0));
    }

    @Test
    void emptyPollDoesNotPublishAgain() {
        feed.pollOnce();
        publisher.events.clear();

        feed.pollOnce();

        assertThat(publisher.events).isEmpty();
    }

    @Test
    void failurePublishesRetryingOnceAndRecoversToLive() {
        feed.pollOnce();
        api.failure = new IllegalStateException("boom");

        feed.pollOnce();
        feed.pollOnce();

        assertThat(publisher.dataFor("status"))
                .containsExactly(new FeedStatus("live"), new FeedStatus("retrying"));
        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));

        api.failure = null;
        feed.pollOnce();

        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
        assertThat(publisher.dataFor("status"))
                .containsExactly(
                        new FeedStatus("live"), new FeedStatus("retrying"), new FeedStatus("live"));
    }

    @Test
    void recoversFromFailureByResyncingToSink() {
        feed.pollOnce();
        api.failure = new IllegalStateException("boom");
        feed.pollOnce();
        api.failure = null;
        api.sink = new Sink("sink2", 200);
        api.next = List.of(new Block("h3", 201, 201, 3, 1));

        feed.pollOnce();
        feed.pollOnce();

        assertThat(publisher.dataFor("block")).containsExactly(new Block("h3", 201, 201, 3, 1));
    }
}
