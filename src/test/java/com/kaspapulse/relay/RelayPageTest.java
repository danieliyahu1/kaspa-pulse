package com.kaspapulse.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RelayPageTest {
    private static String fixture() throws IOException {
        try (InputStream in = RelayPageTest.class.getResourceAsStream("/kasnodes-relay.html")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String pageWithPayload(String json) {
        String escaped = json.replaceAll("\\s*\\R\\s*", " ").replace("\\", "\\\\").replace("\"", "\\\"");
        return "<html><script>self.__next_f.push([1,\"" + escaped + "\"])</script></html>";
    }

    @Test
    void parsesCountriesAndWavesFromTheRealRelayPage() throws IOException {
        RelayPage.RelayData data = RelayPage.parse(fixture());

        assertThat(data.countries()).hasSizeGreaterThan(10);
        assertThat(data.countries()).allSatisfy(c -> {
            assertThat(c.cc()).hasSize(2);
            assertThat(c.name()).isNotBlank();
            assertThat(c.nodes()).isPositive();
            assertThat(c.completenessPct()).isBetween(0.0, 100.0);
        });

        assertThat(data.waves()).hasSize(10);
        assertThat(data.waves()).allSatisfy(w -> {
            assertThat(w.blockHash()).hasSize(64);
            assertThat(w.observedAt()).isNotBlank();
            assertThat(w.sensorId()).startsWith("sensor-");
            assertThat(w.totalAnnouncers()).isPositive();
            assertThat(w.originLat()).isBetween(-90.0, 90.0);
            assertThat(w.originLng()).isBetween(-180.0, 180.0);
            assertThat(w.hops()).isNotEmpty();
        });

        RelayHop first = data.waves().getFirst().hops().getFirst();
        assertThat(first.deltaMs()).isZero();
        assertThat(first.label()).isNotBlank();
        assertThat(first.countryCode()).hasSize(2);
    }

    @Test
    void parsesAnEscapedNextPayload() {
        String json = """
                {"countries":[{"name":"Testland","cc":"TL","nodes":3,"median_ms":12.5,"fast_pct":50,"p90_ms":40,"completeness_pct":98.5}],
                 "waves":[{"block_hash":"abc","observed_at":"2026-01-01T00:00:00Z","sensor_id":"sensor-nyc",
                   "total_announcers":2,"p50_ms":5,"p90_ms":9,"p99_ms":10,"within_100ms_pct":100,
                   "origin_region":"Europe","origin_lat":50.1,"origin_lng":8.7,
                   "hops":[{"label":"Testville, TL","country_code":"TL","lat":1.5,"lng":2.5,"delta_ms":0,"count":2}]}]}""";

        RelayPage.RelayData data = RelayPage.parse(pageWithPayload(json));

        assertThat(data.countries()).hasSize(1);
        assertThat(data.countries().getFirst().medianMs()).isEqualTo(12.5);
        assertThat(data.waves()).hasSize(1);
        RelayWave wave = data.waves().getFirst();
        assertThat(wave.blockHash()).isEqualTo("abc");
        assertThat(wave.sensorId()).isEqualTo("sensor-nyc");
        assertThat(wave.p50Ms()).isEqualTo(5.0);
        assertThat(wave.hops()).hasSize(1);
        assertThat(wave.hops().getFirst().count()).isEqualTo(2);
    }

    @Test
    void rejectsAPageWithoutRelayData() {
        assertThatThrownBy(() -> RelayPage.parse("<html></html>"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
