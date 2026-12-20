"""Golden files of the qaechi wire contract, written by the Python models (the source of truth).

    pip install "qaechi-contracts==$(cat qaechi-contracts/src/test/resources/contracts-python.version)" jsonschema
    python scripts/golden.py            # write the goldens and copy the schemas
    python scripts/golden.py --check    # fail if the committed files differ (CI)
    python scripts/golden.py --verify-java DIR   # check what the Java tests wrote (CI, after mvn verify)

Both directions use the qaechi-contracts release pinned in contracts-python.version:
Python -> Java: the Java tests read every file under golden/python with Jackson 2 and Jackson 3.
Java -> Python: the Java tests write target/contract-out/<codec>/<message>/<case>.json; --verify-java
validates each against the JSON Schema and reads it back with the Python model.
"""

from __future__ import annotations

import json
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RESOURCES = ROOT / "qaechi-contracts" / "src" / "test" / "resources"
GOLDEN = RESOURCES / "golden" / "python"
SCHEMAS = RESOURCES / "schemas" / "v1"
PIN = RESOURCES / "contracts-python.version"


def cases() -> dict[str, dict[str, object]]:
    from qaechi.contracts import (Extraction, FieldSpec, FieldValue, JobMessage, JobRequest, LineItem,
                                  Provenance, QuoteCheck, ResultEvent, SecurityReport)

    at = datetime(2026, 11, 30, 9, 15, 2, 123456, tzinfo=timezone.utc)
    full = JobRequest(document_id="inv-42", source="2026/11/inv-42.pdf", doc_type="invoice",
                      fields=[FieldSpec(name="vendor"), FieldSpec(name="po", description="purchase order"),
                              FieldSpec(name="amount", kind="number"), FieldSpec(name="issued", kind="date"),
                              FieldSpec(name="qty", kind="integer")],
                      lines=True, period="2026-11", source_kind="scan", requested_by="erp")
    minimal = JobRequest(document_id="d", source="a.pdf", doc_type="memo")
    web = JobRequest(document_id="notice-7", source="crawl/www.example.org/3f2a.html", doc_type="notice",
                     source_kind="www.example.org", source_url="https://www.example.org/notice/view?id=7")

    sensitive = JobRequest(document_id="ct-3", source="contracts/ct-3.pdf", doc_type="contract",
                           fields=[FieldSpec(name="business_no"), FieldSpec(name="resident_no", sensitive=True)])

    def fv(value, confidence, quote=None, page=None, chunk=None, locator=None, ocr=False, masked=False):
        prov = None if quote is None else Provenance(document_id="inv-42", chunk_id=chunk, page=page, quote=quote,
                                                      locator=locator, ocr=ocr, masked=masked)
        return FieldValue(value=value, confidence=confidence, provenance=prov)

    parsed = Extraction(
        id="r-7", job_id="j-1", document_id="inv-42", doc_type="invoice", route="llm",
        fields={"vendor": fv("ACME 주식회사", 0.97, "ACME 주식회사", page=1, chunk=0),
                "po": fv("PO-7", 0.8, "PO 7", page=1),
                "amount": fv(1200.5, 0.9, "1,200.50", page=2, chunk=3),
                "qty": fv(3, 0.6, "3 ea"),
                "issued": fv(None, 0.0)},
        lines=[LineItem(label="Design", amount=fv(1000.0, 0.9, "1,000.00", page=2)),
               LineItem(label="Hosting", amount=fv(200.5, 0.85, "200.50", page=2))],
        total=fv(1200.5, 0.9, "1,200.50", page=2), groundedness="no",
        quote_check=QuoteCheck(checked=6, not_in_source=["fields.po"]),
        notes=["po quote differs"], payload={"pages": 2, "ocr": {"engine": "x", "dpi": 300}, "tags": ["a", None]},
        created_at=at)
    plugin = Extraction(id="r-8", job_id="j-2", document_id="bank-1", doc_type="statement", route="parser",
                        parser="csv-statement", parser_version="0.4.1", groundedness="yes",
                        fields={"balance": fv(-12.75, 1.0, "-12.75")},
                        quote_check=QuoteCheck(checked=1), created_at=at)
    html = Extraction(id="r-10", job_id="j-5", document_id="notice-7", doc_type="notice", route="llm",
                      fields={"deadline": fv("2027-01-31", 0.92, "2027-01-31까지", page=2, chunk=1,
                                             locator="#apply"),
                              "office": fv("지역경제과", 0.9, "담당 부서: 지역경제과", page=1, chunk=0,
                                           locator="body > div:nth-of-type(2) > h2")},
                      groundedness="yes", quote_check=QuoteCheck(checked=2),
                      payload={"structuredData": [{"@type": "GovernmentService", "name": "보조금"}]},
                      source_url="https://www.example.org/notice/view?id=7", created_at=at)
    scan = Extraction(id="r-11", job_id="j-6", document_id="inv-42", doc_type="invoice", route="llm",
                      fields={"vendor": fv("ACME 주식회사", 0.9, "ACME 주식회사", page=1, chunk=0),
                              "total": fv(1284330, 0.8, "합계 1.284.330", page=2, chunk=1, ocr=True)},
                      groundedness="unknown", quote_check=QuoteCheck(checked=2),
                      notes=["ocr: read 1 page(s) with tesseract 5.5.0 (kor+eng, 300 dpi): 2"],
                      payload={"ocr": {"engine": "tesseract", "version": "5.5.0", "pages": [2]}},
                      created_at=at)
    # Every number is made up.
    masked = Extraction(id="r-12", job_id="j-7", document_id="ct-3", doc_type="contract", route="llm",
                        fields={"business_no": fv("123-45-67891", 0.9, "사업자등록번호: 123-45-*****", page=1,
                                                  chunk=0, masked=True),
                                "resident_no": fv("900101-1******", 0.9, "주민등록번호: 900101-1******", page=1,
                                                  chunk=0, masked=True)},
                        groundedness="unknown", quote_check=QuoteCheck(checked=2),
                        notes=["masked in the stored result: 1 brn, 1 rrn; the quote check ran before"],
                        security=SecurityReport(hidden_text_pages=[2], instruction_pages=[3],
                                                masked_for_model={"brn": 1, "rrn": 1},
                                                masked_in_output={"brn": 1, "rrn": 1}),
                        created_at=at)
    stub = Extraction(id="r-9", document_id="d", doc_type="memo", route="stub", stub=True,
                      notes=["no source configured"], created_at=at)

    done = ResultEvent(job_id="j-1", document_id="inv-42", doc_type="invoice", status="succeeded", result_id="r-7",
                       route="llm", groundedness="no", run_id="nightly", attempts=1, finished_at=at)
    failed = ResultEvent(job_id="j-3", document_id="d", doc_type="memo", status="failed",
                         error="source not found: a.pdf", error_code="source_not_found", attempts=1, finished_at=at)
    later = ResultEvent(job_id="j-4", document_id="d", doc_type="memo", status="failed", error="new kind of failure",
                        error_code="quota_exhausted", attempts=3)

    return {
        "job-request": {"full": full, "minimal": minimal, "web": web, "sensitive": sensitive},
        "job-message": {"single": JobMessage(job_id="j-1", request=full),
                        "batch-run": JobMessage(job_id="qb-nightly-1-a1", request=minimal, run_id="nightly")},
        "result-event": {"succeeded": done, "failed": failed, "unknown-error-code": later},
        "extraction": {"llm": parsed, "parser-plugin": plugin, "stub": stub, "html": html, "scan": scan,
                       "masked": masked},
    }


# A reader of contract v1 must ignore fields added later: these goldens carry some.
EXTRA = {("result-event", "unknown-error-code"): {"addedLater": {"x": 1}},
         ("job-message", "batch-run"): {"priority": "low"}}


def render(model, extra: dict[str, object]) -> str:
    data = json.loads(model.to_json())
    data.update(extra)
    return json.dumps(data, indent=2, ensure_ascii=False) + "\n"


def expected() -> dict[Path, str]:
    import qaechi.contracts as contracts

    pinned = PIN.read_text(encoding="utf-8").strip()
    if contracts.__version__ != pinned:
        sys.exit(f"qaechi-contracts {contracts.__version__} is installed; the pin is {pinned}: "
                 f'pip install "qaechi-contracts=={pinned}"')
    files = {}
    for message, by_case in cases().items():
        for case, model in by_case.items():
            files[GOLDEN / message / f"{case}.json"] = render(model, EXTRA.get((message, case), {}))
    source = Path(contracts.__file__).parent / "schemas" / "v1"
    for schema in sorted(source.glob("*.schema.json")):
        files[SCHEMAS / schema.name] = schema.read_text(encoding="utf-8")
    return files


def write_or_check(check: bool) -> int:
    files = expected()
    stale = [p for p, text in files.items() if not p.exists() or p.read_text(encoding="utf-8") != text]
    known = set(files)
    extra = [p for d in (GOLDEN, SCHEMAS) if d.exists() for p in d.rglob("*.json") if p not in known]
    if check:
        for p in stale + extra:
            print("out of date:", p.relative_to(ROOT))
        if stale or extra:
            print("run: python scripts/golden.py")
            return 1
        print(f"{len(files)} golden and schema files up to date")
        return 0
    for p in extra:
        p.unlink()
    for p, text in files.items():
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8", newline="\n")
    print(f"wrote {len(files)} files")
    return 0


def strip_nulls(value):
    if isinstance(value, dict):
        return {k: strip_nulls(v) for k, v in value.items() if v is not None}
    if isinstance(value, list):
        return [strip_nulls(v) for v in value]
    return value


def verify_java(out: Path) -> int:
    import jsonschema
    from qaechi.contracts.models import MESSAGES

    expected()  # checks the pin
    checked, errors = 0, []
    codecs = sorted(p for p in out.iterdir() if p.is_dir()) if out.is_dir() else []
    if not codecs:
        print(f"nothing in {out}: run ./mvnw verify first")
        return 1
    for codec in codecs:
        for path in sorted(codec.rglob("*.json")):
            message = path.parent.name
            schema = json.loads((SCHEMAS / f"{message}.schema.json").read_text(encoding="utf-8"))
            data = json.loads(path.read_text(encoding="utf-8"))
            where = path.relative_to(out)
            for err in jsonschema.Draft202012Validator(schema).iter_errors(data):
                errors.append(f"{where}: {'/'.join(map(str, err.absolute_path))}: {err.message}")
            model = MESSAGES[message].model_validate_json(path.read_bytes())
            # Java leaves out nulls; Python writes them. Otherwise the JSON must be the same.
            back = strip_nulls(json.loads(model.to_json()))
            if back != strip_nulls(data):
                errors.append(f"{where}: Python reads it as {back}")
            checked += 1
    for e in errors:
        print(e)
    print(f"{checked} files from Java checked, {len(errors)} problems")
    return 1 if errors or not checked else 0


def main(argv: list[str]) -> int:
    if argv[:1] == ["--verify-java"]:
        return verify_java(Path(argv[1]) if len(argv) > 1 else
                           ROOT / "qaechi-contracts" / "target" / "contract-out")
    return write_or_check("--check" in argv)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
