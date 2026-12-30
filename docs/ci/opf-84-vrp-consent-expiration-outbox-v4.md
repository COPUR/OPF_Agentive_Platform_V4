# OPF-84: Automated VRP Consent Expiration Monitoring & Renewal Outbox (`UC-OPF-03`)

- **Card**: `OPF-84` (`UC-OPF-03` / `OPF-FS-PLT-02` / `OPF-F-PLT-03`)
- **Gherkin**: [`opf/28_opf_84_vrp_consent_expiration_outbox.feature`](../../opf/28_opf_84_vrp_consent_expiration_outbox.feature)
- **Changes**:
  1. Added `VrpConsentExpirationMonitorService` to evaluate authorized VRP consents entering the `< 7 days` remaining window under optimistic locking (`expectedMandateVersion`).
  2. Calculated recommended renewal periodic limits from historical periodic spend patterns (`peak * 1.10` headroom, bounded against mandate single-payment cap).
  3. Emitted transactional outbox event `evt.of.consent.v1` (`VrpConsentExpirationOutboxEvent` via `VrpConsentExpirationOutboxPort`) with status `CONSENT_EXPIRATION_WARNING_EMITTED` atomically on evaluation.
