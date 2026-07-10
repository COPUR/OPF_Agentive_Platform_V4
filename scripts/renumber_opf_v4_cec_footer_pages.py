#!/usr/bin/env python3
"""Renumber bottom-right slide footer markers in the OPF V4 CEC deck.

Artifact-tool edits imported text boxes correctly for most deck objects, but
some inherited footer markers keep their original text during export. This
small OOXML patch is scoped to textbox shapes whose names contain "page" and
whose text is numeric.
"""

from __future__ import annotations

import re
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET


NS = {
    "p": "http://schemas.openxmlformats.org/presentationml/2006/main",
    "a": "http://schemas.openxmlformats.org/drawingml/2006/main",
}


def renumber(pptx_path: Path) -> int:
    with tempfile.TemporaryDirectory() as tmpdir:
        tmp_path = Path(tmpdir) / pptx_path.name
        changed = 0
        with zipfile.ZipFile(pptx_path, "r") as zin, zipfile.ZipFile(tmp_path, "w", zipfile.ZIP_DEFLATED) as zout:
            for info in zin.infolist():
                data = zin.read(info.filename)
                match = re.fullmatch(r"ppt/slides/slide(\d+)\.xml", info.filename)
                if match:
                    slide_number = match.group(1)
                    root = ET.fromstring(data)
                    for shape in root.findall(".//p:sp", NS):
                        c_nv_pr = shape.find("./p:nvSpPr/p:cNvPr", NS)
                        if c_nv_pr is None:
                            continue
                        name = c_nv_pr.attrib.get("name", "").lower()
                        if "page" not in name:
                            continue
                        text_nodes = shape.findall(".//a:t", NS)
                        if len(text_nodes) != 1:
                            continue
                        if not (text_nodes[0].text or "").strip().isdigit():
                            continue
                        if text_nodes[0].text != slide_number:
                            text_nodes[0].text = slide_number
                            changed += 1
                    data = ET.tostring(root, encoding="utf-8", xml_declaration=True)
                zout.writestr(info, data)
        shutil.move(tmp_path, pptx_path)
        return changed


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: renumber_opf_v4_cec_footer_pages.py <deck.pptx>", file=sys.stderr)
        return 2
    pptx_path = Path(sys.argv[1])
    changed = renumber(pptx_path)
    print(f"renumbered_footer_markers={changed}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
