"""Market 4-locale and public-entrypoint unit tests for check_official_plugin_readmes.py."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

import check_official_plugin_readmes as CHECK

_DESCRIPTOR: dict[str, object] = {
    "id": "dev.turboism.plugin.demo",
    "name": "Demo Plugin",
    "version": "0.68.2",
    "category": "editing",
    "tags": ["alpha", "beta"],
    "turboismApi": "0.68",
    "environment": {"requiresCubism": True, "ui": "panel"},
    "permissions": [],
    "capabilities": [],
}

_TRANSLATED_ZH = """# 演示插件

这是一份翻译过的说明，段落顺序与英文版不同。

## 功能概述

把演示用语本地化。

## 更新日志

### 0.68.2

- 初始版本。

## 调整后的章节顺序

顺序故意与原版不一致。
"""

_TRANSLATED_JA_FRONT_MATTER = """---
turboismReadmeSchema: "1"
pluginId: dev.turboism.plugin.demo
version: 0.68.2
---

# デモプラグイン

これは日本語にローカライズされた説明です。セクションの順序は英語版と異なります。

## 変更履歴

### 0.68.2

- 初回リリース。
"""

_TRANSLATED_KO = """# 데모 플러그인

이 문서는 한국어로 번역된 설명이며, 섹션 순서는 영문판과 다릅니다.

## 기능 개요

데모 용어를 한국어로 현지화했습니다.

## 변경 이력

### 0.68.2

- 최초 릴리스.

## 순서가 바뀐 섹션

의도적으로 영문판과 다른 순서를 사용합니다.
"""


class _ModuleFixture:
    """A throwaway plugin directory holding only the README files a case needs."""

    def __init__(self, **files: str) -> None:
        self._dir = tempfile.TemporaryDirectory()
        self.path = Path(self._dir.name)
        for name, text in files.items():
            (self.path / name.replace("__", ".")).write_text(text, encoding="utf-8")

    def __enter__(self) -> Path:
        return self.path

    def __exit__(self, *_: object) -> None:
        self._dir.cleanup()


def _primary_readme(usage_text: str) -> str:
    return f"""---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.demo
version: 0.68.2
kind: feature
status: development
delivery: development-only
category: editing
tags: alpha, beta
turboismApi: "0.68"
requiresCubism: true
interface: panel
---

# Demo Plugin

> **Official Turboism plugin** · **Status: Development**

| Detail | Value |
|---|---|
| Version | `0.68.2` |

## What it does

Demonstrates primary README validation.

## Requirements and compatibility

Requires Turboism 0.68.

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace. Enable **Demo Plugin** in **Turboism -> Plugin Management**.

## How to use

{usage_text}

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

The manifest declares no permissions.

## Privacy and data

No telemetry is collected.

## Status and limitations

This is a **development-only** source module and is not currently distributed in standard Turboism release packages or the official Plugin Marketplace.

## Troubleshooting

Check logs.

## Changelog

### 0.68.2

- Initial release.

## Support and license

Project License.
"""


class MarketLocalizedRequirementTest(unittest.TestCase):
    def test_store_candidate_missing_localized_readmes_is_rejected(self) -> None:
        store_role = ("feature", "preview", "store-candidate")
        with _ModuleFixture() as module:
            for filename in CHECK.LOCALIZED_READMES:
                with self.subTest(filename=filename):
                    errors = CHECK.validate_localized_readme(
                        module, filename, _DESCRIPTOR, store_role
                    )
                    self.assertTrue(
                        any(
                            "is missing (required for store-candidate market plugins)" in e
                            for e in errors
                        ),
                        errors,
                    )

    def test_development_only_missing_localized_readmes_is_accepted(self) -> None:
        dev_role = ("feature", "development", "development-only")
        with _ModuleFixture() as module:
            for filename in CHECK.LOCALIZED_READMES:
                with self.subTest(filename=filename):
                    errors = CHECK.validate_localized_readme(
                        module, filename, _DESCRIPTOR, dev_role
                    )
                    self.assertEqual(errors, [])

    def test_store_candidate_with_all_localized_readmes_is_accepted(self) -> None:
        store_role = ("feature", "preview", "store-candidate")
        with _ModuleFixture(
            README_zh__md=_TRANSLATED_ZH,
            README_ja__md=_TRANSLATED_JA_FRONT_MATTER,
            README_ko__md=_TRANSLATED_KO,
        ) as module:
            for filename in CHECK.LOCALIZED_READMES:
                with self.subTest(filename=filename):
                    errors = CHECK.validate_localized_readme(
                        module, filename, _DESCRIPTOR, store_role
                    )
                    self.assertEqual(errors, [])


class PublicEntrypointConsistencyTest(unittest.TestCase):
    def _write_java(self, module: Path, rel_path: str, source: str) -> None:
        target = module / "src/main/java" / rel_path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source, encoding="utf-8")

    def test_undocumented_public_action_id_is_rejected(self) -> None:
        dev_role = ("feature", "development", "development-only")
        with _ModuleFixture(README__md=_primary_readme("Open the panel.")) as module:
            self._write_java(
                module,
                "dev/turboism/plugin/demo/DemoPlugin.java",
                """
                import dev.turboism.sdk.action.ActionRegistry;
                public final class DemoPlugin {
                    public static final String OPEN_EFFECT_BAKE_ACTION_ID =
                            "dev.turboism.plugin.demo.open-effect-bake";
                    void enable(ActionRegistry actions) {
                        actions.register(OPEN_EFFECT_BAKE_ACTION_ID, null);
                    }
                }
                """,
            )
            errors = CHECK.validate_primary_readme(module, _DESCRIPTOR, dev_role)
        self.assertTrue(
            any("dev.turboism.plugin.demo.open-effect-bake" in e for e in errors),
            errors,
        )

    def test_documented_public_action_id_is_accepted(self) -> None:
        dev_role = ("feature", "development", "development-only")
        usage = "Run `dev.turboism.plugin.demo.open-effect-bake` from Command Palette."
        with _ModuleFixture(README__md=_primary_readme(usage)) as module:
            self._write_java(
                module,
                "dev/turboism/plugin/demo/DemoPlugin.java",
                """
                import dev.turboism.sdk.action.ActionRegistry;
                public final class DemoPlugin {
                    public static final String OPEN_EFFECT_BAKE_ACTION_ID =
                            "dev.turboism.plugin.demo.open-effect-bake";
                    void enable(ActionRegistry actions) {
                        actions.register(OPEN_EFFECT_BAKE_ACTION_ID, null);
                    }
                }
                """,
            )
            errors = CHECK.validate_primary_readme(module, _DESCRIPTOR, dev_role)
        self.assertEqual(errors, [])

    def test_undocumented_workbench_tab_is_rejected_and_documented_passes(self) -> None:
        dev_role = ("feature", "development", "development-only")
        tab_java = """
            import javax.swing.JTabbedPane;
            public final class DemoWorkbenchDialog {
                public static final int TAB_EFFECT_BAKE = 0;
                public static final int TAB_PARAMETER_BOOKMARKS = 1;
                private final JTabbedPane tabs = new JTabbedPane();
            }
        """
        with _ModuleFixture(README__md=_primary_readme("Open the panel.")) as module:
            self._write_java(module, "dev/turboism/plugin/demo/DemoWorkbenchDialog.java", tab_java)
            errors = CHECK.validate_primary_readme(module, _DESCRIPTOR, dev_role)
        self.assertTrue(any("TAB_EFFECT_BAKE" in e for e in errors), errors)
        self.assertTrue(any("TAB_PARAMETER_BOOKMARKS" in e for e in errors), errors)

        usage = "Switch between the Effect Bake and Parameter Bookmarks tabs."
        with _ModuleFixture(README__md=_primary_readme(usage)) as module:
            self._write_java(module, "dev/turboism/plugin/demo/DemoWorkbenchDialog.java", tab_java)
            errors = CHECK.validate_primary_readme(module, _DESCRIPTOR, dev_role)
        self.assertEqual(errors, [])

    def test_excluded_internal_actions_and_non_tabbed_constants_do_not_false_positive(self) -> None:
        dev_role = ("feature", "development", "development-only")
        with _ModuleFixture(README__md=_primary_readme("Open the panel.")) as module:
            self._write_java(
                module,
                "dev/turboism/plugin/demo/DemoPlugin.java",
                """
                import dev.turboism.sdk.action.ActionRegistry;
                public final class DemoPlugin {
                    public static final String INTERNAL_MENU = "demo.internal-menu"; // readme-check: internal-action
                    public static final String CENTRAL_EXCLUDED = "demo.central-internal";
                    void enable(ActionRegistry actions) {
                        actions.register(INTERNAL_MENU, null);
                        actions.register(CENTRAL_EXCLUDED, null);
                    }
                }
                """,
            )
            self._write_java(
                module,
                "dev/turboism/plugin/demo/MotionConstants.java",
                """
                public final class MotionConstants {
                    public static final int TAB_PILL_MS = 260;
                }
                """,
            )
            errors = CHECK.check_public_entrypoint_consistency(
                module,
                _primary_readme("Open the panel."),
                excluded_actions={module.name: frozenset({"demo.central-internal"})},
            )
            self.assertEqual(errors, [])
            # Without the centralized exclusion, CENTRAL_EXCLUDED is flagged while INTERNAL_MENU is still excluded.
            unexcluded_errors = CHECK.validate_primary_readme(module, _DESCRIPTOR, dev_role)
        self.assertTrue(
            any("demo.central-internal" in e for e in unexcluded_errors), unexcluded_errors
        )
        self.assertFalse(
            any("demo.internal-menu" in e for e in unexcluded_errors), unexcluded_errors
        )
        self.assertFalse(any("TAB_PILL_MS" in e for e in unexcluded_errors), unexcluded_errors)
