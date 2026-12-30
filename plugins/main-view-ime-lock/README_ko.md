---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.main-view-ime-lock
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: ime, input-method, shortcuts, viewport, workspace
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: none
---

# 메인 뷰 IME 잠금

> **공식 Turboism 플러그인** · **상태: 프리뷰**

Cubism 메인 뷰를 조작하는 동안 입력기(IME) 조합을 자동으로 일시 중지하여 단일 문자 단축키 오작동을 방지하고, 텍스트 입력 필드와 다른 창에서는 IME를 정상적으로 유지합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.5` |
| 플러그인 ID | `dev.turboism.plugin.main-view-ime-lock` |
| 카테고리 | `workflow` |
| 태그 | ime, input-method, shortcuts, viewport, workspace |
| Cubism 필요 | 예 |
| 인터페이스 | `none` |
| 라이선스 | Project License |

## 주요 기능

- Cubism 메인 창 내부의 비텍스트 컴포넌트에서 IME 조합을 일시 중지하여 단일 문자 모델링 단축키나 `Shift` 조합키 사용 시 CJK IME 팝업이 뜨지 않도록 합니다.
- 편집 가능한 텍스트 필드(`JTextComponent` / `TextComponent`), 모달 및 비모달 대화상자, 플러그인 창, 외부 애플리케이션은 그대로 유지하여 텍스트 입력 시 IME가 정상 작동합니다.
- 행 레이블이 `ID`로 끝나는 식별자 입력 필드는 Cubism이 ASCII 식별자만 허용하므로 영문 입력 모드를 유지하고, 일반 텍스트 필드는 사용자의 이전 입력 모드를 복원합니다.
- **플러그인 설정 -> Main View IME Lock**에 토글 체크박스와 잠금 범위 선택기를 추가합니다:
  - **Cubism 메인 창(비텍스트 영역)** *(기본값)*: 메인 창 내 비편집 컨트롤에서 IME를 잠그고 대화상자와 다른 창은 건드리지 않습니다.
  - **메인 뷰 캔버스만(OpenGL 뷰포트)**: OpenGL 뷰포트(`GLJPanel` / `GLCanvas`)에 포커스가 있을 때만 IME를 잠급니다.
  - **모든 Cubism 창(비텍스트 영역)**: 모든 Cubism 창과 대화상자의 비편집 컨트롤에서 IME를 잠그며 텍스트 입력 필드와 외부 앱은 유지합니다.
- 체크 해제, 잠금 범위 변경, 또는 플러그인 비활성화 시 변경된 모든 컴포넌트의 입력기 상태를 자동으로 복원합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.68.1,)`.
- Turboism premain 에이전트를 통해 실행된 Cubism Editor 5.x 세션이 필요합니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

Turboism 표준 릴리스 패키지에 포함되며 플러그인 디렉터리에도 배포됩니다.
**플러그인 관리**에서 **Main View IME Lock**을 활성화하고 안내가 표시되면 Cubism Editor를 재시작하세요.

## 사용 방법

1. **플러그인 관리**에서 **Main View IME Lock**을 활성화합니다.
2. **플러그인 설정 -> Main View IME Lock**에서 **IME를 영문으로 잠금** 옵션과 원하는 **잠금 범위**를 선택합니다.
3. 평소처럼 Cubism 메인 뷰를 조작합니다. 비텍스트 컨트롤에서는 IME가 자동으로 일시 중지되고, 편집 가능한 텍스트 상자나 다른 창으로 포커스를 옮기면 자동으로 복원됩니다.

## 선언된 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

- `turboism.config.plugin.read`
- `turboism.config.plugin.write`
- `turboism.ui.settings.contribute`

## 개인정보 및 데이터

플러그인 설정에 활성화 여부와 선택한 잠금 범위만 저장하며, 사용자 데이터를 수집하거나 전송하지 않습니다.

## 상태 및 제한 사항

- 프리뷰 상태입니다. 문자 하위 집합을 변경하지 않고 AWT `InputContext` 조합 상태만 전환하여 Windows에서 반각 변환 모드를 유지하며, 폴백으로 컴포넌트 입력기를 비활성화합니다. AWT `InputContext` 조합 상태 변경을 무시하는 서드파티 TSF 입력기에서는 입력기 표시기가 바뀌지 않을 수 있습니다.

## 문제 해결

- **도구 모음이나 팔레트에서 여전히 IME가 활성화되는 경우**: **플러그인 설정 -> Main View IME Lock**에서 **잠금 범위**를 **Cubism 메인 창(비텍스트 영역)** 또는 **모든 Cubism 창(비텍스트 영역)**으로 변경하세요.
- **일시적으로 비활성화해야 하는 경우**: **플러그인 설정 -> Main View IME Lock**에서 **IME를 영문으로 잠금** 체크를 해제하고 **적용** 또는 **확인**을 클릭하면 즉시 복원됩니다.

## 변경 이력

### 0.1.5

- 활성화 토글과 적용 범위 선택기의 기본값을 선언하여 인라인 및 페이지 단위 초기화 컨트롤로 기본값을 복원할 수 있도록 했습니다.

### 0.1.4

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.1.3

- 문자 하위 집합을 설정하지 않고 AWT `InputContext` 조합 상태만 전환하여 Windows의 반각 영숫자 및 문장 부호 변환 모드를 유지하도록 수정했습니다.

### 0.1.2

- Turboism 0.70.19 대응 이벤트 기반 생명주기 및 런타임 유지보수 업데이트.

### 0.1.1

- 포커스 활성화 후 AWT `InputContext` 하위 집합을 통해 입력 모드를 전환하고 `ID` 접미사 레이블 필드를 영문 입력 모드로 유지하도록 개선.

### 0.1.0

- 최초 릴리스. 플러그인 설정 토글 및 3가지 잠금 범위(메인 창, 메인 뷰 캔버스만, 모든 Cubism 창) 지원.

## 지원 및 라이선스

문제는 [Turboism Issues](https://github.com/turboism/Turboism/issues)에 제보해 주세요. Project License에 따라 제공됩니다.
