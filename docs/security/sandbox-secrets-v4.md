# OPF-21: Sandbox Secret Externalization & Environment Templates

- **Docker Compose (`infrastructure/sandbox/docker-compose.yml`, `identity-access/docker-compose.yml`):**
  - All database and admin passwords use required Compose interpolation (`${POSTGRES_PASSWORD:?...}`, `${MONGO_INITDB_ROOT_PASSWORD:?...}`, `${KEYCLOAK_ADMIN_PASSWORD:?...}`) so missing secrets fail closed rather than falling back to hardcoded credentials.
  - Non-secret templates live in [`infrastructure/sandbox/.env.example`](../../infrastructure/sandbox/.env.example) and [`identity-access/.env.example`](../../identity-access/.env.example) (`!.env.example` tracked while `.env` remains git-ignored).
- **OpenShift / Kubernetes (`infrastructure/openshift/02-storage-ai.yaml`, `03-temporal-kafka.yaml`):**
  - Workload `Deployments` (`postgres-vector`, `keycloak`, `temporal-server`) resolve credentials exclusively from Kubernetes Secret `opf-sandbox-secrets` via `valueFrom.secretKeyRef`.
- **Rotation & Bootstrap:**
  ```bash
  cp infrastructure/sandbox/.env.example infrastructure/sandbox/.env
  # replace placeholders with freshly generated credentials, then:
  oc -n opf-sandbox create secret generic opf-sandbox-secrets --from-env-file=infrastructure/sandbox/.env
  ```
