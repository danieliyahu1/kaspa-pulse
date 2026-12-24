package com.kaspapulse.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kaspapulse.feed.FeedService;
import com.kaspapulse.kaspa.Block;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"kaspa.wrpc.enabled=false"})
@AutoConfigureMockMvc
class PulseControllerTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private FeedService feed;

    @Test
    void servesTheNodeCatalog() throws Exception {
        mvc.perform(get("/api/nodes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("kasnodes.com"))
                .andExpect(jsonPath("$.count").value(Matchers.greaterThan(100)))
                .andExpect(jsonPath("$.nodes[0].lat").isNumber())
                .andExpect(jsonPath("$.nodes[0].lng").isNumber())
                .andExpect(jsonPath("$.countryStats.length()").value(Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.providers.length()").value(Matchers.greaterThan(0)));
    }

    @Test
    void servesTheRelaySnapshot() throws Exception {
        mvc.perform(get("/api/relay"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("kasnodes.com"))
                .andExpect(jsonPath("$.waves.length()").value(Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.waves[0].hops[0].lat").isNumber())
                .andExpect(jsonPath("$.countries[0].medianMs").isNumber());
    }

    @Test
    void servesStats() throws Exception {
        mvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.blocks").isNumber())
                .andExpect(jsonPath("$.txs").isNumber())
                .andExpect(jsonPath("$.blocksPerSecond").isNumber());
    }

    @Test
    void streamsStatusStatsAndBlockEventsOverSse() throws Exception {
        MvcResult stream = mvc.perform(get("/api/events").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();

        feed.onConnected();
        feed.onBlock(new Block("block-hash-1", 2, 2, 1234, 3));

        String body = stream.getResponse().getContentAsString();
        assertThat(body)
                .contains("event:status")
                .contains("event:stats")
                .contains("event:block")
                .contains("\"hash\":\"block-hash-1\"");
    }

    @Test
    void servesTheFrontendPage() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
    }
}
