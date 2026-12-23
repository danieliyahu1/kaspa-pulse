package com.kaspapulse.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.kaspapulse.feed.FeedService;
import com.kaspapulse.kaspa.Block;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@AutoConfigureObservability
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"kaspa.wrpc.enabled=false", "management.server.port=0"})
class MetricsEndpointTest {
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Value("${local.management.port}")
    private int managementPort;

    @Autowired
    private FeedService feed;

    private HttpResponse<String> get(int targetPort, String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + targetPort + path))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void prometheusEndpointExposesHttpAndFeedMetrics() throws Exception {
        assertThat(get(port, "/api/nodes").statusCode()).isEqualTo(200);
        feed.onConnected();
        feed.onBlock(new Block("hash-1", 1, 1, 1_000, 2));

        HttpResponse<String> response = get(managementPort, "/actuator/prometheus");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("content-type").orElse("")).contains("text/plain");
        assertThat(response.body())
                .contains("kaspa_pulse_blocks_total{application=\"kaspa-pulse\"} 1.0")
                .contains("kaspa_pulse_transactions_total{application=\"kaspa-pulse\"} 2.0")
                .contains("kaspa_pulse_blocks_per_second{application=\"kaspa-pulse\"}")
                .contains("kaspa_pulse_wrpc_connected{application=\"kaspa-pulse\"} 0.0")
                .contains("kaspa_pulse_sse_subscribers{application=\"kaspa-pulse\"} 0.0")
                .contains("http_server_requests_seconds_count{application=\"kaspa-pulse\"")
                .contains("http_server_requests_seconds_bucket{application=\"kaspa-pulse\"")
                .contains("jvm_memory_used_bytes{application=\"kaspa-pulse\"");
    }

    @Test
    void healthAndReadinessProbesReportUp() throws Exception {
        assertThat(get(managementPort, "/actuator/health").body()).contains("\"status\":\"UP\"");
        assertThat(get(managementPort, "/actuator/health/readiness").body()).contains("\"status\":\"UP\"");
        assertThat(get(managementPort, "/actuator/health/liveness").body()).contains("\"status\":\"UP\"");
    }
}
