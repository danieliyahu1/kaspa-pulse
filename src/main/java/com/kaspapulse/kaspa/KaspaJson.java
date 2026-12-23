package com.kaspapulse.kaspa;

import com.fasterxml.jackson.databind.JsonNode;

/** Parses Kaspa RPC block JSON into the domain type. */
public final class KaspaJson {
    private KaspaJson() {}

    /** Returns null when the node has no usable hash for the block. */
    public static Block parseBlock(JsonNode block) {
        JsonNode verbose = block.path("verboseData");
        String hash = text(verbose, "hash");
        if (hash == null) hash = text(block.path("header"), "hash");
        if (hash == null) return null;
        JsonNode header = block.path("header");
        return new Block(
                hash,
                header.path("daaScore").asLong(),
                verbose.path("blueScore").asLong(),
                header.path("timestamp").asLong(),
                txCount(block, verbose));
    }

    private static String text(JsonNode node, String field) {
        String value = node.path(field).asText("");
        return value.isBlank() ? null : value;
    }

    private static int txCount(JsonNode block, JsonNode verbose) {
        JsonNode transactions = block.path("transactions");
        if (transactions.isArray()) return transactions.size();
        JsonNode ids = verbose.path("transactionIds");
        return ids.isArray() ? ids.size() : 0;
    }
}
