package com.kaspapulse.web;

import com.kaspapulse.feed.FeedService;
import com.kaspapulse.feed.StatsView;
import com.kaspapulse.nodes.NodeCatalog;
import com.kaspapulse.nodes.NodeCatalogService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class PulseController {
    private final NodeCatalogService nodes;
    private final FeedService feed;
    private final SsePublisher publisher;

    public PulseController(NodeCatalogService nodes, FeedService feed, SsePublisher publisher) {
        this.nodes = nodes;
        this.feed = feed;
        this.publisher = publisher;
    }

    @GetMapping("/nodes")
    public NodeCatalog nodes() {
        return nodes.current();
    }

    @GetMapping("/stats")
    public StatsView stats() {
        return feed.stats();
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        SseEmitter emitter = publisher.subscribe();
        publisher.send(emitter, "status", feed.status());
        publisher.send(emitter, "stats", feed.stats());
        return emitter;
    }
}
