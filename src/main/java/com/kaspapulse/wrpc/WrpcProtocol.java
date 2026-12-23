package com.kaspapulse.wrpc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kaspapulse.kaspa.Block;
import com.kaspapulse.kaspa.KaspaJson;
import java.util.Optional;

/** JSON messages of the Kaspa wRPC protocol (SerdeJson encoding). */
public final class WrpcProtocol {
    private static final ObjectMapper JSON = new ObjectMapper();

    private WrpcProtocol() {}

    public static String subscribeMessage(long id) {
        return "{\"id\":" + id + ",\"method\":\"subscribe\",\"params\":{\"BlockAdded\":{}}}";
    }

    /** Returns the block for a blockAddedNotification; empty for acks and other notifications. */
    public static Optional<Block> parseBlockAdded(String text) {
        JsonNode root;
        try {
            root = JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("wRPC message is not valid JSON", e);
        }
        if (!"blockAddedNotification".equals(root.path("method").asText())) return Optional.empty();
        JsonNode block = root.path("params").path("BlockAdded").path("block");
        return Optional.ofNullable(KaspaJson.parseBlock(block));
    }
}
