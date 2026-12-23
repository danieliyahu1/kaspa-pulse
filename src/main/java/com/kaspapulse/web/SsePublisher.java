package com.kaspapulse.web;

import com.kaspapulse.feed.EventPublisher;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Fan-out of server events to every open browser stream. */
@Component
public class SsePublisher implements EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(SsePublisher.class);

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    public SsePublisher(MeterRegistry registry) {
        Gauge.builder("kaspa.pulse.sse.subscribers", emitters, List::size)
                .description("Currently open browser event streams")
                .register(registry);
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));
        return emitter;
    }

    @Override
    public void publish(String name, Object data) {
        for (SseEmitter emitter : emitters) {
            send(emitter, name, data);
        }
    }

    /** Sends one event; also used for the initial status/stats burst on subscribe. */
    public void send(SseEmitter emitter, String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            log.debug("dropping SSE client: {}", e.toString());
            emitters.remove(emitter);
        }
    }
}
