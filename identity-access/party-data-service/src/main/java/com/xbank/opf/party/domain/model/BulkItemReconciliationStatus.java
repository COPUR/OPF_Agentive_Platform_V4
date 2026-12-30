package com.xbank.opf.party.domain.model;

public enum BulkItemReconciliationStatus {
    PENDING,
    COP_MATCHED,
    COP_CLOSE_MATCH_REVIEW,
    REJECTED_NO_MATCH,
    SETTLED
}
