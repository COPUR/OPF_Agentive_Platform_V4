# OPF-16 (OPF4-T11): Jira HITL Ledger, Slack Notifications & Confluence Evidence Adapters

## Added Ports & Adapters
- **Jira HITL Ledger (`JiraHitlLedgerPort`, `WebClientJiraHitlLedgerAdapter`):** Enforces `ROLE_JIRA_CREATE`, tokenizes PII via `StructuredOpenFinanceSanitizer`, reads bearer token and `dry-run` toggle strictly from env/config properties (`opf.integrations.jira.*`), and records HITL decisions cleanly.
- **Slack HITL Notifications (`SlackNotificationPort`, `WebClientSlackNotificationAdapter`):** Enforces `ROLE_SLACK_NOTIFY`, preserves W3C `traceId` context, scrubs regulated PII before posting `/chat.postMessage`, and supports credential-free `dry-run` execution.
- **Confluence Evidence Publication (`ConfluenceEvidencePort`, `WebClientConfluenceEvidenceAdapter`):** Enforces `ROLE_CONFLUENCE_PUBLISH`, sanitizes narrative evidence before calling `/content`, extracts published page IDs, and fails closed on HTTP/missing-token errors in live mode.
