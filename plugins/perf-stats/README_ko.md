---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.perf-stats
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: performance
tags: metrics, diagnostics
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: swing
---

# 성능 통계

> **공식 Turboism 플러그인** · **상태: 프리뷰**

실시간 Cubism CPU 및 JVM 메모리(Heap 및 Non-Heap) 통계를 표시합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.8` |
| 플러그인 ID | `dev.turboism.plugin.perf-stats` |
| 카테고리 | `performance` |
| 태그 | metrics, diagnostics |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 내장 성능 패널과 독립 실행형 성능 모니터 창을 추가합니다.
- 공유 런타임 통계 소스를 초당 한 번 샘플링하고 최대 120개 포인트의 차트 기록을 유지합니다.
- Cubism 상태 영역에 간단한 CPU 백분율을 표시하며 표시 값이 변경될 때만 다시 게시합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.68.1,)`.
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

1. 상시 확인 가능한 간단한 차트를 보려면 내장 성능 패널을 엽니다.
2. **Turboism → 성능 모니터(Performance Monitor)**를 사용하여 독립 실행형 창을 엽니다.
3. CPU 및 통합 JVM 메모리(Heap 및 Non-Heap) 추이를 확인합니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `performance.stats.read` | 로컬 Cubism 프로세스 및 JVM 성능 샘플을 읽습니다. |
| `ui.embedded-panel.contribute` | Cubism UI에 실시간 차트 패널을 추가합니다. |

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.performance.stats.read` | `application` | 실시간 차트를 위해 Cubism 프로세스 CPU 및 JVM 메모리 통계를 읽습니다. |
| `turboism.ui.status.notify` | `application` | Cubism 상태 표시줄에 상주하는 간단한 CPU 백분율 레이블을 표시합니다. |
| `turboism.ui.panel.contribute` | `application` | Cubism 팔레트 영역에 내장 성능 차트 패널을 추가합니다. |
| `turboism.action.register` | `application` | 성능 모니터 창 작업을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 최상위 메뉴에 성능 모니터 항목을 추가합니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

샘플을 영구 저장하지 않습니다. 메트릭과 차트 기록은 메모리에만 유지되며 플러그인 수명 주기에 따라 지워집니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 런타임 성능 통계 서비스 및 지원되는 패널/상태 UI 통합이 필요합니다.
- 차트는 진단 샘플이며 벤치마크 보장이 아닙니다. 지원되지 않는 메트릭은 사용 불가로 표시될 수 있습니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 패널 또는 메뉴가 표시되지 않음 | 플러그인이 활성화되어 있고 패널/메뉴 기여 서비스가 사용 가능한지 확인하세요. |
| 차트에 데이터가 표시되지 않음 | 1초 샘플러를 기다리고 로그에서 성능 프로브 사용 가능 여부를 확인하세요. |
| CPU 레이블이 사라짐 | 상태 알림 사용 가능 여부와 플러그인이 비활성화되었거나 다시 로드되었는지 확인하세요. |

## 변경 이력

### 0.68.8

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.7

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.6

- 독립 실행형 성능 모니터 창의 1 Hz 반복 Swing 타이머를 이벤트 기반 `ChartStore` 추가 리스너로 교체했습니다.

### 0.68.5

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.1

- 프레임워크 스케줄러를 통해 UI 정리를 바인딩하고, 비활성화 또는 재활성화 후 대기 중인 오래된 창 열기 요청을 거부합니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.perf-stats`
