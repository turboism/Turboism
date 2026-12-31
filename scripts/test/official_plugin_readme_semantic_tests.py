"""Semantic consistency unit tests for check_official_plugin_readmes.py."""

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


def _descriptor(**overrides: object) -> dict[str, object]:
    merged = dict(_DESCRIPTOR)
    merged.update(overrides)
    return merged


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


class SemanticConsistencyTests(unittest.TestCase):
    WRITE_DESCRIPTOR = _descriptor(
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
    EVENT_DESCRIPTOR = _descriptor(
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
        with _ModuleFixture(README__md=bad_en) as module:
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
                with _ModuleFixture(**{key: content}) as module:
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
        with _ModuleFixture(README__md=ok_en) as module:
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
                with _ModuleFixture(**{key: content}) as module:
                    self.assertEqual(
                        CHECK.validate_localized_readme(module, filename, self.WRITE_DESCRIPTOR), []
                    )

        readonly_only_desc = _descriptor(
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
        with _ModuleFixture(README__md=readonly_en) as module:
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
                with _ModuleFixture(README__md=readme) as module:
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
                with _ModuleFixture(**{key: content}) as module:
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
        with _ModuleFixture(README__md=ok_en) as module:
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
                with _ModuleFixture(**{key: content}) as module:
                    self.assertEqual(
                        CHECK.validate_localized_readme(module, filename, self.EVENT_DESCRIPTOR), []
                    )

        # Non-event-driven samplers (e.g. perf-stats without turboism.event.subscribe) remain allowed.
        sampler_en = self._primary_readme(
            what_it_does="- Samples a shared runtime statistics source once per second.",
            permissions_body="The manifest declares no permissions.",
        )
        with _ModuleFixture(README__md=sampler_en) as module:
            self.assertEqual(CHECK.validate_primary_readme(module, _DESCRIPTOR, expected_role), [])
