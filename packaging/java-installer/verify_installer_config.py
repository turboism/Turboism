"""Configuration merge, upgrade, normalization, and fail-closed verification checks."""

from __future__ import annotations

import json
import math
import os
import shutil
import tempfile

from verify_installer_runtime import (
    RETIRED_PLUGIN_IDS,
    check,
    clear_task_lock,
    install_answers,
    run_console,
    write_fixture_jar,
)


def assert_reselection(jar, payload_plugins):
    """A Full update applies the current checkbox selection to disabledPlugins only."""
    bundled = [p["id"] for p in payload_plugins]
    first = bundled[0]
    unrelated = "dev.turboism.plugin.not-bundled"
    base = tempfile.mkdtemp(prefix="turboism-reselect ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    existing = {
        "format": "turboism.runtime.config",
        "schemaVersion": 1,
        "worktreeId": "old-worktree",
        "pluginDirs": ["plugins"],
        "disabledPlugins": [first, unrelated],
        "logLevel": "DEBUG",
    }
    config_path = os.path.join(target, "config.json")
    with open(config_path, "w") as f:
        json.dump(existing, f, indent=2)
    config_before = open(config_path, "rb").read()
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=(), payload_plugins=payload_plugins)
    )
    check("reselection install exit 0", rc == 0, f"rc={rc}")
    installed = sorted(os.listdir(os.path.join(target, "plugins")))
    check(
        "reselection installs every bundled jar",
        installed == sorted(p["module"] + ".jar" for p in payload_plugins),
        str(installed),
    )
    check(
        "reselection rewrites config when the enabled set changes",
        open(config_path, "rb").read() != config_before,
    )
    config = json.load(open(config_path))
    disabled = config.get("disabledPlugins", [])
    check(
        "reselection enables previously disabled bundled plugin",
        first not in disabled,
        str(disabled),
    )
    check("reselection preserves unrelated disabled id", unrelated in disabled, str(disabled))
    check("reselection preserves other fields", config.get("logLevel") == "DEBUG")
    check(
        "reselection preserves worktree and plugin paths",
        config.get("worktreeId") == "old-worktree" and config.get("pluginDirs") == ["plugins"],
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_noop_selection_preserves_bytes(jar, payload_plugins):
    """A current v1 document is not reformatted when selection is already identical."""
    unrelated = "dev.turboism.plugin.not-bundled"
    base = tempfile.mkdtemp(prefix="turboism-noop-selection ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    config_path = os.path.join(target, "config.json")
    original = (
        '{\n  "format": "turboism.runtime.config",\n'
        '  "schemaVersion": 1,\n'
        '  "worktreeId": "noop-runtime",\n'
        '  "disabledPlugins": ["' + unrelated + '"]\n}\n'
    )
    with open(config_path, "w", encoding="utf-8", newline="") as stream:
        stream.write(original)
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=(), payload_plugins=payload_plugins)
    )
    check("no-op selection install exit 0", rc == 0, f"rc={rc}")
    check(
        "no-op selection preserves current config bytes",
        open(config_path, "rb").read() == original.encode("utf-8"),
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_legacy_config_migration(jar, payload_plugins):
    """The listener migrates v0, validates v1, then applies the selected mode."""
    unrelated = "dev.turboism.plugin.not-bundled"
    base = tempfile.mkdtemp(prefix="turboism-legacy-config ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    legacy = {
        "worktreeId": "legacy-runtime",
        "pluginDirs": ["custom-plugins"],
        "disabledPlugins": [unrelated],
        "logLevel": "DEBUG",
        "cubismJvm": "bundled",
    }
    config_path = os.path.join(target, "config.json")
    with open(config_path, "w") as f:
        json.dump(legacy, f, indent=2)
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, payload_plugins=payload_plugins))
    check("legacy config migration exit 0", rc == 0, f"rc={rc}")
    migrated = json.load(open(config_path))
    check(
        "legacy config migrated to v1",
        migrated.get("format") == "turboism.runtime.config" and migrated.get("schemaVersion") == 1,
    )
    check(
        "legacy migration preserves user settings",
        migrated.get("worktreeId") == "legacy-runtime"
        and migrated.get("pluginDirs") == ["custom-plugins"]
        and migrated.get("logLevel") == "DEBUG",
    )
    disabled = migrated.get("disabledPlugins", [])
    check(
        "legacy Lite migration disables every bundled plugin",
        all(p["id"] in disabled for p in payload_plugins),
        str(disabled),
    )
    check(
        "legacy migration preserves unrelated disabled plugin", unrelated in disabled, str(disabled)
    )
    check(
        "legacy migration moves JVM choice",
        migrated.get("launcher", {}).get("cubismJvm") == "bundled",
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_config_merge(jar, payload_plugins):
    """Verify Lite upgrade merges disabledPlugins while preserving unrelated config fields."""
    unrelated = "dev.turboism.plugin.other"
    base = tempfile.mkdtemp(prefix="turboism-merge ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    existing = {
        "format": "turboism.runtime.config",
        "schemaVersion": 1,
        "worktreeId": "old-worktree",
        "pluginDirs": ["plugins"],
        "disabledPlugins": [payload_plugins[0]["id"], unrelated],
        "logLevel": "DEBUG",
        "maxLogStorageMiB": 128,
        "hooks": {
            "disabledIds": ["cubism.mesh.mirror-axis"],
            "denylistedClasses": [],
            "startup": {"skipSplash": True},
        },
        "diagnostics": {"enabled": True, "outputPath": "diagnostics/"},
    }
    config_path = os.path.join(target, "config.json")
    with open(config_path, "w") as f:
        json.dump(existing, f, indent=2)
    config_before = open(config_path, "rb").read()
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, payload_plugins=payload_plugins))
    check("current-config update exit 0", rc == 0, f"rc={rc}")
    check(
        "current-config selection change rewrites bytes",
        open(config_path, "rb").read() != config_before,
    )
    config = json.load(open(config_path))
    disabled = config.get("disabledPlugins", [])
    check(
        "current-config Lite disables every bundled plugin",
        all(p["id"] in disabled for p in payload_plugins),
        str(disabled),
    )
    check(
        "current-config preserves unrelated disabled plugin", unrelated in disabled, str(disabled)
    )
    for field in (
        "worktreeId",
        "pluginDirs",
        "logLevel",
        "maxLogStorageMiB",
        "hooks",
        "diagnostics",
    ):
        check("current-config preserves " + field, config.get(field) == existing[field])
    shutil.rmtree(base, ignore_errors=True)


def assert_retired_upgrade(jar, payload_plugins):
    """Managed upgrade over an existing install carrying retired official JARs
    and retired disabledPlugins ids (retirement slice): JARs whose embedded id
    is retired are removed even under a renamed filename; unreadable JARs,
    foreign-id JARs, non-JAR files and everything outside the managed plugins
    directory are preserved with actionable diagnostics; exactly the
    retired/superseded ids are pruned from disabledPlugins; unrelated config
    fields survive. The superseded webdav-backup id covers the real pre-rename
    backup.jar, while its replacement webdav-backup.jar must survive."""
    unrelated = "dev.turboism.plugin.not-bundled"
    base = tempfile.mkdtemp(prefix="turboism-retire ")
    target = os.path.join(base, "home")
    plugins = os.path.join(target, "plugins")
    os.makedirs(plugins)
    existing = {
        "format": "turboism.runtime.config",
        "schemaVersion": 1,
        "worktreeId": "old-worktree",
        "pluginDirs": ["plugins"],
        "disabledPlugins": RETIRED_PLUGIN_IDS + [unrelated],
        "logLevel": "DEBUG",
    }
    config_path = os.path.join(target, "config.json")
    with open(config_path, "w") as f:
        json.dump(existing, f, indent=2)
    config_before = open(config_path, "rb").read()
    # retired embedded ids: canonical and renamed filenames
    write_fixture_jar(os.path.join(plugins, "log-filter.jar"), "dev.turboism.plugin.logfilter")
    write_fixture_jar(os.path.join(plugins, "renamed-archive.jar"), "dev.turboism.plugin.renderopt")
    # known retired filename with a foreign id -> preserved
    write_fixture_jar(os.path.join(plugins, "clip-mask.jar"), "dev.turboism.plugin.someone-else")
    # retained successor id under a non-payload name -> preserved
    write_fixture_jar(
        os.path.join(plugins, "successor-copy.jar"), "dev.turboism.plugin.clipmask-viewer"
    )
    # webdav-backup rename: the stale pre-rename JAR goes, its replacement stays
    write_fixture_jar(os.path.join(plugins, "backup.jar"), "dev.turboism.plugin.backup")
    write_fixture_jar(os.path.join(plugins, "webdav-backup-old.jar"), "dev.turboism.plugin.backup")
    write_fixture_jar(os.path.join(plugins, "webdav-backup.jar"), "dev.turboism.plugin.webdav")
    # unreadable entries -> preserved
    with open(os.path.join(plugins, "perf-opt.jar"), "wb") as f:
        f.write(b"not a zip archive")
    with open(os.path.join(plugins, "notes.txt"), "w") as f:
        f.write("not a jar")
    # outside the managed plugins directory -> never inspected or changed
    outside_jar = os.path.join(base, "outside-log-filter.jar")
    write_fixture_jar(outside_jar, "dev.turboism.plugin.logfilter")
    clear_task_lock()
    rc, out = run_console(
        jar, install_answers("full", target, deselect=(), payload_plugins=payload_plugins)
    )
    check("retired upgrade install exit 0", rc == 0, f"rc={rc}")
    check(
        "retired canonical jar removed", not os.path.exists(os.path.join(plugins, "log-filter.jar"))
    )
    check(
        "retired renamed jar removed",
        not os.path.exists(os.path.join(plugins, "renamed-archive.jar")),
    )
    check("foreign-id jar preserved", os.path.exists(os.path.join(plugins, "clip-mask.jar")))
    check(
        "retained successor jar preserved",
        os.path.exists(os.path.join(plugins, "successor-copy.jar")),
    )
    check("stale backup.jar removed", not os.path.exists(os.path.join(plugins, "backup.jar")))
    check(
        "renamed stale backup jar removed",
        not os.path.exists(os.path.join(plugins, "webdav-backup-old.jar")),
    )
    check(
        "webdav-backup.jar replacement preserved",
        os.path.exists(os.path.join(plugins, "webdav-backup.jar")),
    )
    check("unreadable jar preserved", os.path.exists(os.path.join(plugins, "perf-opt.jar")))
    check("non-jar file preserved", os.path.exists(os.path.join(plugins, "notes.txt")))
    check("outside-home retired jar untouched", os.path.exists(outside_jar))
    check(
        "removal diagnostics emitted",
        "removed retired plugin" in out,
        "console:{}".format([line for line in out.splitlines() if "retired" in line][:4]),
    )
    check(
        "preservation diagnostics emitted",
        "is not retired" in out,
        "console:{}".format([line for line in out.splitlines() if "retired" in line][:4]),
    )
    check(
        "retired upgrade updates current config selection",
        open(config_path, "rb").read() != config_before,
    )
    config = json.load(open(config_path))
    disabled = config.get("disabledPlugins", [])
    check(
        "retired ids are pruned from disabledPlugins",
        not any(d in disabled for d in RETIRED_PLUGIN_IDS),
        str(disabled),
    )
    check("unrelated disabled id preserved", unrelated in disabled, str(disabled))
    check("retired upgrade preserves other fields", config.get("logLevel") == "DEBUG")
    shutil.rmtree(base, ignore_errors=True)


def assert_number_preservation(jar, payload_plugins):
    """Opaque diagnostics numbers survive a selection rewrite without precision loss."""
    base = tempfile.mkdtemp(prefix="turboism-numbers ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    existing = (
        '{"format":"turboism.runtime.config","schemaVersion":1,'
        '"worktreeId":"number-runtime","pluginDirs":["plugins"],'
        '"diagnostics":{"bigInt":123456789012345678901234567890,'
        '"hugeExp":1e400,"exp":1.5e10,"tiny":0.0000001,'
        '"negExp":-2.5e-300},'
        '"disabledPlugins":["' + payload_plugins[0]["id"] + '"]}'
    )
    config_path = os.path.join(target, "config.json")
    with open(config_path, "w") as f:
        f.write(existing)
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, payload_plugins=payload_plugins))
    check("number-preservation install exit 0", rc == 0, f"rc={rc}")
    text = open(config_path).read()
    check(
        "numbers never serialized as Infinity/NaN",
        "Infinity" not in text and "NaN" not in text,
        text[:240],
    )
    check("large exponent remains valid JSON", "1E+400" in text, text[:240])
    parsed = json.loads(text)
    diagnostics = parsed.get("diagnostics", {})
    check(
        "big integer preserved exactly",
        diagnostics.get("bigInt") == 123456789012345678901234567890,
        str(diagnostics.get("bigInt")),
    )
    check("exponent value survives", math.isinf(diagnostics.get("hugeExp")))
    check("decimal exponent preserved", diagnostics.get("exp") == 1.5e10)
    check("tiny decimal preserved", diagnostics.get("tiny") == 0.0000001)
    check("negative exponent preserved", diagnostics.get("negExp") == -2.5e-300)
    shutil.rmtree(base, ignore_errors=True)


def assert_size_boundary(jar, payload_plugins):
    """Exactly MAX_CONFIG_BYTES of valid v1 is accepted; one more byte fails closed."""
    base = tempfile.mkdtemp(prefix="turboism-size ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    # Valid JSON of exactly MAX bytes: opaque diagnostics holds three strings at
    # the parser's per-string bound, followed by legal trailing whitespace.
    parts = [
        '{"format":"turboism.runtime.config","schemaVersion":1,'
        '"worktreeId":"size-runtime","diagnostics":{'
    ]
    for index in range(3):
        if index:
            parts.append(",")
        parts.append(f'"p{index}":"{"x" * (16 * 1024)}"')
    body = "".join(parts) + "}}"
    spaces = 64 * 1024 - len(body)
    check("size boundary construction fits with padding", spaces >= 0)
    exact = body + " " * spaces
    check("size boundary construction is exact", len(exact.encode("utf-8")) == 64 * 1024)
    cfg = os.path.join(target, "config.json")
    with open(cfg, "wb") as f:
        f.write(exact.encode("utf-8"))
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, payload_plugins=payload_plugins))
    check("exact MAX-byte current config is admitted (exit 0)", rc == 0, f"rc={rc}")
    config = json.load(open(cfg))
    check(
        "exact MAX-byte config preserves diagnostics",
        config.get("diagnostics", {}).get("p0") == "x" * (16 * 1024)
        and config.get("diagnostics", {}).get("p2") == "x" * (16 * 1024),
    )
    maxPlusOne = exact.encode("utf-8") + b" "
    with open(cfg, "wb") as f:
        f.write(maxPlusOne)
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target, payload_plugins=payload_plugins))
    check("MAX+1-byte config aborts install", rc != 0, f"rc={rc}")
    check(
        "MAX+1-byte config source intact", open(cfg, "rb").read() == maxPlusOne, "content changed"
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_fail_closed(jar, name, setup, expect_rc_nonzero=True):
    """Verify an invalid existing config.json aborts installation without mutating the source."""
    base = tempfile.mkdtemp(prefix=f"turboism-fail-{name} ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    if setup(target) is False:
        shutil.rmtree(base, ignore_errors=True)
        return
    before = {}
    cfg = os.path.join(target, "config.json")
    if os.path.lexists(cfg):
        if os.path.islink(cfg):
            before["type"] = "symlink"
            before["bytes"] = os.readlink(cfg)
        elif os.path.isfile(cfg):
            before["type"] = "file"
            before["bytes"] = open(cfg, "rb").read()
        else:
            # non-regular target (directory, fifo, ...)
            before["type"] = "special"
            before["mode"] = os.lstat(cfg).st_mode
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target))
    check(f"{name} aborts install", expect_rc_nonzero and rc != 0, f"rc={rc}")
    if "type" in before:
        if before["type"] == "symlink":
            check(
                f"{name} source symlink untouched",
                os.path.islink(cfg) and os.readlink(cfg) == before["bytes"],
            )
        elif before["type"] == "file":
            check(f"{name} source intact", open(cfg, "rb").read() == before["bytes"])
        else:
            check(f"{name} source type untouched", os.lstat(cfg).st_mode == before["mode"])
    else:
        check(f"{name} source untouched", os.path.isdir(cfg))
    shutil.rmtree(base, ignore_errors=True)


def assert_install_home_symlink_rejected(jar):
    """Verify installation rejects a symlinked target home without touching its destination."""
    base = tempfile.mkdtemp(prefix="turboism-home-link ")
    outside = os.path.join(base, "outside")
    target = os.path.join(base, "home")
    os.makedirs(outside)
    sentinel = os.path.join(outside, "sentinel")
    open(sentinel, "wb").write(b"preserve")
    try:
        os.symlink(outside, target)
    except (OSError, NotImplementedError):
        print("  skip: install-home symlink case (not supported on this host)")
        shutil.rmtree(base, ignore_errors=True)
        return
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target))
    check("install-home symlink aborts Lite", rc != 0, f"rc={rc}")
    check("install-home symlink remains a link", os.path.islink(target))
    check(
        "install-home symlink target remains unchanged",
        os.listdir(outside) == ["sentinel"] and open(sentinel, "rb").read() == b"preserve",
    )
    shutil.rmtree(base, ignore_errors=True)


def assert_strict_numbers_fail_closed(jar):
    """RFC 8259 number lexing is strict: leading zeros, missing fraction or
    exponent digits and other malformed spellings fail closed."""
    cases = {
        "leading-zero": '{"format":"turboism.runtime.config","schemaVersion":1,"x":01}',
        "leading-zero-neg": '{"format":"turboism.runtime.config","schemaVersion":1,"x":-01}',
        "missing-fraction-digits": '{"format":"turboism.runtime.config","schemaVersion":1,"x":1.}',
        "missing-exp-digits": '{"format":"turboism.runtime.config","schemaVersion":1,"x":1e}',
        "missing-exp-sign-digits": '{"format":"turboism.runtime.config","schemaVersion":1,"x":1e+}',
        "bare-plus": '{"format":"turboism.runtime.config","schemaVersion":1,"x":+1}',
        "double-dot": '{"format":"turboism.runtime.config","schemaVersion":1,"x":1.2.3}',
    }
    for name, text in cases.items():
        assert_fail_closed(
            jar,
            "strict-number-" + name,
            lambda t, text=text: open(os.path.join(t, "config.json"), "w").write(text),
        )


def assert_normalized_install(jar, name, text, dropped=(), carried=None):
    """An ownable but non-v1 document normalizes to v1 and the install
    completes: the source is upgraded, valid values carry, and unknown or
    invalid fields are dropped."""
    base = tempfile.mkdtemp(prefix=f"turboism-norm-{name} ")
    target = os.path.join(base, "home")
    os.makedirs(target)
    cfg = os.path.join(target, "config.json")
    with open(cfg, "w") as f:
        f.write(text)
    clear_task_lock()
    rc, out = run_console(jar, install_answers("lite", target))
    check(f"{name} installs via normalization", rc == 0, f"rc={rc}")
    config = json.load(open(cfg))
    check(
        f"{name} normalized to current v1",
        config.get("format") == "turboism.runtime.config" and config.get("schemaVersion") == 1,
    )
    for field in dropped:
        check(f"{name} drops {field}", field not in config)
    for field, value in (carried or {}).items():
        check(f"{name} preserves {field}", config.get(field) == value)
    shutil.rmtree(base, ignore_errors=True)


def assert_config_ownership_gate(jar):
    """Only a document declaring a foreign product format fails closed; every
    other parseable config — odd schemaVersion tokens, missing identity,
    unknown fields — is normalized to v1 instead of aborting the install."""
    assert_fail_closed(
        jar,
        "canonical-wrong-format",
        lambda t: open(os.path.join(t, "config.json"), "w").write(
            '{"format":"other.runtime.config","schemaVersion":1}'
        ),
    )
    ownable = {
        "missing-format": ('{"schemaVersion":1}', (), {}),
        "schema-version-string": (
            '{"format":"turboism.runtime.config","schemaVersion":"1"}',
            (),
            {},
        ),
        "schema-version-decimal": (
            '{"format":"turboism.runtime.config","schemaVersion":1.0}',
            (),
            {},
        ),
        "schema-version-two": (
            '{"format":"turboism.runtime.config","schemaVersion":2,'
            '"worktreeId":"future-test","futureField":true}',
            ("futureField",),
            {"worktreeId": "future-test"},
        ),
        "legacy-unknown-field": (
            '{"legacyUnknown":true,"logLevel":"DEBUG"}',
            ("legacyUnknown",),
            {"logLevel": "DEBUG"},
        ),
    }
    for name, (text, dropped, carried) in ownable.items():
        assert_normalized_install(jar, "canonical-" + name, text, dropped, carried)


def assert_invalid_runtime_values_normalized(jar):
    """Known fields carrying runtime-invalid values are dropped and the
    document is normalized to v1 instead of being rejected."""
    current_prefix = (
        '{"format":"turboism.runtime.config","schemaVersion":1,"worktreeId":"invalid-runtime",'
    )
    cases = {
        "current-plugin-dirs-scalar": (
            current_prefix + '"pluginDirs":"plugins"}',
            (),
            {"worktreeId": "invalid-runtime"},
        ),
        "current-log-level": (current_prefix + '"logLevel":"BOGUS"}', ("logLevel",), {}),
        "current-log-limit-type": (
            current_prefix + '"maxLogStorageMiB":"128"}',
            ("maxLogStorageMiB",),
            {},
        ),
        "current-safe-mode-type": (current_prefix + '"safeMode":"false"}', ("safeMode",), {}),
        "current-hooks-type": (
            current_prefix + '"hooks":{"startup":{"skipSplash":"false"}}}',
            (),
            {},
        ),
        "current-launcher-enum": (current_prefix + '"launcher":{"cubismJvm":"other"}}', (), {}),
        "legacy-log-level": ('{"logLevel":"BOGUS"}', ("logLevel",), {}),
        "legacy-safe-mode-type": ('{"safeMode":"false"}', ("safeMode",), {}),
        "legacy-plugin-dirs-scalar": ('{"pluginDirs":"plugins"}', (), {}),
        "legacy-launcher-enum": ('{"cubismJvm":"other"}', (), {}),
    }
    for name, (text, dropped, carried) in cases.items():
        assert_normalized_install(jar, "runtime-value-" + name, text, dropped, carried)
