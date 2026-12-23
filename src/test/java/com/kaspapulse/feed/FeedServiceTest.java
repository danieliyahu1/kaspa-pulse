package com.kaspapulse.feed;

import static org.assertj.core.api.Assertions.assertThat;

import com.kaspapulse.kaspa.Block;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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

    private final RecordingPublisher publisher = new RecordingPublisher();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final FeedService feed = new FeedService(publisher, registry);

    @Test
    void startsInConnectingState() {
        assertThat(feed.status()).isEqualTo(new FeedStatus("connecting"));
        assertThat(feed.stats().blocks()).isZero();
    }

    @Test
    void connectedPublishesStatusLiveOnlyOnce() {
        feed.onConnected();
        feed.onConnected();

        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
        assertThat(publisher.events).containsExactly(new Published("status", new FeedStatus("live")));
    }

    @Test
    void everyAcceptedBlockIsPublishedAndCounted() {
        feed.onConnected();
        feed.onBlock(new Block("h1", 101, 101, 1000, 2));
        feed.onBlock(new Block("h2", 102, 102, 1100, 3));

        assertThat(publisher.dataFor("block"))
                .containsExactly(
                        new Block("h1", 101, 101, 1000, 2),
                        new Block("h2", 102, 102, 1100, 3));
        assertThat(publisher.dataFor("stats")).containsExactly(new StatsView(1, 2, 0.2), new StatsView(2, 5, 0.4));
        assertThat(feed.stats()).isEqualTo(new StatsView(2, 5, 0.4));
        assertThat(registry.get("kaspa.pulse.blocks").counter().count()).isEqualTo(2);
        assertThat(registry.get("kaspa.pulse.transactions").counter().count()).isEqualTo(5);
    }

    @Test
    void disconnectPublishesRetryingOnceAndReconnectGoesLive() {
        feed.onConnected();
        feed.onDisconnected();
        feed.onDisconnected();

        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));
        assertThat(publisher.dataFor("status"))
                .containsExactly(new FeedStatus("live"), new FeedStatus("retrying"));

        feed.onConnected();

        assertThat(publisher.dataFor("status"))
                .containsExactly(new FeedStatus("live"), new FeedStatus("retrying"), new FeedStatus("live"));
    }

    @Test
    void aFailedFirstConnectionReportsRetrying() {
        feed.onDisconnected();

        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));
        assertThat(publisher.dataFor("status")).containsExactly(new FeedStatus("retrying"));
    }
}
