package com.xbank.opf.patterns.harness.semanticcache;

public enum SemanticCacheDecisionStatus {
    HIT,
    MISS,
    STALE,
    BYPASSED,
    PRIVACY_BLOCKED,
    WRITE_REJECTED,
    STORED
}
