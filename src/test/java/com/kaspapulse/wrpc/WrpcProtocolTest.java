package com.kaspapulse.wrpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kaspapulse.kaspa.Block;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WrpcProtocolTest {
    static String fixture() throws IOException {
        try (InputStream in = WrpcProtocolTest.class.getResourceAsStream("/wrpc-block-added-notification.json")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void buildsTheSubscribeRequest() {
        assertThat(WrpcProtocol.subscribeMessage(7))
                .isEqualTo("{\"id\":7,\"method\":\"subscribe\",\"params\":{\"BlockAdded\":{}}}");
    }

    @Test
    void parsesARealBlockAddedNotification() throws IOException {
        assertThat(WrpcProtocol.parseBlockAdded(fixture()))
                .contains(new Block(
                        "dfc922d3757c619b2fbcd6d0c799d044fe6a64569a1fe4810ad0f4c2886af4c0",
                        626307377,
                        624189528,
                        1798051818719L,
                        1));
    }

    @Test
    void ignoresTheSubscribeAcknowledgement() {
        assertThat(WrpcProtocol.parseBlockAdded(
                        "{\"id\":1,\"method\":\"subscribe\",\"params\":{\"id\":46396}}"))
                .isEmpty();
    }

    @Test
    void ignoresOtherNotifications() {
        assertThat(WrpcProtocol.parseBlockAdded(
                        "{\"method\":\"virtualDaaScoreChangedNotification\",\"params\":{\"virtualDaaScore\":1}}"))
                .isEmpty();
    }

    @Test
    void rejectsInvalidJson() {
        assertThatThrownBy(() -> WrpcProtocol.parseBlockAdded("not json"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
