"""Check a Central Portal bundle the way the portal validates it, before anything is uploaded.

    python scripts/check_bundle.py qaechi-bom/target/central-publishing/central-bundle.zip [--gpg]

The bundle is what `./mvnw deploy -Prelease-artifacts,central -Dcentral.skipUpload=true` writes.
Checked for every module of pom.xml and the parent POM:

- one release version, no SNAPSHOT;
- a POM, and for jar modules the jar, the sources jar and the javadoc jar;
- for every file a signature (.asc) and the md5, sha1, sha256 and sha512 checksums, and the
  checksums match;
- the POM metadata Central requires (name, description, url, license, developer, scm), following
  the parent POM the way Central does;
- the BOM pins every module at the release version.

--gpg also verifies each signature with the gpg on PATH (its keyring must hold the public key).
"""

from __future__ import annotations

import argparse
import hashlib
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
GROUP = "io/github/qaechi"
CHECKSUMS = {"md5": hashlib.md5, "sha1": hashlib.sha1, "sha256": hashlib.sha256, "sha512": hashlib.sha512}
REQUIRED = {
    "name": "m:name",
    "description": "m:description",
    "url": "m:url",
    "license": "m:licenses/m:license/m:name",
    "developer": "m:developers/m:developer/m:name",
    "scm url": "m:scm/m:url",
    "scm connection": "m:scm/m:connection",
}


def text(node, path: str) -> str | None:
    found = node.find(path, NS)
    return None if found is None or not (found.text or "").strip() else found.text.strip()


def expected_artifacts() -> list[str]:
    root = ET.parse(ROOT / "pom.xml").getroot()
    modules = [m.text for m in root.findall("m:modules/m:module", NS)]
    return [text(root, "m:artifactId")] + [
        text(ET.parse(ROOT / m / "pom.xml").getroot(), "m:artifactId") for m in modules]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("--gpg", action="store_true", help="verify every signature with gpg")
    args = parser.parse_args()

    bundle = zipfile.ZipFile(args.bundle)
    files = {n: bundle.read(n) for n in bundle.namelist() if not n.endswith("/")}
    problems: list[str] = []

    versions = {n.split("/")[4] for n in files if n.startswith(GROUP + "/")}
    others = sorted({n.split("/")[0] for n in files} - {GROUP.split("/")[0]})
    if others:
        problems.append(f"files outside {GROUP}: {others}")
    if len(versions) != 1:
        problems.append(f"expected one version, found {sorted(versions)}")
    version = sorted(versions)[0] if versions else "?"
    if "SNAPSHOT" in version:
        problems.append(f"{version} is a SNAPSHOT; Central takes release versions only")

    poms: dict[str, ET.Element] = {}
    rows = []
    for artifact in expected_artifacts():
        base = f"{GROUP}/{artifact}/{version}/{artifact}-{version}"
        pom_name = base + ".pom"
        if pom_name not in files:
            problems.append(f"{artifact}: no POM in the bundle")
            continue
        pom = ET.fromstring(files[pom_name])
        poms[artifact] = pom
        packaging = text(pom, "m:packaging") or "jar"
        needed = [pom_name]
        if packaging == "jar":
            needed += [base + ".jar", base + "-sources.jar", base + "-javadoc.jar"]
        for name in needed:
            if name not in files:
                problems.append(f"{artifact}: missing {Path(name).name}")
        own = [n for n in files if n.startswith(f"{GROUP}/{artifact}/{version}/")
               and not n.endswith((".asc", *(f".{c}" for c in CHECKSUMS)))]
        for name in own:
            if name + ".asc" not in files:
                problems.append(f"{artifact}: {Path(name).name} is not signed")
            for algorithm, digest in CHECKSUMS.items():
                sum_name = f"{name}.{algorithm}"
                if sum_name not in files:
                    problems.append(f"{artifact}: no {algorithm} for {Path(name).name}")
                elif files[sum_name].decode().split()[0].lower() != digest(files[name]).hexdigest():
                    problems.append(f"{artifact}: {algorithm} of {Path(name).name} does not match")
        rows.append((artifact, packaging, len(own)))

    # Metadata, following <parent> inside the bundle as Central does.
    for artifact, pom in poms.items():
        for label, path in REQUIRED.items():
            node, seen = pom, set()
            while node is not None and text(node, path) is None:
                parent = text(node, "m:parent/m:artifactId")
                if parent is None or parent in seen:
                    node = None
                    break
                seen.add(parent)
                node = poms.get(parent)
            if node is None:
                problems.append(f"{artifact}: POM has no {label}")

    bom = poms.get("qaechi-bom")
    if bom is not None:
        for dep in bom.findall("m:dependencyManagement/m:dependencies/m:dependency", NS):
            if text(dep, "m:version") != version:
                problems.append(f"qaechi-bom pins {text(dep, 'm:artifactId')} at {text(dep, 'm:version')}")

    if args.gpg:
        with tempfile.TemporaryDirectory() as tmp:
            for name in sorted(n for n in files if n.endswith(".asc")):
                data, sig = Path(tmp, "data"), Path(tmp, "data.asc")
                data.write_bytes(files[name[:-4]])
                sig.write_bytes(files[name])
                result = subprocess.run(["gpg", "--batch", "--verify", str(sig), str(data)],
                                        capture_output=True, text=True)
                if result.returncode != 0:
                    problems.append(f"bad signature: {Path(name).name}")

    for artifact, packaging, count in rows:
        print(f"{artifact:40} {packaging:4} {count} files, each signed and checksummed")
    for p in problems:
        print("problem:", p)
    print(f"{len(rows)} artifacts at {version}" + (", signatures verified" if args.gpg else "") + ": "
          + ("ok" if not problems else f"{len(problems)} problems"))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
