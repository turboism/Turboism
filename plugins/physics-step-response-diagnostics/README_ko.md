---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-step-response-diagnostics
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 물리 스텝 응답 진단

> **공식 Turboism 플러그인** · **상태: 개발 중**

Cubism 물리 시뮬레이터 파라미터 패널 내부에 이벤트 기반 60Hz 결정론적 스텝 응답 진단 곡선(피크 포화도, 클리핑 경고, 안정화 시간)을 표시합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.0` |
| 플러그인 ID | `dev.turboism.plugin.physics-step-response-diagnostics` |
| 카테고리 | `modeling` |
| 태그 | physics, simulation |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **60Hz 결정론적 스텝 응답 곡선:** `PhysicsSimulatorService#simulateTransientAsync`로 읽기 전용 1.0초 유지 및 3.5초 해제 시뮬레이션을 실행하여 입력 파형과 선택한 그룹의 각 출력 채널을 `HostPanelSurfaceService`에 그립니다.
- **피크 포화도 및 클리핑 경고:** 클램핑 전 도달값을 기준으로 채널별 피크 포화도(%)를 표시하고 100%(`±1.0` 경계)를 초과하는 채널에 클리핑 경고를 표시합니다.
- **안정화 시간 진단:** 각 출력 채널의 안정화 시간(초)을 범례에 표시합니다.
- **완전 이벤트 기반, 폴링 없음:** 그룹 변경, 설정 리비전 변경, 섹션 펼침, 또는 **스텝 응답 다시 계산** 클릭 시에만 재계산하며 접힌 상태에서는 시뮬레이션을 건너뜁니다.
- **접힘 상태 저장 및 공존:** 재시작 후에도 접힘 상태를 유지하며 **Physics Runtime Parameter Monitor**와 같은 슬롯에서 공존합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. 지원되는 검토 완료 버전은 아래 호환성 블록을 참조하세요. `HostPanelSurfaceService`가 사용 가능한 경우에만 활성화됩니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 선언된 의존성 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 플러그인은 개발 전용 소스 저장소 플러그인(**development-only**)입니다. 현재 표준 Turboism 릴리스 패키지에 포함되어 있지 않으며 공식 플러그인 마켓에서도 배포되지 않습니다.

1. 이 저장소의 개발 런타임에서 이 플러그인을 빌드하고 로드합니다.
2. **Turboism → 플러그인 관리**에서 **Physics Step Response Diagnostics**를 활성화합니다.
3. Cubism Editor에서 **모델링 → 물리/장면 블렌드 설정 열기**를 엽니다.

## 사용 방법

1. 활성 모델의 **물리/장면 블렌드 설정** 창을 열고 물리 그룹을 선택합니다.
2. 파라미터 목록 상단의 **스텝 응답** 섹션에서 입력 파형, 출력 곡선, `±1.0` 경계, 피크 포화도, 안정화 시간을 확인합니다.
3. 물리 설정을 조정하면 설정 변경 이벤트에 따라 곡선이 자동으로 재계산됩니다.
4. **↻ 스텝 응답 다시 계산**을 클릭해 수동 재계산하거나 헤더를 클릭해 섹션을 접을 수 있습니다.

## 기능(Capabilities)

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

플러그인 매니페스트에 선언된 권한이 없습니다.

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

표준 Java 사용자 환경설정(`turboism/plugin/physics-step-response-diagnostics`)에 접힘 상태(`collapsed`)만 저장합니다. `.cmo3` 프로젝트 파일을 수정하지 않습니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다. 플러그인 생명주기 및 오류 기록은 플러그인 ID와 함께 Turboism 세션 로그 및 Cubism 호스트 로그에 기록될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 개발 중.
- Cubism 호스트에서 `HostPanelSurfaceService` 및 `PhysicsSimulatorService`가 활성화되어 있어야 합니다.
- 읽기 전용 과도 시뮬레이션을 실행하고 각 슬라이스 후 라이브 포즈를 복원합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 스텝 응답 섹션이 표시되지 않음 | 물리 설정 창을 열기 전에 플러그인이 활성화되었는지 확인하거나 창을 다시 여세요. |
| 그래프가 갱신되지 않음 | **스텝 응답** 헤더를 클릭해 펼치세요. 접힌 상태에서는 시뮬레이션을 건너뜁니다. |
| 100% 초과 클리핑 경고 표시 | 출력 배율이나 입력 가중치를 낮춰 피크 도달값을 `±1.0` 이내로 유지하세요. |

## 변경 이력

### 0.1.0

- 물리 시뮬레이터 파라미터 패널 내 이벤트 기반 60Hz 결정론적 스텝 응답 진단 곡선 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.physics-step-response-diagnostics`
