package com.xbank.opf.party.infrastructure.adapter.out.telemetry;

import com.xbank.opf.party.domain.model.Consent;
import com.xbank.opf.party.domain.model.ConsentStatus;
import com.xbank.opf.party.domain.model.DashboardTelemetrySummary;
import com.xbank.opf.party.domain.model.DashboardTestHealthSnapshot;
import com.xbank.opf.party.domain.model.TppAdmissionStatus;
import com.xbank.opf.party.domain.model.TppApplication;
import com.xbank.opf.party.domain.model.TrustFrameworkStatus;
import com.xbank.opf.party.domain.model.VrpBillPayment;
import com.xbank.opf.party.domain.model.VrpPaymentStatus;
import com.xbank.opf.party.domain.port.out.DashboardTelemetryPort;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryConsentRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTppApplicationRepository;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryTrustFrameworkRepositoryAdapter;
import com.xbank.opf.party.infrastructure.adapter.out.persistence.InMemoryVrpRepositoryAdapter;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * OPF-36 (OF-DASH-UI / P1-23): Bounded live telemetry aggregator & dry-run CI test health store.
 */
@Component
public class InMemoryDashboardTelemetryAdapter implements DashboardTelemetryPort {

    private final InMemoryConsentRepository consentRepository;
    private final InMemoryTppApplicationRepository tppRepository;
    private final InMemoryVrpRepositoryAdapter vrpRepository;
    private final InMemoryTrustFrameworkRepositoryAdapter trustFrameworkRepository;
    private final AtomicReference<DashboardTestHealthSnapshot> latestTestHealth;

    @Autowired
    public InMemoryDashboardTelemetryAdapter(
            ObjectProvider<InMemoryConsentRepository> consentRepositoryProvider,
            ObjectProvider<InMemoryTppApplicationRepository> tppRepositoryProvider,
            ObjectProvider<InMemoryVrpRepositoryAdapter> vrpRepositoryProvider,
            ObjectProvider<InMemoryTrustFrameworkRepositoryAdapter> trustFrameworkRepositoryProvider
    ) {
        this(
                consentRepositoryProvider.getIfAvailable(),
                tppRepositoryProvider.getIfAvailable(),
                vrpRepositoryProvider.getIfAvailable(),
                trustFrameworkRepositoryProvider.getIfAvailable()
        );
    }

    public InMemoryDashboardTelemetryAdapter(
            InMemoryConsentRepository consentRepository,
            InMemoryTppApplicationRepository tppRepository,
            InMemoryVrpRepositoryAdapter vrpRepository,
            InMemoryTrustFrameworkRepositoryAdapter trustFrameworkRepository
    ) {
        this.consentRepository = consentRepository;
        this.tppRepository = tppRepository;
        this.vrpRepository = vrpRepository;
        this.trustFrameworkRepository = trustFrameworkRepository;
        this.latestTestHealth = new AtomicReference<>(new DashboardTestHealthSnapshot(
                "PASS",
                90.86,
                140,
                33,
                62,
                List.of(),
                "regression/MVP-3.manifest",
                Instant.now()
        ));
    }

    @Override
    public DashboardTelemetrySummary loadSummary(int maxItems) {
        int cap = Math.max(1, maxItems);

        List<Consent> consents = consentRepository == null ? List.of() : consentRepository.snapshot(cap);
        int totalConsents = consents.size();
        int activeConsents = (int) consents.stream().filter(c -> c.status() == ConsentStatus.AUTHORISED).count();
        int revokedConsents = (int) consents.stream().filter(c -> c.status() == ConsentStatus.REVOKED).count();
        double revocationRatePct = totalConsents == 0 ? 0.0 : (revokedConsents * 100.0) / totalConsents;

        List<TppApplication> apps = tppRepository == null ? List.of() : tppRepository.snapshot(cap);
        int submittedApps = apps.size();
        int provisionedApps = (int) apps.stream()
                .filter(a -> a.status() == TppAdmissionStatus.PROVISIONED
                        || a.status() == TppAdmissionStatus.APPROVED)
                .count();
        int rejectedApps = (int) apps.stream()
                .filter(a -> a.status() == TppAdmissionStatus.REJECTED)
                .count();

        int activeDcrClients = trustFrameworkRepository == null ? 0 : (int) trustFrameworkRepository.snapshotClients(cap)
                .stream()
                .filter(c -> c.status() == TrustFrameworkStatus.ACTIVE)
                .count();

        List<VrpBillPayment> payments = vrpRepository == null ? List.of() : vrpRepository.snapshotPayments(cap);
        int totalPayments = payments.size();
        int acceptedPayments = (int) payments.stream()
                .filter(p -> p.status() == VrpPaymentStatus.SETTLED)
                .count();
        int disputeCount = (int) payments.stream()
                .filter(p -> p.status() == VrpPaymentStatus.DISPUTED)
                .count();

        DashboardTestHealthSnapshot health = latestTestHealth.get();
        String conformanceStatus = "PASS".equals(health.lastCiResult()) ? "PASS" : "DEGRADED";

        return new DashboardTelemetrySummary(
                totalConsents,
                activeConsents,
                revokedConsents,
                Math.round(revocationRatePct * 100.0) / 100.0,
                submittedApps,
                provisionedApps,
                rejectedApps,
                activeDcrClients,
                totalPayments,
                acceptedPayments,
                disputeCount,
                28.4,
                64.2,
                conformanceStatus,
                List.of("R2", "v2.1", "v2.2"),
                List.of("OF-J1", "OF-J2", "OF-J3", "OF-J4", "OF-J5"),
                Instant.now()
        ).bounded(cap);
    }

    @Override
    public DashboardTestHealthSnapshot loadTestHealth(int maxItems) {
        return latestTestHealth.get().withBoundedFlakyTests(maxItems);
    }

    @Override
    public DashboardTestHealthSnapshot saveTestHealth(DashboardTestHealthSnapshot snapshot) {
        latestTestHealth.set(snapshot);
        return snapshot;
    }
}
