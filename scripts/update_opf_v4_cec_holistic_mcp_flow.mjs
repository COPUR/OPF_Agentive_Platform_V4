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
const diagramPath = path.join(
  repo,
  "docs/diagrams/rendered/png/MCP_Nebras_Agentive_Platform_Flow_v4.png",
);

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

async function readBytes(filePath) {
  const bytes = await fs.readFile(filePath);
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
}

async function addDiagram(slide) {
  slide.images.add({
    blob: await readBytes(diagramPath),
    contentType: "image/png",
    fit: "contain",
    alt: "MCP Nebras to Agentive Platform AI-native control flow",
    position: { left: 72, top: 258, width: 1136, height: 220 },
  });
}

function addOutcome(slide, index, title, body, color) {
  const left = 82 + index * 374;
  addText(slide, `holistic-outcome-title-${index}`, title, { left, top: 548, width: 140, height: 24 }, {
    fontSize: 17,
    color,
    bold: true,
  });
  addText(slide, `holistic-outcome-body-${index}`, body, { left: left + 146, top: 548, width: 210, height: 58 }, {
    fontSize: 14,
    color: colors.text,
  });
}

function setNotes(slide) {
  slide.speakerNotes.textFrame.setText([
    "Use this as the holistic CEC-level AI-native control-flow slide.",
    "The message is that Nebras, MCP, AI Security, semantic cache, model routing, Agent-FTE execution, OPF domains, BaaS provider ACL, evidence, and memory are not separate experiments. They are one governed route with deterministic decisions before and after probabilistic reasoning.",
    "The first leadership takeaway is cost and latency control: deterministic reuse happens before model routing when policy, privacy, freshness, and telemetry pass. The second takeaway is safety: probabilistic output must pass the sandwich analyzer before it can reach agents, OPF domains, BaaS ACL ports, memory, or cache write-back. The third takeaway is auditability: the response carries route state, W3C trace, epoch, token cost, HITL status, and evidence references.",
  ].join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

async function cleanSlide26GeneratedObjects() {
  const tmpRoot = await fs.mkdtemp(path.join("/tmp", "opf-cec-slide26-"));
  const unzipDir = path.join(tmpRoot, "pptx");
  const cleanPptx = path.join(tmpRoot, "clean.pptx");
  await fs.mkdir(unzipDir, { recursive: true });

  await run("/usr/bin/unzip", ["-q", deckPath, "-d", unzipDir], { maxBuffer: 1024 * 1024 * 20 });

  const slideXmlPath = path.join(unzipDir, "ppt/slides/slide26.xml");
  let xml = await fs.readFile(slideXmlPath, "utf8");
  xml = xml.replace(/<p:sp\b[\s\S]*?<\/p:sp>/g, (match) => {
    return /name="(?:semantic-cache-|holistic-)/.test(match) ? "" : match;
  });
  xml = xml.replace(/<p:pic\b[\s\S]*?<\/p:pic>/g, "");
  await fs.writeFile(slideXmlPath, xml, "utf8");

  await run("/usr/bin/zip", ["-qr", cleanPptx, "."], {
    cwd: unzipDir,
    maxBuffer: 1024 * 1024 * 20,
  });
  await fs.copyFile(cleanPptx, deckPath);
  await fs.rm(tmpRoot, { recursive: true, force: true });
}

async function main() {
  await cleanSlide26GeneratedObjects();
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const slide = deck.slides.getItem(25);

  slide.background.fill = colors.bg;
  addRule(slide, "holistic-reset-background", { left: 0, top: 0, width: 1280, height: 720 }, colors.bg);
  addRule(slide, "holistic-left-accent", { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, "holistic-kicker", "HOLISTIC AI-NATIVE CONTROL FLOW", { left: 64, top: 42, width: 650, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(
    slide,
    "holistic-title",
    "Nebras, cache, models, agents, and BaaS stay on one governed route",
    { left: 64, top: 80, width: 1068, height: 76 },
    {
      fontSize: 34,
      color: colors.ink,
      bold: true,
    },
  );
  addRule(slide, "holistic-title-rule", { left: 64, top: 158, width: 164, height: 4 }, colors.teal);
  addText(
    slide,
    "holistic-subtitle",
    "The CEC view is one operating path: MCP Nebras intake is admitted through the harness, screened by AI Security, reused deterministically where safe, routed through AI Gateway only when needed, and closed through evidence, trace, epoch, memory, and HITL accountability.",
    { left: 64, top: 174, width: 1088, height: 44 },
    { fontSize: 17, color: colors.text },
  );

  addRect(slide, "holistic-diagram-frame", { left: 58, top: 240, width: 1164, height: 276 }, colors.white, colors.line);
  await addDiagram(slide);

  addOutcome(
    slide,
    0,
    "Cost",
    "Semantic cache absorbs approved repeat work before LLM spend.",
    colors.teal,
  );
  addOutcome(
    slide,
    1,
    "Safety",
    "AI Security and sandwich exit block unsafe tool, memory, and side-effect paths.",
    colors.amber,
  );
  addOutcome(
    slide,
    2,
    "Evidence",
    "Every route returns trace, epoch, HITL state, token cost, and audit evidence.",
    colors.green,
  );

  addText(
    slide,
    "holistic-footer",
    "Source: docs/diagrams/mcp_nebras_agentive_platform_flow_v4.puml and rendered/MCP_Nebras_Agentive_Platform_Flow_v4.svg",
    { left: 64, top: 642, width: 1030, height: 18 },
    { fontSize: 11, color: colors.muted },
  );
  addText(slide, "holistic-project-footer", "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
  addText(slide, "holistic-page", "26", { left: 1160, top: 674, width: 60, height: 22 }, {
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
