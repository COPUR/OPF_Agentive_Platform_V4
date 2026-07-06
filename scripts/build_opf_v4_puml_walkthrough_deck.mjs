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

const { Presentation, PresentationFile } = await loadArtifactTool();

const outDir = path.join(repo, "outputs");
const deckPath = path.join(outDir, "opf_agentive_platform_v4_full_puml_walkthrough.pptx");
const notesPath = path.join(outDir, "opf_agentive_platform_v4_full_puml_walkthrough_presenter_notes.md");
const validationPath = path.join(outDir, "opf_agentive_platform_v4_full_puml_walkthrough_validation.md");
const inspectPath = path.join(outDir, "opf_agentive_platform_v4_full_puml_walkthrough.pptx.inspect.ndjson");

const W = 1280;
const H = 720;
const colors = {
  bg: "#f8fafc",
  ink: "#0b1f3a",
  text: "#1e293b",
  muted: "#64748b",
  line: "#cbd5e1",
  pale: "#e2e8f0",
  white: "#ffffff",
  teal: "#007c89",
  blue: "#2563eb",
  green: "#15803d",
  amber: "#b45309",
  red: "#b91c1c",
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

function addRule(slide, name, position, fill) {
  slide.shapes.add({
    geometry: "rect",
    name,
    position,
    fill,
    line: { style: "solid", fill, width: 0 },
  });
}

function footer(slide, page, total) {
  addText(slide, `footer-left-${page}`, "OPF_Agentive_Platform_V4 diagram walkthrough", { left: 56, top: 678, width: 520, height: 20 }, {
    fontSize: 12,
    color: colors.muted,
    bold: true,
  });
  addText(slide, `footer-right-${page}`, `${String(page).padStart(2, "0")} / ${String(total).padStart(2, "0")}`, { left: 1110, top: 678, width: 110, height: 20 }, {
    fontSize: 12,
    color: colors.muted,
    bold: true,
    alignment: "right",
  });
}

function prettyName(source) {
  return source
    .replace(/_v4\.puml$/, "")
    .split("_")
    .map((part) => {
      const upper = part.toUpperCase();
      if (["OPF", "C4", "ACL", "MCP", "SDK", "SDLC", "ADM", "AI", "CEC", "HITL", "ROI", "W3C", "TPP"].includes(upper)) {
        return upper;
      }
      if (upper === "BAAS") {
        return "BaaS";
      }
      return part.charAt(0).toUpperCase() + part.slice(1);
    })
    .join(" ");
}

function sectionFor(source) {
  if (source.includes("enterprise_context") || source.includes("cec_") || source.includes("cec_to_hld")) {
    return "Holistic And CEC";
  }
  if (source.startsWith("c4_") || source.includes("_c4_") || source.includes("bounded_context")) {
    return "C4 And HLD";
  }
  if (source.includes("baas_provider") || source.includes("acl") || source.includes("resource_access") || source.includes("payment")) {
    return "Integration And Domains";
  }
  if (source.includes("ai_") || source.includes("agent_") || source.includes("mcp") || source.includes("memory") || source.includes("sandwich") || source.includes("semantic_cache")) {
    return "Agentic Control Model";
  }
  if (source.includes("sdlc") || source.includes("devsecops") || source.includes("traceability")) {
    return "Delivery And Evidence";
  }
  return "Platform Baseline";
}

function sectionColor(section) {
  if (section === "Holistic And CEC") return colors.teal;
  if (section === "C4 And HLD") return colors.blue;
  if (section === "Integration And Domains") return colors.green;
  if (section === "Agentic Control Model") return colors.amber;
  if (section === "Delivery And Evidence") return colors.red;
  return colors.slate;
}

function parseCatalogue(markdown) {
  return markdown
    .split("\n")
    .map((line) => {
      const match = line.match(/^\|\s+`([^`]+_v4\.puml)`\s+\|\s+`rendered\/([^`]+_v4\.svg)`\s+\|\s+(.+?)\s+\|$/);
      if (!match) return null;
      const [, source, svg, purpose] = match;
      return {
        source,
        svg,
        png: svg.replace(".svg", ".png"),
        title: prettyName(source),
        section: sectionFor(source),
        purpose,
      };
    })
    .filter(Boolean);
}

async function readBytes(filePath) {
  const bytes = await fs.readFile(filePath);
  return bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
}

function setNotes(slide, text) {
  slide.speakerNotes.textFrame.setText(text);
  slide.speakerNotes.setVisible(true);
}

async function addDiagramSlide(deck, item, index, total) {
  const slide = deck.slides.add();
  slide.background.fill = colors.bg;
  const accent = sectionColor(item.section);

  addText(slide, `section-${index}`, item.section.toUpperCase(), { left: 56, top: 34, width: 500, height: 22 }, {
    fontSize: 12,
    color: accent,
    bold: true,
  });
  addText(slide, `title-${index}`, item.title, { left: 56, top: 68, width: 940, height: 46 }, {
    fontSize: 32,
    color: colors.ink,
    bold: true,
  });
  addText(slide, `source-${index}`, item.source, { left: 1010, top: 76, width: 214, height: 28 }, {
    fontSize: 12,
    color: colors.muted,
    bold: true,
    alignment: "right",
  });
  addRule(slide, `title-rule-${index}`, { left: 56, top: 126, width: 164, height: 4 }, accent);

  const frame = { left: 56, top: 152, width: 1168, height: 406 };
  addRect(slide, `diagram-frame-${index}`, frame, colors.white, colors.line);
  const imagePath = path.join(repo, "docs/diagrams/rendered/png", item.png);
  slide.images.add({
    blob: await readBytes(imagePath),
    contentType: "image/png",
    alt: item.title,
    fit: "contain",
    position: { left: frame.left + 12, top: frame.top + 12, width: frame.width - 24, height: frame.height - 24 },
  });

  addText(slide, `purpose-label-${index}`, "Why this diagram matters", { left: 64, top: 584, width: 220, height: 20 }, {
    fontSize: 13,
    color: accent,
    bold: true,
  });
  addText(slide, `purpose-${index}`, item.purpose, { left: 286, top: 579, width: 760, height: 48 }, {
    fontSize: 16,
    color: colors.text,
  });
  addText(slide, `refs-${index}`, `Rendered: docs/diagrams/rendered/${item.svg}`, { left: 64, top: 632, width: 980, height: 18 }, {
    fontSize: 11,
    color: colors.muted,
  });
  footer(slide, index, total);

  setNotes(
    slide,
    [
      `Diagram: ${item.title}.`,
      `Source: docs/diagrams/${item.source}.`,
      `Purpose: ${item.purpose}`,
      "Presenter guidance: start from the section label, explain the system boundary first, then use the purpose statement to connect the diagram to governance, HLD, delivery evidence, or runtime execution.",
    ].join("\n\n"),
  );
}

async function main() {
  await fs.mkdir(outDir, { recursive: true });
  const catalogue = parseCatalogue(await fs.readFile(path.join(repo, "docs/diagrams/README.md"), "utf8"));
  if (catalogue.length === 0) {
    throw new Error("No V4 diagram catalogue entries found.");
  }

  const totalSlides = catalogue.length + 2;
  const deck = Presentation.create({ slideSize: { width: W, height: H } });

  {
    const slide = deck.slides.add();
    slide.background.fill = colors.bg;
    addRule(slide, "cover-left", { left: 0, top: 0, width: 18, height: H }, colors.teal);
    addText(slide, "cover-kicker", "ENTERPRISE ARCHITECTURE WALKTHROUGH", { left: 76, top: 72, width: 540, height: 28 }, {
      fontSize: 15,
      color: colors.teal,
      bold: true,
    });
    addText(slide, "cover-title", "Enterprise Agentive OPF Platform", { left: 76, top: 142, width: 820, height: 76 }, {
      fontSize: 50,
      color: colors.ink,
      bold: true,
    });
    addText(slide, "cover-subtitle", "Why invest now? Open Finance, BaaS integration, and agentic delivery are converging into one governance challenge. V4 gives leadership a fundable platform that moves API and AI delivery faster while preserving consent, security, evidence, and CEC-to-LLD traceability.", { left: 78, top: 236, width: 760, height: 124 }, {
      fontSize: 20,
      color: colors.text,
    });
    addRect(slide, "cover-card", { left: 850, top: 124, width: 330, height: 360 }, colors.white, colors.line);
    const metrics = [
      [`${catalogue.length}`, "PUML diagrams"],
      ["V4", "Nomenclature baseline"],
      [`${catalogue.length}`, "SVG and PNG render pairs"],
      ["CEC to LLD", "Walkthrough depth"],
    ];
    metrics.forEach((metric, i) => {
      addText(slide, `metric-value-${i}`, metric[0], { left: 890, top: 164 + i * 76, width: 90, height: 36 }, {
        fontSize: 28,
        color: [colors.teal, colors.blue, colors.green, colors.amber][i],
        bold: true,
        alignment: "center",
      });
      addText(slide, `metric-label-${i}`, metric[1], { left: 998, top: 170 + i * 76, width: 142, height: 28 }, {
        fontSize: 16,
        color: colors.text,
        bold: true,
      });
    });
    addText(slide, "cover-date", "Generated from docs/diagrams/README.md and docs/diagrams/rendered/png", { left: 78, top: 568, width: 860, height: 28 }, {
      fontSize: 16,
      color: colors.muted,
    });
    footer(slide, 1, totalSlides);
    setNotes(slide, "Open with the investment motivation: Open Finance, BaaS provider integration, and agentic delivery are now one governance problem. The walkthrough shows leadership how V4 converts that pressure into a fundable platform with traceable CEC-to-LLD evidence, controlled AI acceleration, and accountable delivery.");
  }

  {
    const slide = deck.slides.add();
    slide.background.fill = colors.bg;
    addText(slide, "toc-title", "Read the diagrams from investment intent to operational evidence", { left: 56, top: 64, width: 1020, height: 56 }, {
      fontSize: 34,
      color: colors.ink,
      bold: true,
    });
    addRule(slide, "toc-rule", { left: 56, top: 132, width: 164, height: 4 }, colors.teal);
    const sections = [
      ["Holistic And CEC", "Enterprise context, CEC investment thesis, and CEC-to-HLD progression."],
      ["C4 And HLD", "System context, containers, components, bounded contexts, and domain service views."],
      ["Integration And Domains", "BaaS provider ACL, resource access, payment, SDK, and CI/CD integration views."],
      ["Agentic Control Model", "AI security, sandwich model, model-agnostic MCP, memory, Agent-FTE economics, and skills."],
      ["Delivery And Evidence", "Agentive SDLC, ADM roles, DevSecOps, W3C traceability, epoch, and evidence flow."],
    ];
    sections.forEach((section, i) => {
      const y = 190 + i * 78;
      const accent = sectionColor(section[0]);
      addRect(slide, `toc-box-${i}`, { left: 82, top: y, width: 1080, height: 58 }, colors.white, colors.line);
      addRule(slide, `toc-accent-${i}`, { left: 82, top: y, width: 6, height: 58 }, accent);
      addText(slide, `toc-section-${i}`, section[0], { left: 108, top: y + 13, width: 270, height: 26 }, {
        fontSize: 20,
        color: accent,
        bold: true,
      });
      addText(slide, `toc-body-${i}`, section[1], { left: 392, top: y + 14, width: 730, height: 28 }, {
        fontSize: 17,
        color: colors.text,
      });
    });
    footer(slide, 2, totalSlides);
    setNotes(slide, "Use this slide to set the reading order. It intentionally moves from executive context to HLD, then to domain integration, AI control, and delivery evidence.");
  }

  for (const [offset, item] of catalogue.entries()) {
    await addDiagramSlide(deck, item, offset + 3, totalSlides);
  }

  const snapshot = await deck.inspect({
    kind: "slide,textbox,shape,image,notes",
    maxChars: 160000,
  });
  await fs.writeFile(inspectPath, snapshot.ndjson);

  const notes = [
    "# OPF_Agentive_Platform_V4 Full PUML Walkthrough Presenter Notes",
    "",
    `Generated slides: ${totalSlides}`,
    `Diagram slides: ${catalogue.length}`,
    "",
    ...catalogue.map((item, i) => [
      `## Slide ${i + 3}: ${item.title}`,
      "",
      `Source: \`docs/diagrams/${item.source}\``,
      "",
      `Rendered PNG: \`docs/diagrams/rendered/png/${item.png}\``,
      "",
      `Purpose: ${item.purpose}`,
      "",
    ].join("\n")),
  ].join("\n");
  await fs.writeFile(notesPath, notes);

  const validation = [
    "# OPF_Agentive_Platform_V4 Full PUML Walkthrough Validation",
    "",
    `- Catalogue entries parsed: ${catalogue.length}`,
    `- Slides generated: ${totalSlides}`,
    "- Source of truth: `docs/diagrams/README.md`",
    "- Diagram image source: rendered PNG catalogue under `docs/diagrams/rendered/png`",
    "- Nomenclature target: `OPF_Agentive_Platform_V4`",
    "- External protocol versions such as `/open-banking/v3.1` are preserved intentionally.",
    "",
  ].join("\n");
  await fs.writeFile(validationPath, validation);

  const pptx = await PresentationFile.exportPptx(deck);
  await pptx.save(deckPath);
  console.log(deckPath);
}

main().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
