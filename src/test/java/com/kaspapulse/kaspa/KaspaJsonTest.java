package com.kaspapulse.kaspa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class KaspaJsonTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void parsesSinkFromBlockdag() throws Exception {
        JsonNode root = json.readTree("""
            {"sink":"abc123","virtualDaaScore":"626263450","tipHashes":["x"]}
            """);
        assertThat(KaspaJson.parseSink(root)).isEqualTo(new Sink("abc123", 626263450L));
    }

    @Test
    void rejectsBlockdagWithoutSink() throws Exception {
        JsonNode root = json.readTree("{\"virtualDaaScore\":\"1\"}");
        assertThatThrownBy(() -> KaspaJson.parseSink(root)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesEveryReturnedBlockSortedByDaaScore() throws Exception {
        JsonNode root = json.readTree("""
            {"blockHashes":["a","b"],
             "blocks":[
               {"header":{"daaScore":"200","timestamp":"1700000000002","hash":"ignored"},
                "transactions":[{},{}],
                "verboseData":{"hash":"bbb","blueScore":"15","isChainBlock":true}},
               {"header":{"daaScore":"100","timestamp":"1700000000001"},
                "verboseData":{"hash":"aaa","blueScore":"10","isChainBlock":true,"transactionIds":["t1"]}},
               {"header":{"daaScore":"150","timestamp":"1700000000005"},
                "verboseData":{"hash":"parallel","blueScore":"12","isChainBlock":false}}
             ]}
            """);
        List<Block> blocks = KaspaJson.parseBlocks(root);
        assertThat(blocks)
                .containsExactly(
                        new Block("aaa", 100L, 10L, 1700000000001L, 1),
                        new Block("parallel", 150L, 12L, 1700000000005L, 0),
                        new Block("bbb", 200L, 15L, 1700000000002L, 2));
    }

    @Test
    void returnsEmptyWhenNoBlocks() throws Exception {
        assertThat(KaspaJson.parseBlocks(json.readTree("{\"blockHashes\":[],\"blocks\":[]}"))).isEmpty();
        assertThat(KaspaJson.parseBlocks(json.readTree("{}"))).isEmpty();
    }

    @Test
    void skipsBlocksWithoutHash() throws Exception {
        JsonNode root = json.readTree("""
            {"blocks":[{"header":{"daaScore":"1","timestamp":"2"},"verboseData":{}}]}
            """);
        assertThat(KaspaJson.parseBlocks(root)).isEmpty();
    }
}
