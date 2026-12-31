---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-dalsoo
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: texture-atlas, packing, polygon, auto-layout
turboismApi: "[0.67.4,)"
requiresCubism: true
interface: none
---

# Dalsoo 폴리곤 패킹 알고리즘

> **Turboism 공식 플러그인** · **상태: 프리뷰**

Cubism 5.4의 윤곽 패킹 스타일로 Cubism 텍스처 아틀라스 워크플로우에 불규칙 폴리곤 자동 레이아웃 알고리즘을 추가합니다. 커널은 MIT 라이선스의 `whitegreen/Dalsoo-Bin-Packing` 프로젝트(커밋 `bde2a3e`)를 독립 이식한 구현입니다(`LICENSE` 및 `NOTICE` 참조). 이 플러그인은 Cubism 5.4를 내장하거나 호출하지 않으며, 아래 호환성 블록에 기재된 현재 지원 호스트에서 실행됩니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.10` |
| 플러그인 ID | `dev.turboism.plugin.texture-atlas-dalsoo` |
| 카테고리 | `modeling` |
| 태그 | texture-atlas, packing, polygon, auto-layout |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `none` |
| 라이선스 | MIT (커널 이식) |

## 기능 개요

- 회전 없이 원본 이미지 스케일로 전체 아틀라스 원클릭 레이아웃을 지원합니다. 지원 호스트에서는 원본 메시 윤곽으로 밀집 패킹하며, 윤곽을 사용할 수 없으면 이미지 직사각형으로 폴백합니다.
- 기존 MaxRects-BSSF 백엔드와 나란히 `dalsoo` 텍스처 아틀라스 레이아웃 알고리즘을 등록합니다(직사각형 백엔드는 그대로 유지).
- 바운딩 박스나 볼록 껍질이 아닌 실제 오목 윤곽(검증된 선택자로 읽은 머티리얼 로컬 `drawDataShapes`)을 패킹합니다.
- 회전 모드 `NONE`, `QUARTER`(90도 단위), `FREE`(18개 후보 각도), 고정 또는 자동 공통 스케일, 페이지 여백, 항목별 정책(참여, 각도 유지, 스케일 유지, 위치 유지)을 지원합니다.
- 검증된 폴리곤 계획으로 네이티브 자동 레이아웃 콜백을 처리하며, 실패 시 완전히 롤백됩니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.67.4,)`.
- **Cubism:** 아래 호환성 블록에 나열된 검토된 정확한 Editor 아티팩트. Cubism 5.4는 승인되지 않았으며, 향후 공식 5.4 호스트 네이티브 제공자를 위해 SDK 계약에 `HOST_NATIVE` 슬롯이 예약되어 있습니다.
- **인터페이스 모드:** `none`.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 명확한 한계

- **윤곽 폴백:** 호스트 항목이 사용 가능한 윤곽을 제공하지 않으면 바운딩 직사각형으로 폴백하며 진단에 `outlineSource=BOUNDS_FALLBACK`을 보고합니다.
- **구멍 처리:** 윤곽 내부 구멍은 패킹 전 보수적으로 채워지고(`holesFilled` 진단 보고), 복잡한 자기 교차 토폴로지는 경계 직사각형으로 강등될 수 있습니다.
- **직사각형 경로 강등:** 레거시 직사각형 계약은 임의 각도를 표현할 수 없으므로 해당 경로에서는 `FREE` 회전이 `QUARTER`로 강등됩니다.
- **성능:** 오목 패킹은 직사각형 패킹보다 연산 비용이 훨씬 큽니다(100개 오목 항목은 수 초~수 분, 500개는 수 분). `AUTO` 백엔드는 거의 직사각형인 입력을 직사각형 경로로 라우팅합니다. 오프라인 측정치는 [오프라인 폴리곤 근거](../../validation/texture-atlas-current-page/OFFLINE-POLYGON.md)를 참조하십시오.
- **네이티브 5.4 미보장:** Cubism 5.4 alpha2 JAR은 읽기 전용 연구에만 사용되었으며 승인 대상이 아닙니다.

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치된 플러그인의 활성화, 비활성화 또는 제거는 **플러그인 관리(Plugin Management)**에서 수행할 수 있습니다.

## 사용 방법

1. Cubism 텍스처 아틀라스 편집기를 열고 자동 레이아웃 워크플로우를 선택합니다.
2. `dalsoo` 알고리즘을 선택하면 아래 패킹 컨트롤이 활성화됩니다(다른 알고리즘에서는 비활성화).
3. 자동 레이아웃을 실행하면 적용 전에 전체 계획을 검증하고 진단 정보(백엔드, 윤곽, 폴백, 구멍, 스케일, 넘침)를 보고합니다.

## 대화 상자 옵션 및 저장 설정

`dalsoo` 선택 시 표시되는 모든 값은 `texture-atlas-dalsoo/layout.cfg`에 저장되어 다음 실행부터 적용됩니다.

| 대화 상자 컨트롤 | 설정 키 | Cubism 5.4 대응 | 설명 |
|---|---|---|---|
| 회전: `NONE` / `QUARTER` / `FREE` | `rotation` | 회전 단위 콤보 | `FREE`는 18개 후보 각도(20° 간격)로 계획하고 전체 아핀 경로로 기록합니다. |
| 잠금 프리셋: `NONE` / `ALL` / `ANGLE` / `SCALE` / `ANGLE_SCALE` / `POS_ANGLE` | `lock-preset` | `AutoLayoutLock` | 전역 기본 계층이며 항목별 정책(`item-policies`)이 이를 덮어씁니다. |
| 스케일 모드: 자동 / 고정 | `auto-scale`, `fixed-scale-percent` | 자동/고정 스케일 | 고정 스케일은 백분율(1-800)로 입력하며 자동 스케일은 1을 초과하지 않습니다. |
| 스케일 허용 오차 | `auto-scale-tolerance-permille` | `AUTO_SCALE_TOLERANCE` | 스케일 탐색 상대 단계 하한(기본 `0.005`). |
| 스케일 최대 시도 횟수 | `auto-scale-max-try` | `AUTO_SCALE_MAX_TRY` | `0`이면 품질 프리셋에서 자동 유도(`FAST` 8, `BALANCED` 12, `DENSE` 20). |
| 커널: Abey / Dalalah | `use-abey` | - | 플래너가 사용하는 Dalsoo 커널 변형. |
| 병렬 탐색 | `parallel` | - | 알고리즘의 `supportsParallel` 선언으로 제어되는 결정론적 병렬 변형. |

기본값은 회전 `QUARTER`, 잠금 프리셋 `NONE`, 자동 스케일(허용 오차 `0.005`), 품질 유도 시도 한도, Abey 커널, 직렬 계획입니다.

## Geometry500: 네이티브, Dalsoo, BSSF 비교 (2026-10-19)

Cubism 5.3.03, 동일한 500개 이미지 Geometry 픽스처, 8192×8192 페이지, 여백 3, 메시 모드, 자동 스케일 및 회전 활성화(`dalsoo`는 `QUARTER`) 조건의 단일 계측 결과입니다.

| 알고리즘 | 레이아웃 메서드 (초) | 확인 → 진행 창 닫힘 (초) |
| --- | ---: | ---: |
| 네이티브 | 192.94 | 193.16 |
| Dalsoo | 12.20 | 12.51 |
| MaxRects-BSSF | **0.20** | **0.45** |

메서드 시간 기준 Dalsoo는 네이티브보다 **15.8배 빠르고**, BSSF는 Dalsoo보다 **60.5배 빨랐습니다**. 세 알고리즘 모두 500개 이미지를 100% 스케일로 겹침이나 넘침 없이 배치했습니다. 상세 내용은 [측정 보고서](../../validation/texture-atlas-current-page/HOST-GEOMETRY500-THREE-WAY.md)와 [원본 샘플](../../validation/texture-atlas-current-page/host-geometry500-three-way-samples.csv)을 참조하십시오.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.texture-atlas.layout` | 검토된 에디터 서비스를 사용할 수 있을 때 폴리곤 패킹 알고리즘을 등록·적용합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 아틀라스 항목 윤곽, 발급된 변환 및 페이지 상태를 읽습니다. |
| `turboism.cubism.model.write` | `application` | 호스트 아핀/Undo 경계를 통해 검증된 폴리곤 레이아웃 계획을 적용합니다. |
| `turboism.config.plugin.read` | `application` | 폴리곤 레이아웃 설정과 항목별 정책을 복원합니다. |
| `turboism.config.plugin.write` | `application` | 폴리곤 레이아웃 설정과 항목별 정책을 저장합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 설정에 레이아웃 설정과 항목별 정책을 저장하며, 워크플로우 실행 시에만 활성 텍스처 아틀라스 저작 상태를 읽고 씁니다.

### 원격 측정

원격 측정을 전송하지 않습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 활성 텍스처 아틀라스 편집기 세션과 검토된 모델 읽기/쓰기 서비스가 필요합니다.
- 계획 또는 적용 실패 시 부분 레이아웃을 적용하지 않고 보고하며, MaxRects-BSSF 및 네이티브 알고리즘은 계속 사용 가능합니다.
- 기존 실제 호스트 근거(Cubism 5.2.03, 5.3.02, 5.3.03)는 [호스트 성능 근거](../../validation/texture-atlas-current-page/HOST-PERF-MATRIX.md)에 기록되어 있습니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| `dalsoo` 선택지가 보이지 않음 | 플러그인이 활성화되어 있고 호스트가 텍스처 아틀라스 레이아웃 기능을 제공하는지 확인하십시오. |
| 항목이 직사각형으로 패킹됨 | 호스트 윤곽 소스를 사용할 수 없을 수 있습니다. 진단에서 `BOUNDS_FALLBACK`을 확인하십시오. |
| 레이아웃이 느림 | 품질 프리셋을 낮추거나 `QUARTER`/`NONE`을 사용하고, 직사각형에 가까운 입력은 `AUTO`/직사각형 백엔드를 선택하십시오. |
| 레이아웃이 적용되지 않음 | Turboism 로그에서 검증 실패 사유를 확인하십시오. 계획은 원자적으로 거부됩니다. |

## 변경 이력

### 0.68.10

- 설정 저장 로직을 공용 `:plugins:shared:settings-binding` 모듈로 마이그레이션했습니다.

### 0.68.9

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.8

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.7

- Dalalah 폴리곤 패킹 중 회전별 링 인덱스를 재사용하고 평행 이동 시도를 지연하도록 최적화.

### 0.68.6

- 선언된 Cubism Editor 호환성을 5.0.00–5.3.05(검토된 전체 21개 버전)로 확장.

### 0.68.5

- NFP 후보 평가 및 폴리곤 엣지 오프셋 패킹 경로 최적화.

### 0.68.4

- 레이아웃 보고서에서 실제 바운딩 박스 폴백만 집계하도록 수정.

### 0.68.3

- 아틀라스 레이아웃 중 이미지별 참여, 각도, 스케일, 위치 제약을 보존하고 Cubism 5.3.05 호환성 선언 업데이트.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 정렬.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** MIT (`whitegreen/Dalsoo-Bin-Packing` 커널 이식, `LICENSE`/`NOTICE` 참조)
- **플러그인 ID:** `dev.turboism.plugin.texture-atlas-dalsoo`
