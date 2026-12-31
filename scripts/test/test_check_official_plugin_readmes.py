"""README contract: the primary README is fully gated, translations only lightly.

Two regression axes matter here:

* the documented version must equal the descriptor version, and
* a translated README is no longer rejected for translated wording, merged or
  reordered sections, or a missing changelog entry.
"""

import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
spec = importlib.util.spec_from_file_location(
    "readme_check", ROOT / "scripts/test/check_official_plugin_readmes.py"
)
CHECK = importlib.util.module_from_spec(spec)
spec.loader.exec_module(CHECK)

DESCRIPTOR = {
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


def descriptor(**overrides):
    merged = dict(DESCRIPTOR)
    merged.update(overrides)
    return merged


class ModuleFixture:
    """A throwaway plugin directory holding only the README files a case needs."""

    def __init__(self, **files):
        self._dir = tempfile.TemporaryDirectory()
        self.path = Path(self._dir.name)
        for name, text in files.items():
            (self.path / name.replace("__", ".")).write_text(text, encoding="utf-8")

    def __enter__(self):
        return self.path

    def __exit__(self, *_):
        self._dir.cleanup()


TRANSLATED = """# 演示插件

这是一份翻译过的说明，段落顺序与英文版不同，也没有逐条列出权限与能力。

## 功能概述

把演示用语本地化。

## 调整后的章节顺序

顺序故意与原版不一致。
"""

TRANSLATED_FRONT_MATTER = """---
turboismReadmeSchema: "1"
pluginId: dev.turboism.plugin.demo
version: 0.68.2
---

# 演示插件

本地化说明。
"""

TRANSLATED_JA_FRONT_MATTER = """---
turboismReadmeSchema: "1"
pluginId: dev.turboism.plugin.demo
version: 0.68.2
---

# デモプラグイン

これは日本語にローカライズされた説明です。セクションの順序は英語版と異なります。
"""

TRANSLATED_KO = """# 데모 플러그인

이 문서는 한국어로 번역된 설명이며, 섹션 순서는 영문판과 다릅니다.

## 기능 개요

데모 용어를 한국어로 현지화했습니다.

## 순서가 바뀐 섹션

의도적으로 영문판과 다른 순서를 사용합니다.
"""


class DocumentedVersionTest(unittest.TestCase):
    def test_equal_documented_version_is_accepted(self):
        self.assertEqual(CHECK.documented_version_errors("0.68.0", "0.68.0"), [])

    def test_older_documented_version_is_rejected(self):
        self.assertTrue(CHECK.documented_version_errors("0.1.0", "0.68.2"))

    def test_newer_or_malformed_documented_version_is_rejected(self):
        self.assertTrue(CHECK.documented_version_errors("0.68.1", "0.68.0"))
        self.assertTrue(CHECK.documented_version_errors("0.9.0", "0.10.0"))
        self.assertTrue(CHECK.documented_version_errors("abc", "0.68.0"))
        self.assertTrue(CHECK.documented_version_errors("0.68", "0.68.0"))

    def test_check_table_version(self):
        text_mismatch = "| Detail | Value |\n|---|---|\n| Version | `0.1.0` |\n"
        self.assertTrue(CHECK.check_table_version(text_mismatch, "0.68.2"))
        text_match = "| Detail | Value |\n|---|---|\n| Version | `0.68.2` |\n"
        self.assertEqual(CHECK.check_table_version(text_match, "0.68.2"), [])


class LocalizedReadmeTest(unittest.TestCase):
    def test_missing_translation_is_not_an_error(self):
        with ModuleFixture() as module:
            self.assertEqual(
                CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR), []
            )

    def test_reordered_or_merged_sections_are_accepted(self):
        # The old gate failed this file: translated headings were matched by rigid
        # regexes and had to appear in the English section order.
        with ModuleFixture(README_zh__md=TRANSLATED) as module:
            self.assertEqual(
                CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR), []
            )

    def test_translation_may_reuse_the_full_front_matter(self):
        with ModuleFixture(README_ja__md=TRANSLATED_JA_FRONT_MATTER) as module:
            self.assertEqual(
                CHECK.validate_localized_readme(module, "README_ja.md", DESCRIPTOR), []
            )

    def test_translation_may_omit_front_matter_entirely(self):
        with ModuleFixture(README_ko__md=TRANSLATED_KO) as module:
            self.assertEqual(
                CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR), []
            )

    def test_translation_may_not_document_a_newer_version(self):
        text = TRANSLATED_FRONT_MATTER.replace("version: 0.68.2", "version: 0.69.0")
        with ModuleFixture(README_zh__md=text) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(any("expected descriptor" in error for error in errors), errors)

    def test_translation_must_match_plugin_id_when_it_declares_one(self):
        text = TRANSLATED_FRONT_MATTER.replace(
            "dev.turboism.plugin.demo", "dev.turboism.plugin.other"
        )
        with ModuleFixture(README_zh__md=text) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(any("pluginId" in error for error in errors), errors)

    def test_translation_must_have_a_title_and_body(self):
        with ModuleFixture(README_zh__md="## 只有标题\n") as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertIn("README title is missing", errors)
        self.assertIn("translated README has no body text", errors)

    def test_translation_with_placeholder_text_is_rejected(self):
        with ModuleFixture(README_zh__md="# 演示插件\n\nTODO 翻译。\n") as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(any("placeholder text remains" in error for error in errors), errors)

    def test_unreadable_translation_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            module = Path(directory)
            (module / "README_zh.md").write_bytes(b"# \xff\xfe not utf-8\n")
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertEqual(errors, ["README_zh.md is not valid UTF-8"])

    def test_translation_table_version_must_match_descriptor(self):
        mismatched_table = TRANSLATED + "\n| 项目 | 值 |\n|---|---|\n| 版本 | `0.1.0` |\n"
        with ModuleFixture(README_zh__md=mismatched_table) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(any("expected descriptor '0.68.2'" in error for error in errors), errors)

        matching_table = TRANSLATED + "\n| 项目 | 值 |\n|---|---|\n| 版本 | `0.68.2` |\n"
        with ModuleFixture(README_zh__md=matching_table) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertEqual(errors, [])

    def test_mojibake_and_c1_controls_are_rejected(self):
        mojibake_ko = "# ì\x97\x90ì\x9d´ì\xa0\x84í\x8a¸\n\n이 문서는 한국어 설명입니다.\n"
        with ModuleFixture(README_ko__md=mojibake_ko) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertTrue(any("C1 control" in error for error in errors), errors)
        self.assertTrue(any("mojibake" in error for error in errors), errors)

    def test_korean_readme_with_japanese_kana_is_rejected(self):
        mixed_ko = (
            "# 데모 플러그인\n\n"
            "## 개요\n\n"
            "このプラグインはデバッグ用の機能を提供します。日本語の本文が混入しています。\n"
        )
        with ModuleFixture(README_ko__md=mixed_ko) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertTrue(any("Japanese Kana" in error for error in errors), errors)

    def test_japanese_and_chinese_cross_script_leakage_is_rejected(self):
        ko_in_ja = "# デモ\n\nこれは日本語ですが한국어문장이길게들어갔습니다。\n"
        with ModuleFixture(README_ja__md=ko_in_ja) as module:
            errors = CHECK.validate_localized_readme(module, "README_ja.md", DESCRIPTOR)
        self.assertTrue(any("Korean Hangul" in error for error in errors), errors)

        ja_in_zh = "# 演示插件\n\n这是中文说明，但是混入了ひらがなとカタカナ的句子。\n"
        with ModuleFixture(README_zh__md=ja_in_zh) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(any("Japanese Kana" in error for error in errors), errors)

    def test_foreign_script_inside_code_blocks_is_ignored(self):
        ko_with_code = (
            "# 데모 플러그인\n\n"
            "이 문서는 정상적인 한국어 설명이며 코드 블록 예시를 포함합니다.\n\n"
            "```text\n日本語のサンプル文字列\n```\n"
        )
        with ModuleFixture(README_ko__md=ko_with_code) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertEqual(errors, [])

    def test_severely_truncated_translation_is_rejected(self):
        primary = (
            "# Demo Plugin\n\n"
            + "\n\n".join(
                f"## Section {i}\n\n" + ("Detailed plugin documentation sentence. " * 8)
                for i in range(1, 11)
            )
            + "\n"
        )
        short_ko = "# 데모 플러그인\n\n짧은 요약만 있습니다.\n"
        with ModuleFixture(README__md=primary, README_ko__md=short_ko) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertTrue(any("appears truncated" in error for error in errors), errors)
        self.assertTrue(
            any("missing too many top-level sections" in error for error in errors), errors
        )

    def test_stale_handwritten_cubism_range_is_rejected_outside_compat_block(self):
        stale_ko = (
            TRANSLATED_KO
            + "\n## 요구 사항\n\n"
            + "- **Cubism:** 검토된 에디터 아티팩트 `5.0.00`부터 `5.3.04`까지 허용합니다.\n"
        )
        with ModuleFixture(README_ko__md=stale_ko) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertTrue(any("caps below latest reviewed" in error for error in errors), errors)

    def test_cubism_range_inside_compat_block_or_changelog_is_allowed(self):
        latest = CHECK.latest_reviewed_cubism_version()
        ok_ko = (
            TRANSLATED_KO
            + "\n## 호환성\n\n"
            + "<!-- compatibility:begin -->\n"
            + "지원 버전: 5.0.00–5.3.04.\n"
            + "<!-- compatibility:end -->\n\n"
            + f"최신 검토 버전 범위는 `5.0.00`–`{latest}`입니다.\n\n"
            + "## 변경 이력\n\n"
            + "### 0.68.1\n\n"
            + "- 5.0.00–5.3.04 지원을 기록했습니다.\n"
        )
        with ModuleFixture(README_ko__md=ok_ko) as module:
            errors = CHECK.validate_localized_readme(module, "README_ko.md", DESCRIPTOR)
        self.assertEqual(errors, [])

    def test_translation_must_match_interface_when_declared_in_front_matter(self):
        text = TRANSLATED_FRONT_MATTER.replace(
            "version: 0.68.2\n---", "version: 0.68.2\ninterface: none\n---"
        )
        with ModuleFixture(README_zh__md=text) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR)
        self.assertTrue(
            any("front matter interface='none'; expected 'panel'" in error for error in errors),
            errors,
        )

    def test_translation_rejects_missing_required_permission(self):
        desc = descriptor(
            permissions=[{"id": "turboism.file.read", "scope": "application", "reason": "Read."}]
        )
        with ModuleFixture(README_zh__md=TRANSLATED) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", desc)
        self.assertTrue(
            any("permissions missing from README: turboism.file.read" in e for e in errors),
            errors,
        )

    def test_translation_rejects_undeclared_ghost_permission(self):
        desc = descriptor(
            permissions=[
                {"id": "turboism.event.subscribe", "scope": "application", "reason": "Sub."}
            ]
        )
        ghost_zh = (
            TRANSLATED
            + "\n## 权限\n\n"
            + "| 权限 | 范围 | 请求原因 |\n|---|---|---|\n"
            + "| `turboism.event.subscribe` | `application` | 订阅事件。 |\n"
            + "| `turboism.file.write` | `application` | 幽灵权限。 |\n"
        )
        with ModuleFixture(README_zh__md=ghost_zh) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", desc)
        self.assertTrue(
            any(
                "undeclared permissions listed in README: turboism.file.write" in e for e in errors
            ),
            errors,
        )

    def test_translation_ignores_removed_permission_in_changelog(self):
        desc = descriptor(
            permissions=[
                {"id": "turboism.event.subscribe", "scope": "application", "reason": "Sub."}
            ]
        )
        with_changelog = (
            TRANSLATED
            + "\n## 自定义安全说明\n\n"
            + "- `turboism.event.subscribe`：订阅事件。\n\n"
            + "## 更新日志\n\n"
            + "### 0.68.2\n\n"
            + "- 移除了不再使用的 `turboism.file.write` 权限。\n"
        )
        with ModuleFixture(README_zh__md=with_changelog) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", desc)
        self.assertEqual(errors, [])

    def test_localized_front_matter_status_and_delivery_must_match_expected_role(self):
        dev_role = ("feature", "development", "development-only")
        bad_zh = (
            "---\n"
            'turboismReadmeSchema: "1"\n'
            "pluginId: dev.turboism.plugin.demo\n"
            "version: 0.68.2\n"
            "status: preview\n"
            "delivery: store-candidate\n"
            "---\n\n"
            "# 演示插件\n\n"
            "> **Turboism 官方插件** · **状态：开发中**\n\n"
            "本地化说明。\n"
        )
        with ModuleFixture(README_zh__md=bad_zh) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR, dev_role)
        self.assertTrue(any("front matter status='preview'" in e for e in errors), errors)
        self.assertTrue(any("front matter delivery='store-candidate'" in e for e in errors), errors)

    def test_localized_development_only_rejects_bundled_market_claims_and_preview_status(self):
        dev_role = ("feature", "development", "development-only")
        cases = (
            (
                "README_zh.md",
                (
                    "# 演示插件\n\n"
                    "> **Turboism 官方插件** · **状态：开发中**\n\n"
                    "## 自定义安装说明\n\n"
                    "此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。\n\n"
                    "## 其他信息\n\n"
                    "- **状态：** 预览。\n"
                ),
            ),
            (
                "README_ja.md",
                (
                    "# デモプラグイン\n\n"
                    "> **Turboism 公式プラグイン** · **ステータス: 開発中**\n\n"
                    "## 導入手順\n\n"
                    "この公式プラグインは Turboism に同梱され、**プラグインマーケット**からも入手できます。\n\n"
                    "## 補足事項\n\n"
                    "- **ステータス:** プレビュー。\n"
                ),
            ),
            (
                "README_ko.md",
                (
                    "# 데모 플러그인\n\n"
                    "> **공식 Turboism 플러그인** · **상태: 개발 중**\n\n"
                    "## 설치 안내\n\n"
                    "이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다.\n\n"
                    "## 참고\n\n"
                    "- **상태:** 프리뷰.\n"
                ),
            ),
        )
        for filename, content in cases:
            with self.subTest(filename=filename):
                with ModuleFixture(**{filename.replace(".", "__"): content}) as module:
                    errors = CHECK.validate_localized_readme(module, filename, DESCRIPTOR, dev_role)
                self.assertTrue(any("body status line" in e for e in errors), errors)
                self.assertTrue(
                    any("localized body claims" in e for e in errors),
                    errors,
                )

    def test_localized_development_only_accepts_negated_disclaimers_and_custom_headings(self):
        dev_role = ("feature", "development", "development-only")
        cases = (
            (
                "README_zh.md",
                (
                    "# 演示插件\n\n"
                    "> **Turboism 官方插件** · **状态：开发中**\n\n"
                    "## 自定义部署章节\n\n"
                    "本插件当前未随标准 Turboism 发布包分发，也尚未上架官方插件市场。\n\n"
                    "## 当前说明\n\n"
                    "- **状态：** 开发中。\n"
                ),
            ),
            (
                "README_ja.md",
                (
                    "# デモプラグイン\n\n"
                    "> **Turboism 公式プラグイン** · **ステータス: 開発中**\n\n"
                    "## カスタム導入手順\n\n"
                    "標準の Turboism リリースパッケージには同梱されていません。公式プラグインマーケットでも配布されていません。\n\n"
                    "## 補足\n\n"
                    "- **ステータス:** 開発中。\n"
                ),
            ),
            (
                "README_ko.md",
                (
                    "# 데모 플러그인\n\n"
                    "> **공식 Turboism 플러그인** · **상태: 개발 중**\n\n"
                    "## 사용자 지정 설치\n\n"
                    "현재 표준 Turboism 릴리스 패키지에 포함되어 있지 않습니다. 공식 플러그인 마켓에서도 배포되지 않습니다.\n\n"
                    "## 상태 안내\n\n"
                    "- **상태:** 개발 중.\n"
                ),
            ),
        )
        for filename, content in cases:
            with self.subTest(filename=filename):
                with ModuleFixture(**{filename.replace(".", "__"): content}) as module:
                    errors = CHECK.validate_localized_readme(module, filename, DESCRIPTOR, dev_role)
                self.assertEqual(errors, [])

    def test_localized_store_candidate_rejects_conflicting_header_and_body_status(self):
        store_role = ("feature", "preview", "store-candidate")
        bad_zh = (
            "---\n"
            'turboismReadmeSchema: "1"\n'
            "pluginId: dev.turboism.plugin.demo\n"
            "version: 0.68.2\n"
            "status: preview\n"
            "delivery: store-candidate\n"
            "---\n\n"
            "# 演示插件\n\n"
            "> **Turboism 官方插件** · **状态：开发中**\n\n"
            "## 状态与限制\n\n"
            "- **状态：** 开发中。\n"
        )
        with ModuleFixture(README_zh__md=bad_zh) as module:
            errors = CHECK.validate_localized_readme(module, "README_zh.md", DESCRIPTOR, store_role)
        self.assertTrue(any("header status badge" in e for e in errors), errors)
        self.assertTrue(any("body status line" in e for e in errors), errors)


class PrimaryReadmeTest(unittest.TestCase):
    def test_missing_primary_readme_is_an_error(self):
        expected_role = ("feature", "preview", "store-candidate")
        with ModuleFixture() as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertEqual(errors, ["README.md is missing"])

    def test_primary_readme_still_requires_front_matter(self):
        expected_role = ("feature", "preview", "store-candidate")
        with ModuleFixture(README__md="# Demo Plugin\n\nNo front matter here.\n") as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertEqual(errors, ["README must start with YAML-style front matter"])

    def test_primary_headings_cover_the_english_contract_only(self):
        # Section-order enforcement is a primary-README rule; translations are not
        # part of the tuple any more, which is the whole point of the relaxation.
        self.assertEqual(len(CHECK.PRIMARY_HEADINGS), 11)
        self.assertTrue(all(heading.isascii() for heading in CHECK.PRIMARY_HEADINGS))
        self.assertNotIn("README.md", CHECK.LOCALIZED_READMES)

    def _primary_readme(
        self,
        *,
        kind: str = "feature",
        status: str = "development",
        delivery: str = "development-only",
        badge: str = "> **Official Turboism plugin** · **Status: Development**",
        install: str = (
            "This is a **development-only** source-repository plugin. It is not currently "
            "distributed in standard Turboism release packages or the official Plugin Marketplace. "
            "Enable **Demo Plugin** in **Turboism -> Plugin Management**."
        ),
        limitations: str = (
            "This is a **development-only** source module and is not currently distributed in "
            "standard Turboism release packages or the official Plugin Marketplace."
        ),
    ) -> str:
        return f"""---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.demo
version: 0.68.2
kind: {kind}
status: {status}
delivery: {delivery}
category: editing
tags: alpha, beta
turboismApi: "0.68"
requiresCubism: true
interface: panel
---

# Demo Plugin

{badge}

| Detail | Value |
|---|---|
| Version | `0.68.2` |

## What it does

Demonstrates primary README validation.

## Requirements and compatibility

Requires Turboism 0.68.

## Install and enable

{install}

## How to use

Open the panel.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

The manifest declares no permissions.

## Privacy and data

No telemetry is collected.

## Status and limitations

{limitations}

## Troubleshooting

Check logs.

## Changelog

### 0.68.2

- Initial release.

## Support and license

Project License.
"""

    def test_development_only_primary_readme_accepts_development_copy_and_disclaimers(self):
        expected_role = ("feature", "development", "development-only")
        with ModuleFixture(README__md=self._primary_readme()) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertEqual(errors, [])

    def test_development_only_primary_readme_rejects_preview_and_builtin_badges(self):
        expected_role = ("feature", "development", "development-only")
        for bad_badge in (
            "> **Official Turboism plugin** · **Status: Preview**",
            "> **Official Turboism plugin** · **Status: Built-in**",
        ):
            with self.subTest(bad_badge=bad_badge):
                with ModuleFixture(README__md=self._primary_readme(badge=bad_badge)) as module:
                    errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
                self.assertTrue(
                    any("header status badge" in error for error in errors),
                    errors,
                )

    def test_development_only_primary_readme_rejects_bundled_or_marketplace_claims(self):
        expected_role = ("feature", "development", "development-only")
        bad_install = (
            "Demo Plugin ships bundled in standard Turboism release packages and is also "
            "available from the official Plugin Marketplace. Enable it in Plugin Management "
            "(or select it in the installer)."
        )
        with ModuleFixture(README__md=self._primary_readme(install=bad_install)) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertTrue(any("## Install and enable" in error for error in errors), errors)

        bad_limitations = (
            "This plugin ships in preview as both a bundled release plugin and an official "
            "Plugin Marketplace entry."
        )
        with ModuleFixture(README__md=self._primary_readme(limitations=bad_limitations)) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertTrue(any("## Status and limitations" in error for error in errors), errors)

    def test_development_only_primary_readme_rejects_variant_bundled_and_market_wording(self):
        expected_role = ("feature", "development", "development-only")
        for bad_install in (
            "This official plugin is bundled with Turboism and is available through **Plugin Market**.",
            "- Included in the Turboism installer bundle and available in the Turboism Plugin Directory.",
            "This plugin is available via Plugin Market and listed on the Plugin Directory.",
        ):
            with self.subTest(bad_install=bad_install):
                with ModuleFixture(README__md=self._primary_readme(install=bad_install)) as module:
                    errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
                self.assertTrue(any("## Install and enable" in error for error in errors), errors)

        negated_install = (
            "This is a **development-only** plugin. It is not bundled with Turboism, "
            "not included in the Turboism installer bundle, and not available through "
            "Plugin Market or the Turboism Plugin Directory."
        )
        with ModuleFixture(README__md=self._primary_readme(install=negated_install)) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role)
        self.assertEqual(errors, [])

    def test_primary_readme_rejects_conflicting_body_status_line(self):
        dev_role = ("feature", "development", "development-only")
        bad_dev = self._primary_readme(limitations="- **Status:** Preview.\n- Development notes.")
        with ModuleFixture(README__md=bad_dev) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, dev_role)
        self.assertTrue(any("body status line" in error for error in errors), errors)

        store_role = ("feature", "preview", "store-candidate")
        bad_store = self._primary_readme(
            kind="feature",
            status="preview",
            delivery="store-candidate",
            badge="> **Official Turboism plugin** · **Status: Preview**",
            limitations="- **Status:** Development.\n- Requires an active Cubism model.",
        )
        with ModuleFixture(README__md=bad_store) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, store_role)
        self.assertTrue(any("body status line" in error for error in errors), errors)

        ok_store = self._primary_readme(
            kind="feature",
            status="preview",
            delivery="store-candidate",
            badge="> **Official Turboism plugin** · **Status: Preview**",
            limitations="- **Status:** Preview.\n- Requires an active Cubism model.",
        )
        with ModuleFixture(README__md=ok_store) as module:
            self.assertEqual(CHECK.validate_primary_readme(module, DESCRIPTOR, store_role), [])

    def test_store_candidate_and_bundled_badges_must_match_front_matter_status(self):
        store_role = ("feature", "preview", "store-candidate")
        ok_store = self._primary_readme(
            kind="feature",
            status="preview",
            delivery="store-candidate",
            badge="> **Official Turboism plugin** · **Status: Preview**",
        )
        with ModuleFixture(README__md=ok_store) as module:
            self.assertEqual(CHECK.validate_primary_readme(module, DESCRIPTOR, store_role), [])

        bad_store = self._primary_readme(
            kind="feature",
            status="preview",
            delivery="store-candidate",
            badge="> **Official Turboism plugin** · **Status: Development**",
        )
        with ModuleFixture(README__md=bad_store) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, store_role)
        self.assertTrue(any("conflicts with front matter" in error for error in errors), errors)

        bundled_role = ("core", "built-in", "bundled")
        ok_bundled = self._primary_readme(
            kind="core",
            status="built-in",
            delivery="bundled",
            badge="> **Official Turboism plugin** · **Status: Built-in**",
        )
        with ModuleFixture(README__md=ok_bundled) as module:
            self.assertEqual(CHECK.validate_primary_readme(module, DESCRIPTOR, bundled_role), [])

        bad_bundled = self._primary_readme(
            kind="core",
            status="built-in",
            delivery="bundled",
            badge="> **Official Turboism plugin** · **Status: Preview**",
        )
        with ModuleFixture(README__md=bad_bundled) as module:
            errors = CHECK.validate_primary_readme(module, DESCRIPTOR, bundled_role)
        self.assertTrue(any("conflicts with front matter" in error for error in errors), errors)

    def test_primary_readme_rejects_missing_and_ghost_permissions(self):
        expected_role = ("feature", "development", "development-only")
        desc = descriptor(
            permissions=[
                {"id": "turboism.event.subscribe", "scope": "application", "reason": "Sub."}
            ]
        )
        missing_readme = self._primary_readme()
        with ModuleFixture(README__md=missing_readme) as module:
            errors = CHECK.validate_primary_readme(module, desc, expected_role)
        self.assertTrue(
            any("permissions missing from README: turboism.event.subscribe" in e for e in errors),
            errors,
        )

        ghost_readme = self._primary_readme().replace(
            "The manifest declares no permissions.",
            "| Permission | Scope | Why |\n|---|---|---|\n"
            "| `turboism.event.subscribe` | `application` | Sub. |\n"
            "| `turboism.file.read` | `application` | Ghost. |",
        )
        with ModuleFixture(README__md=ghost_readme) as module:
            errors = CHECK.validate_primary_readme(module, desc, expected_role)
        self.assertTrue(
            any("undeclared permissions listed in README: turboism.file.read" in e for e in errors),
            errors,
        )

        changelog_readme = (
            self._primary_readme()
            .replace(
                "The manifest declares no permissions.",
                "| Permission | Scope | Why |\n|---|---|---|\n"
                "| `turboism.event.subscribe` | `application` | Sub. |",
            )
            .replace(
                "- Initial release.",
                "- Removed unused `turboism.file.read` permission.",
            )
        )
        with ModuleFixture(README__md=changelog_readme) as module:
            errors = CHECK.validate_primary_readme(module, desc, expected_role)
        self.assertEqual(errors, [])


class SemanticConsistencyTests(unittest.TestCase):
    WRITE_DESCRIPTOR = descriptor(
        permissions=[
            {
                "id": "turboism.cubism.model.write",
                "scope": "application",
                "reason": "Write model updates.",
            },
            {
                "id": "turboism.event.subscribe",
                "scope": "application",
                "reason": "Subscribe to lifecycle events.",
            },
        ]
    )
    EVENT_DESCRIPTOR = descriptor(
        permissions=[
            {
                "id": "turboism.event.subscribe",
                "scope": "application",
                "reason": "Subscribe to lifecycle events.",
            }
        ]
    )

    def _primary_readme(
        self,
        *,
        what_it_does: str = "Updates on lifecycle events without background polling.",
        limitations: str = "- **Status:** Development.\n- Development-only source module.",
        troubleshooting: str = "| Symptom | What to check |\n|---|---|\n| No data | Check logs. |",
        changelog_entry: str = "- Initial release.",
        permissions_body: str = (
            "| Permission | Scope | Why |\n|---|---|---|\n"
            "| `turboism.cubism.model.write` | `application` | Write model updates. |\n"
            "| `turboism.event.subscribe` | `application` | Subscribe to lifecycle events. |"
        ),
    ) -> str:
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

{what_it_does}

## Requirements and compatibility

Requires Turboism 0.68.

## Install and enable

This is a **development-only** source-repository plugin. It is not currently distributed in standard Turboism release packages or the official Plugin Marketplace.

## How to use

Open the panel.

## Capabilities

No capabilities are declared in the plugin manifest.

## Permissions

{permissions_body}

## Privacy and data

No telemetry is collected.

## Status and limitations

{limitations}

## Troubleshooting

{troubleshooting}

## Changelog

### 0.68.2

{changelog_entry}

## Support and license

Project License.
"""

    def test_write_permission_rejects_whole_plugin_readonly_claim_in_all_four_locales(self):
        expected_role = ("feature", "development", "development-only")
        bad_en = self._primary_readme(
            limitations="- **Status:** Development.\n- This plugin is read-only."
        )
        with ModuleFixture(README__md=bad_en) as module:
            errors = CHECK.validate_primary_readme(module, self.WRITE_DESCRIPTOR, expected_role)
        self.assertTrue(any("whole-plugin read-only claim" in error for error in errors), errors)

        localized_cases = (
            (
                "README_zh.md",
                "# 演示插件\n\n## 权限\n\n| 权限 | 说明 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 写入。 |\n"
                "| `turboism.event.subscribe` | 订阅。 |\n\n## 状态与限制\n\n- 本插件为只读。\n",
            ),
            (
                "README_ja.md",
                "# デモプラグイン\n\n## 権限\n\n| 権限 | 説明 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 書き込み。 |\n"
                "| `turboism.event.subscribe` | 購読。 |\n\n## 状態と制限\n\n- このプラグインは読み取り専用です。\n",
            ),
            (
                "README_ko.md",
                "# 데모 플러그인\n\n## 권한\n\n| 권한 | 설명 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 쓰기. |\n"
                "| `turboism.event.subscribe` | 구독. |\n\n## 상태 및 제한 사항\n\n- 이 플러그인은 읽기 전용입니다.\n",
            ),
        )
        for filename, content in localized_cases:
            with self.subTest(filename=filename):
                key = filename.replace(".", "__")
                with ModuleFixture(**{key: content}) as module:
                    errors = CHECK.validate_localized_readme(
                        module, filename, self.WRITE_DESCRIPTOR
                    )
                self.assertTrue(
                    any("whole-plugin read-only claim" in error for error in errors),
                    errors,
                )

    def test_write_permission_allows_partial_readonly_fallback_and_subfeature_descriptions(self):
        expected_role = ("feature", "development", "development-only")
        ok_en = self._primary_readme(
            what_it_does=(
                "- Degrades gracefully to read-only inspection when write permissions are unavailable.\n"
                "- Provides a read-only preview and keeps HTTP as a read-only fallback.\n"
                "- This plugin is not read-only."
            ),
            changelog_entry="- Previously this plugin was read-only.",
        )
        with ModuleFixture(README__md=ok_en) as module:
            self.assertEqual(
                CHECK.validate_primary_readme(module, self.WRITE_DESCRIPTOR, expected_role), []
            )

        localized_cases = (
            (
                "README_zh.md",
                "# 演示插件\n\n## 功能概述\n\n- 权限不可用时优雅降级为只读检查模式。\n"
                "- HTTP 端点作为只读回退，并提供只读预览。\n- 本插件并非只读。\n\n"
                "## 权限\n\n| 权限 | 说明 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 写入。 |\n"
                "| `turboism.event.subscribe` | 订阅。 |\n\n"
                "## 更新日志\n\n### 0.68.2\n\n- 旧版本中本插件为只读。\n",
            ),
            (
                "README_ja.md",
                "# デモプラグイン\n\n## 機能概要\n\n- 書き込み権限が利用できない場合は読み取り専用モードへフォールバックします。\n"
                "- 読み取り専用プレビューを提供します。このプラグインは読み取り専用ではありません。\n\n"
                "## 権限\n\n| 権限 | 説明 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 書き込み。 |\n"
                "| `turboism.event.subscribe` | 購読。 |\n\n"
                "## 変更履歴\n\n### 0.68.2\n\n- 以前のバージョンではこのプラグインは読み取り専用です。\n",
            ),
            (
                "README_ko.md",
                "# 데모 플러그인\n\n## 주요 기능\n\n- 쓰기 권한을 사용할 수 없는 경우 읽기 전용 검사 모드로 전환됩니다.\n"
                "- 읽기 전용 미리보기와 HTTP 읽기 전용 폴백을 제공합니다. 이 플러그인은 읽기 전용이 아닙니다.\n\n"
                "## 권한\n\n| 권한 | 설명 |\n|---|---|\n"
                "| `turboism.cubism.model.write` | 쓰기. |\n"
                "| `turboism.event.subscribe` | 구독. |\n\n"
                "## 변경 이력\n\n### 0.68.2\n\n- 이전 버전에서는 이 플러그인은 읽기 전용입니다.\n",
            ),
        )
        for filename, content in localized_cases:
            with self.subTest(filename=filename):
                key = filename.replace(".", "__")
                with ModuleFixture(**{key: content}) as module:
                    self.assertEqual(
                        CHECK.validate_localized_readme(module, filename, self.WRITE_DESCRIPTOR), []
                    )

        readonly_only_desc = descriptor(
            permissions=[
                {
                    "id": "turboism.cubism.model.read",
                    "scope": "application",
                    "reason": "Read model.",
                }
            ]
        )
        readonly_en = self._primary_readme(
            limitations="- **Status:** Development.\n- This plugin is read-only.",
            permissions_body="| Permission | Scope | Why |\n|---|---|---|\n| `turboism.cubism.model.read` | `application` | Read model. |",
        )
        with ModuleFixture(README__md=readonly_en) as module:
            self.assertEqual(
                CHECK.validate_primary_readme(module, readonly_only_desc, expected_role), []
            )

    def test_event_driven_readme_rejects_affirmative_polling_and_scheduler_claims_in_four_locales(
        self,
    ):
        expected_role = ("feature", "development", "development-only")
        en_cases = (
            ("what_it_does", "- Totals refresh once per second while the panel is on screen."),
            ("what_it_does", "- Time is sampled once per second."),
            (
                "troubleshooting",
                "| Symptom | What to check |\n|---|---|\n"
                "| Counts remain zero | Confirm a model is active, then wait for the next one-second refresh. |",
            ),
            (
                "troubleshooting",
                "| Symptom | What to check |\n|---|---|\n"
                "| Pane does not refresh | Check scheduler availability; without it, only the initial snapshot appears. |",
            ),
        )
        for field, value in en_cases:
            with self.subTest(field=field, value=value):
                readme = self._primary_readme(
                    **{field: value},
                    permissions_body="| Permission | Scope | Why |\n|---|---|---|\n| `turboism.event.subscribe` | `application` | Subscribe to lifecycle events. |",
                )
                with ModuleFixture(README__md=readme) as module:
                    errors = CHECK.validate_primary_readme(
                        module, self.EVENT_DESCRIPTOR, expected_role
                    )
                self.assertTrue(any("banned polling claim" in error for error in errors), errors)

        localized_cases = (
            (
                "README_zh.md",
                "# 演示插件\n\n## 功能概述\n\n- 面板可见时每秒刷新一次。\n\n"
                "## 权限\n\n| 权限 | 说明 |\n|---|---|\n| `turboism.event.subscribe` | 订阅。 |\n",
            ),
            (
                "README_zh.md",
                "# 演示插件\n\n## 本地数据\n\n在内存中保存可选轮询任务。\n\n"
                "## 故障排查\n\n| 现象 | 检查项 |\n|---|---|\n| 面板不刷新 | 检查任务调度器；无调度器时不刷新。 |\n\n"
                "## 权限\n\n| 权限 | 说明 |\n|---|---|\n| `turboism.event.subscribe` | 订阅。 |\n",
            ),
            (
                "README_ja.md",
                "# デモプラグイン\n\n## 機能概要\n\n- 1 秒間隔でサンプリングするため誤差が生じます。\n\n"
                "## 権限\n\n| 権限 | 説明 |\n|---|---|\n| `turboism.event.subscribe` | 購読。 |\n",
            ),
            (
                "README_ja.md",
                "# デモプラグイン\n\n## ローカルデータ\n\n任意のポーリングタスクを保持します。\n\n"
                "## トラブルシューティング\n\n| 症状 | 確認事項 |\n|---|---|\n| 更新されない | タスクスケジューラを確認してください。 |\n\n"
                "## 権限\n\n| 権限 | 説明 |\n|---|---|\n| `turboism.event.subscribe` | 購読。 |\n",
            ),
            (
                "README_ko.md",
                "# 데모 플러그인\n\n## 주요 기능\n\n- 매초 갱신되며 1초 간격으로 샘플링하므로 오차가 생깁니다.\n\n"
                "## 문제 해결\n\n| 증상 | 확인 사항 |\n|---|---|\n| 새로 고쳐지지 않음 | 스케줄러 가용성을 확인하십시오. |\n\n"
                "## 권한\n\n| 권한 | 설명 |\n|---|---|\n| `turboism.event.subscribe` | 구독. |\n",
            ),
        )
        for filename, content in localized_cases:
            with self.subTest(filename=filename, content=content[:40]):
                key = filename.replace(".", "__")
                with ModuleFixture(**{key: content}) as module:
                    errors = CHECK.validate_localized_readme(
                        module, filename, self.EVENT_DESCRIPTOR
                    )
                self.assertTrue(any("banned polling claim" in error for error in errors), errors)

    def test_negated_no_polling_and_changelog_history_are_allowed(self):
        expected_role = ("feature", "development", "development-only")
        ok_en = self._primary_readme(
            what_it_does=(
                "- Refreshes via lifecycle events without background polling and zero polling timers.\n"
                "```text\nTotals refresh once per second.\n```"
            ),
            changelog_entry="- Replaced 1 Hz polling task that refreshed once per second with events.",
            permissions_body="| Permission | Scope | Why |\n|---|---|---|\n| `turboism.event.subscribe` | `application` | Subscribe to lifecycle events. |",
        )
        with ModuleFixture(README__md=ok_en) as module:
            self.assertEqual(
                CHECK.validate_primary_readme(module, self.EVENT_DESCRIPTOR, expected_role), []
            )

        localized_cases = (
            (
                "README_zh.md",
                "# 演示插件\n\n## 功能概述\n\n- 订阅生命周期事件，无需轮询、无轮询且不使用轮询定时器，不用轮询即可同步。\n\n"
                "## 权限\n\n| 权限 | 说明 |\n|---|---|\n| `turboism.event.subscribe` | 订阅。 |\n\n"
                "## 更新日志\n\n### 0.68.2\n\n- 移除 1 Hz 定时轮询任务与每秒刷新逻辑。\n",
            ),
            (
                "README_ja.md",
                "# デモプラグイン\n\n## 機能概要\n\n- ライフサイクルイベントを購読し、ポーリングなしで同期します。ポーリングタイマーを使用せず動作します。\n\n"
                "## 権限\n\n| 権限 | 説明 |\n|---|---|\n| `turboism.event.subscribe` | 購読。 |\n\n"
                "## 変更履歴\n\n### 0.68.2\n\n- 1 秒ごとの更新と任意のポーリングタスクを廃止しました。\n",
            ),
            (
                "README_ko.md",
                "# 데모 플러그인\n\n## 주요 기능\n\n- 수명 주기 이벤트를 구독하여 폴링 없이 동기화하며 폴링 타이머 없이 동작합니다.\n\n"
                "## 권한\n\n| 권한 | 설명 |\n|---|---|\n| `turboism.event.subscribe` | 구독. |\n\n"
                "## 변경 이력\n\n### 0.68.2\n\n- 1초마다 새로 고침과 1 Hz 폴링 작업을 제거했습니다.\n",
            ),
        )
        for filename, content in localized_cases:
            with self.subTest(filename=filename):
                key = filename.replace(".", "__")
                with ModuleFixture(**{key: content}) as module:
                    self.assertEqual(
                        CHECK.validate_localized_readme(module, filename, self.EVENT_DESCRIPTOR), []
                    )

        # Non-event-driven samplers (e.g. perf-stats without turboism.event.subscribe) remain allowed.
        sampler_en = self._primary_readme(
            what_it_does="- Samples a shared runtime statistics source once per second.",
            permissions_body="The manifest declares no permissions.",
        )
        with ModuleFixture(README__md=sampler_en) as module:
            self.assertEqual(CHECK.validate_primary_readme(module, DESCRIPTOR, expected_role), [])


if __name__ == "__main__":
    unittest.main()
