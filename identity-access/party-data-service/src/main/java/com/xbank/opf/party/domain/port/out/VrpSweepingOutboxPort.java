package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.VrpSweepingOutboxEvent;
import java.util.List;

public interface VrpSweepingOutboxPort {

    VrpSweepingOutboxEvent save(VrpSweepingOutboxEvent event);

    List<VrpSweepingOutboxEvent> findByConsentId(String consentId);
}
