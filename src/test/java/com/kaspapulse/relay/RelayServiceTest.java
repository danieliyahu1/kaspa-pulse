package com.kaspapulse.relay;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RelayServiceTest {
    private static final String URL = "https://kasnodes.com/network/relay";
    private final ObjectMapper json = new ObjectMapper();

    private static String fixture() throws IOException {
        try (InputStream in = RelayServiceTest.class.getResourceAsStream("/kasnodes-relay.html")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private RelayService service(String page) {
        return new RelayService(json, url -> page, URL);
    }

    @Test
    void fallsBackToTheBundledSnapshotWhenOffline() {
        RelayService service = new RelayService(json, url -> {
            throw new IllegalStateException("offline");
        }, URL);

        RelaySnapshot snapshot = service.current();

        assertThat(snapshot.source()).isEqualTo("kasnodes.com");
        assertThat(snapshot.waves()).isNotEmpty();
        assertThat(snapshot.countries()).isNotEmpty();
    }

    @Test
    void refreshReplacesTheSnapshotWithTheFetchedPage() throws IOException {
        RelayService service = service(fixture());

        service.refresh();

        RelaySnapshot snapshot = service.current();
        assertThat(snapshot.sourceUrl()).isEqualTo(URL);
        assertThat(snapshot.waves()).hasSize(10);
        assertThat(snapshot.countries()).isNotEmpty();
    }

    @Test
    void keepsThePreviousSnapshotWhenRefreshFails() throws IOException {
        String[] page = {fixture()};
        RelayService service = new RelayService(json, url -> page[0], URL);
        service.refresh();
        RelaySnapshot good = service.current();

        page[0] = null;
        service.refresh();

        assertThat(service.current()).isSameAs(good);
    }

    @Test
    void keepsThePreviousSnapshotWhenThePageHasNoRelayData() throws IOException {
        String[] page = {fixture()};
        RelayService service = new RelayService(json, url -> page[0], URL);
        service.refresh();
        RelaySnapshot good = service.current();

        page[0] = "<html></html>";
        service.refresh();

        assertThat(service.current()).isSameAs(good);
    }
}
