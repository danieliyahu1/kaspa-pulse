package com.kaspapulse.relay;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.nodes.PageFetcher;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Holds the block-relay snapshot. The bundled snapshot answers immediately;
 * a scheduled refresh swaps in fresh measurements when kasnodes.com is reachable.
 */
@Service
public class RelayService {
    private static final Logger log = LoggerFactory.getLogger(RelayService.class);
    private static final String SNAPSHOT = "relay-snapshot.json";
    private static final String SOURCE_NAME = "kasnodes.com";

    private final ObjectMapper json;
    private final PageFetcher fetcher;
    private final String sourceUrl;
    private volatile RelaySnapshot current;

    public RelayService(
            ObjectMapper json,
            PageFetcher fetcher,
            @Value("${kaspa.relay.source-url:https://kasnodes.com/network/relay}") String sourceUrl) {
        this.json = json;
        this.fetcher = fetcher;
        this.sourceUrl = sourceUrl;
    }

    public RelaySnapshot current() {
        RelaySnapshot snapshot = current;
        if (snapshot != null) return snapshot;
        synchronized (this) {
            if (current == null) current = loadSnapshot();
            return current;
        }
    }

    /** One writer (the refresh job). Keeps the previous snapshot on any failure. */
    public synchronized void refresh() {
        try {
            RelayPage.RelayData data = RelayPage.parse(fetcher.fetch(sourceUrl));
            if (data.waves().isEmpty() && data.countries().isEmpty()) return;
            current = new RelaySnapshot(
                    SOURCE_NAME, sourceUrl, Instant.now().toString(), data.countries(), data.waves());
        } catch (RuntimeException e) {
            log.warn("relay refresh failed, keeping previous snapshot: {}", e.toString());
        }
    }

    private RelaySnapshot loadSnapshot() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(SNAPSHOT)) {
            if (in == null) throw new IllegalStateException("bundled " + SNAPSHOT + " is missing");
            return json.readValue(in, RelaySnapshot.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
