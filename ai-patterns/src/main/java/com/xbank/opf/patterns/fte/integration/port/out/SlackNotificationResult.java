package com.xbank.opf.patterns.fte.integration.port.out;

public record SlackNotificationResult(
        String channel,
        boolean delivered,
        boolean dryRun,
        String messageRef
) {
}
