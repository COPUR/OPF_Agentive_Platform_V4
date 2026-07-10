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
  slate: "#334155",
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
    fontSize: 15,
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

function addHeader(slide, page, title, kicker = "EXCEPTION PATHS") {
  slide.background.fill = colors.bg;
  addRule(slide, `exception-left-${page}`, { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, `exception-kicker-${page}`, kicker, { left: 64, top: 42, width: 620, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(slide, `exception-title-${page}`, title, { left: 64, top: 82, width: 1040, height: 62 }, {
    fontSize: 35,
    color: colors.ink,
    bold: true,
  });
  addRule(slide, `exception-title-rule-${page}`, { left: 64, top: 154, width: 164, height: 4 }, colors.teal);
  addText(slide, `exception-footer-${page}`, "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
  addText(slide, `exception-page-${page}`, String(page).padStart(2, "0"), { left: 1160, top: 674, width: 60, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
    alignment: "right",
  });
}

function setNotes(slide, paragraphs) {
  slide.speakerNotes.textFrame.setText(paragraphs.join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

function addChip(slide, name, text, left, top, width, color, fill = colors.white) {
  addRect(slide, `${name}-box`, { left, top, width, height: 50 }, fill, color, "rounded-md");
  addText(slide, `${name}-text`, text, { left: left + 12, top: top + 14, width: width - 24, height: 22 }, {
    fontSize: 16,
    color,
    bold: true,
    alignment: "center",
  });
}

function addSmallCard(slide, idx, title, body, color, left, top, width = 246, height = 128) {
  addRect(slide, `exception-card-${idx}`, { left, top, width, height }, colors.white, colors.line);
  addRule(slide, `exception-card-accent-${idx}`, { left, top, width, height: 5 }, color);
  addText(slide, `exception-card-title-${idx}`, title, { left: left + 16, top: top + 20, width: width - 32, height: 24 }, {
    fontSize: 17,
    color,
    bold: true,
  });
  addText(slide, `exception-card-body-${idx}`, body, { left: left + 16, top: top + 54, width: width - 32, height: height - 70 }, {
    fontSize: 13,
    color: colors.text,
  });
}

function addMatrixHeader(slide, name, left, top, widths, labels) {
  let x = left;
  labels.forEach((label, idx) => {
    addRect(slide, `${name}-header-${idx}`, { left: x, top, width: widths[idx], height: 38 }, colors.ink, "none", "rounded-sm");
    addText(slide, `${name}-header-text-${idx}`, label, { left: x + 10, top: top + 10, width: widths[idx] - 20, height: 18 }, {
      fontSize: 12,
      color: colors.white,
      bold: true,
    });
    x += widths[idx];
  });
}

function addMatrixRow(slide, name, rowIndex, left, top, widths, cells, accent) {
  let x = left;
  cells.forEach((cell, idx) => {
    const fill = rowIndex % 2 === 0 ? colors.white : "#f1f5f9";
    addRect(slide, `${name}-r${rowIndex}-c${idx}`, { left: x, top, width: widths[idx], height: 58 }, fill, colors.line, "rounded-sm");
    if (idx === 0) {
      addRule(slide, `${name}-accent-${rowIndex}`, { left: x, top, width: 5, height: 58 }, accent);
    }
    addText(slide, `${name}-text-r${rowIndex}-c${idx}`, cell, { left: x + 10, top: top + 9, width: widths[idx] - 20, height: 42 }, {
      fontSize: idx === 0 ? 12 : 11,
      color: idx === 0 ? colors.ink : colors.text,
      bold: idx === 0,
    });
    x += widths[idx];
  });
}

function addExceptionPair(slide, domainKey, left, top, techTitle, techBody, businessTitle, businessBody) {
  addRect(slide, `${domainKey}-tech`, { left, top, width: 500, height: 138 }, "#eff6ff", "#93c5fd");
  addText(slide, `${domainKey}-tech-title`, "Most probable technical exception", { left: left + 22, top: top + 20, width: 360, height: 24 }, {
    fontSize: 18,
    color: colors.blue,
    bold: true,
  });
  addText(slide, `${domainKey}-tech-name`, techTitle, { left: left + 22, top: top + 52, width: 440, height: 26 }, {
    fontSize: 19,
    color: colors.ink,
    bold: true,
  });
  addText(slide, `${domainKey}-tech-body`, techBody, { left: left + 22, top: top + 88, width: 440, height: 34 }, {
    fontSize: 13,
    color: colors.text,
  });

  addRect(slide, `${domainKey}-business`, { left: left + 540, top, width: 500, height: 138 }, "#fff7ed", "#fdba74");
  addText(slide, `${domainKey}-business-title`, "Most probable business exception", { left: left + 562, top: top + 20, width: 360, height: 24 }, {
    fontSize: 18,
    color: colors.amber,
    bold: true,
  });
  addText(slide, `${domainKey}-business-name`, businessTitle, { left: left + 562, top: top + 52, width: 440, height: 26 }, {
    fontSize: 19,
    color: colors.ink,
    bold: true,
  });
  addText(slide, `${domainKey}-business-body`, businessBody, { left: left + 562, top: top + 88, width: 440, height: 34 }, {
    fontSize: 13,
    color: colors.text,
  });
}

function addHandlingPath(slide, key, steps, colorsForSteps) {
  const left = 82;
  const top = 400;
  const width = 176;
  steps.forEach((step, idx) => {
    const x = left + idx * 210;
    addRect(slide, `${key}-step-${idx}`, { left: x, top, width, height: 110 }, colors.white, colors.line);
    addRule(slide, `${key}-step-accent-${idx}`, { left: x, top, width, height: 5 }, colorsForSteps[idx]);
    addText(slide, `${key}-step-num-${idx}`, `0${idx + 1}`, { left: x + 14, top: top + 20, width: 42, height: 24 }, {
      fontSize: 19,
      color: colorsForSteps[idx],
      bold: true,
    });
    addText(slide, `${key}-step-title-${idx}`, step[0], { left: x + 58, top: top + 22, width: 98, height: 22 }, {
      fontSize: 15,
      color: colors.ink,
      bold: true,
      alignment: "center",
    });
    addText(slide, `${key}-step-body-${idx}`, step[1], { left: x + 14, top: top + 54, width: 148, height: 40 }, {
      fontSize: 11,
      color: colors.text,
      alignment: "center",
    });
    if (idx < steps.length - 1) {
      addText(slide, `${key}-arrow-${idx}`, ">", { left: x + width + 12, top: top + 37, width: 24, height: 28 }, {
        fontSize: 22,
        color: colors.muted,
        bold: true,
        alignment: "center",
      });
    }
  });
}

function addOwnerBar(slide, key, owners, decision) {
  addRect(slide, `${key}-owner-bar`, { left: 96, top: 548, width: 1088, height: 72 }, "#ecfeff", "#99f6e4");
  addText(slide, `${key}-owner-title`, "Owner and evidence", { left: 124, top: 570, width: 190, height: 22 }, {
    fontSize: 17,
    color: colors.teal,
    bold: true,
  });
  addText(slide, `${key}-owner-body`, owners, { left: 328, top: 560, width: 406, height: 42 }, {
    fontSize: 15,
    color: colors.ink,
    bold: true,
  });
  addText(slide, `${key}-owner-decision`, decision, { left: 758, top: 560, width: 370, height: 42 }, {
    fontSize: 15,
    color: colors.text,
  });
}

async function renumberFooterPages(deck) {
  const snapshot = await deck.inspect({ kind: "textbox", maxChars: 900000 });
  for (const line of snapshot.ndjson.split("\n")) {
    if (!line.trim()) continue;
    const record = JSON.parse(line);
    if (record.kind !== "textbox") continue;
    if (!record.name || !record.name.includes("page")) continue;
    if (!record.bbox || record.bbox[0] < 1100 || record.bbox[1] < 650) continue;
    if (!/^\d+$/.test(record.text)) continue;
    if (record.text === String(record.slide)) continue;
    const target = deck.resolve(record.id);
    target.text.replace(record.text, String(record.slide));
    target.text = String(record.slide);
  }
}

async function main() {
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const existing = await deck.inspect({
    kind: "slide,textbox",
    search: "Exceptions are designed as controlled paths",
    maxChars: 4000,
  });
  if (existing.ndjson.includes("Exceptions are designed as controlled paths")) {
    console.log("skip-existing exception-path slides");
    await renumberFooterPages(deck);
    const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 260000 });
    await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
    const pptx = await PresentationFile.exportPptx(deck);
    await pptx.save(deckPath);
    return;
  }

  let inserted = deck.slides.insert({ after: 25 });
  const slide27 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide28 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide29 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide30 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide31 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide32 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide33 = inserted.slide;
  inserted = deck.slides.insert({ after: inserted.index });
  const slide34 = inserted.slide;

  addHeader(slide27, 27, "Exceptions are designed as controlled paths", "EXCEPTION OPERATING MODEL");
  addText(slide27, "exception-model-subtitle", "The exception model treats failure as a designed branch. Each path must stop unsafe work, preserve customer and regulator trust, recover deliberately, and leave evidence.", { left: 64, top: 176, width: 1060, height: 46 }, {
    fontSize: 18,
    color: colors.text,
  });
  const flow = [
    ["Detect", colors.blue],
    ["Classify", colors.violet],
    ["Contain", colors.red],
    ["Recover", colors.green],
    ["Evidence", colors.teal],
    ["Learn", colors.amber],
  ];
  flow.forEach((item, idx) => {
    const x = 80 + idx * 188;
    addChip(slide27, `exception-flow-${idx}`, item[0], x, 258, 142, item[1], "#ffffff");
    if (idx < flow.length - 1) {
      addText(slide27, `exception-flow-arrow-${idx}`, ">", { left: x + 148, top: 269, width: 24, height: 28 }, {
        fontSize: 22,
        color: colors.muted,
        bold: true,
        alignment: "center",
      });
    }
  });
  addSmallCard(slide27, "lane-tech", "Technical lane", "Runtime, platform, provider, model, cache, pipeline, telemetry, or integration failure.", colors.blue, 114, 372, 330, 124);
  addSmallCard(slide27, "lane-business", "Business lane", "Consent, eligibility, risk, entitlement, approval, product-rule, or stakeholder exception.", colors.amber, 474, 372, 330, 124);
  addSmallCard(slide27, "lane-principles", "Design principles", "Fail closed for trust. Use deterministic fallback for ambiguity. Require HITL for regulated side effects.", colors.teal, 834, 372, 330, 124);
  addRect(slide27, "exception-model-proof", { left: 96, top: 548, width: 1088, height: 70 }, "#f0fdf4", "#86efac");
  addText(slide27, "exception-model-proof-title", "Board-safe exception rule", { left: 124, top: 569, width: 260, height: 24 }, {
    fontSize: 18,
    color: colors.green,
    bold: true,
  });
  addText(slide27, "exception-model-proof-body", "No exception is successful until the user-safe response, W3C trace, epoch evidence, owning agent, retry or approval state, and testable recovery rule are recorded.", { left: 398, top: 562, width: 720, height: 38 }, {
    fontSize: 18,
    color: colors.ink,
    bold: true,
  });
  setNotes(slide27, [
    "This slide sets the exception philosophy.",
    "We are not only listing errors. We are showing a controlled branch for every failure class: detect, classify, contain, recover, evidence, and learn.",
    "This aligns with FAPI-style fail-closed security, modern reliability principles, and AI-native deterministic exit controls.",
  ]);

  addHeader(slide28, 28, "Access and resource reads have explicit exception branches", "USE-CASE EXCEPTION CATALOGUE");
  addText(slide28, "exception-catalogue-a-subtitle", "The first release slice should prove exception handling for TPP onboarding, consent/SCA, accounts, balances, and transactions before expanding into loan and payment domains.", { left: 64, top: 176, width: 1060, height: 42 }, {
    fontSize: 18,
    color: colors.text,
  });
  const widthsA = [164, 246, 246, 338, 142];
  addMatrixHeader(slide28, "catalogue-a", 64, 242, widthsA, ["Use case", "Technical exception", "Business exception", "Handling path", "Evidence owner"]);
  [
    ["TPP application", "IdP provisioning adapter unavailable", "High-risk evidence or reviewer conflict", "Keep application PENDING_REVIEW, open HITL Jira gate, preserve audit package", "Agent4 + Agent3"],
    ["Consent lifecycle", "JWT, mTLS, DPoP, or SCA callback proof fails", "Consent revoked, expired, or scope not authorized", "Fail closed, return standards error, record deny decision with trace and epoch", "Identity + Agent3"],
    ["Account list", "BaaS account API timeout or mapping error", "Customer account not entitled for consented TPP", "Use circuit breaker and optional fresh silver copy; otherwise 503 or 403 with audit", "Agent6 + Agent9"],
    ["Balance read", "Silver-copy freshness SLA breached", "Balance scope missing or minimized field forbidden", "Bypass stale projection to source or return stale-data-safe response per policy", "Agent8 + Agent9"],
    ["Transactions read", "Pagination/date filter or provider schema drift", "Consent purpose does not allow transaction history", "Reject invalid filter, contract-test adapter, deny unsupported purpose", "Agent6 + Agent8"],
  ].forEach((row, idx) => addMatrixRow(slide28, "catalogue-a", idx, 64, 282 + idx * 58, widthsA, row, [colors.teal, colors.green, colors.blue, colors.sky, colors.violet][idx]));
  addText(slide28, "exception-catalogue-a-bottom", "Release guard: these paths need negative tests before the first BaaS-backed resource slice is promoted beyond sandbox.", { left: 92, top: 608, width: 1020, height: 26 }, {
    fontSize: 17,
    color: colors.ink,
    bold: true,
    alignment: "center",
  });
  setNotes(slide28, [
    "This is the exception catalogue for the first launchable slice.",
    "The main message is that account and resource access should launch only with negative tests for proof failure, consent denial, provider timeout, stale projections, schema drift, and entitlement denial.",
  ]);

  addHeader(slide29, 29, "Loans, payments, and agents need stronger exception controls", "USE-CASE EXCEPTION CATALOGUE");
  addText(slide29, "exception-catalogue-b-subtitle", "Loan and payment paths introduce stronger side effects, freshness, idempotency, risk, and reconciliation requirements. Agentive delivery adds model-risk and approval exceptions.", { left: 64, top: 176, width: 1060, height: 42 }, {
    fontSize: 18,
    color: colors.text,
  });
  const widthsB = [164, 246, 246, 338, 142];
  addMatrixHeader(slide29, "catalogue-b", 64, 242, widthsB, ["Use case", "Technical exception", "Business exception", "Handling path", "Evidence owner"]);
  [
    ["Loan list", "Loan adapter returns incompatible provider contract", "Loan hidden by entitlement or product status", "Map to OPF error, quarantine contract drift, deny non-entitled resource", "Agent6 + Agent8"],
    ["Schedule/payoff", "Quote or schedule freshness expired", "Customer requests quote outside valid product rules", "Re-fetch authoritative source, time-box quote, return validity and denial reason", "Agent8 + Agent10"],
    ["Credit offers", "Risk API unavailable or slow", "Eligibility/risk policy declines offer", "Degrade to no-offer response with reason code and evidence, no model override", "Agent3 + Agent10"],
    ["Payment consent", "Idempotency store, signature, or consent-state conflict", "Debtor, creditor, amount, currency, or purpose mismatch", "Reject before side effect, preserve idempotency key, route to HITL if disputed", "Agent6 + Agent3"],
    ["Payment submit/status", "Timeout after accepted command creates uncertainty", "Insufficient funds, sanction/risk block, or business cutoff", "Outbox, saga, status projection, reconciliation, compensation, DLQ", "Agent7 + Agent9"],
    ["Agentive SDLC", "DLP, budget, cache, model route, or memory trust fails", "CAB/HITL rejection or PRD scope conflict", "Stop side effect, deterministic fallback, Jira approval gate, memory freeze if needed", "Agent5 + Agent4"],
  ].forEach((row, idx) => addMatrixRow(slide29, "catalogue-b", idx, 64, 270 + idx * 50, widthsB, row, [colors.violet, colors.sky, colors.green, colors.amber, colors.red, colors.teal][idx]));
  addText(slide29, "exception-catalogue-b-bottom", "Release guard: payment and agentive write paths must prove idempotency, replay, compensation, HITL, and no-direct-model-side-effect behavior.", { left: 90, top: 608, width: 1040, height: 28 }, {
    fontSize: 17,
    color: colors.ink,
    bold: true,
    alignment: "center",
  });
  setNotes(slide29, [
    "This slide covers higher-risk domains.",
    "The most important line is payment submit/status. If the provider times out after a command is accepted, the platform must not retry blindly. It needs outbox, saga state, status projection, reconciliation, compensation, and DLQ handling.",
  ]);

  addHeader(slide30, 30, "TPP and consent exceptions fail closed first", "DOMAIN PLAYBOOK");
  addText(slide30, "tpp-consent-subtitle", "This domain protects trust entry. The handling path should be strict because a false permit is worse than a user-visible denial that can be remediated.", { left: 64, top: 176, width: 1060, height: 44 }, {
    fontSize: 18,
    color: colors.text,
  });
  addExceptionPair(
    slide30,
    "tpp-consent",
    82,
    244,
    "Proof or SCA callback fails",
    "Issuer, audience, scope, expiry, client binding, mTLS, DPoP, or interaction proof cannot be verified.",
    "High-risk TPP or revoked consent",
    "Evidence is incomplete, reviewer risk is high, consent is revoked, expired, or lacks the requested resource scope.",
  );
  addHandlingPath(slide30, "tpp-consent", [
    ["Fail closed", "No OPF resource or provider call."],
    ["Return safe error", "401/403/409 with correlation."],
    ["Open HITL", "Jira gate for risk or dispute."],
    ["Audit", "Trace, epoch, consent state, proof result."],
    ["Remediate", "Re-auth, re-submit, or deny."],
  ], [colors.red, colors.blue, colors.amber, colors.teal, colors.green]);
  addOwnerBar(slide30, "tpp-consent", "Identity service, Agent3 Compliance, Agent4 Stakeholder Signoff.", "Principles: FAPI-aligned sender-constrained proofing, least privilege, deny-by-default, and auditable human override.");
  setNotes(slide30, [
    "For TPP and consent, the highest-probability technical exception is a proof failure: a bad JWT claim, expired token, missing DPoP, mTLS mismatch, or bad SCA callback.",
    "The highest-probability business exception is a high-risk TPP application or a revoked, expired, or insufficient consent.",
    "The path is deliberately strict: fail closed, return a standards-aligned error, open HITL only where remediation is possible, and record evidence.",
  ]);

  addHeader(slide31, 31, "AISP reads degrade only when data remains trustworthy", "DOMAIN PLAYBOOK");
  addText(slide31, "aisp-subtitle", "Account, balance, and transaction reads can use resilience patterns, but stale or over-scoped data must never be disguised as normal Open Finance output.", { left: 64, top: 176, width: 1060, height: 44 }, {
    fontSize: 18,
    color: colors.text,
  });
  addExceptionPair(
    slide31,
    "aisp",
    82,
    244,
    "BaaS read timeout or stale silver copy",
    "Provider account/balance/transaction API times out, schema drifts, or the CQRS projection breaches freshness SLA.",
    "Consent scope or ownership mismatch",
    "TPP asks for an account, balance, date range, or transaction field outside the consented purpose and resource binding.",
  );
  addHandlingPath(slide31, "aisp", [
    ["Check consent", "Scope, resource, expiry, purpose."],
    ["Try source", "Timeout, retry budget, circuit breaker."],
    ["Check freshness", "Silver-copy SLA and lineage."],
    ["Respond safely", "Fresh data, 403, 503, or stale-safe status."],
    ["Observe", "Latency, stale, deny, adapter drift."],
  ], [colors.green, colors.blue, colors.sky, colors.amber, colors.teal]);
  addOwnerBar(slide31, "aisp", "Agent6 OPF Architect, Agent8 Data Architect, Agent9 SRE Architect.", "Principles: circuit breaker, bulkhead, freshness SLA, data minimization, source lineage, OpenTelemetry, and contract tests.");
  setNotes(slide31, [
    "For AISP, the common technical exception is not a dramatic outage. It is timeout, stale projection, or provider schema drift.",
    "The common business exception is scope or resource mismatch: the TPP has a consent, but not for that account, field, period, or purpose.",
    "This slide makes the silver-copy rule clear: it is allowed only when freshness, lineage, and consent visibility remain trustworthy.",
  ]);

  addHeader(slide32, 32, "Loan exceptions protect freshness and eligibility", "DOMAIN PLAYBOOK");
  addText(slide32, "loan-subtitle", "Loans introduce quotes, schedules, eligibility, and risk decisions. The system must separate technical uncertainty from a business decline that should be explained.", { left: 64, top: 176, width: 1060, height: 44 }, {
    fontSize: 18,
    color: colors.text,
  });
  addExceptionPair(
    slide32,
    "loan",
    82,
    244,
    "Payoff quote or schedule freshness expires",
    "Provider quote, schedule, or risk response is missing, expired, incompatible, or older than the permitted freshness window.",
    "Eligibility or entitlement denial",
    "Customer is not entitled to the loan resource, product state is restricted, or credit-offer policy declines eligibility.",
  );
  addHandlingPath(slide32, "loan", [
    ["Revalidate", "Consent, entitlement, product state."],
    ["Refresh source", "No stale quote reuse."],
    ["Map reason", "OPF code plus validity window."],
    ["No override", "Model cannot change risk decline."],
    ["Evidence", "Quote version, trace, policy result."],
  ], [colors.green, colors.blue, colors.amber, colors.red, colors.teal]);
  addOwnerBar(slide32, "loan", "Agent8 Data Architect, Agent10 Business Architect, Agent3 Compliance.", "Principles: source-of-record authority, quote validity, explainable denial, policy-as-code, and deterministic no-offer fallback.");
  setNotes(slide32, [
    "For loans, the highest-probability technical issue is freshness: payoff quotes, schedules, and credit offers can expire or drift from the provider contract.",
    "The highest-probability business exception is entitlement or eligibility denial.",
    "The important rule is no model override. An AI agent can summarize or route, but it cannot turn a risk decline into an offer.",
  ]);

  addHeader(slide33, 33, "Payment exceptions require idempotent recovery", "DOMAIN PLAYBOOK");
  addText(slide33, "payment-subtitle", "Payment flows are the hardest domain because ambiguity after command acceptance can create duplicate, lost, or disputed side effects.", { left: 64, top: 176, width: 1060, height: 44 }, {
    fontSize: 18,
    color: colors.text,
  });
  addExceptionPair(
    slide33,
    "payment",
    82,
    244,
    "Timeout after payment command accepted",
    "The mediator accepted an idempotent command but the BaaS payment adapter timed out before final status was confirmed.",
    "Consent, funds, sanctions, or cutoff decline",
    "The submitted payment no longer matches consent, balance is insufficient, risk blocks execution, or business cutoff rules apply.",
  );
  addHandlingPath(slide33, "payment", [
    ["Persist command", "Idempotency key and outbox."],
    ["Execute once", "Saga worker and retry budget."],
    ["Reconcile", "Provider status projection."],
    ["Compensate", "Reverse or manual repair path."],
    ["Notify", "User-safe status and evidence."],
  ], [colors.blue, colors.green, colors.sky, colors.red, colors.teal]);
  addOwnerBar(slide33, "payment", "Agent6 OPF Architect, Agent7 DevSecOps, Agent9 SRE Architect.", "Principles: transactional outbox, saga, idempotent consumer, DLQ, reconciliation, compensation, and status projection.");
  setNotes(slide33, [
    "This is the most important technical playbook for payments.",
    "A timeout after acceptance is not the same as a failed payment. Retrying without idempotency can duplicate a payment. Returning success without reconciliation can mislead the TPP or customer.",
    "The path is outbox, saga execution, status projection, reconciliation, compensation, and evidence.",
  ]);

  addHeader(slide34, 34, "Agentive delivery exceptions stop before side effects", "DOMAIN PLAYBOOK");
  addText(slide34, "agentive-subtitle", "Agent-FTE workflows can accelerate SDLC, but exceptions in DLP, budget, model route, memory trust, approval, or scope must stop automated side effects.", { left: 64, top: 176, width: 1060, height: 44 }, {
    fontSize: 18,
    color: colors.text,
  });
  addExceptionPair(
    slide34,
    "agentive",
    82,
    244,
    "AI route, cache, DLP, or memory trust fails",
    "Prompt injection, context poisoning, budget exhaustion, stale cache, low confidence, schema mismatch, or untrusted memory is detected.",
    "HITL, CAB, or scope decision rejects output",
    "Front Deployed Engineer, CAB/ARB, product owner, risk, or compliance rejects the generated design, deployment, or memory promotion.",
  );
  addHandlingPath(slide34, "agentive", [
    ["Gate input", "AI Security and DLP."],
    ["Route down", "Cache, rule, SLM, HITL."],
    ["Sandwich exit", "Accepted, fallback, or blocked."],
    ["Freeze writes", "No memory or deployment side effect."],
    ["Improve", "Skill update only after approval."],
  ], [colors.red, colors.blue, colors.violet, colors.amber, colors.green]);
  addOwnerBar(slide34, "agentive", "Agent5 Code Audit Telemetry, Agent4 Signoff, Agent7 DevSecOps, Front Deployed Engineer.", "Principles: OWASP LLM controls, semantic-cache write rejection, deterministic fallback, Jira HITL, and approval-led memory promotion.");
  setNotes(slide34, [
    "This slide closes the exception chapter with the AI-native path.",
    "The likely technical failures are DLP, prompt injection, stale cache, low confidence, budget exhaustion, or memory trust failure. The likely business exception is HITL or CAB rejection.",
    "The principle is simple: agents can draft, propose, and evidence, but side effects stop until deterministic exit and approval pass.",
  ]);

  await renumberFooterPages(deck);
  const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 260000 });
  await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  console.log(`updated ${deckPath}`);
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
