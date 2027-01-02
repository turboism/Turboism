---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-temp-snapshot-bar
version: 0.70.20
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: snapshot, ghosting, onion-skin, viewport, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# 뷰포트 임시 스냅샷 바

> **Turboism 공식 플러그인** · **상태: 프리뷰**

Live2D Cubism 모델링 캔버스 상단에 순수 이벤트 기반 임시 스냅샷 컨트롤 바를 추가하여, 검토된 21개 Cubism Editor 버전(`5.0.00`–`5.3.05`) 전체에서 4슬롯 포즈 캡처, 원클릭 고스팅(오니언 스킨) 전환 및 즉시 숨기기를 제공합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.70.20` |
| 플러그인 ID | `dev.turboism.plugin.viewport-temp-snapshot-bar` |
| 카테고리 | `workflow` |
| 태그 | snapshot, ghosting, onion-skin, viewport, modeling |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `none` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- 모델링 캔버스 상단에 간결한 선언형 `HorizontalStripView`를 배치하며, 4개의 임시 스냅샷 슬롯 칩(`1`–`4`), **숨기기**(`Hide`) 칩, 컴팩트 **스냅샷**(`Snap`) 메뉴를 제공합니다.
- 4가지 슬롯 상태를 시각적으로 구분합니다: 비어 있음(`슬롯1 ○`), 저장됨(`슬롯1`), 현재 표시 중(`슬롯1 ●`, 강조 표시), 다음 렌더링 패스에서 캡처 대기 중(`슬롯1...`).
- 빈 슬롯을 클릭해 현재 모델링 캔버스를 캡처(`save(slotIndex)`)하고, 저장된 슬롯을 클릭해 오버레이를 전환(`toggle(slotIndex)`)하며, Shift+클릭 또는 우클릭으로 덮어쓰기(`save(slotIndex)`), **숨기기** 클릭으로 활성 오버레이를 닫습니다(`hide()`).
- 명령 팔레트에서 자동으로 검색되는 재지정 가능한 전역 명령과 기본 단축키(슬롯 전환 `Ctrl+Alt+1`–`4`, 슬롯 저장 `Ctrl+Alt+Shift+1`–`4`, 숨기기 `Ctrl+Alt+0`, 새로고침 `Ctrl+Alt+R`)를 등록합니다.
- 폴링 타이머 없이 `ModelingTempSnapshotLifecycleEvent.After`, `ProjectDocumentLifecycleEvent.After` 및 호스트 UI 준비 완료 이벤트로만 갱신되며, 모델링 뷰 외부에서는 안전하게 자동 숨김 처리됩니다.

## 요구 사항 및 호환성

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`
- **배포 및 설치:** 공식 **Turboism 플러그인 마켓 / 플러그인 디렉터리**(`turboism-plugin-directory`)를 통해서만 단독 배포됩니다. 표준 Turboism 릴리스 패키지나 설치 프로그램에는 포함되지 않습니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

- 이 플러그인은 **공식 Turboism 플러그인 마켓 / 플러그인 디렉터리 전용**으로 배포되며, 표준 Turboism 릴리스 패키지나 설치 프로그램 번들에는 포함되지 않습니다.
- **Turboism → 플러그인 관리 → 마켓플레이스**를 열거나 공식 플러그인 디렉터리에서 **뷰포트 임시 스냅샷 바**(Viewport Temp Snapshot Bar)를 설치·활성화하고, 안내가 표시되면 Cubism Editor를 재시작하세요.

## 사용 방법

1. Live2D Cubism Editor에서 모델링 문서를 엽니다.
2. 빈 슬롯(`슬롯1 ○`–`슬롯4 ○`)을 클릭하거나 `Ctrl+Alt+Shift+1`–`4`를 눌러 현재 모델링 캔버스를 해당 슬롯에 캡처합니다.
3. 저장된 슬롯(`슬롯1`–`슬롯4`)을 클릭하거나 `Ctrl+Alt+1`–`4`를 눌러 포즈 및 대칭 비교용 임시 스냅샷 오버레이를 전환합니다.
4. 아무 슬롯이나 Shift+클릭 또는 우클릭하여 현재 캔버스로 덮어쓰고, **숨기기**(`Ctrl+Alt+0`)를 클릭해 활성 오버레이를 숨깁니다.
5. **스냅샷 ▾** 메뉴에서 원하는 슬롯으로 직접 저장하거나, Cubism 기본 메뉴를 사용한 뒤 **스냅샷 상태 새로고침**(`Ctrl+Alt+R`)으로 상태를 수동 동기화합니다.

## 기능

- `cubism.model.read`: 활성 모델링 뷰의 임시 스냅샷 슬롯 상태 및 사용 가능 여부를 읽습니다.
- `cubism.model.write`: 네이티브 모델링 뷰 임시 스냅샷 슬롯을 저장, 전환 및 숨김 처리합니다.
- `ui.toolbar.main.contribute`: 모델링 캔버스 상단에 선언형 임시 스냅샷 컨트롤 스트립을 배치합니다.

## 권한

- `turboism.action.register` (`application`): 전역 임시 스냅샷 슬롯 전환, 저장, 숨기기 및 새로고침 명령과 단축키를 등록합니다.
- `turboism.ui.toolbar.main.contribute` (`application`): 모델링 캔버스 상단에 선언형 임시 스냅샷 컨트롤 스트립을 배치합니다.
- `turboism.cubism.model.read` (`application`): 활성 모델링 뷰의 임시 스냅샷 슬롯 상태 및 사용 가능 여부를 읽습니다.
- `turboism.cubism.model.write` (`application`): 네이티브 모델링 뷰 임시 스냅샷 슬롯을 저장, 전환 및 숨김 처리합니다.
- `turboism.cubism.project.read` (`application`): 문서 전환 및 닫기 이벤트를 관찰해 임시 스냅샷 스트립을 새로고침하거나 숨깁니다.
- `turboism.event.subscribe` (`application`): 순수 이벤트 기반 갱신을 위해 임시 스냅샷 및 문서 수명 주기 이벤트를 구독합니다.

## 개인정보 보호 및 데이터

- Cubism Editor 프로세스 내부에서 완전히 로컬로 동작합니다.
- 사용자 데이터, 모델 콘텐츠 또는 원격 분석 정보를 수집, 저장, 전송하지 않습니다.

## 상태 및 제한 사항

- 상태: 프리뷰.
- 활성 Cubism 모델링 뷰가 필요하며, 애니메이션 타임라인을 보거나 열린 문서가 없을 때는 자동으로 숨겨집니다.
- Cubism의 기본 임시 스냅샷 메뉴 항목이나 기본 단축키는 가로채지 않습니다. 기본 메뉴로 변경한 경우 **스냅샷 상태 새로고침**(`Ctrl+Alt+R` 또는 **스냅샷 ▾** 메뉴)을 사용해 다시 동기화하세요.

## 문제 해결

- 임시 스냅샷 바가 보이지 않으면 활성 모델링 문서 뷰로 전환하세요.
- 플러그인을 비활성화하면 상단 캔버스 스트립이 즉시 제거되고 모든 이벤트 구독과 명령 등록이 해제됩니다.

## 변경 이력

### 0.70.20

- 4슬롯 상태 칩, 원클릭 캡처/전환/숨기기, Shift+클릭/우클릭 덮어쓰기, 전역 단축키, 이벤트 기반 수명 주기 동기화 및 5개 로캘 i18n을 포함한 뷰포트 임시 스냅샷 바 최초 릴리스.

## 지원 및 라이선스

- 버그 제보 및 기능 요청은 [Turboism 이슈 트래커](https://github.com/turboism/Turboism/issues)에 등록해 주세요.
- Turboism 프로젝트 라이선스에 따라 배포됩니다.
