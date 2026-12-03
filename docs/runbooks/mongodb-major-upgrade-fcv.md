# Runbook: MongoDB 8.0.38 LTS Target & Sequential Major Upgrade (6.0 -> 7.0 -> 8.0 FCV)

## Why `8.0.38` (LTS) Replaces `8.2.4`
- Per MongoDB's official release lifecycle, `8.2` is a short-term Minor/Rapid release that reached **End of Life on `2026-07-31`**.
- Production and persistent staging workloads MUST stay on a **5-year Major LTS track** (**`mongo:8.0.38`** — verified `0 CRITICAL / 0 HIGH / 0 KEV` in `cvedetector`).
- Local/sandbox Docker Compose files (`identity-access/docker-compose.yml`, `infrastructure/sandbox/docker-compose.yml`) are pinned to `mongo:8.0.38`.

## Mandatory Procedure for Any Persistent Volume (`6.0 -> 7.0 -> 8.0`)
Never skip major versions on an existing `/data/db` volume:
1. **Pre-Flight Backup:** Take a consistent `mongodump --oplog` / volume snapshot and verify restore checksums.
2. **Step 1 (`6.0 -> 7.0`):**
   - Confirm `featureCompatibilityVersion` (`FCV`) is `"6.0"`: `db.adminCommand({ getParameter: 1, featureCompatibilityVersion: 1 })`.
   - Upgrade binaries to `7.0.x`, validate health, then set `db.adminCommand({ setFeatureCompatibilityVersion: "7.0", confirm: true })`.
3. **Step 2 (`7.0 -> 8.0.38`):**
   - Upgrade binaries to `8.0.38`, validate smoke tests, then set `db.adminCommand({ setFeatureCompatibilityVersion: "8.0", confirm: true })` ONLY after bake window.
4. **Rollback:** While `FCV` remains at the prior major version before the bake commit, binary downgrade is reversible; once bumped, restore from the pre-step snapshot.

## Minimum patch baseline

- `scripts/test_compose_mongodb_lts.py` enforces `mongo:8.0.38` or newer on the 8.0 LTS track and runs in the Change Evidence workflow; any older 8.0 patch fails CI.
