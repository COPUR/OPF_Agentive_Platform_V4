import fs from "node:fs/promises";
import path from "node:path";
import { createRequire } from "node:module";
import { pathToFileURL } from "node:url";

const repo = process.cwd();
const artifactWorkspace = process.env.ARTIFACT_TOOL_WORKSPACE;

async function loadArtifactTool() {
  try {
    return await import("@oai/artifact-tool");
  } catch (error) {
    if (!artifactWorkspace) {
      throw error;
    }
    const requireFromWorkspace = createRequire(path.join(artifactWorkspace, "package.json"));
    const artifactPath = requireFromWorkspace.resolve("@oai/artifact-tool");
    return await import(pathToFileURL(artifactPath).href);
  }
}

const { FileBlob, PresentationFile } = await loadArtifactTool();

const deckPath = path.join(repo, "outputs/opf_agentive_platform_v4_cec_hld_executive_deck.pptx");

const colors = {
  bg: "#f8fafc",
  ink: "#0b1f3a",
  text: "#1e293b",
  muted: "#64748b",
  line: "#cbd5e1",
  white: "#ffffff",
  teal: "#007c89",
  blue: "#2563eb",
  green: "#15803d",
  amber: "#b45309",
  red: "#b91c1c",
  violet: "#7c3aed",
  sky: "#0284c7",
};

function addText(slide, name, text, position, style = {}) {
  const shape = slide.shapes.add({
    geometry: "textbox",
    name,
    position,
    fill: "none",
    line: { style: "solid", fill: "none", width: 0 },
  });
  shape.text = text;
  shape.text.style = {
    fontSize: 16,
    color: colors.text,
    typeface: "Aptos",
    autoFit: "shrinkText",
    wrap: "square",
    insets: { top: 0, right: 0, bottom: 0, left: 0 },
    ...style,
  };
  return shape;
}

function addRect(slide, name, position, fill, line = colors.line, radius = "rounded-md") {
  return slide.shapes.add({
    geometry: "roundRect",
    name,
    position,
    fill,
    line: { style: "solid", fill: line, width: line === "none" ? 0 : 1 },
    borderRadius: radius,
  });
}

function addRule(slide, name, position, fill = colors.teal) {
  slide.shapes.add({
    geometry: "rect",
    name,
    position,
    fill,
    line: { style: "solid", fill, width: 0 },
  });
}

function addHeader(slide, page, title, kicker) {
  slide.background.fill = colors.bg;
  addRule(slide, `usecase-left-${page}`, { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, `usecase-kicker-${page}`, kicker, { left: 64, top: 42, width: 560, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(slide, `usecase-title-${page}`, title, { left: 64, top: 82, width: 1000, height: 62 }, {
    fontSize: 35,
    color: colors.ink,
    bold: true,
  });
  addRule(slide, `usecase-title-rule-${page}`, { left: 64, top: 154, width: 164, height: 4 }, colors.teal);
  addText(slide, `usecase-footer-${page}`, "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
}

function setNotes(slide, paragraphs) {
  slide.speakerNotes.textFrame.setText(paragraphs.join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

function addStatusCard(slide, idx, status, count, body, color, left, top, width = 270) {
  addRect(slide, `usecase-status-${idx}`, { left, top, width, height: 134 }, colors.white, colors.line);
  addRule(slide, `usecase-status-accent-${idx}`, { left, top, width, height: 5 }, color);
  addText(slide, `usecase-status-title-${idx}`, status, { left: left + 18, top: top + 20, width: width - 36, height: 22 }, {
    fontSize: 16,
    color,
    bold: true,
  });
  addText(slide, `usecase-status-count-${idx}`, count, { left: left + 18, top: top + 48, width: 80, height: 42 }, {
    fontSize: 32,
    color,
    bold: true,
  });
  addText(slide, `usecase-status-body-${idx}`, body, { left: left + 102, top: top + 50, width: width - 124, height: 54 }, {
    fontSize: 12,
    color: colors.text,
  });
}

function addMatrixCell(slide, name, text, left, top, width, height, fill, line = colors.line, fontSize = 12) {
  addRect(slide, `${name}-box`, { left, top, width, height }, fill, line, "rounded-sm");
  addText(slide, `${name}-text`, text, { left: left + 10, top: top + 9, width: width - 20, height: height - 18 }, {
    fontSize,
    color: colors.text,
  });
}

function addPhase(slide, idx, phase, title, body, color, left, top) {
  addRect(slide, `roadmap-phase-${idx}`, { left, top, width: 252, height: 286 }, colors.white, colors.line);
  addRule(slide, `roadmap-phase-accent-${idx}`, { left, top, width: 252, height: 6 }, color);
  addText(slide, `roadmap-phase-label-${idx}`, phase, { left: left + 18, top: top + 22, width: 210, height: 22 }, {
    fontSize: 15,
    color,
    bold: true,
  });
  addText(slide, `roadmap-phase-title-${idx}`, title, { left: left + 18, top: top + 52, width: 210, height: 42 }, {
    fontSize: 20,
    color: colors.ink,
    bold: true,
  });
  addText(slide, `roadmap-phase-body-${idx}`, body, { left: left + 18, top: top + 110, width: 210, height: 128 }, {
    fontSize: 13,
    color: colors.text,
  });
  addText(slide, `roadmap-phase-gate-${idx}`, "Exit gate", { left: left + 18, top: top + 248, width: 70, height: 20 }, {
    fontSize: 12,
    color,
    bold: true,
  });
  addText(slide, `roadmap-phase-gate-body-${idx}`, idx === 0 ? "controls pass" : idx === 1 ? "first OPF slice" : idx === 2 ? "payment resilience" : "scale evidence", { left: left + 92, top: top + 248, width: 130, height: 20 }, {
    fontSize: 12,
    color: colors.text,
  });
}

async function main() {
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const existing = await deck.inspect({
    kind: "slide,textbox",
    search: "Use-case maturity makes the investment honest",
    maxChars: 3000,
  });
  if (existing.ndjson.includes("Use-case maturity makes the investment honest")) {
    console.log("skip-existing use-case roadmap slides");
    return;
  }

  const slide24Ref = deck.slides.insert({ after: 22 });
  const slide25Ref = deck.slides.insert({ after: slide24Ref.index });
  const slide26Ref = deck.slides.insert({ after: slide25Ref.index });
  const slide24 = slide24Ref.slide;
  const slide25 = slide25Ref.slide;
  const slide26 = slide26Ref.slide;

  addHeader(slide24, 24, "Use-case maturity makes the investment honest", "CAPABILITY INVENTORY");
  addText(slide24, "usecase-inventory-subtitle", "The platform already has useful regulated baselines, but the OPF business roadmap must distinguish implemented code, partial scaffolds, and intended BaaS-backed capabilities.", { left: 64, top: 176, width: 1060, height: 46 }, {
    fontSize: 18,
    color: colors.text,
  });
  addStatusCard(slide24, 0, "Implemented baseline", "15+", "Consent, TPP admission, JWT gates, Agent-FTE workflow, semantic cache, sandwich gate, docs, diagrams, CI evidence.", colors.green, 72, 252);
  addStatusCard(slide24, 1, "Partial / scaffold", "6", "AISP account boundary, ACL account adapter, mediator bootstrap, real Slack/Jira/Confluence adapters, production telemetry.", colors.amber, 360, 252);
  addStatusCard(slide24, 2, "Target business cases", "10", "Accounts, balances, transactions, loans, schedules, payoff quotes, credit offers, payment consent, submit, and status.", colors.blue, 648, 252);
  addStatusCard(slide24, 3, "Hardening gates", "P0/P1", "DPoP, mTLS, Kong policies, Mongo persistence, outbox, OpenTelemetry, SLOs, threat models, pgvector cache.", colors.red, 936, 252);

  addRect(slide24, "usecase-inventory-message", { left: 92, top: 452, width: 1096, height: 124 }, "#eff6ff", "#bfdbfe");
  addText(slide24, "usecase-inventory-message-title", "Leadership framing", { left: 124, top: 478, width: 220, height: 26 }, {
    fontSize: 20,
    color: colors.blue,
    bold: true,
  });
  addText(slide24, "usecase-inventory-message-body", "Approve V4 as a control baseline and roadmap, not as a claim that every Open Finance resource and payment capability is production-complete today.", { left: 360, top: 474, width: 760, height: 48 }, {
    fontSize: 22,
    color: colors.ink,
    bold: true,
  });
  addText(slide24, "usecase-inventory-message-footnote", "This maturity split is what protects credibility with CEC, ARB, CAB, engineering, risk, compliance, and audit stakeholders.", { left: 360, top: 536, width: 760, height: 24 }, {
    fontSize: 14,
    color: colors.text,
  });
  setNotes(slide24, [
    "This is the honesty slide.",
    "It says we have a real baseline, especially in consent, TPP, security gates, Agent-FTE workflows, semantic cache, sandwich control, documentation, and evidence. It also says clearly that BaaS-backed resource, loan, and payment capabilities are the roadmap.",
    "This should make the deck more credible, not less credible, because senior leadership can see what is funded next.",
  ]);

  addHeader(slide25, 25, "Business use cases mature by domain slice", "OPF USE-CASE MAP");
  addText(slide25, "usecase-map-subtitle", "The intended platform is not a single API drop. It is a controlled release train across consent, resource access, loans, payments, evidence, and agent operations.", { left: 64, top: 176, width: 1060, height: 46 }, {
    fontSize: 18,
    color: colors.text,
  });
  const left = 86;
  const top = 248;
  const col = [190, 276, 276, 276];
  const rowH = 60;
  const headers = ["Domain", "Now", "Next", "Scale"];
  let x = left;
  headers.forEach((h, i) => {
    addMatrixCell(slide25, `usecase-map-header-${i}`, h, x, top, col[i], 40, colors.ink, "none", 13);
    addText(slide25, `usecase-map-header-text-${i}`, h, { left: x + 12, top: top + 11, width: col[i] - 24, height: 20 }, {
      fontSize: 13,
      color: colors.white,
      bold: true,
    });
    x += col[i];
  });
  const rows = [
    ["TPP + consent", "TPP apply, risk/evidence, IdP provisioning, consent lifecycle", "Mongo persistence, consent decision API, Keycloak integration tests", "Partner portal states, catalogue, full audit dashboards"],
    ["AISP resources", "Accounts endpoint boundary and workflow port", "Balances and transactions through consent + ACL", "Silver-copy projections with freshness SLO"],
    ["Loans", "Design baseline and LLD ports", "Loan list, schedule, payoff quote, credit offers", "Eligibility/risk integration and offer evidence"],
    ["Payments", "MCP/SDK prototype intents and mediator scaffold", "Payment consent, submit, status, outbox, idempotency", "Saga reconciliation, retry, compensation, DLQ"],
    ["Agentive delivery", "Agent1-Agent10, SDLC workflow, semantic cache, sandwich gate", "Real Slack/Jira/Confluence adapters and token telemetry", "ROI dashboard, skill promotion, model-route SLOs"],
  ];
  rows.forEach((row, r) => {
    let cx = left;
    row.forEach((cell, c) => {
      const fill = c === 0 ? "#f8fafc" : r % 2 === 0 ? colors.white : "#f1f5f9";
      addMatrixCell(slide25, `usecase-map-r${r}-c${c}`, cell, cx, top + 44 + r * rowH, col[c], rowH, fill, colors.line, c === 0 ? 13 : 11);
      if (c === 0) {
        addRule(slide25, `usecase-map-row-accent-${r}`, { left: cx, top: top + 44 + r * rowH, width: 5, height: rowH }, [colors.green, colors.blue, colors.violet, colors.amber, colors.teal][r]);
      }
      cx += col[c];
    });
  });
  addText(slide25, "usecase-map-bottom", "Release rule: no new domain slice scales until identity, consent, ACL, evidence, observability, and rollback gates are proven for the prior slice.", { left: 100, top: 604, width: 1030, height: 32 }, {
    fontSize: 18,
    color: colors.ink,
    bold: true,
    alignment: "center",
  });
  setNotes(slide25, [
    "This slide is the business use-case map.",
    "The key message is release discipline. TPP and consent are the stronger baseline. Account access is the first resource slice. Loan and payment are designed but need implementation through typed ACL ports and mediator/outbox.",
    "Do not let the discussion jump directly to all capabilities at once. The platform should mature by domain slice.",
  ]);

  addHeader(slide26, 26, "Roadmap hardens controls before business expansion", "CAPABILITY ROADMAP");
  addText(slide26, "roadmap-subtitle", "The safest funding sequence is control hardening first, then BaaS-backed resource delivery, then payment resilience, then ecosystem scale.", { left: 64, top: 176, width: 1060, height: 46 }, {
    fontSize: 18,
    color: colors.text,
  });
  addRule(slide26, "roadmap-spine", { left: 132, top: 280, width: 1010, height: 4 }, colors.line);
  const phases = [
    ["0-90 days", "Harden the control spine", "DPoP, mTLS, Kong routes, Mongo consent, Keycloak tests, semantic-cache telemetry, OpenTelemetry, threat models, JVM baselines.", colors.red],
    ["90-180 days", "Deliver account resource slice", "Typed account ACL, entitlement checks, balances, transactions, audit events, OpenAPI validation, silver-copy freshness rules.", colors.blue],
    ["180-270 days", "Add loan and payment slices", "Loan list, schedule, payoff, credit offers, payment consent, payment submit/status, mediator outbox, idempotency, retry/DLQ.", colors.amber],
    ["270+ days", "Scale partner and agent economy", "Developer catalogue, partner quotas, ROI dashboard, model-route SLOs, Confluence publication, skill promotion, production evidence packs.", colors.green],
  ];
  phases.forEach((phase, idx) => {
    const x = 84 + idx * 292;
    addText(slide26, `roadmap-dot-${idx}`, "●", { left: x + 106, top: 258, width: 40, height: 38 }, {
      fontSize: 30,
      color: phase[3],
      alignment: "center",
    });
    addPhase(slide26, idx, phase[0], phase[1], phase[2], phase[3], x, 312);
  });
  addRect(slide26, "roadmap-bottom-callout", { left: 98, top: 618, width: 1080, height: 42 }, "#ecfeff", "#67e8f9");
  addText(slide26, "roadmap-bottom-text", "Decision gate for every phase: tested control + traceable evidence + named owner + HITL approval + rollback path.", { left: 128, top: 630, width: 1016, height: 20 }, {
    fontSize: 17,
    color: colors.ink,
    bold: true,
    alignment: "center",
  });
  setNotes(slide26, [
    "This is the roadmap slide.",
    "The sequence is deliberately conservative: harden controls first, then account resource, then loans and payments, then ecosystem and Agent Economy scale.",
    "The roadmap gives leadership something fundable: clear phases, specific use cases, and exit gates that can be reviewed at CEC, ARB, CAB, and delivery steering.",
  ]);

  const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 240000 });
  await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  console.log("inserted use-case maturity, use-case map, and roadmap slides");
}

await main();
