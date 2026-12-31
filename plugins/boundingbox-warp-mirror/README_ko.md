---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.boundingbox-warp-mirror
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, symmetry, boundingbox
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: none
---

# 바운딩 박스 워프 미러

> **Turboism 공식 플러그인** · **상태: 프리뷰**

기존 바운딩 박스 오버레이 미러 워크플로우를 이식한 플러그인입니다. 오버레이 버튼으로 미러 방향 대화 상자를 열어 선택한 모든 Warp 디포머에 일괄 전체 객체 미러를 적용합니다. 대화형 Alt 드래그 미러인 `warp-deformer-alt-symmetry`를 보완하며 서로 간섭하지 않습니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.8` |
| 플러그인 ID | `dev.turboism.plugin.boundingbox-warp-mirror` |
| 카테고리 | `modeling` |
| 태그 | deformer, warp, editing, symmetry, boundingbox |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `none` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- 네이티브 바운딩 박스 오버레이에 미러 버튼(`boundingbox-warp-mirror.mirror`)을 추가합니다.
- 클릭 시 좌 → 우, 우 → 좌, 상 → 하, 하 → 상 네 방향과「하위 객체에 영향 주지 않음(do not affect child objects)」체크박스가 포함된 모달 대화 상자를 엽니다(최초 사용 시 체크됨, 토글 시 저장).
- 확인을 누르면 선택한 각 Warp 디포머의 전체 제어점 그리드를 미러링하며, 취소 시 아무것도 쓰지 않습니다.
- 하위 객체 보존이 활성화되면 모든 하위 객체(ArtMesh, 중첩 Warp, Rotation 디포머)가 현재 캔버스 지오메트리를 유지하며, 런타임이 이를 보장할 수 없을 경우 하위 객체를 임의로 건너뛰지 않고 작업을 거부합니다.
- 부모 쓰기와 모든 하위 보정이 단일 호스트 트랜잭션(단일 Undo 항목)으로 커밋되며 실패 시 사용자에게 사유를 알리고 롤백합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- Turboism 런타임으로 실행 중인 Cubism Editor 세션이 필요합니다.
- 검증된 정확한 Editor 모델 슬라이스가 필요하며, 미지원 호스트 버전에서는 서비스가 `UNAVAILABLE`을 보고하고 오버레이 버튼은 그대로 렌더링됩니다.
- 방향 레이블은 실제 적용 결과를 정확히 나타내며, 구버전 대화 상자의 좌/우 반전 배선은 의도적으로 바로잡았습니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. **플러그인 관리**에서 활성화, 비활성화 또는 제거할 수 있으며 활성화 상태에서만 오버레이 버튼이 표시됩니다.

## 사용 방법

1. 하나 이상의 Warp 디포머를 선택합니다(부모가 자식보다 먼저 적용됩니다).
2. 바운딩 박스 오버레이의 미러 버튼을 클릭합니다.
3. 방향을 고르고「하위 객체에 영향 주지 않음」옵션을 확인한 뒤 실행합니다.
4. 차단되거나 실패한 대상은 알림 목록에 표시되며 해당 대상에는 아무것도 기록되지 않습니다.

## 기능

- `cubism.deformer.read`
- `cubism.deformer.warp-mirror`

## 권한

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.ui.overlay.contribute`
- `turboism.config.plugin.read`
- `turboism.config.plugin.write`

## 개인정보 및 데이터

실시간 선택 상태와 모델 지오메트리를 읽으며 플러그인 설정에는 하위 객체 보존 체크박스 상태만 저장합니다. 외부로 데이터를 전송하지 않습니다.

## 상태 및 제한 사항

- 프리뷰 상태이며 전체 객체 미러링만 지원합니다(제어점 부분 집합 미지원). ArtMesh 및 Rotation 디포머는 미러 대상이 아닙니다.
- 잠긴 대상/하위 객체, Glue가 포함된 모델, 비저장 키폼 편집 컨텍스트, 퇴화 그리드, 풀 수 없는 보정 조건에서는 보존 보장을 약화하는 대신 작업을 거부합니다.

## 문제 해결

- 버튼 클릭 시 아무 반응이 없으면 Warp 디포머가 하나 이상 선택되었는지 확인하십시오.
- 대상이 차단으로 보고되면 알림에 표시된 타입화 사유(잠금 상태, Glue 존재, 보간 편집 컨텍스트, 보정 불가)를 확인하십시오.

## 변경 이력

### 0.68.8

- 설정 저장 로직을 공용 `:plugins:shared:settings-binding` 모듈로 마이그레이션했습니다.

### 0.68.7

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.68.6

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.5

- `MirrorDirectionDialog` 색상을 공용 `TurboismThemeTokens`로 마이그레이션하여 라이트/다크 테마와 실시간 Look and Feel 업데이트를 지원하고 SDK API 하한을 `[0.70.19,)`으로 상향했습니다.
- 모달 대화 상자와 알림의 부모 창을 `TurboismWindowFactory.editorOwner()`로 활성 Cubism Editor 창에 연결했습니다.

### 0.68.4

- 미러 작업 간 하위 객체 보존 옵션 상태를 기억하도록 개선했습니다.

### 0.68.3

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 정렬했습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

프로젝트 라이선스(Project License). 문제는 표준 Turboism 지원 채널로 보고해 주십시오.
