---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.texture-atlas-stats
version: 0.68.12
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: texture-atlas, metrics, inspection
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 텍스처 아틀라스 통계

> **공식 Turboism 플러그인** · **상태: 프리뷰**

Cubism의 네이티브 텍스처 아틀라스 편집기에 모델 이미지 개수, 페이지 점유율, RGBA VRAM 예산 알림, ArtMesh별 텍셀 밀도 진단을 표시하며 페이지 전환과 빠른 스케일링 제어를 제공합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.12` |
| 플러그인 ID | `dev.turboism.plugin.texture-atlas-stats` |
| 카테고리 | `analysis` |
| 태그 | texture-atlas, metrics, inspection |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 프레임워크 호스트 뷰 패널 기능을 통해 활성 텍스처 아틀라스 편집기 UI에 예상 RGBA VRAM과 예산 상태가 포함된 현지화된 통계 줄 하나를 추가합니다.
- 텍스처 아틀라스 수명 주기 이벤트와 플러그인 설정 변경 이벤트를 통해 백그라운드 폴링 없이 모델 이미지 개수, 페이지별 점유율, RGBA VRAM 사용량 및 텍셀 밀도 통계를 새로 고칩니다.
- `PluginConfigStore`에 저장되는 구성 가능한 VRAM, 페이지 수, 점유율 예산 임계값과 경고/오류 강조 표시 및 원클릭 초기화를 제공합니다.
- 통계 창에서 직접 아틀라스 페이지 전환, ArtMesh 뷰포트 포커스 및 빠른 아틀라스 항목 스케일링(`0.5x`, `1.0x`, `2.0x`)을 지원합니다.
- 읽기 오류를 호스트 UI로 전파하지 않고 사용 불가 상태를 표시합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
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

1. 모델을 열고 Cubism의 텍스처 아틀라스 편집기를 실행합니다.
2. 네이티브 편집기 창에 추가된 통계 줄(모델 이미지 개수, 예상 RGBA VRAM, 예산 상태 표시)을 확인하거나 등록된 액션으로 독립 텍스처 아틀라스 통계 창을 엽니다.
3. 필요에 따라 VRAM, 페이지 수, 점유율 예산 임계값을 구성(경고/오류 강조 및 원클릭 초기화 지원)하고 통계 창에서 아틀라스 페이지 전환, 모델링 뷰포트의 ArtMesh 포커스, 빠른 스케일링(`0.5x`, `1.0x`, `2.0x`)을 수행합니다.
4. 통계 지표는 백그라운드 폴링 없이 텍스처 아틀라스 수명 주기 및 플러그인 설정 변경 이벤트에 따라 자동으로 새로 고쳐집니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.texture-atlas.statistics` | 활성 텍스처 아틀라스 편집기 세션에서 모델 이미지 개수를 읽습니다. |
| `ui.host-view-panel.contribute` | 네이티브 텍스처 아틀라스 편집기 창에 통계 줄을 렌더링합니다. |

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 활성 텍스처 아틀라스 편집기 세션에서 모델 이미지 개수 및 밀도 정보를 읽습니다. |
| `turboism.cubism.model.write` | `application` | 통계 창에서 아틀라스 페이지 전환, ArtMesh 포커스, 빠른 스케일링을 실행합니다. |
| `turboism.cubism.mesh.read` | `application` | 뷰포트에서 ArtMesh 이상치에 포커스할 때 대상을 확인합니다. |
| `turboism.ui.panel.contribute` | `application` | 네이티브 텍스처 아틀라스 편집기 창에 통계 줄을 부착합니다. |
| `turboism.action.register` | `application` | 독립 텍스처 아틀라스 통계 창을 여는 액션을 등록합니다. |
| `turboism.event.subscribe` | `application` | 텍스처 아틀라스 및 플러그인 설정 변경 이벤트를 구독합니다. |
| `turboism.cubism.model.observe` | `application` | 개수를 업데이트하는 텍스처 아틀라스 수명 주기 이벤트를 관찰합니다. |
| `turboism.config.plugin.read` | `application` | 저장된 VRAM, 페이지 수, 점유율 예산 임계값을 읽습니다. |
| `turboism.config.plugin.write` | `application` | 사용자가 구성한 VRAM, 페이지 수, 점유율 예산 임계값을 저장합니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 범위 설정(`texture-atlas-budget.properties`)에 이 플러그인의 VRAM, 페이지 수, 점유율 예산 임계값만 저장합니다. 이 플러그인은 모델 콘텐츠를 디스크에 쓰지 않습니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 검토된 텍스처 아틀라스 세션 및 편집기 UI 서비스가 필요합니다.
- 편집기나 필요한 서비스를 사용할 수 없으면 대화형 쓰기 작업은 fail-closed 방식으로 차단되며 패널에 현지화된 사용 불가 상태가 표시됩니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 통계 줄이 표시되지 않음 | 네이티브 텍스처 아틀라스 편집기를 열고 검토된 호스트에서 플러그인이 활성화되어 있는지 확인하세요. |
| 개수가 0으로 유지됨 | 모델과 텍스처가 활성화되어 있고 패널이 표시되어 있는지 확인한 뒤 아틀라스를 변경하거나 편집기를 다시 열고 Turboism 로그에서 텍스처 아틀라스 수명 주기 이벤트 전달 여부를 확인하세요. |
| 사용 불가 텍스트가 표시됨 | Turboism 로그에서 텍스처 아틀라스 세션 읽기 오류를 확인하세요. |

## 변경 이력

### 0.68.12

- RGBA VRAM 추정, 구성 가능한 예산 알림, 페이지 전환, ArtMesh 포커스 및 빠른 스케일링(0.5x / 1.0x / 2.0x)을 추가했습니다.

### 0.68.10

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.9

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.8

- 주기적인 텍스처 아틀라스 통계 폴링을 호스트 뷰 바인딩과 텍스처 아틀라스 수명 주기 훅으로 교체했습니다.

### 0.68.7

- Turboism 0.70.18용 플러그인 아카이브를 다시 게시했습니다.

### 0.68.6

- 패널이 부착될 때 서식이 적용된 개수를 게시하고 패널이 화면에 표시되는 동안 1초마다 새로 고칩니다. 새로 연 편집기에서 원시 `{0}`/`{1}` 패턴이 더 이상 표시되지 않습니다.

### 0.68.5

- 플러그인이 0.70.4에서 처음 제공된 SDK 텍스처 아틀라스 이벤트 형식을 링크하므로 API 최소 버전을 0.70.4로 올렸습니다.

### 0.68.4

- 편집기가 텍스처 아틀라스 변경을 보고할 때 통계를 새로 고칩니다.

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
- **플러그인 ID:** `dev.turboism.plugin.texture-atlas-stats`
