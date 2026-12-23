package com.kaspapulse.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kaspapulse.feed.FeedService;
import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaApi;
import com.kaspapulse.kaspa.Sink;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {"kaspa.feed.enabled=false", "kaspa.nodes.refresh-enabled=false"})
@AutoConfigureMockMvc
class PulseControllerTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private FeedService feed;

    @MockitoBean
    private KaspaApi api;

    @Test
    void servesTheNodeCatalog() throws Exception {
        mvc.perform(get("/api/nodes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("kasnodes.com"))
                .andExpect(jsonPath("$.count").value(Matchers.greaterThan(100)))
                .andExpect(jsonPath("$.nodes[0].lat").isNumber())
                .andExpect(jsonPath("$.nodes[0].lng").isNumber());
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

        when(api.sink()).thenReturn(new Sink("sink1", 1));
        feed.pollOnce();
        when(api.blocksAfter("sink1"))
                .thenReturn(List.of(new Block("block-hash-1", 2, 2, 1234, 3)));
        feed.pollOnce();

        String body = stream.getResponse().getContentAsString();
        assertThat(body)
                .contains("event:status")
                .contains("event:stats")
                .contains("event:block")
                .contains("\"hash\":\"block-hash-1\"");
    }

    @Test
    void servesTheFrontendPage() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk());
    }
}
