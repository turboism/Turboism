---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-solo-bar
version: 0.70.20
kind: feature
status: development
delivery: development-only
category: workflow
tags: solo, isolate, viewport, canvas, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# 뷰포트 솔로 바

> **Turboism 공식 플러그인** · **상태: 개발 중**

Live2D Cubism 모델링 캔버스 바로 위에 순수 이벤트 기반 솔로 전환 바를 추가하여 원클릭 비파괴 격리, 실시간 대상 수 표시, 그리고 버전 간 `어둡게` / `숨김` 배경 프리셋을 제공합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.70.20` |
| 플러그인 ID | `dev.turboism.plugin.viewport-solo-bar` |
| 카테고리 | `workflow` |
| 태그 | solo, isolate, viewport, canvas, modeling |
| Cubism 필요 | 예 |
| 인터페이스 | `none` |
| 라이선스 | Project License |

## 주요 기능

- 모델링 캔버스 상단에 간결한 선언형 `HorizontalStripView`를 마운트하고 기본 `Solo` 칩 버튼(활성 상태 및 대상 수 표시)과 `어둡게` / `숨김` 프리셋 메뉴 버튼을 제공합니다.
- 단일 원자적 `ModelingSoloService#update` 호출로 비파괴적 Cubism 모델링 뷰 솔로 모드를 전환하며, 모델 파일이나 Undo 기록 스택을 수정하지 않습니다.
- 솔로 칩을 Shift+클릭 또는 우클릭(또는 `viewport-solo-bar.update-targets` 명령 실행)하여 현재 선택으로 활성 솔로 대상 집합을 즉시 교체할 수 있습니다.
- 검토된 21개 모든 Cubism Editor 버전(`5.0.00`–`5.3.05`)에서 `어둡게`(반투명 마스크) 및 `숨김`(투명도 0 마스크) 프리셋을 즉시 제공하며, Cubism `5.3.00` 이상에서는 `불투명도 적용` 및 `색상 적용` 토글을 추가로 지원합니다.
- 전역 명령(`viewport-solo-bar.toggle`: 기본 단축키 `Alt+/` 및 재할당 가능, `viewport-solo-bar.update-targets`, `viewport-solo-bar.mode.dim`, `viewport-solo-bar.mode.hide`)을 등록하여 명령 팔레트에서 자동으로 검색할 수 있습니다.
- `ModelingSoloStateChangedEvent`, `SelectionChangedEvent`, `ProjectDocumentLifecycleEvent.After` 및 호스트 UI 준비 완료 이벤트만으로 갱신하며 폴링 타이머를 전혀 사용하지 않습니다.

## 요구 사항 및 호환성

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

- 이 플러그인은 **개발 전용** 소스 저장소 플러그인입니다. 현재 표준 Turboism 릴리스 패키지, 설치 번들 또는 공식 플러그인 마켓 / 플러그인 디렉터리에서는 배포되지 않습니다.
- 이 저장소의 개발 런타임에서 빌드하여 로드한 뒤 **Turboism → 플러그인 관리**에서 **뷰포트 솔로 바**를 활성화하고 필요 시 Cubism을 재시작하세요.

## 사용 방법

1. Live2D Cubism Editor에서 모델링 문서를 열고 하나 이상의 디포머 또는 ArtMesh를 선택합니다.
2. 캔버스 상단 바의 **솔로**를 클릭(또는 단축키 설정에서 변경 가능한 `Alt+/` 입력)하여 현재 선택을 격리합니다. 다시 클릭하면 전체 보기로 복원됩니다.
3. **솔로**를 Shift+클릭 또는 우클릭하면 솔로 모드를 유지한 채 현재 선택으로 솔로 대상 집합을 교체합니다.
4. 프리셋 드롭다운(`어둡게` / `숨김`)에서 비대상 객체의 어둡게/숨김 효과를 전환하거나, Cubism `5.3.00+`에서 `불투명도 적용` / `색상 적용`을 전환할 수 있습니다.

## 기능 선언(Capabilities)

- `cubism.model.read`: 활성 모델링 뷰의 솔로 상태와 표시 제어 사용 가능 여부를 읽습니다.
- `cubism.model.write`: 모델링 뷰의 솔로 활성화, 대상 객체 집합, 마스크 색상 및 표시 제어를 업데이트합니다.
- `ui.status.notify`: 선택된 객체 없이 솔로 동작을 호출하거나 실패했을 때 상태 표시줄 피드백을 표시합니다.
- `ui.toolbar.main.contribute`: 모델링 캔버스 상단에 선언형 뷰포트 솔로 바를 마운트합니다.

## 권한(Permissions)

- `turboism.action.register`(`application`): 전역 솔로 전환, 대상 갱신, 어둡게/숨김 프리셋 액션 및 단축키를 등록합니다.
- `turboism.ui.toolbar.main.contribute`(`application`): 모델링 캔버스 상단에 선언형 뷰포트 솔로 바를 마운트합니다.
- `turboism.ui.status.notify`(`application`): 선택된 객체 없이 솔로 동작을 호출하거나 실패했을 때 상태 표시줄 피드백을 표시합니다.
- `turboism.cubism.model.read`(`application`): 활성 모델링 뷰의 솔로 상태와 표시 제어 사용 가능 여부를 읽습니다.
- `turboism.cubism.model.write`(`application`): 모델링 뷰의 솔로 활성화, 대상 객체 집합, 마스크 색상 및 표시 제어를 업데이트하고 일시적 Rest Pose 미리보기 값을 적용합니다.
- `turboism.cubism.model.observe`(`application`): 파라미터 값 및 구조 변경을 관찰하여 사용자 편집을 덮어쓰지 않고 일시적 Rest Pose 미리보기를 자동으로 종료합니다.
- `turboism.cubism.selection.observe`(`application`): 선택 변경을 관찰하고 솔로 모드 진입 또는 갱신 시 선택된 모델 객체 ID를 읽습니다.
- `turboism.cubism.project.read`(`application`): 문서 전환 및 닫기를 관찰하여 뷰포트 솔로 바를 새로 고치거나 숨깁니다.
- `turboism.event.subscribe`(`application`): 솔로 상태, 선택 및 문서 수명 주기 이벤트를 구독하여 순수 이벤트 기반으로 갱신합니다.

## 개인정보 및 데이터

- Cubism Editor 프로세스 내부의 로컬 환경에서만 동작합니다.
- 사용자 데이터, 모델 콘텐츠 또는 텔레메트리를 수집, 저장 또는 전송하지 않습니다.

## 상태 및 제한 사항

- 상태: 개발 중.
- 활성 Cubism 모델링 뷰가 필요합니다. 애니메이션 타임라인을 보거나 열린 문서가 없을 때는 자동으로 숨겨집니다.
- `5.3.00` 미만 Cubism 버전(위 자동 생성 호환성 블록 참조)에서는 `불투명도 적용` 및 `색상 적용` 메뉴 토글이 생략되며 `어둡게`/`숨김` 프리셋은 `maskColorRgba`만으로 동작합니다.

## 문제 해결

- 솔로 바가 보이지 않으면 활성 모델링 문서 뷰로 전환하세요.
- 플러그인을 비활성화하면 상단 캔버스 바가 즉시 제거되고 모든 이벤트 구독 및 액션 등록이 해제됩니다.

## 변경 이력

### 0.70.20

- 뷰포트 솔로 바 최초 릴리스: 이벤트 기반 솔로 전환, 실시간 대상 수 표시기, 외부화된 `어둡게` / `숨김` 프리셋, Cubism `5.3.00+` 표시 제어 토글, 전역 명령 팔레트 액션 및 5개 언어 현지화 지원.

## 지원 및 라이선스

- 문제 보고 및 기능 요청은 [Turboism 이슈 트래커](https://github.com/turboism/Turboism/issues)를 이용해 주세요.
- Turboism Project License에 따라 라이선스가 부여됩니다.
