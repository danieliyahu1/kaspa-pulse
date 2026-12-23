package com.kaspapulse.kaspa;

/** Newest accepted chain block at the moment of asking. */
public record Sink(String hash, long daaScore) {}
