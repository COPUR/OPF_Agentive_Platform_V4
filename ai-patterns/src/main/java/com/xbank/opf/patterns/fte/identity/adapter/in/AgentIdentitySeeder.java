package com.xbank.opf.patterns.fte.identity.adapter.in;

import com.xbank.opf.patterns.fte.AgentFteCatalog;
import com.xbank.opf.patterns.fte.identity.adapter.out.MockCorporateIdpAdapter;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class AgentIdentitySeeder {

    private final MockCorporateIdpAdapter idpAdapter;

    public AgentIdentitySeeder(MockCorporateIdpAdapter idpAdapter) {
        this.idpAdapter = idpAdapter;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seedIdentities() {
        for (AgentFteCatalog.AgentFteDefinition definition : AgentFteCatalog.definitions()) {
            idpAdapter.saveIdentity(definition.role(), definition.identityProfile());
        }

        System.out.println("[AgentIdentitySeeder] Loaded decoupled corporate identities for all Agent-FTEs into IDP Mock.");
    }
}
