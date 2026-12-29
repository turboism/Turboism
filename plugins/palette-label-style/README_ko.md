---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.palette-label-style
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: appearance
tags: palette, labels, typography
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: embedded
---

# 팔레트 레이블 스타일 플러그인

> **Turboism 공식 플러그인** · **상태: 프리뷰**

디포머(Deformer), 파트(Part), 파라미터(Parameter) 팔레트 컨텍스트 메뉴에 텍스트 및 배경 색상 제어 기능을 추가합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.7` |
| 플러그인 ID | `dev.turboism.plugin.palette-label-style` |
| 카테고리 | `appearance` |
| 태그 | palette, labels, typography |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `embedded` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- 지원되는 팔레트 항목에 프리셋 색상, 초기화, 사용자 지정 색상 액션을 제공합니다.
- 일시적인 팔레트 외관 재정의와 네이티브 디포머 레이블 색상 쓰기를 조율합니다.
- 해당 모델이나 프로젝트가 다시 활성화될 때 프로젝트별로 저장된 색상을 자동 복원합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. 아래 호환성 블록에 기재된 검토된 정확한 Editor 아티팩트를 지원하며, 선언된 서비스와 기능을 사용할 수 있을 때만 각 호스트 기능을 제공합니다.
- **인터페이스 모드:** `embedded`.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 기본 포함되어 있으며 **플러그인 마켓**을 통해 제공됩니다. **플러그인 관리**에서 활성화, 비활성화 또는 제거할 수 있습니다.

## 사용 방법

1. 디포머, 파트 또는 파라미터 팔레트에서 항목을 선택하고 컨텍스트 메뉴를 엽니다.
2. 텍스트 색상 또는 배경 색상 하위 메뉴에서 프리셋, 지우기 또는 사용자 지정 색상을 선택합니다.
3. 프로젝트를 다시 열면 동일한 프로젝트와 객체 ID에 대해 저장된 색상이 자동 재생됩니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `ui.context-menu.contribute` | 지원 팔레트 컨텍스트 메뉴에 색상 하위 메뉴를 추가합니다. |
| `ui.appearance.modify` | 일시적 팔레트 텍스트/배경 색상 재정의를 적용합니다. |
| `ui.dialog.contribute` | 사용자 지정 색상 입력 대화 상자를 엽니다. |
| `cubism.model.read` | 선택한 객체와 복원 대상을 해석합니다. |
| `cubism.model.write` | 네이티브 디포머 레이블 색상을 기록합니다. |
| `cubism.project.read` | 저장 범위를 활성 프로젝트로 지정합니다. |
| `file.read` | 프로젝트별로 저장된 색상을 읽습니다. |
| `file.write` | 프로젝트별 색상을 저장하거나 초기화합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.action.register` | `application` | 팔레트 컨텍스트 메뉴에서 호출되는 레이블 텍스트/배경 색상 액션을 등록합니다. |
| `turboism.ui.context-menu.contribute` | `application` | 디포머, 파트, 파라미터 팔레트 컨텍스트 메뉴에 색상 하위 메뉴를 기여합니다. |
| `turboism.ui.appearance.modify` | `application` | 팔레트 항목 텍스트·배경 색상을 재정의하고 네이티브 디포머 레이블 색상을 설정합니다. |
| `turboism.ui.dialog.contribute` | `application` | 사용자 지정 색상 대화 상자를 엽니다. |
| `turboism.cubism.model.write` | `application` | 디포머 탭 배경 메뉴에서 네이티브 디포머 레이블 색상을 기록합니다. |
| `turboism.cubism.model.read` | `application` | 선택한 팔레트 객체를 해석하고 모델 열기 시 저장된 색상을 재생합니다. |
| `turboism.cubism.project.read` | `application` | 프로젝트별 레이블 색상 저장을 위한 활성 프로젝트 ID를 확인합니다. |
| `turboism.cubism.model.observe` | `application` | 모델 열기/생성 수명 주기 이벤트를 관찰해 저장된 색상을 복원합니다. |
| `turboism.event.subscribe` | `application` | 모델 파일 수명 주기 이벤트를 구독해 모델 열기 및 생성 시 저장된 색상을 복원합니다. |
| `turboism.file.read` | `application` | 프로젝트별 저장 색상 레코드를 읽습니다. |
| `turboism.file.write` | `application` | 색상 적용 또는 초기화 후 프로젝트별 설정을 저장합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 데이터 디렉터리에 `palette-label-style/colors-<projectId>.properties` 형식으로 프로젝트별 색상 레코드를 원자적으로 저장합니다(프로젝트/객체 ID, 팔레트 계열, 색상 대상, `#RRGGBB` 값 포함).

### 원격 측정

원격 측정을 전송하지 않습니다. 플러그인 수명 주기 및 오류 기록은 플러그인 ID와 함께 로컬 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 활성 프로젝트/모델 및 지원 팔레트 컨텍스트 메뉴·외관 서비스가 필요합니다.
- 잘못된 저장 레코드는 무시되며, 네이티브 디포머 색상과 일시적 팔레트 재정의는 서로 다른 호스트 경로를 사용하므로 가용성이 다를 수 있습니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 색상 하위 메뉴가 보이지 않음 | 지원되는 팔레트 항목인지와 컨텍스트 메뉴·외관 기능 가용성을 확인하십시오. |
| 색상이 복원되지 않음 | 동일한 프로젝트와 객체 ID가 활성인지 확인하고 저장소 읽기 진단을 점검하십시오. |
| 사용자 지정 색상이 거부됨 | 제공된 대화 상자에서 유효한 6자리 RGB 색상을 입력하십시오. |

## 변경 이력

### 0.68.7

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.6

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.5

- 저장된 레이블 스타일을 적용·재생할 때 `CubismModel.openReadScope()`와 계열별 공용 ID 인덱스를 사용하도록 개선했습니다.

### 0.68.4

- Turboism 0.70.18용 플러그인 아카이브를 재배포했습니다.

### 0.68.3

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 정렬했습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** 프로젝트 라이선스
- **플러그인 ID:** `dev.turboism.plugin.palette-label-style`
