package com.xbank.opf.patterns.fte.integration.port.out;

public record JiraHitlLedgerResult(
        String projectKey,
        String externalRef,
        boolean dryRun
) {
}
