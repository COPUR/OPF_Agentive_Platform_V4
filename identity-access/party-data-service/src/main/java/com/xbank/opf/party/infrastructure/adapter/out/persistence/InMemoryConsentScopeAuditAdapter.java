package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.ConsentScopeAuditRecord;
import com.xbank.opf.party.domain.port.out.ConsentScopeAuditPort;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe compliance audit store recording all consent scope enforcement decisions.
 */
@Repository
public class InMemoryConsentScopeAuditAdapter implements ConsentScopeAuditPort {

    private final List<ConsentScopeAuditRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public ConsentScopeAuditRecord record(ConsentScopeAuditRecord record) {
        records.add(record);
        return record;
    }

    @Override
    public List<ConsentScopeAuditRecord> findByConsentId(String consentId) {
        return records.stream()
                .filter(r -> consentId != null && consentId.equals(r.consentId()))
                .toList();
    }

    @Override
    public List<ConsentScopeAuditRecord> findAll() {
        return List.copyOf(records);
    }
}
