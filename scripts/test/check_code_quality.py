#!/usr/bin/env python3
"""Reject undocumented public API, retired naming, direct EDT waits, and
literal control characters.

Six rules, all fail-closed:

1. Every publicly reachable type and every non-``@Override`` public method in the production
   roots carries Javadoc, decided by the JDK compiler tree API (``JavacTask.parse`` +
   ``DocTrees``) rather than line patterns: interface-implicit ``public``/``default``/``static``
   methods and nested public types count, ordinary block comments and string literals do not,
   and ``@Override`` implementations inherit their supertype documentation and are exempt.
   The scan needs a full JDK 17 toolchain and fails closed when one is unavailable or a
   source file cannot be parsed.
2. No production type name (file name or declared class/interface/enum/record name)
   encodes a Cubism version. Versions are declared as data so that no type can quietly
   mean "the other version".
3. No retired governance token (``m14``/``m15``) survives in ``compatibility/cubism/`` asset filenames.
4. Runtime production code never calls ``invokeAndWait`` directly: synchronous EDT handoffs go
   through ``EdtDispatch`` so an interrupted or timed-out caller can never leave a queued
   mutation behind to run after the caller already reported failure. The token is banned
   outright (comments included) except inside ``EdtDispatch`` itself.
5. No literal C0 control character (bytes other than ``\\t``, ``\\n``, ``\\r``) appears in a
   scanned source file. A raw control byte in a string literal is invisible in review and
   diffs; spell it as an escape sequence instead.
6. Every license/startup/version-warning answer goes through
   ``dev.turboism.validation.NativeFreeStartup``: a forked responder once left the
   user-authorized PRO trial confirm unanswered and cancelled the newer-file gate, so any
   source that both names an audited startup prompt and carries a UI actuation primitive
   (doClick, option-pane setValue, synthetic keys, Robot, window dispatch, dispose) is
   rejected unless it is the responder itself or a documented exception.

Usage: check_code_quality.py [repo-root] [--rules RULE[,RULE...]] [--report]
"""

from __future__ import annotations

import argparse
import ast
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
_SDK_API_DIR = str(Path(__file__).resolve().parents[1] / "sdk-api")
if _SDK_API_DIR not in sys.path:
    sys.path.insert(0, _SDK_API_DIR)
from sdk_api_compat_bridge import resolve_python_plugin_cli_files, resolve_python_runtime_files
from turboism_dev.plugin_sources import iter_plugin_main_java_files

PRODUCTION_ROOTS = (
    "sdk/src/main/java",
    "runtime/src/main/java",
    # Build-time review tooling compiled in :runtime but excluded from the runtime JAR. It is
    # production source for the CLI lanes, so it keeps Javadoc and naming coverage.
    "runtime/src/tooling/java",
    "bootstrap/src/main/java",
    "core/contract/src/main/java",
    "core/persistence/src/main/java",
    "core/compatibility-policy/src/main/java",
    "core/event-processor/src/main/java",
    # Generated verification manifests/contracts are authored as templates here;
    # scanning them keeps Javadoc and naming coverage on the production source
    # of truth instead of the byte-identical build output.
    "scripts/verification-sources/templates",
)
PLUGIN_ROOT = "plugins"

SOURCE_SCAN_ROOTS = PRODUCTION_ROOTS + (
    PLUGIN_ROOT,
    "runtime/src/test/java",
    # Runtime test fixtures (`dev.turboism.testkit`) are consumed by :testing:integration-tests
    # tests too, so they carry the same rules as the test trees they serve.
    "runtime/src/testFixtures/java",
    "core/persistence/src/test/java",
    "core/compatibility-policy/src/test/java",
    "bootstrap/src/test/java",
    "testing/integration-tests/src/test/java",
)

RETIRED_ASSET_TOKENS = ("m14", "m15")
ASSET_ROOT = "compatibility/cubism"

# Synchronous EDT dispatch is centralized in EdtDispatch (and exposed to plugins via
# UiScheduler.callOnUiThread / runUiTeardown) so interrupt/timeout abandonment is provable.
# The unqualified token is banned in runtime and plugin production sources (after stripping
# comments and string/char literals) outside the dispatcher itself; invokeLater posts do not
# block and stay legal.
EDT_DISPATCH_SCAN_ROOT = "runtime/src/main/java"
EDT_DISPATCH_EXEMPT = "runtime/src/main/java/dev/turboism/ui/host/EdtDispatch.java"
EDT_DISPATCH_TOKEN = re.compile(r"\binvokeAndWait\b")

# All legacy m14/m15 DRAFT mapping-pack files have been retired into draft-src/.
GRANDFATHERED_ASSETS: tuple[str, ...] = ()

# A Cubism version fused into a type name appears as a digit run shaped like the governed
# versions: "52"/"53" encode major.minor and may be followed by a one- or two-digit patch
# ("520", "5203", "5302", "5303"). Runs of other shapes are not version claims and stay
# legal: non-52/53 minors (v55, Moc500, Sha256), digit runs longer than four digits
# (Manifest52030Overflow), and runs not starting with 5 (Point2, M12ReadSnapshotSource).
# A bare "52"/"53" still counts even at the end of a name -- it is the exact major.minor
# shape, so a Vector53-style suffix remains flagged by design.
CUBISM_VERSION_TOKEN = re.compile(r"(?<!\d)5[23]\d{0,2}(?!\d)")

# Type declarations are matched after stripping comments and string/char literals so only
# real class/interface/enum/record names count (mirrors the Gradle-side stripping rules).
JAVA_TYPE_DECLARATION = re.compile(
    r"\b(?:class|interface|enum|record|@interface)\s+([A-Za-z_$][\w$]*)"
)


def _strip_java_comments_and_strings(source: str) -> str:
    """Blank out // and /* */ comments plus string/text-block/char literals, preserving newlines."""
    output = []
    state = "code"
    escaped = False
    index = 0
    length = len(source)
    while index < length:
        character = source[index]
        if state == "code":
            if source.startswith("//", index):
                output.append(" ")
                state = "line"
                index += 2
            elif source.startswith("/*", index):
                output.append(" ")
                state = "block"
                index += 2
            elif source.startswith('"""', index):
                output.append(" ")
                state = "text_block"
                escaped = False
                index += 3
            elif character == '"':
                output.append(" ")
                state = "string"
                escaped = False
                index += 1
            elif character == "'":
                output.append(" ")
                state = "char"
                escaped = False
                index += 1
            else:
                output.append(character)
                index += 1
        elif state == "line":
            if character == "\n":
                output.append("\n")
                state = "code"
            index += 1
        elif state == "block":
            if source.startswith("*/", index):
                output.append(" ")
                state = "code"
                index += 2
            else:
                if character == "\n":
                    output.append("\n")
                index += 1
        elif state == "text_block":
            if character == "\\" and not escaped:
                escaped = True
                index += 1
            elif escaped:
                if character == "\n":
                    output.append("\n")
                escaped = False
                index += 1
            elif source.startswith('"""', index):
                output.append(" ")
                state = "code"
                index += 3
            else:
                if character == "\n":
                    output.append("\n")
                index += 1
        else:
            closing = '"' if state == "string" else "'"
            if character == "\\" and not escaped:
                escaped = True
                index += 1
            elif escaped:
                if character == "\n":
                    output.append("\n")
                escaped = False
                index += 1
            elif character == closing:
                output.append(" ")
                state = "code"
                index += 1
            elif character == "\n":
                output.append("\n")
                state = "code"
                index += 1
            else:
                index += 1
    return "".join(output)


ALL_RULES = (
    "javadoc",
    "javadoc-constructors",
    "javadoc-members",
    "javadoc-tags",
    "javadoc-packages",
    "naming",
    "assets",
    "edt-dispatch",
    "controlchars",
    "startup-dialogs",
    "no-timers",
    "shared-utils",
    "host-mapping-externalization",
    "adapter-reflection-guardrail",
    "python-runtime-docstrings",
    "validation-catalog",
)

ADAPTER_CUBISM_ROOT = "runtime/src/main/java/dev/turboism/adapter/cubism"
CORE_REFLECT_ROOT = "runtime/src/main/java/dev/turboism/core/reflect"
ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH = (
    "scripts/test/adapter-reflection-guardrail-allowlist.json"
)
ADAPTER_DIRECT_REFLECTION_PATTERN = re.compile(
    r"\.\s*(getDeclaredMethod|getDeclaredField|getMethod|getField|getDeclaredConstructor|getConstructor)\s*\("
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

PYTHON_RUNTIME_PATH = "scripts/python_sdk_template/_runtime.py"
PYTHON_PLUGIN_CLI_PATH = "scripts/python_sdk_template/plugin_cli.py"
PYTHON_SDK_GENERATOR_PATH = "scripts/generate_python_sdk.py"
PYTHON_SDK_GENERATOR_PKG_DIR = "scripts/python_sdk_gen"

# Obfuscated Cubism/Noids class/method/field names and version-dependent host mappings must be
# externalized into JSON (target-classes/*.json, host-symbols.json, or scripts/verification-sources/)
# rather than hardcoded in Java. Any legacy exception must be explicitly recorded in
# HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH; stale or underutilized entries fail closed.
HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/host-mapping-guardrail-allowlist.json"
HOST_MAPPING_GENERATED_EXEMPT = frozenset(
    {
        "runtime/src/main/java/dev/turboism/mapping/verification/ReviewedHostArtifacts.java",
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
        "getGL",
        "isGL2GL3",
        "glBindBuffer",
        "glBufferData",
        "glDeleteBuffers",
        "glGenBuffers",
        "glGetIntegerv",
        "glMapBuffer",
        "glReadPixels",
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
    r"|ReflectAccess\.(?:" + "|".join(HOST_REFLECT_ACCESS_MEMBER_METHODS) + r")"
    r"|ReflectHandles\.(?:" + "|".join(HOST_REFLECT_HANDLES_MEMBER_METHODS) + r")"
    r"|tryOptional(?:Virtual|Static|Getter|Setter|Field|Interface|MethodReturnType))\s*\("
)
HOST_STRICT_BINDER_ARG1_CALL_PATTERN = re.compile(
    r"\b(?:HostHandles\.(?:virtual|staticCall|getter|setter|field)"
    r"|HostHandleBinder\.(?:" + "|".join(HOST_HANDLE_BINDER_MEMBER_METHODS) + r")"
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
    r"|ReviewedReleaseTable|HostHandles|HostHandleBinder|ReflectAccess|ReflectHandles|HostClassCache)\b"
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

# Production code must be event-driven rather than timer- or polling-loop-driven, because
# periodic timers and sleep loops can cause time-complexity blowups on large Cubism projects.
# Any narrow unavoidable exception (animations, single-shot UI debounce, or OS/host boundaries)
# must be explicitly documented in TIMER_GUARDRAIL_ALLOWLIST_PATH; stale entries fail closed.
TIMER_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/timer-guardrail-allowlist.json"
SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/shared-utils-guardrail-allowlist.json"
FORBIDDEN_ATOMIC_MOVE_PATTERN = re.compile(r"\bStandardCopyOption\.ATOMIC_MOVE\b")
FORBIDDEN_DELETE_RECURSIVELY_DECL_PATTERN = re.compile(
    r"\b(?:void|boolean)\s+(deleteRecursively[A-Za-z0-9_]*)\s*\([^)]*\)[^{;]*\{"
)
DELEGATING_RECURSIVE_DELETE_PATTERN = re.compile(
    r"\b(?:RecursiveDeletes\.(?:delete|deleteQuietly)|ProtectedExportStaging\.deleteRecursively)\s*\("
)
FORBIDDEN_SHA256_PATTERN = re.compile(r"\bMessageDigest\.getInstance\s*\(")
FORBIDDEN_JSON_PARSER_TYPE_PATTERN = re.compile(
    r"\b(?:class|record)\s+(?:Json(?:Parser|Reader|Lexer|Scanner|Tokenizer))\b"
)
FORBIDDEN_JSON_PARSER_METHOD_PATTERNS = (
    re.compile(r"\b(?:parseObject|readObject)\s*\("),
    re.compile(r"\b(?:parseArray|readArray)\s*\("),
    re.compile(r"\b(?:parseValue|readValue)\s*\("),
    re.compile(r"\b(?:parseString|readString)\s*\("),
)
FORBIDDEN_TIMER_PATTERN = re.compile(
    r"\bjavax\.swing\.Timer\b"
    r"|\bjava\.util\.Timer\b"
    r"|\bnew\s+(?:javax\.swing\.|java\.util\.)?Timer\s*\("
    r"|\.scheduleAtFixedRate\s*\("
    r"|\.scheduleWithFixedDelay\s*\("
    r"|\.schedule\s*\((?=\s*[^)\s])"
    r"|\bRuntimeThreads\.serialTimer\s*\("
    r"|\bThread\.sleep\s*\("
    r"|\bTimeUnit\.[A-Z_]+\.sleep\s*\("
    r"|\bCompletableFuture\.delayedExecutor\s*\("
    r"|\bExecutors\.newSingleThreadScheduledExecutor\s*\("
    r"|\bExecutors\.newScheduledThreadPool\s*\("
    r"|\bScheduledThreadPoolExecutor\b"
    r"|\bLockSupport\.parkNanos\s*\("
    r"|\.wait\s*\((?=\s*[^)\s])"
)
PYTHON_TIMER_RUNTIME_ROOT = "scripts/python_sdk_template"
PYTHON_TIMER_EXCLUDED_PLUGIN_DIRS = frozenset(
    {
        "build",
        ".gradle",
        ".git",
        "__pycache__",
        "node_modules",
        "prototypes",
        "fixtures",
        "selfcheck",
        "regression-src",
        "isolationFixtures",
        "artwork",
        "tests",
        "test",
        "scripts",
    }
)
PYTHON_FORBIDDEN_TIMER_ATTRS: dict[str, frozenset[str]] = {
    "time": frozenset({"sleep"}),
    "asyncio": frozenset({"sleep"}),
    "threading": frozenset({"Timer"}),
    "sched": frozenset({"scheduler"}),
}

# License/startup/version-warning answering has exactly one audited implementation,
# dev.turboism.validation.NativeFreeStartup. A file is suspect only when it both names an
# audited prompt and carries a UI actuation primitive: holding prompt fixture text (self
# checks, triage fixtures) or clicking unrelated dialogs stays legal. The signature phrases
# are taken from the observed native prompts; the actuation set covers every way a responder
# could press or dismiss a control (button click, option-pane value, synthetic keys, Robot,
# event dispatch, window dispose).
STARTUP_DIALOG_SCAN_ROOTS = (
    "validation",
    "testing",
    PLUGIN_ROOT,
    "runtime/src",
    "sdk/src",
    "bootstrap/src",
    "buildSrc",
)
STARTUP_DIALOG_SIGNATURE = re.compile(
    r"Start as FREE version|Start PRO Version|newer version|"
    r"new version has been released|News and Release Notes|"
    r"limited period of 42 days|Trial license will expire|"
    r"Parameters allowed per object|meeting the restrictions|"
    r"AnnouncementDialog|appCtrlImpl\.ui\.dialog\.a"
)
STARTUP_DIALOG_ACTUATION = re.compile(
    r"\bdoClick\b|\.setValue\(|keyPress|keyRelease|VK_ENTER|VK_ESCAPE|"
    r"\bRobot\b|dispatchEvent|\.dispose\(\)|setVisible\(false\)"
)
STARTUP_DIALOG_EXEMPT = (
    # The single audited responder itself.
    "validation/shared/src/dev/turboism/validation/NativeFreeStartup.java",
    # Close-path discard responder: the news markers only identify the Home window it must
    # ignore while closing the host; its clicks answer task-owned save prompts at close.
    "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/WindowsHistoryNativeUiHostClose.java",
)

# Tab, LF and CR are the only control bytes legitimate in text sources; the rest must be
# written as escape sequences so they stay visible in review.
CONTROL_CHAR_PATTERN = re.compile(rb"[\x00-\x08\x0b\x0c\x0e-\x1f]")
CONTROL_CHAR_JAVA_ROOTS = SOURCE_SCAN_ROOTS + ("buildSrc/src/main/java",)

# The Javadoc type/method backlog is closed and held at zero, so any undocumented public type or
# non-@Override public method fails immediately. Depth checks (constructors, enum constants and
# public fields, @param/@return tags, and package-info.java overviews) carry per-module
# non-increasing ratchet ceilings so :sdk, core/*, and :bootstrap stay strictly at zero, and
# :runtime package-info coverage is closed at zero. Legacy :runtime depth backlogs are split
# further into per-subdomain non-increasing ceilings so each subdomain can burn down independently.
#
# Exit mechanism: once every ceiling in JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN,
# JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN, and JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN
# reaches 0, remove the transitional `turboismJavadoc` relaxation block from
# `runtime/build.gradle.kts` so :runtime inherits `-Xdoclint:all -Xwerror` from
# `turboism.java-conventions`.
JAVADOC_BACKLOG_MAXIMUM = 0
JAVADOC_MODULES = ("sdk", "core", "bootstrap", "runtime", "plugins", "scripts")
RUNTIME_JAVADOC_NAMED_SUBDOMAINS = (
    "adapter",
    "ui",
    "core",
    "exportsettings",
    "pluginmanagement",
    "update",
    "config",
    "mapping",
    "kernel",
    "runtime",
    "script",
)
RUNTIME_JAVADOC_SUBDOMAINS = (*RUNTIME_JAVADOC_NAMED_SUBDOMAINS, "other")

JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}
JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}
JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}

JAVADOC_PLUGIN_BACKLOG_PATH = Path(__file__).resolve().parent / "javadoc-plugin-backlog.json"


def _load_plugin_javadoc_backlogs() -> tuple[
    dict[str, int], dict[str, int], dict[str, int], dict[str, int]
]:
    """Loads per-plugin Javadoc depth and package-info ceilings from javadoc-plugin-backlog.json."""
    if not JAVADOC_PLUGIN_BACKLOG_PATH.is_file():
        return {}, {}, {}, {}
    payload = json.loads(JAVADOC_PLUGIN_BACKLOG_PATH.read_text(encoding="utf-8"))
    plugins = payload.get("plugins") or {}
    constructors: dict[str, int] = {}
    members: dict[str, int] = {}
    tags: dict[str, int] = {}
    packages: dict[str, int] = {}
    for plugin_key, entry in sorted(plugins.items()):
        constructors[str(plugin_key)] = int(entry.get("constructors", 0))
        members[str(plugin_key)] = int(entry.get("members", 0))
        tags[str(plugin_key)] = int(entry.get("tags", 0))
        packages[str(plugin_key)] = int(entry.get("packages", 0))
    return constructors, members, tags, packages


(
    JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN,
) = _load_plugin_javadoc_backlogs()

JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN.values()),
    "scripts": 1,
}
JAVADOC_MEMBER_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN.values()),
    "scripts": 540,
}
JAVADOC_TAG_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN.values()),
    "scripts": 23,
}
JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": 0,
    "plugins": sum(JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN.values()),
    "scripts": 2,
}

JAVADOC_CONSTRUCTOR_BACKLOG_MAXIMUM = sum(JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE.values())
JAVADOC_MEMBER_BACKLOG_MAXIMUM = sum(JAVADOC_MEMBER_BACKLOG_BY_MODULE.values())
JAVADOC_TAG_BACKLOG_MAXIMUM = sum(JAVADOC_TAG_BACKLOG_BY_MODULE.values())
JAVADOC_PACKAGE_INFO_BACKLOG_MAXIMUM = sum(JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE.values())

JAVADOC_SCAN_RULES = (
    "javadoc",
    "javadoc-constructors",
    "javadoc-members",
    "javadoc-tags",
    "javadoc-packages",
)

RATCHET_CONSTANTS = {
    "javadoc": "JAVADOC_BACKLOG_MAXIMUM",
    "javadoc-constructors": "JAVADOC_CONSTRUCTOR_BACKLOG_MAXIMUM",
    "javadoc-members": "JAVADOC_MEMBER_BACKLOG_MAXIMUM",
    "javadoc-tags": "JAVADOC_TAG_BACKLOG_MAXIMUM",
    "javadoc-packages": "JAVADOC_PACKAGE_INFO_BACKLOG_MAXIMUM",
}

RATCHET_MODULE_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": (
        "JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE",
        JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE,
    ),
    "javadoc-members": (
        "JAVADOC_MEMBER_BACKLOG_BY_MODULE",
        JAVADOC_MEMBER_BACKLOG_BY_MODULE,
    ),
    "javadoc-tags": (
        "JAVADOC_TAG_BACKLOG_BY_MODULE",
        JAVADOC_TAG_BACKLOG_BY_MODULE,
    ),
    "javadoc-packages": (
        "JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE",
        JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE,
    ),
}

RATCHET_RUNTIME_SUBDOMAIN_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": (
        "JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN,
    ),
    "javadoc-members": (
        "JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN,
    ),
    "javadoc-tags": (
        "JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN,
    ),
}

RATCHET_PLUGIN_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": ("constructors", JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN),
    "javadoc-members": ("members", JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN),
    "javadoc-tags": ("tags", JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN),
    "javadoc-packages": ("packages", JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN),
}

DOCLINT_RELAXATION_RE = re.compile(r'doclintGroups\.set\(\s*"([^"]+)"\s*\)')

JAVADOC_KIND_TO_RULE = {
    "type": "javadoc",
    "method": "javadoc",
    "constructor": "javadoc-constructors",
    "enum-constant": "javadoc-members",
    "field": "javadoc-members",
    "param": "javadoc-tags",
    "return": "javadoc-tags",
    "package-info": "javadoc-packages",
}


def java_sources(root: Path, relative: str) -> list[Path]:
    base = root / relative
    if not base.exists():
        return []
    if relative == PLUGIN_ROOT:
        return sorted(p for p in base.rglob("*.java") if "/src/main/" in p.as_posix())
    return sorted(base.rglob("*.java"))


class QualityToolError(Exception):
    """A required verification tool could not produce a trustworthy result."""


# The Javadoc rule is enforced by scripts/test/java/JavadocPublicApiScan.java, a JDK-only
# helper run through the JDK 17 toolchain resolved below. It is build tooling, never a
# product dependency.
JAVADOC_HELPER = Path(__file__).resolve().parent / "java" / "JavadocPublicApiScan.java"
JAVADOC_HELPER_MAIN = "JavadocPublicApiScan"
JAVADOC_HELPER_TIMEOUT_SECONDS = 600
JAVADOC_COMPILE_TIMEOUT_SECONDS = 180


def _jdk_executable(home: Path, name: str) -> Path | None:
    """Resolves a JDK tool, accepting the Windows .exe suffix."""
    for filename in (name, f"{name}.exe"):
        candidate = home / "bin" / filename
        if candidate.is_file():
            return candidate
    return None


def _jdk_home() -> Path:
    """Resolves the JDK 17+ home used for the Javadoc scan; prefers the toolchain Gradle wires in."""
    for variable in ("TURBOISM_QUALITY_JAVA_HOME", "JAVA17_HOME", "JAVA_HOME"):
        candidate = os.environ.get(variable)
        if candidate and _jdk_executable(Path(candidate), "javac"):
            return Path(candidate)
    javac = shutil.which("javac")
    if javac:
        return Path(javac).resolve().parent.parent
    raise QualityToolError(
        "javadoc rule requires a JDK 17 toolchain with javac; set "
        "TURBOISM_QUALITY_JAVA_HOME or JAVA_HOME, or put javac on PATH"
    )


def _javadoc_findings(root: Path, sources: list[Path]) -> list[tuple[str, str, str, str]]:
    """Compiles the helper once, parses every source in one batch, returns (kind, name, path, line)."""
    home = _jdk_home()
    javac = _jdk_executable(home, "javac")
    java = _jdk_executable(home, "java")
    if javac is None:
        raise QualityToolError(
            f"javadoc rule requires a complete JDK; {home / 'bin' / 'javac'} is missing"
        )
    if java is None:
        raise QualityToolError(
            f"javadoc rule requires a complete JDK; {home / 'bin' / 'java'} is missing"
        )
    try:
        with tempfile.TemporaryDirectory(prefix="turboism-quality-javadoc-") as work:
            workdir = Path(work)
            classes = workdir / "classes"
            classes.mkdir()
            compile_result = subprocess.run(
                [
                    str(javac),
                    "--release",
                    "17",
                    "-encoding",
                    "UTF-8",
                    "-d",
                    str(classes),
                    str(JAVADOC_HELPER),
                ],
                capture_output=True,
                text=True,
                timeout=JAVADOC_COMPILE_TIMEOUT_SECONDS,
            )
            if compile_result.returncode != 0:
                raise QualityToolError(
                    f"javadoc helper failed to compile with {javac} "
                    f"(exit {compile_result.returncode}): "
                    f"{(compile_result.stderr or compile_result.stdout).strip()}"
                )
            listing = workdir / "sources.txt"
            listing.write_text(
                "".join(f"{source.relative_to(root).as_posix()}\t{source}\n" for source in sources),
                encoding="utf-8",
            )
            run = subprocess.run(
                [str(java), "-cp", str(classes), JAVADOC_HELPER_MAIN, str(listing)],
                capture_output=True,
                text=True,
                timeout=JAVADOC_HELPER_TIMEOUT_SECONDS,
            )
    except (OSError, subprocess.TimeoutExpired) as failure:
        raise QualityToolError(f"javadoc helper could not run: {failure}") from failure
    if run.returncode != 0:
        raise QualityToolError(
            f"javadoc scan failed (helper exit {run.returncode}): "
            f"{(run.stderr or run.stdout).strip()}"
        )
    findings = []
    for line in run.stdout.splitlines():
        fields = line.split("\t")
        if len(fields) != 5 or fields[0] != "FINDING":
            raise QualityToolError(f"javadoc helper produced unrecognised output: {line!r}")
        findings.append((fields[1], fields[2], fields[3], fields[4]))
    return findings


def _format_javadoc_finding(kind: str, name: str, display: str, line: str) -> str:
    if kind == "param":
        return f"missing @param tag for {name}: {display}:{line}"
    if kind == "return":
        return f"missing @return tag for {name}: {display}:{line}"
    if kind == "package-info":
        return f"undocumented package-info.java for {name}: {display}:{line}"
    return f"undocumented public {kind} {name}: {display}:{line}"


def _missing_package_info_findings(root: Path) -> list[str]:
    failures = []
    for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,):
        package_dirs = sorted(
            {
                source.parent
                for source in java_sources(root, relative)
                if source.name != "package-info.java"
            }
        )
        for package_dir in package_dirs:
            if not (package_dir / "package-info.java").is_file():
                display = package_dir.relative_to(root).as_posix()
                failures.append(f"missing package-info.java: {display}")
    return failures


def _scan_javadoc_buckets(
    root: Path,
    *,
    include_package_info: bool,
) -> dict[str, list[str]]:
    buckets: dict[str, list[str]] = {rule: [] for rule in JAVADOC_SCAN_RULES}
    sources = [
        source
        for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,)
        for source in java_sources(root, relative)
        if source.name != "package-info.java"
    ]
    if include_package_info:
        sources.extend(
            source
            for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,)
            for source in java_sources(root, relative)
            if source.name == "package-info.java"
        )
        buckets["javadoc-packages"].extend(_missing_package_info_findings(root))
    for kind, name, display, line in _javadoc_findings(root, sources):
        rule = JAVADOC_KIND_TO_RULE.get(kind)
        if rule is None:
            raise QualityToolError(f"javadoc helper produced unknown finding kind: {kind!r}")
        buckets[rule].append(_format_javadoc_finding(kind, name, display, line))
    return buckets


def check_javadoc(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc"]


def check_javadoc_constructors(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-constructors"]


def check_javadoc_members(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-members"]


def check_javadoc_tags(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-tags"]


def check_javadoc_packages(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=True)["javadoc-packages"]


def check_naming(root: Path) -> list[str]:
    failures = []
    for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,):
        for source in java_sources(root, relative):
            display = source.relative_to(root).as_posix()
            if CUBISM_VERSION_TOKEN.search(source.stem):
                failures.append(f"production type name encodes a Cubism version: {display}")
                continue
            stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
            if any(
                CUBISM_VERSION_TOKEN.search(name)
                for name in JAVA_TYPE_DECLARATION.findall(stripped)
            ):
                failures.append(f"production type name encodes a Cubism version: {display}")
    return failures


def check_assets(root: Path) -> list[str]:
    base = root / ASSET_ROOT
    if not base.exists():
        return []
    failures = []
    for asset in sorted(base.rglob("*.json")):
        relative = asset.relative_to(root).as_posix()
        if relative in GRANDFATHERED_ASSETS:
            continue
        parts = asset.stem.lower().split("-")
        if any(token in part for part in parts for token in RETIRED_ASSET_TOKENS):
            failures.append(f"retired governance token in asset name: {relative}")
    return failures


def check_edt_dispatch(root: Path) -> list[str]:
    failures = []
    sources = sorted(
        {
            *java_sources(root, EDT_DISPATCH_SCAN_ROOT),
            *iter_plugin_main_java_files(root),
        },
        key=lambda path: path.relative_to(root).as_posix(),
    )
    for source in sources:
        relative = source.relative_to(root).as_posix()
        if relative == EDT_DISPATCH_EXEMPT:
            continue
        stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        for lineno, line in enumerate(stripped.splitlines(), 1):
            if EDT_DISPATCH_TOKEN.search(line):
                failures.append(
                    "direct invokeAndWait dispatch is forbidden; route through EdtDispatch "
                    f"(or UiScheduler for plugins): {relative}:{lineno}"
                )
    return failures


def check_startup_dialogs(root: Path) -> list[str]:
    failures = []
    for relative in STARTUP_DIALOG_SCAN_ROOTS:
        for source in java_sources(root, relative):
            relative_path = source.relative_to(root).as_posix()
            if relative_path in STARTUP_DIALOG_EXEMPT:
                continue
            text = source.read_text(encoding="utf-8")
            signature = STARTUP_DIALOG_SIGNATURE.search(text)
            if not signature:
                continue
            actuation = STARTUP_DIALOG_ACTUATION.search(text)
            if actuation:
                failures.append(
                    "startup/warning prompt handled outside NativeFreeStartup "
                    f"(signature={signature.group()!r}, actuation={actuation.group()!r}): "
                    f"{relative_path}"
                )
    return failures


def check_controlchars(root: Path) -> list[str]:
    candidates = [
        source for relative in CONTROL_CHAR_JAVA_ROOTS for source in java_sources(root, relative)
    ]
    scripts = root / "scripts"
    if scripts.exists():
        candidates.extend(sorted(scripts.rglob("*.py")))
    candidates.extend(sorted(root.glob("*.gradle.kts")))
    for scope in (root / "gradle", root / "buildSrc"):
        if scope.exists():
            candidates.extend(sorted(scope.rglob("*.kts")))
    failures = []
    for source in candidates:
        data = source.read_bytes()
        match = CONTROL_CHAR_PATTERN.search(data)
        if match:
            line = data.count(b"\n", 0, match.start()) + 1
            failures.append(
                f"literal control character 0x{match.group()[0]:02x} in source: "
                f"{source.relative_to(root).as_posix()}:{line}"
            )
    return failures


def _load_timer_allowlist(root: Path) -> dict[str, dict[str, object]]:
    allowlist_file = root / TIMER_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.exists():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {TIMER_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise QualityToolError(f"{TIMER_GUARDRAIL_ALLOWLIST_PATH} must contain an 'entries' object")
    entries: dict[str, dict[str, object]] = {}
    for rel_path, meta in payload["entries"].items():
        max_matches = meta.get("max_matches") if isinstance(meta, dict) else None
        if (
            not isinstance(rel_path, str)
            or not rel_path
            or not isinstance(meta, dict)
            or not isinstance(meta.get("category"), str)
            or not meta["category"].strip()
            or not isinstance(meta.get("rationale"), str)
            or not meta["rationale"].strip()
            or isinstance(max_matches, bool)
            or not isinstance(max_matches, int)
            or max_matches < 1
        ):
            raise QualityToolError(
                f"invalid allowlist entry in {TIMER_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        entries[rel_path] = meta
    return entries


def python_runtime_and_plugin_sources(root: Path) -> list[Path]:
    """Return sorted Python runtime and production plugin source files under ``root``."""
    candidates: list[Path] = []
    runtime_template_dir = root / PYTHON_TIMER_RUNTIME_ROOT
    if runtime_template_dir.is_dir():
        candidates.extend(sorted(runtime_template_dir.rglob("*.py")))
    runtime_resources_dir = root / "runtime/src/main/resources"
    if runtime_resources_dir.is_dir():
        candidates.extend(sorted(runtime_resources_dir.rglob("*.py")))
    plugins_dir = root / PLUGIN_ROOT
    if plugins_dir.is_dir():
        for current, dirnames, filenames in os.walk(plugins_dir):
            current_path = Path(current)
            if current_path.name == "src":
                dirnames[:] = [name for name in sorted(dirnames) if name == "main"]
            else:
                dirnames[:] = sorted(
                    name
                    for name in dirnames
                    if not name.startswith(".") and name not in PYTHON_TIMER_EXCLUDED_PLUGIN_DIRS
                )
            for filename in sorted(filenames):
                if filename.endswith(".py"):
                    candidates.append(current_path / filename)
    return sorted(set(candidates))


def _is_none_literal(node: ast.expr) -> bool:
    return isinstance(node, ast.Constant) and node.value is None


def _has_wait_timeout_argument(call: ast.Call) -> bool:
    if call.args and not _is_none_literal(call.args[0]):
        return True
    for keyword in call.keywords:
        if keyword.arg == "timeout" and not _is_none_literal(keyword.value):
            return True
    return False


def _find_python_timer_violations(source_text: str, relative_path: str) -> list[tuple[int, str]]:
    """Parse a Python source file and return ``(lineno, token)`` timer/polling violations."""
    try:
        tree = ast.parse(source_text, filename=relative_path)
    except SyntaxError as error:
        raise QualityToolError(f"failed to parse Python source {relative_path}: {error}") from error

    module_aliases: dict[str, str] = {}
    symbol_aliases: dict[str, str] = {}
    violations: list[tuple[int, str]] = []

    class _Visitor(ast.NodeVisitor):
        def __init__(self) -> None:
            self.loop_depth = 0

        def visit_Import(self, node: ast.Import) -> None:
            for alias in node.names:
                if alias.name in PYTHON_FORBIDDEN_TIMER_ATTRS:
                    local_name = alias.asname or alias.name
                    module_aliases[local_name] = alias.name
            self.generic_visit(node)

        def visit_ImportFrom(self, node: ast.ImportFrom) -> None:
            if node.level == 0 and node.module in PYTHON_FORBIDDEN_TIMER_ATTRS:
                forbidden_attrs = PYTHON_FORBIDDEN_TIMER_ATTRS[node.module]
                for alias in node.names:
                    if alias.name in forbidden_attrs:
                        local_name = alias.asname or alias.name
                        symbol_aliases[local_name] = f"{node.module}.{alias.name}"
            self.generic_visit(node)

        def visit_While(self, node: ast.While) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_For(self, node: ast.For) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_AsyncFor(self, node: ast.AsyncFor) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_Call(self, node: ast.Call) -> None:
            func = node.func
            if isinstance(func, ast.Attribute) and isinstance(func.value, ast.Name):
                canonical_module = module_aliases.get(func.value.id)
                if canonical_module and func.attr in PYTHON_FORBIDDEN_TIMER_ATTRS[canonical_module]:
                    violations.append((node.lineno, f"{canonical_module}.{func.attr}()"))
                elif (
                    self.loop_depth > 0 and func.attr == "wait" and _has_wait_timeout_argument(node)
                ):
                    violations.append((node.lineno, "polling-loop .wait(timeout)"))
            elif isinstance(func, ast.Name) and func.id in symbol_aliases:
                violations.append((node.lineno, f"{symbol_aliases[func.id]}()"))
            elif (
                self.loop_depth > 0
                and isinstance(func, ast.Attribute)
                and func.attr == "wait"
                and _has_wait_timeout_argument(node)
            ):
                violations.append((node.lineno, "polling-loop .wait(timeout)"))
            self.generic_visit(node)

    _Visitor().visit(tree)
    return sorted(violations)


def _record_timer_findings(
    relative_path: str,
    findings: list[tuple[int, str]],
    allowlist: dict[str, dict[str, object]],
    matched_allowlisted: set[str],
    failures: list[str],
    *,
    guidance: str,
) -> None:
    if not findings:
        return
    if relative_path in allowlist:
        matched_allowlisted.add(relative_path)
        max_matches = int(allowlist[relative_path]["max_matches"])
        actual = len(findings)
        if actual > max_matches:
            details = ", ".join(f"L{line}:{token}" for line, token in findings)
            failures.append(
                f"timer-guardrail allowlist count exceeded for {relative_path}: "
                f"found {actual} forbidden token(s), max_matches={max_matches} ({details})"
            )
        elif actual < max_matches:
            failures.append(
                f"stale timer-guardrail allowlist max_matches for {relative_path}: "
                f"found {actual} forbidden token(s), lower max_matches from {max_matches} "
                f"to {actual} in {TIMER_GUARDRAIL_ALLOWLIST_PATH}"
            )
        return
    for line, token in findings:
        failures.append(
            f"timer or polling-loop primitive ({token}) in {guidance}: {relative_path}:{line}"
        )


def check_no_timers(root: Path) -> list[str]:
    allowlist = _load_timer_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        matches = [
            (stripped.count("\n", 0, match.start()) + 1, match.group().strip())
            for match in FORBIDDEN_TIMER_PATTERN.finditer(stripped)
        ]
        _record_timer_findings(
            relative_path,
            matches,
            allowlist,
            matched_allowlisted,
            failures,
            guidance="production source (use event-driven hooks/listeners instead)",
        )

    for source in python_runtime_and_plugin_sources(root):
        relative_path = source.relative_to(root).as_posix()
        violations = _find_python_timer_violations(
            source.read_text(encoding="utf-8"), relative_path
        )
        _record_timer_findings(
            relative_path,
            violations,
            allowlist,
            matched_allowlisted,
            failures,
            guidance="Python runtime/plugin source (use event callbacks or async completion signals instead)",
        )

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale timer-guardrail allowlist entry (remove from "
            f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    return sorted(failures)


def _load_shared_utils_allowlist(root: Path) -> dict[str, dict[str, object]]:
    allowlist_file = root / SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.exists():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise QualityToolError(
            f"{SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH} must contain an 'entries' object"
        )
    entries: dict[str, dict[str, object]] = {}
    for rel_path, meta in payload["entries"].items():
        max_matches = meta.get("max_matches") if isinstance(meta, dict) else None
        if (
            not isinstance(rel_path, str)
            or not rel_path
            or not isinstance(meta, dict)
            or not isinstance(meta.get("category"), str)
            or not meta["category"].strip()
            or not isinstance(meta.get("rationale"), str)
            or not meta["rationale"].strip()
            or isinstance(max_matches, bool)
            or not isinstance(max_matches, int)
            or max_matches < 1
        ):
            raise QualityToolError(
                f"invalid allowlist entry in {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        entries[rel_path] = meta
    return entries


def _extract_java_brace_block(source: str, open_brace_index: int) -> str:
    """Extracts a balanced `{...}` block starting at `open_brace_index`."""
    depth = 0
    for idx in range(open_brace_index, len(source)):
        ch = source[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return source[open_brace_index : idx + 1]
    return source[open_brace_index:]


def _shared_utils_findings_for_source(source: Path) -> list[tuple[int, str, str]]:
    """Returns (line, kind, detail) tuples for raw atomic-move, deleteRecursively, SHA-256, or JSON parser code."""
    text = source.read_text(encoding="utf-8")
    stripped = _strip_java_comments_and_strings(text)
    code_only = _strip_java_comments(text)
    findings: list[tuple[int, str, str]] = []

    for match in FORBIDDEN_ATOMIC_MOVE_PATTERN.finditer(stripped):
        line = stripped.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "atomic-move",
                "raw StandardCopyOption.ATOMIC_MOVE (use DurableFile or AtomicMoves in :runtime or "
                "PluginAtomicFiles in plugins)",
            )
        )

    for match in FORBIDDEN_DELETE_RECURSIVELY_DECL_PATTERN.finditer(stripped):
        body = _extract_java_brace_block(stripped, match.end() - 1)
        if DELEGATING_RECURSIVE_DELETE_PATTERN.search(body):
            continue
        line = stripped.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "delete-recursively",
                f"handwritten {match.group(1)}(...) implementation "
                "(use dev.turboism.core.io.RecursiveDeletes)",
            )
        )

    for match in FORBIDDEN_SHA256_PATTERN.finditer(code_only):
        line = code_only.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "sha256",
                "raw MessageDigest.getInstance (use dev.turboism.core.io.Sha256 in :runtime "
                "or PluginSha256 in plugins)",
            )
        )

    type_matches = list(FORBIDDEN_JSON_PARSER_TYPE_PATTERN.finditer(stripped))
    if type_matches:
        for match in type_matches:
            line = stripped.count("\n", 0, match.start()) + 1
            findings.append(
                (
                    line,
                    "json-parser",
                    f"handwritten JSON parser type ({match.group().strip()}); "
                    "use dev.turboism.sdk.json.Json or RuntimeJson.strict()",
                )
            )
    else:
        cluster_hits = [
            match
            for pattern in FORBIDDEN_JSON_PARSER_METHOD_PATTERNS
            if (match := pattern.search(stripped)) is not None
        ]
        if len(cluster_hits) >= 3:
            first = min(cluster_hits, key=lambda m: m.start())
            line = stripped.count("\n", 0, first.start()) + 1
            findings.append(
                (
                    line,
                    "json-parser",
                    "handwritten recursive-descent JSON parser; "
                    "use dev.turboism.sdk.json.Json or RuntimeJson.strict()",
                )
            )

    return findings


def check_shared_utils(root: Path) -> list[str]:
    allowlist = _load_shared_utils_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        findings = _shared_utils_findings_for_source(source)
        if not findings:
            continue
        if relative_path in allowlist:
            matched_allowlisted.add(relative_path)
            max_matches = int(allowlist[relative_path]["max_matches"])
            actual = len(findings)
            if actual > max_matches:
                details = ", ".join(f"L{line}:{kind}" for line, kind, _ in findings)
                failures.append(
                    f"shared-utils allowlist count exceeded for {relative_path}: "
                    f"found {actual} match(es), max_matches={max_matches} ({details})"
                )
            elif actual < max_matches:
                failures.append(
                    f"stale shared-utils allowlist max_matches for {relative_path}: "
                    f"found {actual} match(es), lower max_matches from {max_matches} "
                    f"to {actual} in {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}"
                )
            continue
        for line, _kind, message in findings:
            failures.append(f"{message}: {relative_path}:{line}")

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale shared-utils allowlist entry (remove from "
            f"{SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    return sorted(failures)


def _strip_java_comments(source: str) -> str:
    """Strip // and /* */ comments while preserving string/char literals and newlines."""
    output: list[str] = []
    state = "code"
    escaped = False
    index = 0
    length = len(source)
    while index < length:
        character = source[index]
        if state == "code":
            if source.startswith("//", index):
                state = "line"
                index += 2
            elif source.startswith("/*", index):
                output.append(" ")
                state = "block"
                index += 2
            elif character == '"':
                output.append(character)
                state = "string"
                index += 1
            elif character == "'":
                output.append(character)
                state = "char"
                index += 1
            else:
                output.append(character)
                index += 1
        elif state == "line":
            if character == "\n":
                output.append("\n")
                state = "code"
            index += 1
        elif state == "block":
            if source.startswith("*/", index):
                output.append(" ")
                state = "code"
                index += 2
            else:
                if character == "\n":
                    output.append("\n")
                index += 1
        else:
            closing = '"' if state == "string" else "'"
            output.append(character)
            if character == "\\" and not escaped:
                escaped = True
            elif escaped:
                escaped = False
            elif character == closing or character == "\n":
                state = "code"
            index += 1
    return "".join(output)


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
    return sorted(failures)


def _javadoc_module_for_finding(finding: str) -> str:
    """Classify a formatted Javadoc finding into its owning module ratchet bucket."""
    path_part = finding.rsplit(": ", 1)[-1]
    if path_part.startswith("sdk/"):
        return "sdk"
    if path_part.startswith("core/"):
        return "core"
    if path_part.startswith("bootstrap/"):
        return "bootstrap"
    if path_part.startswith("runtime/"):
        return "runtime"
    if path_part.startswith("plugins/"):
        return "plugins"
    if path_part.startswith("scripts/"):
        return "scripts"
    return path_part.split("/", 1)[0]


def _javadoc_runtime_subdomain_for_finding(finding: str) -> str:
    """Classify a formatted :runtime Javadoc finding into its top-level package subdomain bucket."""
    path_part = finding.rsplit(": ", 1)[-1].split(":", 1)[0]
    parts = path_part.split("/")
    if "dev" in parts and "turboism" in parts:
        idx = parts.index("turboism")
        if idx + 1 < len(parts) and not parts[idx + 1].endswith(".java"):
            candidate = parts[idx + 1]
            if candidate in RUNTIME_JAVADOC_NAMED_SUBDOMAINS:
                return candidate
    return "other"


def _javadoc_plugin_for_finding(finding: str) -> str:
    """Classify a formatted plugin Javadoc finding into its owning plugin or shared-library key."""
    path_part = finding.rsplit(": ", 1)[-1].split(":", 1)[0]
    parts = path_part.split("/")
    if len(parts) >= 3 and parts[0] == PLUGIN_ROOT and parts[1] == "shared":
        return f"shared/{parts[2]}"
    if len(parts) >= 2 and parts[0] == PLUGIN_ROOT:
        return parts[1]
    return "other"


def _find_relaxed_doclint_groups(build_file: Path) -> str | None:
    """Returns the non-'all' doclintGroups value set in a build.gradle.kts file, or None."""
    if not build_file.is_file():
        return None
    text = build_file.read_text(encoding="utf-8")
    for line in text.splitlines():
        code = line.split("//", 1)[0]
        match = DOCLINT_RELAXATION_RE.search(code)
        if match and match.group(1).strip() != "all":
            return match.group(1).strip()
    return None


def _check_stale_doclint_relaxations(
    root: Path,
    runtime_subdomain_overrides: dict[str, dict[str, int]],
    plugin_overrides: dict[str, dict[str, int]],
) -> list[str]:
    """Fail closed if :runtime or any plugin keeps a doclint relaxation after depth backlog hits 0."""
    failures: list[str] = []
    depth_rules = ("javadoc-constructors", "javadoc-members", "javadoc-tags")

    runtime_total = sum(
        sum(runtime_subdomain_overrides.get(rule, RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule][1]).values())
        for rule in depth_rules
    )
    if runtime_total == 0:
        relaxed = _find_relaxed_doclint_groups(root / "runtime/build.gradle.kts")
        if relaxed is not None:
            failures.append(
                f":runtime Javadoc depth backlogs have all reached 0, but "
                f"runtime/build.gradle.kts still sets doclintGroups.set({relaxed!r}); "
                "delete the transitional turboismJavadoc block so :runtime inherits "
                "-Xdoclint:all -Xwerror"
            )

    plugins_dir = root / PLUGIN_ROOT
    if plugins_dir.is_dir():
        for build_file in sorted(plugins_dir.rglob("build.gradle.kts")):
            rel_parent = build_file.parent.relative_to(plugins_dir).as_posix()
            if rel_parent in (".", "shared"):
                continue
            plugin_total = sum(
                plugin_overrides.get(rule, RATCHET_PLUGIN_MAPS[rule][1]).get(rel_parent, 0)
                for rule in depth_rules
            )
            if plugin_total == 0:
                relaxed = _find_relaxed_doclint_groups(build_file)
                if relaxed is not None:
                    rel_file = build_file.relative_to(root).as_posix()
                    failures.append(
                        f"plugins/{rel_parent} Javadoc depth backlogs have all reached 0, but "
                        f"{rel_file} still sets doclintGroups.set({relaxed!r}); "
                        "delete the transitional turboismJavadoc block so it inherits "
                        "-Xdoclint:all -Xwerror"
                    )
    return failures


def _is_split_submodule_facade(entry_file: Path, rel_label: str) -> bool:
    try:
        entry_source = entry_file.read_text(encoding="utf-8")
        entry_tree = ast.parse(entry_source, filename=str(entry_file))
    except (OSError, SyntaxError) as error:
        raise QualityToolError(f"failed to parse {rel_label}: {error}") from error
    return any(
        (
            isinstance(node, ast.Assign)
            and any(isinstance(t, ast.Name) and t.id == "_SUBMODULES" for t in node.targets)
        )
        or (
            isinstance(node, ast.AnnAssign)
            and isinstance(node.target, ast.Name)
            and node.target.id == "_SUBMODULES"
        )
        for node in entry_tree.body
    )


def check_python_runtime_docstrings(root: Path) -> list[str]:
    """Require non-empty docstrings on every public class and non-underscore function/method in Python SDK runtime, CLI, and generator modules."""
    candidate_files: list[Path] = []

    runtime_file = root / PYTHON_RUNTIME_PATH
    if runtime_file.is_file():
        is_split_facade = _is_split_submodule_facade(runtime_file, PYTHON_RUNTIME_PATH)
        has_siblings = any(p.is_file() for p in runtime_file.parent.glob("_runtime_*.py"))
        try:
            candidate_files.extend(
                resolve_python_runtime_files(
                    runtime_file, require_submodules=(is_split_facade or has_siblings)
                )
            )
        except (FileNotFoundError, ValueError) as error:
            raise QualityToolError(str(error)) from error

    plugin_cli_file = root / PYTHON_PLUGIN_CLI_PATH
    if plugin_cli_file.is_file():
        is_split_cli_facade = _is_split_submodule_facade(plugin_cli_file, PYTHON_PLUGIN_CLI_PATH)
        has_cli_siblings = any(
            p.is_file() and p.name != "_plugin_cli_data.py"
            for p in plugin_cli_file.parent.glob("_plugin_cli_*.py")
        )
        try:
            candidate_files.extend(
                resolve_python_plugin_cli_files(
                    plugin_cli_file, require_submodules=(is_split_cli_facade or has_cli_siblings)
                )
            )
        except (FileNotFoundError, ValueError) as error:
            raise QualityToolError(str(error)) from error

    generator_file = root / PYTHON_SDK_GENERATOR_PATH
    if generator_file.is_file():
        candidate_files.append(generator_file)

    generator_pkg_dir = root / PYTHON_SDK_GENERATOR_PKG_DIR
    if generator_pkg_dir.is_dir():
        candidate_files.extend(sorted(p for p in generator_pkg_dir.rglob("*.py") if p.is_file()))

    failures: list[str] = []
    for candidate in candidate_files:
        rel_path = candidate.relative_to(root).as_posix()
        try:
            source = candidate.read_text(encoding="utf-8")
            tree = ast.parse(source, filename=str(candidate))
        except (OSError, SyntaxError) as error:
            raise QualityToolError(f"failed to parse {rel_path}: {error}") from error

        for node in sorted(ast.walk(tree), key=lambda item: getattr(item, "lineno", 0)):
            if isinstance(node, ast.ClassDef) and not node.name.startswith("_"):
                doc = ast.get_docstring(node)
                if not doc or not doc.strip():
                    failures.append(
                        f"undocumented public Python runtime class {node.name}: "
                        f"{rel_path}:{node.lineno}"
                    )
            elif isinstance(
                node, (ast.FunctionDef, ast.AsyncFunctionDef)
            ) and not node.name.startswith("_"):
                doc = ast.get_docstring(node)
                if not doc or not doc.strip():
                    failures.append(
                        f"undocumented public Python runtime callable {node.name}: "
                        f"{rel_path}:{node.lineno}"
                    )
    return failures


def _load_task_plugin_aliases(root: Path) -> tuple[dict[str, str], list[str]]:
    constants_path = root / "scripts/compat_matrix/constants.py"
    if not constants_path.is_file():
        return {}, ["missing scripts/compat_matrix/constants.py for validation-catalog check"]
    try:
        tree = ast.parse(constants_path.read_text(encoding="utf-8"), filename=str(constants_path))
    except SyntaxError as error:
        return {}, [f"cannot parse scripts/compat_matrix/constants.py: {error}"]
    for node in tree.body:
        if isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name) and target.id == "TASK_PLUGIN_ALIASES":
                    try:
                        value = ast.literal_eval(node.value)
                    except (ValueError, SyntaxError) as error:
                        return {}, [f"TASK_PLUGIN_ALIASES is not a literal dict: {error}"]
                    if isinstance(value, dict):
                        return {str(k): str(v) for k, v in value.items()}, []
    return {}, ["TASK_PLUGIN_ALIASES not found in scripts/compat_matrix/constants.py"]


def check_validation_catalog(root: Path) -> list[str]:
    """Fail closed if any first-party plugin lacks an active task or points to a deleted module."""
    plugins_dir = root / PLUGIN_ROOT
    discovered = (
        sorted(
            path.relative_to(plugins_dir).parts[0]
            for path in plugins_dir.glob("*/src/main/resources/META-INF/turboism/plugin.json")
        )
        if plugins_dir.is_dir()
        else []
    )
    discovered_set = set(discovered)

    manifest_path = root / "scripts/preview/host-validation-tasks.json"
    if not manifest_path.is_file():
        return ["missing scripts/preview/host-validation-tasks.json for validation-catalog check"]
    try:
        tasks = json.loads(manifest_path.read_text(encoding="utf-8")).get("tasks") or {}
    except (OSError, ValueError) as error:
        return [f"cannot parse scripts/preview/host-validation-tasks.json: {error}"]

    aliases, alias_errors = _load_task_plugin_aliases(root)
    failures: list[str] = list(alias_errors)

    active_plugins_with_task: set[str] = set()
    for task_name, task in sorted(tasks.items()):
        if not isinstance(task, dict):
            continue
        declared_plugin = task.get("plugin")
        alias_plugin = aliases.get(task_name)
        if declared_plugin is not None:
            if declared_plugin not in discovered_set:
                failures.append(
                    f"scripts/preview/host-validation-tasks.json: task '{task_name}' "
                    f"references missing plugin module 'plugins/{declared_plugin}'"
                )
            elif alias_plugin is not None and alias_plugin != declared_plugin:
                failures.append(
                    f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}']="
                    f"'{alias_plugin}' disagrees with catalog plugin '{declared_plugin}'"
                )
        resolved = alias_plugin or declared_plugin
        if task.get("runnable", True) and resolved in discovered_set:
            active_plugins_with_task.add(resolved)

    for task_name, target_plugin in sorted(aliases.items()):
        if target_plugin not in discovered_set:
            failures.append(
                f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}'] "
                f"references missing plugin module 'plugins/{target_plugin}'"
            )

    aliased_plugins = set(aliases.values())
    for plugin in discovered:
        if plugin not in active_plugins_with_task:
            failures.append(
                f"plugins/{plugin}: first-party plugin has no active runnable task in "
                "scripts/preview/host-validation-tasks.json"
            )
        if plugin not in aliased_plugins:
            failures.append(
                f"plugins/{plugin}: first-party plugin is missing from TASK_PLUGIN_ALIASES in "
                "scripts/compat_matrix/constants.py"
            )
    return sorted(failures)


CHECKS = {
    "javadoc": check_javadoc,
    "javadoc-constructors": check_javadoc_constructors,
    "javadoc-members": check_javadoc_members,
    "javadoc-tags": check_javadoc_tags,
    "javadoc-packages": check_javadoc_packages,
    "naming": check_naming,
    "assets": check_assets,
    "edt-dispatch": check_edt_dispatch,
    "controlchars": check_controlchars,
    "startup-dialogs": check_startup_dialogs,
    "no-timers": check_no_timers,
    "shared-utils": check_shared_utils,
    "host-mapping-externalization": check_host_mapping_externalization,
    "adapter-reflection-guardrail": check_adapter_reflection_guardrail,
    "python-runtime-docstrings": check_python_runtime_docstrings,
    "validation-catalog": check_validation_catalog,
}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument(
        "--rules",
        default=",".join(ALL_RULES),
        help=f"comma-separated subset of: {', '.join(ALL_RULES)}",
    )
    parser.add_argument(
        "--report",
        action="store_true",
        help="print per-rule counts and exit 0 (use while a rule is still being closed)",
    )
    parser.add_argument(
        "--ratchet",
        action="store_true",
        help=(
            "enforce javadoc rules as non-increasing maximums instead of zero, so new "
            "undocumented public API fails while existing backlogs burn down"
        ),
    )
    parser.add_argument(
        "--tighten-ratchet",
        action="store_true",
        help=(
            "lower recorded :runtime subdomain ceilings in scripts/test/check_code_quality.py "
            "and per-plugin ceilings in scripts/test/javadoc-plugin-backlog.json to current "
            "measured counts; fails closed without writing if any ceiling would increase"
        ),
    )
    parser.add_argument(
        "--backlog-maximum",
        type=int,
        default=JAVADOC_BACKLOG_MAXIMUM,
        help=(
            "override the recorded javadoc type/method maximum; exists so the self-test can "
            "exercise both ratchet branches without depending on the production constant's value"
        ),
    )
    parser.add_argument(
        "--constructor-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-constructors maximum for self-tests",
    )
    parser.add_argument(
        "--member-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-members maximum for self-tests",
    )
    parser.add_argument(
        "--tag-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-tags maximum for self-tests",
    )
    parser.add_argument(
        "--package-info-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-packages maximum for self-tests",
    )
    parser.add_argument(
        "--module-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-module ceilings by rule for self-tests",
    )
    parser.add_argument(
        "--runtime-subdomain-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding :runtime per-subdomain ceilings by rule for self-tests",
    )
    parser.add_argument(
        "--plugin-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-plugin ceilings by rule for self-tests",
    )
    args = parser.parse_args()

    root = Path(args.root).resolve()
    selected = [rule.strip() for rule in args.rules.split(",") if rule.strip()]
    unknown = [rule for rule in selected if rule not in CHECKS]
    if unknown:
        print(f"FAIL: unknown rule(s): {', '.join(unknown)}", file=sys.stderr)
        return 2

    try:
        javadoc_buckets: dict[str, list[str]] | None = None
        if any(rule in JAVADOC_SCAN_RULES for rule in selected):
            javadoc_buckets = _scan_javadoc_buckets(
                root,
                include_package_info="javadoc-packages" in selected,
            )
        results = {
            rule: (
                javadoc_buckets[rule]
                if javadoc_buckets is not None and rule in JAVADOC_SCAN_RULES
                else CHECKS[rule](root)
            )
            for rule in selected
        }
    except QualityToolError as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 2

    if args.tighten_ratchet:
        return _tighten_ratchet(root, results, selected)

    if args.report:
        for rule, failures in results.items():
            print(f"{rule}: {len(failures)} finding(s)")
            if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS:
                _, ceilings = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
                counts = {sub: 0 for sub in RUNTIME_JAVADOC_SUBDOMAINS}
                for failure in failures:
                    if _javadoc_module_for_finding(failure) == "runtime":
                        sub = _javadoc_runtime_subdomain_for_finding(failure)
                        counts[sub] = counts.get(sub, 0) + 1
                for sub in RUNTIME_JAVADOC_SUBDOMAINS:
                    print(f"  runtime/{sub}: {counts[sub]}/{ceilings.get(sub, 0)}")
            if rule in RATCHET_PLUGIN_MAPS:
                _, plugin_ceilings = RATCHET_PLUGIN_MAPS[rule]
                plugin_counts: dict[str, int] = {pk: 0 for pk in plugin_ceilings}
                for failure in failures:
                    if _javadoc_module_for_finding(failure) == "plugins":
                        pk = _javadoc_plugin_for_finding(failure)
                        plugin_counts[pk] = plugin_counts.get(pk, 0) + 1
                for pk in sorted(plugin_counts):
                    print(f"  plugins/{pk}: {plugin_counts[pk]}/{plugin_ceilings.get(pk, 0)}")
        return 0

    if args.ratchet and any(rule in RATCHET_CONSTANTS for rule in selected):
        scalar_overrides: dict[str, int | None] = {
            "javadoc": args.backlog_maximum,
            "javadoc-constructors": args.constructor_backlog_maximum,
            "javadoc-members": args.member_backlog_maximum,
            "javadoc-tags": args.tag_backlog_maximum,
            "javadoc-packages": args.package_info_backlog_maximum,
        }
        module_overrides: dict[str, dict[str, int]] = {}
        if args.module_backlog_maximums:
            try:
                parsed = json.loads(args.module_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, mod_map in parsed.items():
                    if not isinstance(mod_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    module_overrides[str(rule_name)] = {
                        str(mod): int(val) for mod, val in mod_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(f"FAIL: invalid --module-backlog-maximums: {error}", file=sys.stderr)
                return 2
        runtime_subdomain_overrides: dict[str, dict[str, int]] = {}
        if args.runtime_subdomain_backlog_maximums:
            try:
                parsed = json.loads(args.runtime_subdomain_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, sub_map in parsed.items():
                    if not isinstance(sub_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    runtime_subdomain_overrides[str(rule_name)] = {
                        str(sub): int(val) for sub, val in sub_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(
                    f"FAIL: invalid --runtime-subdomain-backlog-maximums: {error}",
                    file=sys.stderr,
                )
                return 2
        plugin_overrides: dict[str, dict[str, int]] = {}
        if args.plugin_backlog_maximums:
            try:
                parsed = json.loads(args.plugin_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, plug_map in parsed.items():
                    if not isinstance(plug_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    plugin_overrides[str(rule_name)] = {
                        str(plug): int(val) for plug, val in plug_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(
                    f"FAIL: invalid --plugin-backlog-maximums: {error}",
                    file=sys.stderr,
                )
                return 2
        return _ratchet(
            results,
            selected,
            scalar_overrides,
            module_overrides,
            runtime_subdomain_overrides,
            plugin_overrides,
            root=root,
        )

    failures = [failure for rule in selected for failure in results[rule]]
    if failures:
        for failure in failures:
            print(f"FAIL: {failure}")
        print(f"\n{len(failures)} code-quality finding(s)")
        return 1

    print(f"PASS: code quality clean for rules: {', '.join(selected)}")
    return 0


def _ratchet(
    results: dict[str, list[str]],
    selected: list[str],
    scalar_overrides: dict[str, int | None],
    module_overrides: dict[str, dict[str, int]] | None = None,
    runtime_subdomain_overrides: dict[str, dict[str, int]] | None = None,
    plugin_overrides: dict[str, dict[str, int]] | None = None,
    *,
    root: Path | None = None,
) -> int:
    """Enforces javadoc rules as per-module, :runtime per-subdomain, and per-plugin maximums."""
    module_overrides = module_overrides or {}
    runtime_subdomain_overrides = runtime_subdomain_overrides or {}
    plugin_overrides = plugin_overrides or {}
    ratcheted = [rule for rule in selected if rule in RATCHET_CONSTANTS]
    strict = [
        failure for rule in selected if rule not in RATCHET_CONSTANTS for failure in results[rule]
    ]

    for failure in strict:
        print(f"FAIL: {failure}")

    exceeded = False
    lowered = False
    summary_parts: list[str] = []

    for rule in ratcheted:
        findings = results[rule]
        scalar = scalar_overrides.get(rule)
        use_per_module = rule in RATCHET_MODULE_MAPS and scalar is None
        if not use_per_module:
            maximum = 0 if scalar is None else scalar
            if len(findings) > maximum:
                exceeded = True
                added = len(findings) - maximum
                label = (
                    "undocumented public API item(s)" if rule == "javadoc" else f"{rule} finding(s)"
                )
                print(
                    f"FAIL: {added} new {label}: "
                    f"{len(findings)} findings exceeds the recorded backlog of {maximum}"
                )
                for failure in findings[:20]:
                    print(f"  {failure}")
            elif len(findings) < maximum:
                lowered = True
                constant = RATCHET_CONSTANTS[rule]
                print(
                    f"FAIL: {rule} backlog is down to {len(findings)}; lower "
                    f"{constant} to {len(findings)} so the ratchet keeps holding"
                )
            summary_parts.append(f"{rule}={maximum}")
            continue

        constant_name, default_map = RATCHET_MODULE_MAPS[rule]
        ceilings = module_overrides.get(rule, default_map)
        grouped: dict[str, list[str]] = {mod: [] for mod in ceilings}
        for failure in findings:
            mod = _javadoc_module_for_finding(failure)
            grouped.setdefault(mod, []).append(failure)

        for mod in sorted(grouped):
            mod_findings = grouped[mod]
            ceiling = ceilings.get(mod, 0)
            if len(mod_findings) > ceiling:
                exceeded = True
                added = len(mod_findings) - ceiling
                print(
                    f"FAIL: {added} new {rule} finding(s) in {mod}: "
                    f"{len(mod_findings)} findings exceeds the recorded backlog of {ceiling}"
                )
                for failure in mod_findings[:20]:
                    print(f"  {failure}")
            elif len(mod_findings) < ceiling:
                lowered = True
                print(
                    f"FAIL: {rule} backlog in {mod} is down to {len(mod_findings)}; lower "
                    f"{constant_name}[{mod!r}] to {len(mod_findings)} so the ratchet keeps holding"
                )

        if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS and (
            rule in runtime_subdomain_overrides or rule not in module_overrides
        ):
            sub_constant_name, default_sub_map = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
            sub_ceilings = runtime_subdomain_overrides.get(rule, default_sub_map)
            sub_grouped: dict[str, list[str]] = {sub: [] for sub in sub_ceilings}
            for failure in grouped.get("runtime", []):
                sub = _javadoc_runtime_subdomain_for_finding(failure)
                sub_grouped.setdefault(sub, []).append(failure)

            for sub in sorted(sub_grouped):
                sub_findings = sub_grouped[sub]
                sub_ceiling = sub_ceilings.get(sub, 0)
                if len(sub_findings) > sub_ceiling:
                    exceeded = True
                    added = len(sub_findings) - sub_ceiling
                    print(
                        f"FAIL: {added} new {rule} finding(s) in runtime/{sub}: "
                        f"{len(sub_findings)} findings exceeds the recorded backlog of {sub_ceiling}"
                    )
                    for failure in sub_findings[:20]:
                        print(f"  {failure}")
                elif len(sub_findings) < sub_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in runtime/{sub} is down to {len(sub_findings)}; "
                        f"lower {sub_constant_name}[{sub!r}] to {len(sub_findings)} "
                        "so the ratchet keeps holding"
                    )

        if rule in RATCHET_PLUGIN_MAPS and (
            rule in plugin_overrides or rule not in module_overrides
        ):
            plugin_field_name, default_plugin_map = RATCHET_PLUGIN_MAPS[rule]
            plug_ceilings = plugin_overrides.get(rule, default_plugin_map)
            plug_grouped: dict[str, list[str]] = {pk: [] for pk in plug_ceilings}
            for failure in grouped.get("plugins", []):
                pk = _javadoc_plugin_for_finding(failure)
                plug_grouped.setdefault(pk, []).append(failure)

            for pk in sorted(plug_grouped):
                plug_findings = plug_grouped[pk]
                plug_ceiling = plug_ceilings.get(pk, 0)
                if len(plug_findings) > plug_ceiling:
                    exceeded = True
                    added = len(plug_findings) - plug_ceiling
                    print(
                        f"FAIL: {added} new {rule} finding(s) in plugins/{pk}: "
                        f"{len(plug_findings)} findings exceeds the recorded backlog of "
                        f"{plug_ceiling}"
                    )
                    for failure in plug_findings[:20]:
                        print(f"  {failure}")
                elif len(plug_findings) < plug_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in plugins/{pk} is down to {len(plug_findings)}; "
                        f"lower scripts/test/javadoc-plugin-backlog.json "
                        f"plugins[{pk!r}][{plugin_field_name!r}] to {len(plug_findings)} "
                        "so the ratchet keeps holding"
                    )

        summary_parts.append(f"{rule}={sum(ceilings.values())}")

    depth_rules_selected = any(
        rule in ("javadoc-constructors", "javadoc-members", "javadoc-tags")
        and scalar_overrides.get(rule) is None
        for rule in ratcheted
    )
    if root is not None and depth_rules_selected:
        stale_relaxations = _check_stale_doclint_relaxations(
            root, runtime_subdomain_overrides, plugin_overrides
        )
        for failure in stale_relaxations:
            exceeded = True
            print(f"FAIL: {failure}")

    if strict:
        print(f"\n{len(strict)} code-quality finding(s)")
        return 1

    if exceeded or lowered:
        return 1

    summary = ", ".join(summary_parts)
    print(
        f"PASS: code quality clean; javadoc backlogs holding at {summary} "
        "with no new undocumented public API"
    )
    return 0


def _parse_runtime_subdomain_dict(script_text: str, constant_name: str) -> dict[str, int] | None:
    """Parses a JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN dict literal from script_text."""
    pattern = re.compile(
        rf"{re.escape(constant_name)}\s*(?::[^=]+)?=\s*\{{([^}}]*)\}}",
        re.DOTALL,
    )
    match = pattern.search(script_text)
    if not match:
        return None
    entries: dict[str, int] = {}
    for entry_match in re.finditer(r'"([^"]+)"\s*:\s*(-?\d+)', match.group(1)):
        entries[entry_match.group(1)] = int(entry_match.group(2))
    return entries


def _replace_runtime_subdomain_dict(
    script_text: str, constant_name: str, updated: dict[str, int]
) -> str:
    """Replaces integer values inside a JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN dict literal."""
    pattern = re.compile(
        rf"({re.escape(constant_name)}\s*(?::[^=]+)?=\s*\{{)([^}}]*)(\}})",
        re.DOTALL,
    )

    def _repl_block(match: re.Match[str]) -> str:
        def _repl_entry(entry_match: re.Match[str]) -> str:
            key = entry_match.group(1)
            if key in updated:
                return f'"{key}": {updated[key]}'
            return entry_match.group(0)

        new_body = re.sub(r'"([^"]+)"\s*:\s*(-?\d+)', _repl_entry, match.group(2))
        return f"{match.group(1)}{new_body}{match.group(3)}"

    return pattern.sub(_repl_block, script_text, count=1)


def _tighten_ratchet(root: Path, results: dict[str, list[str]], selected: list[str]) -> int:
    """Lowers :runtime subdomain and plugin Javadoc ceilings to measured counts; rejects increases."""
    regressions: list[str] = []
    updates: list[str] = []

    if "javadoc" in selected and results["javadoc"]:
        regressions.append(
            f"{len(results['javadoc'])} undocumented public type/method finding(s) exceed 0"
        )

    checker_path = root / "scripts/test/check_code_quality.py"
    checker_text = checker_path.read_text(encoding="utf-8") if checker_path.is_file() else None
    checker_changed = False

    plugin_backlog_path = root / "scripts/test/javadoc-plugin-backlog.json"
    plugin_payload: dict[str, object] | None = None
    plugin_changed = False
    if plugin_backlog_path.is_file():
        plugin_payload = json.loads(plugin_backlog_path.read_text(encoding="utf-8"))

    for rule in selected:
        if rule not in RATCHET_MODULE_MAPS:
            continue
        findings = results[rule]
        grouped: dict[str, list[str]] = {}
        for failure in findings:
            mod = _javadoc_module_for_finding(failure)
            grouped.setdefault(mod, []).append(failure)

        if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS and checker_text is not None:
            sub_const_name, _ = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
            recorded_subs = _parse_runtime_subdomain_dict(checker_text, sub_const_name)
            if recorded_subs is not None:
                measured_subs: dict[str, int] = {sub: 0 for sub in recorded_subs}
                for failure in grouped.get("runtime", []):
                    sub = _javadoc_runtime_subdomain_for_finding(failure)
                    measured_subs[sub] = measured_subs.get(sub, 0) + 1
                updated_subs = dict(recorded_subs)
                sub_changed = False
                for sub in sorted(measured_subs):
                    actual = measured_subs[sub]
                    ceiling = recorded_subs.get(sub, 0)
                    if actual > ceiling:
                        regressions.append(
                            f"refusing to raise {sub_const_name}[{sub!r}] from {ceiling} to {actual}"
                        )
                    elif actual < ceiling:
                        updated_subs[sub] = actual
                        sub_changed = True
                        updates.append(f"{sub_const_name}[{sub!r}]: {ceiling} -> {actual}")
                if sub_changed:
                    checker_text = _replace_runtime_subdomain_dict(
                        checker_text, sub_const_name, updated_subs
                    )
                    checker_changed = True

        if rule in RATCHET_PLUGIN_MAPS and plugin_payload is not None:
            field_name, _ = RATCHET_PLUGIN_MAPS[rule]
            plugins_obj = plugin_payload.get("plugins")
            if isinstance(plugins_obj, dict):
                measured_plugins: dict[str, int] = {str(pk): 0 for pk in plugins_obj}
                for failure in grouped.get("plugins", []):
                    pk = _javadoc_plugin_for_finding(failure)
                    measured_plugins[pk] = measured_plugins.get(pk, 0) + 1
                for pk in sorted(measured_plugins):
                    actual = measured_plugins[pk]
                    entry = plugins_obj.get(pk)
                    ceiling = int(entry.get(field_name, 0)) if isinstance(entry, dict) else 0
                    if actual > ceiling:
                        regressions.append(
                            f"refusing to raise plugins[{pk!r}][{field_name!r}] "
                            f"from {ceiling} to {actual}"
                        )
                    elif actual < ceiling and isinstance(entry, dict):
                        entry[field_name] = actual
                        plugin_changed = True
                        updates.append(f"plugins[{pk!r}][{field_name!r}]: {ceiling} -> {actual}")

    if regressions:
        for regression in regressions:
            print(f"FAIL: {regression}")
        return 1

    if checker_changed and checker_text is not None:
        checker_path.write_text(checker_text, encoding="utf-8")
    if plugin_changed and plugin_payload is not None:
        plugin_backlog_path.write_text(
            json.dumps(plugin_payload, indent=2) + "\n",
            encoding="utf-8",
        )

    if updates:
        for update in updates:
            print(f"TIGHTENED: {update}")
        print(f"PASS: tightened {len(updates)} Javadoc ratchet ceiling(s)")
    else:
        print("PASS: Javadoc ratchet ceilings are already tight")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
