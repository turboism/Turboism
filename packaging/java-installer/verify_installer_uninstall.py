"""Uninstaller, JAR layout, SHA-256 sidecar, global lock, and plugin identity verification checks."""

from __future__ import annotations

import hashlib
import os
import shutil
import stat
import subprocess
import tempfile
import threading
import time
import zipfile

import verify_installer_runtime as _rt
from verify_installer_config import assert_fail_closed
from verify_installer_runtime import (
    ALGORITHM_COMPAT_ID,
    ALGORITHM_MODULE,
    ALGORITHM_NAME,
    EULA_ACKNOWLEDGEMENT_KEYS,
    EXCLUDED_PUBLIC_MODULES,
    GLOBAL_LOCK,
    RETIRED_MODULES,
    RETIRED_PLUGIN_IDS,
    UNINSTALL_DELETE_CONFIG_PROP,
    check,
    clear_task_lock,
    fail,
    install_answers,
    java_cmd,
    run_console,
)


def run_shipped_uninstaller(uninstaller_jar, delete_config, timeout=120):
    """Invokes the shipped generated uninstaller entrypoint exactly once:

        java -Dturboism.uninstall.deleteConfig=<true|false>
             -jar <home>/Uninstaller/uninstaller.jar -console

    The outer JVM (SelfModifier phase 1) exits quickly after spawning the
    background phase 2/3 chain; this helper waits for the chain to reach the
    terminal file state (Uninstaller dir and agent gone, runtime dirs gone,
    config per branch). No retries are performed.
    """
    cmd = java_cmd() + [
        "-D{}={}".format(UNINSTALL_DELETE_CONFIG_PROP, "true" if delete_config else "false"),
        "-jar",
        uninstaller_jar,
        "-console",
    ]
    proc = subprocess.Popen(
        cmd,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        bufsize=1,
        env=_rt.PROC_ENV,
    )
    chunks = []

    def reader():
        """Drain shipped uninstaller output lines into ``chunks``."""
        for line in proc.stdout:
            chunks.append(line)

    thread = threading.Thread(target=reader, daemon=True)
    thread.start()
    try:
        rc = proc.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        proc.kill()
        fail("uninstaller phase 1 timed out")
    thread.join(timeout=5)
    if rc != 0:
        fail("uninstaller entrypoint exited {}; output:\n{}".format(rc, "".join(chunks)))

    home = os.path.dirname(os.path.dirname(uninstaller_jar))
    deadline = time.time() + timeout
    while time.time() < deadline:
        un_gone = not os.path.exists(os.path.join(home, "Uninstaller"))
        agent_gone = not os.path.exists(os.path.join(home, "turboism-agent.jar"))
        runtime_dirs_gone = all(
            not os.path.exists(os.path.join(home, d)) for d in ("logs", "state", "cache")
        )
        cfg = os.path.join(home, "config.json")
        config_ok = (not os.path.exists(cfg)) if delete_config else os.path.isfile(cfg)
        if un_gone and agent_gone and runtime_dirs_gone and config_ok:
            return home
        time.sleep(0.5)
    fail(f"shipped uninstaller chain did not reach terminal state within {timeout}s (home={home})")


def assert_malformed_utf8_fail_closed(jar):
    """R14: canonical format/schema with a malformed UTF-8 byte inside an
    unrelated string must fail closed (nonzero install, source byte-identical).
    The strict decoder must never silently replace the byte and rewrite the
    field."""

    def setup(t):
        """Write a config.json containing an invalid UTF-8 byte sequence."""
        cfg = os.path.join(t, "config.json")
        with open(cfg, "wb") as f:
            f.write(b'{"format":"turboism.runtime.config","schemaVersion":1,"note":"a\xffb"}')

    assert_fail_closed(jar, "malformed-utf8", setup)


def assert_uninstall(jar, payload_plugins, delete_config):
    """Verify shipped uninstaller removes managed files while honoring ``delete_config``."""
    base = tempfile.mkdtemp(prefix="turboism-uninst-%s " % ("del" if delete_config else "keep"))
    target = os.path.join(base, "home")
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=(), payload_plugins=payload_plugins)
    )
    check("uninstall setup install exit 0", rc == 0, f"rc={rc}")
    # synthetic third-party plugin file + runtime dirs
    plugins_dir = os.path.join(target, "plugins")
    with open(os.path.join(plugins_dir, "third-party.jar"), "w") as f:
        f.write("synthetic third-party plugin")
    os.makedirs(os.path.join(target, "logs", "sub"))
    os.makedirs(os.path.join(target, "state"))
    os.makedirs(os.path.join(target, "cache"))
    if os.name == "nt":
        # A completed takeover cleanup must not leave the fixed installer backup
        # directory chain behind and keep an otherwise removable home alive.
        os.makedirs(os.path.join(target, "installer", "shortcut-backups"))
    uninstaller = os.path.join(target, "Uninstaller", "uninstaller.jar")
    home = run_shipped_uninstaller(uninstaller, delete_config)
    check("uninstall removes agent", not os.path.exists(os.path.join(home, "turboism-agent.jar")))
    check("uninstall removes uninstaller", not os.path.exists(os.path.join(home, "Uninstaller")))
    check(
        "uninstall removes runtime dirs",
        not os.path.exists(os.path.join(home, "logs"))
        and not os.path.exists(os.path.join(home, "state"))
        and not os.path.exists(os.path.join(home, "cache")),
    )
    if os.name == "nt":
        check(
            "uninstall removes empty takeover backup directories",
            not os.path.exists(os.path.join(home, "installer", "shortcut-backups"))
            and not os.path.exists(os.path.join(home, "installer")),
        )
    check(
        "uninstall preserves third-party plugin",
        os.path.isfile(os.path.join(home, "plugins", "third-party.jar")),
    )
    config = os.path.join(home, "config.json")
    if delete_config:
        check("uninstall deletes config.json", not os.path.exists(config))
    else:
        check("uninstall preserves config.json", os.path.isfile(config))
    shutil.rmtree(base, ignore_errors=True)


def run_relocated_uninstaller(copied_jar, cwd, timeout=120):
    """Runs a relocated copy of the shipped generated uninstaller exactly once
    (no retry, no bypass) with the delete-config property forced on, and
    returns (rc, output). The caller then waits for the SelfModifier chain's
    terminal state."""
    cmd = java_cmd() + [f"-D{UNINSTALL_DELETE_CONFIG_PROP}=true", "-jar", copied_jar, "-console"]
    proc = subprocess.Popen(
        cmd,
        cwd=cwd,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        bufsize=1,
        env=_rt.PROC_ENV,
    )
    chunks = []

    def reader():
        """Drain relocated uninstaller output lines into ``chunks``."""
        for line in proc.stdout:
            chunks.append(line)

    thread = threading.Thread(target=reader, daemon=True)
    thread.start()
    try:
        rc = proc.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        proc.kill()
        fail("relocated uninstaller phase 1 timed out; output:\n{}".format("".join(chunks)))
    thread.join(timeout=5)
    if rc != 0:
        fail("relocated uninstaller entrypoint exited {}; output:\n{}".format(rc, "".join(chunks)))
    return rc, "".join(chunks)


def wait_original_home_terminal(home, timeout=120):
    """The relocated copy's IzPack phase deletes the ORIGINAL install's
    installer-owned pack files (its embedded install.log records them); wait
    for that terminal state."""
    deadline = time.time() + timeout
    while time.time() < deadline:
        if not os.path.exists(os.path.join(home, "Uninstaller")) and not os.path.exists(
            os.path.join(home, "turboism-agent.jar")
        ):
            return
        time.sleep(0.5)
    fail(f"relocated uninstaller chain did not reach terminal state (home={home})")


def snapshot_paths(paths):
    """{name: (path, bytes|None)} — None means the file was absent."""
    snap = {}
    for name, path in paths.items():
        try:
            with open(path, "rb") as f:
                snap[name] = (path, f.read())
        except FileNotFoundError:
            snap[name] = (path, None)
    return snap


def assert_snapshot_unchanged(label, snap):
    """Verify every file captured in ``snap`` remains absent or byte-identical."""
    for name, (path, content) in snap.items():
        if content is None:
            check(f"{label}: {name} still absent", not os.path.exists(path))
            continue
        with open(path, "rb") as f:
            now = f.read()
        check(
            f"{label}: {name} byte-identical",
            now == content,
            f"content changed (len {len(content)} -> {len(now)})",
        )


def add_home_custom_sentinels(home):
    """Creates the custom-cleanup targets (config.json content snapshot is
    taken by the caller; here logs/state/cache and a third-party plugin jar)
    in an installed home."""
    plugins_dir = os.path.join(home, "plugins")
    with open(os.path.join(plugins_dir, "third-party.jar"), "w") as f:
        f.write("synthetic third-party plugin")
    os.makedirs(os.path.join(home, "logs"))
    os.makedirs(os.path.join(home, "state"))
    os.makedirs(os.path.join(home, "cache"))
    for p in (
        os.path.join(home, "logs", "a.log"),
        os.path.join(home, "state", "b"),
        os.path.join(home, "cache", "c"),
    ):
        with open(p, "w") as f:
            f.write("sentinel")
    return {
        "config": os.path.join(home, "config.json"),
        "logs": os.path.join(home, "logs", "a.log"),
        "state": os.path.join(home, "state", "b"),
        "cache": os.path.join(home, "cache", "c"),
        "third-party": os.path.join(plugins_dir, "third-party.jar"),
    }


def add_relocated_home_sentinels(relocated_home):
    """config.json + logs/state/cache sentinel files in a relocated home (the
    former user.dir fallback target)."""
    open(os.path.join(relocated_home, "config.json"), "w").write('{"worktreeId":"unrelated-home"}')
    for d, sentinel in (("logs", "a.log"), ("state", "b"), ("cache", "c")):
        os.makedirs(os.path.join(relocated_home, d))
        with open(os.path.join(relocated_home, d, sentinel), "w") as f:
            f.write("sentinel")
    return {
        "config": os.path.join(relocated_home, "config.json"),
        "logs": os.path.join(relocated_home, "logs", "a.log"),
        "state": os.path.join(relocated_home, "state", "b"),
        "cache": os.path.join(relocated_home, "cache", "c"),
    }


def assert_malformed_identity_safety(jar, payload_plugins):
    """Relocated copies of the shipped generated uninstaller must never
    perform custom deletion, in two shapes:
      (a) wrong shape: <workdir>/uninstaller.jar (no Uninstaller directory);
      (b) matching shape: <unrelated>/Uninstaller/uninstaller.jar — the shape
          matches, but the jar's embedded install.log still records the
          ORIGINAL install home, so the normalized-home binding fails closed.
    Each copy runs exactly once (no retry/bypass); the custom sentinels
    (config.json, logs, state, cache) in the relocated home must stay
    byte-identical, and the original installed home's own custom sentinels
    must not be custom-cleaned by the mismatched copy."""

    def fresh_install():
        """Perform a clean Full install and return ``(base, home, uninstaller_jar)``."""
        base = tempfile.mkdtemp(prefix="turboism-reloc ")
        home = os.path.join(base, "home")
        clear_task_lock()
        rc, out = run_console(
            jar, install_answers("full", home, deselect=(), payload_plugins=payload_plugins)
        )
        check("relocation setup install exit 0", rc == 0, f"rc={rc}")
        return base, home, os.path.join(home, "Uninstaller", "uninstaller.jar")

    # (a) wrong shape: <workdir>/uninstaller.jar
    base, home, uninstaller = fresh_install()
    workdir = os.path.join(base, "workdir")
    os.makedirs(workdir)
    malformed_jar = os.path.join(workdir, "uninstaller.jar")
    shutil.copy2(uninstaller, malformed_jar)
    open(os.path.join(workdir, "config.json"), "w").write('{"worktreeId":"unrelated-workdir"}')
    for d in ("logs", "state", "cache"):
        os.makedirs(os.path.join(workdir, d))
    work_sentinels = {
        "config": os.path.join(workdir, "config.json"),
        "logs": os.path.join(workdir, "logs", "a.log"),
        "state": os.path.join(workdir, "state", "b"),
        "cache": os.path.join(workdir, "cache", "c"),
    }
    with open(os.path.join(workdir, "logs", "a.log"), "w") as f:
        f.write("sentinel")
    with open(os.path.join(workdir, "state", "b"), "w") as f:
        f.write("sentinel")
    with open(os.path.join(workdir, "cache", "c"), "w") as f:
        f.write("sentinel")
    home_sentinels = add_home_custom_sentinels(home)
    work_snap = snapshot_paths(work_sentinels)
    home_snap = snapshot_paths(home_sentinels)
    run_relocated_uninstaller(malformed_jar, cwd=workdir)
    wait_original_home_terminal(home)
    assert_snapshot_unchanged("wrong-shape workdir", work_snap)
    assert_snapshot_unchanged("wrong-shape original home", home_snap)
    shutil.rmtree(base, ignore_errors=True)

    # (b) matching shape: <unrelated>/Uninstaller/uninstaller.jar
    base, home, uninstaller = fresh_install()
    unrelated = os.path.join(base, "unrelated")
    os.makedirs(os.path.join(unrelated, "Uninstaller"))
    copied = os.path.join(unrelated, "Uninstaller", "uninstaller.jar")
    shutil.copy2(uninstaller, copied)
    unrelated_sentinels = add_relocated_home_sentinels(unrelated)
    home_sentinels = add_home_custom_sentinels(home)
    unrelated_snap = snapshot_paths(unrelated_sentinels)
    home_snap = snapshot_paths(home_sentinels)
    run_relocated_uninstaller(copied, cwd=unrelated)
    wait_original_home_terminal(home)
    assert_snapshot_unchanged("matching-shape unrelated home", unrelated_snap)
    assert_snapshot_unchanged("matching-shape original home", home_snap)
    shutil.rmtree(base, ignore_errors=True)


def assert_jar_layout(jar, payload, installer_xml_path):
    """Verify installer JAR langpacks, EULA panels, and generated ``installer.xml`` layout."""
    with zipfile.ZipFile(jar) as z:
        names = set(z.namelist())
        for lang in ("eng", "chn", "jpn", "kor"):
            check(f"jar langpack {lang}", f"resources/langpacks/{lang}.xml" in names)
        for variant in ("", "_eng", "_chn", "_jpn", "_kor"):
            check(
                "jar custom langpack %s" % (variant or "base"),
                f"resources/CustomLangPack.xml{variant}" in names,
            )
        for iso3, suffix in (("eng", "_eng"), ("chn", "_chn"), ("jpn", "_jpn"), ("kor", "_kor")):
            text = z.read("resources/CustomLangPack.xml" + suffix).decode("utf-8")
            for key in EULA_ACKNOWLEDGEMENT_KEYS:
                check(
                    f"jar {iso3} localized EULA acknowledgement {key}",
                    f'id="EulaAcknowledgementPanel.{key}"' in text,
                )
        check(
            "generated installer.xml exists", os.path.isfile(installer_xml_path), installer_xml_path
        )
        installer_xml = open(installer_xml_path, encoding="utf-8").read()
        acknowledgement_panel = (
            'classname="dev.turboism.installer.EulaAcknowledgementPanel" id="eulaAcknowledgements"'
        )
        stock_eula_panel = 'classname="LicencePanel" id="eula"'
        check(
            "custom EULA acknowledgement panel precedes stock EULA",
            acknowledgement_panel in installer_xml
            and stock_eula_panel in installer_xml
            and installer_xml.index(acknowledgement_panel) < installer_xml.index(stock_eula_panel),
        )
        check(
            "jar uninstaller classes", "com/izforge/izpack/uninstaller/Uninstaller.class" in names
        )
        check(
            "jar uninstall listener",
            "dev/turboism/installer/TurboismUninstallerListener.class" in names,
        )
        check(
            "jar install listener",
            "dev/turboism/installer/TurboismInstallerListener.class" in names,
        )
        for class_name in (
            "EulaAcknowledgements",
            "EulaAcknowledgementPanel",
            "EulaAcknowledgementConsolePanel",
            "EulaAcknowledgementPanelAutomationHelper",
        ):
            check(
                "jar EULA acknowledgement class " + class_name,
                f"dev/turboism/installer/{class_name}.class" in names,
            )
        check("jar config template resource", "turboism/config.template.json" in names)
        eula_resources = {
            "resources/LicencePanel.eula": "EULA.en.txt",
            "resources/LicencePanel.eula_eng": "EULA.en.txt",
            "resources/LicencePanel.eula_chn": "EULA.zh-Hans.txt",
            "resources/LicencePanel.eula_jpn": "EULA.ja.txt",
            "resources/LicencePanel.eula_kor": "EULA.ko.txt",
        }
        for resource, staged_name in eula_resources.items():
            check(f"jar EULA resource {resource}", resource in names)
            expected = open(os.path.join(payload, staged_name), "rb").read()
            check(f"jar EULA resource {resource} byte-identical", z.read(resource) == expected)
        agent_path = os.path.join(payload, "turboism-agent.jar")
        with zipfile.ZipFile(agent_path) as agent:
            check(
                "staged agent contains managed Graal CLI",
                "dev/turboism/graal/ManagedGraalRuntimeCli.class" in agent.namelist(),
            )
        core_pack_name = "resources/packs/pack-Turboism Core"
        check("jar Windows core pack", core_pack_name in names)
        managed_pack_names = [
            name for name in names if name.startswith("resources/packs/pack-") and "GraalVM" in name
        ]
        check(
            "jar has one optional managed Graal pack",
            len(managed_pack_names) == 1,
            f"packs={managed_pack_names}",
        )
        core_pack = z.read(core_pack_name)
        graal_library_root = os.path.join(payload, "graal", "lib")
        check(
            "staged Windows Graal host library directory exists",
            os.path.isdir(graal_library_root),
            graal_library_root,
        )
        required_graal_prefixes = ("sdk-",)
        graal_libraries = sorted(
            name for name in os.listdir(graal_library_root) if name.endswith(".jar")
        )
        for prefix in required_graal_prefixes:
            matches = [name for name in graal_libraries if name.startswith(prefix)]
            check(
                f"staged Windows Graal library {prefix}",
                bool(matches),
                f"libraries={graal_libraries}",
            )
            for name in matches:
                with open(os.path.join(graal_library_root, name), "rb") as f:
                    check(f"jar embeds Windows Graal library {name}", f.read() in core_pack)
        for helper in (
            "launch-cubism-turboism.ps1",
            "cubism-launch-common.ps1",
            "configure_turboism.ps1",
            "install-managed-graal.ps1",
        ):
            staged = os.path.join(payload, helper)
            check(
                f"staged Windows helper {helper} is regular",
                os.path.isfile(staged) and not os.path.islink(staged),
                staged,
            )
            with open(staged, "rb") as f:
                helper_bytes = f.read()
            check(f"staged Windows helper {helper} is non-empty", bool(helper_bytes))
            check(f"jar Windows helper {helper} embedded in core pack", helper_bytes in core_pack)


def assert_sidecar(jar, sha_path):
    """Verifies a portable sibling SHA-256 sidecar for the installer JAR."""
    check("sidecar exists", os.path.isfile(sha_path), sha_path)
    content = open(sha_path).read()
    actual = hashlib.sha256(open(jar, "rb").read()).hexdigest()
    expected = f"{actual}  {os.path.basename(jar)}\n"
    check("sidecar has portable 'hash  filename' format", content == expected, repr(content))


def snapshot_global_lock():
    """Read-only snapshot of the fixed global iz-Turboism.tmp path (the
    IzPack lock used by installers of this and other processes). R15: the
    verifier never creates, overwrites, renames or deletes it — if it is
    absent before, it must stay absent; if a concurrently starting real
    installer holds it, its type/content or symlink target is recorded and
    re-verified at the end, without changing or following an unsafe special
    path. Returns one of ("absent",), ("file", bytes|None),
    ("symlink", target), ("special", st_mode); None bytes mean the file
    existed but could not be read (e.g. held open by another process)."""
    if not os.path.lexists(GLOBAL_LOCK):
        return ("absent",)
    st = os.lstat(GLOBAL_LOCK)
    if stat.S_ISLNK(st.st_mode):
        return ("symlink", os.readlink(GLOBAL_LOCK))
    if stat.S_ISREG(st.st_mode):
        try:
            with open(GLOBAL_LOCK, "rb") as f:
                return ("file", f.read())
        except OSError:
            return ("file", None)
    return ("special", st.st_mode)


def assert_global_lock_untouched(before):
    """The global lock path must be exactly as snapshot_global_lock recorded
    before the matrix ran: absent stays absent (the verifier never created a
    sentinel there), and a pre-existing file/symlink/special path is
    unchanged. There is deliberately no cleanup function that unlinks the
    global path; only the verifier-owned _rt.TASK_TMP/iz-Turboism.tmp is cleared
    between runs (clear_task_lock)."""
    now = snapshot_global_lock()
    if before[0] == "absent":
        check(
            "global lock path absent before and after",
            now[0] == "absent",
            "path appeared during verification",
        )
    elif before[0] == "file":
        if before[1] is None:
            check(
                "global lock path still present (unreadable)",
                now[0] == "file" and now[1] is None,
                "state changed",
            )
        else:
            check(
                f"global lock file {GLOBAL_LOCK} byte-identical",
                now[0] == "file" and now[1] == before[1],
                "content changed",
            )
    elif before[0] == "symlink":
        check(
            "global lock symlink target unchanged",
            now[0] == "symlink" and now[1] == before[1],
            "target changed",
        )
    else:
        check(
            "global lock special path unchanged",
            now[0] == "special" and now[1] == before[1],
            "mode changed",
        )


def assert_plugin_identity(payload_plugins, included_metadata, excluded_metadata):
    """Built-JAR metadata is the identity authority (never module-name or
    filename derived); committed plugin.json descriptors are the regression
    oracle. Asserts every included payload module's id/name matches its
    descriptor and its version matches the Gradle-stamped framework API
    version; excluded modules and their committed ids are absent, the
    renamed algorithm display identity plus its compatibility id holds, and
    the required present/absent plugin facts hold."""
    by_module = {p["module"]: p for p in payload_plugins}
    actual = {
        module: {
            "id": p["id"],
            "name": p["name"],
            "version": p["version"],
        }
        for module, p in by_module.items()
    }
    check(
        "included payload identities match committed metadata and build version (module+id+name+version)",
        actual == included_metadata,
        f"actual={sorted(actual.items())} expected={sorted(included_metadata.items())}",
    )
    found_modules = set(by_module) & set(EXCLUDED_PUBLIC_MODULES)
    check(
        "excluded public modules absent from payload",
        not found_modules,
        f"found={sorted(found_modules)}",
    )
    excluded_ids = {m["id"] for m in excluded_metadata.values()}
    found_ids = set(p["id"] for p in payload_plugins) & excluded_ids
    check("excluded public ids absent from payload", not found_ids, f"found={sorted(found_ids)}")
    found_retired_modules = sorted(set(by_module) & set(RETIRED_MODULES))
    check(
        "retired fake modules absent from payload",
        not found_retired_modules,
        f"found={found_retired_modules}",
    )
    found_retired_ids = sorted(p["id"] for p in payload_plugins if p["id"] in RETIRED_PLUGIN_IDS)
    check(
        "retired fake ids absent from payload",
        not found_retired_ids,
        f"found={found_retired_ids}",
    )
    alg = by_module.get(ALGORITHM_MODULE)
    check(
        "algorithm module carries renamed display identity + compatibility id",
        alg is not None and alg["name"] == ALGORITHM_NAME and alg["id"] == ALGORITHM_COMPAT_ID,
        "actual=%s" % (alg or "absent"),
    )
    for module, expected_name in (
        ("parameter-batch-transfer", "Parameter Batch Transfer"),
        ("perf-stats", "Performance Statistics"),
        ("webdav-backup", "WebDAV Auto-Backup Sync Plugin"),
        ("mcp", "Turboism MCP Server"),
    ):
        p = by_module.get(module)
        check(
            f"payload includes {expected_name} ({module})",
            p is not None
            and p["name"] == expected_name
            and p["id"] == included_metadata[module]["id"],
            "actual=%s" % (p or "absent"),
        )
    for module, expected_name in (
        ("parameter", "Parameter Tools Plugin"),
        ("project-inspector", "Project Inspector"),
    ):
        check(
            f"payload excludes {expected_name} ({module})",
            module not in by_module,
            "found=%s" % (by_module.get(module) or "absent"),
        )
