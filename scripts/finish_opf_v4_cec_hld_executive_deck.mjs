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
    fontSize: 18,
    color: colors.text,
    typeface: "Aptos",
    autoFit: "shrinkText",
    wrap: "square",
    insets: { top: 0, right: 0, bottom: 0, left: 0 },
    ...style,
  };
  return shape;
}

function addRect(slide, name, position, fill, line = colors.line) {
  return slide.shapes.add({
    geometry: "roundRect",
    name,
    position,
    fill,
    line: { style: "solid", fill: line, width: line === "none" ? 0 : 1 },
    borderRadius: "rounded-md",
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

function addHeader(slide, page, title, kicker = "CEC DECISION CLOSE") {
  slide.background.fill = colors.bg;
  addRule(slide, `close-left-${page}`, { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, `close-kicker-${page}`, kicker, { left: 64, top: 42, width: 560, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(slide, `close-title-${page}`, title, { left: 64, top: 82, width: 940, height: 62 }, {
    fontSize: 36,
    color: colors.ink,
    bold: true,
  });
  addRule(slide, `close-title-rule-${page}`, { left: 64, top: 154, width: 164, height: 4 }, colors.teal);
  addText(slide, `close-footer-${page}`, "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
  addText(slide, `close-page-${page}`, String(page).padStart(2, "0"), { left: 1160, top: 674, width: 60, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
    alignment: "right",
  });
}

function setNotes(slide, paragraphs) {
  slide.speakerNotes.textFrame.setText(paragraphs.join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

function addPillar(slide, idx, title, body, color, left, top, width = 260) {
  addRect(slide, `pillar-${idx}`, { left, top, width, height: 146 }, colors.white, colors.line);
  addRule(slide, `pillar-accent-${idx}`, { left, top, width: 5, height: 146 }, color);
  addText(slide, `pillar-title-${idx}`, title, { left: left + 22, top: top + 18, width: width - 44, height: 28 }, {
    fontSize: 18,
    bold: true,
    color,
  });
  addText(slide, `pillar-body-${idx}`, body, { left: left + 22, top: top + 56, width: width - 44, height: 74 }, {
    fontSize: 15,
    color: colors.text,
  });
}

function addTableHeader(slide, name, left, top, width, labels) {
  addRect(slide, `${name}-header`, { left, top, width, height: 42 }, colors.ink, "none");
  const colWidth = width / labels.length;
  labels.forEach((label, idx) => {
    addText(slide, `${name}-header-${idx}`, label, { left: left + idx * colWidth + 14, top: top + 11, width: colWidth - 28, height: 20 }, {
      fontSize: 13,
      color: colors.white,
      bold: true,
    });
  });
}

function addTableRow(slide, name, row, left, top, width, fill, labels) {
  addRect(slide, `${name}-row-${row}`, { left, top, width, height: 58 }, fill, colors.line);
  const colWidth = width / labels.length;
  labels.forEach((label, idx) => {
    addText(slide, `${name}-cell-${row}-${idx}`, label, { left: left + idx * colWidth + 14, top: top + 12, width: colWidth - 28, height: 34 }, {
      fontSize: 13,
      color: colors.text,
    });
  });
}

async function main() {
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const existing = await deck.inspect({
    kind: "slide,textbox",
    search: "Approve the platform as a funded control factory",
    maxChars: 4000,
  });
  if (existing.ndjson.includes("Approve the platform as a funded control factory")) {
    console.log("skip-existing closing sequence");
    return;
  }

  {
    const slide = deck.slides.add();
    addHeader(slide, 27, "The investment case is a reusable control factory", "BUSINESS INVESTMENT LOGIC");
    addText(slide, "investment-subtitle", "Leadership is not buying another API project. The funding creates reusable controls for regulated Open Finance, BaaS provider integration, direct partner APIs, and governed AI delivery.", { left: 64, top: 178, width: 1050, height: 52 }, {
      fontSize: 18,
      color: colors.text,
    });
    addPillar(slide, 0, "Reusable regulated core", "Gateway, identity, consent, ACL, evidence, and trace controls are built once and reused by multiple OPF domains.", colors.blue, 72, 270);
    addPillar(slide, 1, "Faster accountable delivery", "Agent-FTE and Project Codex workflows generate ADRs, C4/UML, tests, CI evidence, and review packs without removing human approval.", colors.teal, 366, 270);
    addPillar(slide, 2, "Lower risk of fragmentation", "A single control spine prevents parallel partner channels, manual evidence gaps, model sprawl, and provider-coupled API designs.", colors.green, 660, 270);
    addPillar(slide, 3, "Board-ready evidence", "Every package ties Jira, W3C trace, epoch, tests, diagrams, scans, Confluence, and CAB/ARB decisions into one chain.", colors.amber, 954, 270);
    addRect(slide, "investment-close", { left: 96, top: 492, width: 1088, height: 82 }, "#e0f2fe", "#93c5fd");
    addText(slide, "investment-close-title", "Stakeholder message", { left: 126, top: 510, width: 210, height: 24 }, {
      fontSize: 17,
      bold: true,
      color: colors.blue,
    });
    addText(slide, "investment-close-body", "Fund the platform once, then reuse its controls across every OPF domain instead of funding repeated one-off integrations and manual governance cycles.", { left: 350, top: 508, width: 780, height: 42 }, {
      fontSize: 18,
      color: colors.ink,
      bold: true,
    });
    setNotes(slide, [
      "This slide reframes the ask as an investment in reusable regulated capability.",
      "The marketing message for internal stakeholders is disciplined: this is not AI theatre or another API facade. It is a control factory that makes Open Finance delivery faster, safer, and easier to evidence.",
    ]);
  }

  {
    const slide = deck.slides.add();
    addHeader(slide, 28, "CapEx builds the spine; OpEx runs the control loop", "FUNDING MODEL");
    addText(slide, "capex-opex-subtitle", "Separate build investment from steady-state operation so finance, technology, risk, and product can fund the platform without hiding run costs inside delivery projects.", { left: 64, top: 176, width: 1050, height: 46 }, {
      fontSize: 18,
      color: colors.text,
    });
    addTableHeader(slide, "funding", 72, 248, 1136, ["Investment lane", "CapEx builds", "OpEx operates", "Governance metric"]);
    const rows = [
      ["Platform controls", "Kong policies, CAAP/FAPI2, mTLS/DPoP, consent, ACL patterns", "Policy drift checks, certificate rotation, entitlement review", "Control reuse and policy pass rate"],
      ["Agent-FTE + Project Codex", "Harness, prompts, memory, workflow templates, evidence generators", "Token budget, model routing, review queues, skill promotion", "Cost per approved package"],
      ["Data and evidence", "Silver-copy patterns, outbox, lineage, trace/epoch, evidence store", "Retention, freshness checks, audit packs, Confluence publication", "Evidence completeness"],
      ["Resilience and SRE", "Telemetry, dashboards, runbooks, DR/BCP, load and JVM baselines", "SLO review, incident learning, capacity and FinOps operations", "SLO and DORA movement"],
    ];
    rows.forEach((row, idx) => addTableRow(slide, "funding", idx, 72, 290 + idx * 62, 1136, idx % 2 === 0 ? colors.white : "#f1f5f9", row));
    addText(slide, "funding-decision", "Funding decision: create a platform product line, not a hidden project cost center.", { left: 92, top: 574, width: 760, height: 28 }, {
      fontSize: 22,
      bold: true,
      color: colors.ink,
    });
    addText(slide, "funding-decision-body", "CapEx creates reusable regulated assets. OpEx keeps them safe, observable, approved, and economically controlled.", { left: 92, top: 608, width: 940, height: 28 }, {
      fontSize: 17,
      color: colors.text,
    });
    setNotes(slide, [
      "This slide gives finance and leadership a clean funding split.",
      "The CapEx side funds reusable controls and automation assets. The OpEx side funds the ongoing control loop: policy operations, model and token budgets, evidence review, SRE, and skill governance.",
    ]);
  }

  {
    const slide = deck.slides.add();
    addHeader(slide, 29, "ROI improves when evidence becomes reusable", "ROI AND CODEX LEVERAGE");
    addText(slide, "roi-subtitle", "The economic case should be measured as governed throughput: approved packages, avoided rework, reusable evidence, reduced review effort, and controlled token spend.", { left: 64, top: 176, width: 1050, height: 46 }, {
      fontSize: 18,
      color: colors.text,
    });
    addRect(slide, "roi-formula-box", { left: 78, top: 250, width: 550, height: 178 }, colors.white, colors.line);
    addText(slide, "roi-formula-title", "Portfolio ROI formula", { left: 104, top: 272, width: 250, height: 26 }, {
      fontSize: 20,
      bold: true,
      color: colors.teal,
    });
    addText(slide, "roi-formula", "Benefit = hours avoided + rework avoided + audit prep avoided + risk defects avoided + lead-time value - AI/platform/human approval cost", { left: 104, top: 312, width: 470, height: 82 }, {
      fontSize: 20,
      color: colors.ink,
      bold: true,
    });
    addRect(slide, "roi-scenario-box", { left: 666, top: 250, width: 520, height: 178 }, "#ecfdf5", "#86efac");
    addText(slide, "roi-scenario-title", "Illustrative working scenario", { left: 694, top: 272, width: 320, height: 26 }, {
      fontSize: 20,
      bold: true,
      color: colors.green,
    });
    addText(slide, "roi-scenario", "12 CEC/HLD packages per year x 350-550 baseline hours x 30-45% avoidable review/rework = 1,260-2,970 hours released before risk benefits.", { left: 694, top: 312, width: 440, height: 78 }, {
      fontSize: 19,
      color: colors.ink,
      bold: true,
    });
    const metrics = [
      ["5.8714", "planning cost units for one AI-assisted evidence draft, using local model-tier assumptions"],
      ["985k / 242k", "estimated input/output tokens across Agent1-Agent10 for one package"],
      ["1,260-2,970h", "scenario capacity release if review/rework drops by 30-45%"],
      ["Measured", "approval cycle time, evidence reuse, risk defects, token spend, SLO/DORA"],
    ];
    metrics.forEach((metric, idx) => {
      const left = 84 + idx * 282;
      addText(slide, `roi-metric-value-${idx}`, metric[0], { left, top: 476, width: 196, height: 34 }, {
        fontSize: idx === 1 ? 25 : 28,
        bold: true,
        color: [colors.teal, colors.blue, colors.green, colors.amber][idx],
        alignment: "center",
      });
      addText(slide, `roi-metric-label-${idx}`, metric[1], { left: left - 12, top: 518, width: 220, height: 58 }, {
        fontSize: 13,
        color: colors.text,
        alignment: "center",
      });
    });
    addText(slide, "roi-footnote", "Scenario is a planning model for internal funding. Replace assumptions with telemetry from the harness, CI/CD, Jira, Confluence, and runtime traces.", { left: 84, top: 618, width: 1030, height: 24 }, {
      fontSize: 13,
      color: colors.muted,
    });
    setNotes(slide, [
      "This slide deliberately uses a transparent ROI model rather than unsupported ROI claims.",
      "Project Codex and Agent-FTE value should be sold as capacity release and evidence reuse. The token cost for one draft package is not the economic risk; uncontrolled loops, repeated context loading, and review rework are.",
    ]);
  }

  {
    const slide = deck.slides.add();
    addHeader(slide, 30, "Project Codex defines the OPF agent equation", "SYSTEM CODEX SOURCE OF TRUTH");
    addText(slide, "codex-subtitle", "Project Codex is the OPF source of truth: a governed architecture book that binds language, rules, decisions, interdependencies, context, and evidence before agents or teams act.", { left: 64, top: 176, width: 1050, height: 52 }, {
      fontSize: 18,
      color: colors.text,
    });
    addRect(slide, "system-codex-equation-band", { left: 74, top: 228, width: 1132, height: 174 }, "#e0f2fe", "#93c5fd");
    addText(slide, "system-codex-equation-label", "OPF agent equation", { left: 96, top: 238, width: 220, height: 22 }, {
      fontSize: 16,
      bold: true,
      color: colors.blue,
    });
    addText(slide, "system-codex-equation", "Agent-FTE = Model Profile + Managed Harness + Bounded Skill + Governed OPF Context", { left: 314, top: 236, width: 780, height: 24 }, {
      fontSize: 19,
      bold: true,
      color: colors.ink,
    });
    const flow = [
      ["Model Profile", "Replaceable compute by quality, economy, latency, and context fit."],
      ["Managed Harness", "Tools, memory, routing, budget gates, traces, and stop paths."],
      ["Bounded Skill", "Agent-FTE role, RACI owner, tool contract, and evidence duty."],
      ["Governed OPF Context", "CBUAE, Nebras, CAAP/FAPI, ACL, data policy, freshness, provenance."],
    ];
    flow.forEach((item, idx) => {
      const left = 110 + idx * 270;
      const color = [colors.blue, colors.teal, colors.amber, colors.green][idx];
      addRect(slide, `codex-flow-${idx}`, { left, top: 282, width: 218, height: 92 }, colors.white, colors.line);
      addRule(slide, `codex-flow-accent-${idx}`, { left, top: 282, width: 218, height: 5 }, color);
      addText(slide, `codex-flow-title-${idx}`, item[0], { left: left + 16, top: 302, width: 186, height: 22 }, {
        fontSize: 17,
        color,
        bold: true,
        alignment: "center",
      });
      addText(slide, `codex-flow-body-${idx}`, item[1], { left: left + 16, top: 332, width: 186, height: 30 }, {
        fontSize: 12,
        color: colors.text,
        alignment: "center",
      });
      if (idx < flow.length - 1) {
        addText(slide, `codex-arrow-${idx}`, "+", { left: left + 230, top: 310, width: 32, height: 34 }, {
          fontSize: 30,
          bold: true,
          color: colors.muted,
          alignment: "center",
        });
      }
    });
    const pillars = [
      ["Project Lexicon", "OPF terms, acronyms, agent names, domain language.", colors.blue],
      ["Principles", "API, identity, data, AI security, resilience rules.", colors.teal],
      ["Decision History", "ADRs, rejected options, CAB and ARB rationale.", colors.amber],
      ["Interdependencies", "C4/UML maps for services, teams, tools, providers.", colors.green],
      ["Evidence Index", "Jira, trace, epoch, tests, CI, Confluence links.", colors.red],
    ];
    pillars.forEach((pillar, idx) => {
      const left = 72 + idx * 226;
      addRect(slide, `codex-pillar-${idx}`, { left, top: 430, width: 190, height: 112 }, colors.white, colors.line);
      addRule(slide, `codex-pillar-accent-${idx}`, { left, top: 430, width: 190, height: 5 }, pillar[2]);
      addText(slide, `codex-pillar-title-${idx}`, pillar[0], { left: left + 14, top: 454, width: 162, height: 24 }, {
        fontSize: 16,
        bold: true,
        color: pillar[2],
        alignment: "center",
      });
      addText(slide, `codex-pillar-body-${idx}`, pillar[1], { left: left + 14, top: 486, width: 162, height: 38 }, {
        fontSize: 11,
        color: colors.text,
        alignment: "center",
      });
    });
    addRect(slide, "codex-marketing-box", { left: 96, top: 584, width: 1088, height: 64 }, "#fff7ed", "#fdba74");
    addText(slide, "codex-marketing-title", "Why it matters", { left: 128, top: 604, width: 180, height: 24 }, {
      fontSize: 18,
      color: colors.amber,
      bold: true,
    });
    addText(slide, "codex-marketing-body", "Project Codex prevents interpretation drift: every agent output and governance decision traces back to the same vocabulary, principles, ADRs, dependency maps, and approved context evidence.", { left: 314, top: 598, width: 806, height: 40 }, {
      fontSize: 17,
      color: colors.ink,
      bold: true,
    });
    setNotes(slide, [
      "Use this slide as the OPF System Codex slide.",
      "The attached reference used the agent equation and Enterprise Context Architecture doctrine. This OPF version translates that pattern into the V4 platform: Agent-FTE equals model profile plus managed harness plus bounded skill plus governed OPF context.",
      "Project Codex is the authoritative OPF architecture source of truth: lexicon, principles, ADR history, dependency maps, evidence lineage, and context rules.",
    ]);
  }

  {
    const slide = deck.slides.add();
    addHeader(slide, 31, "Approve the platform as a funded control factory", "DECISION REQUIRED");
    addText(slide, "decision-subtitle", "The recommended decision is not full production release. It is approval to industrialize the architecture baseline through one funded, governed production-hardening path.", { left: 64, top: 176, width: 1050, height: 48 }, {
      fontSize: 18,
      color: colors.text,
    });
    const asks = [
      ["Approve", "Enterprise Agentive OPF Platform V4 as the Open Finance and agentive delivery control baseline."],
      ["Fund", "90-day hardening for identity, mTLS/DPoP, consent persistence, outbox, observability, AI security, JVM/SRE, and evidence automation."],
      ["Assign", "Named Front Deployed Engineer, product owner, platform owner, Agent5/7/8/9 owners, risk, compliance, data, finance, and CAB/ARB reviewers."],
      ["Unblock", "BaaS provider sandbox, CMDB, Jira, Slack, Confluence, IdP, gateway, secrets, telemetry, and evidence-store integration access."],
    ];
    asks.forEach((ask, idx) => {
      const row = Math.floor(idx / 2);
      const col = idx % 2;
      const left = 84 + col * 566;
      const top = 264 + row * 132;
      const color = [colors.blue, colors.green, colors.amber, colors.red][idx];
      addRect(slide, `decision-ask-${idx}`, { left, top, width: 510, height: 100 }, colors.white, colors.line);
      addText(slide, `decision-ask-title-${idx}`, ask[0], { left: left + 24, top: top + 22, width: 116, height: 26 }, {
        fontSize: 22,
        bold: true,
        color,
      });
      addText(slide, `decision-ask-body-${idx}`, ask[1], { left: left + 148, top: top + 18, width: 320, height: 58 }, {
        fontSize: 15,
        color: colors.text,
      });
    });
    addText(slide, "decision-close-title", "Decision wording", { left: 92, top: 548, width: 200, height: 26 }, {
      fontSize: 18,
      bold: true,
      color: colors.teal,
    });
    addText(slide, "decision-close-body", "Approve V4 as the governed architecture baseline and fund the first production hardening release, with monthly evidence-based steering through CEC, ARB, CAB, and delivery leadership.", { left: 292, top: 544, width: 810, height: 46 }, {
      fontSize: 20,
      color: colors.ink,
      bold: true,
    });
    addText(slide, "decision-last-line", "Cost of delay: one-off integration spend, repeated evidence work, fragmented AI experiments, and slower regulated delivery.", { left: 92, top: 620, width: 1000, height: 24 }, {
      fontSize: 15,
      color: colors.red,
      bold: true,
    });
    setNotes(slide, [
      "End here. This is the decision slide.",
      "Be explicit that the ask is bounded: approve the baseline, fund hardening, assign owners, and unblock integrations. It is not a request to declare production completion.",
      "The closing pressure is that inaction has a cost: duplicated integrations, governance rework, fragmented AI experiments, and slower Open Finance delivery.",
    ]);
  }

  const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 220000 });
  await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  console.log(`finished ${deckPath}`);
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
