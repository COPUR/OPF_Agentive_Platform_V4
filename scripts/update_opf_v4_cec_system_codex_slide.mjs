import fs from "node:fs/promises";
import path from "node:path";
import { createRequire } from "node:module";
import { pathToFileURL } from "node:url";
import { execFile } from "node:child_process";
import { promisify } from "node:util";

const repo = process.cwd();
const artifactWorkspace = process.env.ARTIFACT_TOOL_WORKSPACE;
const run = promisify(execFile);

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

async function cleanSlide30GeneratedObjects() {
  const tmpRoot = await fs.mkdtemp(path.join("/tmp", "opf-cec-slide30-"));
  const unzipDir = path.join(tmpRoot, "pptx");
  const cleanPptx = path.join(tmpRoot, "clean.pptx");
  await fs.mkdir(unzipDir, { recursive: true });

  await run("/usr/bin/unzip", ["-q", deckPath, "-d", unzipDir], { maxBuffer: 1024 * 1024 * 20 });

  const slideXmlPath = path.join(unzipDir, "ppt/slides/slide30.xml");
  let xml = await fs.readFile(slideXmlPath, "utf8");
  xml = xml.replace(/<p:sp\b[\s\S]*?<\/p:sp>/g, (match) => {
    return /name="(?:close-|codex-|system-codex-)/.test(match) ? "" : match;
  });
  await fs.writeFile(slideXmlPath, xml, "utf8");

  await run("/usr/bin/zip", ["-qr", cleanPptx, "."], {
    cwd: unzipDir,
    maxBuffer: 1024 * 1024 * 20,
  });
  await fs.copyFile(cleanPptx, deckPath);
  await fs.rm(tmpRoot, { recursive: true, force: true });
}

function setNotes(slide) {
  slide.speakerNotes.textFrame.setText([
    "Use this slide as the OPF System Codex slide.",
    "The attached reference used the agent equation and Enterprise Context Architecture doctrine. This OPF version translates that pattern into the V4 platform: Agent-FTE equals model profile plus managed harness plus bounded skill plus governed OPF context.",
    "The important message is that Project Codex is not a generic productivity tool. It is the authoritative OPF architecture source of truth: lexicon, principles, ADR history, dependency maps, evidence lineage, and context rules. It tells agents and humans what language, rules, sources, and decisions are valid.",
    "Stress that governed OPF context includes CBUAE Open Finance, Nebras and Al Tareq signals, CAAP/FAPI policy, BaaS provider ACL contracts, data classification, freshness, trust score, provenance, trace, epoch, and HITL evidence.",
  ].join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

function addEquationTerm(slide, index, title, body, color) {
  const left = 110 + index * 270;
  addRect(slide, `system-codex-equation-card-${index}`, { left, top: 282, width: 218, height: 92 }, colors.white, colors.line);
  addRule(slide, `system-codex-equation-accent-${index}`, { left, top: 282, width: 218, height: 5 }, color);
  addText(slide, `system-codex-equation-title-${index}`, title, { left: left + 16, top: 302, width: 186, height: 22 }, {
    fontSize: 18,
    bold: true,
    color,
    alignment: "center",
  });
  addText(slide, `system-codex-equation-body-${index}`, body, { left: left + 16, top: 332, width: 186, height: 30 }, {
    fontSize: 12,
    color: colors.text,
    alignment: "center",
  });
  if (index < 3) {
    addText(slide, `system-codex-plus-${index}`, "+", { left: left + 230, top: 310, width: 32, height: 34 }, {
      fontSize: 30,
      bold: true,
      color: colors.muted,
      alignment: "center",
    });
  }
}

function addCodexPillar(slide, index, title, body, color) {
  const left = 72 + index * 226;
  addRect(slide, `system-codex-pillar-${index}`, { left, top: 430, width: 190, height: 112 }, colors.white, colors.line);
  addRule(slide, `system-codex-pillar-accent-${index}`, { left, top: 430, width: 190, height: 5 }, color);
  addText(slide, `system-codex-pillar-title-${index}`, title, { left: left + 14, top: 454, width: 162, height: 24 }, {
    fontSize: 16,
    bold: true,
    color,
    alignment: "center",
  });
  addText(slide, `system-codex-pillar-body-${index}`, body, { left: left + 14, top: 486, width: 162, height: 38 }, {
    fontSize: 11,
    color: colors.text,
    alignment: "center",
  });
}

async function main() {
  await cleanSlide30GeneratedObjects();
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const slide = deck.slides.getItem(29);

  slide.background.fill = colors.bg;
  addRule(slide, "system-codex-left-accent", { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, "system-codex-kicker", "SYSTEM CODEX SOURCE OF TRUTH", { left: 64, top: 42, width: 680, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(slide, "system-codex-title", "Project Codex defines the OPF agent equation", { left: 64, top: 82, width: 1010, height: 58 }, {
    fontSize: 36,
    color: colors.ink,
    bold: true,
  });
  addRule(slide, "system-codex-title-rule", { left: 64, top: 154, width: 164, height: 4 }, colors.teal);
  addText(
    slide,
    "system-codex-subtitle",
    "Project Codex is the OPF source of truth: a governed architecture book that binds language, rules, decisions, interdependencies, context, and evidence before agents or teams act.",
    { left: 64, top: 176, width: 1088, height: 42 },
    { fontSize: 17, color: colors.text },
  );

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
  addEquationTerm(slide, 0, "Model Profile", "Replaceable compute by quality, economy, latency, and context fit.", colors.blue);
  addEquationTerm(slide, 1, "Managed Harness", "Tools, memory, routing, budget gates, traces, and stop paths.", colors.teal);
  addEquationTerm(slide, 2, "Bounded Skill", "Agent-FTE role, RACI owner, tool contract, and evidence duty.", colors.amber);
  addEquationTerm(slide, 3, "Governed OPF Context", "CBUAE, Nebras, CAAP/FAPI, ACL, data policy, freshness, provenance.", colors.green);

  const pillars = [
    ["Project Lexicon", "OPF terms, acronyms, agent names, domain language.", colors.blue],
    ["Principles", "API, identity, data, AI security, resilience rules.", colors.teal],
    ["Decision History", "ADRs, rejected options, CAB and ARB rationale.", colors.amber],
    ["Interdependencies", "C4/UML maps for services, teams, tools, providers.", colors.green],
    ["Evidence Index", "Jira, trace, epoch, tests, CI, Confluence links.", colors.red],
  ];
  pillars.forEach((pillar, index) => addCodexPillar(slide, index, ...pillar));

  addRect(slide, "system-codex-message-box", { left: 96, top: 584, width: 1088, height: 64 }, "#fff7ed", "#fdba74");
  addText(slide, "system-codex-message-title", "Why it matters", { left: 128, top: 604, width: 180, height: 24 }, {
    fontSize: 18,
    bold: true,
    color: colors.amber,
  });
  addText(
    slide,
    "system-codex-message-body",
    "Project Codex prevents interpretation drift: every agent output and every governance decision can be traced back to the same vocabulary, principles, ADRs, dependency maps, and approved context evidence.",
    { left: 314, top: 598, width: 806, height: 40 },
    { fontSize: 17, color: colors.ink, bold: true },
  );
  addText(slide, "system-codex-footer", "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
  addText(slide, "system-codex-page", "30", { left: 1160, top: 674, width: 60, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
    alignment: "right",
  });
  setNotes(slide);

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
