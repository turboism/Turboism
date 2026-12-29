"""JDK Javadoc extraction and Python docstring formatting for generated SDK bindings."""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Any

from python_sdk_gen.constants import ROOT, to_snake_case
from python_sdk_gen.jvm_types import AdmittedMember, JvmType
from sdk_api_baseline_model import ClassInfo

JAVADOC_EXTRACTOR_SOURCE = ROOT / "scripts" / "sdk-api" / "java" / "SdkJavadocExtractor.java"
JAVADOC_EXTRACTOR_MAIN = "SdkJavadocExtractor"


def _resolve_jdk_executable(home: Path, name: str) -> Path | None:
    for filename in (name, f"{name}.exe"):
        candidate = home / "bin" / filename
        if candidate.is_file():
            return candidate
    return None


def _resolve_javadoc_jdk_home() -> Path:

    for env_var in (
        "TURBOISM_SDK_JAVADOC_JAVA_HOME",
        "TURBOISM_QUALITY_JAVA_HOME",
        "JAVA17_HOME",
        "JAVA_HOME",
    ):
        candidate = os.environ.get(env_var)
        if candidate and _resolve_jdk_executable(Path(candidate), "javac"):
            return Path(candidate)
    javac = shutil.which("javac")
    if javac:
        return Path(javac).resolve().parent.parent
    raise RuntimeError(
        "SDK Javadoc extraction requires a JDK 17+ toolchain with javac; "
        "set TURBOISM_SDK_JAVADOC_JAVA_HOME or JAVA_HOME"
    )


def extract_javadoc_catalog(
    sdk_source_dir: Path,
    catalog_output: Path | None = None,
) -> dict[str, Any]:
    """Run the JDK 17 DocTrees extractor over ``sdk_source_dir`` and return the parsed JSON catalog."""

    sources = sorted(sdk_source_dir.rglob("*.java"))
    if not sources:
        empty: dict[str, Any] = {
            "format": "turboism.sdk-javadoc-catalog.v1",
            "packages": {},
            "types": {},
            "methods": {},
            "fields": {},
        }
        if catalog_output is not None:
            catalog_output.parent.mkdir(parents=True, exist_ok=True)
            catalog_output.write_text(
                json.dumps(empty, indent=2, sort_keys=True) + "\n", encoding="utf-8"
            )
        return empty

    jdk_home = _resolve_javadoc_jdk_home()
    javac = _resolve_jdk_executable(jdk_home, "javac")
    java = _resolve_jdk_executable(jdk_home, "java")
    if javac is None or java is None:
        raise RuntimeError(f"Incomplete JDK at {jdk_home}: javac/java missing")

    with tempfile.TemporaryDirectory(prefix="turboism-sdk-javadoc-") as work:
        workdir = Path(work)
        classes_dir = workdir / "classes"
        classes_dir.mkdir()
        compile_proc = subprocess.run(
            [
                str(javac),
                "--release",
                "17",
                "-encoding",
                "UTF-8",
                "-d",
                str(classes_dir),
                str(JAVADOC_EXTRACTOR_SOURCE),
            ],
            capture_output=True,
            text=True,
            timeout=180,
        )
        if compile_proc.returncode != 0:
            raise RuntimeError(
                f"Failed to compile {JAVADOC_EXTRACTOR_SOURCE}: "
                f"{(compile_proc.stderr or compile_proc.stdout).strip()}"
            )

        list_file = workdir / "sources.txt"
        list_file.write_text(
            "".join(f"{src.resolve()}\n" for src in sources),
            encoding="utf-8",
        )
        out_json = catalog_output if catalog_output is not None else (workdir / "catalog.json")
        out_json.parent.mkdir(parents=True, exist_ok=True)
        run_proc = subprocess.run(
            [
                str(java),
                "-cp",
                str(classes_dir),
                JAVADOC_EXTRACTOR_MAIN,
                str(list_file),
                str(out_json),
            ],
            capture_output=True,
            text=True,
            timeout=300,
        )
        if run_proc.returncode != 0:
            raise RuntimeError(
                f"SdkJavadocExtractor failed (exit {run_proc.returncode}): "
                f"{(run_proc.stderr or run_proc.stdout).strip()}"
            )
        return json.loads(out_json.read_text(encoding="utf-8"))


def load_javadoc_catalog(path: Path) -> dict[str, Any]:
    """Load a pre-extracted JSON Javadoc catalog."""

    return json.loads(path.read_text(encoding="utf-8"))


def _escape_docstring_text(text: str) -> str:
    escaped = text.replace("\\", "\\\\").replace('"""', '\\"\\"\\"')
    if escaped.endswith('"'):
        escaped = escaped[:-1] + '\\"'
    return escaped


def _format_docstring_lines(text: str | None, indent: str) -> list[str]:
    if not text:
        return []
    cleaned = text.strip()
    if not cleaned:
        return []
    escaped = _escape_docstring_text(cleaned)
    raw_lines = escaped.splitlines()
    if len(raw_lines) == 1:
        return [f'{indent}"""{raw_lines[0]}"""']
    out = [f'{indent}"""{raw_lines[0]}']
    for line in raw_lines[1:]:
        out.append(f"{indent}{line}" if line else "")
    out.append(f'{indent}"""')
    return out


_ROOT_MODULE_DOCSTRING = """Python SDK for Turboism plugins and automation scripts.

The ``turboism`` package provides typed bindings organized into submodules such as
``turboism.plugin``, ``turboism.cubism``, ``turboism.event``, ``turboism.ui``,
``turboism.task``, and ``turboism.script``.

Top-level exports expose the core runtime helpers and SDK base classes shared by
both plugin entrypoints and standalone automation scripts:

- Runtime context and script arguments: ``active_context()``, ``script_args()``
- Atomic authoring batches: ``authoring_transaction()``, ``DeferredAuthoringTransaction``
- Event subscriptions: ``subscribe_event()``, ``register_event_subscribers()``
- Async futures, host streams, and shared numerical buffers: ``SdkFuture``,
  ``SdkInputStream``, ``SdkWritableStream``, ``SharedArrayView``
- SDK proxy and value base types: ``SdkObject``, ``ClosableSdkObject``, ``SdkRecord``,
  ``SdkEnum``, ``SdkEnumValue``, ``SdkException``"""

_ROOT_PUBLIC_BASE_EXPORTS: tuple[str, ...] = (
    "ClosableSdkObject",
    "SdkEnum",
    "SdkEnumValue",
    "SdkException",
    "SdkObject",
    "SdkRecord",
)

_ROOT_PUBLIC_RUNTIME_EXPORTS: tuple[str, ...] = (
    "DeferredAuthoringTransaction",
    "SdkFuture",
    "SdkInputStream",
    "SdkWritableStream",
    "SharedArrayView",
    "active_context",
    "authoring_transaction",
    "register_event_subscribers",
    "script_args",
    "subscribe_event",
)


def _format_module_docstring(mod_key: str, javadoc_catalog: dict[str, Any] | None) -> str:
    if not mod_key:
        return _ROOT_MODULE_DOCSTRING
    if javadoc_catalog:
        pkg_name = f"dev.turboism.sdk.{mod_key}"
        pkg_doc = (javadoc_catalog.get("packages") or {}).get(pkg_name)
        if isinstance(pkg_doc, dict):
            desc = (pkg_doc.get("description") or pkg_doc.get("summary") or "").strip()
            if desc:
                return desc
    return "Generated Pythonic Turboism SDK bindings."


def _format_class_docstring(
    cls: ClassInfo,
    javadoc_catalog: dict[str, Any] | None,
    *,
    is_rec: bool,
) -> str | None:
    if not javadoc_catalog:
        return None
    type_doc = (javadoc_catalog.get("types") or {}).get(cls.name)
    if not isinstance(type_doc, dict):
        return None
    sections: list[str] = []
    body = (type_doc.get("description") or type_doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    if is_rec and cls.attributes.record_components:
        raw_params = type_doc.get("params") or {}
        attr_lines: list[str] = []
        for comp in cls.attributes.record_components:
            pdesc = str(raw_params.get(comp.name, "")).strip()
            if pdesc:
                attr_lines.append(f"    {to_snake_case(comp.name)}: {pdesc}")
        if attr_lines:
            sections.append("Attributes:\n" + "\n".join(attr_lines))
    deprecated = str(type_doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _jvm_simple_type_name(jvm_type: JvmType | str) -> str:
    desc = jvm_type.descriptor if isinstance(jvm_type, JvmType) else str(jvm_type)
    if desc.startswith("["):
        return _jvm_simple_type_name(desc[1:]) + "[]"
    prim_map = {
        "Z": "boolean",
        "B": "byte",
        "C": "char",
        "S": "short",
        "I": "int",
        "J": "long",
        "F": "float",
        "D": "double",
        "V": "void",
    }
    if desc in prim_map:
        return prim_map[desc]
    if desc.startswith("L") and desc.endswith(";"):
        inner = desc[1:-1]
        return inner.rsplit("/", 1)[-1].rsplit("$", 1)[-1]
    return desc


def _source_simple_type_name(src_type: str) -> str:
    cleaned = src_type.strip()
    # Strip annotations and varargs
    if cleaned.endswith("..."):
        cleaned = cleaned[:-3].strip() + "[]"
    # Strip generic type arguments
    out: list[str] = []
    depth = 0
    for ch in cleaned:
        if ch == "<":
            depth += 1
        elif ch == ">":
            depth = max(0, depth - 1)
        elif depth == 0:
            out.append(ch)
    base = "".join(out).strip()
    arrays = ""
    while base.endswith("[]"):
        arrays += "[]"
        base = base[:-2].strip()
    return base.rsplit(".", 1)[-1] + arrays


def _format_field_docstring(
    owner_internal: str,
    java_field_name: str,
    javadoc_catalog: dict[str, Any] | None,
) -> str | None:
    if not javadoc_catalog:
        return None
    owner_fields = (javadoc_catalog.get("fields") or {}).get(owner_internal)
    if not isinstance(owner_fields, dict):
        return None
    field_doc = owner_fields.get(java_field_name)
    if not isinstance(field_doc, dict):
        return None
    sections: list[str] = []
    body = str(field_doc.get("description") or field_doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    deprecated = str(field_doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _match_method_doc_entry_for_sig(
    params: list[JvmType],
    param_names: list[str],
    candidates: list[dict[str, Any]],
) -> dict[str, Any] | None:
    if not candidates:
        return None
    arity = len(params)
    same_arity = [c for c in candidates if int(c.get("arity", -1)) == arity]
    if not same_arity:
        return candidates[0] if len(candidates) == 1 else None
    if len(same_arity) == 1:
        return same_arity[0]
    member_jvm_types = [_jvm_simple_type_name(pt) for pt in params]
    best: dict[str, Any] | None = None
    best_score = -1
    for cand in same_arity:
        score = 0
        cand_types = [_source_simple_type_name(t) for t in (cand.get("paramTypes") or [])]
        if cand_types == member_jvm_types:
            score += 100
        else:
            score += sum(2 for a, b in zip(cand_types, member_jvm_types, strict=False) if a == b)
        cand_names = [to_snake_case(str(n)) for n in (cand.get("paramNames") or [])]
        score += sum(1 for a, b in zip(cand_names, param_names, strict=False) if a == b)
        if score > best_score:
            best_score = score
            best = cand
    return best


def _match_method_doc_entry(
    member: AdmittedMember, candidates: list[dict[str, Any]]
) -> dict[str, Any] | None:
    return _match_method_doc_entry_for_sig(member.params, member.param_names, candidates)


def _lookup_method_doc_for_sig(
    *,
    owner_internal: str,
    java_name: str,
    params: list[JvmType],
    param_names: list[str],
    is_constructor: bool,
    class_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> dict[str, Any] | None:
    if not javadoc_catalog:
        return None
    methods_map = javadoc_catalog.get("methods") or {}

    visited: set[str] = set()
    queue = [owner_internal]
    while queue:
        owner = queue.pop(0)
        if owner in visited:
            continue
        visited.add(owner)
        owner_methods = methods_map.get(owner)
        if isinstance(owner_methods, dict):
            candidates = owner_methods.get(java_name)
            if isinstance(candidates, list) and candidates:
                matched = _match_method_doc_entry_for_sig(params, param_names, candidates)
                if matched is not None:
                    return matched
        if is_constructor:
            break
        cls_info = class_by_name.get(owner)
        if cls_info is not None:
            if cls_info.super_name and cls_info.super_name in class_by_name:
                queue.append(cls_info.super_name)
            for iface in cls_info.interfaces:
                if iface in class_by_name:
                    queue.append(iface)
    return None


def _lookup_method_doc(
    member: AdmittedMember,
    admitted_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> dict[str, Any] | None:
    return _lookup_method_doc_for_sig(
        owner_internal=member.owner_internal,
        java_name="<init>" if member.is_constructor else member.name,
        params=member.params,
        param_names=member.param_names,
        is_constructor=member.is_constructor,
        class_by_name=admitted_by_name,
        javadoc_catalog=javadoc_catalog,
    )


def _format_method_docstring(member: AdmittedMember, doc: dict[str, Any] | None) -> str | None:
    if not doc:
        return None
    sections: list[str] = []
    body = str(doc.get("description") or doc.get("summary") or "").strip()
    if body:
        sections.append(body)
    raw_params = doc.get("params") or {}
    if isinstance(raw_params, dict) and raw_params:
        doc_param_names = list(doc.get("paramNames") or [])
        arg_lines: list[str] = []
        if len(doc_param_names) == len(member.param_names):
            for jname, pyname in zip(doc_param_names, member.param_names, strict=False):
                pdesc = str(raw_params.get(jname, "")).strip()
                if pdesc:
                    arg_lines.append(f"    {pyname}: {pdesc}")
        else:
            for jname, pdesc in raw_params.items():
                cleaned = str(pdesc).strip()
                if cleaned:
                    arg_lines.append(f"    {to_snake_case(str(jname))}: {cleaned}")
        if arg_lines:
            sections.append("Args:\n" + "\n".join(arg_lines))
    returns = str(doc.get("returns") or "").strip()
    if returns and not member.is_constructor:
        sections.append(f"Returns:\n    {returns}")
    throws_list = doc.get("throws") or []
    if isinstance(throws_list, list) and throws_list:
        raise_lines: list[str] = []
        for item in throws_list:
            if isinstance(item, dict):
                exc_type = str(item.get("type") or "").strip()
                exc_desc = str(item.get("description") or "").strip()
                if exc_type and exc_desc:
                    raise_lines.append(f"    {exc_type}: {exc_desc}")
                elif exc_type:
                    raise_lines.append(f"    {exc_type}")
        if raise_lines:
            sections.append("Raises:\n" + "\n".join(raise_lines))
    deprecated = str(doc.get("deprecated") or "").strip()
    if deprecated:
        sections.append(f"Deprecated:\n    {deprecated}")
    return "\n\n".join(sections) if sections else None


def _format_overloaded_method_docstring(
    overloads: list[AdmittedMember],
    admitted_by_name: dict[str, ClassInfo],
    javadoc_catalog: dict[str, Any] | None,
) -> str | None:
    if not javadoc_catalog:
        return None
    docs: list[str] = []
    seen: set[str] = set()
    for m in overloads:
        doc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
        formatted = _format_method_docstring(m, doc)
        if formatted and formatted not in seen:
            seen.add(formatted)
            docs.append(formatted)
    if not docs:
        return None
    if len(docs) == 1:
        return docs[0]
    first_summary = docs[0].splitlines()[0]
    if all(d.splitlines()[0] == first_summary for d in docs):
        return docs[0]
    return "\n\n".join(docs)
