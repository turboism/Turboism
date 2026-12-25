#!/usr/bin/env python3
"""CI smoke: inspect real packages against a clearly synthetic QA ledger receipt (no publication)."""

import base64
import json
import os
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release.build_identity import identity, verify_receipt


class QALedger:
    def __init__(self, receipt):
        self.receipt = receipt

    def api(self, resource):
        if resource.startswith("releases?"):
            # The nightly note-context builder enumerates published releases;
            # an empty list keeps the synthetic candidate on the first-nightly path.
            return []
        assert resource == "contents/entries/1-1.json?ref=build-ledger"
        return {
            "encoding": "base64",
            "content": base64.b64encode(json.dumps(self.receipt).encode()).decode(),
        }


def verify_prerelease_qa(root, dist_dir, bundle, receipt, ledger):
    from turboism_release.prerelease import prepare, verify_candidate
    from turboism_release.release_notes import resolve_beta_locales

    bundle.mkdir()
    shutil.copytree(dist_dir, bundle / "dist")
    (bundle / "build-identity.json").write_text(json.dumps(receipt))

    if receipt["channel"] == "beta":
        _, notes_mode = resolve_beta_locales(root, receipt, allow_synthetic_qa_fallback=True)
        use_fallback = notes_mode == "synthetic-qa-fallback"
    else:
        notes_mode = "nightly-history"
        use_fallback = False

    prepared = prepare(
        ledger,
        root,
        bundle,
        receipt["sourceRevision"],
        "1",
        1,
        receipt["version"],
        allow_synthetic_qa_fallback=use_fallback,
    )
    manifest, checked, notes = verify_candidate(
        ledger,
        root,
        bundle,
        receipt["sourceRevision"],
        "1",
        1,
        receipt["channel"],
        allow_synthetic_qa_fallback=use_fallback,
    )
    assert checked == receipt and manifest == prepared["manifest"]
    assert notes.count("<!-- turboism-notes-v1 ") == 1
    assert notes.count("<!-- turboism-compatibility-v1 ") == 1
    assert notes.count("<!-- turboism-build-v1 ") == 1
    (bundle / "release-notes.md").write_text(notes + "tampered", encoding="utf-8")
    try:
        verify_candidate(
            ledger,
            root,
            bundle,
            receipt["sourceRevision"],
            "1",
            1,
            receipt["channel"],
            allow_synthetic_qa_fallback=use_fallback,
        )
    except ValueError:
        tampered_rejected = True
    else:
        raise AssertionError("Modified candidate notes were accepted")
    (bundle / "release-notes.md").write_text(notes, encoding="utf-8")
    return {
        "notesMode": notes_mode,
        "tamperedNotesRejected": tampered_rejected,
        "prereleaseCandidateVerified": True,
    }


def main():
    receipt = dict(
        identity(
            os.environ["TURBOISM_BUILD_VERSION"], os.environ["TURBOISM_SOURCE_REVISION"], "1", 1
        ),
        buildNumber=int(os.environ["TURBOISM_BUILD_NUMBER"]),
    )
    path = ROOT / "build/windows-installer/build-identity.json"
    path.write_text(json.dumps(receipt))
    ledger = QALedger(receipt)
    verified = verify_receipt(
        ledger, ROOT, path.parent, receipt["version"], receipt["sourceRevision"], "1", 1
    )
    assert verified == receipt
    report = {
        "scope": "synthetic QA ledger; no official allocation or public release",
        "receipt": receipt,
        "packagedIdentityVerified": True,
    }
    if receipt["channel"] in ("beta", "nightly"):
        report.update(
            verify_prerelease_qa(
                ROOT, path.parent / "dist", ROOT / "build/qa-candidate", receipt, ledger
            )
        )
    print(json.dumps(report))


if __name__ == "__main__":
    main()
