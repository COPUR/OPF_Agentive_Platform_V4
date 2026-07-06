# Deployment Plan
**Project:** OPF_Agentive_Platform_V4

## 1. GitOps Strategy
We use ArgoCD for continuous delivery to AWS EKS clusters.
- **Environments:** DEV -> UAT -> PRE-PROD -> PROD.

## 2. Phased Rollout (Strangler Fig)
- **Phase 1:** Deploy the Cognitive Layer and Identity Access purely in "Shadow Mode" (reading traffic but not mutating).
- **Phase 2:** Reroute 10% of API portal traffic to the Mediator.
- **Phase 3:** Full cutover for Open Finance APIs. BaaS provider monolith read endpoints are deprecated.

## 3. Infrastructure as Code & Components
All AWS ROSA (Red Hat OpenShift on AWS) configurations, MSK (Kafka) clusters, and MongoDB/PostgreSQL instances are provisioned via Terraform modules checked into the `infrastructure/` monorepo.
- **Frontend surfaces**: The current `frontend-x-bank-souq` React/Vite portal and the `presentation-layer` Next.js shells can be deployed as separate containers once route ownership is finalized.
- **MSK Kafka Broker**: A dedicated topic `cbuae.openfinance.events` is pre-provisioned via IaC for the autonomous webhook ingestion feature.

## 4. Local Sandbox Environment (OpenShift/Istio)
For local development, we maintain a complete OpenShift Sandbox ecosystem via CodeReady Containers (CRC) or a local K3s instance mapped to Istio. This ensures that the Zero-Trust mesh policies developed locally behave identically in AWS EKS.

![Local Sandbox Topology](diagrams/rendered/Deployment_Sandbox_v4.svg)

**To spin up the sandbox:**
1. Navigate to `infrastructure/sandbox/`
2. Ensure you are authenticated with your cluster (`oc login`).
3. Execute `./start-sandbox.sh`
4. This script applies the OpenShift manifests to the `opf-sandbox` namespace and boots the current OpenShift baseline: Keycloak, Temporal, Kafka, and PostgreSQL `pgvector`. The Docker Compose sandbox additionally defines MongoDB, Redis, Kong, a Kong load balancer, and Temporal UI.
