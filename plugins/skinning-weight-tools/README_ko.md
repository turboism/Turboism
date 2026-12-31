---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.skinning-weight-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: skinning, glue, weights, rigging, artmesh
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 스키닝 웨이트 워크벤치

> **Turboism 공식 플러그인** · **상태: 개발 중**

ArtMesh 간 Glue 스키닝 웨이트 전송, 드라이런 진단, 캔버스 불일치 정점 미리보기, 웨이트 정리를 제공하는 독립 비모달 워크벤치입니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.0` |
| 플러그인 ID | `dev.turboism.plugin.skinning-weight-tools` |
| 카테고리 | `modeling` |
| 태그 | skinning, glue, weights, rigging, artmesh |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **크로스 메시 웨이트 전송:** `INTERPOLATE`, `NEAREST`, `TOPOLOGY` 샘플링과 `SOURCE` / `CURRENT_KEYFORM` 공간을 지원하며, 미러 X축, 명시적 Glue 매핑, 전송 후 자동 정리를 단일 실행 취소로 적용합니다.
- **드라이런 진단 및 캔버스 오버레이:** 일치/불일치 정점 수와 신규 생성 예정 Glue를 부작용 없이 확인하고, `CanvasOverlaySurface`가 준비된 경우 모델링 캔버스에 불일치 정점을 강조 표시합니다.
- **웨이트 정리 및 빠른 프리셋:** 임계값 제거, 최대 영향 수 제한, 빈 정점 정책(`KEEP_DOMINANT` / `REJECT`)과 원클릭 정리 프리셋을 제공합니다.
- **순수 이벤트 기반 동기화:** 타이머나 폴링 없이 `@SubscribeEvent`로 모델 변경 및 실행 취소/다시 실행을 반영합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism 필요. 공개 `dev.turboism.sdk` 계약만 사용하며, 검토된 Cubism Editor 5.0.00–5.3.05 전체 21개 버전을 지원합니다.
- **인터페이스:** `swing`.
- **플러그인 의존성:** 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 플러그인은 현재 **개발 전용**입니다. 개발 런타임에서 빌드 및 로드한 후 **Turboism -> 플러그인 관리**에서 활성화하세요.

## 사용 방법

1. Cubism Editor에서 모델 문서를 엽니다.
2. **Turboism -> 스키닝 웨이트 워크벤치...** 또는 Command Palette에서 워크벤치를 엽니다.
3. **웨이트 전송** 또는 **웨이트 정리** 탭에서 드라이런 미리보기를 확인한 뒤 적용합니다.

## 기능 선언

매니페스트에 선언된 추가 기능은 없습니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 히스토리, 문서, 모델 객체 및 지오메트리 변경 이벤트를 구독하여 폴링 없이 상태를 동기화합니다. |
| `turboism.action.register` | `application` | Command Palette에서 검색 가능한 워크벤치 및 빠른 정리 액션을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴에 워크벤치 및 빠른 정리 항목을 추가합니다. |
| `turboism.ui.overlay.contribute` | `application` | 웨이트 전송 미리보기 시 불일치 정점을 모델링 캔버스에 강조 표시합니다. |
| `turboism.cubism.model.read` | `application` | ArtMesh 지오메트리, Glue 바인딩 및 선택 상태를 읽고 부작용 없는 미리보기를 계산합니다. |
| `turboism.cubism.model.write` | `application` | 단일 네이티브 실행 취소 그룹 내에서 웨이트 전송 및 정리를 커밋합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

디스크에 로컬 파일이나 사용자 데이터를 저장하지 않습니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다.

## 상태 및 제한 사항

- **상태:** 개발 중.
- SDK 예산 한도(정점 100,000, 삼각형 200,000, 요청당 Glue 256)를 따릅니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 활성 모델 없음 | 모델 문서를 연 뒤 **모델 스냅샷 새로 고침**을 클릭하세요. |
| 선택된 ArtMesh가 반환되지 않음 | 검색 상자에서 수동으로 ArtMesh를 선택하세요. |

## 변경 이력

### 0.1.0

- 초기 릴리스: 웨이트 전송, 웨이트 정리, 빠른 프리셋 및 불일치 정점 캔버스 오버레이 미리보기.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.skinning-weight-tools`
