# OPF-83: Automated VRP Sweeping Balance Threshold Trigger & Transactional Outbox (`UC-OPF-03`)

- **Card**: `OPF-83` (`UC-OPF-03` / `OPF-FS-PLT-02` / `OPF-F-PLT-03`)
- **Gherkin**: [`opf/27_opf_83_vrp_sweeping_balance_threshold.feature`](../../opf/27_opf_83_vrp_sweeping_balance_threshold.feature)
- **Changes**:
  1. Added `VrpSweepingRule` and `VrpSweepingTriggerService` to evaluate target account balance thresholds and trigger sweeping payments under `compareAndSetMandate` optimistic locking.
  2. Validated sweeping payment amounts against registered VRP consent periodic ceiling limits (`VrpLimitExceededException` on breach).
  3. Emitted transactional outbox event `evt.of.consent.v1` (`VrpSweepingOutboxEvent` via `VrpSweepingOutboxPort`) with status `SWEEPING_PAYMENT_INITIATED` atomically on execution.
