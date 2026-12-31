---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.command-palette
version: 0.68.16
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: launcher, commands, shortcut
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 명령 팔레트

> **Turboism 공식 플러그인** · **상태: 프리뷰**

Editor의 지원 메뉴 명령과 다른 플러그인이 등록한 액션을 ID 또는 현지화된 이름으로 빠르게 검색해 실행할 수 있는 `Ctrl+K` 런처를 제공합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.16` |
| 플러그인 ID | `dev.turboism.plugin.command-palette` |
| 카테고리 | `workflow` |
| 태그 | launcher, commands, shortcut |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- **Ctrl+K** 단축키(또는 **Turboism → 명령 팔레트**)로 명령 팔레트를 엽니다.
- 현재 호스트가 허용하는 모든 Editor 명령, 다른 플러그인이 등록한 액션, 최근 프로젝트, 모델 엔티티 및 Cubism 5.0+ 작업 공간(전환, 기본 레이아웃 저장/초기화)을 나열합니다.
- 플러그인 저장소에 보관된 최근 실행 명령 최대 8개를 전체 카탈로그 상단의 **최근 항목(Recent)** 섹션으로 보여 줍니다.
- 검색어 지우기 버튼, 메타데이터 푸터, 명령/액션 실패 시 닫을 수 있는 인라인 오류 배너를 제공합니다.
- 입력하는 동안 부분 수열(subsequence)로 표시 이름과 안정 식별자(예: `new.model`, `perf-stats.window.show`)를 동시에 필터링하고 일치 문자를 녹색으로 강조합니다.
- 최상위 일치 항목에 대한 회색 인라인 자동 완성 힌트를 표시하며 **Tab**으로 수락할 수 있습니다.
- **Enter**로 선택한 명령/액션을 실행하고 팔레트를 닫습니다. 드롭다운이 비어 있어도 전체 ID를 입력하고 **Enter**를 누르면 실행됩니다.
- **위/아래 화살표**로 선택을 이동하고 **Esc** 또는 바깥 클릭으로 실행 없이 닫습니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism이 필요합니다. 지원되는 정확한 Cubism Editor 버전은 아래 자동 생성된 호환성 블록을 참조하십시오. 선언된 서비스와 기능을 사용할 수 있을 때만 각 호스트 기능을 노출합니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치 관리자에서 선택하거나 **플러그인 관리**에서 활성화, 비활성화 또는 제거하십시오.

## 사용 방법

1. **Ctrl+K**를 누르거나 **Turboism → 명령 팔레트**를 선택합니다.
2. `undo`, `new model`, `new.model`처럼 명령 이름이나 ID의 일부를 입력합니다.
3. **Tab**으로 회색 자동 완성 힌트를 수락하거나 **위/아래 화살표**로 항목을 선택합니다.
4. **Enter**로 실행하고, 취소하려면 **Esc**를 누릅니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.editor-commands.execute` | 팔레트에서 선택한 Editor 명령을 호스트 메뉴 시스템을 통해 실행합니다. |
| `action.catalog.invoke` | 다른 플러그인이 등록한 액션을 나열하고 사용자가 선택한 액션을 호출합니다. |

## 권한

| 선언된 권한 | 범위 | 사용자 효과 |
|---|---|---|
| `turboism.action.register` | `application` | 명령 팔레트 열기 액션과 기본 `Ctrl+K` 단축키를 등록합니다. |
| `turboism.action.invoke` | `application` | 다른 플러그인의 등록 액션을 나열하고 선택한 액션을 호출합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 최상위 메뉴에 명령 팔레트 항목을 추가합니다. |
| `turboism.cubism.model.read` | `application` | 팔레트에서 선택한 읽기 등급 Editor 명령을 실행하고 활성 모델 오브젝트와 파라미터를 색인합니다. |
| `turboism.cubism.model.write` | `application` | 팔레트에서 선택한 쓰기 등급 Editor 명령을 실행하고 선택한 모델 오브젝트 및 파라미터를 선택합니다. |
| `turboism.cubism.mesh.read` | `application` | 명령 팔레트에서 아트메시(ArtMesh)를 색인하고 사용자가 선택한 아트메시를 선택합니다. |
| `turboism.cubism.project.read` | `application` | 명령 팔레트에서 사용 가능한 Cubism 작업 공간과 활성 작업 공간 상태를 읽습니다. |
| `turboism.cubism.recent-file.read` | `application` | 최근 연 Cubism 프로젝트를 색인하고 선택한 프로젝트를 엽니다. |
| `turboism.ui.workspace.modify` | `application` | 명령 팔레트에서 작업 공간을 전환하고 기본 작업 공간 레이아웃을 저장하거나 초기화합니다. |
| `turboism.ui.workspace.observe` | `application` | 팔레트가 열려 있는 동안 활성 작업 공간이 변경되면 명령 팔레트의 작업 공간 항목을 새로 고칩니다. |
| `turboism.file.read` | `application` | 플러그인 저장소에서 최근 실행 명령 목록을 불러옵니다. |
| `turboism.file.write` | `application` | `SAVE` Editor 명령을 허용하고 최근 실행 명령을 저장합니다. |
| `turboism.network.fetch` | `application` | Live2D 웹 페이지를 여는 Editor 명령 실행을 허용합니다. |
| `turboism.process.run` | `application` | 로컬 폴더를 여는 Editor 명령 실행을 허용합니다. |

## 개인정보 및 데이터

### 네트워크

직접 네트워크 연결을 수행하지 않습니다. Live2D 웹 페이지를 여는 명령은 호스트 Editor로 주소를 전달합니다.

### 로컬 데이터

플러그인 상태 디렉터리의 `recent-commands.txt`에 최근 실행 명령 ID 최대 8개를 저장합니다. 파일을 삭제하거나 플러그인을 제거하면 이력이 삭제됩니다.

### 원격 측정

원격 측정을 전송하지 않습니다. 플러그인 수명 주기 및 오류 기록은 플러그인 ID와 함께 로컬 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- `EditorCommandService`가 노출하는 매개변수 없는 Editor 명령과 `ActionCatalogService`가 노출하는 플러그인 액션을 나열합니다(파일 경로·매개변수 명령 제외).
- 현재 상태에서 사용 가능하고 권한이 허용된 명령만 표시되며, 팔레트 자체 액션과 셸 내부 `turboism.core` 액션은 제외됩니다.
- 사용자가 직접 지정한 `Ctrl+K` 단축키 설정이 플러그인 기본값보다 우선합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| `Ctrl+K`가 동작하지 않음 | 플러그인이 활성화되어 있고 다른 사용자 단축키가 `Ctrl+K`를 덮어쓰지 않았는지 확인하십시오. |
| 특정 명령이 목록에 없음 | 현재 상태에서 호스트가 비활성으로 보고하거나 필요한 권한이 없을 수 있습니다. |
| 특정 플러그인 액션이 없음 | 해당 플러그인이 비활성화되었거나 액션을 등록하지 않았습니다(`turboism.core` 내부 액션은 의도적으로 숨김). |
| `Enter`를 눌러도 실행되지 않음 | 호스트 로그에서 거부 또는 실패 상태와 감사 로그를 확인하십시오. |

## 변경 이력

### 0.68.16

- 모델링 뷰 임시 스냅샷용 `EditorCommand` 8개 항목(`SAVE_TEMP_SNAP_SHOT_0..3`, `SHOW_TEMP_SNAP_SHOT_0..3`)의 현지화 명령 라벨과 기준 i18n 키를 추가했습니다.

### 0.68.15

- 변경된 모델 엔티티 색인 재구축을 `PluginTaskScheduler` 기반 비동기 싱글 플라이트 작업(세대 가드 포함)으로 옮기고, 전체 카탈로그 재정렬을 선형 병합으로 교체하며, 80ms 재배치 타이머를 이벤트 기반 `SwingUtilities.invokeLater` 병합 처리로 대체했습니다.

### 0.68.14

- Cubism 5.0+ 작업 공간 관리(활성 배지 표시 및 작업 공간 전환, 기본 레이아웃 저장, 기본 레이아웃 초기화)를 명령 팔레트에 통합하고 세분화된 작업 공간 수정 권한을 적용했습니다.
- Cubism 5.2–5.3에서 새로 지원되는 22개 `EditorCommand` 항목의 현지화 명령 라벨과 기준 i18n 키를 추가했습니다.

### 0.68.13

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.68.12

- 명령 팔레트에 표시되는 단축키를 `KeybindingService`와 동기화(호스트 `EditorCommand` 재지정 및 비활성화 단축키 포함)하여 열려 있는 동안 이벤트 기반으로 실시간 갱신하고, `Alt+K` 또는 우클릭 컨텍스트 메뉴로 키 바인딩 창의 해당 항목으로 바로 이동하는 기능을 추가했습니다.

### 0.68.11

- 이벤트 기반 모델 엔티티 색인(`ArtMesh`, `WarpDeformer`, `RotationDeformer`, `Part`, `Parameter`)과 `@`, `@mesh`, `@def`, `@part`, `@param` 접두사 필터 및 `ModelSelectionService`를 통한 선택/뷰포트 포커스 기능을 추가했습니다.

### 0.68.10

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.9

- 최근 `.cmo3` 및 `.can3` 프로젝트를 퍼지 이름/경로 검색, 고정(`Alt+P`), 원스텝 열기와 함께 명령 팔레트에 색인하고 최소 Turboism API를 `[0.70.20,)`으로 상향했습니다.

### 0.68.8

- 오류 재오픈 시 250ms 포커스 손실 억제 창을 이벤트 기반 포커스 상태 머신으로 교체했습니다.

### 0.68.7

- 새로 노출된 4개 Editor 명령의 현지화 이름을 모든 배포 로캘에 추가했습니다.

### 0.68.6

- 최근 항목/전체 명령 분류 섹션, 검색어 지우기 액션, 메타데이터 푸터, 인라인 오류 배너를 추가했습니다.

### 0.68.5

- Cubism 5.0에서 명령 팔레트를 지원합니다.

### 0.68.4

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.1

- 프레임워크 스케줄러로 UI 정리를 바인딩하고 비활성화/재활성화 후 오래된 창 열기를 차단했습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** 프로젝트 라이선스
- **플러그인 ID:** `dev.turboism.plugin.command-palette`
