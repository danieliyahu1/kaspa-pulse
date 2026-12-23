package com.kaspapulse.kaspa;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Parses api.kaspa.org responses into the domain types. */
public final class KaspaJson {
    private KaspaJson() {}

    public static Sink parseSink(JsonNode root) {
        String hash = root.path("sink").asText("");
        if (hash.isBlank()) throw new IllegalArgumentException("blockdag response has no sink");
        return new Sink(hash, root.path("virtualDaaScore").asLong());
    }

    public static List<Block> parseBlocks(JsonNode root) {
        List<Block> blocks = new ArrayList<>();
        for (JsonNode block : root.path("blocks")) {
            JsonNode verbose = block.path("verboseData");
            if (verbose.has("isChainBlock") && !verbose.get("isChainBlock").asBoolean(true)) continue;
            String hash = text(verbose, "hash");
            if (hash == null) hash = text(block.path("header"), "hash");
            if (hash == null) continue;
            JsonNode header = block.path("header");
            blocks.add(new Block(
                    hash,
                    header.path("daaScore").asLong(),
                    verbose.path("blueScore").asLong(),
                    header.path("timestamp").asLong(),
                    txCount(block, verbose)));
        }
        blocks.sort(Comparator.comparingLong(Block::daaScore));
        return blocks;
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
