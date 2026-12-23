package com.kaspapulse.wrpc;

import com.kaspapulse.feed.FeedService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;

/**
 * Keeps a wRPC subscription to a public node alive and forwards every
 * blockAddedNotification to the FeedService. Driven by WrpcConnectionJob,
 * which calls ensureConnected() on a fixed tick.
 */
public class WrpcFeed {
    public interface Connector {
        Connection connect(String url, Events events) throws Exception;
    }

    public interface Connection {
        void close();
    }

    public interface Events {
        void onOpen();

        void onMessage(String text);

        void onClosed();
    }

    private final WrpcEndpoints endpoints;
    private final Connector connector;
    private final FeedService feed;
    private final Counter connects;
    private final Counter connectFailures;
    private volatile Connection connection;
    private volatile boolean open;

    public WrpcFeed(WrpcEndpoints endpoints, Connector connector, FeedService feed, MeterRegistry registry) {
        this.endpoints = endpoints;
        this.connector = connector;
        this.feed = feed;
        this.connects = Counter.builder("kaspa.pulse.wrpc.connects")
                .description("wRPC connection attempts")
                .register(registry);
        this.connectFailures = Counter.builder("kaspa.pulse.wrpc.connect.failures")
                .description("wRPC connection attempts that failed or found no endpoint")
                .register(registry);
        Gauge.builder("kaspa.pulse.wrpc.connected", this, f -> f.open ? 1 : 0)
                .description("1 when the wRPC block subscription is open")
                .register(registry);
    }

    public synchronized void ensureConnected() {
        if (open) return;
        Optional<String> url = endpoints.resolve();
        if (url.isEmpty()) {
            connectFailures.increment();
            feed.onDisconnected();
            return;
        }
        connects.increment();
        try {
            connection = connector.connect(url.get(), new Events() {
                @Override
                public void onOpen() {
                    open = true;
                    feed.onConnected();
                }

                @Override
                public void onMessage(String text) {
                    try {
                        WrpcProtocol.parseBlockAdded(text).ifPresent(feed::onBlock);
                    } catch (IllegalArgumentException ignored) {
                        // not a block notification we can use
                    }
                }

                @Override
                public void onClosed() {
                    markClosed();
                }
            });
        } catch (Exception e) {
            connectFailures.increment();
            markClosed();
        }
    }

    public synchronized void close() {
        Connection current = connection;
        connection = null;
        open = false;
        if (current != null) current.close();
    }

    private synchronized void markClosed() {
        open = false;
        connection = null;
        feed.onDisconnected();
    }
}
