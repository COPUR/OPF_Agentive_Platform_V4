package com.xbank.opf.mediator.infrastructure.adapter.out.persistence;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * RULE-SEC-10: JPA compliance audit listener recording entity mutations for regulated audit trails.
 */
public class ComplianceAuditEntityListener {

    private static final Logger AUDIT_LOG = LoggerFactory.getLogger("OPF_COMPLIANCE_AUDIT");

    @PrePersist
    public void onPrePersist(Object entity) {
        AUDIT_LOG.info("compliance_audit action=PERSIST entity={}", entity.getClass().getSimpleName());
    }

    @PreUpdate
    public void onPreUpdate(Object entity) {
        AUDIT_LOG.info("compliance_audit action=UPDATE entity={}", entity.getClass().getSimpleName());
    }
}
