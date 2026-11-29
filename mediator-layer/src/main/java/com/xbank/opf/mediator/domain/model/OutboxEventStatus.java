package com.xbank.opf.mediator.domain.model;

public enum OutboxEventStatus {
    PENDING,
    PUBLISHED,
    FAILED,
    DEAD_LETTERED
}
