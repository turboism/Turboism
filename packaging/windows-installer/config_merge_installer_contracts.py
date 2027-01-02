"""Installer NSIS, migration, backup, docs, GraalVM, and configurator flow contract checks."""

from __future__ import annotations

import json
import re

from config_merge_schema import (
    CURRENT_OPTIMIZATION_DEFAULTS_VERSION,
    INSTALLER_NSI,
    MANIFEST_PATH,
    OPTIMIZATION_DEFAULTS_VERSION_FIELD,
    PRE_NORMALIZE_BACKUP,
    REAL_MODULES,
    RETIRED_IDS,
    check,
    ps_function_body,
    validate_v1,
)


def check_nsis_retirement_contract():
    """NSIS upgrade must retire the four historical modules/ids together with the Java installer."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    call = "-RetirePlugins"
    check("R1 NSIS invokes retirement through identity-verified helper", call in text)
    check(
        "R1 NSIS extracts retirement helper from current staging",
        "${STAGING_DIR}/configure_turboism.ps1" in text
        and "${STAGING_DIR}/cubism-launch-common.ps1" in text
        and "$PLUGINSDIR\\Turboism-retire" in text,
    )
    lines = text.splitlines()
    exec_index = next(
        i for i, line in enumerate(lines) if "nsExec::ExecToLog" in line and call in line
    )
    guard = "\n".join(lines[exec_index : exec_index + 7])
    check(
        "R1 NSIS retirement fails closed",
        "$0 != 0" in guard and "PluginRetireError" in guard and "Abort" in guard,
    )
    check(
        "R1 configurator exposes RetirePlugins mode",
        "[switch]$RetirePlugins" in configure and "Remove-TurboismRetiredPlugins" in configure,
    )
    check(
        "R1 retirement authorization reads embedded plugin.json id",
        "function Remove-TurboismRetiredPlugins" in common
        and "META-INF/turboism/plugin.json" in common,
    )

    # packaging/retired-plugins.txt is the single authority for a retired id. Both scripts and both
    # Java sites must reference it, and the list content is the frozen regression set.
    retired_manifest = MANIFEST_PATH.parent / "retired-plugins.txt"
    raw = retired_manifest.read_text(encoding="utf-8").splitlines()
    bad = [
        line for line in raw if not re.fullmatch(r"dev\.turboism\.plugin\.[a-z0-9-]+", line.strip())
    ]
    check("R1b every retired manifest entry is a valid plugin id", not bad, f"bad={bad[:3]}")
    entries = [line.strip() for line in raw]
    check(
        "R1b retired manifest has no blank lines or comments",
        len(entries) == len(raw) and all(entries),
    )
    check(
        "R1b retired manifest has no duplicates and is ASCII sorted",
        len(set(entries)) == len(entries) and entries == sorted(entries),
    )
    check(
        "R1b retired manifest matches frozen regression set",
        sorted(entries) == sorted(RETIRED_IDS),
        f"n={len(entries)}",
    )
    check(
        "R1c NSIS staging carries retired manifest beside scripts",
        'File "/oname=retired-plugins.txt" "${STAGING_DIR}/retired-plugins.txt"' in text
        and 'Delete "$INSTDIR\\retired-plugins.txt"' in text,
    )
    literal = re.compile(r'"(dev\.turboism\.plugin\.[a-z0-9-]+)"\s*,')
    check(
        "R1c three former hardcoded sites reference the manifest",
        "Get-TurboismRetiredPluginIds" in common
        and "Get-TurboismRetiredPluginIds" in configure
        and not any(
            ident in literal.findall(common) + literal.findall(configure) for ident in RETIRED_IDS
        ),
    )
    java_merge = (
        INSTALLER_NSI.parents[1]
        / "java-installer"
        / "listener-src"
        / "dev"
        / "turboism"
        / "installer"
        / "ConfigMerge.java"
    ).read_text(encoding="utf-8")
    check(
        "R1d ConfigMerge loads retired manifest from packaged resource",
        '"/turboism/retired-plugins.txt"' in java_merge
        and "loadRetiredPluginIds" in java_merge
        and all(ident not in literal.findall(java_merge) for ident in RETIRED_IDS),
    )
    gradle = (INSTALLER_NSI.parents[1] / "java-installer" / "installer.gradle.kts").read_text(
        encoding="utf-8"
    )
    check(
        "R1d retired manifest is packaged in listener/regression jar",
        '"packaging/retired-plugins.txt"' in gradle and 'include("retired-plugins.txt")' in gradle,
    )
    contract = (
        INSTALLER_NSI.parents[2]
        / "runtime"
        / "src"
        / "main"
        / "java"
        / "dev"
        / "turboism"
        / "core"
        / "plugin"
        / "PluginJarContract.java"
    ).read_text(encoding="utf-8")
    check(
        "R1e runtime admission boundary loads from the same manifest",
        '"/META-INF/turboism/retired-plugins.txt"' in contract
        and "loadRetiredPluginIds" in contract
        and all(ident not in literal.findall(contract) for ident in RETIRED_IDS),
    )


def check_config_migration_contract():
    """Config validation, migration, and plugin selection commit precede every payload write."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    generated = (INSTALLER_NSI.parent / "plugin-sections.nsh").read_text(encoding="utf-8")
    config_start = text.index('Section "-WriteConfig" SecConfig')
    config_end = text.index("SectionEnd", config_start)
    section = text[config_start:config_end]
    check(
        "CM1 config commit precedes every permanent payload section",
        config_start < text.index('Section "-CoreFiles" SecCore')
        and config_start < text.index('!include "plugin-sections.nsh"')
        and 'Section "-PluginPayload" SecPluginPayload' in generated
        and 'Section "-ManagedGraal"' not in text,
    )
    check(
        "CM2 NSIS uses the current staged helper rather than an installed prior version",
        "$PLUGINSDIR\\Turboism-config\\configure_turboism.ps1" in section
        and "${STAGING_DIR}/configure_turboism.ps1" in section
        and "${STAGING_DIR}/cubism-launch-common.ps1" in section,
    )
    check(
        "CM3 installer selection is explicit and complete",
        "Call WriteBundledPluginIdsFile" in section
        and "Call WriteUncheckedPluginIdsFile" in section
        and "-ApplyInstallerSelection" in section
        and '-Variant "thin"' not in section
        and '-Variant "full"' in section
        and '-BundledPluginIdsFile "$PLUGINSDIR\\Turboism-config\\bundled-plugins.txt"' in section
        and '-DisabledPluginIdsFile "$PLUGINSDIR\\Turboism-config\\disabled-plugins.txt"' in section
        and "Function WriteBundledPluginIdsFile" in generated
        and "Function WriteUncheckedPluginIdsFile" in generated
        and "function Read-InstallerPluginIdListFile" in configure,
    )
    bundled_fn = re.search(
        r"Function WriteBundledPluginIdsFile\b(.*?)FunctionEnd",
        generated,
        re.DOTALL,
    )
    exported_ids = (
        re.findall(
            r'FileWrite \$0 "([^"]+)\$\\r\$\\n"',
            bundled_fn.group(1),
        )
        if bundled_fn
        else []
    )
    check(
        "CM3b bundled selection inventory matches release plugin manifest",
        bundled_fn is not None and len(exported_ids) == len(REAL_MODULES),
    )
    nsis_command_lines = [
        line
        for source in (text, generated)
        for line in source.splitlines()
        if any(token in line for token in ("StrCpy ", "nsExec::", "FileWrite "))
    ]
    check(
        "CM3c NSIS config/command lines stay safely below NSIS_MAX_STRLEN (1024)",
        bool(nsis_command_lines) and all(len(line) <= 512 for line in nsis_command_lines),
    )
    check(
        "CM4 config failure aborts before payload mutation",
        "ConfigMigrationError" in section
        and "Abort" in section
        and "-RetirePlugins" not in section,
    )
    check(
        "CM5 schemaVersion requires a JSON integer token",
        "function Get-RuntimeConfigSchemaVersion" in configure
        and "schemaVersion must be an integer token" in configure
        and "[decimal]$property.Value" not in configure,
    )
    check(
        "CM5b one legacy UTF-8 BOM is tolerated but a second is rejected",
        "$text[0] -eq [char]0xFEFF" in configure
        and "config.json contains more than one UTF-8 BOM" in configure,
    )
    check(
        "CM6 current and migrated documents use full v1 validation",
        "function Assert-RuntimeConfigV1" in configure
        and configure.count("Assert-RuntimeConfigV1") >= 3
        and "launcher.cubismJvm is invalid" in configure
        and "hooks.startup" in configure
        and 'Assert-RuntimeStringArray $pluginDirs.Value "pluginDirs"' in configure
        and "must be an array of strings" in configure,
    )
    check(
        "CM6b v1 validator admits every runtime schema field",
        all(
            name in configure
            for name in (
                "reduceAutoBackup",
                "meshTriangulationHashFix",
                "atlasTileBbox",
                "atlasCacheReuse",
                "meshTriangulationEdgeIndex",
                "atlasLoading",
                "atlasInteractiveRender",
                "triangulationSpatialIndex",
                "modelOpenAcceleration",
                "runtimeExportAcceleration",
                "meshEditAcceleration",
                "memoryLeakMitigation",
                "psdPassThroughBlend",
                "clipMaskPicker",
                "animationBaking",
            )
        )
        and '"zgc", "modelUpdateSkip", "incrementalUpdate"' in configure,
    )
    check(
        "CM6c merged documents with runtime boolean fields pass v1",
        validate_v1(
            {
                "format": "turboism.runtime.config",
                "schemaVersion": 1,
                "worktreeId": "turboism-runtime",
                "pluginDirs": ["plugins"],
                "reduceAutoBackup": True,
                "meshTriangulationHashFix": False,
                "atlasTileBbox": True,
                "atlasCacheReuse": False,
                "meshTriangulationEdgeIndex": False,
                "atlasLoading": False,
                "atlasInteractiveRender": True,
                "triangulationSpatialIndex": False,
                "modelOpenAcceleration": True,
                "runtimeExportAcceleration": False,
                "memoryLeakMitigation": True,
                "psdPassThroughBlend": True,
                "clipMaskPicker": True,
                "animationBaking": True,
                "launcher": {
                    "cubismJvm": "bundled",
                    "zgc": False,
                    "modelUpdateSkip": False,
                    "incrementalUpdate": True,
                    "uniformLocationCache": False,
                },
            }
        )
        is not None,
    )
    check(
        "CM7 migration/selection publish atomically and fail closed",
        "[System.IO.File]::Replace($temporary, $configPath, $backup, $true)" in configure
        and "if ($published -and (Test-Path -LiteralPath $backup -PathType Leaf))" in configure
        and "CONFIG_SELECTION_FAILED" in configure
        and "ConfigMigrationError" in section,
    )
    launcher = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    template = json.loads(
        (INSTALLER_NSI.parent / "config.template.json").read_text(encoding="utf-8")
    )
    graal_installer = (INSTALLER_NSI.parent / "install-managed-graal.ps1").read_text(
        encoding="utf-8"
    )
    java_merge = (
        INSTALLER_NSI.parents[1]
        / "java-installer"
        / "listener-src"
        / "dev"
        / "turboism"
        / "installer"
        / "ConfigMerge.java"
    ).read_text(encoding="utf-8")
    check(
        "CM8 v0.70.2/v1 defaults migration and launcher parity hooks exist",
        "function Invoke-OptimizationDefaultsMigration" in configure
        and OPTIMIZATION_DEFAULTS_VERSION_FIELD in configure
        and f"$script:CurrentOptimizationDefaultsVersion = {CURRENT_OPTIMIZATION_DEFAULTS_VERSION}"
        in launcher
        and "$script:MesaGlThreadField" in configure
        and "$script:MesaGlThreadField" in launcher
        and "$script:CurrentOptimizationDefaultsVersion" in graal_installer
        and template.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD)
        == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and f"CURRENT_OPTIMIZATION_DEFAULTS_VERSION = {CURRENT_OPTIMIZATION_DEFAULTS_VERSION}L"
        in java_merge
        and 'Read-CubismExplicitFalse -TurboismHome $TurboismHome -Name "uniformLocationCache"'
        in launcher
        and 'Read-CubismExplicitFalse -TurboismHome $TurboismHome -Name "inspectorPropertyBypass"'
        in launcher
        and "# optimization-not-emitted:" in launcher
        and "modelInstanceCoalesce"
        in launcher.split("# optimization-not-emitted:", 1)[1].splitlines()[0],
    )


def check_pre_normalize_backup_contract():
    """N1: keep one config.json.corrupt.bak before normalization; current v1 and fresh install keep none."""
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    installer_root = INSTALLER_NSI.parents[1] / "java-installer"
    listener_src = installer_root / "listener-src" / "dev" / "turboism" / "installer"
    config_merge = (listener_src / "ConfigMerge.java").read_text(encoding="utf-8")
    listener = (listener_src / "TurboismInstallerListener.java").read_text(encoding="utf-8")

    save = ps_function_body(configure, "Save-RuntimeConfigPreNormalizeBackup")
    check(
        "N1 PowerShell keeps a bounded pre-normalize image",
        all(
            fragment in save
            for fragment in (
                PRE_NORMALIZE_BACKUP,
                "Test-CubismNormalFile $configPath",
                "Test-CubismNormalFile $backup",
                "[System.IO.File]::Copy($configPath, $temporary, $false)",
                "[System.IO.File]::Replace($temporary, $backup, $null, $true)",
                "[System.IO.File]::Move($temporary, $backup)",
            )
        ),
    )
    check(
        "N1 PowerShell image is best effort and never follows a link",
        "TURBOISM_CONFIG pre-normalize backup failed" in save
        and "skipped pre-normalize backup" in save
        and "Remove-Item -LiteralPath $temporary" in save,
    )

    migration = ps_function_body(configure, "Invoke-RuntimeConfigMigration")
    check(
        "N1 migration keeps the image before it rewrites config.json",
        "Save-RuntimeConfigPreNormalizeBackup" in migration
        and migration.index("Save-RuntimeConfigPreNormalizeBackup")
        < migration.index("Write-RuntimeConfigAtomic"),
    )

    selection = ps_function_body(configure, "Invoke-InstallerPluginSelection")
    guarded = "if ($hadConfig -and -not $wasValid) { Save-RuntimeConfigPreNormalizeBackup }"
    saves = [i for i in range(len(selection)) if selection.startswith(guarded, i)]
    writes = [
        i for i in range(len(selection)) if selection.startswith("Write-RuntimeConfigAtomic", i)
    ]
    check(
        "N1 thin and full selection keep the image only for an invalid existing document",
        len(saves) == 2
        and len(writes) == 2
        and all(s < w for s, w in zip(saves, writes, strict=False)),
    )

    check(
        "N1 Java installer keeps the same image before normalization overwrites",
        'CORRUPT_BACKUP_FILE = "config.json.corrupt.bak"' in config_merge
        and "static void preservePreNormalizeBackup(Path home)" in config_merge
        and "readBounded(config)" in config_merge
        and "StandardCopyOption.ATOMIC_MOVE" in config_merge
        and "if (existing && !current) {" in listener
        and listener.index("preservePreNormalizeBackup(home)")
        < listener.index("ConfigMerge.write(home, updated)"),
    )


def check_java_installer_docs_contract():
    """Shipped docs describe plugin-only packages and the installer-owned selection update."""
    markdown = (INSTALLER_NSI.parents[1] / "java-installer" / "README-java-installer.md").read_text(
        encoding="utf-8"
    )
    installed = (
        INSTALLER_NSI.parents[1] / "java-installer" / "README.java-installer.txt"
    ).read_text(encoding="utf-8")
    combined = re.sub(r"\s+", " ", markdown + "\n" + installed)
    markdown_flat = re.sub(r"\s+", " ", markdown)
    installed_flat = re.sub(r"\s+", " ", installed)
    stale = (
        "Windows x64 Full installs the reviewed fx product payload",
        "matching reviewed managed fx runtime",
        "required plugin and managed fx payload packs",
    )
    check(
        "DOC1 Java-installer docs contain no bundled managed-fx publication claim",
        all(fragment not in combined for fragment in stale),
    )
    check(
        "DOC2 Java-installer docs describe plugin-only Full and Thin modes",
        "Thin installs the complete plugin roster" in markdown_flat
        and "Full mode installs the agent and every approved release plugin" in installed_flat
        and "without an additional native runtime payload" in installed_flat,
    )
    check(
        "DOC3 rerunning the installer is documented as applying plugin selection",
        "Rerun the installer to apply a different plugin selection." in markdown_flat
        and "Rerun the installer to apply a different plugin selection." in installed_flat,
    )


def check_managed_graal_installer_contract():
    """Keep optional GraalVM provisioning separate from Windows setup."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    bridge_path = INSTALLER_NSI.parent / "install-managed-graal.ps1"
    bridge = bridge_path.read_text(encoding="utf-8")
    configure = INSTALLER_NSI.with_name("configure_turboism.ps1").read_text(encoding="utf-8")
    helper_references = [line.strip() for line in text.splitlines() if bridge_path.name in line]
    page_flow = [line for line in text.splitlines() if line.startswith("; ---------- Page flow:")]
    check(
        "GI1 wizard has no GraalVM download pages or worker invocation",
        "Page custom Graal" not in text
        and "Function GraalInstall" not in text
        and all(line.startswith("Delete ") for line in helper_references),
    )
    check(
        "GI1b page flow comment lists no GraalVM page",
        len(page_flow) == 1 and "Graal" not in page_flow[0],
    )
    check(
        "GI1c uninstall still removes the shipped helper and the managed runtime",
        'Delete "$INSTDIR\\install-managed-graal.ps1"' in helper_references
        and 'RMDir /r "$INSTDIR\\graal"' in text,
    )
    finish = [line for line in text.splitlines() if line.startswith("LangString FinishBodyText ")]
    finish_languages = set(re.findall(r"^LangString FinishBodyText \$\{LANG_(\w+)\}", text, re.M))
    # The plugin selection page keys already carry the four installer languages; reuse that set
    # instead of a second hard-coded language count.
    page_languages = set(
        re.findall(r"^LangString Plugin(?:Selection|SelectAll)\w+ \$\{LANG_(\w+)\}", text, re.M)
    )
    check(
        "GI2 finish page names the in-app install and the manual download in every language",
        len(finish) == len(finish_languages) == len(page_languages)
        and all("graalvm.org/downloads" in line and "GraalVM" in line for line in finish)
        and not any("configure_turboism" in line for line in finish),
    )
    selection_match = re.search(
        r"(?ms)^function Invoke-InstallerPluginSelection\b.*?(?=^function )", configure
    )
    config_selection = selection_match.group(0) if selection_match else ""
    check(
        "GI3 both fresh Windows installer branches use bundled Java",
        config_selection.count('launcher = [pscustomobject][ordered]@{ cubismJvm = "bundled" }')
        == 2,
    )
    stale_preference = configure.split("function Remove-StaleGraalVmPreference", 1)[-1]
    stale_preference = stale_preference.split("\nfunction ", 1)[0]
    check(
        "GP1 stale GraalVM preference falls back to bundled Java",
        '$jvmProperty.Value -cne "graalvm"' in stale_preference
        and '$jvmProperty.Value = "bundled"' in stale_preference
        and "graal\\runtime\\bin\\java.exe" in stale_preference
        and "graalvm\\bin\\java.exe" in stale_preference,
    )
    check(
        "GP2 a runtime or a saved custom path keeps the GraalVM preference",
        "$pathProperty.Value.Trim().Length -gt 0) { return $false }" in stale_preference
        and "Test-Path -LiteralPath $candidate -PathType Leaf) { return $false }"
        in stale_preference,
    )
    check(
        "GP3 both selection branches migrate the preference and never skip the write",
        configure.count("$staleJvm = Remove-StaleGraalVmPreference $document") == 2
        and configure.count("-not $staleJvm -and -not $defaultsMigrated") == 2,
    )
    service = (
        INSTALLER_NSI.parents[2]
        / "runtime/src/main/java/dev/turboism/graal/ManagedGraalRuntimeService.java"
    ).read_text(encoding="utf-8")
    # packaging/managed-graal.json is the single source of the pinned value. Both consumers, the
    # PS1 by file name and Java by packaged resource path, must reference it, and the list content
    # matches the frozen regression set.
    graal_manifest = json.loads(
        (MANIFEST_PATH.parent / "managed-graal.json").read_text(encoding="utf-8")
    )
    graal_pin = graal_manifest["platforms"]["windows-x64"]
    check(
        "GI5 managed Graal pinned manifest contents match expected values",
        graal_manifest["format"] == "turboism.managed-graal"
        and graal_manifest["schemaVersion"] == 1
        and graal_manifest["graalVersion"] == "25.2.4"
        and graal_manifest["javaVersion"] == "25.0.4"
        and graal_pin["archiveName"] == "graalvm-community-jdk-25i2-25.0.4_windows-x64_bin.zip"
        and graal_pin["archiveBytes"] == 341299924
        and graal_pin["sha256"]
        == "789d2af1c06c3c24f402d2d4a711bdbb19b36f7d8c74afe6a959492fd121ef33"
        and graal_manifest["graalVersion"] in graal_pin["url"]
        and graal_pin["archiveName"] in graal_pin["url"],
    )
    check(
        "GI5 standalone helper reads the shared manifest instead of its own pins",
        "managed-graal.json" in bridge
        and "archiveBytes" not in bridge.split("Get-ManagedGraalManifest")[0],
    )
    check(
        "GI5 runtime service reads the bundled manifest instead of its own pins",
        '"/META-INF/turboism/managed-graal.json"' in service
        and "graalvm-community-jdk-25i2-25.0.4_windows-x64_bin.zip" not in service
        and "341_299_924" not in service
        and "341299924" not in service,
    )
    # The interface constants and the build version directory must agree with the list, and the build script must read that directory.
    jvm_settings = (
        INSTALLER_NSI.parents[2]
        / "core/contract/src/main/java/dev/turboism/internal/core/CubismJvmSettingsService.java"
    ).read_text(encoding="utf-8")
    catalog_graal = re.search(
        r'^graal\s*=\s*"([^"]+)"',
        (INSTALLER_NSI.parents[2] / "gradle/libs.versions.toml").read_text(encoding="utf-8"),
        re.MULTILINE,
    )
    check(
        "GI5b contract constants and version catalog match manifest",
        ('MANAGED_GRAAL_VERSION = "{}"'.format(graal_manifest["graalVersion"])) in jvm_settings
        and ('MANAGED_JAVA_VERSION = "{}"'.format(graal_manifest["javaVersion"])) in jvm_settings
        and catalog_graal is not None
        and catalog_graal.group(1) == graal_manifest["graalVersion"],
    )
    check(
        "GI6 installation never discovers or launches Java",
        all(
            token not in bridge
            for token in (
                "Test-TurboismJava17",
                "Find-TurboismInstallerJava",
                "ProcessStartInfo",
                "ManagedGraalRuntimeCli",
                "turboism-agent.jar",
                "JAVA_HOME",
                "Get-CubismInstallations",
            )
        ),
    )
    check(
        "GI7 standalone helper records the path without changing the JVM preference",
        "graalVmPath" in bridge
        and "Save-ManagedGraalConfig" in bridge
        and "File]::Replace" in bridge,
    )
    check(
        "GI8 bridge avoids PowerShell's read-only HOME variable",
        not re.search(r"(?i)\$home\b", bridge),
    )
    check(
        "GI9 bridge persists managed Graal diagnostics",
        "managed-graal-install.log" in bridge
        and 'Join-Path $turboismHome "logs\\installer"' in bridge
        and "Add-Content -LiteralPath $LogPath" in bridge,
    )
    check(
        "GI10 standalone helper logs terminal outcomes without blocking pipe reads",
        "GRAAL_INSTALL_EXIT code=" in bridge
        and "GRAAL_INSTALL_EXCEPTION" in bridge
        and "StandardOutput.Peek" not in bridge,
    )
    check(
        "GI10b installer help no longer requires a preinstalled JVM or host probe",
        "Java 17" not in text and "and the isolated host are verified" not in text,
    )
    check(
        "GI13 standalone helper supports status and cancellation",
        'Write-ManagedGraalStatus ("STATE|" + $State + "|" + $Done + "|" + $Total)' in bridge
        and '"TURBOISM_GRAAL_STATUS_V1", $Record' in bridge
        and "[string]$StatusFile" in bridge
        and "[string]$CancelFile" in bridge
        and 'Write-ManagedGraalStatus ("EXIT|" + $result)' in bridge
        and "Test-Path -LiteralPath $script:graalCancelPath" in bridge,
    )


def _check_configurator_flow_discovery(text: str, cfg: str, common: str) -> tuple[str, str]:
    """Verify configurator discovery, handoff, and display contracts (CF1)."""
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    check(
        "CF1 launch choices precede payload installation",
        text.index("Page custom LaunchOptionsCreate LaunchOptionsLeave")
        < text.index("MUI_PAGE_INSTFILES"),
    )
    directory_page = text.index("MUI_PAGE_DIRECTORY")
    discovery_page = text.index("Page custom CubismDiscoveryCreate CubismDiscoveryLeave")
    launch_page = text.index("Page custom LaunchOptionsCreate LaunchOptionsLeave")
    check(
        "CF1b exact Cubism discovery is visible before launch choices and payload mutation",
        directory_page < discovery_page < launch_page < text.index("MUI_PAGE_INSTFILES"),
    )
    discovery_start = text.index("Function CubismDiscoveryCreate")
    discovery_end = text.index("FunctionEnd", discovery_start)
    discovery_create = text[discovery_start:discovery_end]
    prepare_start = text.index("Function CubismDiscoveryPrepareFiles")
    discovery_prepare = text[prepare_start : text.index("FunctionEnd", prepare_start)]
    check(
        "CF1c pre-install discovery stages the current exact verifier payload",
        "Call CubismDiscoveryPrepareFiles" in discovery_create
        and all(
            path in discovery_prepare
            for path in (
                "${STAGING_DIR}/turboism-agent.jar",
                "${STAGING_DIR}/configure_turboism.ps1",
                "${STAGING_DIR}/cubism-launch-common.ps1",
            )
        )
        and "$PLUGINSDIR\\Turboism-discovery-$CubismDiscoveryGeneration" in discovery_prepare,
    )
    scanner_exec = next(
        line for line in discovery_create.splitlines() if "InstallerDiscoveryOutput" in line
    )
    check(
        "CF1d pre-install discovery launches asynchronously without taking focus",
        scanner_exec.strip().startswith('ExecShell ""')
        and "SW_HIDE" in scanner_exec
        and "ExecWait" not in scanner_exec
        and "nsExec" not in scanner_exec,
    )
    check(
        "CF1e pre-install discovery disables Next before timer polling",
        discovery_create.index("EnableWindow $CubismDiscoveryNext 0")
        < discovery_create.index("${NSD_CreateTimer} CubismDiscoveryPoll 250"),
    )
    poll_start = text.index("Function CubismDiscoveryPoll")
    poll_end = text.index("FunctionEnd", poll_start)
    poll = text[poll_start:poll_end]
    reader_start = text.index("Function CubismDiscoveryReadResult")
    reader = text[reader_start : text.index("FunctionEnd", reader_start)]
    fail_start = text.index("Function CubismDiscoveryFail")
    fail_end = text.index("FunctionEnd", fail_start)
    fail = text[fail_start:fail_end]
    back_start = text.index("Function CubismDiscoveryBack")
    back_end = text.index("FunctionEnd", back_start)
    back = text[back_start:back_end]
    check(
        "CF1f discovery completion and recoverable failures release the wizard",
        "${NSD_KillTimer} CubismDiscoveryPoll" in poll
        and "Call CubismDiscoveryEnableNext" in poll
        and "${NSD_KillTimer} CubismDiscoveryPoll" in fail
        and "Call CubismDiscoveryEnableNext" in fail
        and "CubismDiscoveryTimeout" in poll,
    )
    check(
        "CF1g Back navigation invalidates the poll and restores shared Next",
        "${NSD_OnBack} CubismDiscoveryBack" in discovery_create
        and "${NSD_KillTimer} CubismDiscoveryPoll" in back
        and "EnableWindow $CubismDiscoveryNext 1" in back
        and "StrCpy $CubismDiscoveryComplete 0" in back,
    )
    early_scan = configure.index(
        "if (-not [string]::IsNullOrWhiteSpace($InstallerDiscoveryOutput))"
    )
    check(
        "CF1h configurator discovery mode is headless and precedes state/log/UI setup",
        "[string]$InstallerDiscoveryOutput" in configure
        and "Write-CubismInstallerDiscoveryReport"
        in configure[early_scan : configure.index("$statePath", early_scan)]
        and early_scan
        < configure.index("$statePath")
        < configure.index("Add-Type -AssemblyName System.Windows.Forms"),
    )
    check(
        "CF1i discovery exporter preserves exact admission and complete atomic publication",
        "function Write-CubismInstallerDiscoveryReport" in common
        and "Get-CubismDiscoveryRoots" in common
        and "Get-CubismInstallations" in common
        and "TURBOISM_CUBISM_SCAN_V1" in common
        and "$publish = $false" in common
        and "$publish = $true" in common
        and "if ($publish -and (Test-CubismNormalFile $temporary))" in common
        and "[System.IO.File]::Move($temporary, $output)" in common,
    )
    check(
        "CF1i2 discovery report preserves localized labels and non-ASCII paths",
        "[System.Text.UnicodeEncoding]::new($false, $true, $true)" in common
        and "FileReadUTF16LE $CubismDiscoveryHandle $line" in reader
        and "Call CubismDiscoveryReadResult" in poll,
    )
    check(
        "CF1i3 result parsing cannot overwrite the open report handle",
        'FileOpen $CubismDiscoveryHandle "$CubismDiscoveryResult" r' in reader
        and "FileClose $CubismDiscoveryHandle" in reader
        and "FileReadUTF16LE $0 $line" not in reader,
    )
    discovery_keys = (
        "CubismDiscoveryTitle",
        "CubismDiscoveryScanning",
        "CubismDiscoveryComplete",
        "CubismDiscoveryNone",
        "CubismDiscoveryFailed",
        "CubismDiscoveryTimeout",
    )
    check(
        "CF1j discovery page has English, Simplified Chinese, Japanese, and Korean text",
        all(text.count(f"LangString {key} ") == 4 for key in discovery_keys)
        and all(
            (f"LangString CubismDiscoveryTitle ${{LANG_{language}}}") in text
            for language in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        )
        and 'LangString CubismDiscoveryTitle ${LANG_SIMPCHINESE} "Cubism 安装"' in text,
    )
    check(
        "CF1j1 discovery page avoids explanatory and implementation-defense wording",
        "CubismDiscoverySubtitle" not in text
        and '!insertmacro MUI_HEADER_TEXT "$(CubismDiscoveryTitle)" ""' in discovery_create
        and "精确身份" not in text
        and "Exact application JARs" not in text
        and 'LangString CubismDiscoveryScanning ${LANG_SIMPCHINESE} "正在扫描已安装的 Cubism 编辑器……"'
        in text,
    )
    sync_cubism_start = text.index("Function SyncCubismSelectionFromListView")
    sync_cubism = text[sync_cubism_start : text.index("FunctionEnd", sync_cubism_start)]
    check(
        "CF1j2 scaled discovery list exposes complete paths horizontally with per-version checkboxes",
        'nsDialogs::CreateControl "SysListView32" ${CUBISM_LISTVIEW_STYLE}' in discovery_create
        and "${NSD_AddStyle} $CubismDiscoveryList ${WS_HSCROLL}" in discovery_create
        and "SendMessage $CubismDiscoveryList 0x1036 0 0x00010024" in discovery_create
        and "SendMessage $CubismDiscoveryList 0x101E 0 -1" in reader
        and "${NSD_OnClick} $CubismSelectAllCheckbox CubismSelectAllClick" in discovery_create
        and "IntOp $1 $1 & 0xF000" in sync_cubism
        and "${If} $1 == 8192" in sync_cubism
        and "== 0x2000" not in sync_cubism
        and "-InstallerSelectedIndicesFile" in text,
    )
    check(
        "CF1k exact artifact probes and the entire pre-install worker are time-bounded",
        "$script:CubismArtifactProbeTimeoutMilliseconds = 20000" in common
        and "WaitForExit($script:CubismArtifactProbeTimeoutMilliseconds)" in common
        and "try { $process.Kill() }" in common
        and "[switch]$InstallerDiscoveryWorker" in configure
        and "$discoveryProcess.WaitForExit(105000)" in configure
        and "try { $discoveryProcess.Kill() }" in configure
        and '-FailureCode "TimeoutException"' in configure,
    )
    check(
        "CF1l Back/forward navigation reuses one discovery worker",
        "Var CubismDiscoveryStarted" in text
        and "${If} $CubismDiscoveryStarted == 1" in discovery_create
        and "StrCpy $CubismDiscoveryStarted 1" in discovery_create
        and discovery_create.count("InstallerDiscoveryOutput") == 1,
    )
    check(
        "CF1m every DISPLAY record contains only a bounded label and path",
        "-MaximumLength 520" in common
        and '[void]$lines.Add("DISPLAY|[$label] $root")' in common
        and "$candidate.Reason" not in common
        and " — $reason" not in common
        and "[int]$MaximumLength = 900" in common,
    )
    # Final configuration must run during installation, not in .onInstSuccess:
    # that callback blocks the UI thread, so the wizard turns "Not Responding"
    # and an elevation prompt has no live owner window to attach to.
    return scanner_exec, reader


def _check_configurator_flow_execution(
    text: str, configure: str, common: str, scanner_exec: str, reader: str
) -> None:
    """Verify final configuration execution, diagnostics, and BAT integration contracts (CF2-CF9)."""
    final_section_start = text.index('Section "-FinalConfiguration" SecFinalConfiguration')
    final_section = text[final_section_start : text.index("SectionEnd", final_section_start)]
    success = text[
        text.index("Function RunFinalConfiguration") : text.index(
            "FunctionEnd", text.index("Function RunFinalConfiguration")
        )
    ]
    check(
        "CF2 final configuration runs as an install Section",
        final_section_start < text.index('Section "Uninstall"')
        and "Call RunFinalConfiguration" in final_section
        and "Function .onInstSuccess" not in text
        and final_section_start > text.index('Section "-StartMenuAndRegistry" SecStartMenuReg'),
    )
    check(
        "CF2 successful installation performs hidden headless initial configuration",
        success.count("nsExec::ExecToLog") == 5
        and "ExecWait" not in success
        and "-NonInteractive" in success
        and "-InitializeSelection" in success
        and "-EnableShortcuts" in success
        and "-DisableShortcuts" in success
        and "-IntegrateBat" in success
        and "-DisableBat" in success
        and "Exec '" not in success,
    )
    check(
        "CF2a every installer-time PowerShell console is hidden",
        "ExecWait" not in text
        and 'ExecShell "" "$SYSDIR\\WindowsPowerShell\\v1.0\\powershell.exe"' in scanner_exec
        and "SW_HIDE" in scanner_exec
        and all(
            line.strip().startswith("nsExec::ExecToLog")
            or (line.strip().startswith('ExecShell ""') and "SW_HIDE" in line)
            for line in text.splitlines()
            if "powershell.exe" in line and line.strip().startswith(("Exec", "nsExec::"))
        ),
    )
    check(
        "CF2-cache all final operations reuse the digest-bound middle scan",
        success.count("${CUBISM_DISCOVERY_HANDOFF}") == 5
        and "InstallerDiscoveryOutput" not in success
        and "Goto InstallerConfigurationDone" in success
        and success.index("-IntegrateBat") < success.index('RMDir /r "$CubismDiscoveryWorkDir"')
        and '-InstallerDiscoverySnapshot "$CubismDiscoveryResult.json"' in text
        and '-InstallerDiscoverySnapshotSha256 "$CubismDiscoverySnapshotHash"' in text,
    )
    check(
        "CF2-cache reader validates the snapshot envelope before accepting it",
        '"SNAPSHOT|"' in reader
        and "StrLen $0 $CubismDiscoverySnapshotHash" in reader
        and "${If} $0 != 64" in reader
        and "${For} $pos 0 63" in reader
        and '$CubismDiscoverySnapshotHash == ""' in reader
        and '${FileExists} "$CubismDiscoveryResult.json"' in reader,
    )
    silent_start = text.index('Section "-SilentDiscovery"')
    silent = text[silent_start : text.index("SectionEnd", silent_start)]
    check(
        "CF2-cache silent installation scans once before permanent configuration",
        "IfSilent 0 SilentDiscoveryDone" in silent
        and "Call CubismDiscoveryPrepareFiles" in silent
        and "Call CubismDiscoveryReadResult" in silent
        and silent.count("InstallerDiscoveryOutput") == 1
        and silent_start < text.index('Section "-WriteConfig"'),
    )
    cached_start = common.index("function Read-CubismInstallerSnapshot")
    cached_reader = common[
        cached_start : common.index("function Write-CubismInstallerDiscoveryReport", cached_start)
    ]
    check(
        "CF2-cache snapshot import never enumerates drives or launches a version probe",
        all(
            name not in cached_reader
            for name in (
                "Get-CubismDiscoveryRoots",
                "Get-CubismInstallations",
                "Get-CubismVersionFromArtifact",
            )
        )
        and "Get-ConfiguratorCandidates -State $state" in configure,
    )
    check(
        "CF2-cache snapshot import never hashes the 14 MB agent or 45 MB host binaries",
        "Get-CubismSha256 $agent" not in cached_reader
        and "Get-CubismSha256 $application" not in cached_reader
        and "Get-CubismSha256 $java" not in cached_reader
        and "verifierSha256 =" not in common
        and "applicationSha256 =" not in common
        and "javaSha256 =" not in common
        and "cne 'verifierSha256'" in cached_reader
        and "'applicationSha256', 'javaSha256'" in cached_reader,
    )
    check(
        "CF2b BAT integration elevates only the selected helper operation",
        "RequestExecutionLevel user" in text
        and "Start-Process" in configure
        and "-Verb RunAs" in configure
        and "$process.WaitForExit($script:ElevationTimeoutMilliseconds)" in configure
        and "$script:ElevationTimeoutMilliseconds = 60000" in configure
        and "-PassThru" in configure
        and "[switch]$Elevated" in configure
        and "ShellExecuteExW" in configure
        and "SEE_MASK_NOASYNC" in configure
        and "Test-ElevationCancelledException" in configure
        and "-OwnerHwnd $HWNDPARENT" in text
        and "AllowSetForegroundWindow" in text
        and "-RefreshReceipt" in text,
    )
    core_start = text.index('Section "-CoreFiles" SecCore')
    core_section = text[core_start : text.index("SectionEnd", core_start)]
    check(
        "CF2d installer clears stale bootstrap and update state before conditional receipt setup",
        "-ResetUpdateState" in core_section
        and core_section.index("-ResetUpdateState")
        < core_section.index("!ifdef BOOTSTRAP_RECEIPT_DIR")
        and '!define INITIALIZE_RECEIPT_SWITCH "-RefreshReceipt"' in text
        and '!define INITIALIZE_RECEIPT_SWITCH "-SkipReceipt"' in text
        and "${INITIALIZE_RECEIPT_SWITCH}" in success
        and "[switch]$ResetUpdateState" in configure
        and "[switch]$SkipReceipt" in configure
        and "Clear-TurboismFrameworkUpdateState" in configure
        and "function Clear-TurboismFrameworkUpdateState" in common
        and "function Remove-TurboismDirectoryTreeSafely" in common
        and "ReparsePoint" in common,
    )
    disable_guard_start = configure.index("if ($DisableBat -and -not $Elevated)")
    integrate_guard_start = configure.index(
        "if ($IntegrateBat -and -not $Elevated)", disable_guard_start
    )
    disable_guard = configure[disable_guard_start:integrate_guard_start]
    check(
        "CF2c fresh unchecked BAT choice exits without requesting UAC",
        "Read-CubismInstallationState" in disable_guard
        and "$disableBatState.BatIntegrations.Count -eq 0" in disable_guard
        and "exit 0" in disable_guard
        and disable_guard.index("exit 0") < disable_guard.index("Invoke-ElevatedConfiguratorMode")
        and "($IntegrateBat -or $DisableBat)" not in configure,
    )
    check(
        "CF3 main installer scales the frame and page content together",
        'SetFont "MS Shell Dlg" 12' in text
        and "MUI_CUSTOMFUNCTION_GUIINIT ResizeInstallerWindow" not in text
        and "Function ResizeInstallerWindow" not in text,
    )
    check(
        "CF4 configurator is large, resizable and maximizable",
        "ClientSize = New-Object System.Drawing.Size(1080, 900)" in configure
        and "MinimumSize = New-Object System.Drawing.Size(900, 720)" in configure
        and "$form.MaximizeBox = $true" in configure
        and "Anchor = 'Top, Bottom, Left, Right'" in configure,
    )
    detector_source = (
        INSTALLER_NSI.parent.parent.parent
        / "runtime/src/main/java/dev/turboism/mapping/verification/compat/CubismEditorReleaseDetector.java"
    ).read_text(encoding="utf-8")
    check(
        "CF5 candidate selection resolves declared identity and admission from application artifacts",
        "Get-CubismVersionFromArtifact" in common
        and "CubismHostProbeCli" in common
        and (
            "HostArtifactDigest.from" in detector_source
            or "HostArtifactDigest.cached" in detector_source
            or "HostArtifactDigestCache.cached" in detector_source
        )
        and "Get-CubismVersionFromPath" not in common
        and "application artifacts are selectable" in common,
    )
    check(
        "CF6 BAT integration is selected in the configurator after candidates",
        "$batCheck" in configure
        and "Invoke-CubismBatIntegration" in configure
        and "SELECTION_SAVE" in configure,
    )
    check(
        "CF7 configurator writes actionable installer diagnostics",
        "configure-turboism.log" in configure
        and "CONFIGURATION_FAILED" in configure
        and "BAT_INTEGRATION_OK" in configure
        and 'Log: " + $installerLogPath' in configure,
    )
    check(
        "CF8 managed launch passes quoted JVM arguments through an ephemeral BAT",
        "function New-CubismManagedOptionsBat" in common
        and "managed Cubism JVM option contains an unsupported BAT character" in common
        and "Get-CubismRetainedJvmOptionVariable" in common
        and "Remove-TurboismJdkOptions $Value" in common
        and '[Environment]::SetEnvironmentVariable($name, $retained, "Process")' in common
        and '[Environment]::SetEnvironmentVariable($name, $null, "Process")' in common
        and "-Duser.dir=$root" in common
        and "-Dturboism.home=$canonicalHome" in common
        and "$agentOptions = $script:CubismAgentStartupOptions" in common
        and "$agentOptions += $script:CubismAgentLaunchTokenOption + $LaunchToken" in common
        and '"-javaagent:$Agent=$agentOptions"' in common
        and "-LaunchToken $LaunchToken" in common,
    )
    attention_branch_start = text.index("${ElseIf} $0 == ${BAT_INTEGRATION_ATTENTION_EXIT_CODE}")
    attention_branch = text[
        attention_branch_start : text.index("${ElseIf}", attention_branch_start + 10)
    ]
    check(
        "CF9 BAT integration attention is actionable and never marks the install failed",
        "BatIntegrationAttentionExitCode = 6" in configure
        and "BAT_INTEGRATION_ISSUE" in configure
        and "BAT_INTEGRATION_HINT" in configure
        and "Get-CubismBatIssueHint" in common
        and "!define BAT_INTEGRATION_ATTENTION_EXIT_CODE 6" in text
        and "BatIntegrationAttention" in attention_branch
        and "SetErrorLevel" not in attention_branch,
    )


def check_configurator_flow_contract() -> None:
    """Verify the Windows installer configurator discovery and final configuration contracts."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    cfg = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    scanner_exec, reader = _check_configurator_flow_discovery(text, cfg, common)
    _check_configurator_flow_execution(text, cfg, common, scanner_exec, reader)
