---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-preview
version: 0.68.15
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, navigation
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: swing
---

# 최근 파일 미리보기 플러그인

> **공식 Turboism 플러그인** · **상태: 프리뷰**

크기가 제한된 썸네일을 캡처하여 Cubism의 최근 파일(Recent Files) 호버 팝업에 표시합니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.15` |
| 플러그인 ID | `dev.turboism.plugin.recent-preview` |
| 카테고리 | `workflow` |
| 태그 | recent-files, preview, navigation |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- 지원되는 프로젝트 열기/저장 활동 후 최대 300×300 크기의 모델링 화면 미리보기를 캡처하여 기존 팝업 범위 내에 렌더링합니다.
- 진행 중이거나 변경되지 않은 캡처의 중복을 제거하고 캐시된 콘텐츠를 최근 파일 호버 UI에 제공합니다.
- 불투명(opaque) 최근 파일 ID와 경로를 저장하지 않는 캐시 인덱스를 사용합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.4,)`.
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

1. 플러그인이 활성화된 상태에서 Cubism 프로젝트를 열거나 저장합니다.
2. Cubism의 최근 파일 화면을 열고 최근 항목에 마우스를 올립니다.
3. 팝업에 캐시된 썸네일과 사용 가능한 표시 메타데이터가 표시되며, 오래되었거나 사용할 수 없는 캡처는 안전하게 건너뜁니다.

## 플러그인 간 이벤트 계약

이 플러그인은 두 개의 공개 이벤트(각각 계약 버전 `1.0.0`)를 내보냅니다.

- `thumbnail.captured` — SDK 소유 페이로드 `RecentPreviewCapturedEvent`는 불투명 최근 파일 ID, 표시 이름, 캡처된 `ScreenshotImage`, 바로 사용할 수 있는 썸네일 `PanelView`를 전달합니다.
- `thumbnail.deleted` — SDK 소유 페이로드 `RecentPreviewDeletedEvent`는 불투명 최근 파일 ID만 전달하며 캐시된 썸네일이 제거되었음을 알립니다.

소비자 플러그인은 `ordering: after`로 `dev.turboism.plugin.recent-preview`에 대한 종속성을 선언하고, 이벤트를 가져오며, 이벤트 구독 권한을 선언해야 합니다.

```json
"dependencies": [{
  "id": "dev.turboism.plugin.recent-preview",
  "version": "[0.68.0,1.0.0)",
  "type": "required",
  "ordering": "after",
  "reason": "Consumes committed recent-file previews."
}],
"eventImports": [{
  "provider": "dev.turboism.plugin.recent-preview",
  "eventId": "thumbnail.captured",
  "contractVersion": "[1.0.0,2.0.0)",
  "eventType": "dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent",
  "required": true
}]
```

`@SubscribeEvent` 또는 `context.eventBus().subscribe(RecentPreviewCapturedEvent.class, ...)`로 구독합니다. 바이트 스트림에는 `event.image().png()`를, `PanelView` 파트에는 `event.thumbnail()`을 사용하세요. 새 캡처는 실시간으로 게시되며, 공급자는 시작 직후 및 소비자가 `RecentPreviewCacheService.requestReplay()`로 재생을 요청할 때마다 기존 디스크 캐시의 제한된 스냅샷을 다시 재생하므로 핫 설치되거나 다시 활성화된 종속 플러그인도 기존 썸네일을 즉시 받을 수 있습니다.

## 기능

플러그인 매니페스트에 선언된 기능이 없습니다.

## 캐시 공급자

이 플러그인은 런타임 중재 `RecentPreviewCacheService`를 통해 미리보기 캐시 공급자로 등록됩니다. 종속 플러그인이 불투명 최근 파일 ID로 삭제를 요청하거나 캐시된 썸네일의 온디맨드 재생을 요청하면, 이 플러그인은 캐시 저장소를 격리된 상태로 유지하면서 해당 작업을 수행합니다.

## 권한

| 권한 | 범위 | 요청 이유 |
|---|---|---|
| `turboism.cubism.model.observe` | `application` | 제한된 미리보기 캡처를 트리거하는 모델 열기/저장 수명 주기 콜백을 수신합니다. 선언되지 않으면 수명 주기 레지스트리가 이를 필터링합니다. |
| `turboism.cubism.recent-file.read` | `application` | 불투명 파일 ID로 미리보기 캐시의 키를 지정하기 위해 호스트 최근 파일 프로젝션을 나열합니다. |
| `turboism.ui.viewport.read` | `application` | 최근 파일용으로 크기가 제한된 모델링 화면 미리보기 썸네일을 캡처합니다. |
| `turboism.ui.recent-preview.contribute` | `application` | 호스트 최근 파일 호버 브리지에 썸네일 팝업 콘텐츠를 제공하고 이 플러그인을 미리보기 캐시 공급자로 등록합니다. |
| `turboism.file.read` | `application` | 플러그인 격리 캐시 저장소에서 캐시된 미리보기 PNG를 읽습니다. |
| `turboism.file.write` | `application` | 플러그인 격리 캐시 저장소에 미리보기 PNG와 경로 없는 인덱스를 원자적으로 기록합니다. |
| `turboism.event.publish` | `application` | 공개 `thumbnail.captured` / `thumbnail.deleted` 이벤트를 가져오는 종속 플러그인에 커밋된 썸네일과 삭제 내역을 게시합니다. |
| `turboism.event.subscribe` | `application` | 미리보기 캡처를 예약하는 문서 변경 이벤트를 구독합니다. |
| `turboism.cubism.project.read` | `application` | 프로젝트 수명 주기 이벤트에서 활성 문서 식별자를 읽습니다. |
| `turboism.plugin.lifecycle.observe` | `application` | 소비자 플러그인이 로드될 때 캐시된 미리보기 썸네일을 다시 브로드캐스트하기 위해 플러그인 수명 주기 이벤트를 관찰합니다. |

## 개인정보 보호 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

플러그인 캐시 경로 `recent-preview/images/` 및 `recent-preview/index/` 아래에 크기가 제한된 PNG 썸네일과 경로 없는 인덱스 항목을 저장합니다. 키는 불투명 최근 파일 ID에서 파생된 SHA-256 값이며 인덱스 항목에는 의도적으로 파일 경로를 포함하지 않습니다. 디스크 캐시는 외부에서 캐시 데이터를 삭제할 때까지 비활성화 후에도 유지됩니다.

### 원격 분석

이 플러그인은 원격 분석 데이터를 전송하지 않습니다.

플러그인 수명 주기 및 오류 기록은 플러그인 ID가 첨부된 상태로 Turboism 세션 로그와 Cubism 호스트 로그에 표시될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 최근 파일, 뷰포트 스크린샷 및 최근 파일 미리보기 기여 서비스가 필요합니다.
- 캡처는 비동기적이며 크기가 제한됩니다. 프로젝트 변경, 오래된 ID, 잘못된 PNG 또는 사용할 수 없는 뷰포트가 발생하면 결과를 건너뜁니다.

## 문제 해결

| 증상 | 확인할 사항 |
|---|---|
| 호버 팝업에 썸네일이 없음 | 프로젝트를 열거나 저장한 후 캡처를 기다리고 뷰포트/최근 파일 서비스가 사용 가능한지 확인하세요. |
| 이전 썸네일이 남아 있음 | 프로젝트를 다시 열거나 저장하여 조정을 트리거하세요. 잘못되었거나 오래된 캐시 항목은 무시됩니다. |
| 캐시 용량이 증가함 | Turboism의 저장소 관리를 통해 이 플러그인의 캐시를 지우거나 Turboism이 중지된 상태에서 플러그인 캐시를 제거하세요. |

## 변경 이력

### 0.68.15

- 패키징된 플러그인 아티팩트를 라이브 플러그인 카탈로그와 맞추기 위해 패치 버전을 올렸습니다.

### 0.68.14

- 설치 및 활성화 절을 현재의 번들 및 플러그인 마켓 배포에 맞게 갱신했습니다.

### 0.68.13

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.12

- 미리 로드된 `lastModified` 메타데이터와 `HistoryLifecycleEvent` 변경 추적을 사용하여 열기, 문서 전환 및 미편집 저장 시의 미리보기 캡처 중복을 제거했습니다.

### 0.68.11

- 주기적인 최근 파일 미리보기 폴링 및 Swing 타이머를 수명 주기 훅과 단일 무장 유휴 캡처 검사로 교체했습니다.

### 0.68.10

- 캐시된 썸네일을 쓰고 제공할 때 PNG 서명과 IHDR CRC-32 체크섬을 검증합니다.

### 0.68.9

- 네이티브 프로젝트 아이콘을 사용하여 애니메이션 프로젝트를 지원합니다.

### 0.68.8

- 플러그인이 0.70.4에서 처음 제공된 SDK 프로젝트 문서 이벤트 형식을 링크하므로 API 최소 버전을 0.70.4로 올렸습니다.

### 0.68.7

- 문서 수명 주기 이벤트 후 편집기가 유휴 상태일 때 미리보기를 캡처합니다.

### 0.68.6

- 저장 직전에 미리보기를 캡처하고 750 ms 툴킷 유휴 창을 대기하여 캡처가 활성 제스처를 방해하지 않도록 했습니다.

### 0.68.5

- Cubism 5.3.05 호환성 선언을 업데이트했습니다.

### 0.68.1

- 재생 계약(`RecentPreviewCacheService$ReplayHandler`, `requestReplay()`)이 `[0.70.4,)`에서 처음 제공되었으므로 최소 Turboism API를 `[0.70.4,)`로 올렸습니다.

### 0.68.0

- README 메타데이터를 플러그인 디스크립터와 일치시켰습니다.

### 0.1.0

- 최초 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.recent-preview`
