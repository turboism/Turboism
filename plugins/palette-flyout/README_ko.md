---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.18
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.20,)"
requiresCubism: false
interface: embedded
---

# 사이드바 패널 (Sidebar Panels)

> **공식 Turboism 플러그인** · **상태: 프리뷰**

네이티브 Cubism 팔레트와 사용자 지정 Turboism 탭을 위한 Photoshop 스타일의 세로 스트립 플라이아웃 토글을 추가하며, 실시간으로 동기화되는 하나의 재사용 플라이아웃 창을 공유합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.18` |
| 플러그인 ID | `dev.turboism.plugin.paletteflyout` |
| 카테고리 | `workflow` |
| 태그 | palette, flyout, workflow, floating-window |
| Cubism 필요 | 아니요 |
| 인터페이스 | `embedded` |
| 라이선스 | Project License |

## 주요 기능

- 현재 작업 공간의 기본 팔레트 탭과 커스텀 Turboism 탭을 자동으로 탐지합니다.
- 캔버스 오른쪽 세로 툴스트립에 고정된 순서로 고해상도 네이티브 아이콘 버튼을 배치합니다.
- 공유 컴포넌트 포털을 통해 도킹 탭과 사이드바 플라이아웃(**파라미터**, **파츠**, **디포머** 등)이 실시간으로 공존하며, 플러그인 설정의 '보기 동기화' 섹션에서 스크롤 위치·선택 상태·필터 상자·펼침 상태 동기화를 개별적으로 제어할 수 있습니다.
- 파츠 팔레트는 Cubism 기본 검색 필터 바를 그대로 재사용하며, 파라미터 필터 상자를 상단 툴바 위에 배치하고 지우기 버튼 영역과 커서 안정성을 개선했습니다.
- 닫기, 탭 전환 또는 비활성화 시 공유 컴포넌트를 원래 도킹 컨테이너로 안전하게 복원합니다.

## 요구 사항 및 호환성

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.2.00` – `5.3.05`(전체 기능 지원)

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

- Turboism 설치 프로그램 번들에 포함되어 있으며 Turboism 플러그인 디렉터리에서도 사용할 수 있습니다.
- **Turboism → 플러그인 관리**에서 **Sidebar Panels**를 활성화하고 안내가 표시되면 Cubism을 재시작하세요.

## 사용 방법

1. Live2D Cubism Editor에서 모델링 또는 애니메이션 문서를 엽니다.
2. 오른쪽 세로 도구 스트립의 아이콘(프로젝트, 파츠, 디포머, 파라미터, 인스펙터, 도구 세부 정보, 로그 또는 사용자 지정 Turboism 탭)을 클릭하여 공유 플라이아웃에서 해당 탭을 엽니다.
3. 다른 아이콘을 클릭하면 해당 탭으로 전환되며, 현재 활성 아이콘을 다시 클릭하면 플라이아웃을 닫고 원래 도킹 위치로 되돌립니다.

## 선언된 기능

- `ui.embedded-panel.contribute`: 작업 공간 팔레트 탭을 검색하고 실시간 팔레트 내용을 공유 세로 도구 모음 플라이아웃에 표시합니다.

## 권한

- `turboism.ui.panel.contribute` (`application`): 실시간 작업 공간 팔레트 탭을 검색하고 공유 플라이아웃으로 연결합니다.
- `turboism.ui.toolbar.main.contribute` (`application`): 세로 도구 스트립에 팔레트 플라이아웃 아이콘 버튼을 추가합니다.
- `turboism.action.register` (`application`): 세로 도구 스트립 버튼용 팔레트별 토글 액션을 등록합니다.
- `turboism.config.plugin.read` (`application`): 오른쪽 사이드바의 패널별 표시 설정을 읽습니다.
- `turboism.config.plugin.write` (`application`): 오른쪽 사이드바의 패널별 표시 설정을 저장합니다.
- `turboism.ui.settings.contribute` (`application`): 플러그인 설정에 패널별 표시 토글을 추가합니다.
- `turboism.event.subscribe` (`application`): 에디터 시작, 플러그인 변경, 문서 변경 이벤트를 구독합니다.
- `turboism.plugin.lifecycle.observe` (`application`): 다른 플러그인이 사용자 지정 패널을 로드하거나 언로드할 때 사이드바 버튼을 동기화합니다.
- `turboism.cubism.project.read` (`application`): 작업 공간 문서를 열거나 전환할 때 사이드바 버튼을 동기화합니다.
- `turboism.cubism.model.observe` (`application`): Cubism Editor 시작이 완료되면 사이드바 버튼을 동기화합니다.

## 개인정보 및 데이터

- Cubism Editor 프로세스 내부의 로컬 환경에서만 동작합니다.
- 사용자 데이터, 모델 내용 또는 텔레메트리를 수집, 저장하거나 전송하지 않습니다.

## 상태 및 제한 사항

- 상태: 프리뷰.
- 오른쪽 세로 도구 스트립을 표시하려면 활성 Cubism 모델링 캔버스 컨테이너가 필요합니다.

## 문제 해결

- 플러그인이 로드/언로드되거나 문서를 열거나 전환할 때 아이콘이 자동으로 새로고침됩니다.
- 플러그인을 비활성화하면 열려 있는 플라이아웃이 즉시 닫히고 빌린 탭이 원래 도킹 박스로 복원됩니다.

## 변경 이력

### 0.68.18

- 동기화 토글 및 패널 그룹 할당의 기본값을 선언하여 인라인 및 페이지 단위 초기화 컨트롤로 기본값을 복원할 수 있도록 했습니다.

### 0.68.17

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.
- 공유 컴포넌트 포털을 통해 도킹 탭과 사이드바 플라이아웃이 공존하며 스크롤 위치·선택 상태·필터 상자·펼침 상태를 개별적으로 분리할 수 있습니다(플러그인 설정의 '보기 동기화'에서 구성 가능, 기본값은 모두 해제).
- 파츠 팔레트에서 Cubism 기본 검색 컨트롤을 재사용하고, 파라미터 필터 상자를 상단 툴바 위로 배치하며, 지우기 버튼의 클릭 영역과 커서 안정성을 개선했습니다.

### 0.68.16

- 주기적 도킹 폴링을 이벤트 기반 문서·작업·플러그인 생명주기 훅으로 교체.

### 0.68.15

- Turboism 0.70.18용 플러그인 아카이브 재배포.

### 0.68.14

- 이벤트 구독 권한 선언, 마운트 실패 시 재시도 및 복잡한 도킹 레이아웃용 깊은 캔버스 검색 지원.

### 0.68.13

- 플러그인 설정 및 확장 모드 드래그 앤 드롭으로 최대 3개 그룹 구성 지원, 확장 너비 및 분할 비율 저장.

### 0.68.12

- 플러그인 설정에 패널별 표시 토글 추가.

### 0.68.11

- 접힌 아이콘 스트립 모드에서 여러 개의 독립 플로팅 팔레트 창 동시 열기 지원.

### 0.68.10

- 파라미터 인스펙터·리소스·라이브러리용 전용 아이콘 적용.

### 0.68.9

- 성능 통계 전용 아이콘 추가 및 Turboism 메인 패널 상단 고정.

### 0.68.8

- 최초 릴리스. 네이티브 Cubism 팔레트와 사용자 지정 Turboism 탭용 공유 플라이아웃 지원.

## 지원 및 라이선스

- 웹사이트: <https://turboism.dev>
- 라이선스: Project License
