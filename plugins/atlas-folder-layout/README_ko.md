---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-folders
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: texture-atlas, packing, auto-layout
turboismApi: "[0.67.4,)"
requiresCubism: true
interface: swing
---

# 폴더 아틀라스 레이아웃

> **Turboism 공식 플러그인** · **상태: 프리뷰**

최상위 파트(Part) 폴더별로 텍스처 페이지를 생성하며, 용량을 초과하는 폴더는 재귀적으로 분할합니다. 패킹 알고리즘은 라이브 레지스트리에서 동적으로 탐색하므로 특정 알고리즘 플러그인에 종속되지 않습니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.7` |
| 플러그인 ID | `dev.turboism.plugin.texture-atlas-folders` |
| 카테고리 | `modeling` |
| 태그 | texture-atlas, packing, auto-layout |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

최상위 파트 폴더 단위로 텍스처 페이지를 구성하고, 넘치는 폴더를 재귀적으로 분할합니다. 패킹 알고리즘은 실행 중인 레지스트리에서 자동 탐색되므로 특정 패킹 플러그인을 고정 요구하지 않습니다.

## 요구 사항 및 호환성

Java 17+, Turboism API `[0.67.4,)`, 편집 가능한 활성 Cubism 모델이 필요합니다. 전체 아틀라스 레이아웃을 지원하는 알고리즘 플러그인을 하나 이상 활성화하십시오.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치된 플러그인의 활성화, 비활성화 또는 제거는 **플러그인 관리(Plugin Management)**에서 수행할 수 있습니다. MaxRects-BSSF, Bitmask Nesting 또는 Dalsoo 같은 전체 아틀라스 지원 알고리즘 플러그인도 함께 활성화하십시오.

Bitmask Nesting과 Dalsoo는 가능한 경우 머티리얼 로컬 메시 윤곽을 사용하고, 미지원 소스는 전체 이미지 직사각형으로 명시적 폴백합니다. 패킹은 회전 없이 원본 크기를 유지하며, 폴더 순서에 따라 그룹화하되 남은 여백을 재사용하고 새 페이지를 만들기 전에 기존 페이지에 우선 배치합니다.

## 사용 방법

**Turboism → 파트 폴더별 아틀라스 정렬(Arrange Atlas by Part Folders)**을 엽니다. 최대 텍스처 변 길이(1024, 2048, 4096 또는 8192), 알고리즘, 여백, 패딩 및 자동 페이지 크기 조정을 선택합니다. 전체 아틀라스가 단일 실행 취소 가능 편집으로 교체되며 페이지 순서는 파트 트리를 따릅니다.

아틀라스가 아직 없는 새로 가져온 PSD에서는 네이티브 초기 배치 없이 출력 페이지를 직접 생성하고 텍스처 이미지를 만든 뒤 단일 Undo 편집으로 커밋하므로, 아틀라스 편집기를 따로 열어 확인할 필요가 없습니다.

## 기능

- `cubism.texture-atlas.layout`
- `cubism.model.read`
- `ui.menu.contribute`
- `ui.status.notify`

## 권한

- `turboism.action.register`
- `turboism.ui.menu.contribute`
- `turboism.ui.status.notify`
- `turboism.cubism.model.read`
- `turboism.cubism.model.write`

## 개인정보 및 데이터

에디터에서 활성 모델을 읽고 아틀라스 레이아웃을 기록합니다. 모델 데이터를 업로드하거나 네트워크 요청을 수행하지 않습니다.

## 상태 및 제한 사항

프리뷰 상태입니다. 현재 페이지만 지원하는 알고리즘은 목록에 표시되지만 전체 아틀라스 레이아웃에서는 비활성화됩니다. 메뉴는 MaxRects와 무관하게 표시되지만, 실제로 실행하려면 전체 아틀라스 지원 알고리즘이 하나 이상 활성화되어 있어야 합니다.

## 문제 해결

사용 가능한 알고리즘이 없으면 호환되는 알고리즘 플러그인을 활성화하십시오. 열린 아틀라스가 없으면 활성 모델에 아틀라스를 생성하거나 여십시오. 이전 레이아웃으로 되돌리려면 실행 취소(Undo)를 사용하십시오.

## 변경 이력

### 0.68.7

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.6

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.5

- Cubism 5.0–5.1 텍스처 아틀라스 호환성 추가 및 Turboism 0.70.19 런타임 유지보수 업데이트.

### 0.68.4

- Cubism 5.0에서 전체 폴더 레이아웃 기능 활성화.

### 0.68.3

- Cubism 5.3.05 호환성 선언 업데이트.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 정렬.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

재현 가능한 문제는 Editor 버전 및 선택한 알고리즘과 함께 https://github.com/turboism/Turboism/issues 에 보고해 주십시오. 저장소 프로젝트 라이선스가 적용됩니다.
