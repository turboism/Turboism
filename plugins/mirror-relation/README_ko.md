---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mirror-relation
version: 0.70.18
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mirror, symmetry, deformer, artmesh, parts-tree
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 미러 관계 (Mirror Relation)

> **공식 Turboism 플러그인** · **상태: 프리뷰**

글루(Glue)에서 영감을 받은 양방향 미러 관계 플러그인으로, 아트메쉬·워프 디포머·회전 디포머에 대해 실시간 동기화, 토폴로지 검증, 파라미터 매핑, 파츠 트리 사용자 지정 노드를 제공합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.70.18` |
| 플러그인 ID | `dev.turboism.plugin.mirror-relation` |
| 카테고리 | `modeling` |
| 태그 | mirror, symmetry, deformer, artmesh, parts-tree |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

Mirror Relation은 같은 종류의 두 Cubism 오브젝트(아트메쉬 쌍, 워프 디포머 쌍 또는 회전 디포머 쌍)를 양방향 실시간 미러 쌍으로 연결합니다. 한쪽을 편집하면 지오메트리, 파라미터 바인딩, 불투명도, 그리기 순서, 블렌드셰이프 변형이 단일 네이티브 Cubism Undo 단계 안에서 상대 오브젝트에 동기화됩니다. 각 관계는 네이티브 `.cmo3` 오브젝트 그래프를 수정하지 않고 파츠 팔레트 트리의 합성 사용자 지정 노드로 표시됩니다.

## 요구 사항 및 호환성

Turboism 0.70.7 이상과 열려 있는 Cubism 모델이 필요합니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

Mirror Relation은 표준 Turboism 릴리스 패키지에 기본 포함되며 공식 플러그인 마켓에서도 설치할 수 있습니다. **Turboism -> 플러그인 관리**에서 활성화하세요.

## 사용 방법

1. **미러 복제 및 연결(진입점 1):** 아트메쉬, 워프 디포머 또는 회전 디포머 하나를 선택하고 파츠·디포머·작업 공간 우클릭 메뉴에서 **미러 복제 및 미러 관계 생성...**을 선택합니다. 미러 축, 제어점 위치 반전(동일 방향 눈동자 이동 시 해제), 파라미터 매핑, 값 반전, 파츠 트리 위치를 설정한 뒤 확인합니다.
2. **기존 두 오브젝트 연결(진입점 2):** 같은 종류의 오브젝트 두 개를 선택하고 **미러 관계 생성...**을 선택합니다. 두 오브젝트의 중점 축과 가장 가까운 상위 파츠가 기본 선택되며, 확인 버튼을 활성화하기 전에 엄격한 1:1 정점-간선 토폴로지 대응을 검증합니다.
3. **실시간 편집:** 한쪽을 평소처럼 편집하면 반대쪽에 즉시 미러(또는 동일 방향) 변형이 반영됩니다. 단일 실행 취소(`Ctrl+Z`)로 양쪽이 함께 되돌려집니다. 양쪽을 동시에 편집하면 경고 대화상자와 함께 차단 및 복구됩니다.
4. **인스펙터 및 파츠 트리 관리:** 파츠 트리의 합성 미러 관계 노드를 선택하면 Cubism 기본 인스펙터에서 직접 설정을 편집하고 동기화 일시 중지/재개, 미러/동일 위치 모드 전환, 1회 동기화, 양쪽 선택, 드래그 앤 드롭 부모 변경, 바인딩 해제를 수행할 수 있습니다. 바인딩을 해제하면 관계 메타데이터만 삭제되며 두 네이티브 오브젝트는 독립적으로 유지됩니다.

## 선언된 기능

- `ui.context-menu.contribute`
- `ui.dialog.contribute`
- `ui.status.notify`
- `cubism.model.read`
- `cubism.model.write`
- `cubism.model.observe`
- `file.read`
- `file.write`

## 권한

- `turboism.action.register`: 미러 관계 생성, 구성, 바인딩 해제 액션을 등록합니다.
- `turboism.ui.context-menu.contribute`: 파츠, 디포머, 작업 공간 컨텍스트 메뉴에 미러 관계 항목을 추가합니다.
- `turboism.ui.panel.contribute`: Cubism 파츠 트리에 합성 미러 관계 사용자 지정 오브젝트를 등록합니다.
- `turboism.ui.dialog.contribute`: 미러 관계 구성 대화상자 및 동시 편집 충돌 대화상자를 엽니다.
- `turboism.ui.status.notify`: 생성, 동기화, 바인딩 해제 상태 알림을 표시합니다.
- `turboism.cubism.model.read`: 오브젝트 지오메트리, 토폴로지, 파츠 계층, 바인딩된 파라미터를 읽습니다.
- `turboism.cubism.model.write`: 미러 복제본과 대응 파라미터를 생성하고 네이티브 Undo 내에서 실시간 미러 동기화를 적용합니다.
- `turboism.cubism.model.observe`: 모델 열기 시 저장된 미러 관계를 복원하고 닫기 시 정리합니다.
- `turboism.event.subscribe`: 프로젝트 문서 생명주기 이벤트를 구독하여 열기·전환·닫기 시 이벤트 기반으로 로드합니다.
- `turboism.cubism.project.read`: 활성 문서를 식별하는 프로젝트 문서 생명주기 상태를 수신합니다.
- `turboism.file.read`: 플러그인 저장소에서 모델별 미러 관계 설정을 불러옵니다.
- `turboism.file.write`: 플러그인 저장소에 모델별 미러 관계 설정을 원자적으로 저장합니다.
- `turboism.cubism.archive.read`: 프로젝트 아카이브에 포함된 `turboism/mirror-relation.json` 항목이 있을 때 이를 읽습니다.
- `turboism.cubism.archive.write`: Turboism 설정에 따라 프로젝트 아카이브의 `turboism/mirror-relation.json` 항목을 쓰거나 제거합니다.

## 개인정보 및 데이터

Mirror Relation은 모델별 관계 정의를 플러그인 샌드박스 데이터 디렉터리에 로컬로 저장합니다. 모델 데이터나 텔레메트리는 외부로 전송되지 않으며 `.cmo3` 파일은 100% 표준 Cubism 데이터로 유지됩니다.

## 상태 및 제한 사항

이 플러그인은 프리뷰 상태로 기본 번들 및 공식 플러그인 마켓에 배포됩니다. 기존 아트메쉬 두 개를 연결하려면 엄격한 1:1 정점·간선·삼각형 동형이 필요합니다. 관계가 활성화된 동안 양쪽 끝점을 동시에 편집하는 작업은 의도적으로 차단됩니다.

## 문제 해결

- **연결 대화상자에서 확인 버튼이 비활성화된 경우:** 선택한 두 오브젝트가 지정된 미러 축 기준으로 1:1 점-선 토폴로지 대응을 만족하지 않습니다. 정점/간선/그리드 수를 확인하거나 미러 축을 바꾼 뒤 **토폴로지 다시 확인**을 클릭하세요.
- **편집 중 충돌 대화상자가 나타나는 경우:** 미러 쌍의 양쪽이 동시에 선택되거나 수정되었습니다. 한쪽만 선택해 편집하거나 파츠 트리 눈 아이콘으로 동기화를 일시 중지하거나 바인딩을 해제하세요.

## 변경 이력

### 0.70.18

- 플러그인 내부 구조를 `domain/`, `service/`, `ui/` 하위 패키지로 재구성하고 `MirrorRelationPlugin`을 응집도 높은 협력 객체들로 분리했습니다.

### 0.70.17

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.70.16

- 남은 생명주기 리스너를 전역 AWT 훅에서 강타입 SDK 생명주기 이벤트로 마이그레이션.

### 0.70.15

- Turboism 0.70.18용 플러그인 아카이브 재배포.

### 0.70.14

- 마지막 선택한 미러 축을 실시간 저장하고 비호환 시 중점 축을 우선 사용하도록 개선.

### 0.70.13

- 생성 대화상자를 열기 전에 1:1 토폴로지 검증을 먼저 수행하고 비호환 시 즉시 오류 표시.

### 0.70.12

- 이미 연결된 오브젝트의 중복·겹침 관계 생성 방지 및 로드 시 자동 중복 제거.

### 0.70.11

- 모델 저장 시에만 미러 관계를 영구 저장하고 프로젝트 파일별로 격리하여 템플릿 파생 프로젝트 충돌 방지.

### 0.70.10

- 폴링 기반 모델 감시를 `ProjectDocumentLifecycleEvent` 기반 이벤트 로드로 교체.

### 0.70.9

- 콜드 스타트 복원 수정 및 키 바인딩 시 오탐 충돌 대화상자 억제.

### 0.70.8

- 영구 모델 GUID를 사용해 저장된 미러 관계 복원.

### 0.70.7

- 최초 릴리스. 아트메쉬·워프·회전 디포머 양방향 미러 관계 및 인스펙터·토폴로지 검증·통합 Undo 지원.

## 지원 및 라이선스

Turboism Project License에 따라 배포됩니다. 문제는 Turboism 이슈 트래커에 제보해 주세요.
