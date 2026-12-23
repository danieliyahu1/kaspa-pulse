package com.kaspapulse.kaspa;

import java.util.List;

public interface KaspaApi {
    Sink sink();

    /** Accepted chain blocks after {@code lowHash}, oldest first. */
    List<Block> blocksAfter(String lowHash);
}
