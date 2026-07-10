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
  violet: "#7c3aed",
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

async function cleanSlide18GeneratedObjects() {
  const tmpRoot = await fs.mkdtemp(path.join("/tmp", "opf-cec-slide18-"));
  const unzipDir = path.join(tmpRoot, "pptx");
  const cleanPptx = path.join(tmpRoot, "clean.pptx");
  await fs.mkdir(unzipDir, { recursive: true });

  await run("/usr/bin/unzip", ["-q", deckPath, "-d", unzipDir], { maxBuffer: 1024 * 1024 * 20 });

  const slideXmlPath = path.join(unzipDir, "ppt/slides/slide18.xml");
  let xml = await fs.readFile(slideXmlPath, "utf8");
  xml = xml.replace(/<p:sp\b[\s\S]*?<\/p:sp>/g, (match) => {
    return /name="(?:slide-title-17|slide-subtitle-17|title-rule-17|footer-label-17|footer-page-17|acl-)/.test(match) ? "" : match;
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

async function cleanSlide18OldObjectsOnly() {
  const tmpRoot = await fs.mkdtemp(path.join("/tmp", "opf-cec-slide18-clean-"));
  const unzipDir = path.join(tmpRoot, "pptx");
  const cleanPptx = path.join(tmpRoot, "clean.pptx");
  await fs.mkdir(unzipDir, { recursive: true });

  await run("/usr/bin/unzip", ["-q", deckPath, "-d", unzipDir], { maxBuffer: 1024 * 1024 * 20 });

  const slideXmlPath = path.join(unzipDir, "ppt/slides/slide18.xml");
  let xml = await fs.readFile(slideXmlPath, "utf8");
  xml = xml.replace(/<p:sp\b[\s\S]*?<\/p:sp>/g, (match) => {
    return /name="(?:slide-title-17|slide-subtitle-17|title-rule-17|footer-label-17|footer-page-17|acl-(?!proof))/.test(match) ? "" : match;
  });
  xml = xml.replace(/<p:pic\b[\s\S]*?<\/p:pic>/g, (match) => {
    return /name="acl-(?!proof)/.test(match) ? "" : match;
  });
  await fs.writeFile(slideXmlPath, xml, "utf8");

  await run("/usr/bin/zip", ["-qr", cleanPptx, "."], {
    cwd: unzipDir,
    maxBuffer: 1024 * 1024 * 20,
  });
  await fs.copyFile(cleanPptx, deckPath);
  await fs.rm(tmpRoot, { recursive: true, force: true });
}

function addHeader(slide) {
  slide.background.fill = colors.bg;
  addRule(slide, "acl-proof-left-accent", { left: 0, top: 0, width: 18, height: 720 }, colors.teal);
  addText(slide, "acl-proof-kicker", "EXECUTABLE ARCHITECTURE PROOF", { left: 64, top: 42, width: 620, height: 24 }, {
    fontSize: 13,
    color: colors.teal,
    bold: true,
  });
  addText(
    slide,
    "acl-proof-title",
    "The ACL component model is now executable",
    { left: 64, top: 82, width: 1030, height: 58 },
    { fontSize: 36, color: colors.ink, bold: true },
  );
  addRule(slide, "acl-proof-title-rule", { left: 64, top: 154, width: 164, height: 4 }, colors.teal);
  addText(
    slide,
    "acl-proof-subtitle",
    "The first BaaS provider account-query slice proves the target HLD pattern with typed ports, DDD records, business and technical exception paths, trace/epoch evidence, and a JaCoCo gate above 86%.",
    { left: 64, top: 176, width: 1088, height: 50 },
    { fontSize: 17, color: colors.text },
  );
  addText(slide, "acl-proof-footer", "OPF_Agentive_Platform_V4", { left: 64, top: 674, width: 360, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
  });
  addText(slide, "acl-proof-page", "18", { left: 1160, top: 674, width: 60, height: 22 }, {
    fontSize: 11,
    color: colors.muted,
    alignment: "right",
  });
}

function addProofCard(slide, index, title, body, color) {
  const top = 258 + index * 88;
  addRect(slide, `acl-proof-card-${index}`, { left: 64, top, width: 388, height: 72 }, colors.white, colors.line);
  addRule(slide, `acl-proof-card-accent-${index}`, { left: 64, top, width: 5, height: 72 }, color);
  addText(slide, `acl-proof-card-title-${index}`, title, { left: 84, top: top + 13, width: 330, height: 20 }, {
    fontSize: 16,
    bold: true,
    color,
  });
  addText(slide, `acl-proof-card-body-${index}`, body, { left: 84, top: top + 38, width: 340, height: 24 }, {
    fontSize: 12,
    color: colors.text,
  });
}

function addGateStrip(slide) {
  addRect(slide, "acl-proof-gate-strip", { left: 64, top: 610, width: 1088, height: 46 }, "#ecfeff", "#99f6e4");
  addText(slide, "acl-proof-gate-title", "Reusable release template", { left: 92, top: 623, width: 230, height: 22 }, {
    fontSize: 16,
    bold: true,
    color: colors.teal,
  });
  addText(
    slide,
    "acl-proof-gate-body",
    "Balances, transactions, loans, payments, entitlement, risk, and status reconciliation should reuse this controller -> use case -> application service -> outbound ports -> audit pattern.",
    { left: 324, top: 620, width: 760, height: 26 },
    { fontSize: 15, color: colors.ink, bold: true },
  );
}

function setNotes(slide) {
  slide.speakerNotes.textFrame.setText([
    "Use this as the bridge from CEC/HLD narrative into executable architecture.",
    "The previous ACL view explained the target component boundary. The updated slide now shows the proof point: the account-query slice exists in code with a controller, primary use-case port, application service, DDD records, provider and silver-copy ports, audit port, structured trace and epoch evidence, and tests above the 86 percent gate.",
    "The decision implication is that future BaaS provider slices should not invent new patterns. They should reuse this tactical DDD template and extend it for balances, transactions, loans, payments, entitlement, risk, and reconciliation.",
  ].join("\n\n"));
  slide.speakerNotes.setVisible(true);
}

async function main() {
  await cleanSlide18GeneratedObjects();
  const deck = await PresentationFile.importPptx(await FileBlob.load(deckPath));
  const slide = deck.slides.getItem(17);

  addHeader(slide);
  [
    ["Inbound contract", "ProviderAccountAclController delegates only to QueryProviderAccountUseCase.", colors.blue],
    ["Application core", "ProviderAccountQueryService owns policy, exception taxonomy, and fallback decisions.", colors.teal],
    ["Outbound ports", "BaaSProviderAccountPort, SilverCopyAccountPort, and AclAuditPort isolate infrastructure.", colors.amber],
    ["TDD evidence", "Business deny does not fallback; technical outage falls back only to fresh silver copy; ACL instruction coverage is 87.40%.", colors.green],
  ].forEach((card, index) => addProofCard(slide, index, ...card));

  addRect(slide, "acl-proof-diagram-frame", { left: 492, top: 246, width: 660, height: 336 }, colors.white, colors.line);
  await addImage(
    slide,
    "OPF_ACL_DDD_Tactical_Model_v4.png",
    { left: 506, top: 260, width: 632, height: 308 },
    "OPF ACL tactical DDD model for the implemented account-query slice",
  );
  addText(slide, "acl-proof-diagram-caption", "Source: OPF_ACL_DDD_Tactical_Model_v4.puml", { left: 520, top: 570, width: 580, height: 18 }, {
    fontSize: 10,
    color: colors.muted,
    alignment: "center",
  });
  addGateStrip(slide);
  setNotes(slide);

  const inspect = await deck.inspect({ kind: "slide,textbox,shape,image,notes", maxChars: 320000 });
  await fs.writeFile(`${deckPath}.inspect.ndjson`, inspect.ndjson);
  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  await cleanSlide18OldObjectsOnly();
  console.log(`updated ${deckPath}`);
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
