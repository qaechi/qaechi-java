"""The BOM must list every published module at the project's version.

    python scripts/check_bom.py

qaechi-bom has no parent (importing it must bring no third-party versions), so it cannot use
${project.version}: its versions are literal, and release-please updates them with the rest.
For the same reason it repeats the release plugins of the central profile; their versions must
match the <name>.version properties of pom.xml.
"""

from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NS = {"m": "http://maven.apache.org/POM/4.0.0"}


def text(node, path: str) -> str | None:
    found = node.find(path, NS)
    return None if found is None else found.text


def main() -> int:
    root = ET.parse(ROOT / "pom.xml").getroot()
    version = text(root, "m:version")
    modules = [m.text for m in root.findall("m:modules/m:module", NS) if m.text != "qaechi-bom"]
    bom = ET.parse(ROOT / "qaechi-bom" / "pom.xml").getroot()
    problems = []
    if text(bom, "m:version") != version:
        problems.append(f"qaechi-bom is {text(bom, 'm:version')}, the project is {version}")
    pinned = {text(d, "m:artifactId"): text(d, "m:version")
              for d in bom.findall("m:dependencyManagement/m:dependencies/m:dependency", NS)}
    for module in modules:
        pom = ET.parse(ROOT / module / "pom.xml").getroot()
        if text(pom, "m:parent/m:version") != version:
            problems.append(f"{module}: parent version is not {version}")
        artifact = text(pom, "m:artifactId")
        if artifact not in pinned:
            problems.append(f"qaechi-bom does not list {artifact}")
        elif pinned[artifact] != version:
            problems.append(f"qaechi-bom pins {artifact} at {pinned[artifact]}, the project is {version}")
    for artifact in pinned.keys() - {text(ET.parse(ROOT / m / "pom.xml").getroot(), "m:artifactId")
                                     for m in modules}:
        problems.append(f"qaechi-bom lists {artifact}, which is not a module")
    # The BOM repeats the release plugins of the parent's central profile (it has no parent).
    for plugin in bom.findall("m:profiles/m:profile/m:build/m:plugins/m:plugin", NS):
        artifact = text(plugin, "m:artifactId")
        wanted = text(root, f"m:properties/m:{artifact}.version")
        if wanted is None:
            problems.append(f"pom.xml has no {artifact}.version for the plugin qaechi-bom uses")
        elif text(plugin, "m:version") != wanted:
            problems.append(f"qaechi-bom uses {artifact} {text(plugin, 'm:version')}, pom.xml {wanted}")
    for p in problems:
        print(p)
    print(f"{len(modules)} modules at {version}: " + ("ok" if not problems else f"{len(problems)} problems"))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
