---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.parameter-batch-transfer
version: 0.68.12
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: parameter, batch-edit, transfer
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 파라미터 일괄 전송

> **공식 Turboism 플러그인** · **상태: 프리뷰**

선택한 하나의 ArtMesh 또는 디포머에서 여러 대상 파라미터로 파라미터 바인딩을 전송합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.12` |
| 플러그인 ID | `dev.turboism.plugin.parameter-batch-transfer` |
| 카테고리 | `modeling` |
| 태그 | parameter, batch-edit, transfer |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 디포머, 파츠 및 캔버스 컨텍스트 메뉴에 일괄 전송 항목을 추가합니다.
- 선택한 하나의 ArtMesh, 워프 디포머 또는 회전 디포머를 기반으로 대상 선택 모달 세션을 구성합니다.
- 확인된 전송 작업을 선택적 반전 옵션과 함께 적용하고 각 결과를 보고합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. Turboism은 아래 호환성 블록에 나열된 검토 완료 Editor 버전만 허용하며, 이 플러그인은 선언된 서비스와 기능이 사용 가능할 때만 각 호스트 기능을 노출합니다.
- **인터페이스 모드:** `swing`.
- **플러그인 종속성:** 선언된 항목 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치된 플러그인의 활성화, 비활성화 또는 제거는 **플러그인 관리(Plugin Management)**에서 수행할 수 있습니다.

## 사용 방법

1. 이미 파라미터 바인딩이 있는 지원 대상 ArtMesh 또는 디포머를 정확히 하나 선택합니다.
2. 컨텍스트 메뉴를 열고 일괄 전송 명령을 선택합니다.
3. 대상 파라미터를 선택하고 필요한 경우 반전 옵션을 지정한 뒤 대화 상자를 확인하여 전송을 적용합니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.parameter.read` | 원본 바인딩과 사용 가능한 대상 파라미터를 읽습니다. |
| `cubism.parameter.write` | 확인된 바인딩 변경 사항을 기록합니다. |
| `cubism.parameter.bindings.transfer` | 선택적 반전 옵션을 포함하여 형식화된 바인딩 전송을 실행합니다. |
| `ui.context-menu.contribute` | 지원되는 컨텍스트 메뉴에 일괄 전송 실행 항목을 추가합니다. |
| `ui.status.notify` | 사전 조건 및 전송 결과를 알립니다. |

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 전송 세션을 위해 선택한 개체의 파라미터 바인딩과 모델 파라미터 목록을 읽습니다. |
| `turboism.cubism.model.write` | `application` | 형식화된 Editor 작성 API를 통해 확인된 파라미터 바인딩 전송을 적용합니다. |
| `turboism.action.register` | `application` | 컨텍스트 메뉴 항목에 연결된 일괄 전송 열기 작업을 등록합니다. |
| `turboism.ui.context-menu.contribute` | `application` | 디포머 탭, 파츠 탭 및 캔버스 컨텍스트 메뉴에 일괄 전송 항목을 노출합니다. |
| `turboism.ui.status.notify` | `application` | 전송 결과 및 사전 조건 건너뛰기를 알립니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 데이터를 영구 저장하지 않습니다. 선택한 개체의 바인딩 상태를 읽고 확인된 대상 바인딩을 기록합니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 지원되는 원본 개체 정확히 하나와 기존 원본 바인딩 하나 이상이 필요합니다.
- 확인된 대상 행은 개별적으로 전송되며, 플러그인은 단일 통합 실행 취소 그룹을 보장하지 않습니다.
- 헤드리스 JVM 환경에서는 모달 Swing 대화 상자를 사용할 수 없습니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 컨텍스트 명령이 표시되지 않음 | 디포머, 파츠 또는 캔버스 컨텍스트에서 지원되는 개체를 하나 선택했는지 확인하세요. |
| 대화 상자에 원본 바인딩이 없음 | 기존 파라미터 바인딩이 있는 개체를 선택하세요. |
| 전송이 건너뛰어짐 | 대상 유효성, 선택 상태 및 거부된 행에 대한 상태 알림을 확인하세요. |

## 변경 이력

### 0.68.12

- 대화 상자에 「좌우 미러 자동 일치 (L/R)」 버튼을 추가하고, 접두사·접미사·구분자·CJK 인접 및 카멜케이스 내부의 좌우 대칭 파라미터까지 유사 변경 연동을 확장했습니다.

### 0.68.11

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.10

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.9

- 반복적인 모델 컬렉션 스캔을 방지하기 위해 전송 세션 준비 읽기를 `CubismModel.openReadScope()`로 래핑했습니다.
- `TurboismWindowFactory.editorOwner()`를 통해 일괄 전송 모달 대화 상자의 부모를 활성 Cubism Editor 창으로 지정했습니다.

### 0.68.8

- Turboism 0.70.18용 플러그인 아카이브를 다시 게시했습니다.

### 0.68.7

- 전송 행과 대상 파라미터를 파라미터 팔레트 트리 순서대로 정렬했습니다.

### 0.68.6

- 전송 행과 대상 파라미터를 파라미터 팔레트와 일치하는 모델 파라미터 순서대로 정렬했습니다.

### 0.68.5

- 일괄 파라미터 전송 중 다중 개체 선택, 소유자 범위 필터링 및 진행률 피드백을 지원합니다(`#505`).

### 0.68.4

- 네이티브 스타일의 유사 파라미터 자동 치환 확인, 대화 상자 레이아웃 정렬, 중복 이름 페어링 방지 및 일괄 전송의 단일 실행 취소 트랜잭션 통합을 추가했습니다.

### 0.68.3

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 일치시켰습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.parameter-batch-transfer`
