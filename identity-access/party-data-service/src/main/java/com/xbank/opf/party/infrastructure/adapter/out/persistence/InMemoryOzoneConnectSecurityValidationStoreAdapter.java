package com.xbank.opf.party.infrastructure.adapter.out.persistence;

import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import com.xbank.opf.party.domain.port.out.OzoneConnectSecurityValidationStorePort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Thread-safe bounded in-memory idempotency store for Ozone Connect Security Validation runs (OPF-141).
 */
@Component
public class InMemoryOzoneConnectSecurityValidationStoreAdapter implements OzoneConnectSecurityValidationStorePort {

    private final Map<String, OzoneConnectSecurityValidationReport> byIdempotencyKey = new LinkedHashMap<>();

    @Override
    public synchronized Optional<OzoneConnectSecurityValidationReport> findByIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(byIdempotencyKey.get(idempotencyKey.trim()));
    }

    @Override
    public synchronized OzoneConnectSecurityValidationReport save(OzoneConnectSecurityValidationReport report) {
        byIdempotencyKey.put(report.idempotencyKey(), report);
        return report;
    }

    @Override
    public synchronized List<OzoneConnectSecurityValidationReport> findAll(int maxItems) {
        if (maxItems <= 0 || byIdempotencyKey.isEmpty()) {
            return List.of();
        }
        List<OzoneConnectSecurityValidationReport> all = new ArrayList<>(byIdempotencyKey.values());
        int start = Math.max(0, all.size() - maxItems);
        return List.copyOf(all.subList(start, all.size()));
    }
}
