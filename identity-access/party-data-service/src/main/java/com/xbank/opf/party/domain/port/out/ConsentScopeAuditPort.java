package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentScopeAuditRecord;
import java.util.List;

/**
 * Outbound port for recording auditable consent scope enforcement outcomes (granted and denied).
 */
public interface ConsentScopeAuditPort {

    ConsentScopeAuditRecord record(ConsentScopeAuditRecord record);

    List<ConsentScopeAuditRecord> findByConsentId(String consentId);

    List<ConsentScopeAuditRecord> findAll();
}
