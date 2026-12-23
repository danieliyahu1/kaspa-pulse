package com.kaspapulse.nodes;

@FunctionalInterface
public interface PageFetcher {
    String fetch(String url);
}
