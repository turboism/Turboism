---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-project-board
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, viewport, navigation
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 최근 프로젝트 보드

> **공식 Turboism 플러그인** · **상태: 프리뷰**

열린 문서가 없을 때 빈 Cubism 모델링 뷰포트를 최근 프로젝트 썸네일 보드로 대체합니다. 카드를 더블클릭하여 해당 프로젝트를 바로 열 수 있습니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.17` |
| 플러그인 ID | `dev.turboism.plugin.recent-project-board` |
| 카테고리 | `workflow` |
| 태그 | recent-files, preview, viewport, navigation |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 열린 문서가 없을 때 네이티브 최근 파일 목록의 모든 항목을 OpenGL 뷰포트 위에 간결하고 구성 가능한 레이아웃으로 표시하며, 목록이 뷰포트를 넘으면 스크롤됩니다. 헤더 레이아웃 버튼으로 한 줄당 1·3·6개 레이아웃을 순환 전환하고 선택을 기억합니다.
- 레이아웃 버튼 왼쪽에 아이콘 전용 새 프로젝트 생성 컨트롤 두 개(새 모델용 `plus`, 새 애니메이션용 `clapperboard`)를 배치합니다. 각각 **파일 > 새로 만들기**와 동일한 호스트 경로를 실행하며 호스트 명령이 없으면 표시되지 않습니다.
- 공식 `recent-preview` 플러그인의 공개 `thumbnail.captured` 이벤트를 사용하며, 활성화 시 캐시된 미리보기 재전송을 즉시 요청하므로 에디터를 재시작하지 않고도 기존 썸네일을 표시합니다.
- 문서가 열리면 보드를 즉시 숨기고 마지막 문서가 닫히면 다시 복원합니다.
- 헤더는 스크롤 영역 밖에 고정되어 세로 스크롤바가 생겨도 컨트롤 위치가 밀리지 않습니다.
- 네이티브 순서를 그대로 유지하여 다른 폴더에 같은 이름의 프로젝트가 있어도 각자 카드를 유지하며, 썸네일에 마우스를 올리면 전체 경로를 확인할 수 있습니다.
- 각 카드의 휴지통 버튼을 누르면 캐시된 썸네일이 즉시 지워져 자리 표시자 상태로 돌아가며, 공급자가 삭제를 거부하면 썸네일을 복원합니다.
- 최근 파일이 없으면 중앙에 빈 상태 메시지와 파란색 **Create New Project** 및 **Create New Animation Project** 링크를 표시합니다.
- 호스트의 최근 파일 액션을 통해 프로젝트를 열므로 플러그인이 프로젝트 파일 내용을 읽거나 파일 시스템 접근 권한을 요구하지 않습니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism이 필요합니다. 지원되는 검토 완료 Editor 아티팩트는 아래 호환성 블록을 참조하세요. 각 호스트 기능은 선언된 서비스 및 기능이 사용 가능할 때만 노출됩니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** `dev.turboism.plugin.recent-preview` (필수, 공급자 이후 로드).

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 기본 포함되어 있으며 **플러그인 마켓**에서도 설치할 수 있습니다. **플러그인 관리**에서 활성화, 비활성화 또는 제거할 수 있습니다.

## 사용 방법

1. **Recent Preview**와 **Recent Project Board**를 모두 활성화합니다.
2. Recent Preview가 썸네일을 생성할 수 있도록 프로젝트를 한 번 엽니다.
3. 프로젝트를 닫으면 빈 뷰포트 위에 보드가 나타납니다.
4. 헤더의 레이아웃 버튼으로 한 줄당 1·3·6개 레이아웃을 전환합니다.
5. 헤더의 `plus` 버튼으로 새 모델 프로젝트를, `clapperboard` 버튼으로 새 애니메이션 프로젝트를 생성합니다.
6. 카드를 더블클릭하여 프로젝트를 다시 열거나 썸네일에 마우스를 올려 전체 경로를 확인합니다.
7. 최근 파일이 없을 때는 중앙의 **Create New Project** 또는 **Create New Animation Project** 링크를 사용합니다.

캐시된 썸네일이 없는 프로젝트도 자리 표시자 카드로 표시되며, 처음 성공적으로 열거나 저장하면 썸네일이 자동으로 생성됩니다.

## 선언된 기능

| 기능 | 범위 | 선언 사유 |
|---|---|---|
| `ui.embedded-panel.contribute` | `application` | 모델링 뷰포트에 최근 프로젝트 보드 오버레이를 제공합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.recent-file.read` | `application` | 최근 프로젝트 목록을 조회하고 선택한 최근 파일을 엽니다. |
| `turboism.ui.panel.contribute` | `application` | 빈 뷰포트 영역에 보드를 배치합니다. |
| `turboism.cubism.model.observe` | `application` | 프로젝트 열기·생성·닫기 후 최근 프로젝트 목록을 새로고침합니다. |
| `turboism.cubism.project.read` | `application` | 애니메이션 프로젝트 열기·저장·닫기 시 보드를 갱신하기 위해 문서 생명주기 이벤트를 수신합니다. |
| `turboism.cubism.model.write` | `application` | 헤더 생성 버튼이나 빈 상태 링크 클릭 시 `NEW_MODEL` 및 네이티브 새 애니메이션 흐름을 실행합니다. |
| `turboism.event.subscribe` | `application` | 공급자의 실시간 및 재전송 `thumbnail.captured` / `thumbnail.deleted` 이벤트를 수신합니다. |
| `turboism.action.register` | `application` | 더블클릭 열기, 헤더 생성, 카드별 삭제 액션을 등록합니다. |
| `turboism.file.read` | `application` | 플러그인 전용 레이아웃 설정을 읽습니다. |
| `turboism.file.write` | `application` | 선택한 레이아웃 설정을 저장합니다. |
| `turboism.ui.recent-preview.manage` | `application` | 활성화 시 캐시된 미리보기 재전송을 요청하고 카드 휴지통 버튼 클릭 시 개별 캐시를 삭제합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 데이터 저장소 `recent-project-board/layout.txt`에 선택한 보드 레이아웃 설정만 저장합니다. 프로젝트 파일 경로, 모델 내용, 사용자 자격 증명은 저장하지 않습니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 썸네일 표시를 위해 `recent-preview` 플러그인이 필요하며, 캡처 전에는 자리 표시자 카드가 표시됩니다.
- 로컬 파일 시스템 권한 없이 네이티브 호스트 액션을 통해 프로젝트를 엽니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 보드가 보이지 않음 | 열려 있는 Cubism 모델이나 애니메이션 문서가 없는지 확인하세요. 활성 문서가 있으면 보드가 자동으로 숨겨집니다. |
| 썸네일에 자리 표시자 텍스트만 표시됨 | `recent-preview`가 활성화되어 있는지 확인하고 프로젝트를 한 번 열어 썸네일을 캡처하세요. |
| 더블클릭으로 프로젝트가 열리지 않음 | 프로젝트 파일이 디스크의 원래 경로에 여전히 존재하는지 확인하세요. |

## 변경 이력

### 0.68.17

- 플러그인 내부 구조를 `service/` 및 `ui/` 하위 패키지로 재구성했습니다.

### 0.68.16

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.15

- 전용 고정 섹션을 포함한 프로젝트 고정, 유효하지 않은 고정 정리, 전체 레이아웃 대상 검색 및 프로젝트 형식(`.cmo3` / `.can3`) 필터링 추가.

### 0.68.14

- 지연 시작 Swing 타이머를 이벤트 기반 `UiHostCapabilityService.onUiHostReady` 구독으로 교체.

### 0.68.13

- 업데이트된 런타임 이벤트 브로커 생명주기 호환성으로 아카이브 재배포.

### 0.68.12

- Turboism 0.70.19 대응 이벤트 기반 생명주기 및 런타임 유지보수 업데이트.

### 0.68.11

- Turboism 0.70.18용 플러그인 아카이브 재배포.

### 0.68.10

- 삭제 클릭 시 썸네일을 즉시 지우고 공급자가 거부하면 복원하도록 개선.

### 0.68.9

- 상위 8개 제한을 제거하고 모든 최근 프로젝트 항목을 표시(`#520`).

### 0.68.8

- 중복된 최근 항목을 유지하고 썸네일 호버 시 전체 파일 경로 표시(`#511`).

### 0.68.7

- 카드 테두리 제거, 애니메이션 프로젝트 네이티브 아이콘 지원, 최소 API를 `0.70.7`로 상향.

### 0.68.6

- Cubism 5.0에서 전체 보드 기능 활성화.

### 0.68.5

- 레이아웃 순환 시 행 높이 유지 및 Cubism 5.3.05 호환성 선언 업데이트.

### 0.68.2

- `RecentPreviewCacheService.requestReplay()` 사용을 위해 최소 Turboism API를 `[0.70.20,)`로 상향.

### 0.68.1

- 공식 프리뷰 플러그인 최초 릴리스. 6열·3열·단일 행 레이아웃, 헤더 새 프로젝트 아이콘, 빈 상태 링크 지원.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.recent-project-board`

### 아이콘 출처

헤더 생성 컨트롤에는 Lucide v0.468.0의 `plus`와 `clapperboard` 아이콘, 레이아웃 컨트롤에는 `layout-grid`, 카드 삭제 컨트롤에는 `trash-2`를 ISC 라이선스(업스트림 Feather 고지 포함) 하에 사용합니다. 자세한 내용은 `META-INF/licenses/Lucide-LICENSE.txt` 및 `META-INF/licenses/Lucide-icons.md`를 참조하세요.
