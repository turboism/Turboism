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


DEV_ONLY_BUNDLED_OR_MARKET_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "bundled release distribution",
        re.compile(
            r"\b(?:ships?|shipped|bundled|distributed|included)\b[^.\n;]*"
            r"(?:\b(?:standard\s+Turboism\s+release\s+packages?|release\s+packages?"
            r"|bundled\s+release\s+plugin|official\s+Turboism\s+distribution"
            r"|Turboism\s+installer(?:\s+bundle)?|installer\s+bundle)\b"
            r"|\bwith\s+Turboism\b)",
            re.IGNORECASE,
        ),
    ),
    (
        "installer selection",
        re.compile(r"\bselect\s+it\s+in\s+the\s+installer\b", re.IGNORECASE),
    ),
    (
        "official Plugin Marketplace distribution",
        re.compile(
            r"(?:\b(?:available\s+(?:from|in|through|via|on)|ships?\s+(?:in|as)"
            r"|listed\s+(?:in|on)|published\s+(?:in|on|to))\b[^.\n;]*"
            r"\b(?:official\s+|Turboism\s+)?Plugin\s+(?:Marketplace|Market|Directory)\b"
            r"|\b(?:official|Turboism)\s+Plugin\s+(?:Marketplace|Market|Directory)\s+entry\b)",
            re.IGNORECASE,
        ),
    ),
    (
        "preview release claim",
        re.compile(r"\bships?\s+in\s+preview\b", re.IGNORECASE),
    ),
)
LOCALIZED_DEV_ONLY_BUNDLED_OR_MARKET_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "bundled release distribution",
        re.compile(
            r"(?:(?:随|隨)\s*Turboism\s*(?:捆绑|捆綁|内置|內置|发布|發布|分发|分發|一起|一同)"
            r"|(?:包含|内置|內置|捆绑|捆綁)(?:在|于|於)[^\n。！？；;]*"
            r"(?:Turboism\s*(?:安装包|安裝包|发布包|發布包|发行包|發行包)|标准\s*Turboism\s*发布包|安装包|安裝包)"
            r"|Turboism[^\n。！？；;]*"
            r"(?:に同梱|と同梱|へ同梱|リリースパッケージに含まれ|インストーラー(?:パッケージ|バンドル)?に含まれ)"
            r"|Turboism[^\n.!?。；;]*"
            r"(?:에\s*포함|과\s*함께\s*(?:배포|번들|제공)|설치\s*패키지에\s*포함|릴리스\s*패키지에\s*포함))",
            re.IGNORECASE,
        ),
    ),
    (
        "official Plugin Marketplace distribution",
        re.compile(
            r"(?:(?:通过|通過|在|从|從|上架|发布到|發布到|收录于|收錄於)[^\n。！？；;]*"
            r"(?:插件市场|插件市場|插件目录|插件目錄|Plugin\s+(?:Marketplace|Market|Directory))"
            r"|(?:プラグインマーケット|プラグインディレクトリ|Plugin\s+(?:Marketplace|Market|Directory))"
            r"[^\n。！？；;]*(?:から(?:も)?入手|で(?:も)?(?:入手|配布|公開|利用)|に(?:公開|掲載|収録))"
            r"|(?:플러그인\s*(?:마켓|마켓플레이스|디렉터리|디렉토리)|Plugin\s+(?:Marketplace|Market|Directory))"
            r"[^\n.!?。；;]*(?:을\s*통해|를\s*통해|에서(?:도)?\s*(?:사용|이용|설치|다운로드|배포|제공|입수)|에\s*(?:게시|등록|출시)))",
            re.IGNORECASE,
        ),
    ),
)

BUNDLED_UNBUNDLED_CLAIM_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "unbundled release claim",
        re.compile(
            r"\b(?:not\s+(?:currently\s+)?(?:included|bundled|distributed|shipped)|excluded)\b"
            r"[^.\n;]*"
            r"\b(?:official\s+release\s+bundle|standard\s+Turboism\s+release\s+packages?"
            r"|release\s+(?:bundle|packages?)|installer\s+bundle|Turboism\s+installer)\b",
            re.IGNORECASE,
        ),
    ),
    (
        "development-only claim",
        re.compile(
            r"\bdevelopment-only\s+(?:source-repository\s+|source\s+)?(?:plugin|module)\b",
            re.IGNORECASE,
        ),
    ),
    (
        "unlisted marketplace claim",
        re.compile(
            r"\bnot\s+(?:currently\s+)?(?:distributed|published|available|listed)\b"
            r"[^.\n;]*"
            r"\b(?:official\s+|Turboism\s+)?Plugin\s+(?:Marketplace|Market|Directory)\b",
            re.IGNORECASE,
        ),
    ),
)

LOCALIZED_BUNDLED_UNBUNDLED_CLAIM_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "unbundled release claim",
        re.compile(
            r"(?:"
            r"(?:未包含|未随|尚未随|不随|未隨|尚未隨|不隨)[^\n。！？；;]*"
            r"(?:官方发布包|官方發布包|标准\s*Turboism\s*发布包|标准发布包|標準發布包|发行包|發行包|安装包|安裝包)"
            r"|(?:標準(?:の)?\s*Turboism\s*リリースパッケージ|リリースパッケージ|公式リリースパッケージ)"
            r"[^\n。！？；;]*(?:含まれていません|配布されていません|同梱されていません)"
            r"|(?:표준\s*Turboism\s*릴리스\s*패키지|공식\s*릴리스\s*패키지|릴리스\s*패키지)"
            r"[^\n.!?。；;]*(?:포함되어\s*있지\s*않|포함되지\s*않|배포되지\s*않)"
            r")",
            re.IGNORECASE,
        ),
    ),
    (
        "development-only claim",
        re.compile(
            r"(?:"
            r"(?:仅限开发阶段|僅限開發階段|仅源码开发态|僅源碼開發態)[^\n。！？；;]*(?:插件|模块|模組)"
            r"|開発専用(?:の)?(?:ソースリポジトリ)?プラグイン"
            r"|개발\s*전용\s*(?:소스\s*저장소\s*)?플러그인"
            r")",
            re.IGNORECASE,
        ),
    ),
)

DEV_ONLY_INSTALL_SOURCE_OR_UNBUNDLED_RE = re.compile(
    r"(?:"
    r"\bdevelopment-only\b"
    r"|\bnot\s+(?:currently\s+)?(?:distributed|included|bundled|shipped)\b[^.\n;]*"
    r"\b(?:standard\s+Turboism\s+release\s+packages?|release\s+(?:packages?|bundle)|installer\s+bundle)\b"
    r"|\b(?:build|load)\b[^.\n;]*\b(?:source|development\s+runtime|development\s+build|repository|gradlew)\b"
    r"|\bsource-repository\s+plugin\b"
    r"|\bfrom\s+source\b"
    r")",
    re.IGNORECASE,
)

SENTENCE_SPLIT_SEMANTICS_RE = re.compile(r"(?<=[.!?])\s+|(?<=[。！？；])\s*|\n+")


def find_bundled_unbundled_contradiction_errors(
    scopes: list[tuple[str, str]],
    *,
    localized: bool,
    expected_delivery: str,
    is_bundled_in_release: bool = True,
) -> list[str]:
    """Reject stale unbundled or development-only claims in bundled/store-candidate READMEs.

    Marketplace-only ``store-candidate`` plugins (``is_bundled_in_release=False``) are
    permitted to state that they are not bundled in standard release packages, while still
    rejecting ``development-only`` and unlisted-marketplace claims.
    """
    raw_patterns = (
        BUNDLED_UNBUNDLED_CLAIM_PATTERNS + LOCALIZED_BUNDLED_UNBUNDLED_CLAIM_PATTERNS
        if localized
        else BUNDLED_UNBUNDLED_CLAIM_PATTERNS
    )
    patterns = tuple(
        (label, pattern)
        for label, pattern in raw_patterns
        if is_bundled_in_release or label != "unbundled release claim"
    )
    errors: list[str] = []
    for scope_label, section_prose in scopes:
        if not section_prose:
            continue
        for sentence in SENTENCE_SPLIT_SEMANTICS_RE.split(section_prose):
            sentence = sentence.strip()
            if not sentence:
                continue
            for label, pattern in patterns:
                if pattern.search(sentence):
                    errors.append(
                        f"{scope_label} contains contradictory {label} for a "
                        f"{expected_delivery} plugin: {sentence!r}"
                    )
                    break
    return errors


def find_dev_only_install_guidance_errors(install_section: str) -> list[str]:
    """Require development-only primary READMEs to explain source/dev-runtime build or non-distribution."""
    if not install_section.strip():
        return []
    if DEV_ONLY_INSTALL_SOURCE_OR_UNBUNDLED_RE.search(install_section):
        return []
    return [
        "## Install and enable must explicitly state that this development-only plugin is "
        "built/loaded from source (development runtime) or is not distributed in standard "
        "release packages"
    ]
