#!/usr/bin/env python3
"""Deterministic non-GUI verification for the Turboism Java installer.

Drives the IzPack installer in console mode (Java 17+, no GUI) and asserts
the frozen acceptance conditions, including the R2 repairs:

  1.  The installer JAR and its SHA-256 sidecar exist and match; the sidecar
      names only the sibling JAR so `sha256sum -c` works after download.
  2.  JAR contains en/zh/ja language resources (built-in langpacks and the
      locale-suffixed CustomLangPack variants), generated uninstaller support,
      one required common pack, one required Full-only plugin-payload pack
      (every bundled plugin JAR) and one optional metadata-only selection pack
      per non-core plugin, plus the complete Windows launch-helper payload.
  4.  Fresh Full installs every bundled JAR while disabledPlugins reflects the
      initial deselection; fresh Lite writes all bundled ids to disabledPlugins.
      Updates apply the new selection by changing only disabledPlugins and keep
      exact current-schema bytes when that selection is already unchanged.
  5.  Config handling never damages the source on malformed, strict-number,
      oversized (including the exact MAX+1 consumed-byte boundary), symlink,
      non-regular, foreign-format, or malformed-escape cases; every other
      parseable config — unknown fields, odd schemaVersion tokens, invalid
      values — is normalized to the current schema instead of aborting. A
      deterministic Java regression additionally covers strict number lexing,
      current-schema selection updates, config normalization, bounded reads
      with concurrent growth, and atomic REPLACE_EXISTING replacement. Retired
      descriptors are denied by the runtime's shared PluginJarContract boundary
      before entrypoint loading; the installer removes only JARs whose embedded
      descriptor proves an exact retired id.
  6.  Locale probes (eng/chn/jpn/kor) observe the translated Turboism-owned
      common-pack label, the localized wizard headline, and the localized
      Full and Lite mode names/descriptions emitted live by the installer.
  7.  Uninstall invokes the shipped generated uninstaller entrypoint
      (`java -Dturboism.uninstall.deleteConfig=... -jar <home>/Uninstaller/
      uninstaller.jar -console`) and waits for the SelfModifier background
      chain to reach its terminal state; both delete-config and
      preserve-config branches complete without retries; a synthetic
      third-party plugin file is left untouched; relocated copies of the
      shipped uninstaller cannot perform custom deletion in either a wrong
      shape or a matching `<unrelated>/Uninstaller/uninstaller.jar` shape,
      and the original home's custom sentinels survive the mismatched copy.
      verification-owned `-Djava.io.tmpdir=<task-temp>`; the fixed global
      `iz-Turboism.tmp` lock path is never created, overwritten, renamed or
      deleted — a read-only snapshot proves it untouched (absent stays
      absent; a pre-existing file/symlink/special path is byte/target/mode-
      identical at the end) — and cleanup is limited to paths owned by this
      verifier. Every captured Java subprocess runs under a deterministic
      UTF-8 console contract (JVM `-Dfile.encoding=UTF-8` and explicit
      Python `encoding="utf-8"`). macOS additionally checks that the
      installed uninstall.command is a regular non-symlink executable file.
  8.  The plugin payload matches the sole release-plugin allowlist
      `packaging/release-plugins.txt` exactly (the frozen 34 approved
      projects; runtime-owned core is never a payload plugin), and the three
      excluded public modules' IDs/JARs are absent from the payload, packs, and
      selection surface — the shared manifest is the regression oracle.
  9.  Windows x64 Full installs the complete release roster without any
      platform-specific managed runtime payload; Thin and Lite remain
      platform-independent byte-absence modes. Full upgrades preserve
      current-schema config bytes; Lite defaults all bundled plugin ids to
      disabledPlugins and keeps no plugin JARs.

Runnable on Linux/macOS/Windows with Java 17. stdlib-only.
"""

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

JAVA = "java"

_THIS_DIR = os.path.dirname(os.path.abspath(__file__))
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

import verify_installer_runtime as _rt
from verify_installer_config import (
    assert_config_merge,
    assert_config_ownership_gate,
    assert_fail_closed,
    assert_install_home_symlink_rejected,
    assert_invalid_runtime_values_normalized,
    assert_legacy_config_migration,
    assert_noop_selection_preserves_bytes,
    assert_number_preservation,
    assert_reselection,
    assert_retired_upgrade,
    assert_size_boundary,
    assert_strict_numbers_fail_closed,
)
from verify_installer_runtime import (
    EXCLUDED_PUBLIC_MODULES,
    MANIFEST_EXPECTED,
    TIMEOUT,
    assert_utf8_contract,
    check,
    clear_task_lock,
    fail,
    install_answers,
    java_cmd,
    run_console,
    run_java_regression,
)
from verify_installer_uninstall import (
    assert_global_lock_untouched,
    assert_jar_layout,
    assert_malformed_identity_safety,
    assert_malformed_utf8_fail_closed,
    assert_plugin_identity,
    assert_sidecar,
    assert_uninstall,
    snapshot_global_lock,
)

# The three installer locales (declaration order in installer.xml <locale>).
# The console language list is printed in that order; the indices are parsed
# from the first run's output rather than assumed.
LOCALES = ["eng", "chn", "jpn", "kor"]
LOCALIZED_PACK_LABEL = {
    "eng": "Turboism Core",
    "chn": "Turboism 核心",
    "jpn": "Turboism コア",
    "kor": "Turboism 코어",
}
LOCALIZED_HEADLINE = {
    "eng": "Welcome",
    "chn": "欢迎",
    "jpn": "ようこそ",
    # IzPack's bundled kor langpack leaves HelloPanel.headline untranslated (English).
    "kor": "Welcome",
}
LOCALIZED_EULA_MARKER = {
    "eng": "The Simplified Chinese text is authoritative",
    "chn": "本版本以简体中文文本为正式文本",
    "jpn": "簡体字中国語文を正文とします",
    "kor": "중국어 간체 본문이 정본",
}
# Turboism-owned InstallationGroupPanel strings (CustomLangPack): the
# install-side listener emits the localized mode name and description for
# both modes on every run, and the probes must observe them live.
LOCALIZED_MODE = {
    "eng": {
        "full": (
            "Full installation (bundled plugins)",
            "Installs the Turboism agent and all approved release plugins. You can deselect individual plugins on the next page.",
        ),
        "thin": (
            "Thin installation (bundled plugins)",
            "Installs the Turboism agent and all approved release plugins without an additional native runtime payload.",
        ),
        "lite": (
            "Lite installation (no plugins)",
            "Installs only the Turboism agent and common files. No first-party plugin JAR is copied.",
        ),
    },
    "chn": {
        "full": (
            "完整安装（发布插件）",
            "安装 Turboism 代理与全部获准发布的插件。可在下一页取消勾选个别插件。",
        ),
        "thin": (
            "轻量安装（发布插件）",
            "安装 Turboism 代理与全部获准发布的插件，不附带额外的原生运行时负载。",
        ),
        "lite": (
            "精简安装（不含插件）",
            "仅安装 Turboism 代理与公共文件，不复制任何第一方插件 JAR。",
        ),
    },
    "jpn": {
        "full": (
            "フルインストール（公開対象プラグイン）",
            "Turboism エージェントと公開が承認された全プラグインをインストールします。次のページで個別に選択を解除できます。",
        ),
        "thin": (
            "Thin インストール（公開対象プラグイン）",
            "Turboism エージェントと公開が承認された全プラグインをインストールします。追加のネイティブランタイムペイロードは含まれません。",
        ),
        "lite": (
            "ライトインストール（プラグインなし）",
            "Turboism エージェントと共通ファイルのみをインストールします。ファーストパーティプラグインの JAR はコピーされません。",
        ),
    },
    "kor": {
        "full": (
            "전체 설치(번들 플러그인 포함)",
            "Turboism 에이전트와 승인된 모든 공개 플러그인을 설치합니다. 다음 페이지에서 개별 플러그인을 선택 해제할 수 있습니다.",
        ),
        "thin": (
            "Thin 설치(번들 플러그인 포함)",
            "Turboism 에이전트와 승인된 모든 공개 플러그인을 설치하며, 추가 네이티브 런타임 페이로드는 포함하지 않습니다.",
        ),
        "lite": (
            "간편 설치(플러그인 없음)",
            "Turboism 에이전트와 공통 파일만 설치합니다. 퍼스트파티 플러그인 JAR은 복사되지 않습니다.",
        ),
    },
}
EULA_ACKNOWLEDGEMENT_TEXT = {
    "eng": (
        "Turboism is an independent third-party project, not an official Live2D product.",
        "Cubism still requires lawful authorization; Turboism does not provide, replace, or bypass license verification.",
        "user-authorized plugins, scripts, MCP, API, or automation can modify, overwrite, or delete project content",
        "Turboism is open source and provided as-is, without guarantees of continued compatibility, no errors, or successful recovery.",
    ),
    "chn": (
        "Turboism 是独立的第三方项目，并非 Live2D 的官方产品。",
        "Cubism 仍需要合法授权；Turboism 不提供、不替代也不绕过许可证验证。",
        "经用户授权的插件、脚本、MCP、API 或自动化操作可能修改、覆盖或删除项目内容",
        "Turboism 是开源软件，按现状提供，不保证持续兼容、无错误或能够成功恢复。",
    ),
    "jpn": (
        "Turboism は独立した第三者プロジェクトであり、Live2D の公式製品ではないことを理解します。",
        "Cubism には引き続き適法な許諾が必要であり、Turboism はライセンス検証を提供、代替、または回避しないことを理解します。",
        "ユーザーが許可したプラグイン、スクリプト、MCP、API、または自動化によりプロジェクト内容が変更、上書き、削除される場合があり",
        "Turboism はオープンソースであり現状有姿で提供され、継続的な互換性、無エラー、または復旧の成功は保証されないことを理解します。",
    ),
    "kor": (
        "Turboism은 독립적인 서드파티 프로젝트이며 Live2D의 공식 제품이 아님을 이해합니다.",
        "Cubism에는 여전히 적법한 허가가 필요하며, Turboism은 라이선스 검증을 제공·대체·우회하지 않음을 이해합니다.",
        "사용자가 허용한 플러그인, 스크립트, MCP, API 또는 자동화가 프로젝트 내용을 변경·덮어쓰기·삭제할 수 있음을 이해하며",
        "Turboism은 오픈 소스이며 있는 그대로 제공되고, 지속적인 호환성, 무오류 또는 성공적인 복구를 보장하지 않음을 이해합니다.",
    ),
}


def assert_eula_acknowledgement_rejection(jar, payload_plugins):
    """Verify declining a required EULA acknowledgement aborts console installation."""
    base = tempfile.mkdtemp(prefix="turboism-eula-reject ")
    target = os.path.join(base, "home")
    answers = install_answers("lite", target, payload_plugins=payload_plugins)
    answers[3] = "2"  # reject the first required acknowledgement
    clear_task_lock()
    rc, out = run_console(jar, answers)
    check("EULA acknowledgement rejection aborts console install", rc != 0, f"rc={rc}")
    check(
        "EULA acknowledgement rejection leaves payload absent",
        not os.path.lexists(os.path.join(target, "turboism-agent.jar")),
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_automated_eula_gate(jar):
    """Verify an incomplete automated EULA record is rejected before payload extraction."""
    base = tempfile.mkdtemp(prefix="turboism-eula-auto ")
    rejected = os.path.join(base, "rejected.xml")
    common = '<AutomatedInstallation langpack="eng">\n<panel id="eulaAcknowledgements">\n%s</panel>\n</AutomatedInstallation>\n'
    open(rejected, "w", encoding="utf-8").write(
        common % '<acknowledgement id="independent" accepted="true"/>\n'
    )
    # The compiled Java regression exercises accepted, omitted, false,
    # duplicate, and unknown records directly against the exact automation
    # helper. This live IzPack probe additionally proves sibling helper binding:
    # an incomplete record reaches the custom gate before payload extraction.
    clear_task_lock()
    proc = subprocess.run(
        java_cmd() + ["-jar", jar, "-auto", rejected],
        input="",
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        env=_rt.PROC_ENV,
        timeout=TIMEOUT,
    )
    check(
        "automated EULA incomplete record rejects",
        proc.returncode != 0,
        f"rc={proc.returncode} output={proc.stdout[-500:]}",
    )
    check(
        "automated EULA rejection names acknowledgement contract",
        "acknowledgement" in proc.stdout.lower(),
        proc.stdout[-500:],
    )
    shutil.rmtree(base, ignore_errors=True)


def load_plugin_inventory(payload):
    """Reads the bundled plugin ids/modules from the shared staged payload
    (the same single source the installer.xml generator uses)."""
    plugins = []
    for jar in sorted(os.listdir(os.path.join(payload, "plugins"))):
        if not jar.endswith(".jar"):
            continue
        with zipfile.ZipFile(os.path.join(payload, "plugins", jar)) as z:
            meta = json.loads(z.read("META-INF/turboism/plugin.json"))
        pid = meta.get("id")
        if not isinstance(pid, str) or not pid.strip():
            fail(f"anonymous plugin id in {jar}: plugin.json has no usable id")
        pid = pid.strip()
        plugins.append(
            {
                "module": jar[:-4],
                "id": pid,
                "name": meta.get("name", pid),
                "version": meta.get("version", ""),
                "description": meta.get("description", ""),
            }
        )
    ids = [p["id"] for p in plugins]
    duplicates = sorted({i for i in ids if ids.count(i) > 1})
    if duplicates:
        fail(f"duplicate plugin ids in staged payload: {duplicates}")
    plugins.sort(key=lambda p: p["id"])
    return plugins


def load_release_manifest(path):
    """Parses the sole release-plugin allowlist (packaging/release-plugins.txt)
    fail-closed: blank/comment lines, malformed or non-plugin entries,
    duplicates, unsorted order, or drift from the frozen 34-project allowlist
    are fatal. Returns the allowlisted plugin module names (manifest entries
    minus the runtime-owned core)."""
    check("release manifest exists", os.path.isfile(path), path)
    raw = open(path, encoding="utf-8").read().splitlines()
    invalid = [line for line in raw if not line.strip() or line.strip().startswith("#")]
    check("release manifest forbids blank/comment lines", not invalid, f"found={invalid[:3]}")
    lines = [line.strip() for line in raw if line.strip() and not line.strip().startswith("#")]
    entry = re.compile(r"^:plugins:[a-z0-9-]+$")
    malformed = [line for line in lines if not entry.match(line)]
    check("release manifest entries are plugin paths", not malformed, f"bad={malformed[:3]}")
    check("release manifest has no duplicates", len(set(lines)) == len(lines))
    check("release manifest is ASCII-sorted", lines == sorted(lines))
    check(
        "release manifest matches the frozen 34-project allowlist",
        lines == MANIFEST_EXPECTED,
        f"n={len(lines)}",
    )
    return [line[len(":plugins:") :] for line in lines]


_STRICT_VERSION_RE = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")


def load_plugin_metadata(manifest_path, modules):
    """Reads committed plugin.json descriptors for the given modules — the
    regression oracle for payload identity. The canonical
    packaging/release-plugins.txt path anchors the repository root; each
    descriptor is read only at the exact
    plugins/<module>/src/main/resources/META-INF/turboism/plugin.json path
    (no scans, no id/name inference). Fail-closed on manifest path shape,
    missing or non-regular descriptor, non-object JSON, blank/non-string
    id/name/version, and duplicate module or id. Returns
    {module: {"id": id, "name": name, "version": version}}; each plugin keeps
    its own descriptor version, independent of the framework version."""
    canonical = os.path.normpath(manifest_path)
    check(
        "release manifest path has canonical packaging shape",
        os.path.basename(canonical) == "release-plugins.txt"
        and os.path.basename(os.path.dirname(canonical)) == "packaging",
        canonical,
    )
    root = os.path.dirname(os.path.dirname(canonical))
    metadata = {}
    seen_ids = set()
    for module in modules:
        check("metadata module listed once", module not in metadata, module)
        descriptor = os.path.join(
            root,
            "plugins",
            module,
            "src",
            "main",
            "resources",
            "META-INF",
            "turboism",
            "plugin.json",
        )
        check(
            "plugin descriptor exists and is a regular file",
            os.path.isfile(descriptor) and not os.path.islink(descriptor),
            descriptor,
        )
        with open(descriptor, encoding="utf-8") as f:
            meta = json.load(f)
        check("plugin descriptor is a JSON object", isinstance(meta, dict), descriptor)
        pid = meta.get("id")
        pname = meta.get("name")
        pversion = meta.get("version")
        check(
            "plugin descriptor has nonblank string id",
            isinstance(pid, str) and bool(pid.strip()),
            descriptor,
        )
        check(
            "plugin descriptor has nonblank string name",
            isinstance(pname, str) and bool(pname.strip()),
            descriptor,
        )
        check(
            "plugin descriptor has strict MAJOR.MINOR.PATCH version",
            isinstance(pversion, str) and bool(_STRICT_VERSION_RE.match(pversion.strip())),
            descriptor,
        )
        check("plugin descriptor id unique across metadata", pid.strip() not in seen_ids, pid)
        seen_ids.add(pid.strip())
        metadata[module] = {
            "id": pid.strip(),
            "name": pname.strip(),
            "version": pversion.strip(),
        }
    return metadata


def discover_language_indices(jar):
    """Runs the installer console once, parses the language list, then quits
    at the welcome panel. Returns {iso3: index}."""
    base = tempfile.mkdtemp(prefix="turboism-langdisc ")
    clear_task_lock()
    rc, out = run_console(jar, ["0", "2"])
    indices = {}
    for line in out.splitlines():
        m = re.match(r"^(\d+)\s+\[[ x]\]\s+(\w+)$", line.strip())
        if m:
            indices[m.group(2).lower()] = int(m.group(1))
    shutil.rmtree(base, ignore_errors=True)
    for lang in LOCALES:
        check(
            f"language list contains {lang}",
            lang in indices,
            f"parsed={sorted(indices.keys())}",
        )
    check("language list has distinct indices", len(set(indices.values())) == len(indices))
    return indices


def assert_locale_probe(jar, payload_plugins, lang_index, iso3):
    """Installs in the given locale and observes live: the translated
    Turboism-owned common-pack label, the localized built-in wizard
    headline, and the localized Full/Lite mode names and descriptions
    emitted by the install-side listener through IzPack's message lookup."""
    base = tempfile.mkdtemp(prefix=f"turboism-locale-{iso3} ")
    target = os.path.join(base, "home with spaces")
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, lang_index=lang_index))
    check(f"locale {iso3} install exit 0", rc == 0, f"rc={rc}")
    check(
        f"locale {iso3} translated pack label",
        f"Pack '{LOCALIZED_PACK_LABEL[iso3]}' required" in out,
        "output did not contain the localized common pack label",
    )
    check(
        f"locale {iso3} built-in headline",
        LOCALIZED_HEADLINE[iso3] in out,
        "output did not contain the localized wizard headline",
    )
    check(
        f"locale {iso3} EULA text",
        LOCALIZED_EULA_MARKER[iso3] in out,
        "output did not contain the localized EULA",
    )
    for acknowledgement in EULA_ACKNOWLEDGEMENT_TEXT[iso3]:
        check(
            f"locale {iso3} EULA acknowledgement",
            acknowledgement in out,
            "output did not contain the localized acknowledgement",
        )
    for mode in ("full", "thin", "lite"):
        name, description = LOCALIZED_MODE[iso3][mode]
        check(
            f"locale {iso3} {mode} mode name",
            name in out,
            f"output did not contain the localized {mode} mode name",
        )
        check(
            f"locale {iso3} {mode} mode description",
            description in out,
            f"output did not contain the localized {mode} mode description",
        )
    shutil.rmtree(base, ignore_errors=True)


def assert_default_install_does_not_download_graal(jar, payload_plugins):
    """Verify default Lite installation does not provision a managed Graal runtime."""
    base = tempfile.mkdtemp(prefix="turboism-no-graal ")
    target = os.path.join(base, "home")
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target))
    check("default-unselected managed Graal install exits 0", rc == 0, f"rc={rc}")
    check(
        "default-unselected managed Graal creates no runtime",
        not os.path.lexists(os.path.join(target, "graal", "runtime")),
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_thin_install(jar, payload_plugins):
    """Verify Thin installation installs all bundled plugins enabled by default."""
    base = tempfile.mkdtemp(prefix="turboism-thin ")
    target = os.path.join(base, "home with spaces")
    clear_task_lock()
    rc, out = run_console(jar, install_answers("thin", target, payload_plugins=payload_plugins))
    check("thin install exit 0", rc == 0, f"rc={rc}")
    installed = sorted(os.listdir(os.path.join(target, "plugins")))
    expected_modules = sorted(p["module"] + ".jar" for p in payload_plugins)
    check("thin installs every bundled plugin jar", installed == expected_modules, str(installed))
    config = json.load(open(os.path.join(target, "config.json")))
    check("thin defaults all plugins enabled", "disabledPlugins" not in config)
    shutil.rmtree(base, ignore_errors=True)


def assert_lite_install(jar, payload_plugins):
    """Verify Lite installation skips plugin JARs, disables bundled IDs, and writes canonical config."""
    base = tempfile.mkdtemp(prefix="turboism-lite ")
    target = os.path.join(base, "home with spaces")
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target))
    check("lite install exit 0", rc == 0, f"rc={rc}")
    check("lite no plugins dir", not os.path.isdir(os.path.join(target, "plugins")))
    check("lite common pack required line", "Turboism Core' required" in out)
    config = json.load(open(os.path.join(target, "config.json")))
    expected = sorted(p["id"] for p in payload_plugins)
    check(
        "lite disabledPlugins == all bundled",
        config.get("disabledPlugins") == expected,
        str(config.get("disabledPlugins")),
    )
    check(
        "lite canonical fields",
        config["worktreeId"] == "turboism-runtime"
        and config["pluginDirs"] == ["plugins"]
        and config["format"] == "turboism.runtime.config"
        and config["schemaVersion"] == 1
        and config["launcher"] == {"cubismJvm": "bundled"},
    )
    ucmd = os.path.join(target, "uninstall.command")
    if sys.platform == "darwin":
        check(
            "mac uninstall.command is regular non-symlink",
            os.path.isfile(ucmd) and not os.path.islink(ucmd),
        )
        check("mac uninstall.command is executable", os.access(ucmd, os.X_OK))
    else:
        check("non-mac does not install uninstall.command", not os.path.lexists(ucmd))
    shutil.rmtree(base, ignore_errors=True)


def assert_full_payload_install(jar, payload_plugins):
    """Verify Full extraction on the native JVM and filesystem.

    ConfigMergeRegression.platformPolicy separately exercises Windows x64
    admission. Spoofing os.name for a whole IzPack process breaks JLine and
    target-path validation on non-Windows hosts; it is not Windows evidence.
    """
    base = tempfile.mkdtemp(prefix="turboism-full-payload ")
    target = os.path.join(base, "home")
    clear_task_lock()
    rc, out = run_console(
        jar,
        install_answers("full", target, payload_plugins=payload_plugins),
    )
    check("Full payload install exit 0", rc == 0, f"rc={rc} output={out[-2000:]}")
    check("Full payload writes config", os.path.isfile(os.path.join(target, "config.json")))
    check("Full payload installs agent", os.path.isfile(os.path.join(target, "turboism-agent.jar")))
    expected = sorted(p["module"] + ".jar" for p in payload_plugins)
    installed = sorted(os.listdir(os.path.join(target, "plugins")))
    check("Full payload installs every bundled plugin jar", installed == expected, str(installed))
    config = json.load(open(os.path.join(target, "config.json")))
    check(
        "Full payload all-selected omits empty disabledPlugins",
        config.get("disabledPlugins") in (None, []),
        str(config.get("disabledPlugins")),
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_full_install(jar, payload, payload_plugins):
    """Verify Full installation extracts all bundled JARs and records deselected IDs."""
    deselect = {payload_plugins[0]["id"], payload_plugins[-1]["id"]}
    base = tempfile.mkdtemp(prefix="turboism-full ")
    target = os.path.join(base, "full home")
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=deselect, payload_plugins=payload_plugins)
    )
    check("full install exit 0", rc == 0, f"rc={rc}")
    installed = sorted(os.listdir(os.path.join(target, "plugins")))
    # r6: the payload pack installs every bundled JAR, and a checkbox controls disabledPlugins only
    expected_modules = sorted(p["module"] + ".jar" for p in payload_plugins)
    check(
        "full installs every bundled jar (payload pack)",
        installed == expected_modules,
        str(installed),
    )
    config = json.load(open(os.path.join(target, "config.json")))
    check(
        "full disabledPlugins == deselected",
        config.get("disabledPlugins") == sorted(deselect),
        str(config.get("disabledPlugins")),
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_full_defaults_all(jar, payload_plugins):
    """Verify Full installation with default selections enables all bundled plugins."""
    base = tempfile.mkdtemp(prefix="turboism-fullall ")
    target = os.path.join(base, "home")
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=(), payload_plugins=payload_plugins)
    )
    check("full-all install exit 0", rc == 0, f"rc={rc}")
    installed = sorted(os.listdir(os.path.join(target, "plugins")))
    check(
        "full-all installs every plugin jar",
        installed == sorted(p["module"] + ".jar" for p in payload_plugins),
        str(installed),
    )
    config = json.load(open(os.path.join(target, "config.json")))
    check("full-all omits empty disabledPlugins", "disabledPlugins" not in config)
    shutil.rmtree(base, ignore_errors=True)


ALL_BUNDLED_IDS: list[str] = []


def main():
    """Run the end-to-end Java installer verification suite from CLI arguments."""
    global TASK_TMP, PROC_ENV
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--installer", required=True, help="path to TurboismInstaller-<version>.jar"
    )
    parser.add_argument("--sha256", required=True, help="path to the .sha256 sidecar")
    parser.add_argument("--payload", required=True, help="shared staged payload directory")
    parser.add_argument(
        "--regression-jar", required=True, help="path to the config-merge regression jar"
    )
    parser.add_argument("--manifest", required=True, help="path to packaging/release-plugins.txt")
    parser.add_argument(
        "--installer-xml", required=True, help="path to the generated IzPack installer.xml"
    )
    args = parser.parse_args()

    jar = os.path.abspath(args.installer)
    if not os.path.isfile(jar):
        fail(f"installer jar not found: {jar}")
    payload_plugins = load_plugin_inventory(args.payload)
    if len(payload_plugins) < 3:
        fail(f"payload plugin inventory too small: {len(payload_plugins)}")
    global ALL_BUNDLED_IDS
    ALL_BUNDLED_IDS = [p["id"] for p in payload_plugins]
    _rt.ALL_BUNDLED_IDS = ALL_BUNDLED_IDS
    print(f"verifying installer: {jar} ({len(payload_plugins)} bundled plugins)")

    # Shared-manifest + committed-descriptor regression oracle: the staged
    # payload must equal the allowlisted plugin modules (core excluded) and
    # never carry one of the three excluded public modules or their committed
    # ids; every included payload module's id/name is compared exactly to its
    # committed plugin.json descriptor (see assert_plugin_identity).
    manifest_modules = load_release_manifest(args.manifest)
    included_metadata = load_plugin_metadata(args.manifest, manifest_modules)
    excluded_metadata = load_plugin_metadata(args.manifest, list(EXCLUDED_PUBLIC_MODULES))
    shared_ids = {m["id"] for m in included_metadata.values()} & {
        m["id"] for m in excluded_metadata.values()
    }
    check(
        "included and excluded committed plugin ids are disjoint",
        not shared_ids,
        f"shared={sorted(shared_ids)}",
    )
    payload_modules = sorted(p["module"] for p in payload_plugins)
    check(
        "payload plugin modules equal manifest allowlist (core excluded)",
        payload_modules == sorted(manifest_modules),
        f"payload={payload_modules} manifest={sorted(manifest_modules)}",
    )
    payload_ids = set(p["id"] for p in payload_plugins)
    check("runtime-owned core absent from payload", "turboism.core" not in payload_ids)
    assert_plugin_identity(payload_plugins, included_metadata, excluded_metadata)

    # Verification-owned isolation root: every JVM (installer, uninstaller,
    # and SelfModifier child phases via TMPDIR/TEMP/TMP) uses this tmpdir.
    TASK_TMP = tempfile.mkdtemp(prefix="turboism-verify-")
    PROC_ENV = os.environ.copy()
    PROC_ENV["TMPDIR"] = TASK_TMP
    PROC_ENV["TEMP"] = TASK_TMP
    PROC_ENV["TMP"] = TASK_TMP
    _rt.TASK_TMP = TASK_TMP
    _rt.PROC_ENV = PROC_ENV
    # deterministic console: print UTF-8 evidence (zh/ja) on any host console
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass
    lock_state = snapshot_global_lock()
    assert_utf8_contract()
    try:
        run_java_regression(args.regression_jar)

        assert_sidecar(jar, args.sha256)
        assert_jar_layout(jar, args.payload, args.installer_xml)

        lang_indices = discover_language_indices(jar)
        for iso3 in LOCALES:
            assert_locale_probe(jar, payload_plugins, lang_indices[iso3], iso3)

        assert_eula_acknowledgement_rejection(jar, payload_plugins)
        assert_automated_eula_gate(jar)
        assert_default_install_does_not_download_graal(jar, payload_plugins)
        assert_lite_install(jar, payload_plugins)
        assert_install_home_symlink_rejected(jar)
        assert_full_payload_install(jar, payload_plugins)
        assert_thin_install(jar, payload_plugins)
        assert_full_defaults_all(jar, payload_plugins)
        assert_full_install(jar, args.payload, payload_plugins)
        assert_reselection(jar, payload_plugins)
        assert_noop_selection_preserves_bytes(jar, payload_plugins)
        assert_config_merge(jar, payload_plugins)
        assert_legacy_config_migration(jar, payload_plugins)
        assert_retired_upgrade(jar, payload_plugins)
        assert_number_preservation(jar, payload_plugins)
        assert_size_boundary(jar, payload_plugins)

        def malformed_setup(t):
            """Write syntactically invalid JSON to ``config.json``."""
            open(os.path.join(t, "config.json"), "w").write("{broken json!!!")

        assert_fail_closed(jar, "malformed", malformed_setup)
        assert_fail_closed(
            jar,
            "oversized",
            lambda t: open(os.path.join(t, "config.json"), "wb").write(b" " * (70 * 1024)),
        )
        unicode_escapes = {
            "bad-unicode-escape": b'{"x": "\\uZZZZ"}',
            "arabic-indic-unicode-escape": '{"x": "\\u١000"}'.encode(),
            "fullwidth-unicode-escape": '{"x": "\\u０000"}'.encode(),
        }
        for name, source in unicode_escapes.items():
            assert_fail_closed(
                jar,
                name,
                lambda t, source=source: open(os.path.join(t, "config.json"), "wb").write(source),
            )
        assert_strict_numbers_fail_closed(jar)
        assert_config_ownership_gate(jar)
        assert_invalid_runtime_values_normalized(jar)
        assert_malformed_utf8_fail_closed(jar)

        def symlink_setup(t):
            """Create a symlinked ``config.json`` when supported by the host OS."""
            try:
                os.symlink(os.path.join(t, "elsewhere.json"), os.path.join(t, "config.json"))
                return True
            except (OSError, NotImplementedError):
                print("  skip: symlink case (not supported on this host)")
                return False

        assert_fail_closed(jar, "symlink", symlink_setup)

        def fifo_setup(t):
            """Create a FIFO at ``config.json`` when supported by the host OS."""
            try:
                os.mkfifo(os.path.join(t, "config.json"))
                return True
            except (OSError, NotImplementedError, AttributeError):
                print("  skip: fifo case (not supported on this host)")
                return False

        assert_fail_closed(jar, "non-regular-fifo", fifo_setup)
        assert_fail_closed(jar, "not-a-file", lambda t: os.makedirs(os.path.join(t, "config.json")))
        assert_uninstall(jar, payload_plugins, delete_config=True)
        assert_uninstall(jar, payload_plugins, delete_config=False)

        # the uninstaller phases must have run inside the task tmpdir
        iz_logs = [f for f in os.listdir(TASK_TMP) if f.startswith("izpack") and f.endswith(".log")]
        check(
            "uninstaller phases confined to task tmpdir",
            len(iz_logs) >= 2,
            f"found={iz_logs[:5]}",
        )

        assert_malformed_identity_safety(jar, payload_plugins)

        assert_global_lock_untouched(lock_state)
        print("checkJavaInstaller passed: all acceptance conditions verified on this host.")
    finally:
        shutil.rmtree(TASK_TMP, ignore_errors=True)


if __name__ == "__main__":
    main()
