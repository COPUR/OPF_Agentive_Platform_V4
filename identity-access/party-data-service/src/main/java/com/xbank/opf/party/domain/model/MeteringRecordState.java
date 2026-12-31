package com.xbank.opf.party.domain.model;

/**
 * Explicit BIAN Control Record lifecycle states for asynchronous API usage metering and billing snapshots.
 */
public enum MeteringRecordState {
    QUEUED,
    AGGREGATED,
    BOOKED
}
