---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.scene-palette-enhancer
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: appearance
tags: scene, palette, enhancement, animation, loop
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 씬 팔레트 향상

> **공식 Turboism 플러그인** · **상태: 프리뷰**

Cubism의 씬(Scene) 팔레트에 자연 정렬과 영구 저장되는 수동 행 정렬 기능을 추가합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.7` |
| 플러그인 ID | `dev.turboism.plugin.scene-palette-enhancer` |
| 카테고리 | `appearance` |
| 태그 | scene, palette, enhancement, animation, loop |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 씬 팔레트 정렬을 오름차순, 내림차순, 수동 순서로 순환 전환합니다.
- 수동 행 드래그를 지원하고 헤더 정렬 표시기를 표시합니다.
- 불투명(opaque) 씬 범위별로 수동 순서를 영구 저장하고 새로 발견된 실시간 행과 병합합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism이 필요합니다. 씬 팔레트 브리지는 아래 호환성 블록에 나열된 검토 완료 Editor 아티팩트에 대해서만 허용되며, 그 외 아티팩트는 안전하게 차단됩니다. 23개의 씬 전용 비공개 UI 선택자는 모든 검토 완료 아티팩트에 대해 구조적으로 검증되었으며(각 JAR의 멤버 이름, 디스크립터 및 액세스 플래그 일치), 바인딩 시 로드된 호스트에 대해 다시 검증합니다.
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

1. Cubism의 씬 팔레트를 열고 열 헤더를 클릭하여 정렬 모드를 순환 전환합니다.
2. 수동 순서로 전환하고 행을 원하는 순서로 드래그합니다.
3. 동일한 씬 범위로 돌아오면 저장된 수동 순서가 복원됩니다.

## 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.file.read` | `application` | 프로젝트별 씬 팔레트 수동 순서를 복원합니다. |
| `turboism.file.write` | `application` | 프로젝트별 씬 팔레트 수동 순서를 영구 저장합니다. |
| `turboism.event.subscribe` | `application` | 생성된 어노테이션 구독자를 등록합니다. |
| `turboism.ui.scene-table.observe` | `application` | 런타임 소유 씬 팔레트 스냅샷, 헤더 클릭 및 재정렬 변경 사항을 관찰합니다. |
| `turboism.action.register` | `application` | 순환 루프 위상 오프셋 작업을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴 아래에 순환 루프 위상 오프셋 메뉴 항목을 추가합니다. |
| `turboism.cubism.model.read` | `application` | 활성 애니메이션 씬을 읽고 드라이런 미리보기를 실행합니다. |
| `turboism.cubism.model.write` | `application` | 단일 네이티브 실행 취소(Undo) 단계로 활성 애니메이션 씬에 순환 루프 위상 오프셋을 적용합니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

`manual-order-<scopeId>.txt`라는 플러그인 상태 파일에 버전이 지정된 `# turboism.scene.manual-order v1` 헤더와 줄바꿈으로 구분된 항목 ID를 원자적으로 저장합니다. 레거시 헤더 없는 파일도 계속 읽을 수 있으며, 잘렸거나 알 수 없는 향후 형식은 안전하게 거부됩니다. 범위 ID는 불투명한 64자 소문자 16진수 값이어야 하며, 이 플러그인은 프로젝트 경로를 저장하지 않습니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 지원되는 씬 테이블 서비스가 필요합니다. 저장소를 사용할 수 없는 경우 영구 수동 순서 없이 정렬 기능만 계속 사용할 수 있습니다.
- 저장된 ID는 현재 행과 조정됩니다. 누락된 행은 제외되고 새 행은 끝에 추가됩니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 정렬 컨트롤이 표시되지 않음 | 플러그인이 활성화되어 있고 현재 호스트가 씬 테이블 서비스를 노출하는지 확인하세요. |
| 수동 순서가 복원되지 않음 | 동일한 씬 범위가 활성화되어 있는지 확인하고 상태 저장소 진단을 점검하세요. |
| 새 행이 끝에 표시됨 | 저장된 수동 순서가 새로 생성된 씬 항목과 병합될 때 나타나는 정상 동작입니다. |

## 변경 이력

### 0.68.7

- 해석적 베지어 분할, 다중 속성 캐스케이드 오프셋, 드라이런 미리보기 및 단일 Undo 적용을 지원하는 대화형 순환 루프 위상 오프셋 대화상자를 추가했습니다.

### 0.68.6

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.5

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.4

- 제한된 읽기 및 원자적 쓰기로 수동 순서 영구 저장을 강화했습니다.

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
- **플러그인 ID:** `dev.turboism.plugin.scene-palette-enhancer`
