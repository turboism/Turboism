---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-runtime-parameter-monitor
version: 0.1.2
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 물리 런타임 파라미터 모니터

> **공식 Turboism 플러그인** · **상태: 프리뷰**

Cubism 물리 시뮬레이터 파라미터 목록 상단에 접을 수 있는 네이티브 입출력 파라미터 개요 패널을 추가하고, 에디터를 재시작해도 섹션 접힘 상태를 유지합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.2` |
| 플러그인 ID | `dev.turboism.plugin.physics-runtime-parameter-monitor` |
| 카테고리 | `modeling` |
| 태그 | physics, simulation |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **실시간 파라미터 개요:** `HostPanelSurfaceService`를 통해 물리 시뮬레이터 파라미터 목록 상단에 네이티브 컨트롤 개요 패널을 삽입하여 현재 그룹 이름, 입력 파라미터, 모든 그룹의 실시간 출력 파라미터를 주황·파랑·초록 섹션으로 표시합니다.
- **네이티브 파라미터 행 재사용:** Cubism의 기본 파라미터 행 위젯을 그대로 재사용하므로 슬라이더 조작이 호스트 파라미터 모델에 즉시 반영되고 실시간 출력이 계속 갱신됩니다.
- **독립적인 섹션 접기:** 입력 섹션과 출력 섹션을 각각 접거나 펼쳐 세로 공간을 절약할 수 있습니다.
- **접힘 상태 저장:** 입력 및 출력 섹션의 접힘 상태를 사용자 환경설정에 저장하여 에디터를 다시 실행할 때 자동으로 복원합니다.
- **깔끔한 생명주기 정리:** 비활성화 또는 핫 리로드 시 추가된 패널 표면을 깔끔하게 제거합니다.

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

1. Turboism 공식 릴리스 패키지, **플러그인 마켓(Plugin Market)**, 또는 **플러그인 관리**를 통해 이 플러그인을 설치합니다.
2. **플러그인 관리**에서 **Physics Runtime Parameter Monitor**를 활성화합니다.
3. Cubism Editor에서 **모델링 → 물리/장면 블렌드 설정 열기**를 엽니다.

## 사용 방법

1. 활성 모델의 **물리/장면 블렌드 설정** 창을 엽니다.
2. 시뮬레이터 파라미터 목록 상단의 파라미터 개요 패널에서 활성 그룹 이름, 입력 슬라이더, 모든 그룹의 실시간 출력 파라미터를 확인합니다.
3. 네이티브 입력 슬라이더를 드래그하여 물리 반응을 직접 제어하면서 출력 값 변화를 실시간으로 확인합니다.
4. 입력 또는 출력 섹션 헤더를 클릭하여 각 섹션을 접거나 펼칩니다. 설정은 재시작 후에도 유지됩니다.

## 선언된 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.model.write` | `application` | 슬라이더 편집을 호스트 모델에 반영하는 네이티브 물리 시뮬레이터 입력 및 출력 파라미터 행을 표시합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

표준 Java 사용자 환경설정(`turboism/plugin/physics-runtime-parameter-monitor`)에 두 개의 불리언 접힘 상태(`inputsCollapsed`, `outputsCollapsed`)만 저장합니다. `.cmo3` 프로젝트 파일은 수정하지 않습니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다. 플러그인 생명주기 및 오류 기록은 플러그인 ID와 함께 Turboism 세션 로그와 Cubism 호스트 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- Cubism 호스트에 활성화된 `HostPanelSurfaceService`가 필요합니다.
- Cubism 네이티브 행을 통해 실시간 시뮬레이션 상태를 표시하고 파라미터를 편집하며, 물리 솔버 자체를 대체하거나 수정하지 않습니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 개요 패널이 표시되지 않음 | 물리 설정 창을 열기 전에 플러그인이 활성화되어 있는지 확인하거나 창을 닫았다가 다시 여세요. 세션 로그에서 `HostPanelSurfaceService` 가용성을 확인하세요. |
| 재시작 후 접힘 상태가 초기화됨 | OS 사용자 환경설정 저장소에 쓰기 권한이 있는지 확인하고 세션 로그에 경고 메시지가 없는지 확인하세요. |
| 출력 파라미터가 움직이지 않음 | 활성 물리 그룹이 활성화되어 있고 시뮬레이터가 실행 중인지 확인하세요. |

## 변경 이력

### 0.1.2

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.1.1

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.1.0

- `physics-editor`에서 분리된 최초 독립 릴리스. `HostPanelSurfaceService` 기반으로 구현되었으며 입출력 섹션 접힘 상태 영구 저장을 지원합니다.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.physics-runtime-parameter-monitor`
