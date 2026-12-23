package com.kaspapulse.wrpc;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class JdkWrpcConnectorTest {

    static class RecordingEvents implements WrpcFeed.Events {
        final List<String> messages = new ArrayList<>();
        int opened;
        int closed;

        @Override
        public void onOpen() {
            opened++;
        }

        @Override
        public void onMessage(String text) {
            messages.add(text);
        }

        @Override
        public void onClosed() {
            closed++;
        }
    }

    static class FakeWebSocket implements WebSocket {
        final List<String> sentText = new ArrayList<>();
        final List<Boolean> lastFlags = new ArrayList<>();
        final AtomicInteger requests = new AtomicInteger();

        @Override
        public CompletableFuture<WebSocket> sendText(CharSequence data, boolean last) {
            sentText.add(data.toString());
            lastFlags.add(last);
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public void request(long n) {
            requests.incrementAndGet();
        }

        @Override
        public CompletableFuture<WebSocket> sendBinary(java.nio.ByteBuffer data, boolean last) {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendPing(java.nio.ByteBuffer message) {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendPong(java.nio.ByteBuffer message) {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendClose(int statusCode, String reason) {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public String getSubprotocol() {
            return "";
        }

        @Override
        public boolean isOutputClosed() {
            return false;
        }

        @Override
        public boolean isInputClosed() {
            return false;
        }

        @Override
        public void abort() {}
    }

    private final RecordingEvents events = new RecordingEvents();
    private final FakeWebSocket socket = new FakeWebSocket();
    private final JdkWrpcConnector.Listener listener = new JdkWrpcConnector.Listener(events);

    @Test
    void onOpenSubscribesToBlockAddedAndReportsTheConnectionOpen() {
        listener.onOpen(socket);

        assertThat(events.opened).isEqualTo(1);
        assertThat(socket.sentText).hasSize(1);
        String sent = socket.sentText.getFirst();
        assertThat(sent)
                .startsWith("{\"id\":")
                .endsWith(",\"method\":\"subscribe\",\"params\":{\"BlockAdded\":{}}}");
        String id = sent.substring("{\"id\":".length(), sent.indexOf(','));
        assertThat(Long.parseLong(id)).isPositive();
        assertThat(socket.lastFlags).containsExactly(true);
        assertThat(socket.requests.get()).isEqualTo(1);
    }

    @Test
    void onTextDeliversACompleteMessageImmediately() {
        listener.onText(socket, "{\"method\":\"virtualDaaScoreChangedNotification\"}", true);

        assertThat(events.messages).containsExactly("{\"method\":\"virtualDaaScoreChangedNotification\"}");
        assertThat(socket.requests.get()).isEqualTo(1);
    }

    @Test
    void onTextReassemblesAFragmentedMessageBeforeDeliveringIt() {
        listener.onText(socket, "{\"method\":\"block", false);

        assertThat(events.messages).isEmpty();
        assertThat(socket.requests.get()).isEqualTo(1);

        listener.onText(socket, "AddedNotification\",\"params\":{}}", true);

        assertThat(events.messages).containsExactly("{\"method\":\"blockAddedNotification\",\"params\":{}}");
        assertThat(socket.requests.get()).isEqualTo(2);
    }

    @Test
    void onCloseReportsClosed() {
        listener.onClose(socket, 1000, "bye");

        assertThat(events.closed).isEqualTo(1);
    }

    @Test
    void onErrorReportsClosed() {
        listener.onError(socket, new IllegalStateException("boom"));

        assertThat(events.closed).isEqualTo(1);
    }
}
