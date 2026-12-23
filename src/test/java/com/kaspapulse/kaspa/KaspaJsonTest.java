package com.kaspapulse.kaspa;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class KaspaJsonTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void parsesABlockWithNumericFieldsAndTransactions() throws Exception {
        Block block = KaspaJson.parseBlock(json.readTree("""
            {"header":{"daaScore":200,"timestamp":1700000000002},
             "transactions":[{},{}],
             "verboseData":{"hash":"bbb","blueScore":15}}
            """));

        assertThat(block).isEqualTo(new Block("bbb", 200, 15, 1700000000002L, 2));
    }

    @Test
    void acceptsStringNumbersAndTransactionIds() throws Exception {
        Block block = KaspaJson.parseBlock(json.readTree("""
            {"header":{"daaScore":"100","timestamp":"1700000000001"},
             "verboseData":{"hash":"aaa","blueScore":"10","transactionIds":["t1"]}}
            """));

        assertThat(block).isEqualTo(new Block("aaa", 100, 10, 1700000000001L, 1));
    }

    @Test
    void fallsBackToHeaderHashAndZeroTransactions() throws Exception {
        Block block = KaspaJson.parseBlock(json.readTree("""
            {"header":{"hash":"hhh","daaScore":5,"timestamp":6},"verboseData":{}}
            """));

        assertThat(block).isEqualTo(new Block("hhh", 5, 0, 6L, 0));
    }

    @Test
    void missingHashIsNotABlock() throws Exception {
        assertThat(KaspaJson.parseBlock(json.readTree("{\"header\":{},\"verboseData\":{}}")))
                .isNull();
    }
}
