package com.kaspapulse.wrpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.kaspapulse.feed.EventPublisher;
import com.kaspapulse.feed.FeedService;
import com.kaspapulse.feed.FeedStatus;
import com.kaspapulse.feed.StatsView;
import com.kaspapulse.kaspa.Block;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WrpcFeedTest {
    static class RecordingPublisher implements EventPublisher {
        final List<String> names = new ArrayList<>();
        final List<Object> data = new ArrayList<>();

        @Override
        public void publish(String name, Object payload) {
            names.add(name);
            data.add(payload);
        }

        List<Object> dataFor(String name) {
            List<Object> out = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                if (names.get(i).equals(name)) out.add(data.get(i));
            }
            return out;
        }
    }

    static class FakeConnection implements WrpcFeed.Connection {
        WrpcFeed.Events events;
        boolean closed;

        @Override
        public void close() {
            closed = true;
        }
    }

    static class FakeConnector implements WrpcFeed.Connector {
        final List<String> urls = new ArrayList<>();
        final List<FakeConnection> connections = new ArrayList<>();
        RuntimeException failure;

        @Override
        public WrpcFeed.Connection connect(String url, WrpcFeed.Events events) {
            urls.add(url);
            if (failure != null) throw failure;
            FakeConnection connection = new FakeConnection();
            connection.events = events;
            connections.add(connection);
            return connection;
        }
    }

    private final RecordingPublisher publisher = new RecordingPublisher();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final FeedService feed = new FeedService(publisher, registry);
    private final FakeConnector connector = new FakeConnector();

    private WrpcFeed feedWith(Optional<String> url) {
        WrpcEndpoints endpoints = new WrpcEndpoints(null, null, url.orElse(""), List.of()) {
            @Override
            public Optional<String> resolve() {
                return url;
            }
        };
        return new WrpcFeed(endpoints, connector, feed, registry);
    }

    @Test
    void connectsToTheResolvedUrlAndGoesLiveOnOpen() {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node/kaspa/mainnet/wrpc/json"));

        wrpc.ensureConnected();
        connector.connections.getFirst().events.onOpen();

        assertThat(connector.urls).containsExactly("wss://node/kaspa/mainnet/wrpc/json");
        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
    }

    @Test
    void anOpenConnectionIsNotReopened() {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));
        wrpc.ensureConnected();
        connector.connections.getFirst().events.onOpen();

        wrpc.ensureConnected();

        assertThat(connector.urls).hasSize(1);
    }

    @Test
    void blockAddedNotificationBecomesABlockEventAndStats() throws IOException {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));
        wrpc.ensureConnected();
        WrpcFeed.Events events = connector.connections.getFirst().events;
        events.onOpen();

        events.onMessage(WrpcProtocolTest.fixture());

        assertThat(publisher.dataFor("block"))
                .containsExactly(new Block(
                        "dfc922d3757c619b2fbcd6d0c799d044fe6a64569a1fe4810ad0f4c2886af4c0",
                        626307377,
                        624189528,
                        1798051818719L,
                        1));
        assertThat(publisher.dataFor("stats")).containsExactly(new StatsView(1, 1, 0.2));
    }

    @Test
    void ignoresAcksOtherNotificationsAndGarbage() {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));
        wrpc.ensureConnected();
        WrpcFeed.Events events = connector.connections.getFirst().events;
        events.onOpen();

        events.onMessage("{\"id\":1,\"method\":\"subscribe\",\"params\":{\"id\":46396}}");
        events.onMessage("not json");
        events.onMessage("{\"method\":\"virtualDaaScoreChangedNotification\",\"params\":{}}");

        assertThat(publisher.dataFor("block")).isEmpty();
        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
    }

    @Test
    void closingTheSocketReportsRetryingAndTheNextTickReconnects() {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));
        wrpc.ensureConnected();
        connector.connections.getFirst().events.onOpen();

        connector.connections.getFirst().events.onClosed();

        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));

        wrpc.ensureConnected();

        assertThat(connector.urls).hasSize(2);
    }

    @Test
    void unresolvableEndpointReportsRetryingWithoutConnecting() {
        WrpcFeed wrpc = feedWith(Optional.empty());

        wrpc.ensureConnected();

        assertThat(connector.urls).isEmpty();
        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));
    }

    @Test
    void connectFailureReportsRetryingAndIsRetriedLater() {
        connector.failure = new IllegalStateException("refused");
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));

        wrpc.ensureConnected();

        assertThat(feed.status()).isEqualTo(new FeedStatus("retrying"));

        connector.failure = null;
        wrpc.ensureConnected();

        assertThat(connector.urls).hasSize(2);
        connector.connections.getFirst().events.onOpen();
        assertThat(feed.status()).isEqualTo(new FeedStatus("live"));
    }

    @Test
    void closeAbortsTheOpenConnection() {
        WrpcFeed wrpc = feedWith(Optional.of("wss://node"));
        wrpc.ensureConnected();
        FakeConnection real = connector.connections.getFirst();
        real.events.onOpen();

        wrpc.close();

        assertThat(real.closed).isTrue();
    }
}
