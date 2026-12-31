---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.uitheme
version: 0.68.9
kind: feature
status: preview
delivery: store-candidate
category: appearance
tags: theme, colors, user-interface
turboismApi: "[0.70.10,)"
requiresCubism: false
interface: none
---

# UI 테마 플러그인

> **공식 Turboism 플러그인** · **상태: 프리뷰**

기본 제공 및 사용자 테마 패키지를 관리하고 검토된 시맨틱 외관 변경 사항을 Cubism에 적용합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.9` |
| 플러그인 ID | `dev.turboism.plugin.uitheme` |
| 카테고리 | `appearance` |
| 태그 | theme, colors, user-interface |
| Cubism 필요 여부 | 아니요 |
| 인터페이스 | `none` |
| 라이선스 | Project License |

## 주요 기능

- 테마 상태, 관리자, 기본 테마 적용, 가져오기, 내보내기, 편집, 삭제 및 네이티브 복원 워크플로를 추가합니다.
- 크기가 제한된 ZIP 테마 패키지를 검증하고 사용자 패키지를 플러그인 데이터에 원자적으로 저장합니다.
- 시맨틱 외관 적용이 성공한 후에만 선택한 테마를 영구 저장하고 비활성화 시 소유된 외관을 복원합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.10,)`.
- **Cubism:** 이 플러그인은 Cubism 없이도 초기화할 수 있습니다. 다만 Cubism에 테마를 적용하려면 아래 호환성 블록의 검토 완료 Editor 아티팩트와 시맨틱 외관 서비스가 필요합니다.
- **인터페이스 모드:** `none`.
- **플러그인 종속성:** 선언된 항목 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치된 플러그인의 활성화, 비활성화 또는 제거는 **플러그인 관리(Plugin Management)**에서 수행할 수 있습니다.

## 사용 방법

1. **Turboism → 테마 관리자(Theme Manager)**를 엽니다.
2. 기본 제공 테마를 선택하거나, 사용자 테마를 생성/편집하거나, 검증된 테마 ZIP을 가져옵니다.
3. 선택 항목을 적용합니다. Cubism의 원래 외관을 복원하려면 네이티브 테마 옵션을 사용하세요. 필요 시 관리자에서 사용자 패키지를 내보내거나 삭제할 수 있습니다.

## 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.action.register` | `application` | 테마 관리자, 패키지 가져오기/내보내기, 삭제 및 상태 작업을 등록합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 최상위 메뉴 아래에 테마 관리 명령을 추가합니다. |
| `turboism.config.plugin.read` | `application` | 플러그인 소유 형식화 구성에서 선택한 테마 패키지를 읽습니다. |
| `turboism.config.plugin.write` | `application` | 호스트 외관 적용이 성공한 후 선택한 테마 패키지를 영구 저장합니다. |
| `turboism.cubism.project.read` | `application` | 프로젝트 범위 Cubism 읽기 기능을 통해 SDK 테마 상태 스냅샷을 읽습니다. |
| `turboism.ui.dialog.contribute` | `application` | 통합 테마 선택 창 및 제한된 패키지 워크플로 대화 상자를 표시합니다. |
| `turboism.ui.file-chooser.request` | `application` | 가져오기 및 내보내기를 위해 불투명 ZIP 테마 패키지 핸들을 요청합니다. |
| `turboism.file.read` | `application` | 플러그인 저장소 및 권한이 부여된 가져오기 핸들에서 제한된 테마 아카이브를 읽습니다. |
| `turboism.file.write` | `application` | 제한된 테마 아카이브를 원자적으로 저장, 삭제 및 내보냅니다. |
| `turboism.ui.status.notify` | `application` | 테마 패키지 상태, 가져오기 진행률 및 외관 적용 결과를 표시합니다. |
| `turboism.ui.appearance.modify` | `application` | 시맨틱 외관 서비스를 통해 검토된 기본 테마를 적용하거나 복원합니다. |
| `turboism.process.run` | `application` | 검증된 HTTP/HTTPS 테마 작성자 URL을 시스템 기본 웹 브라우저에서 엽니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

선택한 테마를 `ui-theme/selection.cfg` 플러그인 구성에 저장합니다. 사용자 패키지는 `themes/<theme-id>.zip`으로 플러그인 데이터에 저장되는 크기 제한 ZIP 아카이브이며, 가져오기/내보내기는 사용자가 승인한 불투명 파일 핸들을 사용합니다. 기본 제공 테마는 플러그인의 `themes/` 리소스에서 읽습니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 테마 아카이브, ID, 항목 수, 항목 크기 및 전체 크기는 제한되고 검증되며 잘못된 패키지는 사용할 수 없습니다.
- Cubism 외관을 적용하려면 검토된 시맨틱 외관 서비스가 필요합니다. 관리자는 Cubism 없이도 열 수 있지만 지원되지 않는 경우 호스트 외관 변경은 안전하게 차단됩니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 테마를 적용할 수 없음 | 현재 호스트가 검토된 외관 서비스를 노출하는지 확인하고 상태 알림을 점검하세요. |
| 가져온 패키지가 거부됨 | 유효한 테마 ID와 지원되는 항목을 포함한 크기 제한 Turboism 테마 ZIP인지 확인하세요. |
| 재시작 후 테마가 사라짐 | `ui-theme/selection.cfg`를 확인하고 선택한 사용자 패키지가 플러그인 데이터에 여전히 존재하는지 확인하세요. |

## 변경 이력

### 0.68.9

- 설정 저장 로직을 공용 `:plugins:shared:settings-binding` 모듈로 마이그레이션했습니다.

### 0.68.8

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.7

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.6

- Turboism 0.70.19용 테마 토큰 및 런타임 유지 관리 업데이트를 적용했습니다.

### 0.68.5

- 패키지 가져오기, 내보내기 및 삭제 결과를 현지화된 상태 알림으로 보고합니다.
- 플러그인 작업 레이블과 테마 패키지 상태 메시지를 현지화했습니다.
- 테마 관리자의 패키지 관리(Manage Packages) 하위 대화 상자 흐름을 수정했습니다.

### 0.68.4

- 디포머 색상 및 불투명도를 편집하는 동안 미리 보기를 제공합니다.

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
- **플러그인 ID:** `dev.turboism.plugin.uitheme`
