package com.xbank.opf.patterns.fte.integration.port.out;

public record ConfluencePublicationResult(
        String spaceKey,
        String pageId,
        boolean dryRun
) {
}
