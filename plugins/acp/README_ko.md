---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.acp
version: 0.68.40
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: automation, acp, agent
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism ACP

> **Turboism 공식 플러그인** · **상태: 프리뷰**

에이전트 대화 창과 설정 창을 엽니다. Agent Client Protocol을 통해 사용자가 설치한 ACP v1 호환 에이전트를 구동하고, 자격 증명이 없는 stdio 브리지를 통해 로컬 Turboism MCP 서버를 연결합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.40` |
| 플러그인 ID | `dev.turboism.plugin.acp` |
| 카테고리 | `integration` |
| 태그 | automation, acp, agent |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | 프로젝트 라이선스 |

### 네이티브 CLI 및 로컬 세션

- 번들 어댑터는 원본 `claude`, `codex`, `pi` CLI에 직접 연결됩니다. 플러그인에는 Pi용 Turboism MCP 확장이 포함되어 있습니다. [Paseo 프로바이더 설계](https://paseo.sh/docs/providers.md)
- Antigravity는 `agy acp`를 사용하며 독립 실행형 `agy-acp` 어댑터를 지원합니다. DeepSeek Harness는 `dsh --profile acp`를 사용합니다.
- 하네스 선택기는 사용 가능한 연결을 표시하며, 권한 모드를 포함해 지원되지 않는 옵션은 숨겨집니다.
- 작성기에서 다른 에이전트를 선택하면 같은 대화를 이어서 진행할 수 있습니다. 별도 대화를 시작하려면 **새 대화(New)**를 선택하십시오.
- ACP는 각 에이전트, 실행 명령, 프로토콜, 작업 디렉터리별로 네이티브 세션 ID와 히스토리 위치를 유지합니다.
- 에이전트를 전환하면 ACP가 다음 프롬프트에 누락된 메시지, 도구 결과, 첨부 파일 이름을 자동으로 포함하여 전달합니다(첨부 바이트는 생략).
- 저장된 대화는 오프라인에서도 탐색할 수 있으며, 각 에이전트에 연결할 때 이전 로컬 인덱스를 가져옵니다.
- 사용자 정의 명령은 계속 ACP를 사용하며, 원본 CLI는 해당 내장 하네스 항목을 통해 선택합니다.

## 기능 개요

- 두 개의 Swing 창을 엽니다: **Agent**(대화 창)와 **Agent Settings**(설정 창).
- Claude Code, Codex, Pi는 네이티브 어댑터로 실행하며, Gemini CLI, OpenCode, Devin CLI, Antigravity, DeepSeek Harness 및 사용자 정의 명령은 ACP를 사용합니다.
- ACP v1 계약에 따라 `initialize`, `authenticate`, `session/new`, `session/load`, `session/resume`, `session/prompt`, `session/cancel`, `session/close`, `session/list`, `session/update`, `session/request_permission`, `session/set_config_option`, `logout`을 구동합니다.
- 에이전트가 Cubism 도구를 사용할 수 있도록 Turboism MCP 서버를 ACP stdio MCP 서버로 연결합니다. HTTP 엔드포인트는 HTTP MCP만 지원하는 에이전트용 읽기 전용 폴백으로 유지됩니다.
- Java 플러그인, Python 플러그인, Python 스크립트를 위한 **플러그인 만들기**, **플러그인 설치 및 활성화**, **플러그인 제출** 빠른 명령과 공식 문서·Python SDK·패키징·제출 마법사 링크를 제공합니다.
- `PATH` 및 일반 설치 경로에서 에이전트 실행 파일을 탐지하고 최소한의 플러그인 상태(선택 에이전트, 사용자 정의 명령, 영구 세션 ID, 초기 지침)를 저장합니다.
- 턴마다 이벤트 기반으로 네이티브 Undo 체크포인트를 기록하여(부분 쓰기가 발생한 취소·실패 턴 포함) 해당 턴에서 추가된 모델 단계 수를 확인하고 한 번의 클릭으로 턴 전체를 롤백하거나 다시 실행할 수 있습니다. 체크포인트는 기본 문서의 네이티브 Undo 스택(`CubismHistory.snapshot()`)만 다루며 독립 하위 편집기의 `UndoManager` 인스턴스는 포함하지 않습니다. 저장된 대화 로그에는 읽기 전용 단계 요약만 보관합니다.

## 요구 사항 및 호환성

- Turboism SDK API 범위 `[0.70.20,)`.
- `PATH`에서 접근 가능하거나 **에이전트 관리…**에 사용자 정의 명령으로 구성된 ACP v1 호환 에이전트 실행 파일.
- MCP 도구 접근이 필요할 때 번들된 `dev.turboism.plugin.mcp` 플러그인이 로컬 Turboism MCP 서버를 제공합니다.
- 설치된 Cubism Editor 호스트가 필요하며 단독 미리보기에서는 실행되지 않습니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

- 이 플러그인은 Turboism에 기본 포함되어 기본적으로 활성화되며 **플러그인 마켓(Plugin Market)**에도 게시됩니다.
- 작성기에서 에이전트를 선택하거나 **에이전트 관리…**에서 사용자 정의 명령을 설정하십시오.

## 사용 방법

1. 메인 도구 모음에서 **Agent**를 엽니다.
2. 작성기에서 에이전트를 선택하면 즉시 연결됩니다. 실행 파일 탐지, 로그인/로그아웃, 사용자 정의 명령, 재연결은 같은 메뉴의 **에이전트 관리…**를 사용하십시오.
3. 작성기에서 모델과 추론 강도를 선택합니다. 상단 스위치로 프로젝트 접근 권한을 제어합니다: 녹색 **읽기(Read)**는 ACP 브리지를 통한 편집을 차단하고, 주황색 **쓰기(Write)**는 파라미터 바인딩 등 편집을 허용합니다. 선택은 세션 간 유지됩니다.
4. **+** 버튼으로 파일이나 이미지를 선택하거나 Ctrl/Cmd+V로 클립보드 이미지/파일을 붙여넣을 수 있습니다. 전송 전 첨부 칩을 검토·제거할 수 있으며 첨부 전용 프롬프트도 지원합니다.
5. **Read/Write** 옆 메뉴에서 에이전트가 승인을 요청할 시점을 선택합니다. 로그인과 초기 지침은 설정 창을 열고, 가이드는 상태 표시줄이나 설정 하단의 **가이드**에서 다시 열 수 있습니다.
6. **빠른 명령**으로 일반적인 모델링 작업이나 **플러그인 만들기**, **플러그인 설치 및 활성화**, **플러그인 제출** 워크플로우를 바로 시작할 수 있습니다.

### 플러그인 작성, 활성화 및 업로드

- **ACP로 작성**: **플러그인 만들기**를 사용하거나 에이전트에게 직접 요청합니다. 에이전트는 `turboism://guides/plugin-development`를 읽고 공식 문서와 공개 SDK에 따라 로컬 프로젝트 폴더에 파일을 작성합니다. Java 플러그인은 `compileOnly`로 `dev.turboism:sdk`를 참조하며, Python 플러그인·스크립트는 Python 3.10+와 `turboism-sdk`를 사용합니다.
- **Python 매니페스트**: Python 플러그인은 `"schemaVersion": 3`(`3`–`5` 지원, 기본값 `3`; 레거시 `2`도 지원 중단 경고와 함께 허용), `"language": "py"`, 상대 경로 `entry` 파일 또는 `entry: "file.py:Symbol"`을 포함한 `plugin.json`을 사용하며, Python 스크립트는 `<turboism.home>/scripts/<script-dir>/` 아래 `"schemaVersion": 2`의 `script.json`을 사용합니다.
- **패키징 및 활성화**: Java 플러그인은 JAR, Python 플러그인은 ZIP으로 패키징한 뒤 **Turboism → 플러그인 관리… → 설치**에서 설치합니다. `hotReload`를 선언한 플러그인은 즉시 적용되며 그 외 플러그인은 Cubism 재시작이 필요합니다.
- **제출 및 승인 경계**: **플러그인 제출**로 사전 검사를 실행한 뒤 [플러그인 디렉터리 제출 페이지](https://turboism.dev/plugins/submit)에 업로드할 수 있습니다. 에이전트는 프로젝트 외부 쓰기, 로컬 플러그인 활성화, 외부 서비스 업로드 전에 반드시 사용자 승인을 요청해야 하며, ACP는 브라우저 로그인의 GitHub 자격 증명을 절대 수신하지 않습니다.

### 이미지 및 파일

- ACP는 기본적으로 도구 결과를 접어서 표시합니다. 활동 요약을 펼쳐 도구를 선택하면 출력과 이미지를 볼 수 있습니다.
- 프롬프트당 최대 8개 첨부, 총 4 MiB까지 지원하며 이미지 미리보기는 2,000만 원본 픽셀 한도 내에서 560×320에 맞춰 축소됩니다.
- 선택한 콘텐츠는 로컬에서 실행된 에이전트 프로세스로 전달되며, 플러그인 설정에 첨부 파일은 저장되지 않습니다.

### MCP 연결

- MCP 서버가 stdio 실행 디스크립터를 게시하면 세션이 `{name:"turboism", command, args, env:[]}`를 연결하고 브리지가 저장된 Bearer 토큰을 자체적으로 추가하여 읽기·쓰기 도구를 모두 사용할 수 있습니다.
- HTTP 401이 발생하면 stdio 브리지는 토큰이 변경된 경우에만 한 번 재시도하며, 실패 시 읽기 전용으로 임의 강등하지 않고 인증 오류를 보고합니다.
- HTTP 엔드포인트만 사용 가능한 경우 읽기 전용 형태로만 연결됩니다.

### 연결되었으나 응답이 없는 경우

"연결됨"은 ACP 핸드셰이크 완료를 의미합니다. 에이전트가 텍스트, 사고, 이미지, 도구 이벤트 없이 `end_turn`을 반환하면 플러그인은 "완료됨" 대신 빈 응답을 보고합니다. 선택한 모델, 프로바이더 자격 증명, 에이전트 로그를 확인하십시오. OpenCode 1.15.13에서는 인증 실패가 `end_turn`으로 가려질 수 있으므로 1.18.4 이상으로 업데이트하는 것을 권장합니다.

## 기능

| 기능 | 사용자 효과 |
|---|---|
| `automation.agent.acp` | Agent Client Protocol v1을 통해 사용자가 설치한 ACP 호환 에이전트를 연결합니다. |
| `cubism.editor-history.move` | 턴 체크포인트 롤백 또는 다시 실행 시 활성 문서의 네이티브 Undo 커서를 이동합니다. |
| `cubism.editor-history.read` | 턴별 체크포인트를 기록하고 검증하기 위해 활성 문서의 네이티브 Undo 이력 스냅샷을 읽습니다. |
| `mcp.client` | 자격 증명이 없는 stdio 브리지(및 HTTP 읽기 전용 폴백)를 통해 로컬 Turboism MCP 서버를 에이전트 세션에 연결합니다. |
| `ui.window` | 에이전트 대화 창과 에이전트 설정 창을 엽니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.action.register` | `application` | 에이전트 창을 여는 액션을 등록합니다. |
| `turboism.ui.toolbar.main.contribute` | `application` | 메인 도구 모음의 Turboism 홈 옆에 Agent 버튼을 추가합니다. |
| `turboism.config.plugin.read` | `application` | 선택한 에이전트 ID, 사용자 정의 명령, 영구 세션 ID, 초기 지침을 복원합니다. |
| `turboism.config.plugin.write` | `application` | 플러그인 소유 상태를 저장합니다(에이전트 자격 증명과 MCP 인증 정보는 저장하지 않음). |
| `turboism.file.read` | `application` | `PATH` 및 일반 설치 디렉터리에서 사용자 설치 에이전트 실행 파일을 탐지합니다. |
| `turboism.file.write` | `application` | 로컬 세션 인덱스, 네이티브 Pi 세션 및 임시 MCP 설정/확장 파일을 저장합니다. |
| `turboism.process.run` | `application` | 선택한 에이전트 실행 파일을 실행하고 감독합니다. |
| `turboism.mcp.connection.read` | `application` | 자격 증명이 없는 stdio 실행 디스크립터를 포함한 현재 MCP 연결 스냅샷을 읽고 엔드포인트 변경을 구독합니다. |
| `turboism.event.subscribe` | `application` | 활성 프로젝트, 문서 및 네이티브 Undo 이력 수명 주기 이벤트를 구독하여 대상 프로젝트 레이블과 턴 체크포인트를 최신 상태로 유지합니다. |
| `turboism.cubism.project.read` | `application` | 에이전트 창 상단에 표시할 활성 Cubism 프로젝트 및 문서 이름을 읽습니다. |
| `turboism.cubism.model.observe` | `application` | 모델 설정 완료 및 네이티브 Undo 이력 수명 주기 이벤트를 관찰하여 폴링 없이 Target SDK 선택기와 턴 체크포인트를 갱신합니다. |
| `turboism.cubism.model.read` | `application` | 활성 Cubism 모델의 Target SDK 버전, 호스트 지원 대상 버전 및 턴 체크포인트용 네이티브 Undo 이력 스냅샷을 읽습니다. |
| `turboism.cubism.model.write` | `application` | 사용자가 ACP에서 Target SDK를 변경할 때 활성 모델의 Target SDK 버전을 갱신하고, 턴 체크포인트를 롤백하거나 다시 실행할 때 네이티브 Undo 커서를 이동합니다. |

## 개인정보 및 데이터

- ACP는 상태 디렉터리의 `conversations/<id>/` 아래에 대화 파일을 평문으로 저장합니다(`metadata.json`, `messages.jsonl`). 도구 결과에 민감한 데이터가 포함될 수 있으므로 프로젝트 파일과 동일하게 보호하십시오.
- 사고 이벤트, 원시 도구 입력, 첨부 바이트는 아카이브에서 제외됩니다.
- MCP Bearer 토큰은 ACP 페이로드, 명령줄 인자, 환경 변수, UI 텍스트, 로그 메시지에 절대 노출되지 않습니다.
- 프롬프트와 대화 내용은 로컬에서 실행된 에이전트 프로세스로만 전달됩니다.

## 상태 및 제한 사항

- 프리뷰 플러그인으로, 릴리스 간 인터페이스와 저장 상태 형식이 변경될 수 있습니다.
- 영구 세션, 모델 선택기, 모드 등 에이전트 측 기능은 각 에이전트가 광고하는 기능에 따라 달라집니다.

## 문제 해결

- **"실행 파일을 찾을 수 없음"으로 연결 실패**: **에이전트 관리…**에서 사용자 정의 명령을 설정하거나 지원 에이전트를 `PATH`에 설치하십시오.
- **"에이전트 로그인 필요"**: **로그인…**을 눌러 인증을 완료한 뒤 다시 연결하십시오.
- **DeepSeek Harness 모델 자격 증명 누락**: DeepSeek Harness에서 프로바이더를 구성한 뒤 **에이전트 관리…**에서 재연결하십시오.
- **세션에서 Cubism 도구를 사용할 수 없음**: `dev.turboism.plugin.mcp` 플러그인이 활성화되어 시작되었는지 확인하십시오.
- **세션을 불러올 수 없음**: 저장된 영구 세션이 만료되었을 수 있으며 플러그인이 자동으로 새 세션으로 폴백합니다.

## 변경 이력

### 0.68.40

- 인라인 `/` 슬래시 자동 완성을 개선하여 Agent·로컬·빠른 명령 통합 카탈로그에서 대소문자 구분 없는 퍼지 매칭, ACP 명령 설명 및 입력 힌트 표시, 초안 중간 토큰 부분 치환, `<...>` 플레이스홀더 자동 선택을 지원합니다.
- 빠른 명령 대화상자에 실시간 검색과 **삽입** 버튼을 추가하고, 저장/삭제 시 인라인 자동 완성 목록을 즉시 갱신하며, 유휴 상태에서 첨부 파일이 있을 때도 빠른 명령을 전송할 수 있도록 개선했습니다.

### 0.68.39

- 컨텍스트 메뉴나 왼쪽 스와이프로 세션을 삭제하기 전에 확인 대화상자를 표시하며, 고정된 세션에는 경고를 표시하고 기본 버튼을 취소로 설정했습니다.
- 세션을 Markdown 파일로 내보낼 때 기존 파일이 있으면 덮어쓰기 확인 대화상자를 표시하도록 했습니다.
- 사이드바 검색 빈 상태에 **검색 지우기** 버튼을 추가하여 일치하지 않는 검색어를 빠르게 초기화할 수 있게 했습니다.

### 0.68.38

- `AcpProcessTransport`의 백그라운드 하위 프로세스 폴링 및 종료 유예 폴링을 POSIX 프로세스 그룹 격리와 이벤트 기반 종료 처리로 대체했습니다.

### 0.68.37

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.68.36

- 도구 카드 첫 줄을 MCP 도구의 현지화된 짧은 이름으로 표시하고, 상태 라벨 왼쪽에 원래 `turboism.*` 도구 ID를 그대로 보여줍니다.
- 215개 MCP 도구 전체에 영어, 중국어 간체, 중국어 번체, 일본어, 한국어 짧은 이름을 추가했습니다.

### 0.68.35

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.34

- 번들 모델링 참조 가이드를 업데이트하여 Cubism `5.0.00–5.3.05` 전반의 `turboism.motion_sync.read` 및 `turboism.motion_sync.apply` 지원을 반영했습니다.

### 0.68.33

- 현재 모니터 작업 영역 내에서 ACP 창이 최대화되도록 하여 Windows 작업 표시줄이 가려지지 않게 하고, 외곽 그림자 또는 콘텐츠 테두리 드래그로 창 크기를 조절할 수 있게 했습니다.

### 0.68.32

- 사용하지 않는 `AcpComposerPlaceholder` 클래스를 제거했습니다.

### 0.68.31

- 정확한 열 너비, 연속 격자선, 단어 단위 줄바꿈으로 Markdown 표를 렌더링하도록 개선했습니다.

### 0.68.30

- **플러그인 설치 및 활성화**, **플러그인 제출** 빠른 명령을 추가하고 Target SDK 선택기 양방향 동기화, 실행 중 도구 스피너, 전용 컴포넌트 분리를 적용했습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- 문제는 Turboism 지원 채널을 통해 보고해 주십시오.
- Turboism과 동일한 라이선스로 배포됩니다.

## 작성기 컨트롤

- 에이전트 선택기는 선택한 에이전트의 고유 아이콘을 표시하며, 사용자 정의 에이전트는 터미널 폴백 아이콘을 사용합니다.
- 모델, 추론 강도, 권한은 아이콘 없는 텍스트 선택기를 사용하며 사용 가능한 값은 ACP `configOptions`에서 가져옵니다.
- 빠른 모드(번개)와 계획 모드(체크리스트)는 아이콘 전용 컨트롤로 표시되며 연결된 에이전트가 광고하는 컨트롤만 표시됩니다.
- 사고 과정과 연속된 도구/명령 활동은 장식 아이콘 없는 텍스트 펼침 행으로 표시됩니다.

## UI 영감 및 크레딧

이 플러그인 채팅 UI의 일부는 [Paseo](https://github.com/getpaseo/paseo)에서 영감을 받았습니다(콤팩트 작성기, 에이전트 아이콘, 기능 기반 모드 컨트롤, 접을 수 있는 사고/도구 활동). Swing 구현은 Turboism에서 유지 관리합니다. 에이전트 아이콘 출처와 라이선스는 [에이전트 아이콘 저작권 고지](src/main/resources/META-INF/licenses/agent-icons.md)에 문서화되어 있습니다.

### 초기 지침 및 참조

ACP는 세션 복원 후를 포함해 매 턴마다 활성 Live2D Cubism 프로젝트와 Turboism을 기본 컨텍스트로 식별합니다. 첫 턴에서는 대상 SDK, 사용자 지침, `turboism://guides/modeling-reference`와 공식 문서를 가리키는 짧은 가이드를 함께 전송하며, 대상 SDK를 변경하면 다음 메시지에 새 제약을 포함합니다. 번들 Pi MCP 브리지는 프로토콜 `2025-11-25`를 제안하고 협상된 버전을 이후 요청에 사용합니다. 비어 있는 `content`의 ACP 도구 업데이트는 `rawOutput`으로 폴백하여 MCP 이미지와 임베디드 리소스를 타입화 상태로 유지합니다.
