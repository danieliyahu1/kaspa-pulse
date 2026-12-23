package com.kaspapulse.wrpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WrpcEndpointsTest {
    private static final String DESCRIPTOR =
            "{\"uid\":\"13b006a7a8d79951\",\"url\":\"wss://isla.kaspa.red/kaspa/mainnet/wrpc/borsh\"}";

    private MockRestServiceServer server;
    private RestClient http;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        http = builder.build();
    }

    @Test
    void explicitUrlWinsWithoutTouchingAResolver() {
        WrpcEndpoints endpoints =
                new WrpcEndpoints(http, new ObjectMapper(), "wss://dina.kaspa.green/kaspa/mainnet/wrpc/json", List.of());

        assertThat(endpoints.resolve()).contains("wss://dina.kaspa.green/kaspa/mainnet/wrpc/json");
        server.verify();
    }

    @Test
    void rewritesTheResolverAnswerFromBorshToJson() {
        server.expect(requestTo("https://maxim.kaspa.stream/v2/kaspa/mainnet/any/wrpc/borsh"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(DESCRIPTOR, MediaType.APPLICATION_JSON));
        WrpcEndpoints endpoints =
                new WrpcEndpoints(http, new ObjectMapper(), "", List.of("https://maxim.kaspa.stream/"));

        assertThat(endpoints.resolve()).contains("wss://isla.kaspa.red/kaspa/mainnet/wrpc/json");
        server.verify();
    }

    @Test
    void movesOnToTheNextResolverWhenOneFails() {
        server.expect(requestTo("https://a.test/v2/kaspa/mainnet/any/wrpc/borsh"))
                .andRespond(withServerError());
        server.expect(requestTo("https://b.test/v2/kaspa/mainnet/any/wrpc/borsh"))
                .andRespond(withSuccess(DESCRIPTOR, MediaType.APPLICATION_JSON));
        WrpcEndpoints endpoints =
                new WrpcEndpoints(http, new ObjectMapper(), "", List.of("https://a.test", "https://b.test"));

        assertThat(endpoints.resolve()).contains("wss://isla.kaspa.red/kaspa/mainnet/wrpc/json");
        server.verify();
    }

    @Test
    void returnsEmptyWhenEveryResolverFails() {
        server.expect(requestTo("https://a.test/v2/kaspa/mainnet/any/wrpc/borsh"))
                .andRespond(withServiceUnavailable());
        WrpcEndpoints endpoints =
                new WrpcEndpoints(http, new ObjectMapper(), "", List.of("https://a.test"));

        assertThat(endpoints.resolve()).isEmpty();
        server.verify();
    }

    @Test
    void returnsEmptyWhenResolverAnswerHasNoUrl() {
        server.expect(requestTo("https://a.test/v2/kaspa/mainnet/any/wrpc/borsh"))
                .andRespond(withSuccess("{\"uid\":\"x\"}", MediaType.APPLICATION_JSON));
        WrpcEndpoints endpoints =
                new WrpcEndpoints(http, new ObjectMapper(), "", List.of("https://a.test"));

        assertThat(endpoints.resolve()).isEmpty();
    }
}
