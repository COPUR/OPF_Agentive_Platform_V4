package com.xbank.opf.party.domain.port.out;

import com.xbank.opf.party.domain.model.ConsentOutboxEvent;
import java.util.List;

public interface ConsentOutboxPort {

    ConsentOutboxEvent save(ConsentOutboxEvent event);

    List<ConsentOutboxEvent> findByConsentId(String consentId);
}
