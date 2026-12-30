---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.frame-animation-import
version: 0.68.10
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: animation, frame-animation, sprite-sheet, parameter
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 프레임 애니메이션 가져오기

> **Turboism 공식 플러그인** · **상태: 프리뷰**

스프라이트 시트 또는 이미지 목록에서 시퀀스 프레임 애니메이션을 가져오고 각 프레임 메시를 키프레임 가시성/불투명도가 적용된 파라미터에 자동으로 바인딩합니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.10` |
| 플러그인 ID | `dev.turboism.plugin.frame-animation-import` |
| 카테고리 | `modeling` |
| 태그 | animation, frame-animation, sprite-sheet, parameter |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

- **스프라이트 시트 분할:** 스프라이트 시트 이미지를 불러와 대화형 그리드 미리보기와 프레임 수 제한으로 행·열 분할합니다.
- **이미지 시퀀스 가져오기:** 여러 개별 프레임 이미지를 선택하면 자연 숫자 정렬(`frame_1.png`~`frame_10.png`)로 자동 정렬합니다.
- **자동 ArtMesh 및 컨테이너 생성:** 전용 Part 컨테이너를 만들고 사각형 ArtMesh를 구성하며 적응형 RGBA 예산 스케일링으로 텍스처를 바인딩합니다.
- **파라미터 생성 및 키프레임 바인딩:** 파라미터를 생성 또는 재사용(반복 옵션 지원)하고 스텝 플립북 또는 부드러운 크로스페이드 전환 불투명도를 설정합니다.
- **원자적 Undo/Redo:** 전체 가져오기가 단일 저작 트랜잭션으로 실행되어 `Ctrl+Z` 한 번으로 완전 되돌리기가 가능합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요하며 아래 호환성 블록에 기재된 모든 검토된 Editor 버전을 지원합니다.
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.3.00–5.3.05.
- 파트 불투명도 쓰기 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Part offscreen drawing (part opacity and clipping masks) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 기본 포함되어 있으며 **플러그인 마켓**을 통해 제공됩니다. **플러그인 관리**에서 활성화, 비활성화 또는 제거할 수 있습니다.

## 사용 방법

1. 최상위 **Turboism → 플러그인** 메뉴 또는 파트 탭 우클릭 메뉴에서 **프레임 애니메이션 가져오기…**를 선택합니다.
2. **스프라이트 시트** 모드(행, 열, 프레임 수 지정) 또는 **이미지 시퀀스** 모드(이미지 추가)를 선택합니다.
3. 대상 파라미터(이름, ID, 반복 여부)와 전환 방식(스텝 플립북 또는 크로스페이드)을 설정합니다.
4. **가져오기**를 클릭하면 프레임, 메시, 파라미터, 키프레임 불투명도가 자동 생성·바인딩됩니다.
5. 프레임 파라미터를 움직여 애니메이션을 미리 확인합니다.

## 기능

| 선언된 기능 | 사용자 효과 |
|---|---|
| `cubism.model.read` | 모델 구조, 파트, 기존 파라미터를 읽습니다. |
| `cubism.model.write` | 파트 컨테이너, ArtMesh, 텍스처, 파라미터 바인딩을 생성합니다. |
| `cubism.parameter.write` | 새 애니메이션 파라미터를 생성하고 키프레임 값을 기록합니다. |
| `ui.context-menu.contribute` | 파트 탭 컨텍스트 메뉴에 프레임 애니메이션 가져오기 항목을 추가합니다. |
| `ui.menu.contribute` | Turboism 최상위 메뉴에 프레임 애니메이션 가져오기 항목을 추가합니다. |
| `ui.status.notify` | 가져오기 결과 및 사전 조건 알림을 보고합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.config.plugin.read` | `application` | 시작 시 가져오기 옵션을 복원합니다. |
| `turboism.config.plugin.write` | `application` | 가져오기 옵션 변경 사항을 저장합니다. |
| `turboism.cubism.model.read` | `application` | 모델 파트, 드로어블, 파라미터 정의를 읽습니다. |
| `turboism.cubism.model.write` | `application` | 프레임 애니메이션 파트, ArtMesh, 파라미터 및 키프레임 불투명도를 생성합니다. |
| `turboism.file.read` | `application` | 선택한 프레임 이미지와 스프라이트 시트 파일을 읽습니다. |
| `turboism.action.register` | `application` | 프레임 애니메이션 가져오기 액션을 등록합니다. |
| `turboism.ui.context-menu.contribute` | `application` | 파트 탭 컨텍스트 메뉴에 항목을 표시합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 최상위 메뉴에 항목을 추가합니다. |
| `turboism.ui.status.notify` | `application` | 가져오기 결과와 검증 오류를 알립니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

파라미터 이름, 파라미터 ID, 파트 이름 등 가져오기 옵션을 모델 간에 기억합니다(취소 시에도 옵션은 저장되며 이미지, 파일 경로, 파일 목록은 제외됨).

### 원격 측정

원격 측정을 전송하지 않습니다. 플러그인 수명 주기 및 진단 기록은 플러그인 ID와 함께 로컬 세션 로그에 남습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 활성 Cubism 모델 문서가 필요합니다.
- 4MB RGBA 예산을 초과하는 단일 프레임 이미지는 메모리 제약에 맞게 부드럽게 축소됩니다.
- 헤드리스 JVM에서는 모달 Swing 대화 상자를 사용할 수 없습니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 컨텍스트 명령이 보이지 않음 | Cubism Editor에 활성 모델 문서가 열려 있는지 확인하십시오. |
| 이미지 불러오기 실패 | 선택한 파일이 유효한 PNG 또는 지원되는 래스터 형식인지 확인하십시오. |
| 가져오기가 중단됨 | 상태 알림과 런타임 로그에서 검증 세부 사유를 확인하십시오. |

## 변경 이력

### 0.68.10

- 패키징된 플러그인 아티팩트를 라이브 플러그인 카탈로그와 맞추기 위해 패치 버전을 올렸습니다.

### 0.68.9

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.8

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.7

- `SpriteSheetPreviewPanel` 색상을 공용 `TurboismThemeTokens`로 마이그레이션하고 SDK API 하한을 `[0.70.19,)`으로 상향했습니다.
- 모달 대화 상자의 부모를 `TurboismWindowFactory.editorOwner()`로 연결하고 Swing EDT 외부에서 스프라이트 시트를 디코딩하며 파일 선택기 필터와 검증 대화 상자를 현지화했습니다.

### 0.68.6

- 프레임 애니메이션 가져오기 대화 상자 레이아웃을 다듬고 세션 간 옵션을 저장하도록 개선했습니다.

### 0.68.5

- PNG를 병렬로 준비하고 각 프레임을 프로젝트 그룹 내 독립 이미지로 유지합니다.

### 0.68.4

- Cubism 5.0 상단 메뉴 통합을 문서화했습니다.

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
- **플러그인 ID:** `dev.turboism.plugin.frame-animation-import`
