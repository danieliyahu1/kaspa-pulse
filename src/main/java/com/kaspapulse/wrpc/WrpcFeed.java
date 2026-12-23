package com.kaspapulse.wrpc;

import com.kaspapulse.feed.FeedService;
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
    private volatile Connection connection;
    private volatile boolean open;

    public WrpcFeed(WrpcEndpoints endpoints, Connector connector, FeedService feed) {
        this.endpoints = endpoints;
        this.connector = connector;
        this.feed = feed;
    }

    public synchronized void ensureConnected() {
        if (open) return;
        Optional<String> url = endpoints.resolve();
        if (url.isEmpty()) {
            feed.onDisconnected();
            return;
        }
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
