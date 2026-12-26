---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.warp-row-column-deform
version: 0.1.3
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, temporary-deform
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: none
---

# 워프 디포머 행/열 일괄 변형

> **공식 Turboism 플러그인** · **상태: 프리뷰**

바깥쪽 가장자리 핸들이나 그리드 직접 선택을 통해 워프 디포머(Warp Deformer)의 제어점을 전체 행 또는 전체 열 단위로 이동할 수 있는 사용자 지정 임시 변형 도구를 추가합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.3` |
| 플러그인 ID | `dev.turboism.plugin.warp-row-column-deform` |
| 카테고리 | `modeling` |
| 태그 | deformer, warp, editing, temporary-deform |
| Cubism 필요 | 예 |
| 인터페이스 | `none` |
| 라이선스 | Project License |

## 주요 기능

- **모델링 -> 임시 변형 도구** 및 **도구 세부 정보**의 변형 방식 드롭다운에서 접근할 수 있는 사용자 지정 임시 변형 도구를 등록합니다.
- 행 이동용 좌/우 바깥 핸들과 열 이동용 상/하 바깥 핸들을 표시하며, **축 모드(Axis Mode)**(`Auto`, `Row Only`, `Column Only`)를 통해 그리드 선/점 직접 드래그도 지원합니다.
- 편집 레벨 2에서는 베지어 앵커 핸들, 편집 레벨 3에서는 변환 분할점을 자동 대상으로 삼으며, **제어 그리드(Control Grid)**(`Auto`, `Bezier`, `Conversion`) 옵션으로 수동 지정할 수 있습니다.
- 모든 드래그 스트로크를 Cubism 네이티브 Undo/Redo 스택에 기록하고, 마우스를 올리거나 드래그 중인 행/열을 캔버스에 강조 표시합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.4,)`.
- Turboism premain 에이전트를 통해 실행된 Cubism Editor 5.x 세션이 필요합니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

Turboism 0.70.3-beta.4부터 기본 포함됩니다.
호환 빌드에 플러그인이 없다면 플러그인 마켓에서 설치하세요.
이전 Turboism 빌드에서는 필요한 임시 변형 SDK를 얻기 위해 먼저 업그레이드해야 합니다.
플러그인을 활성화하면 모델링 메뉴와 도구 세부 정보 드롭다운에 표시됩니다.

## 사용 방법

1. 모델링 뷰에서 하나 이상의 워프 디포머를 선택합니다.
2. **모델링 -> 임시 변형 도구** 또는 **도구 세부 정보 -> 변형 방식** 드롭다운에서 **Temporary Row / Column Deform**을 선택합니다.
3. 바깥쪽 행/열 핸들을 드래그하거나 도구 세부 정보에서 **축 모드**를 `Row Only` / `Column Only`로 전환해 그리드 점이나 선분을 직접 드래그합니다. `Shift` 키를 누르면 직교 방향으로 이동을 제한할 수 있습니다.
4. **바인딩 해제(Unbind)**를 클릭하거나 다른 도구를 선택해 종료합니다.

## 선언된 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.ui.menu.contribute`

## 개인정보 및 데이터

로컬 캔버스에서 선택한 워프 디포머의 그리드만 읽으며, 어떤 데이터도 저장하거나 외부로 전송하지 않습니다.

## 상태 및 제한 사항

- 프리뷰 상태입니다. 선택한 워프 디포머를 대상으로 동작합니다.

## 문제 해결

- **도구 항목이 활성화되지 않는 경우**: 편집 가능한 워프 디포머가 하나 이상 선택되어 있는지, 그리고 Turboism premain 에이전트가 정상적으로 연결되었는지 확인하세요.
- **베지어 그리드를 사용할 수 없는 경우**: 도구 세부 정보에서 **제어 그리드**를 `Conversion Division`으로 변경하거나 편집 레벨 2에서 작업하세요.

## 변경 이력

### 0.1.3

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.1.2

- Turboism 0.70.19 대응 호환성 및 런타임 유지보수 업데이트.

### 0.1.1

- 0.70.4에서 처음 도입된 SDK 임시 변형 타입을 링크하므로 최소 API 버전을 0.70.4로 상향.

### 0.1.0

- 워프 디포머 전체 행 및 전체 열 임시 편집을 구현한 최초 릴리스.

## 지원 및 라이선스

Project License에 따라 제공됩니다. 문제는 표준 Turboism 지원 채널로 제보해 주세요.
