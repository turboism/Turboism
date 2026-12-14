#!/usr/bin/env bash
# Lane A: Turboism Windows release payload assembly.
#
# Usage: assemble-release.sh <version> [--skip-nsis]
#
# Flow:
#   1. Gradle assembles the shared payload through stageInstallerPayload, the same source the
#      Java installer reads: turboism-agent.jar, plugins/<module>.jar, config.template.json,
#      the launcher, README.txt / README.zh.txt / README.ja.txt, and LICENSE.txt.
#   2. The approved plugin modules come from packaging/release-plugins.txt, the single authority,
#      and plugin-sections.nsh is generated after the staging tree matches it exactly.
#   3. The step writes turboism-<ver>.zip and .sha256. The zip content matches earlier versions:
#      config.json comes from config.template.json, and the Java-installer-only files
#      config.template.json, README.java-installer.txt, and uninstall.command stay out of the zip.
#   4. makensis builds TurboismInstaller-<ver>.exe and .sha256, which --skip-nsis skips.
#
# Product directory: build/windows-installer/<ver>/ holding staging/ and dist/.
#
# Signing flow of an optional Stable or Beta self-update release: the protected signing job
# already holds the staging and dist of the last complete packaging plus the signed bootstrap
# documents, so it re-runs the packaging without Gradle:
#   assemble-release.sh <ver> --skip-gradle --bootstrap-receipt-dir <signed-document-directory>
# The published developer artifact, event-processor, is copied from the existing dist and the SDK
# JAR comes from staging, so the 8 GitHub asset contracts and the SDK and event artifact bytes stay
# unchanged and only the ZIP and EXE, with docs, change.

set -euo pipefail

VER=""
SKIP_NSIS=0
SKIP_GRADLE=0
WITH_INVENTORY=0
BOOTSTRAP_RECEIPT_DIR="${TURBOISM_BOOTSTRAP_RECEIPT_DIR:-}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-nsis)
      SKIP_NSIS=1
      shift
      ;;
    --skip-gradle)
      # Protected signing job only: reuse the uploaded staging and dist and run no Gradle.
      SKIP_GRADLE=1
      shift
      ;;
    --with-inventory)
      WITH_INVENTORY=1
      shift
      ;;
    --bootstrap-receipt-dir)
      BOOTSTRAP_RECEIPT_DIR="${2:-}"
      shift 2
      ;;
    -*)
      echo "error: unknown option: $1" >&2
      exit 2
      ;;
    *)
      if [[ -z "$VER" ]]; then
        VER="$1"
      else
        echo "error: unexpected argument: $1" >&2
        exit 2
      fi
      shift
      ;;
  esac
done

if [[ -z "$VER" ]]; then
  echo "usage: assemble-release.sh <version> [--skip-nsis] [--skip-gradle] [--with-inventory] [--bootstrap-receipt-dir <path>]" >&2
  exit 2
fi

pkg_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$pkg_dir/../.." && pwd)"
cd "$repo_root"

# Fixed paths that match the default STAGING_DIR and OUT_DIR of installer.nsi, so a standalone makensis build works
stage="$repo_root/build/windows-installer/staging"
dist="$repo_root/build/windows-installer/dist"
generated="$repo_root/build/windows-installer/generated"

# ---------- 1. Gradle assembles the shared payload for the Java installer, NSIS, and ZIP ----------
if [[ "$SKIP_GRADLE" == "1" ]]; then
  echo "[assemble] --skip-gradle: reuse existing staging/dist without invoking Gradle"
else
  gradle_tasks=(stageInstallerPayload :event-processor:jar)
  if [[ "$WITH_INVENTORY" == "1" ]]; then
    gradle_tasks+=(writeFrameworkPayloadInventory)
  fi
  echo "[assemble] gradle: ${gradle_tasks[*]}"
  gradle_ver_args=(-PinstallerVersion="$VER" -PturboismRelease=true)
  if [[ -z "${TURBOISM_BUILD_VERSION:-}" ]]; then
    gradle_ver_args+=(-PturboismVersion="$VER")
  fi
  ./gradlew "${gradle_tasks[@]}" \
    "${gradle_ver_args[@]}" \
    --console=plain
fi
if [[ ! -f "$stage/turboism-agent.jar" || ! -d "$stage/plugins" ]]; then
  echo "error: staged payload incomplete at $stage" >&2
  exit 1
fi
mkdir -p "$dist" "$generated"
# A signing repack has no Gradle build directory, so it reuses the developer artifact of the
# verified previous candidate dist only. An ordinary build never falls back to an old dist,
# because that would hide a missing artifact that should fail first.
preserved_event_processor=""
if [[ "$SKIP_GRADLE" == "1" && -f "$dist/turboism-event-processor-$VER.jar" && ! -L "$dist/turboism-event-processor-$VER.jar" ]]; then
  mkdir -p "$generated/previous"
  cp -p "$dist/turboism-event-processor-$VER.jar" "$generated/previous/event-processor.jar"
  preserved_event_processor="$generated/previous/event-processor.jar"
fi
# Reassembly must not leak obsolete full/thin assets into the new exact roster.
find "$dist" -maxdepth 1 -type f -delete

# ---------- 3. Generate the plugin sections and the pre-install JAR checksum list ----------
python3 - "$stage" "$pkg_dir/plugin-sections.nsh" "$repo_root/packaging/release-plugins.txt" "$generated" <<'PYEOF'
"""Generate NSIS plugin sections from release-plugins.txt and verify staging matches the manifest.

Fail closed: abort on missing manifest, blank lines, comments, non-plugin entries,
duplicates, or unsorted order. Staged plugin JARs (excluding runtime core) must match
the manifest one-to-one; extra or missing JARs fail assembly.
"""
import hashlib
import json
import os
import re
import sys
import zipfile
from pathlib import Path

stage = Path(sys.argv[1])
out = Path(sys.argv[2])
manifest = Path(sys.argv[3])
generated = Path(sys.argv[4])
generated.mkdir(parents=True, exist_ok=True)

def load_forbidden_cubism_jars() -> set[str]:
    path = manifest.parent / "forbidden-cubism-jars.txt"
    try:
        names = {
            line.strip().lower()
            for line in path.read_text(encoding="utf-8").splitlines()
            if line.strip()
        }
    except OSError as failure:
        sys.exit(f"error: forbidden Cubism JAR list unavailable: {path}: {failure}")
    if not names:
        sys.exit(f"error: forbidden Cubism JAR list is empty: {path}")
    return names


def reject_forbidden_cubism_jars(root: Path) -> None:
    forbidden = load_forbidden_cubism_jars()
    offenders = sorted(
        path.relative_to(root).as_posix()
        for path in root.rglob("*")
        if path.name.lower() in forbidden
    )
    if offenders:
        sys.exit(f"error: staged payload contains forbidden Cubism JAR(s): {offenders}")


reject_forbidden_cubism_jars(stage)

if not manifest.is_file():
    sys.exit(f"error: release plugin manifest missing: {manifest}")

raw = manifest.read_text(encoding="utf-8").splitlines()
invalid = [l for l in raw if not l.strip() or l.strip().startswith("#")]
if invalid:
    sys.exit(f"error: release plugin manifest forbids blank/comment lines: {invalid[:3]}")
entries = [l.strip() for l in raw if l.strip() and not l.strip().startswith("#")]
entry = re.compile(r"^:plugins:[a-z0-9-]+$")
bad = [l for l in entries if not entry.match(l)]
if bad:
    sys.exit(f"error: release plugin manifest contains non-plugin entries: {bad[:3]}")
if len(set(entries)) != len(entries):
    sys.exit("error: release plugin manifest contains duplicates")
if entries != sorted(entries):
    sys.exit("error: release plugin manifest is not ASCII-sorted")

modules = [l[len(":plugins:"):] for l in entries]
staged = sorted(p.stem for p in stage.glob("plugins/*.jar"))
if staged != sorted(modules):
    sys.exit(f"error: staged payload JARs do not match the release plugin manifest\n"
             f"  manifest: {sorted(modules)}\n  staged:   {staged}")

NSIS_WINDOWS_HOST = "nt"
NSIS_POSIX_SEPARATOR = "/"
NSIS_WINDOWS_SEPARATOR = "\\"
NSIS_COMPILE_PATH = re.compile(r'"\$\{(?:STAGING_DIR|GENERATED_DIR|EULA_DIR|OUT_DIR)\}/[^"\r\n]*"')
NSIS_INSTALLER_SOURCE = "installer.nsi"
NSIS_INSTALLER_DIRECTORY = "windows-installer"
NSIS_PLUGIN_SOURCE = "plugin-sections.nsh"
NSIS_UTF8_BOM = b"\xef\xbb\xbf"


def nsis_compile_source(text: str) -> str:
    """Preserve native compiler wildcard matching without changing runtime paths."""
    if os.name != NSIS_WINDOWS_HOST:
        return text
    return NSIS_COMPILE_PATH.sub(
        lambda match: match.group().replace(NSIS_POSIX_SEPARATOR, NSIS_WINDOWS_SEPARATOR), text
    )


PROPERTIES_UNICODE_ESCAPE = re.compile(r"\\u([0-9a-fA-F]{4})")


def decode_properties_value(value: str) -> str:
    return PROPERTIES_UNICODE_ESCAPE.sub(lambda match: chr(int(match.group(1), 16)), value)


def nsis_escape(s: str) -> str:
    return s.replace("$", "$$").replace('"', '$\\"').replace("\r", " ").replace("\n", " ")

plugins = []
for module in modules:
    jar = stage / "plugins" / f"{module}.jar"
    if not jar.is_file():
        sys.exit(f"error: manifest entry {module}: staged JAR missing: {jar}")
    with zipfile.ZipFile(jar) as z:
        try:
            meta = json.loads(z.read("META-INF/turboism/plugin.json"))
        except KeyError:
            sys.exit(f"error: {jar}: missing META-INF/turboism/plugin.json")
        localized = {}
        readmes = {}
        readme_names = (("eng", "README.md"), ("chn", "README_zh.md"), ("jpn", "README_ja.md"), ("kor", "README_ko.md"))
        readme_map = dict(readme_names)
        for locale, suffix in (("eng", "en"), ("chn", "zh_Hans"), ("jpn", "ja"), ("kor", "ko")):
            resource = f"META-INF/turboism/i18n/messages_{suffix}.properties"
            try:
                text = z.read(resource).decode("utf-8")
            except KeyError:
                sys.exit(f"error: {jar}: missing installer localization {resource}")
            values = {}
            for raw_line in text.splitlines():
                if not raw_line or raw_line.startswith(("#", "!")) or "=" not in raw_line:
                    continue
                key, value = raw_line.split("=", 1)
                values[key.strip()] = decode_properties_value(value.strip())
            name = values.get("plugin.name", "")
            description = values.get("plugin.description", "")
            if not name or not description:
                sys.exit(f"error: {jar}: {resource} must define plugin.name and plugin.description")
            localized[locale] = {"name": name, "description": description}
            readme_file = readme_map[locale]
            readme_resource = f"META-INF/turboism/readme/{readme_file}"
            readme_text = None
            try:
                readme_text = z.read(readme_resource).decode("utf-8")
            except KeyError:
                repo_readme = manifest.parent.parent / "plugins" / module / readme_file
                if repo_readme.is_file():
                    readme_text = repo_readme.read_text(encoding="utf-8")
            if not readme_text:
                readme_text = f"# {name}\n\n{description}\n"
            readmes[locale] = readme_text
    pid = meta["id"]
    if pid == "turboism.core":
        sys.exit(f"error: {jar}: runtime-owned core ID must not be packaged")
    raw_tags = meta.get("tags", [])
    tags = [str(t) for t in raw_tags] if isinstance(raw_tags, list) else []
    plugins.append({
        "module": module,
        "id": pid,
        "name": meta.get("name", pid),
        "version": meta.get("version", ""),
        "description": meta.get("description", ""),
        "category": str(meta.get("category", "") or ""),
        "tags": tags,
        "localized": localized,
        "readmes": readmes,
    })
plugins.sort(key=lambda p: p["id"])

def rtf_escape(text: str) -> str:
    out_chars = []
    for ch in text:
        code = ord(ch)
        if ch in ("\\", "{", "}"):
            out_chars.append("\\" + ch)
        elif ch == "\t":
            out_chars.append("\\tab ")
        elif 32 <= code <= 126:
            out_chars.append(ch)
        elif code <= 0xFFFF:
            signed = code if code < 32768 else code - 65536
            out_chars.append(f"\\u{signed}?")
        else:
            code -= 0x10000
            high = 0xD800 + (code >> 10)
            low = 0xDC00 + (code & 0x3FF)
            for unit in (high, low):
                signed = unit if unit < 32768 else unit - 65536
                out_chars.append(f"\\u{signed}?")
    return "".join(out_chars)

_LINK_RE = re.compile(r"\[([^\]\r\n]+)\]\(([^)\r\n]+)\)")
_INLINE_RE = re.compile(r"(`[^`\r\n]+`|\*\*[^*\r\n]+\*\*|(?<!\*)\*[^*\r\n]+\*(?!\*))")

def render_rtf_inline(text: str) -> str:
    text = _LINK_RE.sub(lambda m: m.group(1), text)
    parts = []
    last = 0
    for match in _INLINE_RE.finditer(text):
        if match.start() > last:
            parts.append(rtf_escape(text[last:match.start()]))
        token = match.group(0)
        if token.startswith("`"):
            parts.append("{\\f1\\cf3 " + rtf_escape(token[1:-1]) + "}")
        elif token.startswith("**"):
            parts.append("{\\b " + rtf_escape(token[2:-2]) + "}")
        else:
            parts.append("{\\i " + rtf_escape(token[1:-1]) + "}")
        last = match.end()
    if last < len(text):
        parts.append(rtf_escape(text[last:]))
    return "".join(parts)

def strip_readme_front_matter(markdown: str) -> str:
    normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
    if normalized.startswith("---\n"):
        end = normalized.find("\n---\n", 4)
        if end >= 0:
            normalized = normalized[end + 5:]
    normalized = re.sub(r"<!--[\s\S]*?-->", "", normalized)
    return normalized.strip()

_META_LABELS = {
    "eng": ("Plugin ID", "Version", "Category", "Tags", "Summary"),
    "chn": ("插件 ID", "版本", "分类", "标签", "简介"),
    "jpn": ("プラグイン ID", "バージョン", "カテゴリ", "タグ", "概要"),
    "kor": ("플러그인 ID", "버전", "카테고리", "태그", "요약"),
}
_LOCALE_FONTS = {
    "eng": "Segoe UI",
    "chn": "Microsoft YaHei UI",
    "jpn": "Yu Gothic UI",
    "kor": "Malgun Gothic",
}

def render_plugin_readme_rtf(plugin: dict, locale: str) -> bytes:
    loc = plugin["localized"][locale]
    title = loc["name"]
    version = plugin["version"]
    pid = plugin["id"]
    category = plugin["category"]
    tags = plugin["tags"]
    description = loc["description"] or plugin["description"]
    body = strip_readme_front_matter(plugin["readmes"][locale])
    font = _LOCALE_FONTS.get(locale, "Segoe UI")
    lbl_id, lbl_ver, lbl_cat, lbl_tags, lbl_sum = _META_LABELS[locale]
    rtf = [
        "{\\rtf1\\ansi\\deff0\\uc1"
        "{\\fonttbl{\\f0\\fnil\\fcharset0 " + font + ";}{\\f1\\fmodern\\fcharset0 Consolas;}}"
        "{\\colortbl;\\red32\\green33\\blue36;\\red95\\green99\\blue104;\\red175\\green35\\blue35;\\red21\\green93\\blue252;}"
        "\\viewkind4\\pard\\cf1\\f0\\fs20 "
    ]
    header_title = f"{title}  v{version}" if version else title
    rtf.append("\\pard\\sa60\\fs26\\b " + rtf_escape(header_title) + "\\b0\\fs20\\par ")
    meta_parts = [rtf_escape(lbl_id) + ": {\\f1 " + rtf_escape(pid) + "}"]
    if version:
        meta_parts.append(rtf_escape(lbl_ver) + ": " + rtf_escape(version))
    if category:
        meta_parts.append(rtf_escape(lbl_cat) + ": " + rtf_escape(category))
    rtf.append("\\pard\\sa40\\cf2\\fs18 " + "   |   ".join(meta_parts) + "\\cf1\\fs20\\par ")
    if tags:
        rtf.append("\\pard\\sa60\\cf2\\fs18 " + rtf_escape(f"{lbl_tags}: " + ", ".join(tags)) + "\\cf1\\fs20\\par ")
    if description:
        rtf.append("\\pard\\sa100\\fs20{\\b " + rtf_escape(lbl_sum + ": ") + "}" + rtf_escape(description) + "\\par ")

    in_code = False
    code_lines = []
    para_lines = []
    table_lines = []

    def flush_para():
        if para_lines:
            rtf.append("\\pard\\sa80\\fs20 " + render_rtf_inline(" ".join(para_lines)) + "\\par ")
            para_lines.clear()

    def flush_table():
        if not table_lines:
            return
        rows = []
        for tl in table_lines:
            cells = [c.strip() for c in tl.strip()[1:-1].split("|")]
            if cells and all(re.fullmatch(r":?-{3,}:?", c) for c in cells):
                continue
            rows.append(cells)
        for idx, cells in enumerate(rows):
            joined = "  |  ".join(render_rtf_inline(c) for c in cells)
            if idx == 0:
                rtf.append("\\pard\\li120\\sa40\\fs19\\b " + joined + "\\b0\\fs20\\par ")
            else:
                rtf.append("\\pard\\li120\\sa40\\fs19 " + joined + "\\fs20\\par ")
        table_lines.clear()

    first_h1_skipped = False
    for raw in body.split("\n"):
        if raw.strip().startswith("```"):
            flush_para()
            flush_table()
            if in_code:
                for cl in code_lines:
                    rtf.append("\\pard\\li180\\sa20\\f1\\fs18\\cf3 " + rtf_escape(cl) + "\\cf1\\f0\\fs20\\par ")
                code_lines.clear()
                in_code = False
            else:
                in_code = True
            continue
        if in_code:
            code_lines.append(raw)
            continue
        stripped = raw.strip()
        if not stripped:
            flush_para()
            flush_table()
            continue
        if stripped.startswith("|") and stripped.endswith("|"):
            flush_para()
            table_lines.append(stripped)
            continue
        flush_table()
        if stripped.startswith("# ") and not first_h1_skipped:
            first_h1_skipped = True
            continue
        if stripped.startswith("### "):
            flush_para()
            rtf.append("\\pard\\sb100\\sa40\\fs21\\b " + render_rtf_inline(stripped[4:]) + "\\b0\\fs20\\par ")
            continue
        if stripped.startswith("## "):
            flush_para()
            rtf.append("\\pard\\sb140\\sa50\\fs23\\b " + render_rtf_inline(stripped[3:]) + "\\b0\\fs20\\par ")
            continue
        if stripped.startswith("# "):
            flush_para()
            rtf.append("\\pard\\sb160\\sa60\\fs25\\b " + render_rtf_inline(stripped[2:]) + "\\b0\\fs20\\par ")
            continue
        if stripped.startswith(("- ", "* ", "+ ")):
            flush_para()
            rtf.append("\\pard\\li200\\sa40\\fs20 \\u8226? " + render_rtf_inline(stripped[2:]) + "\\par ")
            continue
        m_num = re.match(r"^(\d+[.)])\s+(.+)$", stripped)
        if m_num:
            flush_para()
            rtf.append("\\pard\\li200\\sa40\\fs20 " + rtf_escape(m_num.group(1)) + " " + render_rtf_inline(m_num.group(2)) + "\\par ")
            continue
        if stripped.startswith("> "):
            flush_para()
            rtf.append("\\pard\\li200\\sa60\\cf2\\i " + render_rtf_inline(stripped[2:]) + "\\i0\\cf1\\par ")
            continue
        para_lines.append(stripped)
    flush_para()
    flush_table()
    rtf.append("}")
    return "".join(rtf).encode("ascii")

readme_out_dir = generated / "plugin-readmes"
readme_out_dir.mkdir(parents=True, exist_ok=True)
for index, p in enumerate(plugins):
    for locale in ("eng", "chn", "jpn", "kor"):
        (readme_out_dir / f"plugin-{index:04d}-{locale}.rtf").write_bytes(
            render_plugin_readme_rtf(p, locale)
        )

# Bind the on-demand engine manifest to Gradle's verified dependencies.
engine_manifest = json.loads((stage / "script-engine.json").read_text(encoding="utf-8"))
engine_version = engine_manifest.get("version", "")
if (engine_manifest.get("format") != "turboism.optional-script-engine"
        or type(engine_manifest.get("schemaVersion")) is not int
        or engine_manifest["schemaVersion"] != 2
        or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:\.[0-9]+)?", engine_version)):
    sys.exit("error: invalid optional script engine manifest")
expected_engine_names = {
    f"{artifact}-{engine_version}.jar"
    for artifact in ("js-isolate-windows-amd64-community", "truffle-api", "polyglot",
                     "collections", "jniutils", "nativebridge", "nativeimage", "word")
}
engine_entries = engine_manifest.get("artifacts", [])
if len(engine_entries) != len(expected_engine_names) or {entry.get("name") for entry in engine_entries} != expected_engine_names:
    sys.exit("error: optional script engine inventory does not match the expected dependencies")
for entry in engine_entries:
    path = stage / "graal" / "lib" / entry["name"]
    if (type(entry.get("bytes")) is not int or not 0 < entry["bytes"] <= 134217728
            or not re.fullmatch(r"[0-9a-f]{64}", entry.get("sha256", ""))):
        sys.exit(f"error: invalid optional script engine download pin: {path.name}")
    if path.exists() or path.is_symlink():
        sys.exit(f"error: standard payload contains optional script engine artifact: {path.name}")

# script-engine.json is a hand-maintained list, and nothing previously guaranteed that it agreed
# with the Gradle-generated verification-metadata.xml. This step requires every pinned artifact to
# appear in the Gradle verification metadata under the same name and the same sha256, so a drift
# in the hand-maintained list fails the assembly.
import xml.etree.ElementTree as _ET
_verification = Path(os.environ.get(
    "TURBOISM_VERIFICATION_METADATA",
    manifest.parent.parent / "gradle" / "verification-metadata.xml"))
if not _verification.is_file():
    sys.exit(f"error: Gradle verification metadata missing: {_verification}")
_pins = {}
for _artifact in _ET.parse(_verification).getroot().iter():
    if not _artifact.tag.endswith("artifact"):
        continue
    for _child in _artifact:
        if _child.tag.endswith("sha256"):
            _pins[_artifact.get("name")] = _child.get("value")
for entry in engine_entries:
    if _pins.get(entry["name"]) != entry["sha256"]:
        sys.exit(
            f"error: script-engine.json pin {entry['name']} diverges from "
            f"gradle/verification-metadata.xml ({_pins.get(entry['name'])})"
        )
core_payload = [("turboism-agent.jar", stage / "turboism-agent.jar")]
core_payload.extend(
    (path.relative_to(stage).as_posix(), path)
    for path in sorted((stage / "graal" / "lib").glob("*.jar"))
)
core_payload.extend([
    ("bootstrap-receipt.ps1", stage / "bootstrap-receipt.ps1"),
    ("install-jar-payload.ps1", stage / "install-jar-payload.ps1"),
    ("launch-cubism-turboism.bat", stage / "launch-cubism-turboism.bat"),
    ("launch-cubism-turboism.ps1", stage / "launch-cubism-turboism.ps1"),
    ("configure_turboism.ps1", stage / "configure_turboism.ps1"),
    ("cubism-launch-common.ps1", stage / "cubism-launch-common.ps1"),
    ("install-managed-graal.ps1", stage / "install-managed-graal.ps1"),
    ("install-script-engine.ps1", stage / "install-script-engine.ps1"),
    ("script-engine.json", stage / "script-engine.json"),
    ("retired-plugins.txt", stage / "retired-plugins.txt"),
    ("managed-graal.json", stage / "managed-graal.json"),
    ("turboism.ico", stage / "turboism.ico"),
    ("turboism.png", stage / "turboism.png"),
    ("README.txt", stage / "README.txt"),
    ("README.zh.txt", stage / "README.zh.txt"),
    ("README.ja.txt", stage / "README.ja.txt"),
    ("README.ko.txt", stage / "README.ko.txt"),
    ("LICENSE.txt", stage / "LICENSE.txt"),
    ("EULA.en.txt", stage / "EULA.en.txt"),
    ("EULA.zh-Hans.txt", stage / "EULA.zh-Hans.txt"),
    ("EULA.ja.txt", stage / "EULA.ja.txt"),
    ("EULA.ko.txt", stage / "EULA.ko.txt"),
])
plugin_payload = [
    (f'plugins/{p["module"]}.jar', stage / "plugins" / f'{p["module"]}.jar')
    for p in plugins
]
def write_checksum_manifest(name: str, payload):
    target = generated / name
    missing = [str(path) for _, path in payload if not path.is_file()]
    if missing:
        sys.exit(f"error: installer checksum payload is incomplete: {missing[:3]}")
    content = "".join(
        f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {relative}\n"
        for relative, path in payload
    )
    target.write_text(content, encoding="ascii", newline="\n")
    return target

write_checksum_manifest("payload-core.sha256", core_payload)
write_checksum_manifest("payload-plugins.sha256", plugin_payload)
lines = []
lines.append("; Generated by assemble-release.sh from release-plugins.txt; do not edit manually.")
lines.append("; The standard installer bundles all first-party plugin JARs.")
lines.append("")

# Every permanent payload builds a plan from its target SHA-256 first, and NSIS extracts only a
# missing or changed item into a private temporary directory.
def append_extractor(target, function_name, payload, plan_name, temporary_name):
    target.append(f"Function {function_name}")
    for index, (relative, path) in enumerate(payload):
        parent = str(Path(relative).parent).replace("/", "\\")
        output = f"$PLUGINSDIR\\{temporary_name}"
        if parent != ".":
            output += "\\" + parent
        source = path.relative_to(stage).as_posix()
        target.append(f'  ${{If}} ${{FileExists}} "$PLUGINSDIR\\{plan_name}\\{index:04d}.need"')
        target.append(f'    SetOutPath "{output}"')
        target.append(f'    File "/oname={Path(relative).name}" "${{STAGING_DIR}}/{source}"')
        target.append("  ${EndIf}")
    target.append("FunctionEnd")
    target.append("")

extract_lines = [
    "; Generated by assemble-release.sh: extract only permanent payloads that are missing or differ in SHA-256.",
]
append_extractor(
    extract_lines, "ExtractCorePayload", core_payload,
    "Turboism-core-plan", "Turboism-core-payload",
)
(generated / "payload-extract.nsh").write_bytes(
    NSIS_UTF8_BOM + nsis_compile_source("\n".join(extract_lines) + "\n").encode("utf-8")
)

# Hidden payload section: the standard installer carries every plugin JAR.
# It writes the .skip markers from the plugin selection page first, then builds the plan from the
# embedded SHA-256 list, and it extracts and installs only the selected item that needs replacing.
# The source and the target are still verified before the write.
lines.append('Section "-PluginPayload" SecPluginPayload')
lines.append("  Call WritePluginSelectionSkipMarkers")
lines.append("  nsExec::ExecToLog '\"$SYSDIR\\WindowsPowerShell\\v1.0\\powershell.exe\" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"$INSTDIR\\install-jar-payload.ps1\" -ManifestPath \"$PLUGINSDIR\\Turboism-payload-manifests\\payload-plugins.sha256\" -DestinationRoot \"$INSTDIR\" -PlanRoot \"$PLUGINSDIR\\Turboism-plugin-plan\" -PlanOnly'")
lines.append("  Pop $0")
lines.append("  ${If} $0 != 0")
lines.append('    MessageBox MB_ICONSTOP "$(PayloadInstallError)" /SD IDOK')
lines.append("    Abort")
lines.append("  ${EndIf}")
for index, (relative, path) in enumerate(plugin_payload):
    parent = str(Path(relative).parent).replace("/", "\\")
    lines.append(f'  ${{If}} ${{FileExists}} "$PLUGINSDIR\\Turboism-plugin-plan\\{index:04d}.need"')
    lines.append(f'    SetOutPath "$PLUGINSDIR\\Turboism-plugin-payload\\{parent}"')
    lines.append(f'    File "/oname={path.name}" "${{STAGING_DIR}}/{path.relative_to(stage).as_posix()}"')
    lines.append("  ${EndIf}")
lines.append("  nsExec::ExecToLog '\"$SYSDIR\\WindowsPowerShell\\v1.0\\powershell.exe\" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"$INSTDIR\\install-jar-payload.ps1\" -SourceRoot \"$PLUGINSDIR\\Turboism-plugin-payload\" -ManifestPath \"$PLUGINSDIR\\Turboism-payload-manifests\\payload-plugins.sha256\" -DestinationRoot \"$INSTDIR\" -PlanRoot \"$PLUGINSDIR\\Turboism-plugin-plan\"'")
lines.append("  Pop $0")
lines.append("  ${If} $0 != 0")
lines.append('    MessageBox MB_ICONSTOP "$(PayloadInstallError)" /SD IDOK')
lines.append("    Abort")
lines.append("  ${EndIf}")
lines.append('  RMDir /r "$PLUGINSDIR\\Turboism-plugin-payload"')
lines.append('  RMDir /r "$PLUGINSDIR\\Turboism-plugin-plan"')
lines.append('  Delete "$PLUGINSDIR\\Turboism-payload-manifests\\payload-plugins.sha256"')
lines.append('  RMDir "$PLUGINSDIR\\Turboism-payload-manifests"')
lines.append("SectionEnd")
lines.append("")

def sanitize(s: str) -> str:
    return re.sub(r"[^A-Za-z0-9_]", "_", s)

for index in range(len(plugins)):
    lines.append(f"Var PluginState_{index}")
lines.append("")

# Four-language plugin display name and description, all from the plugin i18n resources
for p in plugins:
    key = sanitize(p["id"])
    for locale, nsis_lang in (("eng", "LANG_ENGLISH"), ("chn", "LANG_SIMPCHINESE"), ("jpn", "LANG_JAPANESE"), ("kor", "LANG_KOREAN")):
        title = p["localized"][locale]["name"] + (" " + p["version"] if p["version"] else "")
        description = p["localized"][locale]["description"]
        lines.append(f'LangString PLUGIN_NAME_{key} ${{{nsis_lang}}} "{nsis_escape(title)}"')
        lines.append(f'LangString PLUGIN_DESC_{key} ${{{nsis_lang}}} "{nsis_escape(description)}"')
lines.append("")

lines.append("; Initialize first-party plugin selection states (all selected by default).")
lines.append("Function InitPluginSelectionDefaults")
lines.append(f'  StrCpy $PluginTotalCount "{len(plugins)}"')
lines.append(f'  StrCpy $PluginSelectedCount "{len(plugins)}"')
lines.append('  StrCpy $PluginCurrentIndex "0"')
lines.append('  StrCpy $PluginReadmeDir ""')
for index in range(len(plugins)):
    lines.append(f"  StrCpy $PluginState_{index} 1")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Extract rendered plugin RTF READMEs for the active UI language into a private installer temp directory.")
lines.append("Function StagePluginReadmeFiles")
lines.append('  ${If} $PluginReadmeDir != ""')
lines.append('    ${If} ${FileExists} "$PluginReadmeDir\\plugin-0.rtf"')
lines.append("      Return")
lines.append("    ${EndIf}")
lines.append("  ${EndIf}")
lines.append("  InitPluginsDir")
lines.append('  StrCpy $PluginReadmeDir "$PLUGINSDIR\\Turboism-plugin-readmes"')
lines.append('  SetOutPath "$PluginReadmeDir"')
lines.append("  ${If} $LANGUAGE == ${LANG_SIMPCHINESE}")
for index in range(len(plugins)):
    lines.append(f'    File "/oname=plugin-{index}.rtf" "${{GENERATED_DIR}}/plugin-readmes/plugin-{index:04d}-chn.rtf"')
lines.append("  ${ElseIf} $LANGUAGE == ${LANG_JAPANESE}")
for index in range(len(plugins)):
    lines.append(f'    File "/oname=plugin-{index}.rtf" "${{GENERATED_DIR}}/plugin-readmes/plugin-{index:04d}-jpn.rtf"')
lines.append("  ${ElseIf} $LANGUAGE == ${LANG_KOREAN}")
for index in range(len(plugins)):
    lines.append(f'    File "/oname=plugin-{index}.rtf" "${{GENERATED_DIR}}/plugin-readmes/plugin-{index:04d}-kor.rtf"')
lines.append("  ${Else}")
for index in range(len(plugins)):
    lines.append(f'    File "/oname=plugin-{index}.rtf" "${{GENERATED_DIR}}/plugin-readmes/plugin-{index:04d}-eng.rtf"')
lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Populate the first-party plugin checkbox list (SysListView32 + LVS_EX_CHECKBOXES).")
lines.append("Function PopulatePluginSelectionList")
lines.append("  ; LVM_DELETEALLITEMS = 0x1009")
lines.append("  SendMessage $PluginSelectionList 0x1009 0 0")
for index, p in enumerate(plugins):
    key = sanitize(p["id"])
    lines.append(f"  StrCpy $0 {index}")
    lines.append(f"  StrCpy $1 $PluginState_{index}")
    lines.append(f'  StrCpy $2 "$(PLUGIN_NAME_{key})"')
    lines.append("  Call InsertPluginListViewItem")
lines.append("  System::Call '*(i 8, i $PluginCurrentIndex, i 0, i 3, i 3, p 0, i 0, i 0, p 0) p .r3'")
lines.append("  ${If} $3 != 0")
lines.append("    SendMessage $PluginSelectionList 0x102B $PluginCurrentIndex $3")
lines.append("    System::Free $3")
lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Sync native checkbox states from SysListView32 ($4=checked count, $5=toggled index or -1).")
lines.append("Function SyncPluginSelectionFromListView")
lines.append("  StrCpy $4 0")
lines.append("  StrCpy $5 -1")
for index in range(len(plugins)):
    lines.append(f"  SendMessage $PluginSelectionList 0x102C {index} 0xF000 $1")
    lines.append("  IntOp $1 $1 & 0xF000")
    lines.append("  ${If} $1 == 8192")
    lines.append("    StrCpy $1 1")
    lines.append("  ${Else}")
    lines.append("    StrCpy $1 0")
    lines.append("  ${EndIf}")
    lines.append(f"  ${{If}} $1 != $PluginState_{index}")
    lines.append(f"    StrCpy $PluginState_{index} $1")
    lines.append(f"    StrCpy $5 {index}")
    lines.append("  ${EndIf}")
    lines.append("  IntOp $4 $4 + $1")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Select ($0=1) or deselect ($0=0) all first-party plugins.")
lines.append("Function SetAllPluginsSelected")
for index in range(len(plugins)):
    lines.append(f"  StrCpy $PluginState_{index} $0")
lines.append("  ${If} $0 == 1")
lines.append(f'    StrCpy $PluginSelectedCount "{len(plugins)}"')
lines.append("    StrCpy $4 0x2000")
lines.append("  ${Else}")
lines.append('    StrCpy $PluginSelectedCount "0"')
lines.append("    StrCpy $4 0x1000")
lines.append("  ${EndIf}")
lines.append("  System::Call '*(i 8, i 0, i 0, i r4, i 0xF000, p 0, i 0, i 0, p 0) p .r3'")
lines.append("  ${If} $3 != 0")
lines.append("    SendMessage $PluginSelectionList 0x102B -1 $3")
lines.append("    System::Free $3")
lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Write skip markers for unchecked first-party plugins and remove previously installed bundled JARs.")
lines.append("Function WritePluginSelectionSkipMarkers")
lines.append('  CreateDirectory "$PLUGINSDIR\\Turboism-plugin-plan"')
for index, p in enumerate(plugins):
    lines.append(f'  Delete "$PLUGINSDIR\\Turboism-plugin-plan\\{index:04d}.skip"')
    lines.append(f"  ${{If}} $PluginState_{index} == 0")
    lines.append(f'    FileOpen $0 "$PLUGINSDIR\\Turboism-plugin-plan\\{index:04d}.skip" w')
    lines.append("    FileClose $0")
    lines.append(f'    Delete "$INSTDIR\\plugins\\{p["module"]}.jar"')
    lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Write unchecked plugin ids for the config merge, one id per line, avoiding NSIS string limits.")
lines.append("Function WriteUncheckedPluginIdsFile")
lines.append('  Delete "$PLUGINSDIR\\Turboism-config\\disabled-plugins.txt"')
lines.append('  FileOpen $0 "$PLUGINSDIR\\Turboism-config\\disabled-plugins.txt" w')
lines.append('  ${If} $0 != ""')
for index, p in enumerate(plugins):
    lines.append(f"    ${{If}} $PluginState_{index} == 0")
    lines.append(f'      FileWrite $0 "{p["id"]}$\\r$\\n"')
    lines.append("    ${EndIf}")
lines.append("    FileClose $0")
lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

lines.append("; Write the complete bundled plugin id list, one id per line, avoiding NSIS string limits.")
lines.append("Function WriteBundledPluginIdsFile")
lines.append('  Delete "$PLUGINSDIR\\Turboism-config\\bundled-plugins.txt"')
lines.append('  FileOpen $0 "$PLUGINSDIR\\Turboism-config\\bundled-plugins.txt" w')
lines.append('  ${If} $0 != ""')
for p in plugins:
    lines.append(f'    FileWrite $0 "{p["id"]}$\\r$\\n"')
lines.append("    FileClose $0")
lines.append("  ${EndIf}")
lines.append("FunctionEnd")
lines.append("")

# Uninstall allowlist: it deletes only the plugin JARs the installer deployed and keeps an unknown file and a third-party JAR.
lines.append("; Uninstall allowlist: delete only installer-deployed plugin JARs; keep unknown files and third-party JARs.")
lines.append("Function un.DeleteInstallerPluginJars")
for module in modules:
    lines.append(f'  Delete "$INSTDIR\\plugins\\{module}.jar"')
lines.append("FunctionEnd")
lines.append("")

content = "\n".join(lines) + "\n"
# NSIS Unicode mode needs a BOM on a UTF-8 source file
out.write_bytes(NSIS_UTF8_BOM + content.encode("utf-8"))
(generated / NSIS_PLUGIN_SOURCE).write_bytes(NSIS_UTF8_BOM + nsis_compile_source(content).encode("utf-8"))
installer_source = (manifest.parent / NSIS_INSTALLER_DIRECTORY / NSIS_INSTALLER_SOURCE).read_text(encoding="utf-8-sig")
(generated / NSIS_INSTALLER_SOURCE).write_bytes(
    NSIS_UTF8_BOM + nsis_compile_source(installer_source).encode("utf-8")
)
print(f"[assemble] plugin-sections.nsh: {len(plugins)} sections -> {out}")
for p in plugins:
    print(f"  {p['id']} | {p['name']} | {p['version']}")
PYEOF

# ---------- 3.5 Validate and normalize the Bootstrap Receipt input shared by the ZIP and NSIS ----------
bootstrap_bundle_dir=""
if [[ -n "$BOOTSTRAP_RECEIPT_DIR" ]]; then
  if [[ ! -d "$BOOTSTRAP_RECEIPT_DIR" ]]; then
    echo "error: specified bootstrap receipt directory does not exist: $BOOTSTRAP_RECEIPT_DIR" >&2
    exit 1
  fi
  bootstrap_stage="$generated/bootstrap-receipt"
  mkdir -p "$bootstrap_stage"
  if [[ -f "$BOOTSTRAP_RECEIPT_DIR/manifest.json" && -f "$BOOTSTRAP_RECEIPT_DIR/manifest.json.sig" ]]; then
    cp "$BOOTSTRAP_RECEIPT_DIR/manifest.json" "$bootstrap_stage/manifest.json"
    cp "$BOOTSTRAP_RECEIPT_DIR/manifest.json.sig" "$bootstrap_stage/manifest.json.sig"
  elif [[ -f "$BOOTSTRAP_RECEIPT_DIR/turboism-$VER-manifest.json" && -f "$BOOTSTRAP_RECEIPT_DIR/turboism-$VER-manifest.json.sig" ]]; then
    cp "$BOOTSTRAP_RECEIPT_DIR/turboism-$VER-manifest.json" "$bootstrap_stage/manifest.json"
    cp "$BOOTSTRAP_RECEIPT_DIR/turboism-$VER-manifest.json.sig" "$bootstrap_stage/manifest.json.sig"
  else
    echo "error: bootstrap receipt directory must contain manifest.json and manifest.json.sig (or turboism-$VER-manifest.json and .sig): $BOOTSTRAP_RECEIPT_DIR" >&2
    exit 1
  fi
  bootstrap_bundle_dir="$bootstrap_stage"
  echo "[assemble] validated bootstrap receipt documents at $bootstrap_bundle_dir"
fi

# ---------- 4. ZIP + sha256 ----------
# Uses the python3 zipfile module, so no zip CLI is needed.
# The standard ZIP carries the approved plugins and the on-demand GraalJS installer.
# Its config.json comes from config.template.json of the shared payload;
# Java-installer-only files (config.template.json, README.java-installer.txt,
# uninstall.command) do not enter the Windows zip.
zip_dir() {
  local src="$1" out="$2" bdir="${3:-}"
  python3 - "$src" "$out" "$VER" "$bdir" "$repo_root/packaging/forbidden-cubism-jars.txt" <<'PYEOF'
import hashlib, json, os, stat, sys, zipfile
from pathlib import Path
src, out, ver = sys.argv[1], sys.argv[2], sys.argv[3]
bootstrap_dir = sys.argv[4] if len(sys.argv) > 4 and sys.argv[4] else ""
list_arg = sys.argv[5] if len(sys.argv) > 5 and sys.argv[5] else ""
EXCLUDED = {"config.template.json", "README.java-installer.txt", "uninstall.command"}
TIMESTAMP = (1980, 1, 1, 0, 0, 0)

def load_forbidden_cubism_jars():
    candidates = []
    if list_arg:
        candidates.append(Path(list_arg))
    if os.environ.get("TURBOISM_FORBIDDEN_CUBISM_JARS"):
        candidates.append(Path(os.environ["TURBOISM_FORBIDDEN_CUBISM_JARS"]))
    candidates.append(Path.cwd() / "packaging" / "forbidden-cubism-jars.txt")
    for parent in Path(src).resolve().parents:
        candidates.append(parent / "packaging" / "forbidden-cubism-jars.txt")
    for candidate in candidates:
        if candidate.is_file():
            names = {
                line.strip().lower()
                for line in candidate.read_text(encoding="utf-8").splitlines()
                if line.strip()
            }
            if not names:
                raise SystemExit(f"error: forbidden Cubism JAR list is empty: {candidate}")
            return names
    raise SystemExit("error: forbidden Cubism JAR list unavailable")

FORBIDDEN_CUBISM_JAR_BASENAMES = load_forbidden_cubism_jars()
def write_bytes(archive, name, data, mode):
    info = zipfile.ZipInfo(name, TIMESTAMP)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.create_system = 3
    info.external_attr = (mode & 0xFFFF) << 16
    archive.writestr(info, data)

with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    for root, dirs, files in os.walk(src):
        dirs.sort()
        for f in sorted(files):
            if f in EXCLUDED:
                continue
            full = os.path.join(root, f)
            arc = os.path.relpath(full, src).replace(os.sep, "/")
            if f.lower() in FORBIDDEN_CUBISM_JAR_BASENAMES:
                raise SystemExit(f"error: release ZIP source contains forbidden Cubism JAR: {arc}")
            write_bytes(z, arc, open(full, "rb").read(), stat.S_IMODE(os.stat(full).st_mode))
    names = set(z.namelist())
    if not any(name.startswith("plugins/") and name.endswith(".jar") for name in names):
        raise SystemExit("error: standard ZIP is missing plugin payload")
    config = os.path.join(src, "config.template.json")
    write_bytes(z, "config.json", open(config, "rb").read(), stat.S_IMODE(os.stat(config).st_mode))
    # Keep the installed variant compatible with existing update clients.
    installed_build = json.dumps({"schemaVersion": 1, "variant": "full", "version": ver}) + "\n"
    write_bytes(z, "installed-build.json", installed_build.encode("utf-8"), 0o644)
    if bootstrap_dir and os.path.isdir(bootstrap_dir):
        m_file = os.path.join(bootstrap_dir, "manifest.json")
        s_file = os.path.join(bootstrap_dir, "manifest.json.sig")
        if os.path.isfile(m_file) and os.path.isfile(s_file):
            write_bytes(z, "bootstrap/manifest.json", open(m_file, "rb").read(), 0o644)
            write_bytes(z, "bootstrap/manifest.json.sig", open(s_file, "rb").read(), 0o644)
PYEOF
}

zip_dir "$stage" "$dist/turboism-$VER.zip" "$bootstrap_bundle_dir"

# ---------- 4.5 SDK and annotation-processor developer artifacts ----------
# The standalone plugin development artifacts: the sdk jar shares the exact bytes of graal/lib in
# the release payload, and the event-processor jar comes from the same release build. Both attach
# to the GitHub Release under a stable file name, so an external plugin project consumes them directly.
mapfile -t sdk_jars < <(find "$stage/graal/lib" -maxdepth 1 -type f -name 'sdk-*.jar' | LC_ALL=C sort)
if [[ ${#sdk_jars[@]} -ne 1 || "$(basename "${sdk_jars[0]}")" != "sdk-$VER.jar" ]]; then
  echo "error: expected exactly one staged SDK JAR named sdk-$VER.jar under $stage/graal/lib" >&2
  exit 1
fi
cp "${sdk_jars[0]}" "$dist/turboism-sdk-$VER.jar"

if [[ "$SKIP_GRADLE" == "1" ]]; then
  # Accepts only the exact bytes of the previous candidate dist, even when another build/worktree artifact of the same version exists locally.
  if [[ -z "$preserved_event_processor" || ! -f "$preserved_event_processor" ]]; then
    echo "error: --skip-gradle requires the verified event-processor JAR already published in $dist" >&2
    exit 1
  fi
  cp -p "$preserved_event_processor" "$dist/turboism-event-processor-$VER.jar"
else
  wt_id="$(bash "$repo_root/scripts/dev/worktree-id.sh")"
  event_processor_jar="$repo_root/build/worktree/$wt_id/event-processor/libs/event-processor-$VER.jar"
  if [[ ! -f "$event_processor_jar" || -L "$event_processor_jar" ]]; then
    echo "error: expected built event-processor JAR named event-processor-$VER.jar at $event_processor_jar" >&2
    exit 1
  fi
  cp "$event_processor_jar" "$dist/turboism-event-processor-$VER.jar"
fi

# The sidecar records the bare file name only, so a download verifies with `sha256sum -c *.sha256` in the asset directory.
(
  cd "$dist"
  sha256sum "turboism-$VER.zip" > "turboism-$VER.zip.sha256"
  sha256sum "turboism-sdk-$VER.jar" > "turboism-sdk-$VER.jar.sha256"
  sha256sum "turboism-event-processor-$VER.jar" > "turboism-event-processor-$VER.jar.sha256"
)

# ---------- 5. NSIS installer ----------
if [[ "$SKIP_NSIS" == "1" ]]; then
  echo "[assemble] --skip-nsis: skip makensis"
else
  if ! command -v makensis >/dev/null 2>&1; then
    echo "error: makensis not found; run with --skip-nsis or install nsis" >&2
    exit 1
  fi
  # NSIS LicenseLangString requires a BOM to parse UTF-8 license text reliably;
  # UTF-8 Chinese without a BOM garbles under a non-UTF-8 ACP. Only makensis reads a BOM copy of
  # the EULA, and the source file, the BOM-free version the Java installer and ZIP use, keeps its bytes.
  mkdir -p "$generated/eula"
  for lang in en zh-Hans ja ko; do
    { printf '\xef\xbb\xbf'; cat "$repo_root/packaging/eula/EULA.$lang.txt"; } > "$generated/eula/EULA.$lang.txt"
  done
  # VIProductVersion needs a numeric x.y.z.w, so a version that cannot be derived from VER skips the version resource
  ver_numeric=""
  if [[ "$VER" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)(\.([0-9]+))?$ ]]; then
    ver_numeric="${BASH_REMATCH[1]}.${BASH_REMATCH[2]}.${BASH_REMATCH[3]}.${BASH_REMATCH[5]:-0}"
  elif [[ "$VER" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)-(0\.nightly\.[1-9][0-9]*|(alpha|beta|rc)\.(0|[1-9][0-9]*))$ ]]; then
    # Windows resources have only four 16-bit components; the complete build
    # identity remains in the string version and payload JARs, not a lossy counter.
    ver_numeric="${BASH_REMATCH[1]}.${BASH_REMATCH[2]}.${BASH_REMATCH[3]}.0"
  else
    echo "error: unsupported installer version: $VER" >&2
    exit 1
  fi
  nsis_args=(
    -WX
    -DVER="$VER"
    -DSTAGING_DIR="$stage"
    -DGENERATED_DIR="$generated"
    -DOUT_DIR="$dist"
    -DLICENSE_FILE="$repo_root/LICENSE"
    -DEULA_DIR="$generated/eula"
    -DICON_FILE="$repo_root/packaging/windows-installer/assets/turboism.ico"
  )
  if [[ -n "$ver_numeric" ]]; then
    nsis_args+=(-DVER_NUMERIC="$ver_numeric")
    echo "[assemble] VIProductVersion: $ver_numeric"
  fi
  if [[ -n "$bootstrap_bundle_dir" ]]; then
    nsis_args+=(-DBOOTSTRAP_RECEIPT_DIR="$bootstrap_bundle_dir")
    echo "[assemble] bootstrap receipt bundled: $bootstrap_bundle_dir"
  fi
  makensis "${nsis_args[@]}" "$generated/installer.nsi"
  (
    cd "$dist"
    sha256sum "TurboismInstaller-$VER.exe" > "TurboismInstaller-$VER.exe.sha256"
  )
fi

# ---------- Summary ----------
echo
echo "[assemble] Artifacts:"
find "$dist" -maxdepth 1 -type f -printf '  %f (%s bytes)\n' | LC_ALL=C sort
echo "[assemble] staging: $stage"
