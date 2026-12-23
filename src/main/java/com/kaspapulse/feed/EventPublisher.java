package com.kaspapulse.feed;

public interface EventPublisher {
    void publish(String name, Object data);
}
