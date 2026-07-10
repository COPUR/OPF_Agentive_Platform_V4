package com.xbank.opf.acl.domain.port.out;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;

public interface AclAuditPort {
    void record(AclEvidenceEvent event);
}
