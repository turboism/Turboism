"""Host mapping externalization and Cubism adapter reflection guardrails."""

from __future__ import annotations

import json
import re
from pathlib import Path

from turboism_dev.java_source import (
    strip_java_comments as _strip_java_comments,
)
from turboism_dev.java_source import (
    strip_java_comments_and_strings as _strip_java_comments_and_strings,
)

from code_quality.common import (
    PLUGIN_ROOT,
    PRODUCTION_ROOTS,
    VALIDATION_GUARDRAIL_ALLOWLIST_PATH,
    VALIDATION_ROOT,
    QualityToolError,
    java_sources,
    load_validation_guardrail_allowlist,
)

ADAPTER_CUBISM_ROOT = "runtime/src/main/java/dev/turboism/adapter/cubism"
CORE_REFLECT_ROOT = "runtime/src/main/java/dev/turboism/core/reflect"
VALIDATION_REFLECT_ROOT = "validation/shared/src/dev/turboism/validation/shared/reflect"
ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH = (
    "scripts/test/adapter-reflection-guardrail-allowlist.json"
)
ADAPTER_DIRECT_REFLECTION_PATTERN = re.compile(
    r"\.\s*(getDeclaredMethod|getDeclaredMethods|getDeclaredField|getDeclaredFields|getMethod|getField|getDeclaredConstructor|getDeclaredConstructors|getConstructor|getMethods|getFields|getConstructors)\s*\("
)
ADAPTER_LEGACY_REFLECT_FACADE_PATTERN = re.compile(r"\b(?:ReflectAccess|ReflectHandles)\s*\.")
ADAPTER_CLASS_FOR_NAME_PATTERN = re.compile(r"\bClass\.forName\s*\(")
ADAPTER_METHOD_DECL_PATTERN = re.compile(r"\bMethod\s+([A-Za-z_][A-Za-z0-9_]*)\b")
ADAPTER_CTOR_DECL_PATTERN = re.compile(
    r"\bConstructor\s*(?:<[^>;]*>)?\s+([A-Za-z_][A-Za-z0-9_]*)\b"
)
ADAPTER_CLASS_VALUE_PATTERN = re.compile(r"\bClassValue\b")
ADAPTER_SYS_PROPERTIES_PATTERN = re.compile(r"\bSystem\.getProperties\s*\(")
ADAPTER_CUSTOM_CLASSLOADER_PATTERN = re.compile(r"\bextends\s+ClassLoader\b")
ADAPTER_WEAK_REFLECTION_CACHE_PATTERN = re.compile(
    r"Map\s*<\s*ClassLoader\b[^>]*SoftReference"
    r"|Map\s*<\s*ClassLoader\b[^>]*(?:Handles|Bridge|Api|Resolved|Binding|Method|Field|Constructor)[^>]*>[^;]*WeakHashMap"
    r"|Map\s*<\s*Class\s*<[^>]*>[^>]*>[^;]*WeakHashMap"
)


HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/host-mapping-guardrail-allowlist.json"
HOST_MAPPING_GENERATED_EXEMPT = frozenset(
    {
        "runtime/src/main/java/dev/turboism/mapping/verification/contract/ReviewedHostArtifacts.java",
        "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy/ReviewedReleaseTable.java",
    }
)
HOST_NON_OBFUSCATED_SHORT_SEGMENTS = frozenset({"ui", "gl", "io", "id", "Id", "GL", "Ok"})
HOST_NON_OBFUSCATED_SHORT_MEMBERS = HOST_NON_OBFUSCATED_SHORT_SEGMENTS | frozenset({"gc"})
HOST_STRING_LITERAL_PATTERN = re.compile(r'"((?:[^"\\]|\\.)*)"')
HOST_CLASS_REF_PATTERN = re.compile(
    r"(?:com[/.]live2d|jp[/.]live2d|jp[/.]noids)[/.][A-Za-z0-9_$/.-]+"
)
HOST_SHORT_OBFUSCATED_CLASS_PATTERN = re.compile(
    r"^[a-zA-Z]{1,2}(?:[/.][a-zA-Z]{1,2})+(?:\$[a-zA-Z0-9_]+)?$"
)
HOST_SHORT_JVM_DESCRIPTOR_CLASS_PATTERN = re.compile(
    r"L([a-zA-Z]{1,2}(?:/[a-zA-Z]{1,2})+(?:\$[a-zA-Z0-9_]+)?);"
)
HOST_STATIC_SHORT_STRING_CONST_PATTERN = re.compile(
    r"\b(?:static\s+final|final\s+static)\s+String\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*\"([a-zA-Z]{1,2})\"\s*;"
)
HOST_STATIC_SHORT_CLASS_CONST_PATTERN = re.compile(
    r"\b(?:static\s+final|final\s+static)\s+String\s+([A-Za-z_][A-Za-z0-9_]*)"
    r"\s*=\s*\"([a-zA-Z]{1,2}(?:[/.][a-zA-Z]{1,2})+(?:\$[a-zA-Z0-9_]+)?)\"\s*;"
)
HOST_SHORT_MEMBER_LITERAL_EXPR = re.compile(r'^"([a-zA-Z]{1,2})"$')
HOST_STATIC_MEMBER_STRING_CONST_PATTERN = re.compile(
    r'\b(?:static\s+final|final\s+static)\s+String\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*"([^"\\]+)"\s*;'
)
HOST_STANDARD_LIBRARY_MEMBER_NAMES = frozenset(
    {
        # Standard JDK / Collections / Swing / AWT / Reflection / Kotlin stdlib
        "add",
        "put",
        "remove",
        "get",
        "equals",
        "hashCode",
        "invoke",
        "call",
        "setAccessible",
        "repaint",
        "updateUI",
        "getJMenuBar",
        "getSelectedIndex",
        "getSelectedItem",
        "getWidth",
        "getHeight",
        "getName",
        "getType",
        "getSetter",
        "getFirst",
        "getSecond",
        "getValue",
        "isVisible",
        "setEnabled",
        "setSelected",
        "setModel",
        "dispose",
        "valueOf",
        "checkNotNullParameter",
        "invokeCleaner",
        "_value",
        "lock",
        "ENABLED",
        "theUnsafe",
        "INSTANCE",
        "Companion",
        # FlatLaf UI theme integration
        "registerCustomDefaultsSource",
        # JOGL OpenGL bindings
        "addGLEventListener",
        "removeGLEventListener",
        "display",
        "getSurfaceWidth",
        "getSurfaceHeight",
        "getGL",
        "isGL2GL3",
        "glBindBuffer",
        "glBindFramebuffer",
        "glBindTexture",
        "glBlitFramebuffer",
        "glBufferData",
        "glCheckFramebufferStatus",
        "glDeleteBuffers",
        "glDeleteFramebuffers",
        "glDeleteTextures",
        "glFramebufferTexture2D",
        "glGenBuffers",
        "glGenFramebuffers",
        "glGenTextures",
        "glGetError",
        "glGetIntegerv",
        "glMapBuffer",
        "glReadBuffer",
        "glReadPixels",
        "glTexImage2D",
        "glUnmapBuffer",
        "readPixelsToBufferedImage",
        # Log4j2 logging integration
        "getContext",
        "getConfiguration",
        "getRootLogger",
        "getAppenders",
        "removeAppender",
        "updateLoggers",
        "getLogger",
        "setLevel",
        "getLevel",
        "ALL",
        # JSONIC / serializer protocol conventions
        "prototype",
        "customValueOf",
        # JDOM XML factory/output integration
        "element",
        "attribute",
        "text",
        "cdata",
        "addContent",
        "setAttribute",
        "getAttributeValue",
        "getPrettyFormat",
        "setIndent",
        "setFormat",
        "output",
        "processingInstruction",
        # Third-party WebSocket interface protocol (org.java_websocket.WebSocket)
        "send",
        # Non-obfuscated public interop/plugin/shared helpers already audited
        "width",
        "height",
        "image",
        "getIndex",
        "getClippingMasks",
        "addUndoRedoListener",
        "setWeight",
        "updateMeshData",
        "getPositionsBuffer",
        "updateTexture",
        "getDrawable",
        "getImage",
    }
)
HOST_STRING_LITERAL_EXPR = re.compile(r'^"([^"\\]+)"$')
HOST_SIMPLE_IDENT_EXPR = re.compile(r"^(?:[A-Za-z_][A-Za-z0-9_]*\.)?([A-Za-z_][A-Za-z0-9_]*)$")
HOST_REFLECT_ACCESS_MEMBER_METHODS = (
    "declaredField",
    "optionalDeclaredField",
    "publicField",
    "optionalPublicField",
    "declaredMethod",
    "optionalDeclaredMethod",
    "publicMethod",
    "optionalPublicMethod",
    "findField",
    "readField",
    "findMethod",
    "tryInvokeZeroArg",
)
HOST_REFLECT_HANDLES_MEMBER_METHODS = (
    "readStaticField",
    "optionalReadStaticField",
    "zeroArgMember",
    "exactMember",
    "singleArgMember",
    "twoArgMember",
    "matchingMember",
    "nullableSetter",
    "declaredCandidates",
    "fieldReader",
    "enumParameterType",
    "method",
    "optionalMethod",
    "declaredMethod",
    "optionalDeclaredMethod",
    "declaredMethodUp",
    "optionalDeclaredMethodUp",
    "staticFieldGetter",
    "optionalStaticFieldGetter",
    "declaredFieldGetter",
    "optionalDeclaredFieldGetter",
    "declaredFieldSetter",
    "optionalDeclaredFieldSetter",
    "declaredFieldGetterUp",
    "optionalDeclaredFieldGetterUp",
    "declaredFieldSetterUp",
    "optionalDeclaredFieldSetterUp",
    "publicMethodByNameAndArity",
)
HOST_HANDLE_BINDER_MEMBER_METHODS = tuple(
    dict.fromkeys(
        HOST_REFLECT_ACCESS_MEMBER_METHODS
        + HOST_REFLECT_HANDLES_MEMBER_METHODS
        + (
            "declaredMethodMember",
            "optionalDeclaredMethodMember",
            "virtual",
            "staticCall",
            "getter",
            "setter",
            "field",
        )
    )
)
HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS = (
    "method",
    "declared",
    "declaredUp",
    "declaredByArity",
    "declaredField",
    "declaredFieldUp",
    "overloads",
    "declaredOverloads",
)
HOST_REFLECT_HANDLES_CLASS_METHODS = ("declaredZeroArgByReturnTypeName", "load")
HOST_HANDLE_BINDER_DESCRIPTOR_METHODS = ("construct",)
HOST_CLASS_CACHE_LOAD_METHODS = ("load", "optionalLoad")
HOST_REFLECTION_ARG0_CALL_PATTERN = re.compile(
    r"\b(?:getDeclaredMethod|getMethod|getDeclaredField|getField)\s*\("
)
HOST_REFLECTION_ARG1_CALL_PATTERN = re.compile(
    r"\b(?:findVirtual|findStatic|findGetter|findSetter|findStaticGetter|findStaticSetter|findVarHandle"
    r"|HostHandles\.(?:virtual|staticCall|getter|setter|field)"
    r"|HostHandleBinder\.(?:" + "|".join(HOST_HANDLE_BINDER_MEMBER_METHODS) + r")"
    r"|MethodHandleCache\.(?:" + "|".join(HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS) + r")"
    r"|ReflectAccess\.(?:" + "|".join(HOST_REFLECT_ACCESS_MEMBER_METHODS) + r")"
    r"|ReflectHandles\.(?:" + "|".join(HOST_REFLECT_HANDLES_MEMBER_METHODS) + r")"
    r"|tryOptional(?:Virtual|Static|Getter|Setter|Field|Interface|MethodReturnType))\s*\("
)
HOST_STRICT_BINDER_ARG1_CALL_PATTERN = re.compile(
    r"\b(?:HostHandles\.(?:virtual|staticCall|getter|setter|field)"
    r"|HostHandleBinder\.(?:" + "|".join(HOST_HANDLE_BINDER_MEMBER_METHODS) + r")"
    r"|MethodHandleCache\.(?:" + "|".join(HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS) + r")"
    r"|ReflectAccess\.(?:" + "|".join(HOST_REFLECT_ACCESS_MEMBER_METHODS) + r")"
    r"|ReflectHandles\.(?:" + "|".join(HOST_REFLECT_HANDLES_MEMBER_METHODS) + r"))\s*\("
)
HOST_ASM_MEMBER_CALL_PATTERN = re.compile(
    r"\b(?:visitMethodInsn|visitFieldInsn|MethodInsnNode|FieldInsnNode)\s*\("
)
HOST_ASM_TYPE_CALL_PATTERN = re.compile(r"\b(?:visitTypeInsn|TypeInsnNode)\s*\(")
HOST_CLASS_LOAD_ARG0_CALL_PATTERN = re.compile(
    r"(?:\b(?:Class\.forName|loadClass|findClass)"
    r"|(?<!HostHandles)\.\s*(?:" + "|".join(HOST_CLASS_CACHE_LOAD_METHODS) + r"))\s*\("
)
HOST_CLASS_LOAD_ARG1_CALL_PATTERN = re.compile(
    r"\b(?:HostHandles\.load|HostClassCache\.(?:"
    + "|".join(HOST_CLASS_CACHE_LOAD_METHODS)
    + r")|tryOptionalLoad"
    r"|(?:HostHandleBinder|ReflectHandles)\.(?:"
    + "|".join(HOST_REFLECT_HANDLES_CLASS_METHODS)
    + r"))\s*\("
)
HOST_EXTERNALIZED_API_PATTERN = re.compile(
    r"\b(?:TargetClassTable|HostSymbols|VerifiedMemberResolver|CubismVersion"
    r"|ReviewedReleaseTable|HostHandles|HostHandleBinder|MethodHandleCache|ReflectAccess|ReflectHandles|HostClassCache)\b"
)
HOST_ASM_VISITOR_CONTEXT_PATTERN = re.compile(
    r"\b(?:visitMethodInsn|visitFieldInsn|visitMethod|visitField|MethodInsnNode|FieldInsnNode|MethodNode|FieldNode)\b"
)
HOST_ASM_MEMBER_EQUALS_PATTERN = re.compile(
    r"\b(?P<lhs>[A-Za-z_][A-Za-z0-9_]*)\s*\.equals\s*\(\s*(?P<rhs>(?:[A-Za-z_][A-Za-z0-9_]*\.)?(?:mName|fName|methodName|fieldName|name))\s*\)"
    r"|\b(?P<rhs2>(?:[A-Za-z_][A-Za-z0-9_]*\.)?(?:mName|fName|methodName|fieldName|name))\s*\.equals\s*\(\s*(?P<lhs2>[A-Za-z_][A-Za-z0-9_]*)\s*\)"
    r"|\bObjects\.equals\s*\(\s*(?P<olhs>[A-Za-z_][A-Za-z0-9_]*)\s*,\s*(?P<orhs>(?:[A-Za-z_][A-Za-z0-9_]*\.)?(?:mName|fName|methodName|fieldName|name))\s*\)"
    r"|\bObjects\.equals\s*\(\s*(?P<orhs2>(?:[A-Za-z_][A-Za-z0-9_]*\.)?(?:mName|fName|methodName|fieldName|name))\s*,\s*(?P<olhs2>[A-Za-z_][A-Za-z0-9_]*)\s*\)"
)
HOST_VERSION_BRANCH_PATTERN = re.compile(
    r"\bcase\s+\"5\.\d+\.\d{2}\""
    r"|\.equals\s*\(\s*\"5\.\d+\.\d{2}\"\s*\)"
    r"|\"5\.\d+\.\d{2}\"\.equals\s*\("
    r"|\.startsWith\s*\(\s*\"5\.\d*"
)


def _load_host_mapping_allowlist(root: Path) -> dict[str, dict[str, object]]:
    allowlist_file = root / HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.exists():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise QualityToolError(
            f"{HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH} must contain an 'entries' object"
        )
    entries: dict[str, dict[str, object]] = {}
    for rel_path, meta in payload["entries"].items():
        if (
            not isinstance(rel_path, str)
            or not rel_path
            or not isinstance(meta, dict)
            or not isinstance(meta.get("category"), str)
            or not meta["category"].strip()
            or not isinstance(meta.get("rationale"), str)
            or not meta["rationale"].strip()
        ):
            raise QualityToolError(
                f"invalid allowlist entry in {HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        max_occurrences = meta.get("maxOccurrences")
        if max_occurrences is not None and (
            isinstance(max_occurrences, bool)
            or not isinstance(max_occurrences, int)
            or max_occurrences < 1
        ):
            raise QualityToolError(
                f"invalid maxOccurrences in {HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        entries[rel_path] = meta
    return entries


def _is_obfuscated_host_class_ref(ref: str) -> bool:
    parts = re.split(r"[/.]", ref)
    for idx, segment in enumerate(parts[2:], start=2):
        subparts = segment.split("$")
        is_last = idx == len(parts) - 1
        if is_last:
            outer = subparts[0]
            if (
                len(outer) <= 2
                and outer.isalpha()
                and outer not in HOST_NON_OBFUSCATED_SHORT_SEGMENTS
            ):
                return True
            if len(subparts) > 1 and any(
                len(inner) <= 2
                and inner.isalpha()
                and inner not in HOST_NON_OBFUSCATED_SHORT_SEGMENTS
                for inner in subparts[1:]
            ):
                return True
        else:
            if len(subparts[0]) == 1 and subparts[0].isalpha():
                return True
    return False


def _is_obfuscated_short_class_name(value: str) -> bool:
    if not HOST_SHORT_OBFUSCATED_CLASS_PATTERN.fullmatch(value):
        return False
    parts = re.split(r"[/.]", value)
    return not all(part.split("$", 1)[0] in HOST_NON_OBFUSCATED_SHORT_SEGMENTS for part in parts)


def _split_call_args(code: str, open_paren_index: int) -> list[str]:
    """Split top-level arguments of a parenthesized Java call starting at ``open_paren_index``."""
    args: list[str] = []
    start = open_paren_index + 1
    depth = 1
    i = start
    length = len(code)
    in_quote: str | None = None
    while i < length and depth > 0:
        ch = code[i]
        if in_quote is not None:
            if ch == "\\" and i + 1 < length:
                i += 2
                continue
            if ch == in_quote:
                in_quote = None
        elif ch in ('"', "'"):
            in_quote = ch
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                tail = code[start:i].strip()
                if tail or args:
                    args.append(tail)
                break
        elif ch == "," and depth == 1:
            args.append(code[start:i].strip())
            start = i + 1
        i += 1
    return args


def _resolve_short_member_arg(
    expr: str, short_member_consts: dict[str, str]
) -> tuple[str, str | None] | None:
    expr = expr.strip()
    lit = HOST_SHORT_MEMBER_LITERAL_EXPR.fullmatch(expr)
    if lit:
        val = lit.group(1)
        if val not in HOST_NON_OBFUSCATED_SHORT_MEMBERS:
            return (val, None)
        return None
    ident = HOST_SIMPLE_IDENT_EXPR.fullmatch(expr)
    if ident:
        name = ident.group(1)
        val = short_member_consts.get(name)
        if val is not None and val not in HOST_NON_OBFUSCATED_SHORT_MEMBERS:
            return (val, name)
    return None


def _resolve_short_class_arg(
    expr: str, short_class_consts: dict[str, str]
) -> tuple[str, str | None] | None:
    expr = expr.strip()
    lit = HOST_STRING_LITERAL_EXPR.fullmatch(expr)
    if lit:
        val = lit.group(1)
        if _is_obfuscated_short_class_name(val):
            return (val, None)
        return None
    ident = HOST_SIMPLE_IDENT_EXPR.fullmatch(expr)
    if ident:
        name = ident.group(1)
        val = short_class_consts.get(name)
        if val is not None and _is_obfuscated_short_class_name(val):
            return (val, name)
    return None


def _format_member_hit(label: str, member: str, const_name: str | None) -> str:
    if const_name is not None:
        return f"{label} {member!r} via constant {const_name}"
    return f"{label} {member!r}"


def _find_hardcoded_host_mappings(code_without_comments: str) -> list[tuple[int, str]]:
    """Return sorted (line_number, description) hits for hardcoded obfuscated host mappings."""
    hits: list[tuple[int, str]] = []
    has_live2d_class_literal = False

    short_member_consts: dict[str, str] = {}
    for const_match in HOST_STATIC_SHORT_STRING_CONST_PATTERN.finditer(code_without_comments):
        short_member_consts[const_match.group(1)] = const_match.group(2)

    short_class_consts: dict[str, str] = {}
    for const_match in HOST_STATIC_SHORT_CLASS_CONST_PATTERN.finditer(code_without_comments):
        if _is_obfuscated_short_class_name(const_match.group(2)):
            short_class_consts[const_match.group(1)] = const_match.group(2)

    for lit_match in HOST_STRING_LITERAL_PATTERN.finditer(code_without_comments):
        literal = lit_match.group(1)
        for ref_match in HOST_CLASS_REF_PATTERN.finditer(literal):
            ref = ref_match.group(0)
            has_live2d_class_literal = True
            if _is_obfuscated_host_class_ref(ref):
                line = code_without_comments.count("\n", 0, lit_match.start()) + 1
                hits.append((line, f"obfuscated host class literal {ref!r}"))
        for desc_match in HOST_SHORT_JVM_DESCRIPTOR_CLASS_PATTERN.finditer(literal):
            short_cls = desc_match.group(1)
            if _is_obfuscated_short_class_name(short_cls):
                line = code_without_comments.count("\n", 0, lit_match.start()) + 1
                hits.append((line, f"obfuscated short host descriptor {desc_match.group(0)!r}"))

    all_member_consts: dict[str, str] = {}
    for const_match in HOST_STATIC_MEMBER_STRING_CONST_PATTERN.finditer(code_without_comments):
        all_member_consts[const_match.group(1)] = const_match.group(2)

    for pattern, arg_idx in (
        (HOST_REFLECTION_ARG0_CALL_PATTERN, 0),
        (HOST_REFLECTION_ARG1_CALL_PATTERN, 1),
    ):
        for call_match in pattern.finditer(code_without_comments):
            args = _split_call_args(code_without_comments, call_match.end() - 1)
            if len(args) > arg_idx:
                resolved = _resolve_short_member_arg(args[arg_idx], short_member_consts)
                if resolved is not None:
                    member, const_name = resolved
                    line = code_without_comments.count("\n", 0, call_match.start()) + 1
                    hits.append(
                        (
                            line,
                            _format_member_hit(
                                "hardcoded obfuscated reflection member", member, const_name
                            ),
                        )
                    )

    for call_match in HOST_STRICT_BINDER_ARG1_CALL_PATTERN.finditer(code_without_comments):
        args = _split_call_args(code_without_comments, call_match.end() - 1)
        if len(args) <= 1:
            continue
        expr = args[1].strip()
        lit = HOST_STRING_LITERAL_EXPR.fullmatch(expr)
        const_name: str | None = None
        val: str | None = None
        if lit:
            val = lit.group(1)
        else:
            ident = HOST_SIMPLE_IDENT_EXPR.fullmatch(expr)
            if ident and ident.group(1) in all_member_consts:
                const_name = ident.group(1)
                val = all_member_consts[const_name]
        if val is None or len(val) <= 2:
            continue
        if "$" in val:
            line = code_without_comments.count("\n", 0, call_match.start()) + 1
            hits.append(
                (
                    line,
                    _format_member_hit("hardcoded Kotlin synthetic host member", val, const_name),
                )
            )
        elif val not in HOST_STANDARD_LIBRARY_MEMBER_NAMES and re.fullmatch(
            r"[A-Za-z_][A-Za-z0-9_]*", val
        ):
            line = code_without_comments.count("\n", 0, call_match.start()) + 1
            hits.append(
                (
                    line,
                    _format_member_hit("hardcoded host reflection member", val, const_name),
                )
            )

    for call_match in HOST_ASM_MEMBER_CALL_PATTERN.finditer(code_without_comments):
        args = _split_call_args(code_without_comments, call_match.end() - 1)
        line = code_without_comments.count("\n", 0, call_match.start()) + 1
        if len(args) > 1:
            resolved_cls = _resolve_short_class_arg(args[1], short_class_consts)
            if resolved_cls is not None:
                cls_val, const_name = resolved_cls
                hits.append(
                    (line, _format_member_hit("obfuscated short ASM owner", cls_val, const_name))
                )
        if len(args) > 2:
            resolved_mem = _resolve_short_member_arg(args[2], short_member_consts)
            if resolved_mem is not None:
                member, const_name = resolved_mem
                hits.append(
                    (
                        line,
                        _format_member_hit("hardcoded obfuscated ASM member", member, const_name),
                    )
                )

    for call_match in HOST_ASM_TYPE_CALL_PATTERN.finditer(code_without_comments):
        args = _split_call_args(code_without_comments, call_match.end() - 1)
        if len(args) > 1:
            resolved_cls = _resolve_short_class_arg(args[1], short_class_consts)
            if resolved_cls is not None:
                cls_val, const_name = resolved_cls
                line = code_without_comments.count("\n", 0, call_match.start()) + 1
                hits.append(
                    (line, _format_member_hit("obfuscated short ASM type", cls_val, const_name))
                )

    for pattern, arg_idx in (
        (HOST_CLASS_LOAD_ARG0_CALL_PATTERN, 0),
        (HOST_CLASS_LOAD_ARG1_CALL_PATTERN, 1),
    ):
        for call_match in pattern.finditer(code_without_comments):
            args = _split_call_args(code_without_comments, call_match.end() - 1)
            if len(args) > arg_idx:
                resolved_cls = _resolve_short_class_arg(args[arg_idx], short_class_consts)
                if resolved_cls is not None:
                    cls_val, const_name = resolved_cls
                    line = code_without_comments.count("\n", 0, call_match.start()) + 1
                    hits.append(
                        (
                            line,
                            _format_member_hit("obfuscated short host class", cls_val, const_name),
                        )
                    )

    if short_member_consts and HOST_ASM_VISITOR_CONTEXT_PATTERN.search(code_without_comments):
        for eq_match in HOST_ASM_MEMBER_EQUALS_PATTERN.finditer(code_without_comments):
            const_name = (
                eq_match.group("lhs")
                or eq_match.group("lhs2")
                or eq_match.group("olhs")
                or eq_match.group("olhs2")
            )
            if const_name and const_name in short_member_consts:
                member = short_member_consts[const_name]
                if member not in HOST_NON_OBFUSCATED_SHORT_MEMBERS:
                    line = code_without_comments.count("\n", 0, eq_match.start()) + 1
                    hits.append(
                        (
                            line,
                            _format_member_hit(
                                "hardcoded obfuscated ASM member comparison", member, const_name
                            ),
                        )
                    )

    has_externalized_host_api = bool(HOST_EXTERNALIZED_API_PATTERN.search(code_without_comments))
    if has_live2d_class_literal or has_externalized_host_api:
        for branch_match in HOST_VERSION_BRANCH_PATTERN.finditer(code_without_comments):
            line = code_without_comments.count("\n", 0, branch_match.start()) + 1
            hits.append(
                (line, f"version-dependent host mapping branch ({branch_match.group().strip()})")
            )

    hits.sort(key=lambda item: (item[0], item[1]))
    return hits


def check_host_mapping_externalization(root: Path) -> list[str]:
    """Fail closed if Java production sources hardcode obfuscated Cubism host mappings."""
    allowlist = _load_host_mapping_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        if relative_path in HOST_MAPPING_GENERATED_EXEMPT:
            continue
        code = _strip_java_comments(source.read_text(encoding="utf-8"))
        hits = _find_hardcoded_host_mappings(code)
        if not hits:
            continue
        if relative_path in allowlist:
            matched_allowlisted.add(relative_path)
            max_occurrences = allowlist[relative_path].get("maxOccurrences")
            if isinstance(max_occurrences, int):
                if len(hits) > max_occurrences:
                    failures.append(
                        f"hardcoded host mapping count ({len(hits)}) exceeds allowlisted "
                        f"maxOccurrences ({max_occurrences}) in {relative_path}; externalize "
                        "new mappings into JSON (target-classes/*.json or host-symbols.json)"
                    )
                elif len(hits) < max_occurrences:
                    failures.append(
                        f"stale host-mapping-guardrail allowlist maxOccurrences in "
                        f"{HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH}: {relative_path} has "
                        f"{len(hits)} occurrence(s), lower maxOccurrences from {max_occurrences}"
                    )
            continue
        line, detail = hits[0]
        failures.append(
            f"hardcoded host/obfuscation mapping ({detail}) in production source "
            f"(externalize into target-classes/*.json, host-symbols.json, or "
            f"scripts/verification-sources/): {relative_path}:{line}"
        )

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale host-mapping-guardrail allowlist entry (remove from "
            f"{HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )

    validation_allowlist = load_validation_guardrail_allowlist(root, "hostMapping")
    matched_validation: set[str] = set()
    for source in java_sources(root, VALIDATION_ROOT):
        relative_path = source.relative_to(root).as_posix()
        code = _strip_java_comments(source.read_text(encoding="utf-8"))
        hits = _find_hardcoded_host_mappings(code)
        if not hits:
            continue
        if relative_path in validation_allowlist:
            matched_validation.add(relative_path)
            max_occurrences = validation_allowlist[relative_path]["maxOccurrences"]
            if isinstance(max_occurrences, int):
                if len(hits) > max_occurrences:
                    failures.append(
                        f"validation hardcoded host mapping count ({len(hits)}) exceeds allowlisted "
                        f"maxOccurrences ({max_occurrences}) in {relative_path}; externalize "
                        "new mappings into validation/shared/probe-host-mappings.json"
                    )
                elif len(hits) < max_occurrences:
                    failures.append(
                        f"stale validation-guardrail allowlist maxOccurrences (hostMapping) in "
                        f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}: {relative_path} has "
                        f"{len(hits)} occurrence(s), lower maxOccurrences from {max_occurrences}"
                    )
            continue
        line, detail = hits[0]
        failures.append(
            f"hardcoded host/obfuscation mapping ({detail}) in validation probe "
            f"(externalize into validation/shared/probe-host-mappings.json): {relative_path}:{line}"
        )
    for rel_path in sorted(set(validation_allowlist) - matched_validation):
        failures.append(
            f"stale validation-guardrail allowlist entry (hostMapping; remove from "
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    return sorted(failures)


def _load_adapter_reflection_allowlist(root: Path) -> dict[str, dict]:
    allowlist_file = root / ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.is_file():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    entries = payload.get("entries", {})
    if not isinstance(entries, dict):
        raise QualityToolError(
            f"{ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH} must contain a JSON object 'entries'"
        )
    return entries


def _find_adapter_reflection_violations(code: str) -> list[tuple[int, str]]:
    """Return (1-based line, violation detail) for banned reflection/slot/loader patterns."""
    hits: list[tuple[int, str]] = []
    checks = (
        (
            ADAPTER_DIRECT_REFLECTION_PATTERN,
            lambda m: (
                f"direct reflection call '.{m.group(1)}(...)' (use dev.turboism.core.reflect.HostHandleBinder or VerifiedMemberResolver)"
            ),
        ),
        (
            ADAPTER_LEGACY_REFLECT_FACADE_PATTERN,
            lambda m: (
                f"legacy reflection facade '{m.group(0).strip()}' (use dev.turboism.core.reflect.HostHandleBinder)"
            ),
        ),
        (
            ADAPTER_CLASS_FOR_NAME_PATTERN,
            lambda m: (
                "direct Class.forName(...) call (use dev.turboism.core.reflect.HostClassCache)"
            ),
        ),
        (
            ADAPTER_CLASS_VALUE_PATTERN,
            lambda m: (
                "hand-rolled ClassValue cache (use dev.turboism.core.reflect.ReflectCaches.perClass)"
            ),
        ),
        (
            ADAPTER_WEAK_REFLECTION_CACHE_PATTERN,
            lambda m: (
                "hand-rolled WeakHashMap reflection cache (use dev.turboism.core.reflect.ReflectCaches.perClassLoader)"
            ),
        ),
        (
            ADAPTER_SYS_PROPERTIES_PATTERN,
            lambda m: (
                "direct System.getProperties() slot access (use dev.turboism.core.reflect.HostSlotRegistry)"
            ),
        ),
        (
            ADAPTER_CUSTOM_CLASSLOADER_PATTERN,
            lambda m: (
                "private extends ClassLoader subclass (use dev.turboism.core.reflect.HostAccessorFactory)"
            ),
        ),
    )
    for pattern, describe in checks:
        for match in pattern.finditer(code):
            line = code.count("\n", 0, match.start()) + 1
            hits.append((line, describe(match)))
    method_vars = {m.group(1) for m in ADAPTER_METHOD_DECL_PATTERN.finditer(code)}
    if method_vars:
        invoke_pat = re.compile(
            r"\b(?:" + "|".join(re.escape(v) for v in sorted(method_vars)) + r")\s*\.\s*invoke\s*\("
        )
        for match in invoke_pat.finditer(code):
            line = code.count("\n", 0, match.start()) + 1
            hits.append(
                (
                    line,
                    "direct Method.invoke(...) call (use dev.turboism.core.reflect.HostHandleBinder.invokeMethod or a bound MethodHandle)",
                )
            )
    ctor_vars = {m.group(1) for m in ADAPTER_CTOR_DECL_PATTERN.finditer(code)}
    if ctor_vars:
        ctor_pat = re.compile(
            r"\b(?:"
            + "|".join(re.escape(v) for v in sorted(ctor_vars))
            + r")\s*\.\s*newInstance\s*\("
        )
        for match in ctor_pat.finditer(code):
            line = code.count("\n", 0, match.start()) + 1
            hits.append(
                (
                    line,
                    "direct Constructor.newInstance(...) call (use dev.turboism.core.reflect.HostHandleBinder.newInstance or a bound MethodHandle)",
                )
            )
    hits.sort(key=lambda item: (item[0], item[1]))
    return hits


def check_adapter_reflection_guardrail(root: Path) -> list[str]:
    """Fail closed if production or plugin sources bypass dev.turboism.core.reflect."""
    allowlist = _load_adapter_reflection_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))
    core_reflect_prefix = f"{CORE_REFLECT_ROOT}/"

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        if relative_path.startswith(core_reflect_prefix):
            continue
        code = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        hits = _find_adapter_reflection_violations(code)
        if not hits:
            continue
        if relative_path in allowlist:
            matched_allowlisted.add(relative_path)
            max_occurrences = allowlist[relative_path].get("maxOccurrences")
            if isinstance(max_occurrences, int):
                if len(hits) > max_occurrences:
                    failures.append(
                        f"adapter-reflection-guardrail violation count ({len(hits)}) exceeds "
                        f"allowlisted maxOccurrences ({max_occurrences}) in {relative_path}"
                    )
                elif len(hits) < max_occurrences:
                    failures.append(
                        f"stale adapter-reflection-guardrail allowlist maxOccurrences in "
                        f"{ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH}: {relative_path} has "
                        f"{len(hits)} occurrence(s), lower maxOccurrences from {max_occurrences}"
                    )
            continue
        line, detail = hits[0]
        failures.append(f"adapter reflection guardrail: {detail}: {relative_path}:{line}")

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale adapter-reflection-guardrail allowlist entry (remove from "
            f"{ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )

    validation_allowlist = load_validation_guardrail_allowlist(root, "reflection")
    validation_reflect_prefix = f"{VALIDATION_REFLECT_ROOT}/"
    matched_validation: set[str] = set()
    for source in java_sources(root, VALIDATION_ROOT):
        relative_path = source.relative_to(root).as_posix()
        if relative_path.startswith(validation_reflect_prefix):
            continue
        code = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        hits = _find_adapter_reflection_violations(code)
        if not hits:
            continue
        if relative_path in validation_allowlist:
            matched_validation.add(relative_path)
            max_occurrences = validation_allowlist[relative_path]["maxOccurrences"]
            if isinstance(max_occurrences, int):
                if len(hits) > max_occurrences:
                    failures.append(
                        f"validation reflection violation count ({len(hits)}) exceeds "
                        f"allowlisted maxOccurrences ({max_occurrences}) in {relative_path}"
                    )
                elif len(hits) < max_occurrences:
                    failures.append(
                        f"stale validation-guardrail allowlist maxOccurrences (reflection) in "
                        f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}: {relative_path} has "
                        f"{len(hits)} occurrence(s), lower maxOccurrences from {max_occurrences}"
                    )
            continue
        line, detail = hits[0]
        failures.append(f"validation reflection guardrail: {detail}: {relative_path}:{line}")
    for rel_path in sorted(set(validation_allowlist) - matched_validation):
        failures.append(
            f"stale validation-guardrail allowlist entry (reflection; remove from "
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    return sorted(failures)
