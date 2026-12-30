# OPF-82: VRP Cumulative Periodic Spend Cap, Optimistic Locking & Transactional Outbox (`UC-OPF-06`)

- **Card**: `OPF-82` (`UC-OPF-06` / `OPF-FS-06` / `OPF-F06`)
- **Gherkin**: [`opf/26_opf_82_vrp_cumulative_cap_outbox.feature`](../../opf/26_opf_82_vrp_cumulative_cap_outbox.feature)
- **Changes**:
  1. Added `@Version` optimistic locking to `ConsentDocument` and new `SpendLedger` / `SpendLedgerDocument` entities.
  2. Enforced rolling UTC calendar period (`YYYY-MM`) cumulative spend cap checks in `VrpBillingService`, rejecting payments exceeding the cumulative periodic limit with `VrpLimitExceededException` (mapped to HTTP `422 Unprocessable Entity` in `VrpBillingController`).
  3. Emitted transactional outbox event `evt.of.consent.v1` (`ConsentOutboxEvent` via `ConsentOutboxPort`) atomically on VRP payment settlement with the updated cumulative spent amount and remaining period balance.
