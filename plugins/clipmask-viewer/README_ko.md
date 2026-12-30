---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.clipmask-viewer
version: 0.69.1
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: clip-mask, viewer, graph
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 클립 마스크 뷰어

> **Turboism 공식 플러그인** · **상태: 프리뷰**

클립 마스크 관계, 중복 항목, 순서 충돌 및 관련 ArtMesh를 검사하며, Cubism Editor와의 양방향 선택 동기화 및 실행 취소 가능한 정규화·정리 기능을 제공합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.69.1` |
| 플러그인 ID | `dev.turboism.plugin.clipmask-viewer` |
| 카테고리 | `analysis` |
| 태그 | clip-mask, viewer, graph |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- Turboism 패널에 전용 섹션을 추가하고 Turboism 메뉴에 뷰어 열기 액션을 제공합니다.
- 필터링, 확대/축소, 새로 고침을 지원하는 그래프 보기, 마스크 중심 표 보기, 사용자 중심 표 보기를 제공합니다.
- Cubism Editor 선택 항목을 양방향으로 강조 표시·동기화(선택적 뷰포트 포커스 지원)하며, 선택한 GUID를 시스템 클립보드로 복사할 수 있습니다.
- 원클릭 실행 취소 가능한 순서 충돌 정규화, 인라인 단일 마스크 제거, 반전 마스크 전환, 전체 마스크 해제 트랜잭션 편집을 제공합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. 아래 호환성 블록에 기재된 검토된 정확한 Editor 아티팩트를 지원하며, 선언된 서비스와 기능을 사용할 수 있을 때만 각 호스트 기능을 제공합니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 기본 포함되어 있으며 **플러그인 마켓**을 통해 제공됩니다. **플러그인 관리**에서 활성화, 비활성화 또는 제거할 수 있습니다.

## 사용 방법

1. Turboism 패널 섹션이나 Turboism 메뉴에서 **클립 마스크 뷰어**를 엽니다.
2. 그래프 또는 표 보기를 선택한 뒤 필터링과 무관 노드 숨기기 토글로 결과를 좁힙니다.
3. 행이나 노드를 선택해 관계를 확인하고 Cubism Editor와 선택을 동기화합니다(더블 클릭 또는 뷰포트 포커스 활성화 시 포커스). 작업 표시줄이나 컨텍스트 메뉴에서 복사, 일괄 선택, 정규화, 정리 작업을 실행할 수 있습니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.clipmask.read` | 클립 마스크 및 ArtMesh 관계 스냅샷을 읽습니다. |
| `cubism.clipmask.replace-ordered-sources` | 정규화 및 인라인 편집을 위해 순서가 지정된 클립 마스크 교체를 적용합니다. |
| `cubism.transaction.real-write-undo` | 클립 마스크 편집을 실행 취소 가능한 Cubism Editor 트랜잭션으로 감쌉니다. |
| `ui.embedded-panel.contribute` | Turboism 패널에 실행 섹션을 추가합니다. |
| `ui.menu.contribute` | Turboism 메뉴에 뷰어 명령을 추가합니다. |
| `ui.status.notify` | 호스트 상태 알림을 통해 클립보드 복사 및 뷰어 결과를 보고합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 중복 검사기 및 뷰어를 위해 클립 마스크·ArtMesh 스냅샷과 에디터 선택 상태를 읽습니다. |
| `turboism.cubism.model.write` | `application` | Cubism Editor에서 ArtMesh를 선택하고 실행 취소 가능한 클립 마스크 순서 정규화 및 정리 편집을 커밋합니다. |
| `turboism.cubism.mesh.read` | `application` | 양방향 선택 동기화 및 클립 마스크 편집을 위해 ArtMesh 식별자를 확인합니다. |
| `turboism.ui.panel.contribute` | `application` | Turboism 패널에 접이식 클립 마스크 뷰어 섹션을 삽입합니다. |
| `turboism.action.register` | `application` | 탭 버튼과 메뉴 항목에 연결되는 `clipmask-viewer.open.viewer` 액션을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴에 클립 마스크 중복 검사기 항목을 추가합니다. |
| `turboism.ui.status.notify` | `application` | GUID 복사 결과를 알립니다. |
| `turboism.event.subscribe` | `application` | 선택 변경 관찰 구독자를 등록합니다. |
| `turboism.cubism.selection.observe` | `application` | 열려 있는 뷰어를 에디터 선택 변경과 동기화합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

모델 데이터나 플러그인 설정을 저장하지 않습니다. 사용자가 복사를 요청할 때만 선택한 GUID 텍스트를 시스템 클립보드에 기록합니다.

### 원격 측정

원격 측정을 전송하지 않습니다. 플러그인 수명 주기 및 오류 기록은 플러그인 ID와 함께 로컬 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 선택 또는 쓰기 서비스/권한을 사용할 수 없는 경우 읽기 전용 검사 모드로 안전하게 전환됩니다.
- 검토된 클립 마스크 및 선택 서비스가 필요하며 헤드리스 JVM에서는 Swing 뷰어를 열 수 없습니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 뷰어 액션이 보이지 않음 | 플러그인이 활성화되어 있고 패널/메뉴 기여 서비스를 사용할 수 있는지 확인하십시오. |
| 뷰어가 비어 있음 | ArtMesh와 클립 마스크 관계가 있는 모델을 연 뒤 새로 고침하십시오. |
| 창이 열리지 않음 | 헤드리스 환경이 아닌지, 로그에 클립 마스크 읽기 기능 불가 경고가 없는지 확인하십시오. |

## 변경 이력

### 0.69.1

- ArtPath, 오프스크린 Part, 오프스크린 Alias 클립 마스크 대상을 지원하고 유형 열, 그래프 노드 배지/툴팁 및 대상 유형 필터 토글을 추가했습니다.

### 0.69.0

- 선택적 뷰포트 포커스 및 에코 루프 방지 기능을 갖춘 Cubism Editor 양방향 선택 동기화를 추가했습니다.
- 순서 충돌 그룹화, 원클릭 실행 취소 가능한 순서 정규화, 인라인 단일 마스크 제거·반전 전환·전체 해제 기능(읽기 전용 폴백 포함)을 추가했습니다.

### 0.68.9

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.8

- 클립 마스크 뷰어 창과 그래프 팔레트 색상을 공용 `TurboismThemeTokens`로 마이그레이션하고 SDK API 하한을 `[0.70.19,)`으로 상향했습니다.

### 0.68.7

- `ClipMaskViewerPlugin`의 deprecated 단일 인자 `UiAccess.invokeLater(Runnable)` 폴백을 제거했습니다.

### 0.68.6

- Cubism 5.0에서 전체 클립 마스크 뷰어 기능을 활성화했습니다.

### 0.68.5

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.1

- README 메타데이터를 플러그인 디스크립터와 정렬했습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** 프로젝트 라이선스
- **플러그인 ID:** `dev.turboism.plugin.clipmask-viewer`
