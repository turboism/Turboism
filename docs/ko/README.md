[English](../en/README.md) / [简体中文](../zh/README.md) / [日本語](../ja/README.md) / [한국어](../ko/README.md)

# Turboism

[![CI 상태](https://img.shields.io/github/actions/workflow/status/turboism/Turboism/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/turboism/Turboism/actions/workflows/ci.yml)
[![최신 릴리스](https://img.shields.io/github/v/release/turboism/Turboism?include_prereleases&sort=semver&style=flat-square&label=release)](https://github.com/turboism/Turboism/releases)
[![라이선스: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue?style=flat-square)](../../LICENSE)
[![플랫폼: Windows x64](https://img.shields.io/badge/platform-Windows%20x64-0078D6?style=flat-square)](#플랫폼-지원)
[![Cubism Editor 5.0-5.3](https://img.shields.io/badge/Cubism%20Editor-5.0%20--%205.3-31A8FF?style=flat-square)](#cubism-지원-현황)
[![ACP v1](https://img.shields.io/badge/ACP-v1-6E56CF?style=flat-square)](../../plugins/acp/README_ko.md)
[![MCP 서버](https://img.shields.io/badge/MCP-server-6E56CF?style=flat-square&logo=modelcontextprotocol&logoColor=white)](../../plugins/mcp/README_ko.md)
[![Discord](https://img.shields.io/badge/Discord-join-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/bect4anknH)
[![QQ 그룹](https://img.shields.io/badge/QQ-726739398-1EBAFC?style=flat-square&logo=qq&logoColor=white)](#커뮤니티)

<p align="center">
  <img src="../assets/readme/Turboism-loading-beta.gif" alt="Turboism 베타 시작 화면" width="428" height="135">
</p>

## 면책 조항

Turboism은 독립적인 서드파티 프로젝트이며 Live2D Inc.와 제휴·보증·후원 관계가 없는 비공식 프로젝트입니다(Live2D, Cubism 및 관련 상표는 Live2D Inc. 또는 각 권리자에게 있습니다).

Turboism은 Cubism Editor를 배포하지 않으며, 라이선스 검증 우회, 제한 기능 해제 등 보유한 Cubism 라이선스 범위를 넘는 권한 획득이나 사용을 돕지 않습니다. 정식 라이선스를 보유한 Cubism Editor를 별도로 설치해야 합니다.

본 소프트웨어는 [AGPL-3.0-only](../../LICENSE)에 따라 **있는 그대로** 제공됩니다. 설치 전에 [EULA](EULA.md)를 확인하고 프로젝트 파일을 별도로 백업해 주세요.

## 소개

Turboism은 **Live2D Cubism Editor**를 위한 Windows 중심의 런타임 확장 도구이자 플러그인 프레임워크입니다. Java Agent와 공개 SDK를 기반으로 파라미터·메시 도구, PSD 유틸리티, 팔레트 확장, 로컬 자동화 등 모델링 작업 흐름을 확장합니다(사용 가능한 기능은 설치된 플러그인과 Editor 버전에 따라 달라집니다).

## 스크린샷

<p align="center">
  <img src="../assets/readme/Turboism-sidebar.gif" alt="Live2D Cubism Editor 사이드바에 표시된 Turboism 패널" width="49%">
  <img src="../assets/readme/performance-opt.png" alt="최적화 프리셋과 Python 런타임 상태가 표시된 Turboism 설정 성능 탭" width="49%">
  <br>
  <img src="../assets/readme/plugin-market.png" alt="플러그인 상세 정보를 표시한 Turboism 플러그인 마켓" width="49%">
  <img src="../assets/readme/recent-board-and-worktime.png" alt="Cubism Editor의 최근 파일 보드" width="49%">
</p>

## 현재 기능

### 프레임워크

- **성능 조정** — 설정 → 성능에서 JVM 프로필을 선택하고 렌더링, 모델 로딩, 메시 편집, 디포머 드래그, 텍스처 아틀라스 조작 및 내보내기를 최적화할 수 있습니다.
- **플러그인 및 업데이트** — 마켓에서 플러그인을 설치하거나 업데이트하고 비활성화할 수 있습니다. Turboism은 서명, 권한, SDK 및 Editor 호환성을 확인합니다. 서명 검증을 마친 프레임워크 업데이트는 다음에 Turboism으로 실행할 때 적용됩니다.
- **작업 공간 및 개발 도구** — Turboism 메뉴에서 설정, 단축키 및 진단 도구를 열 수 있습니다. 개발자는 Java SDK(`dev.turboism:sdk`)를 사용하거나 별도 프로세스에서 Python SDK(`turboism-sdk`)를 실행할 수 있습니다.

### 퍼스트파티 플러그인

표준 패키지에는 **퍼스트파티 플러그인 44개**가 포함됩니다. 이 플러그인들은 플러그인 마켓에서도 독립적으로 배포됩니다. 버전 요구 사항과 실제 환경 테스트 결과는 [플러그인 호환성 매트릭스](../../compatibility/cubism/plugins_ko.md)를 참고하세요.

| 용도 | 기본 제공 플러그인 |
| --- | --- |
| 메시 정점 배치, 삼각 분할 및 브러시 선택 | `turbo-mesh`, `geometric-mesh-layout`, `selection-brush` |
| 아트메시와 디포머 미러링, 행과 열 변형, 일괄 이름 변경 및 제자리 붙여넣기 | `artmesh-mirror`, `mesh-edit-mirror-axis-enhance`, `mirror-relation`, `boundingbox-warp-mirror`, `warp-deformer-alt-symmetry`, `warp-row-column-deform`, `deformer-batch-rename`, `paste-in-place` |
| 파라미터 일괄 전송 및 동기화, 물리 연산 설정·녹화 및 연속 이미지 가져오기 | `parameter-batch-transfer`, `parameter-sync`, `physics-editor-group-batch`, `physics-gif-recorder`, `physics-runtime-parameter-monitor`, `frame-animation-import` |
| 외부 PSD 편집, 여러 PSD에서 클리핑 마스크 가져오기 및 GLB, glTF, OBJ 모델 가져오기 | `external-psd-edit`, `psd-clip-mask-import`, `model-import-3d` |
| 텍스처 아틀라스 배치 및 공간 사용률 확인 | `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `atlas-bitmask-nesting`, `atlas-folder-layout`, `texture-atlas-stats` |
| 패널·플라이아웃 설정, 명령 검색(`Ctrl+K`) 및 메인 뷰에서 IME 입력 차단 | `ui-theme`, `command-palette`, `main-view-ime-lock`, `cubism-tab-filter`, `palette-flyout`, `palette-label-style`, `scene-palette-enhancer` |
| 최근 프로젝트 다시 열기, 실행 취소 기록, 마스크, 성능 및 작업 시간 확인 | `recent-project-board`, `recent-preview`, `history-panel`, `clipmask-viewer`, `perf-stats`, `project-work-time` |
| WebDAV 백업 및 보호 내보내기 | `webdav-backup`, `protected-export` |
| 로컬 MCP 서버를 통한 편집 자동화 및 ACP 에이전트와의 대화 | `mcp`, `acp` |
| 자유 각도 모델링 가이드 및 매개변수 오편집 방지 잠금 | `modeling-guide`, `parameter-lock` |

### GraalVM 및 Python SDK

#### JVM 런타임

Cubism은 기본적으로 내장 Java를 사용합니다. 다른 Java 런타임인 GraalVM으로 전환하면 복잡한 모델을 편집할 때 프레임 속도가 향상될 수 있습니다.

설정 → 성능에서 **GraalVM**을 선택하세요. Windows x64에서는 Turboism 전용 GraalVM을 설치하거나 기존 설치 경로를 지정할 수 있습니다. Turboism을 통해 Cubism을 다시 시작하면 설정이 적용됩니다.

#### Python SDK 및 스크립트

Python SDK(`turboism-sdk`, `:sdk`에서 자동 생성)를 사용하면 `.pyi` 타입 힌트, 지연 커밋 `authoring_transaction(...)` 배치, 공유 메모리 제로카피 전송을 지원하는 Python 3.10+로 Cubism 작업을 자동화할 수 있습니다. Turboism은 별도 프로세스에서 Python 워커를 실행하고 모든 SDK 호출의 권한을 확인합니다.

설정 → 성능에서 Python 3.10+ 상태를 확인할 수 있습니다. 플러그인 개발자는 Turboism의 `scripts/` 아래에 하위 폴더를 만들고 `script.json`(`"language": "py"`)과 `main.py`를 넣은 뒤 `context.scripts().run(...)`에서 스크립트 ID를 지정해 실행하세요.

## 플랫폼 지원

- **Windows (x64)** — 주요 지원 플랫폼입니다. EXE 설치 프로그램 또는 포터블 ZIP을 사용할 수 있습니다.
- **Linux** — 개발자는 Proton(Wine)을 통해 Cubism 동작을 검증합니다. Linux 네이티브 설치 프로그램은 제공하지 않습니다.
- **macOS** — macOS용 ZIP은 동작을 검증하지 않은 미리 보기 버전입니다. 테스트 결과를 [GitHub Issues](https://github.com/turboism/Turboism/issues)에 공유해 주세요.

## Cubism 지원 현황

| Cubism Editor | 주요 기능 및 제한 사항 |
| --- | --- |
| 5.0.00 – 5.0.06 | 애니메이션 기능을 일부 지원합니다. Turboism에서 자동 백업, 메시 형상 읽기 및 보호 내보내기를 사용할 수 없습니다. |
| 5.1.00 – 5.1.03 | 자동 백업, 자동 흔들림 데이터 읽기 및 보호 내보내기를 지원합니다. Edit API 브리지는 5.1.02부터 사용할 수 있습니다. |
| 5.2.00 – 5.2.03 | `turbo-mesh`, 모델링 선택 브러시, 타임라인 편집 및 다각형 기반 아틀라스 배치를 지원합니다. |
| 5.3.00 – 5.3.04 | 파츠 인스펙터 속성과 불투명도를 편집할 수 있습니다. MOC 내보내기 설정은 읽을 수 있지만 표시 정보는 읽을 수 없습니다. |
| 5.3.05 | MOC 내보내기 표시 정보 읽기를 포함한 모든 기능 그룹을 사용할 수 있습니다. |

Turboism은 표에 나열한 **Editor 버전 21개**만 지원하며 지원하지 않는 기능을 비활성화합니다. API별 지원 범위는 [기능 매트릭스](../../compatibility/cubism/capabilities_ko.md)를 참고하세요. 실제 환경 테스트 범위는 플러그인마다 다릅니다.

## 설치

먼저 Cubism Editor를 종료하고 프로젝트를 백업한 뒤, [최신 GitHub Release](https://github.com/turboism/Turboism/releases/latest)에서 패키지를 내려받으세요. 표준 패키지에는 모든 공식 플러그인이 포함됩니다.

현재 설치 파일에는 코드 서명이 없으므로 실행 전 `.sha256` 파일로 무결성을 확인하는 것을 권장합니다:

```powershell
Get-FileHash ".\TurboismInstaller-<version>.exe" -Algorithm SHA256
```

### EXE 설치 프로그램 (Windows 권장)

`TurboismInstaller-<version>.exe`를 실행해 마법사 안내에 따라 설치하세요(설치 화면은 영어, 중국어 간체, 일본어, 한국어 지원 / 실행 시 언어는 `config.json`에서 설정). Cubism 공식 실행 `.bat` 연동은 기본으로 선택되며 제거 시 원본이 자동 복원되고, 업그레이드 시 기존 `disabledPlugins` 설정이 유지됩니다. 설치 후 생성된 Turboism 바로 가기로 실행하세요.

### ZIP (포터블)

1. `turboism-<version>.zip`을 Cubism 설치 폴더가 아닌 별도 폴더에 압축 해제합니다.
2. 설정 도구를 실행해 사용할 Cubism 설치 경로와 플러그인을 선택합니다:
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File ".\configure_turboism.ps1"
   ```
3. 생성된 바로 가기 또는 해당 폴더의 `launch-cubism-turboism.bat`으로 Cubism을 실행합니다.

## 개발

### 플러그인 개발

플러그인을 개발할 때는 Turboism 저장소를 클론하거나 빌드할 필요 없이 **JDK 17 이상**만 있으면 됩니다:

1. [플러그인 템플릿](https://github.com/turboism/turboism-plugin-template)에서 프로젝트를 생성한 뒤 `./scripts/setup.sh`(Windows는 `.\scripts\setup.ps1`)를 실행해 `turboism-sdk-<version>.jar`와 `turboism-event-processor-<version>.jar`를 내려받아 검증하거나, 직접 `libs/` 폴더에 넣으세요.
2. `./gradlew build`(Windows는 `gradlew.bat build`)로 빌드합니다.

이 저장소 내부에서 테스트할 때는 [데모 플러그인](../../plugins/demo/README.md)([build.gradle.kts](../../plugins/demo/build.gradle.kts), [plugin.json](../../plugins/demo/src/main/resources/META-INF/turboism/plugin.json))을 참고해 다음 명령으로 빌드할 수 있습니다:

```bash
./gradlew :plugins:demo:test :plugins:demo:jar
```

> 참고: `plugins:demo`는 개발 전용이며 릴리스 패키지에 포함되지 않습니다. 플러그인은 `:sdk`(`dev.turboism:sdk`)만 `compileOnly`로 의존해야 하며 SDK를 JAR에 포함하거나 런타임 내부 구현 및 `com.live2d.*`에 직접 의존해서는 안 됩니다. 수명 주기·권한 규칙은 [플러그인 개발 가이드](../../sdk/plugin-author-guide.md)를 확인하세요.

### 프레임워크 개발

**Git**과 **JDK 17**이 필요합니다(저장소 내 `./gradlew`, Windows는 `gradlew.bat` 사용):

```bash
git clone https://github.com/turboism/Turboism.git
cd Turboism
./gradlew devCheck
```

- **개발 및 검증 환경**: **Windows x64**에서는 네이티브 Cubism 호스트 검증을 직접 실행할 수 있으며, **Linux**에서는 Xvfb 환경의 헤드리스 Gradle·단위 테스트 및 Proton(Wine) 기반 Cubism 호스트 검증을 지원합니다.
- **로컬 SDK 연동 테스트**: 외부 플러그인 프로젝트에서 로컬 수정 사항을 확인하려면 SDK와 `@SubscribeEvent` 애너테이션 프로세서를 `~/.m2`에 게시할 수 있습니다:
  ```bash
  ./gradlew :sdk:publishToMavenLocal :event-processor:publishToMavenLocal
  ```
- 모듈 경계, 트랜잭션, 검증 게이트는 [아키텍처 문서](../architecture/ARCHITECTURE.md)를 참고하세요.

## 문서

- [사용자 및 개발자 문서](https://docs.turboism.dev)
- [아키텍처](../architecture/ARCHITECTURE.md) · [로드맵](../ROADMAP.md)
- [SDK API 계약](../../sdk/api-contracts/) · [현재 공개 SDK 표면](../../sdk/api-contracts/current.txt)
- [플러그인 개발 가이드](../../sdk/plugin-author-guide.md) · [Java 플러그인 템플릿](https://github.com/turboism/turboism-plugin-template) · [Python 플러그인 템플릿](https://github.com/turboism/turboism-python-plugin-template) · [데모 플러그인](../../plugins/demo/README.md)
- [릴리스 절차](../RELEASING.md) · [변경 기록](CHANGELOG.md)

## 커뮤니티

- **Discord** — 지원 요청 및 프레임워크·플러그인 관련 논의: https://discord.gg/bect4anknH
- **QQ 그룹** — `726739398` (QQ를 사용하는 커뮤니티 구성원용).
- **피드백** — 버그 보고와 기능 요청에 필요한 정보는 [피드백 및 요청](https://turboism.dev/docs/ko/report-a-bug)을 참고하세요.

## 라이선스

Copyright © 2026 Turboism Contributors. 본 프로젝트는 [AGPL-3.0-only](../../LICENSE)로 배포되며 타사 구성 요소에는 각자의 라이선스가 적용됩니다.
