---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.webdav
version: 0.68.13
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: backup, webdav, automation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# WebDAV 자동 백업 동기화 플러그인

> **공식 Turboism 플러그인** · **상태: 프리뷰**

사용자가 구성한 WebDAV 엔드포인트에 Cubism 백업 아티팩트를 업로드합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.13` |
| 플러그인 ID | `dev.turboism.plugin.webdav` |
| 카테고리 | `workflow` |
| 태그 | backup, webdav, automation |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 명령 팔레트 작업에서 플러그인 전용 **WebDAV 백업(WebDAV Backup)** 창을 열어 연결 설정, 마스킹된 자격 증명, 인라인 연결 테스트, 최근 동기화 활동 및 비파괴적 **사본으로 복원(Restore as Copy)**을 지원하는 원격 백업 탐색을 제공합니다.
- 공유 **플러그인 설정(Plugin Settings)** 창에 비밀번호가 포함되지 않은 안내 메모를 제공합니다. 비밀번호는 WebDAV 백업 창에서만 입력하거나 지울 수 있습니다.
- 저장 트리거 또는 호스트 자동 백업 `.cmo3` 아티팩트를 제한된 재시도와 함께 업로드하고 실패 시 호스트 상태 표시줄에 보고합니다.
- JDK `HttpClient`를 사용하며 저장된 비밀번호는 로그 및 진단 출력에 노출되지 않습니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. Turboism은 아래 호환성 블록에 나열된 검토 완료 Editor 버전만 허용하며, 이 플러그인은 선언된 서비스와 기능이 사용 가능할 때만 각 호스트 기능을 노출합니다.
- **인터페이스 모드:** `swing` (플러그인 소유 WebDAV 백업 창).
- **플러그인 종속성:** 선언된 항목 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

이 공식 플러그인은 Turboism에 포함되어 있으며 **플러그인 마켓(Plugin Market)**을 통해 사용할 수 있습니다. 설치된 플러그인의 활성화, 비활성화 또는 제거는 **플러그인 관리(Plugin Management)**에서 수행할 수 있습니다.

## 사용 방법

1. 명령 팔레트(`WebDAV Backup` 작업)에서 **WebDAV 백업** 창을 엽니다.
2. HTTP(S) 엔드포인트, 원격 경로, 선택적 사용자 이름 및 비밀번호, 트리거 모드, 시간 제한, TLS 및 재시도 설정을 입력합니다. 비밀번호 필드는 비어 있는 상태로 시작하며, 비워 두면 저장된 비밀번호를 유지하고, 새 값을 입력하면 교체하며, **지우기(Clear)**를 누르고 저장하면 제거됩니다.
3. **연결 테스트(Test connection)**를 선택하여 입력한 설정을 인라인으로 확인합니다. 결과는 창에 표시됩니다.
4. **설정 저장(Save Settings)**을 선택하여 변경 사항을 저장합니다. **최근 동기화 활동(Recent Sync Activity)** 탭에서 실패한 업로드를 재시도하거나, **원격 백업(Remote Backups)** 탭에서 원격 스냅샷을 새로 고치고 파일 이름으로 필터링한 뒤 **사본으로 복원(Restore as Copy)**으로 플러그인 데이터 저장소(`restored/`)에 안전한 사본을 다운로드할 수 있습니다.

## 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.config.plugin.read` | `application` | `backup/webdav.cfg` 엔드포인트 구성을 읽습니다. |
| `turboism.event.subscribe` | `application` | 새 백업 아티팩트를 업로드하기 위해 `BackupCompletedEvent`를 구독합니다. |
| `turboism.cubism.backup.observe` | `application` | 백업 완료 사실을 관찰하고 권한으로 보호되는 `BackupArtifactHandle` 표면을 통해 런타임이 발급한 아티팩트 바이트를 읽습니다. 임시 아티팩트는 동일한 핸들을 통해 폐기됩니다. |
| `turboism.config.plugin.write` | `application` | `backup/webdav.cfg` 형식화 키를 통해 플러그인 설정에서 편집한 WebDAV 엔드포인트 설정을 영구 저장합니다. |
| `turboism.action.register` | `application` | `backup.webdav.open-window` 및 `backup.webdav.test-connection` 명령을 등록합니다. |
| `turboism.ui.settings.contribute` | `application` | 공유 플러그인 설정 창에 WebDAV 엔드포인트 컨트롤을 제공합니다. |
| `turboism.ui.dialog.contribute` | `application` | 런타임이 렌더링하는 대화 상자를 통해 연결 테스트 결과를 보고합니다. |
| `turboism.ui.status.notify` | `application` | WebDAV 백업 또는 업로드가 실패할 때 호스트 상태 표시줄에서 사용자에게 알립니다. |
| `turboism.cubism.model.observe` | `application` | 저장 트리거 백업을 실행하기 위해 모델 및 애니메이션 저장 수명 주기를 관찰합니다. |
| `turboism.network.fetch` | `application` | JDK `HttpClient`(`MKCOL`/`PROPFIND`/`PUT`/`GET`/`DELETE`)를 통해 사용자가 구성한 WebDAV 엔드포인트에 백업 아티팩트를 업로드, 나열 및 다운로드합니다. 리디렉션은 절대 따르지 않습니다. |
| `turboism.file.write` | `application` | 기존 로컬 파일을 덮어쓰지 않도록 임시 파일을 거쳐 비파괴적으로 배치하는 방식으로 다운로드한 원격 백업 사본을 플러그인 데이터 저장소에 기록합니다. |

## 개인정보 보호 및 데이터

### 네트워크

사용자가 구성한 WebDAV HTTP(S) 엔드포인트에 연결하여 `MKCOL`, `PROPFIND`, `PUT` 및 `GET`을 사용합니다. 선택적 Basic 인증은 구성된 사용자 이름과 비밀번호를 해당 엔드포인트로 전송합니다. 전송은 구성된 저장 또는 자동 백업 트리거 후 자동으로 실행될 수 있습니다. TLS 검증을 비활성화하면 클라이언트가 모든 인증서를 수락하게 되어 네트워크 공격자가 백업 트래픽을 가로챌 수 있으므로(MITM) 신뢰할 수 있는 사설 엔드포인트가 아닌 한 활성화 상태를 유지하세요.

### 로컬 데이터

엔드포인트 설정과 자격 증명을 `backup/webdav.cfg` 플러그인 구성에 저장합니다. 구성 저장소에는 자격 증명 보관소가 없으므로 비밀번호는 평문으로 저장되며 소유자 전용 파일 권한에 의존합니다. 공유 플러그인 설정 창에는 비밀번호 컨트롤이 노출되지 않으며, 전용 WebDAV 백업 창에서는 비밀번호 필드가 마스킹되고 로그 및 개체 렌더링에서도 마스킹 처리됩니다. 플러그인은 업로드를 위해 대상 백업 파일을 읽습니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 연결 가능한 WebDAV 서버와 Cubism 저장/백업 수명 주기 이벤트가 필요합니다.
- 잘못된 파일, 엔드포인트 오류, 중단된 요청 및 재시도 횟수 초과는 안전하게 실패 처리되며, 서버가 업로드를 수락할 때까지 원격 백업 성공으로 간주하지 않습니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 엔드포인트 테스트 실패 | **WebDAV 연결 테스트(Test WebDAV connection)**를 실행하고 URL, 원격 경로, 자격 증명, TLS 설정 및 서버의 WebDAV 지원 여부를 확인하세요. |
| 백업이 업로드되지 않음 | 동기화가 활성화되어 있고 트리거 모드가 이벤트와 일치하는지 확인한 뒤 플러그인 범위 로그 기록을 점검하세요. |
| 반복적인 서버 오류 | HTTP 상태와 재시도 설정을 확인하세요. 플러그인은 제한된 일시적 오류만 재시도합니다. |
| 업그레이드 후 WebDAV 항목이 두 개 표시됨 | 플러그인이 `plugins/webdav-backup.jar`로 이름이 변경되었습니다. 관리형 업그레이드는 내장 플러그인 ID를 기준으로 이름 변경 전의 오래된 `backup.jar`를 삭제하며, 이전 ID `dev.turboism.plugin.backup`은 런타임에서 거부됩니다. 설치 프로그램이 잠긴 파일을 제거하지 못한 경우에만 남은 `backup.jar`를 수동으로 삭제하세요. |

## 변경 이력

### 0.68.13

- 공유 설정 바인딩을 통해 타입이 지정된 설정 키의 기본값을 노출하여 인라인 및 페이지 단위 초기화 컨트롤로 플러그인 설정을 복원할 수 있도록 했습니다.

### 0.68.12

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.11

- WebDAV 백업 창에 이벤트 기반 파일 이름 필터링과 비파괴적 **사본으로 복원(Restore as Copy)** 스트리밍 다운로드(`GET`)를 지원하는 원격 백업 스냅샷 탐색(`PROPFIND` `Depth: 1`)을 추가했습니다.

### 0.68.10

- WebDAV 백업 창 색상을 라이트 및 다크 호스트 테마용 공유 `TurboismThemeTokens`로 마이그레이션하고 SDK API 최소 버전을 `[0.70.19,)`로 올렸습니다.

### 0.68.9

- 공유 플러그인 설정 바인딩과 리비전 체인 구성 브리지를 내부 `plugins/shared/settings-binding`으로 추출했습니다.

### 0.68.8

- WebDAV 백업 창 구성 읽기 및 쓰기를 Swing EDT 외부로 이동하고 처음 열 때의 중복 구성 로드를 제거했습니다.

### 0.68.7

- 연결 설정, 마스킹된 비밀번호 입력, 인라인 연결 테스트, 최근 동기화 활동 및 실패한 업로드 재시도를 위한 플러그인 소유 WebDAV 백업 창을 추가했습니다.
- 공유 플러그인 설정의 자리 표시자 비밀번호 컨트롤을 비밀번호 없는 안내 메모로 교체했습니다.
- 호스트 상태 표시줄에 백업 및 업로드 실패를 보고합니다.

### 0.68.6

- 엔드포인트 설정을 공유 플러그인 설정 창으로 이동하고 플러그인의 Turboism 메뉴 항목을 제거했습니다.
- 런타임이 렌더링하는 결과 대화 상자와 함께 `backup.webdav.test-connection` 명령으로 엔드포인트 테스트를 유지했습니다.
- 저장된 비밀번호를 렌더링하지 않으며 비밀번호 컨트롤에 저장된 자격 증명을 유지하는 자리 표시자를 표시합니다.

### 0.68.5

- 플러그인이 0.70.4에서 처음 제공된 SDK 구성 및 백업 이벤트 형식을 링크하므로 API 최소 버전을 0.70.4로 올렸습니다.

### 0.68.4

- 백업 프로세스가 새 아티팩트를 보고할 때 파일을 업로드합니다.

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
- **플러그인 ID:** `dev.turboism.plugin.webdav`
