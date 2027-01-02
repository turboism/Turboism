---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.shape-paste-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: shape, paste, mirror, keyform, rigging, workbench
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 셰이프 붙여넣기 워크벤치 (Shape Paste Workbench)

> **Turboism 공식 플러그인** · **상태: 개발 중**

11개 네이티브 속성 선택 필터, 가로/세로 미러 붙여넣기, 블렌드 가중치 조절, 호스트 설정 동기화 및 사용자 프리셋 영속 저장을 제공하는 이벤트 기반 비모달 Swing 워크벤치 플러그인입니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.0` |
| 플러그인 ID | `dev.turboism.plugin.shape-paste-workbench` |
| 카테고리 | `modeling` |
| 태그 | shape, paste, mirror, keyform, rigging, workbench |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **비모달 헤드리스 셰이프 스냅샷 워크플로:** `ShapeCopyPasteService.copyShapes`를 통해 시스템 클립보드를 건드리지 않고 현재 보간된 셰이프를 캡처하며, 객체 ID·종류·정점 수·가중치 수를 확인하고 재캡처/문서 전환/플러그인 종료 시 세션을 자동 해제합니다.
- **11개 네이티브 속성 선택 필터 (Cubism 5.2+):** 지오메트리 및 외형(위치, 불투명도, 그리기 순서, 곱하기 색상, 스크린 색상), 회전 디포머(각도, 스케일), 아트패스 스트로크(두께, 색상, 불투명도, 코너)를 개별 토글하고 전체 선택/해제/반전할 수 있습니다.
- **미러 붙여넣기 및 블렌드 가중치 제어:** Cubism 5.2+에서 `MirrorAxis`(`NONE`, `HORIZONTAL`, `VERTICAL`), 축 위치, 워프 디포머 정점 순서 조정, 회전 각도 반전을 설정합니다. 모든 지원 버전에서 `[0.0, 1.0]` 블렌드 가중치, 키폼 덮어쓰기 및 호스트 설정 읽기/동기화가 동작합니다.
- **프리셋 관리 및 명령 팔레트 빠른 작업:** 5개의 기본 프리셋과 `StorageRoot.DATA`에 UTF-8 JSON으로 영속 저장되는 사용자 프리셋 CRUD를 제공하며, 모든 붙여넣기는 단일 네이티브 Undo 그룹으로 커밋됩니다.
- **완전 이벤트 기반 · 무폴링:** `ProjectDocumentLifecycleEvent.After`, `HistoryLifecycleEvent.After`, `ModelObjectLifecycleEvent.After`, `ShapeCopyPasteLifecycleEvent.After`만 구독하며 타이머나 폴링 루프를 사용하지 않습니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism 요구 사항:** Cubism이 필요하며 공개 `dev.turboism.sdk` 계약만 사용합니다(아래 자동 생성 호환성 블록 참조). Cubism 5.2 미만에서는 선택적 속성 필터와 미러 컨트롤이 안내 메시지와 함께 자동 비활성화되며 핵심 블렌드 붙여넣기와 호스트 설정 동기화는 유지됩니다. Cubism 5.3+에서는 `PART` 및 `ALIAS` 객체 선택도 지원합니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 플러그인은 현재 **개발 전용** 소스 저장소 플러그인입니다. 개발 런타임에서 빌드 및 로드한 뒤 **Turboism -> 플러그인 관리**에서 **셰이프 붙여넣기 워크벤치**를 활성화하세요.

## 사용 방법

1. Cubism Editor에서 모델 문서를 엽니다.
2. **Turboism -> 셰이프 붙여넣기 워크벤치...**를 열거나 `Turboism` 메뉴 또는 명령 팔레트에서 다음 등록된 명령을 실행합니다.
   - `dev.turboism.plugin.shape-paste-workbench.open-workbench`: 비모달 셰이프 붙여넣기 워크벤치 대화 상자를 엽니다.
   - `dev.turboism.plugin.shape-paste-workbench.capture-selection`: 현재 선택을 헤드리스 셰이프 복사 세션으로 캡처합니다.
   - `dev.turboism.plugin.shape-paste-workbench.apply-last-preset`: 마지막으로 사용한 프리셋을 현재 선택에 적용합니다.
   - `dev.turboism.plugin.shape-paste-workbench.apply-mirror-positions`: 현재 선택에 수평 미러(위치 전용) 붙여넣기를 적용합니다.
3. 현재 선택 또는 검색 목록에서 원본 셰이프 스냅샷을 캡처합니다.
4. 프리셋 또는 11개 속성 필터, 미러 옵션, 블렌드 가중치를 구성합니다.
5. 대상 객체를 선택한 뒤 **붙여넣기 적용 (단일 실행 취소)**을 클릭합니다.

## 기능 선언 (Capabilities)

선언 없음.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 문서, 히스토리, 모델 객체 및 셰이프 복사/붙여넣기 라이프사이클 이벤트를 구독하여 폴링 없이 상태를 갱신하고 스냅샷을 해제합니다. |
| `turboism.action.register` | `application` | 명령 팔레트에서 사용할 워크벤치 및 원클릭 캡처/붙여넣기 액션을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴에 워크벤치 및 빠른 작업 항목을 추가합니다. |
| `turboism.cubism.model.read` | `application` | 활성 모델 객체 목록, 현재 선택, 헤드리스 셰이프 스냅샷 및 호스트 블렌드 설정을 읽습니다. |
| `turboism.cubism.model.write` | `application` | 단일 네이티브 Undo 그룹 내에서 선택/미러/블렌드 붙여넣기를 적용하고 호스트 설정을 업데이트합니다. |
| `turboism.file.read` | `application` | 플러그인 데이터 저장소에서 사용자 프리셋을 불러옵니다. |
| `turboism.file.write` | `application` | 사용자 프리셋을 UTF-8 JSON 형식으로 플러그인 데이터 저장소에 저장합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

사용자 프리셋과 마지막 사용 프리셋 ID만 `PluginStorage`를 통해 `StorageRoot.DATA`(`shape-paste-workbench/presets.json`)에 저장합니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다.

## 상태 및 제한 사항

- **상태:** 개발 중.
- 11개 속성 선택 필터 및 미러 붙여넣기는 Cubism Editor 5.2.00 이상이 필요합니다.
- `PART` 및 `ALIAS` 객체 선택은 Cubism Editor 5.3.00 이상이 필요합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 속성 체크박스와 미러 컨트롤이 비활성화됨 | Cubism 5.2 미만 버전을 실행 중입니다. 핵심 블렌드 붙여넣기와 호스트 설정은 계속 사용할 수 있습니다. |
| 붙여넣기 시 타입 불일치 또는 잘못된 상태 오류 표시 | 원본 스냅샷과 대상 객체의 타입 호환성 및 활성 키폼을 확인하세요. 현재 설정과 스냅샷은 유지됩니다. |
| 스냅샷이 오래됨으로 표시됨 | **스냅샷 새로 고침**을 클릭하거나 원본을 다시 캡처하세요. |

## 변경 이력

### 0.1.0

- 초기 개발 릴리스: 비모달 셰이프 스냅샷 캡처, 11개 속성 선택 필터, 가로/세로 미러 붙여넣기, 블렌드 가중치 및 호스트 설정 동기화, 기본 프리셋 5종 + JSON 사용자 프리셋 영속 저장, 명령 팔레트 빠른 작업 추가.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.shape-paste-workbench`
