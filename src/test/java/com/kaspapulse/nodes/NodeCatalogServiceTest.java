package com.kaspapulse.nodes;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class NodeCatalogServiceTest {
    private static final String URL = "https://kasnodes.com/network/geography";
    private final ObjectMapper json = new ObjectMapper();

    private static String fixture() throws IOException {
        try (InputStream in = NodeCatalogServiceTest.class.getResourceAsStream("/kasnodes-geography.html")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void fallsBackToTheBundledSnapshotWhenOffline() {
        NodeCatalogService service = new NodeCatalogService(json, url -> {
            throw new IllegalStateException("offline");
        }, URL);

        NodeCatalog catalog = service.current();

        assertThat(catalog.source()).isEqualTo("kasnodes.com");
        assertThat(catalog.count()).isGreaterThan(100);
        assertThat(catalog.nodes()).hasSize(catalog.count());
        assertThat(catalog.nodes().stream().map(Node::id).distinct()).hasSize(catalog.count());
        assertThat(catalog.count()).isGreaterThanOrEqualTo(catalog.places());
        assertThat(catalog.countries()).isEqualTo((int) catalog.nodes().stream().map(Node::cc).distinct().count());
    }

    @Test
    void refreshReplacesTheCatalogWithTheFetchedPage() throws IOException {
        NodeCatalogService service = new NodeCatalogService(json, url -> {
            try {
                return fixture();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, URL);

        service.refresh();

        NodeCatalog catalog = service.current();
        assertThat(catalog.places()).isGreaterThan(50);
        assertThat(catalog.count()).isEqualTo(catalog.nodes().stream().mapToInt(n -> 1).sum());
        assertThat(catalog.count()).isGreaterThan(100);
    }

    @Test
    void keepsThePreviousCatalogWhenRefreshFails() throws IOException {
        String[] page = {fixture()};
        NodeCatalogService service = new NodeCatalogService(json, url -> page[0], URL);
        service.refresh();
        NodeCatalog good = service.current();

        page[0] = null;
        service.refresh();

        assertThat(service.current()).isSameAs(good);
    }

    @Test
    void keepsThePreviousCatalogWhenThePageHasNoPlaces() throws IOException {
        String[] page = {fixture()};
        NodeCatalogService service = new NodeCatalogService(json, url -> page[0], URL);
        service.refresh();
        NodeCatalog good = service.current();

        page[0] = "<html></html>";
        service.refresh();

        assertThat(service.current()).isSameAs(good);
    }
}
