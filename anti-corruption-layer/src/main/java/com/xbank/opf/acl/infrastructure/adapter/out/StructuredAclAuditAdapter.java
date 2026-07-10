package com.xbank.opf.acl.infrastructure.adapter.out;

import com.xbank.opf.acl.domain.model.AclEvidenceEvent;
import com.xbank.opf.acl.domain.port.out.AclAuditPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class StructuredAclAuditAdapter implements AclAuditPort {

    private static final Logger log = LoggerFactory.getLogger(StructuredAclAuditAdapter.class);

    @Override
    public void record(AclEvidenceEvent event) {
        log.info(
                "acl_decision outcome={} source={} reasonCode={} traceId={} interactionId={} epoch={} accountId={} consentId={} tppId={}",
                event.outcome(),
                event.source(),
                event.reasonCode(),
                event.traceContext().traceId(),
                event.traceContext().interactionId(),
                event.traceContext().epoch(),
                event.accountId(),
                event.consentId(),
                event.tppId()
        );
    }
}
