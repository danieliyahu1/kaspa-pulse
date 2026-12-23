package com.kaspapulse.wrpc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ThreadLocalRandom;

/** Opens a wRPC JSON WebSocket with the JDK client and subscribes to BlockAdded. */
public class JdkWrpcConnector implements WrpcFeed.Connector {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @Override
    public WrpcFeed.Connection connect(String url, WrpcFeed.Events events) {
        WebSocket socket = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build()
                .newWebSocketBuilder()
                .connectTimeout(TIMEOUT)
                .buildAsync(URI.create(url), new Listener(events))
                .join();
        return socket::abort;
    }

    /** Package-private so tests can drive the WebSocket callbacks without a socket. */
    static final class Listener implements WebSocket.Listener {
        private final WrpcFeed.Events events;
        private final StringBuilder fragment = new StringBuilder();

        Listener(WrpcFeed.Events events) {
            this.events = events;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            long id = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
            webSocket.sendText(WrpcProtocol.subscribeMessage(id), true);
            events.onOpen();
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            fragment.append(data);
            if (last) {
                String message = fragment.toString();
                fragment.setLength(0);
                events.onMessage(message);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            events.onClosed();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            events.onClosed();
        }
    }
}
