package com.kaspapulse.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.nodes.NodeCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdateNodesTest {
    private static String fixture() throws IOException {
        try (InputStream in = UpdateNodesTest.class.getResourceAsStream("/kasnodes-geography.html")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String pageWithEmptyPlaces() {
        return "<html><script>self.__next_f.push([1,\"\\\"places\\\":[]\"])</script></html>";
    }

    @Test
    void outputPathDefaultsToTheBundledSnapshot() {
        assertThat(UpdateNodes.outputPath(new String[0]))
                .isEqualTo("src/main/resources/nodes-snapshot.json");
    }

    @Test
    void outputPathUsesTheFirstArgumentWhenGiven() {
        assertThat(UpdateNodes.outputPath(new String[] {"/tmp/nodes.json", "ignored"}))
                .isEqualTo("/tmp/nodes.json");
    }

    @Test
    void fetchCatalogBuildsTheCatalogFromTheFetchedPage() throws IOException {
        NodeCatalog catalog = UpdateNodes.fetchCatalog(fixture());

        assertThat(catalog.source()).isEqualTo("kasnodes.com");
        assertThat(catalog.sourceUrl()).isEqualTo("https://kasnodes.com/network/geography");
        assertThat(catalog.updatedAt()).isNotBlank();
        assertThat(catalog.places()).isGreaterThan(50);
        assertThat(catalog.count()).isEqualTo(catalog.nodes().size()).isGreaterThan(100);
    }

    @Test
    void fetchCatalogRejectsAPageWithoutPlaces() {
        assertThatThrownBy(() -> UpdateNodes.fetchCatalog(pageWithEmptyPlaces()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("https://kasnodes.com/network/geography");
    }

    @Test
    void writePersistsPrettyPrintedCatalogJson(@TempDir Path dir) throws Exception {
        NodeCatalog catalog = UpdateNodes.fetchCatalog(fixture());
        Path out = dir.resolve("nodes-snapshot.json");

        UpdateNodes.write(catalog, out.toString());

        String content = Files.readString(out);
        assertThat(content).endsWith("\n");
        JsonNode json = new ObjectMapper().readTree(content);
        assertThat(json.path("source").asText()).isEqualTo("kasnodes.com");
        assertThat(json.path("count").asInt()).isEqualTo(catalog.count());
        assertThat(json.path("nodes")).hasSize(catalog.count());
    }
}
