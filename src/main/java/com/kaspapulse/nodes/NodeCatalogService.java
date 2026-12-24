package com.kaspapulse.nodes;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Holds the public-node catalog. The bundled snapshot answers immediately;
 * a scheduled refresh swaps in fresh data when kasnodes.com is reachable.
 */
@Service
public class NodeCatalogService {
    private static final Logger log = LoggerFactory.getLogger(NodeCatalogService.class);
    private static final String SNAPSHOT = "nodes-snapshot.json";
    private static final String SOURCE_NAME = "kasnodes.com";

    private final ObjectMapper json;
    private final PageFetcher fetcher;
    private final String sourceUrl;
    private volatile NodeCatalog current;

    public NodeCatalogService(
            ObjectMapper json,
            PageFetcher fetcher,
            @Value("${kaspa.nodes.source-url:https://kasnodes.com/network/geography}") String sourceUrl) {
        this.json = json;
        this.fetcher = fetcher;
        this.sourceUrl = sourceUrl;
    }

    public NodeCatalog current() {
        NodeCatalog catalog = current;
        if (catalog != null) return catalog;
        synchronized (this) {
            if (current == null) current = loadSnapshot();
            return current;
        }
    }

    /** One writer (the refresh job). Keeps the previous catalog on any failure. */
    public synchronized void refresh() {
        try {
            Geography geography = KasnodesPage.parseGeography(fetcher.fetch(sourceUrl));
            if (geography.places().isEmpty()) return;
            String updatedAt = geography.finishedAt() != null
                    ? geography.finishedAt()
                    : Instant.now().toString();
            current = NodeCatalog.fromGeography(geography, updatedAt, SOURCE_NAME, sourceUrl);
        } catch (RuntimeException e) {
            log.warn("node refresh failed, keeping previous catalog: {}", e.toString());
        }
    }

    private NodeCatalog loadSnapshot() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(SNAPSHOT)) {
            if (in == null) throw new IllegalStateException("bundled " + SNAPSHOT + " is missing");
            return json.readValue(in, NodeCatalog.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
