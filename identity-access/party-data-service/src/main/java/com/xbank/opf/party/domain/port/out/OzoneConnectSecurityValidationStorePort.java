package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.OzoneConnectSecurityValidationReport;
import java.util.List;
import java.util.Optional;

/**
 * Outbound idempotency and evidence persistence port for Ozone Connect Security Validation runs (OPF-141).
 */
public interface OzoneConnectSecurityValidationStorePort {

    Optional<OzoneConnectSecurityValidationReport> findByIdempotencyKey(String idempotencyKey);

    OzoneConnectSecurityValidationReport save(OzoneConnectSecurityValidationReport report);

    List<OzoneConnectSecurityValidationReport> findAll(int maxItems);
}
