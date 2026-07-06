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

const colors = {
  bg: "#f8fafc",
  ink: "#0b1f3a",
  text: "#1e293b",
  muted: "#64748b",
  line: "#cbd5e1",
  white: "#ffffff",
  teal: "#007c89",
  amber: "#b45309",
  green: "#15803d",
};

const decks = [
  "opf_agentive_platform_v4_cec_hld_executive_deck.pptx",
  "opf_agentive_platform_v4_cec_to_hld_architecture_review.pptx",
  "opf_agentive_platform_v4_leading_technology_hld_revision.pptx",
  "opf_agentive_platform_v4_technology_hld_revision.pptx",
];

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

async function readBytes(filePath) {
  const bytes = await fs.readFile(filePath);
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
}

async function addImage(slide, fileName, position, alt) {
  slide.images.add({
    blob: await readBytes(path.join(repo, "docs/diagrams/rendered/png", fileName)),
    contentType: "image/png",
    fit: "contain",
    alt,
    position,
  });
}

function setNotes(slide) {
  slide.speakerNotes.textFrame.setText([
    "Use this slide as the V4 semantic-cache update.",
    "The important change is architectural placement: deterministic reuse now sits after sanitizer and AI Security screening, before model routing.",
    "A cache hit avoids model spend only when cache-key policy, privacy scope, freshness, and similarity checks pass. Miss, stale, bypass, fallback, and HITL paths remain auditable.",
  ].join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

async function updateDeck(deckFile) {
  const deckPath = path.join(repo, "outputs", deckFile);
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const existing = await deck.inspect({
    kind: "slide,textbox",
    search: "Semantic cache is now a deterministic reuse gate",
    maxChars: 4000,
  });
  if (existing.ndjson.includes("Semantic cache is now a deterministic reuse gate")) {
    console.log(`skip-existing ${deckFile}`);
    return;
  }

  const slide = deck.slides.add();
  slide.background.fill = colors.bg;

  addRect(slide, "semantic-cache-accent", { left: 0, top: 0, width: 18, height: 720 }, colors.teal, "none");
  addText(slide, "semantic-cache-kicker", "V4 AI ECONOMICS AND SAFETY UPDATE", { left: 64, top: 46, width: 620, height: 28 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(slide, "semantic-cache-title", "Semantic cache is now a deterministic reuse gate", { left: 64, top: 86, width: 990, height: 58 }, {
    fontSize: 36,
    color: colors.ink,
    bold: true,
  });
  addText(
    slide,
    "semantic-cache-subtitle",
    "The V4 harness checks approved intent embeddings after AI Security screening and before any model call. A hit reduces latency and token cost only when privacy scope, freshness, and similarity controls pass.",
    { left: 66, top: 152, width: 1050, height: 58 },
    { fontSize: 18, color: colors.text },
  );

  const leftFrame = { left: 60, top: 238, width: 560, height: 315 };
  const rightFrame = { left: 660, top: 238, width: 560, height: 315 };
  addRect(slide, "semantic-cache-component-frame", leftFrame, colors.white, colors.line);
  addRect(slide, "semantic-cache-sequence-frame", rightFrame, colors.white, colors.line);
  await addImage(
    slide,
    "Semantic_Cache_Gate_Component_v4.png",
    { left: leftFrame.left + 12, top: leftFrame.top + 12, width: leftFrame.width - 24, height: leftFrame.height - 24 },
    "Semantic cache gate component view",
  );
  await addImage(
    slide,
    "Semantic_Cache_Route_Sequence_v4.png",
    { left: rightFrame.left + 12, top: rightFrame.top + 12, width: rightFrame.width - 24, height: rightFrame.height - 24 },
    "Semantic cache route sequence",
  );

  const facts = [
    ["Policy", "Route, privacy partition, side-effect class, TTL, and similarity threshold."],
    ["Telemetry", "HIT, MISS, STALE, BYPASS, WRITE_REJECTED, and STORED events."],
    ["Fallback", "Fallback and HITL outputs are never cached; misses route to SLM/LLM/HITL."],
  ];
  facts.forEach((fact, index) => {
    const x = 64 + index * 398;
    addText(slide, `semantic-cache-fact-title-${index}`, fact[0], { left: x, top: 590, width: 110, height: 26 }, {
      fontSize: 18,
      color: index === 0 ? colors.teal : index === 1 ? colors.amber : colors.green,
      bold: true,
    });
    addText(slide, `semantic-cache-fact-body-${index}`, fact[1], { left: x + 112, top: 589, width: 270, height: 48 }, {
      fontSize: 15,
      color: colors.text,
    });
  });
  addText(slide, "semantic-cache-footer", "Source: docs/diagrams/semantic_cache_gate_component_v4.puml and semantic_cache_route_sequence_v4.puml", { left: 64, top: 672, width: 960, height: 18 }, {
    fontSize: 11,
    color: colors.muted,
  });
  setNotes(slide);

  const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 180000 });
  await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  console.log(`updated ${deckFile}`);
}

async function main() {
  for (const deckFile of decks) {
    await updateDeck(deckFile);
  }
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
