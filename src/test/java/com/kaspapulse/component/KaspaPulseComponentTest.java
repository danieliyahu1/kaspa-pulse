package com.kaspapulse.component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.kaspapulse.feed.StatsView;
import com.kaspapulse.nodes.NodeCatalog;
import com.kaspapulse.nodes.NodeCatalogService;
import com.kaspapulse.nodes.PageFetcher;
import com.kaspapulse.wrpc.WrpcFeed;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Component test: boots the whole application on a real HTTP port and drives it
 * like a user/browser. Only the external systems are mocked: the node
 * directory fetch and the wRPC connector.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("component-test")
@AutoConfigureObservability
class KaspaPulseComponentTest {
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Value("${local.management.port}")
    private int managementPort;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private NodeCatalogService nodeCatalogService;

    @Autowired
    private WrpcFeed wrpcFeed;

    @MockitoBean
    private PageFetcher pageFetcher;

    @MockitoBean
    private WrpcFeed.Connector connector;

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private String managementUrl(String path) {
        return "http://localhost:" + managementPort + path;
    }

    private HttpResponse<String> get(String fullUrl) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(fullUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String read(String resource) throws IOException {
        try (InputStream in = KaspaPulseComponentTest.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("fixture missing: " + resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String awaitLines(List<String> lines, String marker) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            String body;
            synchronized (lines) {
                body = String.join("\n", lines);
            }
            if (body.contains(marker)) return body;
            Thread.sleep(50);
        }
        synchronized (lines) {
            return String.join("\n", lines);
        }
    }

    @Test
    void servesThePageStaticAssetsAndBundledNodeCatalog() throws Exception {
        ResponseEntity<String> page = rest.getForEntity(url("/"), String.class);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("Kaspa Pulse").contains("/app.bundle.js").contains("id=\"globe\"");

        ResponseEntity<byte[]> bundle = rest.getForEntity(url("/app.bundle.js"), byte[].class);
        assertThat(bundle.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(bundle.getBody()).hasSizeGreaterThan(100_000);

        ResponseEntity<byte[]> texture = rest.getForEntity(url("/earth-night.jpg"), byte[].class);
        assertThat(texture.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(texture.getBody()).hasSizeGreaterThan(100_000);

        ResponseEntity<NodeCatalog> response = rest.getForEntity(url("/api/nodes"), NodeCatalog.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        NodeCatalog catalog = response.getBody();
        assertThat(catalog).isNotNull();
        assertThat(catalog.source()).isEqualTo("kasnodes.com");
        assertThat(catalog.count()).isEqualTo(catalog.nodes().size()).isGreaterThan(100);
        assertThat(catalog.nodes().getFirst().lat()).isBetween(-90.0, 90.0);
        assertThat(catalog.nodes().getFirst().lng()).isBetween(-180.0, 180.0);
    }

    @Test
    void refreshesTheCatalogFromTheNodeDirectoryAndKeepsItWhenTheFetchFails() throws Exception {
        when(pageFetcher.fetch(anyString())).thenReturn(read("/kasnodes-geography.html"));

        nodeCatalogService.refresh();
        NodeCatalog catalog = rest.getForObject(url("/api/nodes"), NodeCatalog.class);
        assertThat(catalog).isNotNull();
        assertThat(catalog.places()).isGreaterThan(50);
        assertThat(catalog.count()).isEqualTo(catalog.nodes().size()).isGreaterThan(100);

        when(pageFetcher.fetch(anyString())).thenThrow(new IllegalStateException("offline"));
        nodeCatalogService.refresh();

        NodeCatalog afterFailure = rest.getForObject(url("/api/nodes"), NodeCatalog.class);
        assertThat(afterFailure).isNotNull();
        assertThat(afterFailure.count()).isEqualTo(catalog.count());
    }

    @Test
    void deliversWrpcBlocksAsSseEventsAndExposesMetricsAndHealth() throws Exception {
        List<WrpcFeed.Events> events = new ArrayList<>();
        when(connector.connect(anyString(), any(WrpcFeed.Events.class))).thenAnswer(invocation -> {
            events.add(invocation.getArgument(1));
            return (WrpcFeed.Connection) () -> {};
        });

        HttpRequest streamRequest = HttpRequest.newBuilder(URI.create(url("/api/events")))
                .header("Accept", "text/event-stream")
                .GET()
                .build();
        HttpResponse<Stream<String>> stream = http.send(streamRequest, HttpResponse.BodyHandlers.ofLines());
        assertThat(stream.statusCode()).isEqualTo(200);
        assertThat(stream.headers().firstValue("content-type").orElse("")).startsWith("text/event-stream");
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        Thread reader = new Thread(() -> stream.body().forEach(lines::add));
        reader.setDaemon(true);
        reader.start();

        wrpcFeed.ensureConnected();
        assertThat(events).hasSize(1);
        events.getFirst().onOpen();
        events.getFirst().onMessage(read("/wrpc-block-added-notification.json"));

        String body = awaitLines(lines, "\"blocks\":1,\"txs\":1");
        assertThat(body).contains("event:status").contains("\"state\":\"live\"");
        assertThat(body)
                .contains("event:block")
                .contains("dfc922d3757c619b2fbcd6d0c799d044fe6a64569a1fe4810ad0f4c2886af4c0");
        assertThat(body).contains("event:stats").contains("\"blocks\":1,\"txs\":1");

        StatsView stats = rest.getForObject(url("/api/stats"), StatsView.class);
        assertThat(stats).isNotNull();
        assertThat(stats.blocks()).isEqualTo(1);
        assertThat(stats.txs()).isEqualTo(1);

        HttpResponse<String> metrics = get(managementUrl("/actuator/prometheus"));
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body())
                .contains("kaspa_pulse_blocks_total{application=\"kaspa-pulse\"} 1.0")
                .contains("kaspa_pulse_transactions_total{application=\"kaspa-pulse\"} 1.0")
                .contains("kaspa_pulse_wrpc_connected{application=\"kaspa-pulse\"} 1.0")
                .contains("kaspa_pulse_sse_subscribers{application=\"kaspa-pulse\"} 1.0")
                .contains("http_server_requests_seconds_count{application=\"kaspa-pulse\"");

        assertThat(get(managementUrl("/actuator/health/readiness")).body()).contains("\"status\":\"UP\"");

        wrpcFeed.close();
        stream.body().close();
    }
}
