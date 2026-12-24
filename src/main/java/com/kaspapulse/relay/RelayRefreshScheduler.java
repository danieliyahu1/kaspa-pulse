package com.kaspapulse.relay;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "kaspa.relay.refresh-enabled", havingValue = "true", matchIfMissing = true)
public class RelayRefreshScheduler {
    private final RelayService relay;

    public RelayRefreshScheduler(RelayService relay) {
        this.relay = relay;
    }

    @Scheduled(cron = "${kaspa.relay.refresh-cron:0 23 * * * *}")
    public void refresh() {
        relay.refresh();
    }
}
