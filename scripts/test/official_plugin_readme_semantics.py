"""Semantic consistency checks for official plugin READMEs.

Enforces two cross-locale guardrails:
1. Plugins declaring any ``.write`` permission in ``plugin.json`` cannot make
   whole-plugin read-only claims in active README prose.
2. Event-driven plugins (``turboism.event.subscribe`` or ``*.observe``) cannot
   make affirmative 1 Hz polling, optional polling task, or task-scheduler
   troubleshooting claims in active README prose.
"""

from __future__ import annotations

import re
from collections.abc import Callable

CLAUSE_SPLIT_RE = re.compile(r"(?<=[.!?])\s+|(?<=[。！？；])\s*|(?<=;)\s*|\||\n+")
READONLY_DEGRADATION_CONTEXT_RE = re.compile(
    r"(?:"
    r"\b(?:fallback|degrad\w*|downgrad\w*|unavailable)\b"
    r"|回退|降级|降級|不可用时|不可用時"
    r"|フォールバック|利用できない場合"
    r"|폴백|강등|사용할\s*수\s*없는\s*경우"
    r")",
    re.IGNORECASE,
)
READONLY_PLUGIN_CLAIM_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "whole-plugin read-only claim",
        re.compile(
            r"\b(?:(?:this|the)\s+plugin\s+is\s+(?:strictly\s+|purely\s+|completely\s+)?read-?only"
            r"|read-?only\s+plugin)\b",
            re.IGNORECASE,
        ),
    ),
)
LOCALIZED_READONLY_PLUGIN_CLAIM_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "whole-plugin read-only claim",
        re.compile(
            r"(?:"
            r"(?:本插件|此插件|该插件|該插件|插件本身)(?:为|為|是|属于|屬於)(?:完全|纯|純|纯粹|純粹)?只[读讀]"
            r"|只[读讀](?:型)?插件"
            r"|(?:このプラグイン|本プラグイン|プラグイン自体)は(?:完全な|純粋な)?読み取り専用"
            r"|読み取り専用(?:の)?プラグイン"
            r"|(?:이\s*플러그인|본\s*플러그인|플러그인\s*자체)(?:은|는)\s*(?:완전한\s*|순수\s*)?읽기\s*전용"
            r"|읽기\s*전용\s*플러그인"
            r")",
            re.IGNORECASE,
        ),
    ),
)
BANNED_POLLING_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "1 Hz / once-per-second periodic refresh or sampling",
        re.compile(
            r"(?:"
            r"\b(?:refresh(?:es|ed|ing)?|updat(?:es?|ed|ing)|sampl(?:es?|ed|ing)|check(?:s|ed|ing)?|poll(?:s|ed|ing)?)\b"
            r"[^.\n;]*\b(?:once\s+per\s+second|every\s+second|1\s*hz)\b"
            r"|\b(?:once\s+per\s+second|every\s+second|1\s*hz)\b"
            r"[^.\n;]*\b(?:refresh|update|sampl|poll|check)\w*\b"
            r"|\b(?:next\s+)?one-second\s+(?:refresh|poll(?:ing)?|sampler)\b"
            r")",
            re.IGNORECASE,
        ),
    ),
    (
        "optional or periodic polling task",
        re.compile(
            r"(?:"
            r"\b(?:optional|background|periodic)\s+polling\s+(?:task|timer|loop)\b"
            r"|\bnext\s+poll(?:ing)?\b"
            r")",
            re.IGNORECASE,
        ),
    ),
    (
        "task scheduler polling troubleshooting",
        re.compile(
            r"\bcheck\s+(?:task\s+)?scheduler\s+availability\b",
            re.IGNORECASE,
        ),
    ),
)
LOCALIZED_BANNED_POLLING_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "1 Hz / once-per-second periodic refresh or sampling",
        re.compile(
            r"(?:"
            r"每秒(?:刷新|更新|检查|檢查|采样|采樣|轮询|輪詢)"
            r"|(?:采样|采樣|刷新|更新|检查|檢查|轮询|輪詢)(?:周期|频率|頻率)?(?:为|為)?\s*(?:每秒|每\s*1\s*秒|1\s*Hz)"
            r"|下一次每秒刷新"
            r"|(?:1\s*秒ごと|毎秒|1\s*秒間隔|1\s*Hz)[^\n。！？；;]*(?:更新|サンプリング|確認|チェック|ポーリング)"
            r"|次の\s*1\s*秒ごとの更新"
            r"|(?:1\s*초마다|매초|초당\s*한\s*번|1\s*초\s*간격|1\s*Hz)[^\n.!?。；;]*(?:새로\s*고|갱신|업데이트|샘플링|확인|폴링)"
            r"|다음\s*1\s*초\s*새로\s*고침"
            r")",
            re.IGNORECASE,
        ),
    ),
    (
        "optional or periodic polling task",
        re.compile(
            r"(?:"
            r"(?:可选|可選|后台|後台|定时|定時|周期性)?(?:轮询任务|輪詢任務)"
            r"|(?:下一次)?(?:轮询重试|輪詢重試)|下一次(?:轮询|輪詢)"
            r"|(?:任意の|バックグラウンド|定期(?:的な)?)?ポーリングタスク"
            r"|次回(?:の)?ポーリング"
            r"|(?:선택적|백그라운드|주기적)\s*폴링\s*(?:작업|태스크|타이머)"
            r"|다음\s*폴링"
            r")",
            re.IGNORECASE,
        ),
    ),
    (
        "task scheduler polling troubleshooting",
        re.compile(
            r"(?:"
            r"(?:检查|檢查|确认|確認)(?:任务|任務)?(?:调度器|調度器)"
            r"|(?:タスク)?スケジューラ(?:ー)?(?:の可用性)?を確認"
            r"|(?:작업\s*)?스케줄러(?:\s*가용성)?(?:을|를)\s*확인"
            r")",
            re.IGNORECASE,
        ),
    ),
)


def active_prose_clauses(
    text: str,
    *,
    strip_effective_body: Callable[[str], str],
    changelog_section_re: re.Pattern[str],
    fenced_code_re: re.Pattern[str],
    strip_markdown_emphasis: Callable[[str], str],
) -> list[str]:
    """Return non-changelog, non-code prose split into clauses for semantic checks."""
    active_body = fenced_code_re.sub("", changelog_section_re.sub("", strip_effective_body(text)))
    cleaned = strip_markdown_emphasis(active_body)
    return [clause.strip() for clause in CLAUSE_SPLIT_RE.split(cleaned) if clause.strip()]


def has_event_subscription_permission(descriptor: dict[str, object]) -> bool:
    """Return True when the plugin descriptor declares event-driven subscriptions."""
    permissions = descriptor.get("permissions", [])
    if not isinstance(permissions, list):
        return False
    return any(
        isinstance(permission, dict)
        and (
            str(permission.get("id", "")) == "turboism.event.subscribe"
            or str(permission.get("id", "")).endswith(".observe")
        )
        for permission in permissions
    )


def find_readonly_permission_errors(
    clauses: list[str],
    descriptor: dict[str, object],
    *,
    localized: bool,
    has_negation: Callable[[str, bool], bool],
) -> list[str]:
    """Reject whole-plugin read-only claims when the descriptor declares any .write permission."""
    permissions = descriptor.get("permissions", [])
    if not isinstance(permissions, list):
        return []
    write_permissions = sorted(
        str(permission["id"])
        for permission in permissions
        if isinstance(permission, dict) and str(permission.get("id", "")).endswith(".write")
    )
    if not write_permissions:
        return []
    patterns = (
        READONLY_PLUGIN_CLAIM_PATTERNS + LOCALIZED_READONLY_PLUGIN_CLAIM_PATTERNS
        if localized
        else READONLY_PLUGIN_CLAIM_PATTERNS
    )
    errors: list[str] = []
    for clause in clauses:
        if has_negation(clause, localized) or READONLY_DEGRADATION_CONTEXT_RE.search(clause):
            continue
        for label, pattern in patterns:
            if pattern.search(clause):
                errors.append(
                    f"body makes a {label} while descriptor declares write permissions "
                    f"({', '.join(write_permissions)}): {clause!r}"
                )
                break
    return errors


def find_banned_polling_errors(
    clauses: list[str],
    descriptor: dict[str, object] | None,
    *,
    localized: bool,
    has_negation: Callable[[str, bool], bool],
) -> list[str]:
    """Reject affirmative 1 Hz polling or scheduler claims in event-driven plugin READMEs."""
    if descriptor is not None and not has_event_subscription_permission(descriptor):
        return []
    patterns = (
        BANNED_POLLING_PATTERNS + LOCALIZED_BANNED_POLLING_PATTERNS
        if localized
        else BANNED_POLLING_PATTERNS
    )
    errors: list[str] = []
    for clause in clauses:
        if has_negation(clause, localized):
            continue
        for label, pattern in patterns:
            if pattern.search(clause):
                errors.append(f"body contains banned polling claim ({label}): {clause!r}")
                break
    return errors
