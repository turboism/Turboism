"""JAR payload, plugin selection, icon, launcher, EULA, uninstall, and safe-mode contract checks."""

from __future__ import annotations

import hashlib
import re
from pathlib import Path

from config_merge_schema import (
    EULA_DIR,
    ICON_DIR,
    INSTALLER_NSI,
    REAL_MODULES,
    check,
    find_stmt,
    uninstall_statements,
)


def check_jar_payload_contract():
    """Every permanent static NSIS payload entry is extracted only when SHA-256 differs."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    helper = (INSTALLER_NSI.parent / "install-jar-payload.ps1").read_text(encoding="utf-8")
    generator = (INSTALLER_NSI.parent / "assemble-release.sh").read_text(encoding="utf-8")
    generated_plugins = (INSTALLER_NSI.parent / "plugin-sections.nsh").read_text(encoding="utf-8")
    gradle = (INSTALLER_NSI.parents[1] / "java-installer" / "installer.gradle.kts").read_text(
        encoding="utf-8"
    )
    check(
        "PAY1 helper verifies manifest SHA-256 before and after writing",
        "Test-PayloadFileUnchanged $destinationFile $entry.Hash" in helper
        and "Get-PayloadFileHash $sourceFile" in helper
        and "source checksum does not match its manifest" in helper
        and "destination checksum does not match after copy" in helper
        and 'Write-Output "SKIP|$($entry.Relative)"' in helper,
    )
    check(
        "PAY2 helper rejects empty, duplicate, and unsafe manifests",
        "Installer payload manifest is empty" in helper
        and "Installer payload manifest contains a duplicate path" in helper
        and "Installer payload path escapes its root" in helper
        and "Installer payload destination is a reparse point" in helper,
    )
    check(
        "PAY3 generator creates core and plugin checksum manifests",
        all(
            (f'write_checksum_manifest("payload-{category}.sha256"') in generator
            for category in ("core", "plugins")
        )
        and "f'plugins/{p[\"module\"]}.jar'" in generator,
    )
    permanent_core = (
        "turboism-agent.jar",
        "install-jar-payload.ps1",
        "launch-cubism-turboism.bat",
        "launch-cubism-turboism.ps1",
        "configure_turboism.ps1",
        "cubism-launch-common.ps1",
        "install-managed-graal.ps1",
        "turboism.ico",
        "turboism.png",
        "README.txt",
        "README.zh.txt",
        "README.ja.txt",
        "LICENSE.txt",
        "EULA.en.txt",
        "EULA.zh-Hans.txt",
        "EULA.ja.txt",
        "EULA.ko.txt",
    )
    core_payload_source = generator[
        generator.index("core_payload = [") : generator.index("plugin_payload = [")
    ]
    check(
        "PAY4 every permanent core file is checksum-managed",
        all((f'"{name}"') in core_payload_source for name in permanent_core)
        and 'stage / "graal" / "lib"' in core_payload_source,
    )
    core_section = text[
        text.index('Section "-CoreFiles" SecCore') : text.index(
            "SectionEnd", text.index('Section "-CoreFiles" SecCore')
        )
    ]
    check(
        "PAY5 core plan precedes conditional extraction and verified copy",
        "payload-core.sha256" in core_section
        and "-PlanOnly" in core_section
        and "Call ExtractCorePayload" in core_section
        and core_section.index("-PlanOnly") < core_section.index("Call ExtractCorePayload")
        and '-SourceRoot "$PLUGINSDIR\\Turboism-core-payload"' in core_section,
    )
    check(
        "PAY6 permanent core files are not directly extracted to INSTDIR",
        all((f'File "${{STAGING_DIR}}/{name}"') not in core_section for name in permanent_core)
        and 'File "${LICENSE_FILE}"' not in core_section,
    )
    check(
        "PAY7 plugin payload uses destination-relative manifest paths",
        "payload-plugins.sha256" in generated_plugins
        and '-DestinationRoot "$INSTDIR"' in generated_plugins
        and "$PLUGINSDIR\\Turboism-plugin-payload\\plugins" in generated_plugins
        and '-SourceRoot "$PLUGINSDIR\\Turboism-plugin-payload"' in generated_plugins,
    )
    plugin_markers = re.findall(r"Turboism-plugin-plan\\(\d{4})\.need", generated_plugins)
    plugin_files = re.findall(
        r'File "/oname=([^\"]+\.jar)" "\$\{STAGING_DIR\}/plugins/[^\"]+"',
        generated_plugins,
    )
    check(
        "PAY7b plugin markers form a complete manifest-aligned sequence",
        plugin_markers == [f"{index:04d}" for index in range(len(REAL_MODULES))]
        and len(plugin_files) == len(set(plugin_files)) == len(REAL_MODULES)
        and sorted(Path(name).stem for name in plugin_files) == sorted(REAL_MODULES),
    )
    check(
        "PAY8 generated extractors align marker indices and target names",
        "def append_extractor" in generator
        and "Path(relative).name" in generator
        and "${{FileExists}}" in generator
        and "ExtractCorePayload" in generator,
    )
    check(
        "PAY9 checksum helper is staged and uninstalled",
        gradle.count('from("packaging/windows-installer/install-jar-payload.ps1")') == 1
        and '"packaging/windows-installer/install-jar-payload.ps1"' in gradle
        and 'Delete "$INSTDIR\\install-jar-payload.ps1"' in text,
    )
    check(
        "PAY10 temporary extracted payloads are removed before finish",
        all(
            path in text
            for path in (
                'RMDir /r "$PLUGINSDIR\\Turboism-core-payload"',
                'RMDir /r "$PLUGINSDIR\\Turboism-core-plan"',
            )
        )
        and 'RMDir /r "$PLUGINSDIR\\Turboism-plugin-payload"' in generated_plugins
        and 'RMDir /r "$PLUGINSDIR\\Turboism-plugin-plan"' in generated_plugins,
    )
    sha_scripts = (
        INSTALLER_NSI.parent / "install-jar-payload.ps1",
        INSTALLER_NSI.parent / "install-managed-graal.ps1",
    )
    check(
        "PAY11 production installer scripts use .NET SHA256 instead of Get-FileHash",
        all(
            "Get-FileHash" not in script.read_text(encoding="utf-8")
            and "[System.Security.Cryptography.SHA256]::Create()"
            in script.read_text(encoding="utf-8")
            for script in sha_scripts
        ),
    )
    on_init = text[
        text.index("Function .onInit") : text.index("FunctionEnd", text.index("Function .onInit"))
    ]
    uninstall_section = text[
        text.index('Section "Uninstall"') : text.index(
            "SectionEnd", text.index('Section "Uninstall"')
        )
    ]
    clear_psmodule = "System::Call 'Kernel32::SetEnvironmentVariable(t \"PSModulePath\", i 0)'"
    check(
        "PAY12 NSIS clears inherited PSModulePath and preserves /D= overrides",
        clear_psmodule in on_init
        and clear_psmodule in uninstall_section
        and '${If} $INSTDIR == ""' in on_init,
    )
    section_blocks = re.findall(
        r"^Section\s+.*?^SectionEnd",
        text + "\n" + generated_plugins,
        flags=re.DOTALL | re.MULTILINE,
    )
    section_msgboxes = [
        line.strip()
        for block in section_blocks
        for line in block.splitlines()
        if line.strip().startswith("MessageBox ")
    ]
    check(
        "PAY13 every silent-reachable section MessageBox specifies /SD",
        len(section_msgboxes) >= 9 and all("/SD " in line for line in section_msgboxes),
    )


def check_plugin_selection_page_contract():
    """First-party plugin selection page renders meta and READMEs and filters payload install."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    generated = (INSTALLER_NSI.parent / "plugin-sections.nsh").read_text(encoding="utf-8")
    helper = (INSTALLER_NSI.parent / "install-jar-payload.ps1").read_text(encoding="utf-8")
    directory_page = text.index("!insertmacro MUI_PAGE_DIRECTORY")
    plugin_page = text.index("Page custom PluginSelectionCreate PluginSelectionLeave")
    discovery_page = text.index("Page custom CubismDiscoveryCreate CubismDiscoveryLeave")
    check(
        "PS1 plugin selection page is placed between Directory and Cubism discovery",
        directory_page < plugin_page < discovery_page,
    )
    check(
        "PS2 .onInit initializes default plugin selections",
        "Call InitPluginSelectionDefaults" in text
        and "Function InitPluginSelectionDefaults" in generated
        and f'StrCpy $PluginTotalCount "{len(REAL_MODULES)}"' in generated,
    )
    check(
        "PS3 plugin selection page creates list, select/deselect buttons, checkbox, and RichEdit20W README viewer",
        "Function PluginSelectionCreate" in text
        and 'nsDialogs::CreateControl "RichEdit20W"' in text
        and "Function LoadPluginReadme" in text
        and "0x0461" in text
        and "0x0435" in text
        and "Call StagePluginReadmeFiles" in text
        and "Call PopulatePluginSelectionList" in text
        and "Call UpdatePluginSelectionDetails" in text,
    )
    check(
        "PS4 generated plugin sections stage localized RTF READMEs and write skip markers",
        "Function StagePluginReadmeFiles" in generated
        and "Function WritePluginSelectionSkipMarkers" in generated
        and "Call WritePluginSelectionSkipMarkers" in generated
        and "IntOp $1 $1 & 0xF000" in generated
        and "${If} $1 == 8192" in generated
        and "== 0x2000" not in generated
        and ".skip" in generated
        and 'Write-Output "SKIP_UNSELECTED|$($entry.Relative)"' in helper,
    )
    check(
        "PS5 native list items align text pointers for the installer target",
        "&i${NSIS_PTR_SIZE} 0, t r2" in text
        and "&i${NSIS_PTR_SIZE} 0xF000, p 0" in text
        and "&i${NSIS_PTR_SIZE} 3, p 0" in text,
    )


def check_icon_contract():
    """The exact host-provided icon is staged into executables, shortcuts, and the form."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    ico = ICON_DIR / "turboism.ico"
    png = ICON_DIR / "turboism.png"
    check("I1 exact ICO asset exists", ico.is_file() and ico.stat().st_size == 251547)
    check("I1 exact PNG asset exists", png.is_file() and png.stat().st_size == 3503132)

    check(
        "I2 exact ICO hash is pinned",
        hashlib.sha256(ico.read_bytes()).hexdigest()
        == "77c70e14edf3a88ba38dd43d6e0b0720f2e4aa8d527b03fba0493e33509d0899",
    )
    check(
        "I2 exact PNG hash is pinned",
        hashlib.sha256(png.read_bytes()).hexdigest()
        == "92cb49349cc27e6f96d33a37ff6ab4d0c00ccc738eb55b3165973d47c38eafd2",
    )
    assemble = (INSTALLER_NSI.parent / "assemble-release.sh").read_text(encoding="utf-8")
    check(
        "I3 installer and uninstaller use the icon",
        'Icon "${ICON_FILE}"' in text
        and 'UninstallIcon "${ICON_FILE}"' in text
        and 'MUI_ICON "${ICON_FILE}"' in text
        and 'MUI_UNICON "${ICON_FILE}"' in text
        and '-DICON_FILE="$repo_root/packaging/windows-installer/assets/turboism.ico"' in assemble,
    )
    check(
        "I4 installed icon assets are checksum-staged and removed",
        '("turboism.ico", stage / "turboism.ico")' in assemble
        and '("turboism.png", stage / "turboism.png")' in assemble
        and 'Delete "$INSTDIR\\turboism.ico"' in text
        and 'Delete "$INSTDIR\\turboism.png"' in text,
    )
    check(
        "I5 Start-menu shortcuts use the installed ICO", text.count("$INSTDIR\\turboism.ico") >= 4
    )
    check(
        "I6 managed Cubism shortcuts use the installed ICO",
        '$shortcut.IconLocation = "$iconPath,0"' in common,
    )
    check(
        "I7 configurator uses and disposes the installed ICO",
        "$form.Icon = $formIcon" in configure
        and "$formIcon.Dispose()" in configure
        and "$form.Dispose()" in configure,
    )


def check_launcher_and_shortcut_contract():
    """Windows launch scripts avoid $HOME and publish no-space shortcut names."""
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    launcher = (INSTALLER_NSI.parent / "launch-cubism-turboism.ps1").read_text(encoding="utf-8")
    configure = (INSTALLER_NSI.parent / "configure_turboism.ps1").read_text(encoding="utf-8")
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    check(
        "L1 production launcher avoids PowerShell's read-only HOME variable",
        not re.search(r"(?i)\$home\b", launcher + common),
    )
    check(
        "L2 generated managed shortcut names contain no spaces",
        'return "Turboism_Cubism_' in common and '"-D3D"' in common,
    )
    check(
        "L3 legacy managed shortcut names remain admitted for cleanup",
        "Turboism Cubism 5\\." in common,
    )
    shortcut_match = re.search(
        r"\$nameOk\s*=\s*\$name\s*-match\s*'([^']+)'\s*-or\s*\$name\s*-match\s*'([^']+)'", common
    )
    pat1 = re.sub(r"\\p\{[A-Za-z]+\}", r"\\w", shortcut_match.group(1)) if shortcut_match else ""
    pat2 = re.sub(r"\\p\{[A-Za-z]+\}", r"\\w", shortcut_match.group(2)) if shortcut_match else ""
    check(
        "L3b managed shortcut patterns admit all reviewed 5.0.00-5.3.05 versions",
        shortcut_match is not None
        and all(
            re.match(pat1, f"Turboism_Cubism_{v}_Live2D_Cubism_{v}-A1B2C3D4E5F6.lnk", re.I)
            and re.match(pat1, f"Turboism_Cubism_{v}_Live2D_Cubism_{v}-A1B2C3D4E5F6-D3D.lnk", re.I)
            and re.match(pat2, f"Turboism Cubism {v} [Live2D Cubism {v}-A1B2C3D4E5F6].lnk", re.I)
            and re.match(
                pat2, f"Turboism Cubism {v} [Live2D Cubism {v}-A1B2C3D4E5F6] - D3D.lnk", re.I
            )
            for v in [
                "5.0.00",
                "5.1.00",
                "5.1.03",
                "5.2.03",
                "5.3.02",
                "5.3.04",
                "5.3.05",
                "5.0",
                "5.2",
            ]
        ),
    )
    check(
        "L4 installer Start Menu shortcut names contain no spaces",
        '"Turboism_Configurator"' in text
        and '"Turboism_Uninstall"' in text
        and '"Turboism_Launch_Cubism"' in text,
    )
    legacy_start_menu = [
        "Turboism Configurator.lnk",
        "Uninstall Turboism.lnk",
        "Launch Cubism.lnk",
        "Turboism 配置器.lnk",
        "卸载 Turboism.lnk",
        "启动 Cubism.lnk",
        "Turboism 設定.lnk",
        "Turboism をアンインストール.lnk",
        "Cubism を起動.lnk",
    ]
    macro_start = text.index("!macro RemoveLegacyStartMenuShortcuts")
    macro_end = text.index("!macroend", macro_start)
    legacy_macro = text[macro_start:macro_end]
    start_menu = text[
        text.index('Section "-StartMenuAndRegistry"') : text.index(
            "SectionEnd", text.index('Section "-StartMenuAndRegistry"')
        )
    ]
    uninstall = text[
        text.index('Section "Uninstall"') : text.index(
            "SectionEnd", text.index('Section "Uninstall"')
        )
    ]
    check(
        "L5 upgrades and uninstall share all 0.43.0 Start Menu names",
        all(
            ('Delete "$SMPROGRAMS\\Turboism\\' + name + '"') in legacy_macro
            for name in legacy_start_menu
        )
        and "!insertmacro RemoveLegacyStartMenuShortcuts" in start_menu
        and "!insertmacro RemoveLegacyStartMenuShortcuts" in uninstall,
    )
    check(
        "L6 installer leaves BAT integration unchecked by default for UAC-free setup",
        "optionally enable" in text
        and "默认不勾选" in text
        and "当前支持版本：5.0.00–5.3.05" in text
        and "Currently supported versions: 5.0.00–5.3.05" in text
        and "BatIntegrationHelp" not in text
        and "StrCpy $integrateCubismBat 0" in text
        and "$integrateCubismBat" in text
        and "$batCheck" in configure,
    )
    check(
        "L6b Start-menu and BAT controls are independent and reversible",
        "$createStartMenu" in text
        and "$integrateCubismBat" in text
        and "Disable-CubismShortcutIntegration" in common
        and "Restore-CubismBatIntegrations" in common,
    )
    launch_options = text[
        text.index("Function LaunchOptionsCreate") : text.index(
            "FunctionEnd", text.index("Function LaunchOptionsLeave")
        )
    ]
    check(
        "L6d launch options are independent, localized, and tightly spaced",
        all(
            (f"LangString DesktopShortcutOption ${{LANG_{lang}}}") in text
            for lang in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        )
        and '${NSD_CreateCheckbox} 0 30u 100% 18u "$(StartMenuOption)"' in launch_options
        and '${NSD_CreateCheckbox} 0 50u 100% 18u "$(DesktopShortcutOption)"' in launch_options
        and '${NSD_CreateCheckbox} 0 70u 100% 32u "$(BatIntegrationOption)"' in launch_options
        and "$DesktopShortcutCheckbox" in launch_options
        and "${NSD_GetState} $DesktopShortcutCheckbox $createDesktopShortcut" in launch_options
        and "StrCpy $createDesktopShortcut 1" in text
        and "${NSD_Check} $DesktopShortcutCheckbox" in launch_options,
    )
    check(
        "L6e installer title includes the configured Turboism version",
        'Name "Turboism ${VER}"' in text,
    )
    check(
        "L6f desktop shortcut creation, opt-out cleanup, and uninstall are symmetric",
        'CreateShortCut "$DESKTOP\\Turboism_Launch_Cubism.lnk"' in start_menu
        and start_menu.count('Delete "$DESKTOP\\Turboism_Launch_Cubism.lnk"') == 1
        and 'Delete "$DESKTOP\\Turboism_Launch_Cubism.lnk"' in uninstall
        and "${AndIf} $createDesktopShortcut == 0" in text,
    )
    check(
        "L6c fresh official BAT backups preserve exact source bytes",
        "[System.IO.File]::Copy($bat, $backup, $false)" in common
        and "Cubism BAT backup verification failed" in common
        and "[int64]$backupFile.Length -ne $originalLength" in common
        and "(Get-CubismSha256 $backup) -ine $originalHash" in common,
    )
    check(
        "L7 finish page offers opt-in launch and installation directory actions",
        "MUI_FINISHPAGE_RUN_FUNCTION LaunchTurboism" in text
        and 'MUI_FINISHPAGE_RUN_TEXT "$(FinishLaunchTurboismText)"' in text
        and "MUI_FINISHPAGE_RUN_NOTCHECKED" in text
        and "MUI_FINISHPAGE_SHOWREADME_NOTCHECKED" in text
        and "MUI_FINISHPAGE_SHOWREADME_FUNCTION OpenInstallDirectory" in text
        and all(
            (f"LangString FinishLaunchTurboismText ${{LANG_{lang}}}") in text
            for lang in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        )
        and "FinishOpenFolderText" in text
        and 'Exec \'"$SYSDIR\\cmd.exe" /D /S /C ""$INSTDIR\\launch-cubism-turboism.bat""\'' in text
        and 'ExecShell "" "$INSTDIR\\launch-cubism-turboism.bat"' not in text
        and "explorer.exe" in text,
    )
    install_success = text[
        text.index("Function RunFinalConfiguration") : text.index(
            "FunctionEnd", text.index("Function RunFinalConfiguration")
        )
    ]
    check(
        "L7b discovery payload is removed after configuration and before the Finish page",
        'RMDir /r "$CubismDiscoveryWorkDir"' in install_success
        and 'StrCpy $CubismDiscoveryWorkDir ""' in install_success
        and install_success.index("-InitializeSelection")
        < install_success.index("-IntegrateBat")
        < install_success.index("InstallerConfigurationDone:")
        < install_success.index('RMDir /r "$CubismDiscoveryWorkDir"'),
    )
    check(
        "L8 managed launcher prints the Turboism banner before Cubism selection",
        "function Write-TurboismLauncherBanner" in launcher
        and "For you, a bouquet." in launcher
        and 'Join-Path $turboismHome "README.txt"' in launcher
        and launcher.index("\nWrite-TurboismLauncherBanner\n")
        < launcher.index("$cubism = Resolve-SelectedCandidate"),
    )


def check_eula_contract():
    """AGPL-3.0-only acceptance remains first; a separate localized EULA is mandatory and packaged."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    eula_files = {
        "en": EULA_DIR / "EULA.en.txt",
        "zh": EULA_DIR / "EULA.zh-Hans.txt",
        "ja": EULA_DIR / "EULA.ja.txt",
        "ko": EULA_DIR / "EULA.ko.txt",
    }
    for locale, path in eula_files.items():
        check(
            f"EULA {locale} exists and is non-empty",
            path.is_file() and path.stat().st_size > 500,
            str(path),
        )
    en = eula_files["en"].read_text(encoding="utf-8")
    zh = eula_files["zh"].read_text(encoding="utf-8")
    ja = eula_files["ja"].read_text(encoding="utf-8")
    ko = eula_files["ko"].read_text(encoding="utf-8")

    def clean_md_eula(content: str) -> str:
        """Strip Markdown header links, headings, and emphasis to match plain-text EULA copy."""
        body = re.sub(r"^\[.*?\]\(.*?\).*?\n\n", "", content)
        body = re.sub(r"^#{1,6}\s+", "", body, flags=re.MULTILINE)
        return body.replace("**", "").replace("  \n", "\n")

    root_eula = (EULA_DIR.parent.parent / "EULA.md").read_text(encoding="utf-8")
    derived_root = clean_md_eula(root_eula)
    check("root EULA is English and matches packaging copy exactly", derived_root == en)
    check(
        "root EULA is version 2.2 and final",
        "Version 2.2" in root_eula
        and "Release date: 2026-09-23" in root_eula
        and "DRAFT" not in root_eula,
    )
    check(
        "root EULA retains the concise license, independence, and liability notice",
        "TURBOISM END USER RUNTIME STATEMENT AND DISCLAIMER" in root_eula
        and "AGPL-3.0-only" in root_eula
        and "not an official Cubism product" in root_eula
        and "data loss, file corruption" in root_eula
        and "cannot legally be excluded" in root_eula
        and "The Simplified Chinese text is authoritative" in root_eula,
    )

    docs_zh_eula = (EULA_DIR.parent.parent / "docs/zh/EULA.md").read_text(encoding="utf-8")
    derived_zh = clean_md_eula(docs_zh_eula)
    check("docs zh EULA is authoritative and packaging copy is derived exactly", derived_zh == zh)
    check(
        "docs zh EULA is version 2.2 and final",
        "版本：2.2" in docs_zh_eula
        and "发布日期：2026-09-23" in docs_zh_eula
        and "草案" not in docs_zh_eula,
    )
    check(
        "docs zh EULA retains the concise license, independence, and liability notice",
        "TURBOISM 最终用户运行声明与免责声明" in docs_zh_eula
        and "AGPL-3.0-only" in docs_zh_eula
        and "并非 Cubism 官方产品" in docs_zh_eula
        and "数据丢失、文件损坏" in docs_zh_eula
        and "不排除依法不得免除的责任" in docs_zh_eula
        and "本版本以简体中文文本为正式文本" in docs_zh_eula,
    )

    docs_en_eula = (EULA_DIR.parent.parent / "docs/en/EULA.md").read_text(encoding="utf-8")
    docs_ja_eula = (EULA_DIR.parent.parent / "docs/ja/EULA.md").read_text(encoding="utf-8")
    docs_ko_eula = (EULA_DIR.parent.parent / "docs/ko/EULA.md").read_text(encoding="utf-8")
    check("docs en EULA matches packaging English copy", clean_md_eula(docs_en_eula) == en)
    check("docs ja EULA matches packaging Japanese copy", clean_md_eula(docs_ja_eula) == ja)
    check("docs ko EULA matches packaging Korean copy", clean_md_eula(docs_ko_eula) == ko)

    check(
        "localized notices identify Simplified Chinese as authoritative",
        "The Simplified Chinese text is authoritative" in en
        and "本版本以简体中文文本为正式文本" in zh
        and "簡体字中国語文を正文とします" in ja
        and "중국어 간체 본문이 정본이며" in ko,
    )
    first = text.index('!insertmacro MUI_PAGE_LICENSE "${LICENSE_FILE}"')
    statement = text.index('!insertmacro MUI_PAGE_LICENSE "$(EulaFile)"')
    acknowledgements_page = text.index(
        "Page custom EulaAcknowledgementsCreate EulaAcknowledgementsLeave"
    )
    directory_page = text.index("!insertmacro MUI_PAGE_DIRECTORY")
    check(
        "EULA statement and acknowledgements are separate pages after AGPL-3.0-only",
        first < statement < acknowledgements_page < directory_page,
    )
    check(
        "Mode page and Components page are removed",
        "Page custom ModeCreate ModeLeave" not in text
        and "!insertmacro MUI_PAGE_COMPONENTS" not in text,
    )
    check(
        "Simplified Chinese AGPL-3.0-only acceptance consistently uses 我同意",
        'LangString LicenseBottomText ${LANG_SIMPCHINESE} "如果您同意 AGPL-3.0-only，请勾选下方复选框后继续。"'
        in text
        and 'LangString LicenseAcceptText ${LANG_SIMPCHINESE} "我同意 AGPL-3.0-only"' in text
        and "我接受 AGPL-3.0-only" not in text,
    )
    statement_declaration = text[
        first + len('!insertmacro MUI_PAGE_LICENSE "${LICENSE_FILE}"') : statement
    ]
    check(
        "EULA statement page keeps the complete localized scrollable body",
        'MUI_LICENSEPAGE_TEXT_TOP "$(EulaTopText)"' in statement_declaration
        and "MUI_LICENSEPAGE_CHECKBOX" not in statement_declaration
        and "MUI_PAGE_CUSTOMFUNCTION_SHOW" not in statement_declaration
        and "MUI_PAGE_CUSTOMFUNCTION_LEAVE" not in statement_declaration,
    )
    check(
        "EULA top text does not mention next page confirmations and is localized across languages",
        'LangString EulaTopText ${LANG_SIMPCHINESE} "请阅读下方完整的 Turboism 最终用户运行声明与免责声明。"'
        in text
        and 'LangString EulaTopText ${LANG_ENGLISH} "Review the full Turboism End User Runtime Statement and Disclaimer below."'
        in text
        and 'LangString EulaTopText ${LANG_JAPANESE} "以下の Turboism エンドユーザー運用声明および免責事項の全文を確認してください。"'
        in text
        and 'LangString EulaTopText ${LANG_KOREAN} "아래에서 Turboism 최종 사용자 실행 고지 및 면책 조항 전문을 확인하세요."'
        in text
        and "四项必选确认位于下一页" not in text
        and "The four required acknowledgements are on the next page" not in text,
    )
    check(
        "Simplified Chinese EULA agree button consistently uses 我同意(I)",
        '!define MUI_LICENSEPAGE_BUTTON "$(EulaAgreeButtonText)"' in statement_declaration
        and 'LangString EulaAgreeButtonText ${LANG_SIMPCHINESE} "我同意(&I)"' in text
        and "我接受(&I)" not in text,
    )
    acknowledgements = (
        "我确认 Turboism 是独立第三方项目，并非 Live2D 官方产品。",
        "我确认使用 Cubism 仍需合法、有效的授权；Turboism 不提供、替代或绕过 Cubism 的许可校验。",
        "我确认我已理解：由我启动或授权的插件、脚本、MCP、API 和自动化操作可能修改、覆盖或删除工程内容，并将自行保留独立备份。",
        "我确认我已理解：Turboism 是按现状提供的开源项目，不保证持续兼容、无错误或成功恢复。",
    )
    create_start = text.index("Function EulaAcknowledgementsCreate")
    create_end = text.index("FunctionEnd", create_start)
    create = text[create_start:create_end]
    leave_start = text.index("Function EulaAcknowledgementsLeave")
    leave_end = text.index("FunctionEnd", leave_start)
    leave = text[leave_start:leave_end]
    check(
        "NSIS acknowledgement page shows four standard independent checkboxes",
        all(value in text for value in acknowledgements)
        and create.count("${NSD_CreateCheckbox}") == 4
        and all(f"EulaAck{index}Checkbox" in create for index in range(1, 5)),
    )
    check(
        "NSIS acknowledgement rows are compact, contiguous, and fully visible",
        '${NSD_CreateCheckbox} 0 0 100% 24u "$(EulaAck1)"' in create
        and '${NSD_CreateCheckbox} 0 24u 100% 30u "$(EulaAck2)"' in create
        and '${NSD_CreateCheckbox} 0 54u 100% 38u "$(EulaAck3)"' in create
        and '${NSD_CreateCheckbox} 0 92u 100% 30u "$(EulaAck4)"' in create,
    )
    check(
        "NSIS reads and requires all four acknowledgement states",
        leave.count("${NSD_GetState}") == 4
        and all(f"$EulaAck{index}State" in leave for index in range(1, 5))
        and "$(EulaRequired)" in leave
        and "Abort" in leave,
    )
    check(
        "NSIS preserves acknowledgement choices across Back navigation",
        "${NSD_OnBack} EulaAcknowledgementsSave" in create
        and "Function EulaAcknowledgementsSave" in text
        and all(f"$EulaAck{index}State" in create for index in range(1, 5)),
    )
    check(
        "NSIS does not attach acknowledgement controls to the MUI License page",
        "CreateEulaAcknowledgement" not in text
        and "EulaUpdateNext" not in text
        and "Function EulaShow" not in text
        and "Function EulaLeave" not in text
        and "EulaNativeAccept" not in text,
    )
    check(
        "NSIS EULA files are localized",
        all(
            (f"LicenseLangString EulaFile ${{LANG_{lang}}}") in text
            for lang in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        ),
    )
    on_init = text[
        text.index("Function .onInit") : text.index("FunctionEnd", text.index("Function .onInit"))
    ]
    check(
        "NSIS registers Korean and offers a language-selection dialog before the welcome page",
        '!insertmacro MUI_LANGUAGE "Korean"' in text
        and "!define MUI_LANGDLL_ALLLANGUAGES" in text
        and "!insertmacro MUI_LANGDLL_DISPLAY" in on_init,
    )
    check(
        "Korean installer UI uses the Korean EULA",
        'LicenseLangString EulaFile ${LANG_KOREAN} "${EULA_DIR}/EULA.ko.txt"' in text,
    )
    plugin_sections = (INSTALLER_NSI.parent / "plugin-sections.nsh").read_text(encoding="utf-8")
    check(
        "generated plugin sections localize display names and descriptions in Korean",
        all(
            (f"LangString PLUGIN_NAME_{pid} ${{LANG_KOREAN}}") in plugin_sections
            for pid in ("dev_turboism_plugin_webdav", "dev_turboism_plugin_mcp")
        )
        and all(
            (f"LangString PLUGIN_DESC_{pid} ${{LANG_KOREAN}}") in plugin_sections
            for pid in ("dev_turboism_plugin_webdav", "dev_turboism_plugin_mcp")
        ),
    )
    generator = (INSTALLER_NSI.parent / "assemble-release.sh").read_text(encoding="utf-8")
    check(
        "NSIS license pages use BOM-prefixed UTF-8 EULA copies",
        "printf '\\xef\\xbb\\xbf'" in generator
        and 'mkdir -p "$generated/eula"' in generator
        and '-DEULA_DIR="$generated/eula"' in generator
        and '-DEULA_DIR="$repo_root/packaging/eula"' not in generator
        and "EULA.$lang.txt" in generator,
    )
    core_payload = generator[
        generator.index("core_payload = [") : generator.index("plugin_payload = [")
    ]
    uninstall_start = text.index('Section "Uninstall"')
    uninstall_end = text.index("SectionEnd", uninstall_start)
    uninstall = text[uninstall_start:uninstall_end]
    for name in ("EULA.en.txt", "EULA.zh-Hans.txt", "EULA.ja.txt", "EULA.ko.txt"):
        check(
            f"NSIS checksum-packages {name}",
            (f'("{name}", stage / "{name}")') in core_payload,
        )
        check(f"NSIS uninstalls {name}", (f'Delete "$INSTDIR\\{name}"') in uninstall)


def check_graal_fallback_contract():
    """Managed launch must recover from a missing saved/default GraalVM choice.

    Explicit ``-CubismJava`` input remains strict, while the persisted/default
    preference may fall back to the selected Cubism installation's bundled
    Java and must show the official installation URL.
    """
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    launcher = (INSTALLER_NSI.parent / "launch-cubism-turboism.ps1").read_text(encoding="utf-8")
    check(
        "G1 nullable GraalVM discovery helper exists",
        "function Find-CubismGraalJava" in common and 'return ""' in common,
    )
    check(
        "G1b discovery accepts GraalVM metadata across vendors and Java versions",
        "function Test-CubismCompatibleGraalJava" in common
        and 'GRAALVM_VERSION="[^"\\r\\n]+"' in common
        and 'JAVA_VERSION="[^"\\r\\n]+"' in common
        and 'IMPLEMENTOR="GraalVM Community"' not in common
        and 'GRAALVM_VERSION="25\\.2\\.4"' not in common
        and 'JAVA_VERSION="25\\.0\\.4"' not in common,
    )
    discovery = common[
        common.index("function Find-CubismGraalJava") : common.index(
            "function Resolve-CubismGraalJava"
        )
    ]
    check(
        "G1c custom GraalVM path is consulted after automatic discovery",
        "function Read-CubismGraalVmPath" in common
        and "$configured = Read-CubismGraalVmPath -TurboismHome $TurboismHome" in discovery
        and discovery.index('$candidates += (Join-Path $TurboismHome "graalvm\\bin\\java.exe")')
        < discovery.index("$configured = Read-CubismGraalVmPath"),
    )
    check(
        "G1d custom path accepts the documented bin directory level",
        '(Split-Path -Leaf $path) -ieq "bin"' in discovery
        and 'Join-Path $path "java.exe"' in discovery,
    )
    check(
        "G1e missing optional custom path is strict-mode safe",
        '$launcherProperty.Value.PSObject.Properties["graalVmPath"]' in common
        and "$null -eq $pathProperty" in common,
    )
    check(
        "G2 explicit Cubism Java override remains strict for missing paths",
        "function Resolve-CubismGraalJava" in common
        and "no GraalVM java.exe is available" in common
        and "Resolve-CubismGraalJava -TurboismHome $turboismHome -ExplicitJava $CubismJava"
        in launcher
        and "Test-CubismNormalFile $explicit" in common,
    )
    fallback = launcher[
        launcher.index("else {\n    $javaOverride = Find-CubismGraalJava") : launcher.index(
            "Write-Host ($M.Jvm", launcher.index("else {\n    $javaOverride = Find-CubismGraalJava")
        )
    ]
    check(
        "G3 saved/default GraalVM falls back to bundled mode",
        '$cubismJvm = "bundled"' in fallback and "Write-Warning $M.GraalFallback" in fallback,
    )
    check(
        "G4 fallback warning links the official GraalVM page",
        "https://www.graalvm.org/downloads/" in launcher,
    )


def check_uninstall_config_option():
    """Uninstall confirm page keep-config checkbox must belong to the MUI page and default checked."""
    text = INSTALLER_NSI.read_text(encoding="utf-8")
    show_start = text.index("Function un.ConfirmShow")
    show_end = text.index("FunctionEnd", show_start)
    show = text[show_start:show_end]
    leave_start = text.index("Function un.ConfirmLeave")
    leave_end = text.index("FunctionEnd", leave_start)
    leave = text[leave_start:leave_end]
    uninstall_start = text.index('Section "Uninstall"')
    uninstall_end = text.index("SectionEnd", uninstall_start)
    uninstall = text[uninstall_start:uninstall_end]

    check(
        "UC1 checkbox belongs to the MUI uninstall page",
        "p $mui.UnConfirmPage, i ${UN_KEEP_CONFIG_CONTROL_ID}" in show,
    )
    check(
        "UC1 checkbox is not attached to the wizard parent",
        "p $HWNDPARENT, i ${UN_KEEP_CONFIG_CONTROL_ID}" not in show,
    )
    check(
        "UC2 keep-config option defaults checked",
        "StrCpy $unKeepConfig 1" in show and "${BM_SETCHECK} ${BST_CHECKED} 0" in show,
    )
    # The page is laid out by NSIS itself, so fixed pixel geometry collided with the
    # directory label and path edit box that MUI draws on the same rows.
    create = show[show.index("user32::CreateWindowEx") :]
    create = create[: create.index("\n")]
    check(
        "UC2b checkbox geometry derives from the directory row",
        "user32::GetClientRect(p $mui.UnConfirmPage" in show
        and "user32::GetWindowRect(p $mui.UnConfirmPage.Directory," in show
        and "user32::GetWindowRect(p $mui.UnConfirmPage.DirectoryText," in show
        and "i $R3, i $R6, i $R7, i $R4" in create,
    )
    check(
        "UC2c checkbox row follows the measured directory edit box",
        "IntOp $R4 $R2 - $R1" in show
        and "IntOp $R5 $R4 / ${UN_KEEP_CONFIG_GAP_DIVISOR}" in show
        and "IntOp $R6 $R2 + $R5" in show,
    )
    check(
        "UC2d checkbox inherits the page font",
        "${WM_GETFONT} 0 0 $unCfgFont" in show and "${WM_SETFONT} $unCfgFont 1" in show,
    )
    check(
        "UC2e checkbox handle comes back through a register",
        "p .r0'" in create and "StrCpy $unCfgCheckbox $0" in show,
    )
    check(
        "UC3 leave callback reads checkbox state directly",
        "${BM_GETCHECK} 0 0 $unKeepConfig" in leave,
    )
    check(
        "UC4 config is deleted only when keep is unchecked",
        "${If} $unKeepConfig == 0" in uninstall and 'Delete "$INSTDIR\\config.json"' in uninstall,
    )
    check(
        "UC4b keep restores user config/data directories after runtime cleanup",
        'CreateDirectory "$INSTDIR\\config"' in uninstall
        and 'CreateDirectory "$INSTDIR\\data"' in uninstall,
    )
    check(
        "UC5 localized label describes retention",
        all(
            (f"LangString UnKeepConfigLabel ${{LANG_{lang}}}") in text
            for lang in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        )
        and "UnDeleteConfigLabel" not in text
        and "$unDeleteConfig" not in text,
    )
    # The user documentation must match the real semantics of the uninstall confirmation page: the
    # checkbox label keeps config.json and is checked by default. The en/zh/ja templates previously
    # described a deletion, the opposite of the implementation.
    readme_dir = INSTALLER_NSI.parent
    readme_semantics = (
        (
            "README.en.txt.template",
            '"Keep config.json (user configuration)"',
            "Also delete config.json",
        ),
        ("README.zh.txt.template", "「保留 config.json（用户配置）」", "同时删除 config.json"),
        ("README.ja.txt.template", "保持する」チェック", "（ユーザー設定）も"),
        ("README.ko.txt.template", '"config.json(사용자 설정) 유지"', "(사용자 설정)도 삭제"),
    )
    for name, keeps, deletes in readme_semantics:
        body = (readme_dir / name).read_text(encoding="utf-8")
        check(
            f"UC5b {name} documents the retention checkbox", keeps in body and deletes not in body
        )


def check_uninstall_postcondition():
    """Uninstall fail-closed order regression: cleanup call/$0 non-zero guard -> fail closed if
    state file still exists -> only then allow DeleteRegKey and payload deletion; LICENSE
    deletion must use the exact baseline name."""
    stmts = uninstall_statements()
    texts = [t for _, t in stmts]
    cleanup = find_stmt(texts, lambda t: "nsExec::ExecToLog" in t and "-Cleanup" in t)
    check("U1 managed cleanup call exists", cleanup is not None)
    if cleanup is None:
        return
    guard0 = find_stmt(texts, lambda t: t == "${If} $0 != 0")
    check("U1 cleanup precedes $0 non-zero guard", guard0 is not None and guard0 > cleanup)
    check(
        "U1 $0 guard fails closed (ShortcutCleanupFailure + Abort)",
        guard0 is not None
        and any("ShortcutCleanupFailure" in t for t in texts[guard0 : guard0 + 3])
        and "Abort" in texts[guard0 : guard0 + 3],
    )
    if guard0 is None:
        return
    state = find_stmt(texts, lambda t: "${FileExists}" in t and "cubism-installations.json" in t)
    check("U2 state file fail-closed guard exists", state is not None)
    if state is None:
        return
    check("U2 state guard follows $0 guard", state > guard0)
    check(
        "U2 state guard fails closed (ShortcutCleanupFailure + Abort)",
        any("ShortcutCleanupFailure" in t for t in texts[state : state + 3])
        and "Abort" in texts[state : state + 3],
    )
    regkey = find_stmt(texts, lambda t: t.startswith("DeleteRegKey"))
    payload = find_stmt(texts, lambda t: t.startswith('Delete "$INSTDIR\\'))
    check("U3 state guard precedes DeleteRegKey", regkey is not None and state < regkey)
    check("U3 state guard precedes payload deletion", payload is not None and state < payload)
    lic_txt = find_stmt(texts, lambda t: t == 'Delete "$INSTDIR\\LICENSE.txt"')
    lic_legacy = find_stmt(texts, lambda t: t == 'Delete "$INSTDIR\\LICENSE"')
    check(
        "U4 delete exact LICENSE.txt and legacy LICENSE leftover",
        lic_txt is not None and lic_legacy is not None and lic_txt < lic_legacy,
    )

    # U5: the plugins directory uses an allowlist delete with the same semantics as the IzPack
    # uninstaller. It deletes only the JARs the installer deployed, which the generated
    # un.DeleteInstallerPluginJars names, keeps an unknown file and a third-party JAR, and removes
    # the directory only when it is empty. Restoring RMDir /r is forbidden.
    generated = (INSTALLER_NSI.parent / "plugin-sections.nsh").read_text(encoding="utf-8")
    check(
        "U5 plugins directory forbids recursive delete",
        not any('RMDir /r "$INSTDIR\\plugins"' in t for t in texts),
    )
    check(
        "U5 plugins allowlist call precedes empty dir removal",
        any("Call un.DeleteInstallerPluginJars" in t for t in texts)
        and any(t == 'RMDir "$INSTDIR\\plugins"' for t in texts),
    )
    check(
        "U5 generator emits uninstall allowlist function",
        "Function un.DeleteInstallerPluginJars" in generated
        and all((f'Delete "$INSTDIR\\plugins\\{m}.jar"') in generated for m in REAL_MODULES)
        and 'RMDir /r "$INSTDIR\\plugins"' not in generated,
    )


def check_safe_mode_and_crash_recovery_contract():
    """Verify launcher Safe Mode, crash-recovery marker, and NSIS Start Menu shortcut contract."""
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    launcher = (INSTALLER_NSI.parent / "launch-cubism-turboism.ps1").read_text(encoding="utf-8")
    nsis = INSTALLER_NSI.read_text(encoding="utf-8-sig")
    check("SM1 launcher exposes -SafeMode switch", "[switch]$SafeMode" in launcher)
    check(
        "SM2 launcher localizes SafeModeOption and CrashRecoveryNotice across en/zh/ja/ko",
        launcher.count("SafeModeOption = ") == 4 and launcher.count("CrashRecoveryNotice = ") == 4,
    )
    check(
        "SM3 common helper appends safeMode=true option token when -SafeMode is set",
        "$script:CubismAgentSafeModeOption = ';safeMode=true'" in common
        and "$agentOptions += $script:CubismAgentSafeModeOption" in common
        and "-SafeMode:$SafeMode" in common,
    )
    check(
        "SM4 startup crash marker helpers target state\\runtime\\startup-in-progress.json",
        "$script:CubismStartupMarkerRelativePath = 'state\\runtime\\startup-in-progress.json'"
        in common
        and "function Test-TurboismStartupMarker" in common
        and "function Write-TurboismStartupMarker" in common
        and "function Clear-TurboismStartupMarker" in common,
    )
    check(
        "SM5 launcher detects crash marker, forces dialog open, writes before launch, and clears on exit 0",
        "Test-TurboismStartupMarker -TurboismHome $turboismHome" in launcher
        and "$forceShowUi = [bool]$ShowLauncher -or $script:PreviousStartupIncomplete" in launcher
        and "-CrashRecovery:$script:PreviousStartupIncomplete" in launcher
        and "Write-TurboismStartupMarker -TurboismHome $turboismHome -SafeMode:$script:EffectiveSafeMode"
        in launcher
        and "if (-not $ProbeOnly -and $exitCode -eq 0)" in launcher
        and "Clear-TurboismStartupMarker -TurboismHome $turboismHome" in launcher,
    )
    check(
        "SM6 NSIS defines localized StartMenuSafeModeName across all 4 languages without spaces",
        all(
            (f"LangString StartMenuSafeModeName ${{LANG_{lang}}}") in nsis
            for lang in ("ENGLISH", "SIMPCHINESE", "JAPANESE", "KOREAN")
        ),
    )
    check(
        "SM7 NSIS creates Safe Mode Start Menu shortcut with -Gui -SafeMode and deletes on opt-out and uninstall",
        'CreateShortCut "$SMPROGRAMS\\Turboism\\$(StartMenuSafeModeName).lnk"' in nsis
        and '-File $\\"$INSTDIR\\launch-cubism-turboism.ps1$\\" -Gui -SafeMode' in nsis
        and nsis.count('Delete "$SMPROGRAMS\\Turboism\\$(StartMenuSafeModeName).lnk"') == 2,
    )


def check_explicit_java_validation_contract():
    """Verify explicit Java validation rejects UNC paths and non-Java executables, and protocol handler is retired."""
    launcher = (INSTALLER_NSI.parent / "launch-cubism-turboism.ps1").read_text(encoding="utf-8")
    common = (INSTALLER_NSI.parent / "cubism-launch-common.ps1").read_text(encoding="utf-8")
    check(
        "JV1 retired turboism:// protocol entrypoint is removed from packaging and launcher",
        not (INSTALLER_NSI.parent / "open-turboism-protocol.ps1").exists()
        and "$ProtocolUri" not in launcher,
    )
    discovery = common[
        common.index("function Find-CubismGraalJava") : common.index(
            "function Resolve-CubismGraalJava"
        )
    ]
    check(
        "JV2 Find-CubismGraalJava validates explicit Java against UNC paths and non-Java executables",
        "function Test-CubismLocalJavaExecutable" in common
        and '$leaf -ine "java.exe" -and $leaf -ine "javaw.exe"' in common
        and "if ($explicit -match '^[\\\\/]{2}') { return \"\" }" in discovery
        and "Test-CubismCompatibleGraalJava $explicit" in discovery
        and "Test-CubismLocalJavaExecutable $explicit" in discovery,
    )
