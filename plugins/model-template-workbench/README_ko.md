---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.model-template-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: template, rigging, artmesh, mapping, workflow
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 모델 템플릿 워크벤치

> **Turboism 공식 플러그인** · **상태: 개발 중**

Cubism 모델 템플릿 탐색, 로컬 템플릿 관리, 드라이런 ArtMesh 매핑 미리보기, 병합 설정 및 Cubism 5.0 `.cmo3` 폴백을 제공하는 이벤트 기반 비모달 워크벤치입니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.0` |
| 플러그인 ID | `dev.turboism.plugin.model-template-workbench` |
| 카테고리 | `modeling` |
| 태그 | template, rigging, artmesh, mapping, workflow |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **템플릿 카탈로그 탐색:** `ModelTemplateService.list()`를 통해 `LOCAL` 및 `OFFICIAL` 템플릿을 범위·키워드로 필터링하고 메타데이터를 확인합니다.
- **템플릿 라이브러리 관리:** 현재 모델에서 로컬 템플릿 생성(`create`), `UserFileAccessService` 기반 `.cmo3` 가져오기(`importTemplate`), 확인 팝업이 있는 `LOCAL` 삭제(`OFFICIAL` 자동 보호)를 지원합니다.
- **드라이런 ArtMesh 매핑 미리보기:** `preview(PreviewRequest)`로 매핑을 미리 점검하고 전체/매칭됨/미매칭 필터링, 인라인 재지정·초기화, `replaceAutoMappings` 전환 및 네이티브 자동 매칭 복원을 제공합니다.
- **병합 전략 설정:** `IdMergeMode`(`OVERWRITE`/`ADD`)와 6가지 세부 `MergeOptions` 규칙 및 호스트 기본값 복원을 지원합니다.
- **Cubism 5.0 호환 폴백:** Cubism 5.0.x에서는 5.1+ 기능 경계를 안내하고 `EditorFileCommand.MODELING_TEMPLATE`을 통해 `.cmo3` 파일을 단일 Undo로 직접 적용할 수 있습니다.
- **순수 이벤트 기반 동기화:** 타이머나 폴링 없이 라이프사이클 이벤트로 상태를 동기화합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** Cubism이 필요합니다. 공개 `dev.turboism.sdk` 계약만 사용합니다(정확한 지원 버전은 아래 자동 생성 호환성 블록 참조).
- **인터페이스 모드:** `swing`.
- **플러그인 의존성:** 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 플러그인은 **개발 전용** 소스 저장소 플러그인입니다. 개발 런타임에서 빌드 후 **Turboism -> 플러그인 관리**에서 **Model Template Workbench**를 활성화하세요.

## 사용 방법

1. Cubism Editor에서 모델 문서를 엽니다.
2. **Turboism -> 모델 템플릿 워크벤치...**를 엽니다.
3. Cubism 5.1+에서는 템플릿을 선택하고 ArtMesh 매핑과 병합 옵션을 확인한 뒤 **템플릿 적용 (단일 Undo)**을 클릭합니다.
4. Cubism 5.0.x에서는 **.cmo3 파일 선택 후 적용...**으로 직접 적용합니다.

## 기능 선언(Capabilities)

- `cubism.editor-commands.execute`

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 폴링 없이 카탈로그 새로고침 및 미리보기 무효화를 위해 라이프사이클 이벤트를 구독합니다. |
| `turboism.action.register` | `application` | 명령 팔레트에서 사용할 수 있는 액션을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴에 항목을 추가합니다. |
| `turboism.ui.file-chooser.request` | `application` | `.cmo3` 가져오기 및 Cubism 5.0 직접 적용을 위한 사용자 승인 파일 선택을 요청합니다. |
| `turboism.file.read` | `application` | 파일 경로를 노출하지 않고 승인된 `.cmo3` 페이로드를 읽습니다. |
| `turboism.cubism.model.read` | `application` | 템플릿 목록 조회 및 드라이런 ArtMesh 매핑 미리보기를 수행합니다. |
| `turboism.cubism.model.write` | `application` | 로컬 템플릿 생성/가져오기/삭제 및 단일 Undo 그룹 내 템플릿 적용을 수행합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 사용하지 않습니다.

### 로컬 데이터

플러그인 전용 로컬 파일을 저장하지 않습니다.

### 원격 측정

원격 측정 데이터를 전송하지 않습니다.

## 상태 및 제한 사항

- **상태:** 개발 중.
- 전체 템플릿 라이브러리 탐색 및 세부 병합 옵션은 Cubism Editor 5.1.00 이상이 필요합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 호환 모드가 표시됨 | Cubism 5.0.x에서는 `.cmo3` 직접 적용을 사용하거나 5.1.00 이상으로 업그레이드하세요. |
| 삭제 버튼이 비활성화됨 | `OFFICIAL` 템플릿은 읽기 전용입니다. `LOCAL` 템플릿을 선택하세요. |

## 변경 로그

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.model-template-workbench`
