package com.kaspapulse.feed;

/** connecting = no successful poll yet, live = last poll worked, retrying = last poll failed. */
public record FeedStatus(String state) {}
