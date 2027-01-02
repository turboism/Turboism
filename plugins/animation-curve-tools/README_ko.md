---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.animation-curve-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: workflow
tags: animation, curve, easing, retime, timeline
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 애니메이션 커브 도구

> **공식 Turboism 플러그인** · **상태: 개발 중**

대화형 애니메이션 커브 이징 프리셋, 즐겨찾기, 핸들 정리, 프레임 스텝 베이크, 커브 보존 크로스 트랙 붙여넣기, 다중 트랙 선택 리타임, 립싱크/눈 깜빡임 효과 베이크 및 파라미터 북마크 관리 워크벤치를 제공합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.0` |
| 플러그인 ID | `dev.turboism.plugin.animation-curve-tools` |
| 카테고리 | `workflow` |
| 태그 | animation, curve, easing, retime, timeline |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **이징 프리셋 및 커브 다듬기:** 정적 Java2D 3차 베지어 커브 썸네일, 패밀리/검색 필터, 영구 `★` 즐겨찾기와 함께 8개 패밀리 25개 `AnimationEasingPreset` 커브를 탐색하고 이징 적용, 핸들 정리, 프레임 스텝 베이크(`stepFrames >= 2`)를 단일 네이티브 Undo 단계로 커밋합니다.
- **크로스 트랙 커브 붙여넣기:** 전체 베지어 핸들 메타데이터와 함께 소스 부동 소수점 파라미터 키프레임 범위를 캡처하고, 부작용 없는 드라이런 계획으로 충돌 및 누락 파라미터 정책(`FAIL_ON_MISSING`, `SKIP_MISSING`, `AUTO_CREATE_OR_ACTIVATE`)을 미리 본 뒤 원자적으로 붙여넣습니다.
- **다중 트랙 선택 리타임:** 선택한 속성, 씬 마커, 트랙 사용자 데이터 이벤트를 고정 앵커(`EARLIEST`, `LATEST`, `ORIGIN`, `CUSTOM`), 배율 및 선택적 구간 이징 프리셋으로 드라이런 검증 후 단일 Undo로 리타임합니다.
- **효과 베이크(립싱크 및 눈 깜빡임):** Live2D 모델 및 MOC3 트랙의 LipSync·EyeBlink 효과 상태와 대상 파라미터를 확인하고, 원본 효과 지우기 옵션과 함께 편집 가능한 부동 소수점 파라미터 키프레임으로 단일 Undo 단계에서 베이크합니다.
- **파라미터 북마크:** Cubism 기본 모달 팝업 없이 캐리어 모델 트랙의 애니메이터 파라미터 북마크를 탐색, 필터링, 생성, 이름 변경, 고정 파라미터 수정, 순서 변경, 삭제 및 충돌 정책(`SKIP_DUPLICATE_PARAMETERS`, `OVERWRITE_SAME_TITLE`, `APPEND_COPY`) 기반 트랙 간 일괄 복사를 단일 Undo 단계로 실행합니다.
- **이벤트 기반 씬 동기화:** 폴링 타이머 없이 Undo/Redo, 애니메이션 리소스 변경 및 파라미터 북마크 변경 이벤트(`AnimationParameterBookmarkLifecycleEvent.After`)에 반응해 오래된 미리보기를 표시하고 활성 문서 전환 시 자동으로 다시 바인딩합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism이 필요합니다. 새로운 하드코딩 호스트 심볼 없이 공개 `dev.turboism.sdk` 애니메이션 타임라인 API만 사용하며, 검토된 21개의 Cubism Editor 5.0.00–5.3.05 릴리스 전체와 호환됩니다.
- **인터페이스 모드:** `swing`.
- **플러그인 종속성:** 선언된 항목 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 플러그인은 개발 전용 소스 저장소 플러그인(**development-only**)입니다. 현재 표준 Turboism 릴리스 패키지에 포함되어 있지 않으며 공식 플러그인 마켓에서도 배포되지 않습니다. 이 저장소의 개발 런타임에서 빌드하고 로드한 뒤 **Turboism -> 플러그인 관리**에서 **애니메이션 커브 도구**를 활성화하세요.

## 사용 방법

1. Cubism Editor에서 애니메이션 문서를 엽니다.
2. **Turboism -> 애니메이션 커브 도구...**(또는 **Turboism -> 애니메이션 커브 도구** 하위 메뉴 및 명령 팔레트의 등록된 명령)에서 비모달 워크벤치를 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.open-workbench`: **이징 프리셋 및 커브 다듬기** 탭으로 워크벤치를 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.open-bezier-paste`: **크로스 트랙 커브 붙여넣기** 탭을 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.open-selection-retime`: **다중 트랙 선택 리타임** 탭을 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.quick-tidy-handles`: 핸들 정리 모드로 **이징 프리셋 및 커브 다듬기**를 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.open-effect-bake`: **효과 베이크**(LipSync & EyeBlink) 탭을 엽니다.
   - `dev.turboism.plugin.animation-curve-tools.open-parameter-bookmarks`: **파라미터 북마크** 탭을 엽니다.
3. 5개의 워크벤치 탭(**이징 프리셋 및 커브 다듬기**, **크로스 트랙 커브 붙여넣기**, **다중 트랙 선택 리타임**, **효과 베이크**, **파라미터 북마크**)에서 작업합니다.
   - 커브 다듬기, 붙여넣기, 리타임 탭에서는 **드라이런 미리보기**로 개수와 충돌을 확인한 다음 **적용(단일 Undo)**을 클릭합니다.
   - **효과 베이크** 탭에서는 Live2D 모델 또는 MOC3 트랙을 선택하고 필요 시 **베이크 후 원본 효과 지우기**를 체크한 뒤 **LipSync 베이크 (단일 실행 취소)** 또는 **EyeBlink 베이크 (단일 실행 취소)**를 클릭합니다.
   - **파라미터 북마크** 탭에서는 캐리어 모델 트랙을 선택해 북마크를 생성·편집·순서 변경·삭제하거나 충돌 정책을 지정해 대상 트랙으로 일괄 복사합니다.

## 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 폴링 없이 워크벤치를 동기화하기 위해 기록, 프로젝트 문서, 애니메이션 리소스 및 파라미터 북마크 수명 주기 이벤트를 구독합니다. |
| `turboism.action.register` | `application` | 명령 팔레트에서 검색 가능한 애니메이션 커브 도구 워크벤치 작업을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴 아래에 애니메이션 커브 도구 워크벤치 항목을 추가합니다. |
| `turboism.cubism.model.read` | `application` | 활성 애니메이션 씬, 트랙, 키프레임, 마커, LipSync/EyeBlink 효과, 파라미터 북마크를 읽고 부작용 없는 붙여넣기 및 리타임 드라이런 계획을 실행합니다. |
| `turboism.cubism.model.write` | `application` | 이징 프리셋, 핸들 정리, 프레임 스텝 베이크, 커브 보존 붙여넣기, 다중 트랙 선택 리타임, LipSync/EyeBlink 효과 베이크 및 파라미터 북마크 변경을 단일 네이티브 실행 취소(Undo) 단계로 커밋합니다. |
| `turboism.file.read` | `application` | 플러그인 상태 저장소에서 즐겨찾기 이징 프리셋을 불러옵니다. |
| `turboism.file.write` | `application` | 플러그인 상태 저장소에 즐겨찾기 이징 프리셋을 영구 저장합니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 상태 파일 `favorite-easing-presets.txt`에 버전 헤더 `# turboism.animation-curve-tools.favorites v1`과 줄바꿈으로 구분된 `AnimationEasingPreset` 이름을 원자적으로 저장합니다. 상태 저장소를 사용할 수 없는 경우 현재 세션 동안 메모리 내에서 계속 작동합니다. 프로젝트 경로나 사용자 애니메이션 콘텐츠는 저장하지 않습니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 개발 중.
- 일괄 다듬기 작업은 `AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS`(커밋당 최대 4096개 작업)로 제한됩니다.
- 프레임 스텝 베이크는 중간 베지어 커브를 파괴적으로 대체하므로 커밋 전에 경고를 표시합니다.
- 호스트 계약이 쓰기 작업을 지원하지 않거나 `AnimationParameterBookmarkService`를 사용할 수 없는 경우 워크벤치는 안전하게 저하되며 쓰기 컨트롤을 비활성 상태로 유지합니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 활성 애니메이션 씬이 없음 | Cubism Editor에서 애니메이션(`.can3`) 문서를 열고 **씬 새로고침**을 클릭하세요. |
| 적용 버튼이 비활성화됨 | 먼저 **드라이런 미리보기**를 실행하고 보고된 유효성 검사 오류나 프레임 충돌을 해결하세요. |
| 재시작 후 즐겨찾기가 유지되지 않음 | 플러그인 상태 저장소 진단을 확인하세요. 세션 중에는 메모리 내 즐겨찾기가 계속 작동합니다. |

## 변경 이력

### 0.1.0

- 이징 프리셋 및 커브 다듬기, 크로스 트랙 커브 붙여넣기, 다중 트랙 선택 리타임, 효과 베이크(LipSync & EyeBlink), 파라미터 북마크의 5개 탭과 `open-effect-bake`·`open-parameter-bookmarks` 명령 진입점 및 북마크 수명 주기 이벤트 동기화를 포함한 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.animation-curve-tools`
