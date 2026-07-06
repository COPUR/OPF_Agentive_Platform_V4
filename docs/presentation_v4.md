---
marp: true
theme: default
class: lead
---

# OPF_Agentive_Platform_V4
**Enterprise Architecture Deck**
*Modernizing BaaS for Open Finance CBUAE Compliance*

---

## The Challenge
- Provider core APIs are tightly coupled to internal operating models.
- Unable to swiftly meet UAE Central Bank Open Finance regulations.
- Security boundaries are monolithic.

---

## The Solution: Agentive Mediator
- Introduce a **Cognitive Layer** utilizing Agentive Workflows (Temporal).
- Use a **Saga / CQRS Pattern** to orchestrate BaaS provider calls safely.
- Expose modern, unified JSON endpoints via **Kong Gateway**.
- Manage consent, TPP admission, and IdP provisioning through hexagonal identity services, with Keycloak and MongoDB as production adapters.

---

## Architecture Overview
![h:400](diagrams/rendered/C4_Container_v4.svg)

---

## Business Value & Productivity
- **Decoupled Domains:** Eliminates "Big Bang" migration risks.
- **AI Productivity Tracking:** DORA metrics collected autonomously in a psychologically safe, anonymized manner.
- **Compliance as Code:** Auto-remediation filters inject sanitization classes at build-time.

---

## Next Steps & Deployment
1. **Shadow Mode:** Deploy Cognitive Layer to observe traffic.
2. **Strangler Fig Routing:** Gateway diverts 10% traffic to Mediator.
3. **Full Cutover:** Deprecate direct provider read endpoints behind OPF contracts.

---
**Thank You**
*Architecture Review Board Submission*
