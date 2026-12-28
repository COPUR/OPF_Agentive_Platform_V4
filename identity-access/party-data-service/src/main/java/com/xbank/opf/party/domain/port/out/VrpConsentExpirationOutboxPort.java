package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.VrpConsentExpirationOutboxEvent;
import java.util.List;

public interface VrpConsentExpirationOutboxPort {

    VrpConsentExpirationOutboxEvent save(VrpConsentExpirationOutboxEvent event);

    List<VrpConsentExpirationOutboxEvent> findByConsentId(String consentId);
}
