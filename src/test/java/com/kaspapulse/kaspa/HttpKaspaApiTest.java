package com.kaspapulse.kaspa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpKaspaApiTest {
    private static final String BASE = "https://kaspa.test";

    private MockRestServiceServer server;
    private HttpKaspaApi api;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        api = new HttpKaspaApi(builder.build(), new ObjectMapper());
    }

    @Test
    void sinkReadsBlockdag() {
        server.expect(requestTo(BASE + "/info/blockdag"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"sink\":\"sink-hash\",\"virtualDaaScore\":\"626263450\"}", MediaType.APPLICATION_JSON));

        assertThat(api.sink()).isEqualTo(new Sink("sink-hash", 626263450L));
        server.verify();
    }

    @Test
    void blocksAfterAsksForBlocksAfterTheCursor() {
        server.expect(requestTo(BASE + "/blocks?lowHash=abc&includeBlocks=true&includeTransactions=false"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        """
                        {"blockHashes":["h1","h2"],
                         "blocks":[
                           {"header":{"daaScore":"200","timestamp":"20"},
                            "verboseData":{"hash":"h2","blueScore":"20","isChainBlock":true,"transactionIds":["t1","t2"]}},
                           {"header":{"daaScore":"100","timestamp":"10"},
                            "verboseData":{"hash":"h1","blueScore":"10","isChainBlock":true,"transactionIds":[]}}
                         ]}
                        """,
                        MediaType.APPLICATION_JSON));

        assertThat(api.blocksAfter("abc"))
                .containsExactly(
                        new Block("h1", 100, 10, 10, 0),
                        new Block("h2", 200, 20, 20, 2));
        server.verify();
    }

    @Test
    void sendsBearerTokenWhenAnApiKeyIsConfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer keyedServer = MockRestServiceServer.bindTo(builder).build();
        HttpKaspaApi keyed = new HttpKaspaApi(builder.build(), new ObjectMapper(), "secret-token");
        keyedServer.expect(requestTo(BASE + "/info/blockdag"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer secret-token"))
                .andRespond(withSuccess(
                        "{\"sink\":\"sink-hash\",\"virtualDaaScore\":\"1\"}", MediaType.APPLICATION_JSON));

        assertThat(keyed.sink().hash()).isEqualTo("sink-hash");
        keyedServer.verify();
    }

    @Test
    void invalidJsonBecomesIllegalState() {
        server.expect(requestTo(BASE + "/info/blockdag"))
                .andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(api::sink).isInstanceOf(IllegalStateException.class);
    }
}
