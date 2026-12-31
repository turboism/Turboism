#!/usr/bin/env python3
"""Validates README coverage for every first-party plugin module.

Two tiers, because only one of them describes user-visible harm:

* ``README.md`` is the primary document that ships in every plugin JAR and is
  surfaced by the installer. It keeps the full contract: front matter, the
  ordered section set, one mention per declared permission/capability, and a
  changelog entry for the documented version.
* ``README_zh.md`` / ``README_ja.md`` / ``README_ko.md`` are optional
  translations. When present they must be readable, titled, non-empty and must
  match the descriptor version when they declare one. They are deliberately *not*
  gated on translated heading text, heading order, per-permission tokens or a
  changelog entry: a translator merging or reordering sections is not user harm,
  and enforcing it only produced build breaks that were fixed by rewording
  headings.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.json_io import read_json
from turboism_dev.paths import repo_root

ROOT = repo_root()
PLUGINS = ROOT / "plugins"
RELEASE_PLUGINS = ROOT / "packaging/release-plugins.txt"
MARKET_PLUGINS = ROOT / "packaging/market-plugins.txt"
REVIEWED_CUBISM_RELEASES = ROOT / "compatibility/cubism/reviewed-releases.json"
PERMISSION_IDS_PATH = ROOT / "sdk/src/main/resources/dev/turboism/sdk/permission/permission-ids.txt"
DESCRIPTOR = Path("src/main/resources/META-INF/turboism/plugin.json")
PRIMARY_README = "README.md"
# The four README files the Windows installer stages for a release plugin
# (packaging/windows-installer/assemble-release.sh), so they are published
# alongside the JAR when a translator provides them.
LOCALIZED_READMES = ("README_zh.md", "README_ja.md", "README_ko.md")
COMPAT_BLOCK_RE = re.compile(
    r"<!--\s*compatibility:begin\s*-->.*?<!--\s*compatibility:end\s*-->",
    re.DOTALL,
)
CHANGELOG_SECTION_RE = re.compile(
    r"(?m)^##\s+(?:Changelog|更新日志|变更日志|変更履歴|변경\s*(?:이력|기록|로그|내역)).*?(?=^##\s+|\Z)",
    re.DOTALL,
)
PERMISSIONS_SECTION_RE = re.compile(
    r"(?m)^##\s+[^\n]*(?:Permissions|权限|權限|権限|권한)[^\n]*$.*?(?=^##\s+|\Z)",
    re.DOTALL | re.IGNORECASE,
)
PERMISSION_TOKEN_RE = re.compile(r"`(turboism\.[a-z0-9]+(?:\.[a-z0-9-]+)+)`")
FENCED_CODE_RE = re.compile(r"```.*?```", re.DOTALL)
INLINE_CODE_RE = re.compile(r"`[^`\n]+`")
URL_RE = re.compile(r"https?://\S+")
C1_CONTROL_RE = re.compile(r"[\u0080-\u009f]")
UTF8_LATIN1_MOJIBAKE_RE = re.compile(r"[\u00c0-\u00ff][\u0080-\u00bf]")
KANA_RE = re.compile(r"[\u3040-\u30ff]")
HANGUL_RE = re.compile(r"[\uac00-\ud7af]")
HAN_RE = re.compile(r"[\u4e00-\u9fff]")
CUBISM_RANGE_RE = re.compile(
    r"`?(5\.\d+\.\d{2})`?"
    r"\s*(?:[-–—~〜～]|through|to|至|到|から|부터)\s*"
    r"`?(5\.\d+\.\d{2})`?",
    re.IGNORECASE,
)
HEADER_STATUS_BADGE_RE = re.compile(
    r"(?:\bStatus|状态|狀態|ステータス|상태)\s*[:：]\s*([^\n·|]+)",
    re.IGNORECASE,
)
BODY_STATUS_LINE_RE = re.compile(
    r"^\s*[-*]\s*(?:Status|状态|狀態|ステータス|상태)\s*[:：]\s*(.+)$",
    re.IGNORECASE,
)
STATUS_VALUE_PATTERNS: tuple[tuple[str, re.Pattern[str]], ...] = (
    (
        "development",
        re.compile(r"^(?:development\b|开发中|開發中|開発中|개발\s*중)", re.IGNORECASE),
    ),
    (
        "preview",
        re.compile(
            r"^(?:preview\b|预览(?:版|发布)?|預覽(?:版|發布)?|プレビュー|프리뷰)",
            re.IGNORECASE,
        ),
    ),
    (
        "built-in",
        re.compile(
            r"^(?:built-in\b|内置|內置|内建|組み込み|ビルトイン|내장|빌트인)",
            re.IGNORECASE,
        ),
    ),
    (
        "migration-shell",
        re.compile(r"^migration-shell\b", re.IGNORECASE),
    ),
)
NEGATION_RE = re.compile(
    r"\b(?:not|never|no|neither|nor|without|outside|unlisted|excluded|zero)\b",
    re.IGNORECASE,
)
LOCALIZED_NEGATION_RE = re.compile(
    r"(?:"
    r"未随|未隨|并未|並未|并不|並不|不是|并非|並非|尚未|没有|沒有|不包含|不含|不随|不隨"
    r"|未包含|未上架|未分发|未分發|未发布|未發布|未内置|未內置|未捆绑|未捆綁|暂未|暫未"
    r"|无轮询|無輪詢|无需轮询|無需輪詢|不用轮询|不用輪詢|不使用轮询|不使用輪詢|零轮询|零輪詢"
    r"|ではありません|ではない"
    r"|(?:同梱|含まれ|配布|公開|提供)(?:されてい(?:ません|ない)|されておらず|されず|てい(?:ません|ない)|ておらず|ず)"
    r"|(?:入手|利用)でき(?:ません|ない)"
    r"|ポーリングなし|ポーリングせず|ポーリングしません|ポーリングタイマーを使用せず"
    r"|포함되어\s*있지\s*않|포함되지\s*않|배포되지\s*않|배포되어\s*있지\s*않"
    r"|제공되지\s*않|게시되지\s*않|등록되지\s*않|사용할\s*수\s*없|이용할\s*수\s*없"
    r"|아니며|아닙니다|아니라"
    r"|폴링\s*없이|폴링\s*없음|폴링\s*타이머\s*없이"
    r")"
)
SENTENCE_SPLIT_RE = re.compile(r"(?<=[.!?])\s+|(?<=[。！？；])\s*|\n+")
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
DEV_ONLY_CHECKED_SECTIONS = ("## Install and enable", "## Status and limitations")
MAX_FOREIGN_SCRIPT_CHARS = 5
MIN_LOCALIZED_BYTE_RATIO = 0.50
MIN_LOCALIZED_HEADING_RATIO = 0.50
_LATEST_REVIEWED_CUBISM: str | None = None
_KNOWN_PERMISSION_IDS: frozenset[str] | None = None
PRIMARY_HEADINGS = (
    "## What it does",
    "## Requirements and compatibility",
    "## Install and enable",
    "## How to use",
    "## Capabilities",
    "## Permissions",
    "## Privacy and data",
    "## Status and limitations",
    "## Troubleshooting",
    "## Changelog",
    "## Support and license",
)
PLACEHOLDERS = ("TODO", "TBD", "COMING SOON", "{manifest.", "{plugin")
# Headings that may legitimately carry an "(minimization)" qualifier.
MINIMIZATION_HEADINGS = {"## Privacy and data"}
ALLOWED_KIND = {"core", "feature", "demo", "migration-shell"}
ALLOWED_STATUS = {"built-in", "preview", "development", "migration-shell"}
ALLOWED_DELIVERY = {"bundled", "store-candidate", "development-only", "unpublished"}
REQUIRED_FRONT_MATTER = {
    "turboismReadmeSchema",
    "pluginId",
    "version",
    "kind",
    "status",
    "delivery",
    "category",
    "tags",
    "turboismApi",
    "requiresCubism",
    "interface",
}
VERSION_COMPONENT_COUNT = 3


def documented_version_errors(documented: str, current: str) -> list[str]:
    """Keep README version copies consistent with the authoritative plugin descriptor."""
    try:
        documented_key = tuple(int(part) for part in documented.split("."))
        current_key = tuple(int(part) for part in current.split("."))
    except ValueError:
        return [
            f"version: README {documented!r} or descriptor {current!r} is not MAJOR.MINOR.PATCH"
        ]
    if (
        len(documented_key) != VERSION_COMPONENT_COUNT
        or len(current_key) != VERSION_COMPONENT_COUNT
    ):
        return [
            f"version: README {documented!r} or descriptor {current!r} is not MAJOR.MINOR.PATCH"
        ]
    if documented != current:
        return [f"version: README documents {documented!r}; expected descriptor {current!r}"]
    return []


def check_table_version(text: str, current: str) -> list[str]:
    """Ensure versions declared in metadata tables match the authoritative descriptor."""
    errors: list[str] = []
    for line in text.splitlines():
        match = re.search(r"\|\s*(Version|版本|バージョン|버전)\s*\|\s*`?([^`|\s]+)`?\s*\|", line)
        if match:
            table_ver = match.group(2).strip()
            errors.extend(documented_version_errors(table_ver, current))
    return errors


def parse_front_matter(path: Path, text: str) -> dict[str, str]:
    lines = text.splitlines()
    if not lines or lines[0] != "---":
        raise ValueError("README must start with YAML-style front matter")
    try:
        end = lines.index("---", 1)
    except ValueError as failure:
        raise ValueError("README front matter is not closed") from failure
    values: dict[str, str] = {}
    for line in lines[1:end]:
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if ":" not in line:
            raise ValueError(f"invalid front-matter line: {line}")
        key, value = line.split(":", 1)
        key = key.strip()
        value = value.strip().strip('"')
        if key in values:
            raise ValueError(f"duplicate front-matter key: {key}")
        values[key] = value
    missing = REQUIRED_FRONT_MATTER - values.keys()
    if missing:
        raise ValueError("missing front-matter keys: " + ", ".join(sorted(missing)))
    unknown = values.keys() - REQUIRED_FRONT_MATTER
    if unknown:
        raise ValueError("unknown front-matter keys: " + ", ".join(sorted(unknown)))
    return values


def optional_front_matter(text: str) -> dict[str, str]:
    """Return whatever key/value pairs a translation chose to declare.

    A translated README may carry the same front matter as the primary one, a
    subset of it, or none at all; only the keys that are present are meaningful.
    """
    lines = text.splitlines()
    if not lines or lines[0] != "---":
        return {}
    try:
        end = lines.index("---", 1)
    except ValueError as failure:
        raise ValueError("README front matter is not closed") from failure
    values: dict[str, str] = {}
    for line in lines[1:end]:
        if not line.strip() or line.lstrip().startswith("#") or ":" not in line:
            continue
        key, value = line.split(":", 1)
        values[key.strip()] = value.strip().strip('"')
    return values


def expect(actual: str, expected: str, field: str, errors: list[str]) -> None:
    if actual != expected:
        errors.append(f"front matter {field}={actual!r}; expected {expected!r}")


def latest_reviewed_cubism_version() -> str:
    """Return the latest reviewed Cubism Editor version from reviewed-releases.json."""
    global _LATEST_REVIEWED_CUBISM
    if _LATEST_REVIEWED_CUBISM is None:
        data = read_json(REVIEWED_CUBISM_RELEASES)
        releases = data.get("releases") or []
        if not releases:
            raise ValueError(f"{REVIEWED_CUBISM_RELEASES} declares no reviewed Cubism releases")
        _LATEST_REVIEWED_CUBISM = str(releases[-1]["version"])
    return _LATEST_REVIEWED_CUBISM


def known_permission_ids() -> frozenset[str]:
    """Return the canonical permission ID vocabulary from the SDK resource file."""
    global _KNOWN_PERMISSION_IDS
    if _KNOWN_PERMISSION_IDS is None:
        _KNOWN_PERMISSION_IDS = frozenset(
            line.strip()
            for line in PERMISSION_IDS_PATH.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.lstrip().startswith("#")
        )
    return _KNOWN_PERMISSION_IDS


def extract_documented_permissions(
    text: str, expected_permissions: set[str] | frozenset[str] = frozenset()
) -> set[str]:
    """Extract backticked permission IDs from a README, excluding front matter and changelogs.

    When a Permissions section is present, all backticked ``turboism.*`` tokens inside that
    section are extracted so even unknown/removed ghost permission IDs are caught. When a
    localized README omits or renames the heading, falls back to matching canonical/expected
    permission IDs across the non-changelog body so translators are not locked to heading text.
    """
    active = CHANGELOG_SECTION_RE.sub("", strip_effective_body(text))
    without_fenced = FENCED_CODE_RE.sub("", active)
    sections = PERMISSIONS_SECTION_RE.findall(without_fenced)
    if sections:
        return {token for section in sections for token in PERMISSION_TOKEN_RE.findall(section)}
    vocabulary = known_permission_ids() | set(expected_permissions)
    return {token for token in PERMISSION_TOKEN_RE.findall(without_fenced) if token in vocabulary}


def check_permission_inventory(text: str, descriptor: dict[str, object]) -> list[str]:
    """Bidirectionally verify README permission IDs match descriptor permissions."""
    expected = {str(permission["id"]) for permission in descriptor.get("permissions", [])}
    documented = extract_documented_permissions(text, expected)
    errors: list[str] = []
    missing = sorted(expected - documented)
    if missing:
        errors.append("permissions missing from README: " + ", ".join(missing))
    extra = sorted(documented - expected)
    if extra:
        errors.append("undeclared permissions listed in README: " + ", ".join(extra))
    return errors


def _cubism_version_key(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def strip_front_matter(text: str) -> str:
    lines = text.splitlines()
    if lines and lines[0] == "---":
        try:
            end = lines.index("---", 1)
            return "\n".join(lines[end + 1 :])
        except ValueError:
            pass
    return text


def strip_effective_body(text: str) -> str:
    """Return README content excluding front matter and auto-generated compatibility block."""
    return COMPAT_BLOCK_RE.sub("", strip_front_matter(text)).strip()


def _strip_code_and_urls(text: str) -> str:
    without_fenced = FENCED_CODE_RE.sub("", text)
    without_inline = INLINE_CODE_RE.sub("", without_fenced)
    return URL_RE.sub("", without_inline)


def check_encoding_and_mojibake(text: str) -> list[str]:
    """Reject C1 control characters and UTF-8-decoded-as-Latin-1 mojibake sequences."""
    errors: list[str] = []
    if C1_CONTROL_RE.search(text):
        errors.append("contains C1 control characters (possible UTF-8 mojibake)")
    if UTF8_LATIN1_MOJIBAKE_RE.search(text):
        errors.append("contains UTF-8-as-Latin-1 mojibake byte sequence")
    return errors


def check_localized_script(filename: str, text: str) -> list[str]:
    """Verify localized prose uses the target locale's script without cross-language leakage."""
    prose = _strip_code_and_urls(strip_effective_body(text))
    kana_count = len(KANA_RE.findall(prose))
    hangul_count = len(HANGUL_RE.findall(prose))
    han_count = len(HAN_RE.findall(prose))
    errors: list[str] = []

    if filename == "README_ko.md":
        if hangul_count == 0 or hangul_count <= kana_count or hangul_count <= han_count:
            errors.append(
                f"Korean README is not dominated by Hangul "
                f"(hangul={hangul_count}, kana={kana_count}, han={han_count})"
            )
        if kana_count > MAX_FOREIGN_SCRIPT_CHARS:
            errors.append(
                f"Korean README contains Japanese Kana in prose ({kana_count} chars > {MAX_FOREIGN_SCRIPT_CHARS})"
            )
    elif filename == "README_ja.md":
        if kana_count == 0:
            errors.append(
                f"Japanese README contains no Kana in prose (kana={kana_count}, han={han_count}, hangul={hangul_count})"
            )
        if hangul_count > MAX_FOREIGN_SCRIPT_CHARS:
            errors.append(
                f"Japanese README contains Korean Hangul in prose ({hangul_count} chars > {MAX_FOREIGN_SCRIPT_CHARS})"
            )
    elif filename == "README_zh.md":
        if han_count == 0 or han_count <= kana_count or han_count <= hangul_count:
            errors.append(
                f"Chinese README is not dominated by Han characters "
                f"(han={han_count}, kana={kana_count}, hangul={hangul_count})"
            )
        if kana_count > MAX_FOREIGN_SCRIPT_CHARS:
            errors.append(
                f"Chinese README contains Japanese Kana in prose ({kana_count} chars > {MAX_FOREIGN_SCRIPT_CHARS})"
            )
        if hangul_count > MAX_FOREIGN_SCRIPT_CHARS:
            errors.append(
                f"Chinese README contains Korean Hangul in prose ({hangul_count} chars > {MAX_FOREIGN_SCRIPT_CHARS})"
            )
    return errors


def check_localized_coverage(module: Path, text: str) -> list[str]:
    """Ensure a localized README is not severely truncated relative to the primary README."""
    primary_path = module / PRIMARY_README
    if not primary_path.is_file():
        return []
    try:
        primary_text = primary_path.read_text(encoding="utf-8", errors="strict")
    except UnicodeError:
        return []
    primary_body = strip_effective_body(primary_text)
    localized_body = strip_effective_body(text)
    primary_bytes = len(primary_body.encode("utf-8"))
    localized_bytes = len(localized_body.encode("utf-8"))
    errors: list[str] = []
    if primary_bytes > 0:
        byte_ratio = localized_bytes / primary_bytes
        if byte_ratio < MIN_LOCALIZED_BYTE_RATIO:
            errors.append(
                f"localized README appears truncated ({localized_bytes}/{primary_bytes} bytes, "
                f"{byte_ratio:.1%} < {MIN_LOCALIZED_BYTE_RATIO:.0%})"
            )
    primary_h2 = len(re.findall(r"^##\s+\S", primary_body, re.MULTILINE))
    localized_h2 = len(re.findall(r"^##\s+\S", localized_body, re.MULTILINE))
    if primary_h2 > 0:
        h2_ratio = localized_h2 / primary_h2
        if h2_ratio < MIN_LOCALIZED_HEADING_RATIO:
            errors.append(
                f"localized README is missing too many top-level sections "
                f"({localized_h2}/{primary_h2} '##' headings, "
                f"{h2_ratio:.1%} < {MIN_LOCALIZED_HEADING_RATIO:.0%})"
            )
    return errors


def check_stale_cubism_ranges(text: str, latest_reviewed: str | None = None) -> list[str]:
    """Reject hand-written Cubism version upper bounds older than reviewed-releases.json.

    Checks all prose outside the auto-generated ``<!-- compatibility:begin -->``
    block and outside historical changelog sections.
    """
    latest = latest_reviewed or latest_reviewed_cubism_version()
    latest_key = _cubism_version_key(latest)
    without_compat = COMPAT_BLOCK_RE.sub("", text)
    active_prose = CHANGELOG_SECTION_RE.sub("", without_compat)
    errors: list[str] = []
    seen: set[str] = set()
    for match in CUBISM_RANGE_RE.finditer(active_prose):
        upper = match.group(2)
        if _cubism_version_key(upper) < latest_key:
            literal = match.group(0)
            if literal not in seen:
                seen.add(literal)
                errors.append(
                    f"hand-written Cubism range {literal!r} caps below latest reviewed {latest!r}; "
                    f"reference the auto-generated compatibility block instead"
                )
    return errors


def validate_localized_readme(
    module: Path,
    filename: str,
    descriptor: dict[str, object],
    expected_role: tuple[str, str, str] | None = None,
) -> list[str]:
    """Optional translation: readable, titled, non-empty, script-valid, and version-consistent.

    Nothing here depends on translated wording, so a translator may reorder,
    merge or rename sections without breaking the build.
    """
    readme = module / filename
    if not readme.is_file():
        return []
    try:
        text = readme.read_text(encoding="utf-8", errors="strict")
    except UnicodeError:
        return [f"{filename} is not valid UTF-8"]
    errors: list[str] = []
    try:
        metadata = optional_front_matter(text)
    except ValueError as failure:
        return [str(failure)]
    body = [
        line
        for line in text.splitlines()
        if line.strip() and not line.startswith("#") and not line.startswith("---")
    ]
    if not body:
        errors.append("translated README has no body text")
    if not re.search(r"^# \S.*$", text, re.MULTILINE):
        errors.append("README title is missing")
    for placeholder in PLACEHOLDERS:
        if placeholder.lower() in text.lower():
            errors.append(f"placeholder text remains: {placeholder}")
    if "version" in metadata:
        errors.extend(documented_version_errors(metadata["version"], descriptor["version"]))
    if "pluginId" in metadata:
        expect(metadata["pluginId"], descriptor["id"], "pluginId", errors)
    if "interface" in metadata:
        expect(metadata["interface"], descriptor["environment"]["ui"], "interface", errors)
    if expected_role is not None:
        expected_kind, expected_status, expected_delivery = expected_role
        if "kind" in metadata:
            expect(metadata["kind"], expected_kind, "kind", errors)
        if "status" in metadata:
            expect(metadata["status"], expected_status, "status", errors)
        if "delivery" in metadata:
            expect(metadata["delivery"], expected_delivery, "delivery", errors)
        errors.extend(check_body_role_consistency(text, metadata, expected_role, localized=True))
    errors.extend(check_table_version(text, descriptor["version"]))
    errors.extend(check_encoding_and_mojibake(text))
    errors.extend(check_localized_script(filename, text))
    errors.extend(check_localized_coverage(module, text))
    errors.extend(check_stale_cubism_ranges(text))
    errors.extend(check_permission_inventory(text, descriptor))
    errors.extend(check_readonly_permission_consistency(text, descriptor, localized=True))
    errors.extend(check_banned_polling_claims(text, descriptor, localized=True))
    return errors


def _extract_h2_section(text: str, heading: str) -> str:
    match = re.search(
        rf"(?m)^{re.escape(heading)}\s*$\n(.*?)(?=^##\s+|\Z)",
        text,
        re.DOTALL,
    )
    return match.group(1).strip() if match else ""


def _strip_markdown_emphasis(text: str) -> str:
    return re.sub(r"[*`_]", "", text)


def _normalize_status_token(raw: str) -> str | None:
    cleaned = raw.strip()
    for canonical, pattern in STATUS_VALUE_PATTERNS:
        if pattern.search(cleaned):
            return canonical
    return None


def _has_negation(sentence: str, localized: bool) -> bool:
    if NEGATION_RE.search(sentence):
        return True
    return localized and bool(LOCALIZED_NEGATION_RE.search(sentence))


def _active_prose_clauses(text: str) -> list[str]:
    """Return non-changelog, non-code prose split into clauses for semantic checks."""
    active_body = FENCED_CODE_RE.sub("", CHANGELOG_SECTION_RE.sub("", strip_effective_body(text)))
    cleaned = _strip_markdown_emphasis(active_body)
    return [clause.strip() for clause in CLAUSE_SPLIT_RE.split(cleaned) if clause.strip()]


def _has_event_subscription_permission(descriptor: dict[str, object]) -> bool:
    return any(
        str(permission.get("id", "")) == "turboism.event.subscribe"
        or str(permission.get("id", "")).endswith(".observe")
        for permission in descriptor.get("permissions", [])
    )


def check_readonly_permission_consistency(
    text: str,
    descriptor: dict[str, object],
    *,
    localized: bool = False,
) -> list[str]:
    """Reject whole-plugin read-only claims when the descriptor declares any .write permission."""
    write_permissions = sorted(
        str(permission["id"])
        for permission in descriptor.get("permissions", [])
        if str(permission.get("id", "")).endswith(".write")
    )
    if not write_permissions:
        return []
    patterns = (
        READONLY_PLUGIN_CLAIM_PATTERNS + LOCALIZED_READONLY_PLUGIN_CLAIM_PATTERNS
        if localized
        else READONLY_PLUGIN_CLAIM_PATTERNS
    )
    errors: list[str] = []
    for clause in _active_prose_clauses(text):
        if _has_negation(clause, localized) or READONLY_DEGRADATION_CONTEXT_RE.search(clause):
            continue
        for label, pattern in patterns:
            if pattern.search(clause):
                errors.append(
                    f"body makes a {label} while descriptor declares write permissions "
                    f"({', '.join(write_permissions)}): {clause!r}"
                )
                break
    return errors


def check_banned_polling_claims(
    text: str,
    descriptor: dict[str, object] | None = None,
    *,
    localized: bool = False,
) -> list[str]:
    """Reject affirmative 1 Hz polling or scheduler claims in event-driven plugin READMEs."""
    if descriptor is not None and not _has_event_subscription_permission(descriptor):
        return []
    patterns = (
        BANNED_POLLING_PATTERNS + LOCALIZED_BANNED_POLLING_PATTERNS
        if localized
        else BANNED_POLLING_PATTERNS
    )
    errors: list[str] = []
    for clause in _active_prose_clauses(text):
        if _has_negation(clause, localized):
            continue
        for label, pattern in patterns:
            if pattern.search(clause):
                errors.append(f"body contains banned polling claim ({label}): {clause!r}")
                break
    return errors


def check_body_role_consistency(
    text: str,
    metadata: dict[str, str],
    expected_role: tuple[str, str, str],
    *,
    localized: bool = False,
) -> list[str]:
    """Ensure README header status badges, body status lines, and delivery prose agree with expected_role."""
    errors: list[str] = []
    body = strip_front_matter(text)
    first_h2 = re.search(r"(?m)^##\s+", body)
    header_area = body[: first_h2.start()] if first_h2 else body
    _expected_kind, expected_status, expected_delivery = expected_role
    declared_status = (
        expected_status
        if expected_delivery == "development-only"
        else metadata.get("status", expected_status).strip().lower()
    )

    header_badges: list[str] = []
    for line in header_area.splitlines():
        if line.lstrip().startswith(">"):
            cleaned_line = _strip_markdown_emphasis(line)
            header_badges.extend(m.strip() for m in HEADER_STATUS_BADGE_RE.findall(cleaned_line))

    for badge in header_badges:
        normalized = _normalize_status_token(badge)
        if expected_delivery == "development-only":
            if normalized in {"preview", "built-in"}:
                errors.append(
                    f"header status badge declares 'Status: {badge}' for development-only plugin; "
                    "expected 'Status: Development'"
                )
        elif (
            expected_delivery in {"store-candidate", "bundled"}
            and normalized is not None
            and normalized != declared_status
        ):
            errors.append(
                f"header status badge 'Status: {badge}' conflicts with front matter "
                f"status={metadata.get('status', expected_status)!r}"
            )

    active_body = FENCED_CODE_RE.sub("", CHANGELOG_SECTION_RE.sub("", strip_effective_body(text)))
    status_scope = (
        active_body if localized else _extract_h2_section(body, "## Status and limitations")
    )
    for line in status_scope.splitlines():
        match = BODY_STATUS_LINE_RE.match(_strip_markdown_emphasis(line))
        if not match:
            continue
        raw_status = match.group(1).strip()
        normalized = _normalize_status_token(raw_status)
        if normalized is not None and normalized != declared_status:
            if expected_delivery == "development-only":
                errors.append(
                    f"body status line declares {raw_status!r} ({normalized}) for development-only "
                    f"plugin; expected {declared_status!r}"
                )
            else:
                errors.append(
                    f"body status line {raw_status!r} ({normalized}) conflicts with front matter "
                    f"status={metadata.get('status', expected_status)!r}"
                )

    if expected_delivery == "development-only":
        patterns = (
            DEV_ONLY_BUNDLED_OR_MARKET_PATTERNS + LOCALIZED_DEV_ONLY_BUNDLED_OR_MARKET_PATTERNS
            if localized
            else DEV_ONLY_BUNDLED_OR_MARKET_PATTERNS
        )
        scopes: list[tuple[str, str]] = (
            [("localized body", _strip_markdown_emphasis(active_body))]
            if localized
            else [
                (heading, _strip_markdown_emphasis(_extract_h2_section(body, heading)))
                for heading in DEV_ONLY_CHECKED_SECTIONS
            ]
        )
        for scope_label, section_prose in scopes:
            if not section_prose:
                continue
            for sentence in SENTENCE_SPLIT_RE.split(section_prose):
                sentence = sentence.strip()
                if not sentence or _has_negation(sentence, localized):
                    continue
                for label, pattern in patterns:
                    if pattern.search(sentence):
                        errors.append(
                            f"{scope_label} claims {label} for a development-only plugin: {sentence!r}"
                        )
                        break
    return errors


def validate_primary_readme(
    module: Path,
    descriptor: dict[str, object],
    expected_role: tuple[str, str, str],
) -> list[str]:
    errors: list[str] = []
    readme = module / PRIMARY_README
    if not readme.is_file():
        return [f"{PRIMARY_README} is missing"]
    try:
        text = readme.read_text(encoding="utf-8", errors="strict")
    except UnicodeError:
        return [f"{PRIMARY_README} is not valid UTF-8"]
    try:
        metadata = parse_front_matter(readme, text)
    except ValueError as failure:
        return [str(failure)]

    expect(metadata["turboismReadmeSchema"], "1", "turboismReadmeSchema", errors)
    expect(metadata["pluginId"], descriptor["id"], "pluginId", errors)
    documented_version = metadata["version"]
    errors.extend(documented_version_errors(documented_version, descriptor["version"]))
    errors.extend(check_table_version(text, descriptor["version"]))
    errors.extend(check_encoding_and_mojibake(text))
    errors.extend(check_stale_cubism_ranges(text))
    expect(metadata["category"], descriptor["category"], "category", errors)
    expect(metadata["tags"], ", ".join(descriptor["tags"]), "tags", errors)
    expect(metadata["turboismApi"], descriptor["turboismApi"], "turboismApi", errors)
    expect(
        metadata["requiresCubism"],
        str(descriptor["environment"]["requiresCubism"]).lower(),
        "requiresCubism",
        errors,
    )
    expect(metadata["interface"], descriptor["environment"]["ui"], "interface", errors)

    if metadata["kind"] not in ALLOWED_KIND:
        errors.append(f"unsupported kind: {metadata['kind']}")
    if metadata["status"] not in ALLOWED_STATUS:
        errors.append(f"unsupported status: {metadata['status']}")
    if metadata["delivery"] not in ALLOWED_DELIVERY:
        errors.append(f"unsupported delivery: {metadata['delivery']}")
    actual_role = (metadata["kind"], metadata["status"], metadata["delivery"])
    if actual_role != expected_role:
        errors.append(f"kind/status/delivery={actual_role!r}; expected {expected_role!r}")
    errors.extend(check_body_role_consistency(text, metadata, expected_role))

    positions: list[int] = []
    for heading in PRIMARY_HEADINGS:
        pattern = (
            rf"^{re.escape(heading)}(?: minimization)?$"
            if heading in MINIMIZATION_HEADINGS
            else rf"^{re.escape(heading)}$"
        )
        matches = list(re.finditer(pattern, text, re.MULTILINE))
        count = len(matches)
        if count != 1:
            errors.append(f"heading {heading!r} occurs {count} times")
        positions.append(matches[0].start() if matches else -1)
    if all(position >= 0 for position in positions) and positions != sorted(positions):
        errors.append("required headings are out of order")

    if not re.search(rf"^# {re.escape(descriptor['name'])}$", text, re.MULTILINE):
        errors.append("title does not match descriptor name")
    for placeholder in PLACEHOLDERS:
        if placeholder.lower() in text.lower():
            errors.append(f"placeholder text remains: {placeholder}")

    for permission in descriptor["permissions"]:
        token = f"`{permission['id']}`"
        if text.count(token) != 1:
            errors.append(f"permission {token} must appear exactly once")
    errors.extend(check_permission_inventory(text, descriptor))
    errors.extend(check_readonly_permission_consistency(text, descriptor))
    errors.extend(check_banned_polling_claims(text, descriptor))
    for capability in descriptor["capabilities"]:
        token = f"`{capability}`"
        if text.count(token) != 1:
            errors.append(f"capability {token} must appear exactly once")
    if not descriptor["permissions"]:
        if not re.search(r"The manifest declares no permissions\.", text):
            errors.append("empty permission inventory is not stated")
    if not descriptor["capabilities"]:
        if not re.search(r"No capabilities are declared in the plugin manifest\.", text):
            errors.append("empty capability inventory is not stated")

    plugin_version = documented_version
    if "## Changelog" in text:
        pattern = rf"^###\s+\[?{re.escape(plugin_version)}\]?"
        if not re.search(pattern, text, re.MULTILINE):
            errors.append(
                f"changelog does not contain entry for documented version {plugin_version}"
            )
    return errors


def store_candidate_module_names() -> set[str]:
    rosters = [RELEASE_PLUGINS]
    if MARKET_PLUGINS.is_file():
        rosters.append(MARKET_PLUGINS)
    names: set[str] = set()
    for roster in rosters:
        for line in roster.read_text(encoding="utf-8").splitlines():
            project = line.strip()
            if project and not project.startswith("#"):
                names.add(project.removeprefix(":plugins:"))
    return names


def validate_module(module: Path) -> list[tuple[str, str]]:
    descriptor = read_json(module / DESCRIPTOR)
    store_candidates = store_candidate_module_names()
    expected_role = (
        ("core", "built-in", "bundled")
        if module.name == "core"
        else ("feature", "preview", "store-candidate")
        if module.name in store_candidates
        else ("demo", "development", "development-only")
        if module.name == "demo"
        else ("feature", "development", "development-only")
    )
    failures = [
        (PRIMARY_README, error)
        for error in validate_primary_readme(module, descriptor, expected_role)
    ]
    failures.extend(
        (filename, error)
        for filename in LOCALIZED_READMES
        for error in validate_localized_readme(module, filename, descriptor, expected_role)
    )
    return failures


def official_modules() -> list[Path]:
    store_candidates = store_candidate_module_names()
    official: list[Path] = [
        PLUGINS / name for name in sorted(store_candidates) if (PLUGINS / name).is_dir()
    ]
    all_modules = sorted(
        descriptor.parent.parent.parent.parent.parent.parent
        for descriptor in PLUGINS.glob("*/src/main/resources/META-INF/turboism/plugin.json")
    )
    official_names = {module.name for module in official}
    return official + [module for module in all_modules if module.name not in official_names]


def main() -> int:
    try:
        modules = official_modules()
    except (OSError, ValueError) as failure:
        print(f"First-party plugin README check failed: {failure}", file=sys.stderr)
        return 1
    if not modules:
        print(
            "First-party plugin README check failed: release allowlist is empty.", file=sys.stderr
        )
        return 1
    failures: list[str] = []
    for module in modules:
        if not (module / DESCRIPTOR).is_file():
            failures.append(f"plugins/{module.name}: official descriptor is missing")
            continue
        for filename, error in validate_module(module):
            failures.append(f"plugins/{module.name}/{filename}: {error}")
    if failures:
        print("First-party plugin README check failed:", file=sys.stderr)
        for failure in failures:
            print(f"- {failure}", file=sys.stderr)
        return 1
    print(
        f"PASS: {len(modules)} first-party plugins have a valid primary README (translations optional)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
