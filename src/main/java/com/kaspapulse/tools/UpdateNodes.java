package com.kaspapulse.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.nodes.KasnodesPage;
import com.kaspapulse.nodes.NodeCatalog;
import com.kaspapulse.nodes.Place;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/** Refreshes the bundled public-node snapshot. Run with: ./gradlew updateNodes */
public final class UpdateNodes {
    private static final String SOURCE_URL = "https://kasnodes.com/network/geography";
    private static final String DEFAULT_OUT = "src/main/resources/nodes-snapshot.json";

    private UpdateNodes() {}

    public static void main(String[] args) throws Exception {
        write(fetchCatalog(fetchPage()), outputPath(args));
    }

    static String outputPath(String[] args) {
        return args.length > 0 ? args[0] : DEFAULT_OUT;
    }

    static NodeCatalog fetchCatalog(String html) {
        List<Place> places = KasnodesPage.parsePlaces(html);
        if (places.isEmpty()) throw new IllegalStateException("no places found on " + SOURCE_URL);
        return NodeCatalog.fromPlaces(places, Instant.now().toString(), "kasnodes.com", SOURCE_URL);
    }

    static void write(NodeCatalog catalog, String out) throws Exception {
        String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(catalog);
        Files.writeString(Path.of(out), json + "\n");
        System.out.printf(
                "wrote %d nodes in %d places (%d countries) to %s%n",
                catalog.count(), catalog.places(), catalog.countries(), out);
    }

    private static String fetchPage() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(SOURCE_URL))
                .header("user-agent", "kaspa-pulse/updateNodes")
                .GET()
                .build();
        return HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString())
                .body();
    }
}
