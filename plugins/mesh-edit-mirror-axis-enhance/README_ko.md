---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mesh-edit-mirror-axis-enhance
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: embedded
---

# 메시 편집 미러 축 강화

> **Turboism 공식 플러그인** · **상태: 프리뷰**

메시와 디포머 상태를 검사하고 지원되는 메시 편집 UI에 유계 미러 축 각도 컨트롤을 추가합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.7` |
| 플러그인 ID | `dev.turboism.plugin.mesh-edit-mirror-axis-enhance` |
| 카테고리 | `modeling` |
| 태그 | mesh, artmesh, editing |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `embedded` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- 메시, 디포머 및 컨텍스트 개수를 보고하는 **메시 검사(Inspect Meshes)** 액션을 등록합니다.
- -180°에서 180°까지 0.1° 단위 조절 및 초기화 기능을 갖춘 미러 축 각도 컨트롤을 제공합니다.
- 검사와 각도 변경 모두 검증된 타입화 서비스를 사용합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.4,)`.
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

1. 기여된 액션에서 **메시 검사**를 실행해 현재 메시/디포머 컨텍스트를 확인합니다.
2. Cubism의 메시 편집 모드로 진입해 미러 축 각도 컨트롤을 찾습니다.
3. 각도를 조절하거나 초기화합니다. 이 컨트롤은 플러그인 설정이 아니라 현재 메시 편집 도구의 각도를 변경합니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.mesh.read` | 검사를 위해 메시 스냅샷을 읽습니다. |
| `cubism.deformer.read` | 검사를 위해 디포머 스냅샷을 읽습니다. |
| `cubism.mesh.mirror-axis-angle` | 현재 미러 축 도구 각도를 읽고 씁니다. |
| `ui.mesh-edit.mirror-axis-angle` | 지원되는 메시 편집 UI에 유계 각도 컨트롤을 추가합니다. |
| `ui.context-source.read` | 검사에 사용되는 타입화 액션 컨텍스트를 읽습니다. |
| `ui.status.notify` | 검사 결과 및 폴백 알림을 보고합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 검사기를 위해 메시와 디포머 스냅샷을 읽습니다. |
| `turboism.ui.context-source.read` | `application` | 검사 컨텍스트의 타입화 컨텍스트 소스를 읽습니다. |
| `turboism.ui.status.notify` | `application` | 검사 결과와 빈 상태 폴백을 알립니다. |
| `turboism.action.register` | `application` | 메시 검사 액션을 등록합니다. |
| `turboism.cubism.model.write` | `application` | 현재 메시 미러 축 도구 각도를 변경합니다. |
| `turboism.ui.panel.contribute` | `application` | Cubism 메시 편집기에 미러 축 각도 컨트롤을 기여합니다. |
| `turboism.event.subscribe` | `application` | 프로젝트 문서 생명주기 및 아카이브 설정 변경 이벤트를 구독합니다. |
| `turboism.cubism.project.read` | `application` | 모델별 미러 축 각도를 복원하거나 마이그레이션할 때 활성 프로젝트 문서를 식별합니다. |
| `turboism.file.read` | `application` | 플러그인 저장소에서 모델별로 저장된 미러 축 각도를 불러옵니다. |
| `turboism.file.write` | `application` | 모델별 미러 축 각도를 플러그인 저장소에 원자적으로 저장합니다. |
| `turboism.cubism.archive.read` | `application` | 프로젝트 아카이브에 포함된 `turboism/mirror-axis.json` 항목이 있을 때 이를 읽습니다. |
| `turboism.cubism.archive.write` | `application` | Turboism 설정에 따라 프로젝트 아카이브의 `turboism/mirror-axis.json` 항목을 쓰거나 제거합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 데이터를 저장하지 않습니다. 검사는 모델/컨텍스트 스냅샷만 읽으며 각도 컨트롤은 활성 메시 편집 도구 각도만 변경합니다.

### 원격 측정

원격 측정을 전송하지 않습니다. 플러그인 수명 주기 및 오류 기록은 플러그인 ID와 함께 로컬 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 검토된 메시, 디포머, 컨텍스트 소스, 미러 축, 메시 편집 UI 서비스가 필요합니다.
- 검사는 읽기 전용이며 정확한 호스트 통합을 사용할 수 없는 경우 미러 축 컨트롤이 생략됩니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 미러 컨트롤이 보이지 않음 | 플러그인이 활성화되어 있고 메시 편집 모드가 활성인지, 호스트가 미러 축 UI 서비스를 제공하는지 확인하십시오. |
| 검사에서 객체가 없다고 보고됨 | 메시나 디포머가 포함된 모델을 열고 관련 에디터 컨텍스트가 활성인지 확인하십시오. |
| 각도 변경이 거부됨 | 지원 범위(-180°~180°)를 확인하고 플러그인 로그에서 호스트 서비스 가용성을 점검하십시오. |

## 변경 이력

### 0.68.7

- 패키징된 플러그인 아티팩트를 라이브 플러그인 카탈로그와 맞추기 위해 패치 버전을 올렸습니다.

### 0.68.6

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.5

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.4

- 전체 기능 Cubism 호환성 선언을 검토된 5.0.00–5.1.03 버전까지 확장했습니다.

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
- **플러그인 ID:** `dev.turboism.plugin.mesh-edit-mirror-axis-enhance`
