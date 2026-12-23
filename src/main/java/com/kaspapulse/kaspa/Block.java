package com.kaspapulse.kaspa;

/** An accepted (chain) Kaspa block. */
public record Block(String hash, long daaScore, long blueScore, long timestamp, int txCount) {}
