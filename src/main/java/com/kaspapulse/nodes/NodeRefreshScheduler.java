package com.kaspapulse.nodes;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "kaspa.nodes.refresh-enabled", havingValue = "true", matchIfMissing = true)
public class NodeRefreshScheduler {
    private final NodeCatalogService catalog;

    public NodeRefreshScheduler(NodeCatalogService catalog) {
        this.catalog = catalog;
    }

    @Scheduled(cron = "${kaspa.nodes.refresh-cron:0 17 3 * * *}")
    public void refresh() {
        catalog.refresh();
    }
}
