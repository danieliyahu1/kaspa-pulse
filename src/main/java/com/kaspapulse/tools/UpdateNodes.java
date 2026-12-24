package com.kaspapulse.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.nodes.Geography;
import com.kaspapulse.nodes.KasnodesPage;
import com.kaspapulse.nodes.NodeCatalog;
import com.kaspapulse.relay.RelayPage;
import com.kaspapulse.relay.RelaySnapshot;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Refreshes the bundled public-node and block-relay snapshots. Run with: ./gradlew updateNodes */
public final class UpdateNodes {
    private static final String SOURCE_URL = "https://kasnodes.com/network/geography";
    private static final String RELAY_URL = "https://kasnodes.com/network/relay";
    private static final String DEFAULT_OUT = "src/main/resources/nodes-snapshot.json";
    private static final String DEFAULT_RELAY_OUT = "src/main/resources/relay-snapshot.json";

    private UpdateNodes() {}

    public static void main(String[] args) throws Exception {
        write(fetchCatalog(fetchPage(SOURCE_URL)), outputPath(args));
        writeRelay(fetchRelay(fetchPage(RELAY_URL)), relayOutputPath(args));
    }

    static String outputPath(String[] args) {
        return args.length > 0 ? args[0] : DEFAULT_OUT;
    }

    static String relayOutputPath(String[] args) {
        return args.length > 1 ? args[1] : DEFAULT_RELAY_OUT;
    }

    static NodeCatalog fetchCatalog(String html) {
        Geography geography = KasnodesPage.parseGeography(html);
        if (geography.places().isEmpty()) {
            throw new IllegalStateException("no places found on " + SOURCE_URL);
        }
        return NodeCatalog.fromGeography(geography, Instant.now().toString(), "kasnodes.com", SOURCE_URL);
    }

    static RelaySnapshot fetchRelay(String html) {
        RelayPage.RelayData data = RelayPage.parse(html);
        if (data.waves().isEmpty() && data.countries().isEmpty()) {
            throw new IllegalStateException("no relay data found on " + RELAY_URL);
        }
        return new RelaySnapshot(
                "kasnodes.com", RELAY_URL, Instant.now().toString(), data.countries(), data.waves());
    }

    static void write(NodeCatalog catalog, String out) throws Exception {
        String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(catalog);
        Files.writeString(Path.of(out), json + "\n");
        System.out.printf(
                "wrote %d nodes in %d places (%d countries) to %s%n", catalog.count(), catalog.places(), catalog.countries(), out);
    }

    static void writeRelay(RelaySnapshot relay, String out) throws Exception {
        String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(relay);
        Files.writeString(Path.of(out), json + "\n");
        System.out.printf(
                "wrote %d relay countries and %d waves to %s%n", relay.countries().size(), relay.waves().size(), out);
    }

    private static String fetchPage(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("user-agent", "kaspa-pulse/updateNodes")
                .GET()
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString())
                .body();
    }
}
