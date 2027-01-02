---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mcp
version: 0.68.64
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: mcp, automation, external-tools
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# Turboism MCP 서버

> **Turboism 공식 플러그인** · **상태: 프리뷰**

로컬 루프백 인터페이스에서 변경 작업을 Bearer 토큰으로 보호하는 MCP Streamable HTTP 서버를 실행합니다(stdio 브리지가 토큰을 자동으로 공급합니다).

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.64` |
| 플러그인 ID | `dev.turboism.plugin.mcp` |
| 공개 카탈로그 | 248 도구 · 27 리소스 · 2 템플릿 · 11 프롬프트 |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |

## 기능 개요

- 타입화된 도메인 수준의 모델 객체, 파라미터, 바인딩, 히스토리, Editor 명령 도구를 제공합니다.
- 활성 문서, 모델, 워크스페이스, Cubism Core 및 정제된 런타임 진단을 JSON 리소스로 공개합니다.
- 검사, 진단, 편집, 복구 및 범위가 지정된 Editor 자동화를 위한 워크플로우 프롬프트를 제공합니다.
- 루프백 클라이언트만 처리하며 Origin, 본문 크기, 프로토콜, 세션, 속도 제한을 강제합니다.
- 자격 증명이 없는 stdio 실행 디스크립터(실행 중인 JVM 런처, 플러그인 클래스패스, 브리지 메인 클래스, 상태 디렉터리)를 런타임 연결 경계를 통해 공개하여 ACP 플러그인 등 번들 소비자가 토큰을 직접 다루지 않고 사전 컴파일된 브리지에 연결할 수 있도록 합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.20,)`.
- **Cubism:** 아래 자동 생성된 호환성 매트릭스에 기재된 검토된 정확한 Editor 아티팩트를 허용합니다. 호스트 리소스는 해당 공개 SDK 기능을 사용할 수 없을 때 안전하게 실패(fail-closed)하며 빈 성공 결과를 만들어내지 않습니다.
- **전송 계층:** 프로토콜 `2025-11-25`를 사용하는 MCP Streamable HTTP. 지원되는 이전 프로토콜 버전에 대해 호환성 협상을 수행합니다.
- **인터페이스 모드:** `swing`. 로컬 MCP 연결 정보 창을 제공합니다.
- **플러그인 의존성:** 선언되지 않음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.3.05.
- 알파 합성(블렌드 모드) 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Blend modes (independent RGB & Alpha composition) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 드로어블 알파 합성 쓰기 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Blend modes (independent RGB & Alpha composition) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 파트 클리핑 마스크 ID 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Part offscreen drawing (part opacity and clipping masks) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 파트 알파合成 쓰기 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Blend modes (independent RGB & Alpha composition) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 파트 클리핑 마스크 쓰기 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Part offscreen drawing (part opacity and clipping masks) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 파트 불투명도 쓰기 에서만 5.3.00–5.3.05（[Cubism 5.3.00에 Part offscreen drawing (part opacity and clipping masks) 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 자동 흔들림 제외 5.0.00–5.0.06（[Cubism 5.1.00에 Auto sway (Yure) generation 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 자동 흔들림 바인딩 제외 5.0.00–5.0.06（[Cubism 5.1.00에 Auto sway (Yure) generation 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 자동 흔들림 설정 제외 5.0.00–5.0.06（[Cubism 5.1.00에 Auto sway (Yure) generation 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 흔들림 변형 설정 제외 5.0.00–5.0.06（[Cubism 5.1.00에 Auto sway (Yure) generation 추가](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

1. Turboism 공식 릴리스 패키지, **플러그인 마켓(Plugin Market)**, 또는 **플러그인 관리(Plugin Management)**를 통해 플러그인을 설치하고 활성화합니다.
2. **Turboism → MCP 연결**을 엽니다. 이 창에는 현재 로컬 주소와 범위가 제한된 프로세스 내 연결/요청 이력이 표시됩니다.
3. **stdio 클라이언트 설정** 항목을 로컬 MCP 클라이언트에 복사합니다(권장). 또는 직접 HTTP 클라이언트에 HTTP 주소를 복사합니다. 기본 우선 주소는 `http://127.0.0.1:43123/mcp`이며, 해당 포트가 이미 사용 중인 경우(예: 여러 Cubism 인스턴스를 동시에 실행할 때) 자동으로 다음 빈 루프백 포트로 폴백합니다(플러그인 설정 또는 `-Dturboism.mcp.autoPortFallback=true|false`, `-Dturboism.mcp.maxPortProbeCount=64`로 제어 가능). stdio 클라이언트는 토큰을 직접 관리하지 않아도 되며, 직접 HTTP 클라이언트는 변경 도구 호출 및 세션 종료 시 `Authorization: Bearer <토큰>`(플러그인 상태 디렉터리의 `mcp.token` 내용)이 필요합니다.
4. 연결을 진단할 때는 창을 열어 둔 채 **새로 고침**으로 최신 이력을 불러옵니다.
5. 프로그래밍 방식의 로컬 소비자는 사용자별 플러그인 상태 디렉터리의 인스턴스 레지스트리 `instances/<instanceId>.json` 또는 소유자 전용 권한으로 저장된 `mcp-connection.json`을 읽을 수 있습니다. 다중 인스턴스 실행 시 `TurboismMcpBridge`는 `--list-instances`, `--instance <id|pid>`(`TURBOISM_MCP_INSTANCE`), `--project <이름|경로|documentId>`(`TURBOISM_MCP_PROJECT`), `--endpoint <루프백 URL>`(`TURBOISM_MCP_ENDPOINT`)를 지원하며, 지정하지 않으면 가장 최근에 활성화된 실행 중 인스턴스로 라우팅합니다.
6. `initialize`를 완료하고 `MCP-Session-Id`를 유지한 채 `notifications/initialized`를 전송하며 이후 요청에는 협상된 프로토콜 버전을 포함합니다.

서버는 루프백에만 바인딩되며 연결 파일은 소유자 권한으로 보호됩니다. 표시되는 이력에는 MCP 세션 ID가 포함되지 않으며 프로세스 종료 시 폐기됩니다.

## 사용 방법

**Turboism → MCP 연결**에 표시된 설정으로 로컬 클라이언트를 연결합니다. stdio 브리지를 사용하면 추가 인증 설정이 필요하지 않습니다.

### 주요 코딩 에이전트

**Claude Code**

```bash
claude mcp add --transport http turboism \
  http://127.0.0.1:43123/mcp
```

동일한 Claude Code JSON 설정:

```json
{
  "mcpServers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Visual Studio Code**

```json
{
  "servers": {
    "turboism": {
      "type": "http",
      "url": "http://127.0.0.1:43123/mcp"
    }
  }
}
```

**Codex CLI**

다음 항목을 추가합니다.

```toml
[mcp_servers.turboism]
url = "http://127.0.0.1:43123/mcp"
```

**Mistral Vibe CLI**

1. MCP 연결 창을 열고 **Mistral Vibe**를 선택합니다.
2. 도구 범위를 선택하고 TOML 스니펫을 복사합니다.
3. 스니펫을 `~/.vibe/config.toml`에 추가하고 기존 `turboism` 서버 항목이 있으면 교체합니다.
4. `PATH`에 JDK가 포함된 환경에서 Vibe를 다시 시작합니다.

stdio 브리지가 로컬에서 토큰을 읽으므로 스니펫에는 자격 증명이 포함되지 않습니다.
Turboism ACP 플러그인은 Vibe를 실행할 때 브리지를 자동으로 연결합니다.

### 오프라인 도움말 및 카탈로그 탐색

플러그인 시작 시 상태 디렉터리의 `TurboismMcpBridge.java` 옆에 `help-catalog.json`이 원자적으로 게시됩니다. 외부 에이전트는 Cubism 실행이나 네트워크 연결 없이 오프라인으로 도메인, 작업 스키마, 번들 가이드를 조회할 수 있습니다.

```bash
java <plugin-state-dir>/TurboismMcpBridge.java help domains --output json
java <plugin-state-dir>/TurboismMcpBridge.java help domain blend_shapes --output json
java <plugin-state-dir>/TurboismMcpBridge.java help operation turboism.blend_shapes.write --output json
java <plugin-state-dir>/TurboismMcpBridge.java help search "blend shape" --limit 10 --output json
java <plugin-state-dir>/TurboismMcpBridge.java help guide modeling-reference --section "Workflow" --output text
```

지원 옵션은 `--output json|text`, `--scope read_only|modeling|animation|authoring|all`, `--type all|operation|guide`, `--domain <domain>`, `--limit <n>`, `--section <heading>`, `--start-line <n>`, `--end-line <n>`, `--state-dir <dir>`, `--catalog <path>`입니다. 플러그인 JAR에 내장된 스냅샷은 `java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpHelpCli <하위명령>`으로 직접 조회할 수도 있습니다.

라이브 서버에 `minimal` 또는 `grouped` 도구 형태로 연결하면 동일한 카탈로그 및 검색 엔진이 `turboism.catalog.call`과 함께 읽기 전용 메타 탐색 도구로 노출됩니다.

- `turboism.catalog.list_operations`: 범위 및 키워드 필터로 도메인과 작업 목록을 조회합니다.
- `turboism.catalog.get_operation`: 작업의 전체 `inputSchema`, `outputSchema`, `scopes`, `relatedGuides`를 반환합니다.
- `turboism.catalog.search`: 작업과 번들 가이드 섹션을 아우르는 다중 토큰 가중치 검색과 스니펫을 반환합니다.
- `turboism.catalog.get_guide_section`: 번들 가이드 목록, 목차 또는 특정 섹션 본문(선택적 `startLine`/`endLine` 범위)을 반환합니다.

### 단발 및 배치 CLI (`McpCallCli`)

플러그인 시작 시 상태 디렉터리의 `TurboismMcpBridge.java` 및 `help-catalog.json` 옆에 크로스 플랫폼 실행 스크립트(`turboism-mcp-call`, `turboism-mcp-call.cmd`)도 자동으로 게시됩니다. 터미널 에이전트와 자동화 스크립트는 MCP Host 없이도 직접 도구를 호출할 수 있으며, 전송 전 로컬 `McpJsonSchema`로 인자를 검증하고 PNG/JPEG/WebP `ImageContent`를 자동으로 `--out-dir`에 저장합니다.

```bash
<plugin-state-dir>/turboism-mcp-call turboism.documents.read
<plugin-state-dir>/turboism-mcp-call turboism.render.pose --out-dir ./shots --width 512 --height 512
printf '{"tool":"turboism.documents.read","arguments":{}}\n' | <plugin-state-dir>/turboism-mcp-call --batch-stdin --out-dir ./shots
java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpCallCli turboism.documents.read --state-dir <plugin-state-dir>
```

`--instance`, `--project`, `--endpoint`, `--state-dir`, `--body-json`, `--stdin`, `--batch-stdin`, `--out-dir`, `--inline-images`, `--list-instances` 및 스키마 기반 `--<param> <value>` 플래그를 지원합니다. 종료 코드는 `0`(성공), `1`(도구/비즈니스 오류), `2`(사용법/스키마 검증 오류), `3`(연결/인증 오류)입니다.

## 공개 MCP 카탈로그

### 도구

| 도구 | 목적 |
|---|---|
| `turboism.model_objects.read` | 유계 활성 모델 객체를 읽고 보호된 쓰기를 위한 CAS `state`(`documentId`, `modelId`, `historyGeneration`, `historyRevision`)를 반환합니다. |
| `turboism.model_objects.write` | `expectedState` CAS 검증과 함께 순서가 지정된 생성, 이름 변경, 부모 변경, 삭제 작업을 적용합니다(`transactionEligible: true`; `delete`에는 `confirmDelete: true` 필요). |
| `turboism.parameters.write` | `expectedState` CAS 검증과 함께 타입화된 파라미터 값, 생성, 그룹, 네이티브 `labelColor` 및 선택적 `labelTextColor` 작업을 적용합니다(`transactionEligible: true`). |
| `turboism.parameters.update_definition` | `expectedState` CAS 검증과 함께 기존 파라미터 정의를 갱신합니다(`transactionEligible: true`). |
| `turboism.parameters.structure.read` | 유계 파라미터 폴더 혼합 순서, 정의 및 명시적 Combined 메타데이터를 읽습니다. |
| `turboism.documents.read` | 빈 세션을 포함하여 파일 경로 없이 유계 프로젝트 문서 식별자를 읽습니다. |
| `turboism.documents.activate` | Cubism 5.3에서 단일 뷰 모델 탭을 선택합니다. |
| `turboism.documents.close` | 기존 파일이 있고 단일 뷰를 가진 깨끗한 활성 모델만 닫습니다. |
| `turboism.documents.wait_ready` | 안정적인 활성 저작 식별자를 한 번 확인합니다. |
| `turboism.documents.set_reference` | 활성 소스 모델을 고정하고 해당 문서에 대한 MCP 쓰기를 차단합니다. |
| `turboism.documents.clear_reference` | 이 세션의 참조 고정을 해제합니다. |
| `turboism.reference.analyze` | 탭을 전환하지 않고 고정된 구조를 읽습니다. |
| `turboism.reference.match_parts` | 고유한 정확 일치 파트 이름을 찾고 모호성을 보고합니다. |
| `turboism.reference.compare` | 활성 모델과 이름 및 파라미터 ID를 비교합니다. |
| `turboism.reference.transfer_parameters` | 대상 모델에 독립적인 일반 파라미터 정의를 생성합니다. |
| `turboism.reference.transfer_deformers` | 워프 그리드 또는 회전 피벗을 대상 파트 하나에 맞춥니다. |
| `turboism.reference.transfer_rigging` | 일치하는 네이티브 템플릿의 명시적 메시 쌍을 ADD 모드로 적용합니다. |
| `turboism.parameter_bindings.write` | `expectedState` CAS 검증과 함께 타입화된 파라미터 바인딩 작업 및 네이티브 원자적 전송을 적용합니다(`transactionEligible: true`). |
| `turboism.authoring.interpolation.read` | ArtMesh, ArtPath, WarpDeformer, RotationDeformer의 확장 파라미터 보간 설정을 읽습니다. |
| `turboism.authoring.interpolation.apply` | ArtMesh, ArtPath, 디포머, 모프 전반에 검증된 `LINEAR`, `ELLIPSE`, `SNS_CURVE` 보간 설정을 기록합니다. |
| `turboism.art_paths.read` | Cubism 5.1–5.3 ArtPath 메타데이터, 제어점, 곡선/브러시 설정, 클리핑 마스크, 파라미터 바인딩을 읽습니다. |
| `turboism.art_paths.write` | `expectedState` CAS 검증과 함께 Cubism 5.1–5.3 ArtPath를 생성, 이름 변경, 편집, 지오메트리/브러시 갱신 또는 삭제합니다(`transactionEligible: true`). |
| `turboism.drawables.read` | 활성 ArtMesh의 타입화된 드로어블 메타데이터와 CAS `state`를 읽습니다. |
| `turboism.drawables.select` | 활성 모델에서 명시적 드로어블 ID를 선택합니다. |
| `turboism.drawables.write` | `expectedState` CAS 검증과 함께 타입화된 드로어블 쓰기(`create_hit_test` 포함)를 적용합니다(`transactionEligible: true`). |
| `turboism.textures.psd.export` | 기존 원시 이미지에 대한 승인된 PSD 내보내기를 시작합니다. |
| `turboism.textures.psd.status` | 비동기 PSD 왕복 작업의 유지된 상태를 조회합니다. |
| `turboism.textures.psd.replace` | 승인된 PSD 권한으로 기존 원시 이미지를 교체합니다. |
| `turboism.textures.psd.release` | 유지된 PSD 왕복 작업 상태를 해제합니다. |
| `turboism.glues.read` | 정확한 버전의 Glue 저작 상태와 정점 가중치를 나열하거나 읽습니다. |
| `turboism.glues.write` | `set_vertex_bindings`를 포함한 Undo 지원 Glue 변경을 하나 적용합니다. |
| `turboism.textures.read` | 유계 텍스처 라이브러리 메타데이터와 새 상태 토큰을 읽습니다. |
| `turboism.textures.write` | 네이티브 Undo와 함께 보호된 텍스처 라이브러리 작업(`resize_texture_atlas` 포함)을 하나 적용합니다(`transactionEligible: true`). |
| `turboism.atlas.read` | 세션에 유지된 유계 완전 아틀라스 스냅샷을 읽습니다. |
| `turboism.atlas.plan` | 쓰기 없이 결정론적 셸프 계획, 등록된 서드파티 패킹 알고리즘(`ALGORITHM`) 또는 배치/페이지 패치(`EDIT`)를 생성합니다. |
| `turboism.atlas.apply` | 네이티브 Undo와 함께 완전한 텍스처 아틀라스 레이아웃(직사각형 또는 회전/스케일 폴리곤 배치)을 적용합니다(`transactionEligible: true`; 트랜잭션 내 동기 실행, 단독 호출 시 비동기). |
| `turboism.atlas.result` | 호스트 접근 없이 유지된 아틀라스 작업 결과를 읽습니다. |
| `turboism.atlas.cancel` | 네이티브 진입 전에 취소를 요청합니다. |
| `turboism.atlas.window` | 라이브 텍스처 아틀라스 편집기 세션 요약을 검사하고 패킹 알고리즘 목록 조회 및 활성 자동 레이아웃 알고리즘을 선택합니다. |
| `turboism.export.moc.plan` | 내보내기 설정/소스 메타데이터(Cubism 5.0.00–5.3.05, 선택적 `settings.targetFormat`, `settings.exportType`(`SDK`/`NIZIMA`), `settings.nizimaModelName`, `settings.nizimaPreviewTextureScale`, 물리/사용자 데이터/히트 영역/포즈/표정/표시 정보 포함)를 검사하고 `NIZIMA` 모드에서 저장된 `.cmo3` 가용성 및 통합 듀얼 해상도 픽셀 예산을 검증한 뒤 불변 세션 계획을 발급합니다. |
| `turboism.export.moc.execute` | 공식 MOC/Core 검증, ZIP 인코딩(기본 `SDK` 단일 번들 `MOC_STATIC_PACKAGE`: PNG/정규화 네이티브 `model3.json` 및 선택적 보조 파일, 또는 `NIZIMA` 듀얼 해상도 3번들 `MOC_NIZIMA_PACKAGE`: `export.zip`, `preview.zip`, `original.zip`, `export-fidelity-report.json`, `export-manifest.json`) 및 승인된 원자적 파일 쓰기를 시작합니다. |
| `turboism.export.moc.result` | 호스트 읽기 없이 유지된 내보내기 결과와 아티팩트 해시를 읽습니다. |
| `turboism.export.moc.cancel` | 파일 쓰기 진입 전에 취소를 요청합니다. |
| `turboism.history.read` | 불변 네이티브 Undo 히스토리 스냅샷을 읽습니다. |
| `turboism.history.undo` | 세대, 리비전 및 선택적 항목 식별자로 보호된 Undo를 수행합니다. |
| `turboism.history.redo` | 세대, 리비전 및 선택적 항목 식별자로 보호된 Redo를 수행합니다. |
| `turboism.transaction.execute` | 대상 읽기와 Undo 지원 쓰기를 단일 저작 트랜잭션으로 묶습니다. |
| `turboism.transaction.read_batch` | 단일 UI 스레드 스냅샷에서 최대 32개의 대상 읽기 전용 도구를 원자적으로 실행하며, 후방 `$ref` 해석과 일관된 상태 검증을 수행합니다. |
| `turboism.draft.create` | 모델을 변경하지 않고 현재 문서/모델/히스토리 리비전에 고정된 세션 소유 스테이징 드래프트를 엽니다. |
| `turboism.draft.stage` | 열린 드래프트에 트랜잭션 적격 단계를 검증·스테이징하고 단조 증가 `draftSequence`를 증가시킵니다. |
| `turboism.draft.preview` | 스테이징된 드래프트의 비파괴 후보 diff와 만료(staleness) 상태를 계산합니다. |
| `turboism.draft.publish` | 고정된 상태를 재검증하고 모든 스테이징 단계를 단일 Undo 저작 트랜잭션으로 원자적 게시합니다(만료 시 `STALE_STATE` 거부). |
| `turboism.draft.cancel` | 열린 드래프트를 폐기하고 Cubism Undo 히스토리를 건드리지 않고 세션 로컬 상태를 해제합니다. |
| `turboism.authoring.meshes.read` | 페이징된 불변 ArtMesh 원본 지오메트리, GUID 축/셀/폼 및 모프 식별자를 읽습니다. |
| `turboism.authoring.warps.read` | 저장된 Warp 그리드, 전체 GUID 축/셀/폼 및 제어점을 읽습니다. |
| `turboism.authoring.rotations.read` | 회전 기준 각도와 저장된 각 폼 및 전체 GUID 축/셀을 읽습니다. |
| `turboism.render.state` | 렌더러를 호출하지 않고 활성 문서/히스토리/포즈 바인딩과 렌더 예산을 읽습니다. |
| `turboism.render.capture` | 상태에 바인딩된 네이티브 모델 PNG를 타입화된 MCP 이미지 콘텐츠로 캡처합니다. |
| `turboism.render.pose_grid` | 라이브 파라미터를 변경하거나 Undo 항목을 추가하지 않고 분리된 불변 스냅샷에서 최대 9개 명시적 포즈를 렌더링합니다. |
| `turboism.render.interpolation` | 레이블이 지정된 PNG 시트, 개별 PNG 또는 GIF 미리보기로 키 구간, 파라미터 행렬 및 경로를 검사합니다. |
| `turboism.authoring.masks.read` | 원본 GUID가 포함된 유계 ArtMesh 또는 Cubism 5.3 Part(`kind: "art_mesh" \| "part"`) 클리핑 마스크 의존성 스냅샷을 읽습니다. |
| `turboism.authoring.masks.write` | 단일 SDK 트랜잭션에서 ArtMesh 또는 Cubism 5.3 Part 클리핑 마스크 목록과 `replacements[].inverted`를 조건부 교체합니다. |
| `turboism.authoring.mirror.warp` | 저장된 모델 상태를 변경하지 않고 명시적 축을 기준으로 Warp 디포머 지오메트리를 미러링합니다. |
| `turboism.authoring.mirror.inspect` | 활성 모델 객체의 대칭 미러 페어링 및 대응 진단을 검사합니다. |
| `turboism.authoring.mirror.apply` | 검증된 대칭 미러 업데이트를 Warp 디포머와 페어 객체에 적용합니다. |
| `turboism.authoring.mirror.art_mesh.read` | ArtMesh 미러 대응 후보 및 대칭 메타데이터를 읽습니다. |
| `turboism.authoring.mirror.art_mesh.control` | 페어 정점 전반에 유계 ArtMesh 미러 대칭 제어를 적용합니다. |
| `turboism.authoring.deform_paths.inspect` | ArtMesh 또는 Warp 디포머의 네이티브 변형 경로(Deform Path) 곡선과 제어점을 검사합니다. |
| `turboism.authoring.deform_paths.apply` | 저작 트랜잭션 내에서 ArtMesh 또는 Warp 디포머의 네이티브 변형 경로를 생성, 수정, 변형 또는 삭제합니다(`transactionEligible: true`). |
| `turboism.authoring.properties.read` | 원본 가시성, 잠금, 컬링, 색상, Cubism 5.3 `alphaComposition` 및 Part 합성 속성, 네이티브 `labelColor`, 선택적 `labelTextColor`를 읽습니다. |
| `turboism.authoring.properties.write` | 최대 64개 객체의 원본 속성, 네이티브 `labelColor` 및 선택적 `labelTextColor`를 일괄 갱신합니다. |
| `turboism.files.request_grant` | 사용자가 선택한 세션 파일 권한을 비동기 요청합니다(다중 파일 임베디드 내보내기용 `bundleScoped: true` 지원). |
| `turboism.files.grant_status` | 네이티브 파일 선택기를 기다리지 않고 승인 상태를 폴링합니다. |
| `turboism.files.revoke_grant` | 권한을 철회하고 뒤늦게 도착한 네이티브 승인을 폐기합니다. |
| `turboism.documents.open` | 일회성 READ 권한으로 `.cmo3`, `.can3` 또는 `.psd` 파일을 엽니다. |
| `turboism.documents.import_psd` | 승인된 PSD를 새 모델링 문서로 가져옵니다(선택적 `blendModePolicy`: 기본값 `FOLLOW_TARGET_VERSION` 또는 Cubism `5.3.01+`용 `FORCE_5_2_EARLIER`, 선택적 `previewReductionRatio`: `1`, `2`, `4`, `8`). |
| `turboism.documents.reimport_psd` | Undo 보호 하에 승인된 PSD를 활성 모델링 문서로 다시 가져옵니다(`REPLACE_RAW_IMAGES` 또는 `ADD_AS_NEW_LAYERED_IMAGE`; 선택적 `blendModePolicy`: `FOLLOW_TARGET_VERSION`, 또는 Cubism `5.3.01+`의 `ADD_AS_NEW_LAYERED_IMAGE`용 `FORCE_5_2_EARLIER`). |
| `turboism.documents.save` | CAS 검증을 거쳐 예상 활성 모델을 제자리에 저장합니다. |
| `turboism.documents.save_as` | 사용자 승인 대상에 예상 활성 모델을 저장합니다(`REJECT_EXISTING` 또는 `REPLACE_EXISTING`). |
| `turboism.documents.csv_import_model_ids` | 승인된 READ 권한으로 CSV에서 모델 객체 ID를 가져옵니다. |
| `turboism.documents.csv_import_parameters` | 승인된 READ 권한으로 CSV에서 파라미터 정의를 가져옵니다. |
| `turboism.documents.csv_export_model_ids` | 승인된 WRITE 권한으로 모델 객체 ID를 CSV로 내보냅니다. |
| `turboism.documents.csv_export_parameters` | 승인된 WRITE 권한으로 파라미터 정의를 CSV로 내보냅니다. |
| `turboism.documents.import_scene_from_animation` | 승인된 `READ` 권한으로 `.can3` 애니메이션 파일에서 씬을 가져옵니다(선택적 `sceneNames`, `sceneGuids`, `tagSuffix`, `openImportedScenes` 지원, 단일 애니메이션 문서 Undo 그룹으로 묶임). |
| `turboism.documents.export_as_template` | 승인된 WRITE 권한으로 활성 모델을 `.cmo3` 템플릿으로 내보냅니다. |
| `turboism.documents.export_embedded_model` | 번들 범위 WRITE 권한과 타입화 내보내기 옵션으로 임베디드 MOC3 모델 아티팩트를 내보냅니다. |
| `turboism.documents.export_motion` | 승인된 WRITE 권한과 타입화 옵션으로 `.motion3.json` 모션 파일을 내보냅니다. |
| `turboism.documents.import_motion` | 승인된 READ 권한과 타입화 옵션으로 `.motion3.json` 또는 레거시 `.mtn` 모션 파일을 Live2D 모델 트랙으로 가져옵니다. |
| `turboism.documents.export_physics_settings` | 승인된 WRITE 권한으로 `.physics3.json` 설정을 내보냅니다(선택적 `ignorePhysicsFps` 지원). |
| `turboism.documents.export_model_as_png` | 승인된 WRITE 권한으로 현재 모델을 PNG 이미지로 내보냅니다(`widthPixels`, `heightPixels`, 선택적 `backgroundColor`). |
| `turboism.documents.export_model_as_psd` | 승인된 WRITE 권한으로 현재 모델을 레이어 PSD 이미지로 내보냅니다(`widthPixels`, `heightPixels`, 선택적 `backgroundColor`). |
| `turboism.documents.apply_modeling_template` | 승인된 READ 권한으로 `.cmo3` 모델링 템플릿을 적용합니다. |
| `turboism.documents.replace_model` | 승인된 READ 권한으로 애니메이션 트랙의 모델 참조를 교체합니다. |
| `turboism.documents.replace_model_resource` | 승인된 READ 권한으로 모델 리소스를 교체합니다. |
| `turboism.documents.inspect_part_package` | 활성 모델을 변경하지 않고 승인된 READ 권한으로 `.cmp3` Cubism 파츠 패키지 헤더와 메타데이터를 검사합니다. |
| `turboism.documents.export_part_package` | 승인된 WRITE 권한으로 선택한 모델 파트를 재사용 가능한 `.cmp3` 파츠 패키지로 내보냅니다. |
| `turboism.documents.import_part_package` | 승인된 READ 권한으로 `.cmp3` Cubism 파츠 패키지를 활성 모델링 문서로 가져옵니다. |
| `turboism.documents.file_result` | UI 대기 없이 유지된 네이티브 파일 명령 결과를 읽습니다. |
| `turboism.capabilities.read` | 작업 효과, 버전 지원, 트랜잭션 적격성 및 SDK 커버리지를 읽습니다. |
| `turboism.editor_commands.execute` | 검색 가능한 직접 및 검증된 타입화 비파일 Editor 명령을 실행합니다(`turboism://host/editor-commands`에 동적 나열). |
| `turboism.physics.presets` | 물리 프리셋을 나열, 편집, 적용, 초기화하고 프리셋 XML을 가져오거나 내보냅니다. |
| `turboism.physics.simulate` | 물리 스윕을 시뮬레이션하고 60Hz 과도/릴리스 응답 감사(`audit_transient`, `audit_release_response`), 출력 스케일 보정 및 `.physics3.json` 교환을 수행합니다. |
| `turboism.physics.window` | 물리 시뮬레이터 창, 커서 추적, 재생 목록 및 씬 그룹을 제어합니다. |
| `turboism.animation.read` | Cubism 5.0.00–5.3.05 전반에서 활성 `.can3` 애니메이션 씬, 트랙, 속성, 키프레임, 마커 및 사용자 데이터 이벤트를 읽습니다. |
| `turboism.animation.scene.write` | `addTrack`, `addChildTrack`, `setTrackUserDataEvent`, `removeTrackUserDataEvent` 등 애니메이션 씬과 트랙을 변경합니다. |
| `turboism.animation.keyframe.write` | 애니메이션 키프레임, 곡선 타입, 베지어 핸들 및 `setAttributeProperties`(`active`/`editable`)를 편집합니다. |
| `turboism.animation.playback` | Cubism 5.0.00–5.3.05에서 애니메이션 타임라인 재생 헤드, 재생 상태 및 미리보기 범위를 제어합니다. |
| `turboism.animation.bake` | 네이티브 애니메이션 베이크 워크플로우를 실행합니다: `mode: "evaluated"`(기본값, 5.2.00–5.3.05) 또는 `mode: "physics"`(5.0.00–5.3.05, 2루프 안정화 패스, `OPTIMAL_CURVE`/`EVERY_FRAME` 피팅, `ParamBreath` 제외, 선택적 `_COPY` 백업, 단일 네이티브 Undo). |
| `turboism.animation.form.read` | Live2D 모델 애니메이션 트랙의 폼 애니메이션 객체 트랙과 키프레임(`GLOBAL`/`LOCAL` 범위)을 읽습니다. |
| `turboism.animation.form.write` | 네이티브 Undo와 함께 Live2D 모델 애니메이션 트랙의 폼 애니메이션 키프레임을 생성, 갱신 또는 제거합니다. |
| `turboism.animation.frame.evaluate` | 불변 스냅샷에서 애니메이션 타임라인 프레임을 오프라인 평가(파라미터, 파츠 불투명도, 선택적 폼 애니메이션, 비파괴 `onlyTrackGuids` / `excludeTrackGuids` 트랙 필터링, 중첩 씬 트랙)하고 선택적으로 소프트웨어 PNG 렌더링을 수행합니다. 실시간 재생 헤드, `soloSwitch`, 파라미터, Undo 기록을 변경하지 않습니다(Cubism 5.0.00–5.3.05). |
| `turboism.animation.frame.trace` | 불변 스냅샷에서 지정 프레임의 정렬된 채널 쓰기와 덮어쓰기 사유(`applied`, `overridden`, `muted`, `hidden`, `filtered_out`, `zero_weight`, `inactive_attribute`, `out_of_range`, `unsupported_dynamic_effect`)를 부작용 없이 오프라인 추적합니다(Cubism 5.0.00–5.3.05). |
| `turboism.effect_parameter_groups.read` | Cubism 5.0.00–5.3.05에서 눈 깜빡임 및 립싱크 효과 파라미터 그룹을 읽습니다. |
| `turboism.effect_parameter_groups.apply` | CAS 검증과 네이티브 Undo로 눈 깜빡임 및 립싱크 효과 파라미터 그룹을 교체합니다. |
| `turboism.motion_sync.read` | Cubism 5.0.00–5.3.05에서 활성 모델의 MotionSync 설정을 읽습니다. |
| `turboism.motion_sync.apply` | MotionSync 설정을 교체하거나 승인된 오디오 권한으로 비대화형 WAV MotionSync 베이크를 실행합니다. |
| `turboism.rotate_3d.read` | Cubism 5.1.00–5.3.05에서 네이티브 3D 회전 표현(`CRotate3DExtension`) 바인딩과 새 CAS 상태 토큰을 읽습니다. |
| `turboism.rotate_3d.apply` | `expectedState` CAS 검증과 독립 실행형 네이티브 Undo로 디포머, ArtMesh 또는 ArtPath에 3D 회전 바인딩을 적용하거나 제거합니다(`5.1.00–5.3.05`). |
| `turboism.parameter_controller.read` | 활성 모델 트랙의 Cubism 5.2.00–5.3.05 애니메이션 파라미터 컨트롤러를 읽고 선택적으로 `.paramctrl3.json`을 내보내며, `previewCacheFrame` 또는 `previewCacheRange`로 비파괴 `PreviewSceneCache` 미리보기 캐시 상태를 조회합니다. |
| `turboism.parameter_controller.apply` | `expectedState` CAS 검증과 독립 실행형 네이티브 Undo로 파라미터 컨트롤러를 생성·수정·제거하거나 `.paramctrl3.json`을 가져오고, 영구 헤드리스 베이크 `bake`(`headControllerGuids` 필터링 지원, `preview_bake`는 영구 베이크의 사용 중단된 호환 별칭) 및 비파괴 `PreviewSceneCache` 미리보기 캐시 관리(`refresh_preview_cache`, `clear_preview_cache`)를 수행합니다(`5.2.00–5.3.05`). |
| `turboism.auto_face.status` | Cubism 5.0.00–5.3.05에서 네트워크 다운로드 없이 로컬 자동 얼굴 모션 ONNX 모델 준비 상태를 확인하고 7영역 모션 슬라이더 상태(`motionSliders`)와 새 CAS 상태 토큰을 반환합니다. |
| `turboism.auto_face.apply` | 로컬 ONNX 모델을 검증한 뒤 독립 실행형 네이티브 Undo 내에서 얼굴 디포머 생성(파츠별 메시 분할 재정의 `divisionOverrides` 지원), XY/4코너 얼굴 모션 키폼 생성 또는 7영역 모션 슬라이더 조정(`adjust_motion_sliders`)을 헤드리스로 수행합니다(`5.0.00–5.3.05`). |
| `turboism.export.animation.plan` | Cubism 5.0.00–5.3.05 전반에서 `RuntimeAnimationExporter` 동등성을 갖춘 유계 `.motion3.json` 및 `.userdata3.json` 내보내기를 계획합니다. |
| `turboism.export.animation.execute` | 계획된 애니메이션 내보내기를 승인된 WRITE 권한으로 실행합니다. |
| `turboism.export.animation.result` | 호스트 읽기 없이 유지된 애니메이션 내보내기 결과와 아티팩트 해시를 읽습니다. |
| `turboism.export.animation.cancel` | 파일 쓰기 진입 전에 협조적 취소를 요청합니다. |
| `turboism.export.media.plan` | 파일을 기록하지 않고 승인된 씬 미디어 내보내기(`VIDEO`, `ANIMATED_GIF` 또는 `PNG_SEQUENCE`)를 계획합니다. |
| `turboism.export.media.execute` | 계획된 씬 미디어 내보내기를 비동기로 실행합니다(`PNG_SEQUENCE`에는 `bundleScoped: true` WRITE 권한 필요; `VIDEO`는 `ffmpeg`를 통해 오프-EDT 인코딩 및 활성 오디오 트랙 믹싱 지원). |
| `turboism.export.media.result` | 호스트 읽기 없이 유지된 씬 미디어 내보내기 결과를 읽습니다. |
| `turboism.export.media.cancel` | 쓰기 진입 전에 씬 미디어 내보내기의 협조적 취소를 요청합니다. |
| `turboism.export.collected.plan` | 파일을 기록하지 않고 수집 런타임 내보내기 번들(`.moc3`, 텍스처, 모션, 표정, 포즈, 물리, `model3.json`)을 계획합니다. |
| `turboism.export.collected.execute` | 계획된 수집 런타임 내보내기 번들을 승인된 번들 범위 WRITE 권한으로 비동기 실행합니다. |
| `turboism.export.collected.result` | 호스트 읽기 없이 유지된 수집 런타임 내보내기 결과와 아티팩트 해시를 읽습니다. |
| `turboism.export.collected.cancel` | 파일 쓰기 진입 전에 수집 런타임 내보내기의 협조적 취소를 요청합니다. |
| `turboism.export.preflight` | 부작용 없이 `moc3`, 텍스처, `motion3`, `exp3`, `pose3`, `userdata3`, `fade`, `cdi3`, `model3`, `physics3` 다단계 내보내기 사전 점검을 실행합니다. |
| `turboism.templates.list` | 호스트 라이브러리의 로컬 및 공식 Cubism 모델 템플릿 목록을 조회합니다(Cubism `5.1.00+`). |
| `turboism.templates.create` | 활성 모델링 문서를 대화 상자 없이 로컬 Cubism 모델 템플릿으로 저장합니다(Cubism `5.1.00+`). |
| `turboism.templates.import` | 사용자가 승인한 `.cmo3` 파일 권한을 로컬 모델 템플릿 라이브러리로 가져옵니다(Cubism `5.1.00+`). |
| `turboism.templates.delete` | `templateId`로 로컬 사용자 모델 템플릿을 삭제합니다(공식 템플릿은 읽기 전용, Cubism `5.1.00+`). |
| `turboism.templates.preview` | 템플릿의 ArtMesh, 디포머, 파라미터를 검사하고 모델을 변경하지 않고 자동 매핑을 미리 봅니다(Cubism `5.1.00+`). |
| `turboism.templates.apply` | 단일 네이티브 Undo 그룹으로 Cubism 모델 템플릿을 활성 모델링 문서에 적용합니다(Cubism `5.1.00+`). |
| `turboism.external_app.read` | Cubism `5.1.00+` 외부 애플리케이션 WebSocket 서버 상태, 활성 세션 및 승인된 클라이언트 항목을 조회합니다(토큰 마스킹됨). |
| `turboism.external_app.write` | Cubism `5.1.00+` 외부 애플리케이션 WebSocket 서버를 시작·중지·재시작하고 클라이언트 승인 항목을 관리합니다. |
| `turboism.modeling.solo.read` | 활성 Cubism 모델링 뷰의 솔로 상태, 대상 오브젝트 ID, 마스크 색상, 임시 잠금 요약 및 Cubism `5.3.00+` 표시 제어 플래그(`applyOpacity`, `applyColor`)를 조회합니다. |
| `turboism.modeling.solo.write` | 모델 파일이나 실행 취소 기록을 변경하지 않고 Swing EDT에서 활성 Cubism 모델링 뷰의 솔로 상태, 대상 오브젝트 ID, 마스크 색상 및 Cubism `5.3.00+` 표시 제어 플래그를 업데이트합니다. |
| `turboism.plugins.list` | 설치된 플러그인의 런타임 상태, 활성 세대, `hotReloadSafe` 플래그 및 경로가 가려진 진단을 조회합니다. |
| `turboism.plugins.details` | 지정한 `pluginId`의 상세 메타데이터, 권한, 기능, 의존성 및 경로가 가려진 진단을 조회합니다. |
| `turboism.plugins.dev_contract` | 기계 판독 가능한 호스트 플러그인 개발 계약(SDK/호스트 버전, 권한 ID, 서비스 유형, 핫 리로드 전제 조건)을 반환합니다. |
| `turboism.plugins.inspect_package` | `turboism.files.request_grant`의 `READ` `grantId`를 사용해 JAR/ZIP 패키지를 무실행·비압축해제 오프라인 사전 검사합니다. |
| `turboism.plugins.hot_reload` | 사용자 승인 `.jar`/`.zip` 패키지에 대해 제어된 핫 리로드를 수행합니다(`EXTERNAL_SIDE_EFFECT`, Bearer 필수·읽기 전용 모드 차단, 코어/자기 자신/비안전 플러그인 거부). |
| `turboism.plugins.set_enabled` | 코어 및 자기 자신을 제외한 플러그인의 활성화 상태를 런타임에서 전환합니다(`EXTERNAL_SIDE_EFFECT`, Bearer 필수·읽기 전용 모드 차단). |
| `turboism.ow.hit_areas` | OWViewer에서 네이티브 HitArea 항목을 조회·검사·생성·이름 변경·재바인딩·삭제합니다. |
| `turboism.ow.motions` | OWViewer에서 `.motion3.json` 모션과 UserData 이벤트를 조회·가져오기(파일 권한)·그룹화·설정·미리보기합니다. |
| `turboism.ow.user_data` | OWViewer에서 `.userdata3.json` 항목을 조회하거나 권한을 통해 가져오기/언로드합니다. |
| `turboism.ow.model_settings` | OWViewer에서 모델·파트·텍스처 설정을 읽고 업데이트하며 실시간 물리 스텝을 평가합니다. |
| `turboism.ow.preview` | OWViewer 카메라 배율, 프레이밍, 중앙 정렬, 배경색, 반투명 모드 및 목표 FPS를 제어합니다. |
| `turboism.ow.project` | `OWData_Project` 상태를 조회·갱신하고 헤드리스 저장 또는 권한 기반 다른 이름으로 저장을 실행합니다. |
| `turboism.ow.diagnostics` | OWViewer에서 모델 통계 및 Cubism `5.3.00+` 렌더 순서 스냅샷을 조회합니다. |
| `turboism.expression_pose.expressions` | 활성 Cubism Original Workflow 프로젝트에서 네이티브 `.exp3.json` 표정을 조회, 읽기, 생성, 가져오기, 업데이트, 저장, 권한 기반 저장 및 삭제합니다. |
| `turboism.expression_pose.pose` | 활성 Cubism Original Workflow 프로젝트에서 네이티브 `.pose3.json` 구성을 읽기, 생성, 가져오기, 업데이트, 저장, 권한 기반 저장 및 삭제합니다. |
| `turboism.expression_pose.window` | OWViewer를 조회·열기·닫기하고 승인된 파일 권한으로 `.model3.json` 프로젝트를 열거나 저장하며 라이브 표정/포즈 미리보기를 실행합니다. |
| `turboism.animation.keyframe.batch_write` | 단일 네이티브 Undo 단계에서 애니메이션 키프레임, 커브 및 속성을 일괄 기록합니다. |
| `turboism.animation.selection.retime` | 단일 네이티브 Undo 단계에서 다중 트랙 선택 키프레임, 씬 마커 및 사용자 데이터 이벤트를 `EARLIEST`/`LATEST` 기준으로 리타임합니다(`dryRun` 미리보기 지원). |
| `turboism.animation.keyframe.paste` | 단일 네이티브 Undo 단계에서 입력 베지어 세그먼트 또는 이징 프리셋이 포함된 키프레임을 오프셋 붙여넣기하고 누락된 파라미터 속성을 자동 생성/활성화합니다(`dryRun` 미리보기 지원). |
| `turboism.animation.loop.phase_offset` | 단일 네이티브 Undo 단계에서 `[loopStartFrame, loopEndFrame]` 범위의 순환 루프 커브를 해석적 de Casteljau 베지어 분할로 위상 오프셋하고 다중 속성 캐스케이드 오프셋을 적용합니다(`dryRun` 미리보기 지원). |
| `turboism.animation.effects.read` | `.can3` 씬에서 활성 애니메이션 트랙 효과(눈 깜빡임, 립싱크, MotionSync 재생 바인딩)를 읽습니다. |
| `turboism.animation.effects.write` | 네이티브 Undo와 함께 `.can3` 씬의 애니메이션 트랙 효과 설정을 업데이트합니다. |
| `turboism.animation.bookmark.read` | 활성 `.can3` 애니메이션 씬의 타임라인 북마크와 마커를 읽습니다. |
| `turboism.animation.bookmark.write` | 네이티브 Undo와 함께 활성 `.can3` 애니메이션 씬의 타임라인 북마크를 생성, 수정 또는 삭제합니다. |
| `turboism.animation.template.read` | 활성 `.can3` 씬에서 사용 가능한 애니메이션 템플릿과 트랙 매핑 메타데이터를 읽습니다. |
| `turboism.animation.template.apply` | 네이티브 Undo와 함께 활성 `.can3` 씬에 애니메이션 템플릿을 적용합니다. |
| `turboism.animation.resource.read` | 활성 `.can3` 문서의 애니메이션 리소스 트리 항목(모델, 오디오, 이미지, 참조)을 읽습니다. |
| `turboism.animation.resource.write` | 네이티브 Undo와 함께 활성 `.can3` 문서의 애니메이션 리소스 항목을 수정하거나 정리합니다. |
| `turboism.physics.read` | 활성 Cubism 물리 설정, 진자 정점, 입력 및 출력 스케일을 읽습니다. |
| `turboism.physics.apply` | 단일 네이티브 쓰기로 Cubism 물리 그룹을 관리합니다(`upsert`, `replace`, `delete`, `duplicate`, `reorder`, `set_enabled`, `separate_groups`, `clean_invalid`, `reset_fps`, `reset_parameters`). |
| `turboism.motion_sync.presets` | 네이티브 Cubism MotionSync 프리셋을 조회, 읽기, 적용 및 관리합니다. |
| `turboism.motion_sync.io` | 사용자 승인 파일 권한을 통해 `.motionsync3.json` 구성을 가져오거나 내보냅니다. |
| `turboism.motion_sync.ow_preview` | OWViewer에서 실시간 MotionSync 미리보기 재생과 진단을 제어합니다. |
| `turboism.motion_sync.analyze_headless` | 네이티브 CRI MotionSync 엔진 정보를 조회하고, OWViewer를 열지 않고 WAV 권한 또는 모노 PCM 샘플로부터 EDT 외부에서 무상태 헤드리스 오디오 분석을 실행합니다. |
| `turboism.auto_yure.read` | 네이티브 Cubism 자동 흔들림(`AutoYure`) 바인딩 및 변형 구성을 읽습니다(Cubism `5.1.00+`). |
| `turboism.auto_yure.apply` | `expectedState` CAS 검증과 독립 실행형 네이티브 Undo로 네이티브 Cubism 자동 흔들림(`AutoYure`) 바인딩을 적용하거나 제거합니다(Cubism `5.1.00+`). |
| `turboism.deformer.auto_create` | 선택한 객체 또는 지정된 자식 객체 크기에 맞춰 Warp 또는 Rotation 디포머를 단일 네이티브 Undo 단계로 생성합니다. |
| `turboism.deformer.smart_expand` | 네이티브 Undo와 함께 자식 ArtMesh와 디포머를 감싸도록 Warp 디포머 경계를 확장합니다. |
| `turboism.deformer.reshape` | 네이티브 Undo와 함께 자식 변형을 보존하면서 Warp 디포머의 베지어/변환 분할 그리드를 재구성합니다. |
| `turboism.deformer.original_shape` | 네이티브 Undo와 함께 디포머의 원래 변형 전 형태로 초기화하거나 복원합니다. |
| `turboism.deformer.add_rotation_parameter` | 네이티브 Undo와 함께 Rotation 디포머에 회전 파라미터를 생성하고 바인딩합니다. |
| `turboism.rig.rotation_chain.solve_preview` | 2D Rotation 디포머 체인의 IK(1본/2본) 또는 부모 우선 FK 포즈를 Undo 오염 없는 드라이런으로 평가하고 계산된 각도, 캔버스 위치, 잔차를 반환합니다. |
| `turboism.rig.rotation_chain.apply_pose` | 2D Rotation 디포머 체인의 IK/FK 포즈를 단일 네이티브 Undo 그룹(또는 진행 중인 트랜잭션/드래프트 참여)으로 원자적으로 적용하며 선택적 CAS 스냅샷 검증을 지원합니다. |
| `turboism.deformer.validate_containment` | 자식 ArtMesh와 디포머가 부모 Warp 디포머 경계 내부에 있는지 검사합니다. |
| `turboism.deformer.delete_and_reflect` | 단일 네이티브 Undo 단계에서 현재 변형을 자식 객체에 반영하면서 디포머를 삭제합니다. |
| `turboism.draft.reset_from_baseline` | Cubism 상태나 Undo 히스토리를 변경하지 않고 열린 세션 소유 드래프트의 스테이징 단계를 고정된 `baseState` 기준으로 초기화하거나 원자적으로 교체합니다. |
| `turboism.authoring.aliases.read` | 저작 스냅샷에서 저장된 ArtMesh/디포머 별칭(Alias) 항목을 읽습니다. |
| `turboism.authoring.art_paths.read` | 저작 스냅샷에서 저장된 ArtPath 지오메트리와 키폼을 읽습니다. |
| `turboism.authoring.glues.read` | 저작 스냅샷에서 저장된 Glue 항목과 정점 바인딩을 읽습니다. |
| `turboism.authoring.parts.read` | 저작 스냅샷에서 저장된 Part 계층 구조와 속성을 읽습니다. |
| `turboism.authoring.spatial_summary.read` | 선택적 `partIds` 및 `nameContains` 필터링으로 유계 활성 모델 공간 경계와 객체 수를 반환합니다. |
| `turboism.authoring.blend_shapes.read` | 저작 스냅샷에서 블렌드 셰이프 파라미터 정의, 가중치 및 저장된 폼을 읽습니다. |
| `turboism.authoring.blend_shapes.apply` | 네이티브 Undo로 타입화된 블렌드 셰이프 파라미터 가중치 및 폼 업데이트를 적용합니다. |
| `turboism.authoring.head3d.load` | 일회성 READ 권한으로 사용자 승인 `.glb` 또는 `.obj` 3D 머리 참조 메시를 현재 MCP 세션에 불러옵니다. |
| `turboism.authoring.intent.compile` | 모델이나 Undo 히스토리를 변경하지 않고 선택적 `expectedState` 검증과 함께 선언적 `axis` 또는 `physics` 저작 의도를 스키마 검증된 트랜잭션 `steps`로 컴파일합니다. |
| `turboism.authoring.intent.apply` | `expectedState` CAS 검증 및 `geometrySafety`(`enforce` 또는 `warn_only`) 게이트와 함께 선언적 `axis` 또는 `physics` 저작 의도를 단일 명명 Undo 트랜잭션에서 컴파일하고 원자적으로 적용합니다. |
| `turboism.authoring.keyforms.manage` | 네이티브 Undo와 함께 ArtMesh, Warp 디포머, Rotation 디포머의 일반 키폼 항목을 추가, 제거, 복사, 반전 또는 정규화합니다. |
| `turboism.authoring.masks.import_psd` | 승인된 PSD의 클리핑 마스크 관계를 미리 보거나(`dryRun: true`) 네이티브 Undo와 함께 활성 모델로 가져옵니다. |
| `turboism.authoring.meshes.inspect_texture` | ArtMesh의 크롭된 PNG 텍스처(선택적 와이어프레임 오버레이), 좌표 아핀 변환 및 알파 윤곽선을 반환합니다. |
| `turboism.authoring.meshes.inspect_silhouette` | 선언적 메싱을 위해 하나 이상의 ArtMesh 실루엣과 고유 지오메트리를 검사합니다. |
| `turboism.authoring.meshes.apply_declarative` | 단일 네이티브 Undo 단계에서 단일 메시, 선택 영역, 배치 또는 모든 메시에 선언적 시맨틱 ArtMesh 토폴로지를 적용합니다. |
| `turboism.authoring.meshes.replace_geometry` | 단일 네이티브 Undo 단계에서 기존 ArtMesh의 정점 위치, UV 및 삼각형 토폴로지를 교체합니다. |
| `turboism.authoring.meshes.auto_mesh` | Cubism 네이티브 텍스처 윤곽 Auto-Mesh 생성기 또는 등록된 AutoMesh 알고리즘을 일괄 실행합니다. |
| `turboism.authoring.meshes.resize_with_scale` | 단일 네이티브 Undo 단계에서 기준점을 중심으로 ArtMesh 원본 지오메트리와 모든 저장 키폼의 크기를 조정합니다. |
| `turboism.authoring.meshes.shift_draw_orders` | 명시적 메시, 파트 또는 모든 ArtMesh의 그리기 순서를 일괄 이동합니다(상대 증분 또는 절대값, `[0, 1000]` 범위 제한). |
| `turboism.authoring.meshes.topology_op` | UI 선택 없이 대상 지정 ArtMesh 토폴로지 작업(`fit_contour`, `auto_connect`, `reset`)을 실행합니다. |
| `turboism.authoring.meshes.get_extensions` | ArtMesh 확장(스무딩 세분화 설정, 메시 토폴로지 잠금 상태 및 저장된 Auto-Mesh 옵션)을 읽습니다. |
| `turboism.authoring.meshes.set_smoothing` | 단일 네이티브 Undo 단계에서 ArtMesh의 `CSubdivisionExtension` 스무딩 설정(`enabled`, `divisions`, `useEdgeRefine`)을 업데이트합니다. |
| `turboism.authoring.meshes.set_mesh_lock` | 단일 네이티브 Undo 단계에서 객체 잠금과 독립적으로 `CEditableMeshExtension` 메시 토폴로지 잠금 상태를 업데이트합니다. |
| `turboism.authoring.meshes.set_auto_mesh_options` | 단일 네이티브 Undo 단계에서 `updateMesh`를 호출하지 않고 ArtMesh에 `MeshGenerateSetting` Auto-Mesh 옵션을 저장합니다. |
| `turboism.authoring.meshes.list_auto_mesh_presets` | 기본 제공 및 사용자 저장 네이티브 Cubism `MeshGeneratePreset` 항목을 나열합니다. |
| `turboism.authoring.meshes.apply_auto_mesh_preset` | 단일 네이티브 Undo 단계에서 명명된 네이티브 `MeshGeneratePreset`을 ArtMesh의 저장된 `MeshGenerateSetting`에 적용합니다. |
| `turboism.authoring.meshes.algorithms_inspect` | `AutoMeshAlgorithmRegistry`에 등록된 AutoMesh 알고리즘과 파라미터, 프리셋, 현재 선택 상태를 조회합니다. |
| `turboism.authoring.meshes.algorithms_configure` | 세션 내에서 등록된 AutoMesh 알고리즘 선택, 프리셋 선택 또는 알고리즘 파라미터 값을 업데이트합니다. |
| `turboism.authoring.meshes.edit_snapshot` | 명시적 `artMeshId`의 정점·엣지 토폴로지 또는 페이지 분할된 `vertices`/`triangles`/`outline` 섹션과 낙관적 동시성 `state` 토큰을 읽거나, `artMeshId` 생략 시 활성 `MeshEditService` 세션을 읽습니다. |
| `turboism.authoring.meshes.edit_points_edges` | 네이티브 Undo와 함께 ArtMesh 또는 활성 메시 편집 세션에 `add_points`, `move_points`, `delete_points`, `add_edges`, `delete_edges`를 적용합니다. |
| `turboism.authoring.meshes.topology_edit` | 단일 네이티브 Undo 트랜잭션에서 ArtMesh에 리그 보존 로컬 메시 토폴로지 편집(`knife`, `subdivide`, `merge`, `connect`, `delete_with_fill`, `local_retriangulate`)을 적용하며, 낙관적 `expectedState`, `dryRun` 미리보기, 기본/일반/모프 키폼 전체 볼록성 검증 및 Glue 바인딩 마이그레이션을 지원합니다. |
| `turboism.authoring.skinning.inspect` | 스키닝 워크플로우를 위해 ArtMesh 식별자, 부모 우선 연결 회전 체인 후보 및 기존 Glue 식별자를 나열합니다. |
| `turboism.authoring.skinning.apply` | 네이티브 Undo와 함께 연결된 Rotation 디포머 체인을 따라 단일 ArtMesh에 네이티브 스키닝을 적용합니다. |
| `turboism.authoring.skinning.apply_from_deform_path` | 네이티브 Undo와 함께 ArtMesh 변형 경로에서 Rotation 디포머 체인을 생성하고 네이티브 스키닝을 적용합니다. |
| `turboism.authoring.skinning.apply_multi` | 단일 네이티브 Undo 단계에서 연결된 Rotation 디포머 체인을 공유하는 여러 ArtMesh에 네이티브 스키닝을 적용합니다. |
| `turboism.authoring.skinning.transfer_weights.preview` | 모델 쓰기나 Undo 기록 변경 없이 ArtMesh 간 Glue 스키닝 가중치 전송(INTERPOLATE, NEAREST, TOPOLOGY)을 읽기 전용으로 미리 봅니다. |
| `turboism.authoring.skinning.transfer_weights.apply` | `expectedState` 검증 후 단일 네이티브 Undo 그룹에서 소스 ArtMesh의 Glue 스키닝 가중치를 대상 ArtMesh로 전송합니다. |
| `turboism.authoring.skinning.cleanup_weights` | ArtMesh의 낮은 가중치와 초과 Glue 영향을 정리하고 남은 가중치를 결정론적으로 정규화합니다(`dryRun` 지원). |
| `turboism.render.art_mesh` | 선택적 와이어프레임 및 UV/경계 오버레이와 함께 단일 ArtMesh의 읽기 전용 시각 검사 PNG를 렌더링합니다. |
| `turboism.render.texture_atlas` | 메시 UV 외곽선과 레이블이 포함된 텍스처 아틀라스 페이지의 읽기 전용 시각 검사 PNG를 렌더링합니다. |
| `turboism.render.deformer` | 현재 포즈에서 디포머 하위 트리와 그리드/피벗 오버레이의 읽기 전용 시각 검사 PNG를 렌더링합니다. |
| `turboism.render.inspect` | 선택적 바운딩 박스, 피벗, 레이블이 포함된 활성 모델의 읽기 전용 진단 합성 PNG를 렌더링합니다. |
| `turboism.render.compare` | 정확한 정합 검증과 함께 세션에 보관된 두 캡처를 비교하여 RGB/알파/영역 차이 통계와 선택적 차이 하이라이트 PNG를 반환합니다. |
| `turboism.render.release_capture` | 현재 MCP 세션의 캡처 저장소에서 하나, 여러 개 또는 모든 보관 캡처를 해제합니다. |
| `turboism.render.pick` | 선택, 파라미터, Undo 기록을 변경하지 않고 명시적 캔버스 좌표점 또는 사각형 영역(선택적 분리 포즈 오버라이드 지원)에서 표시 중인 ArtMesh와 디포머를 히트 테스트합니다. |
| `turboism.validation.check` | 사전 스냅샷 토큰 없이 최대 64개 활성 모델 객체에 대해 직접 워프 야코비안 접힘 검사, ArtMesh 토폴로지/겹침 검사 및 키폼 기울기 연속성 검사를 실행합니다. |
| `turboism.validation.interval_scan` | 파라미터 경로 또는 애니메이션 타임라인을 따라 중간 포즈의 ArtMesh 뒤집힘, 퇴화, 엣지 스트레치 및 추적 정점 궤적 편차를 래스터화 없이 적응형 이분 스캔하는 읽기 전용 도구입니다. |
| `turboism.validation.vts_audit` | `.vtube.json` 기반 결정론적 60Hz VTube Studio 폐루프 얼굴 추적 감사(끄덕임 입 열림 누설, 16가지 극단 포즈 단안 흰자 누설, 시선 극성, 고속 눈 깜빡임/발화 응답, 피치/눈썹 게인 G-VTS1..G-VTS5)를 실행하는 읽기 전용 도구입니다. |
| `turboism.deform_brush.get` | 네이티브 Cubism Editor 변형 브러시 기능과 현재 설정 스냅샷(단일 또는 지원되는 모든 종류: `DEFORM`, `RESHAPE_WARP_DEFORMER`, `5.3.00+`의 `EXPANSION`, `5.3.04+`의 `MESH_EDITOR_DEFORM`, `5.3.00+` 모양·회전 포함)을 조회합니다. |
| `turboism.deform_brush.update` | 지정한 변형 브러시 설정(`size`, `hardness`, `level`, `pressureAdjustsSize`, `5.3.00+`의 `shape`/`rotationDegrees`)을 부분 업데이트하며, `kind`가 `MESH_EDITOR_DEFORM`이고 `activateTool=true`이면 메시 편집 변형 브러시 도구도 활성화합니다. |
| `turboism.temp_snapshot.get` | 네이티브 Cubism Editor 모델링 뷰의 임시 스냅샷 4개 슬롯(`0..3`)의 저장/표시/저장 대기 상태를 조회합니다(모델링 뷰 외부에서는 fail-closed). |
| `turboism.temp_snapshot.control` | 모델링 뷰 임시 스냅샷(슬롯 `0..3`)에 대해 `SAVE`, `SHOW`, `TOGGLE`, `HIDE` 동작을 실행합니다(모델링 뷰 외부에서는 fail-closed). |
| `turboism.shape.copy` | 대화 상자를 열거나 시스템 클립보드를 변경하지 않고 지정된 모델 객체 ID의 현재 보간된 셰이프를 헤드리스 세션 스냅샷으로 복사합니다. |
| `turboism.shape.blend_paste` | 복사된 셰이프 세션에서 단일 또는 다중 대상 블렌드 붙여넣기를 단일 원자적 네이티브 Undo 트랜잭션으로 적용합니다. |
| `turboism.shape.mapped_paste` | 명시적 원본-대상 매핑 기반의 다중 객체 셰이프 붙여넣기를 단일 원자적 네이티브 Undo 트랜잭션으로 적용합니다(Cubism `5.2.00+`, `5.3.00+`에서는 `CPart` 및 `CAlias` 포함). |
| `turboism.shape.constraint_paste` | 단일 원본 객체의 모프 타깃 블렌드 가중치 제약을 대상 객체들로 단일 원자적 네이티브 Undo 트랜잭션으로 복사합니다(Cubism `5.3.00+`). |
| `turboism.shape.paste_blend_settings` | Cubism `5.0.00–5.3.05` 전반에서 호스트 붙여넣기 블렌드 설정(`overwriteKeyform`, `blendWeight`)을 읽거나 업데이트하며, 리드백 검증과 실패 시 롤백을 수행합니다. |

첫 번째 쓰기 전에 전체 배치의 입력 스키마를 검증합니다. 뒤쪽 항목의 형식이 잘못된 경우 앞쪽 항목도 실행하지 않고 요청을 거부합니다. 형식이 올바른 배치라도 런타임 작업 실패로 부분 성공할 수 있으며, 완료된 결과는 보존되고 `stopOnError`가 이후 실행을 제어합니다. 개별 네이티브 하위 작업이 원자적이라고 해서 MCP 배치 전체가 하나의 트랜잭션이 되지는 않습니다.

##### 배치 도움말 및 파라미터 생성

모델에 접근하지 않고 작업 시그니처와 예시를 조회하려면 `{"operations":[{"operation":"help"}]}`만 단독 전송합니다. 모델 객체, 파라미터, 바인딩, 블렌드 셰이프, 키폼 배치 도구가 이 요청을 지원합니다.

```json
{
  "expectedState": {
    "documentId": "...",
    "modelId": "...",
    "historyGeneration": 1,
    "historyRevision": 0
  },
  "operations": [
    {"operation":"create_group","groupId":"RigHead","name":"Head","labelColor":"#697CE4"},
    {"operation":"create","groupId":"RigHead","parameterId":"ParamPendant","name":"Pendant","minimumValue":-1,"defaultValue":0,"maximumValue":1}
  ],
  "stopOnError": true
}
```

Cubism이 그룹 ID를 할당합니다. 같은 배치 내 후속 작업에서 참조할 고유 별칭을 선언하려면 `create_group`에 `tempId` 또는 `groupId`를 사용하고, 이후 별도 요청에서는 반환된 `results[0].result.groupId`를 사용하십시오.

##### 쓰기 결과 및 반전 작업 마이그레이션

확정된 파라미터 쓰기는 후속 리드백이 실패하더라도 `outcome`, `retryable: false` 및 식별자를 유지합니다. 상세 리드백 실패는 `APPLIED_WITH_READBACK_WARNING`을 반환합니다. 선택적 최종 파라미터 스냅샷이 실패하면 `parameters`가 `null`이 되고 `parameterSnapshotWarning`이 이유를 설명하며 완료된 `results`는 유지됩니다. 리드백 불가만으로 확정된 쓰기를 재시도하지 마십시오.

**프로토콜 수준 쓰기 멱등성 및 응답 재생(replay):** 비읽기 도구(`McpOperationEffect != READ`) 호출 중 HTTP 연결이 끊어지거나, stdio 브리지가 전송 중단을 보고하거나(`OUTCOME_UNKNOWN` 및 `retryWithSameId: true`), 클라이언트 읽기 타임아웃이 발생한 경우 새 JSON-RPC `id`를 생성해 변경 작업을 무작정 다시 제출하지 마십시오. 대신 동일한 MCP 세션 내에서 **정확히 원래의 JSON-RPC `tools/call` 봉투**(동일한 `MCP-Session-Id`, `id`, 도구 `name`, `arguments`)를 재전송하십시오.

- **완료된 쓰기:** 정규화된 요청 다이제스트가 일치하면(객체 키 순서와 `1`, `1.0` 같은 동등한 JSON 숫자 표현을 정규화), 서버는 호스트 쓰기를 재실행하거나 중복 Undo 항목을 추가하지 않고 정규화된 JSON-RPC `id`로 캐시된 응답 봉투(성공 또는 구조화된 비즈니스 실패 모두 포함)를 재생합니다.
- **실행 중인 쓰기:** 원래 호출이 아직 실행 중이면 중복 요청은 호스트 작업 레인에서 오프로드되어 유계 타임아웃 내에서 원래 호출이 끝날 때까지 대기하며, 대기자가 타임아웃되거나 연결이 끊어져도 기본 쓰기를 중단시키지 않고 동일한 결과를 수신합니다(여전히 실행 중이면 JSON-RPC `-32000`과 `REQUEST_IN_FLIGHT`, `retryWithSameId: true` 반환).
- **충돌 재사용:** 같은 세션에서 이전 `id`를 다른 도구나 다른 `arguments`로 재사용하면 실행 전에 JSON-RPC `-32602`(`IDEMPOTENCY_CONFLICT`)로 거부됩니다. 별개의 쓰기에는 새 고유 `id`를 생성하십시오.
- **범위 및 한계:** 읽기 전용 도구(`McpOperationEffect.READ`)와 실행 전 거부(HTTP `401`/`403`/`429`/`503`, 스키마 검증 실패, 호스트 제출 전의 엄격한 커밋 전 취소)는 캐시되지 않습니다. 호스트 제출 이후의 취소(또는 커밋 전 보장이 없는 경우)는 재시도가 모호한 쓰기를 재실행하지 못하도록 캐시된 비재시도 `OUTCOME_UNKNOWN` 영수증을 반환합니다. 과도하게 큰 쓰기 응답은 세션당 메모리를 제한하기 위해 간결한 비재생 영수증(`REPLAY_PAYLOAD_TOO_LARGE`, `replayable: false`)으로 축소됩니다. 재생 캐시는 세션 범위이며(항목 수, 바이트 예산, 유휴 TTL로 제한), `DELETE /mcp` 또는 세션 유휴 만료 시 즉시 비워지고(대기 중인 실행 대기자에게 `SESSION_CLOSED` 오류 반환), Cubism 프로세스 재시작을 넘어 유지되지 않습니다.

모호한 파라미터 바인딩 작업 `invert`는 디스패치 전에 거부됩니다. 선택한 대상의 **모든 일반 키폼 바인딩**을 명시적으로 반전하려면 다음을 사용하십시오.

```json
{
  "operations": [{
    "operation": "invert_all_bindings",
    "scope": "all_target_bindings",
    "targets": [{"type": "art_mesh", "id": "ArtMesh1"}]
  }]
}
```

이는 단일 파라미터 반전이 아니며 블렌드 셰이프 바인딩도 반전하지 않습니다. 타입화된 `turboism.model_objects.write`, `turboism.parameters.write`, `turboism.parameters.update_definition`, `turboism.parameter_bindings.write`는 제거된 레거시 `.apply` 엔드포인트를 대체하며, 네 도구 모두 `expectedState` CAS 검증을 적용하고 `transactionEligible: true`이므로 `turboism.transaction.execute`로 하나의 저작 트랜잭션에 묶을 수 있습니다.

### 텍스처 라이브러리 저작

`turboism.textures.read`를 `operation: "list"`로 호출한 뒤 반환된 **`state` 객체**를 변경 없이 `turboism.textures.write`의 `expectedState`로 전달합니다. 별도의 `stateToken` 문자열은 읽기 상관관계 ID이며 쓰기 전제 조건이나 인증 토큰이 아닙니다. 쓰기나 히스토리 이동 후에는 반드시 `state`를 다시 읽어야 합니다.

지원되는 다섯 가지 작업은 아래 호환성 블록에 기재된 검토된 Cubism 버전을 대상으로 합니다: `add_model_image_group`(`name`), `remove_model_image`(`id`), `add_texture_atlas`(`name`, `widthPixels`, `heightPixels`), `remove_texture_atlas`(`id`), `remove_raw_image`(`id`). 모든 삭제에는 `confirmDelete: true`가 필요합니다. 이름과 ID는 최대 256 유니코드 코드 포인트, 아틀라스 크기는 1–16384픽셀로 제한됩니다. 읽기는 라이브러리 컬렉션당 1024개 또는 중첩 모델 이미지 총 1024개를 초과하면 묵시적으로 잘라내지 않고 오류를 반환합니다. 이 쓰기 작업들은 네이티브 Undo와 `transactionEligible: true`(`MCP_WRITE_UNDOABLE`)를 지원합니다.

### 파라미터 보간 검사

`turboism.render.interpolation`을 파라미터 ID와 함께 호출합니다. 이 도구는 UI 스레드에서 불변 모델 스냅샷 하나를 캡처한 뒤 `software.pose_evaluator`로 오프-스레드 포즈 평가를 수행하며, 라이브 파라미터를 변경하거나 Undo 항목을 만들지 않는 읽기 전용 도구입니다(`X-Turboism-Read-Only` 클라이언트 지원).

```json
{
  "parameterId": "ParamMouthForm",
  "secondaryParameterId": "ParamMouthOpenY",
  "sampling": {"mode": "matrix", "count": 5},
  "fixedParameters": {"ParamAngleX": -30},
  "output": ["contact_sheet"]
}
```

| 샘플링 모드 | 입력 |
|---|---|
| `between_keys`(기본값) | 바인딩 키를 오름차순으로 결합합니다. `samplesPerInterval` 3–49(기본 5). |
| `uniform` | `count` 2–49. `from`/`to`를 생략하면 전체 파라미터 범위를 사용합니다. |
| `matrix` | `secondaryParameterId` 지정. 축당 2–7 샘플. 첫 축은 열, 둘째 축은 행에 대응합니다. |
| `path` | `secondaryParameterId` 지정. 두 축을 함께 이동합니다. |

스캔은 최대 49샘플, 개별 PNG 9장, 변당 1024픽셀, 총 4,194,304 원본 픽셀 및 합산 첨부 예산 3 MiB로 제한됩니다.

### 리소스

식별자 조회는 `turboism://active/document`를 읽습니다(이전 전체 스냅샷은 `?view=full`). `turboism://active/model/overview?contains=Eye&page=2&pageSize=10`처럼 필터링과 페이징을 지원하며 `clip-masks`와 `parameters` 목록에도 동일한 쿼리를 사용할 수 있습니다.

| 리소스 URI | 목적 |
|---|---|
| `turboism://active/document` | 프로젝트, 문서 및 모델 식별자, 비어 있지 않은 선택 영역 및 워크스페이스 요약. |
| `turboism://active/canvas/hints` | 활성 우측 하단 Cubism 캔버스 오버레이 경고 및 힌트. |
| `turboism://active/model/overview` | 콤팩트한 활성 모델 및 선택 개요. |
| `turboism://active/model/hierarchy` | 활성 모델 객체 계층 구조. |
| `turboism://active/model/clip-masks` | 활성 모델의 ArtMesh 클리핑 마스크 레코드. |
| `turboism://active/model/parameters` | 실제 활성 모델 파라미터 상태. |
| `turboism://active/model/statistics` | 구조, 지오메트리, 텍스처, 마스크 및 선택적 오프스크린 개수. |
| `turboism://active/model/textures` | 파일 경로나 바이트가 없는 원시 이미지, 모델 이미지 그룹, 텍스처 아틀라스 메타데이터. |
| `turboism://active/model/parameter-bindings` | 활성 모델의 집계된 파라미터 바인딩 상태. |
| `turboism://active/document/history` | 네이티브 Undo 가용성, 항목, 세대, 리비전 및 위치. |
| `turboism://environment/cubism-core` | 승인된 Cubism Core 버전 및 공개 기능 플래그. |
| `turboism://environment/workspace` | 타입화 가용성이 포함된 현재 및 사용 가능한 워크스페이스. |
| `turboism://environment/workspace/layout` | 타입화 가용성이 포함된 순서 지정 읽기 전용 도크 레이아웃 트리. |
| `turboism://environment/diagnostics` | 경로가 가려진 유계 Turboism 시작 진단 문제. |
| `turboism://environment/runtime-diagnostics` | 최근 유계·정제된 MCP 런타임 결과. |
| `turboism://host/editor-commands` | 현재 사용 가능한 지원 Editor 명령과 타입화 요청 스키마. |
| `turboism://external-app/status` | Cubism 5.1.00+ 외부 애플리케이션 WebSocket 서버 실시간 상태, 활성 세션 및 승인된 클라이언트 요약(토큰 마스킹됨). |
| `turboism://active/modeling/solo` | 활성 Cubism 모델링 뷰의 실시간 솔로 상태, 대상 오브젝트 ID, 마스크 색상, 임시 잠금 요약 및 Cubism 5.3.00+ 표시 제어 플래그. |
| `turboism://plugins/catalog` | 설치된 플러그인 카탈로그 실시간 스냅샷(경로 마스킹, `PluginLifecycleEvent` 기반 자동 알림). |
| `turboism://plugins/dev-contract` | 기계 판독 가능한 호스트 플러그인 개발 계약(SDK/호스트 버전, 권한 ID, 서비스 유형, 핫 리로드 전제 조건). |
| `turboism://guides/modeling-reference` | 번들 Live2D Cubism 리깅 계층, 명명 규칙, 얼굴/머리/몸 워크플로우, 물리 규칙 및 MCP 실행 가이드(`text/markdown`). |
| `turboism://guides/advanced-rigging-reference` | 디포머 계획, 반전 마스크, 머리 정밀 보정, 의상 물리, Glue 도우미 및 검증을 다루는 고급 리깅 가이드(`text/markdown`). |
| `turboism://guides/face-head-refinement-reference` | 아트워크 레이어, 턱선 반전 마스크, 포즈 기반 그림자, 눈·입 정밀 보정 가이드(`text/markdown`). |
| `turboism://guides/live2d-concepts` | 파일, 모델 객체, 디포머, 파라미터, 블렌드 셰이프, 보간, 물리, 애니메이션, SDK 계약 개념 참조(`text/markdown`). |
| `turboism://guides/cubism5-advanced-features` | Glue, 스키닝, 3D 회전 표현, AI 생성기, 5.2 형태 도구, 5.3 브러시·오프스크린 드로잉·블렌드 모드 고급 가이드(`text/markdown`). |
| `turboism://guides/live2d-animation-reference` | 출력 경로, 씬 구성, 키프레임, 어니언 스킨, 그래프 에디터, 물리·립싱크 베이크 및 내보내기 가이드(`text/markdown`). |
| `turboism://guides/plugin-development` | Java/Python 플러그인, Python SDK, 매니페스트, 수명 주기, 패키징, 플러그인 디렉터리 제출 가이드(`text/markdown`). |

리소스는 특정 시점의 스냅샷입니다. 워크스페이스 및 레이아웃 리소스는 진단 코드와 함께 `availability: "UNAVAILABLE"`을 정상 반환할 수 있으며, 이는 권한 거부(`-32001`), 리소스 부재(`-32002`), 미지원 기능(`-32003`), 타임아웃(`-32004`), 취소(`-32800`) JSON-RPC 오류와 구분됩니다.

### 리소스 템플릿

- `turboism://active/model/parameters/{parameterId}`
- `turboism://active/model/parameters/{parameterId}/bindings`

### 프롬프트

- `inspect_active_document`
- `edit_model_structure`
- `normalize_parameters`
- `repair_parameter_bindings`
- `recover_document_history`
- `run_editor_command`
- `diagnose_environment`
- `inspect_model_diagnostics`
- `rig_live2d_model`
- `animate_live2d_model`
- `develop_turboism_plugin`

프롬프트는 인자를 받지 않습니다. 두 진단 프롬프트는 변경 작업을 명시적으로 금지합니다.

## 기능

| 기능 | 사용자 효과 |
|---|---|
| `mcp.streamable-http` | 숫자 루프백 인터페이스에서 토큰 보호 MCP Streamable HTTP 서비스를 제공합니다(변경 작업은 Bearer 필수). |
| `mcp.tools` | 248개의 타입화된 도구 워크플로우를 제공합니다. |
| `mcp.resources` | 정적 및 템플릿화된 JSON 리소스를 공개합니다. |
| `mcp.prompts` | 사용자 제어 워크플로우 프롬프트를 공개합니다. |
| `cubism.workspace.read` | 타입화된 워크스페이스 상태와 도크 레이아웃 스냅샷을 읽습니다. |
| `cubism.model.objects.read` | 지원되는 모델 객체를 검사합니다. |
| `cubism.model.objects.write` | 지원되는 모델 객체를 생성, 이름 변경, 부모 변경, 삭제합니다. |
| `cubism.parameter.read` | 활성 모델의 파라미터를 읽습니다. |
| `cubism.parameter.write` | 타입화된 파라미터 값 및 정의 작업을 적용합니다. |
| `cubism.parameter-bindings.read` | 파라미터 바인딩을 읽습니다. |
| `cubism.parameter-bindings.write` | 타입화된 바인딩 작업과 네이티브 원자적 전송을 적용합니다. |
| `cubism.editor-history.read` | 네이티브 Undo 히스토리를 읽습니다. |
| `cubism.editor-history.move` | 세대 및 리비전 가드를 사용하여 네이티브 Undo 히스토리를 이동합니다. |
| `cubism.editor-commands.execute` | 범위가 지정된 지원 Editor 명령을 실행합니다. |
| `cubism.mesh.automesh-algorithms` | 등록된 AutoMesh 알고리즘을 검사, 선택, 구성 및 실행합니다. |
| `ui.appearance.modify` | ArtMesh, 디포머, 파츠, 파라미터 그룹 및 파라미터에 대한 선택적 팔레트 레이블 텍스트 색상 재정의를 적용합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 활성 모델 객체, Core 메타데이터, 통계, 텍스처 메타데이터를 읽습니다. |
| `turboism.cubism.parameter.read` | `application` | 도구 계층에서의 파라미터 읽기 의도를 선언합니다. 실제 파라미터 읽기는 런타임에서 위 모델 읽기 권한으로 적용됩니다. |
| `turboism.cubism.project.read` | `application` | 활성 프로젝트, 워크스페이스, 레이아웃, 테마 상태를 읽습니다. |
| `turboism.cubism.model.write` | `application` | 타입화된 모델, 파라미터, 바인딩, 히스토리, 모델 설정 쓰기를 적용합니다. |
| `turboism.cubism.edit` | `application` | MCP를 통해 요청된 네이티브 Undo 기반 변형 경로 및 스키닝 편집을 실행합니다. |
| `turboism.cubism.mesh.automesh.contribute` | `application` | `AutoMeshAlgorithmRegistry`를 통해 등록된 AutoMesh 알고리즘을 검사, 선택, 구성 및 실행합니다. |
| `turboism.ui.file-chooser.request` | `application` | 세션 파일 권한을 발급하기 전에 파일 선택기에서 사용자 승인을 요청합니다. |
| `turboism.file.read` | `application` | 루프백 엔드포인트를 게시하기 전에 MCP 연결 파일의 메타데이터(존재 여부, 소유자, 심볼릭 링크 검사)를 검증합니다. |
| `turboism.file.write` | `application` | 직접 Editor `SAVE` 명령을 허용하고 MCP 상태 디렉터리에 소유자 전용 루프백 연결 파일을 기록합니다. |
| `turboism.network.fetch` | `application` | 타입화된 외부 앱 설정 명령을 허용하고 Origin 보호 루프백 HTTP 전송을 바인딩합니다. |
| `turboism.process.run` | `application` | 타입화된 외부 앱 설정 명령을 허용합니다. |
| `turboism.mcp.connection.publish` | `application` | 권한이 승인된 자동화 플러그인에 프로세스 내 런타임 교환을 통해 루프백 엔드포인트를 게시합니다. |
| `turboism.action.register` | `application` | 로컬 MCP 연결 창을 여는 액션을 등록합니다. |
| `turboism.plugin.lifecycle.observe` | `application` | `PluginLifecycleEvent`를 구독하여 폴링 없이 `turboism://plugins/catalog`의 `notifications/resources/updated` 알림을 푸시합니다. |
| `turboism.plugin.catalog.read` | `application` | 호스트 경로를 노출하지 않고 설치된 플러그인 카탈로그, 상세 메타데이터 및 기계 판독 가능한 호스트 개발 계약을 조회합니다. |
| `turboism.plugin.package.inspect` | `application` | 사용자 승인 파일 그랜트를 통해 JAR/ZIP 플러그인 패키지의 무실행 오프라인 사전 검사를 수행합니다. |
| `turboism.plugin.dev.reload` | `application` | 사용자 승인 파일 그랜트를 통해 코어 및 자기 자신을 제외한 개발 플러그인의 제어된 핫 리로드와 활성화 전환을 수행합니다. |
| `turboism.config.plugin.read` | `application` | MCP 서버 환경설정을 읽습니다. |
| `turboism.config.plugin.write` | `application` | MCP 서버 환경설정 변경 사항을 저장합니다. |
| `turboism.ui.settings.contribute` | `application` | 플러그인 설정에 MCP 서버 제어 항목을 추가합니다. |
| `turboism.ui.menu.contribute` | `application` | Turboism 메뉴에 **MCP 연결** 항목을 추가합니다. |
| `turboism.ui.appearance.modify` | `application` | Cubism UI 팔레트 API를 통해 선택적 팔레트 레이블 텍스트 색상 재정의를 적용합니다. |
| `turboism.event.subscribe` | `application` | Cubism 문서, 히스토리, 모델 업데이트, 선택 및 텍스처 아틀라스 수명 주기 이벤트를 구독하여 폴링 없이 SSE로 MCP 리소스 구독 알림을 푸시하고 모델이나 활성 문서가 변경될 때 열린 MCP 드래프트 세션을 무효화합니다. |
| `turboism.cubism.model.observe` | `application` | Cubism 히스토리, 모델 업데이트, 선택 및 텍스처 아틀라스 수명 주기 이벤트를 관찰하여 폴링 없이 SSE로 MCP 리소스 구독 알림을 푸시하고 Undo, Redo 또는 모델 편집 시 열린 MCP 드래프트 세션을 무효화합니다. |
| `turboism.cubism.selection.observe` | `application` | Cubism 선택 변경 사항을 관찰하여 폴링 없이 SSE로 MCP 리소스 구독 알림을 푸시합니다. |

진단 확장은 `host.unsafe`, 성능, 파일 읽기, 설정, 이벤트 또는 UI 변경 권한을 추가하지 않습니다.

## 개인정보 및 데이터

### 네트워크

서버는 `127.0.0.1`에서만 수신 대기합니다. 요청 `Host` 헤더는 루프백(`127.0.0.1`, `localhost` 또는 `[::1]`, 선택적 `:port` 포함)을 가리켜야 하며 허용 가능한 루프백 Origin, MCP 프로토콜 및 세션, 1 MiB 이하 본문, 구성된 속도 제한을 충족해야 합니다. 변경 도구 호출과 세션 종료에는 추가로 `Authorization: Bearer <토큰>`(`mcp.token` 내용)이 필요하며 읽기 전용 메서드는 기본적으로 인증이 필요하지 않습니다. 시스템 속성 `turboism.mcp.requireAuthForRead=true`를 설정하면 읽기 전용 호출과 검색 메서드까지 모두 Bearer 인증이 필수가 됩니다. 원격 접근용으로 설계되지 않았습니다.

### 로컬 데이터

플러그인은 연결 메타데이터, 사용자별 Bearer 토큰, stdio 브리지 소스만 플러그인 상태 저장소에 소유자 권한으로 기록합니다. POSIX 시스템에서는 소유자 전용 권한을 설정합니다. 진단 및 모델 리소스는 원시 파일시스템 경로, 네이티브 호스트 객체, 이미지 바이트를 노출하지 않습니다.

`turboism://environment/diagnostics`는 `DiagnosticReport.Problem.path()`를 생략하고 문제 목록을 제한하며 메시지를 단일 행으로 변환하고 Unix 경로, Windows 경로 및 `file:` URI를 가립니다.

### 원격 측정

이 플러그인은 원격 측정(텔레메트리)을 전송하지 않습니다. 플러그인 ID와 함께 수명 주기 및 오류 기록이 로컬 Turboism 세션 로그와 Cubism 호스트 로그에 기록될 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- 기본 고정 포트는 `43123`입니다. `turboism.mcp.port=0`을 명시적으로 설정한 경우에만 임시 포트를 선택합니다. `turboism.mcp.requestsPerMinute`는 고급 속도 제한 시스템 속성입니다. `turboism.mcp.requireAuthForRead`(`true`/`false`, 기본값 `false`)를 활성화하면 읽기 및 검색 메서드에도 Bearer 토큰이 필수가 됩니다.
- MCP 플러그인은 `turboism.ui.workspace.modify`를 선언하지 않으므로 워크스페이스 전환 및 기본 레이아웃 변경은 MCP를 통해 의도적으로 비활성화되어 있습니다.
- 핸들 기반 `EditorFileCommandRequest` 워크플로우(`.cmo3`/`.can3` 열기, PSD 가져오기, 다른 이름으로 저장, CSV 입출력, 템플릿 입출력, 물리 설정 내보내기, 번들 범위 쓰기 권한을 통한 임베디드 MOC3 내보내기, 애니메이션 씬 가져오기, 모션 내보내기, 모델 교체)는 원시 파일 경로를 받지 않고 `turboism.files.request_grant`의 일회성 `UserFileHandle` 권한을 사용하는 전용 `turboism.documents.*` 도구로 제공됩니다. 이 중 `turboism.documents.import_scene_from_animation`은 단일 애니메이션 문서 Undo 그룹으로 묶이지만, 외부 파일 부수 효과는 Undo할 수 없으며 네이티브 `EXECUTED`는 디스크 영속성이나 재오픈 증명이 아닙니다.
- 범용 SDK 호출, 리플렉션, 임의의 네이티브 멤버, 셸 실행, 원시 경로, 대화 상자 자동화, 수명 주기 등록 API는 공개하지 않습니다.
- 삭제는 파괴적 작업이며 기본적으로 참조된 객체를 거부합니다. 연쇄 삭제는 명시적으로 요청해야 합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| MCP 클라이언트가 연결되지 않음 | **Turboism → MCP 연결**을 열어 프로세스가 실행 중인지 확인하고 표시된 정확한 루프백 주소를 사용하십시오. 포트 `43123`이 사용 중이면 충돌 프로세스를 중지하거나 명시적 고급 포트 설정을 사용하십시오. |
| 요청이 디스패치 전에 거부됨 | HTTP 메서드, Origin, 세션, MCP 프로토콜 버전, 본문 크기, 콘텐츠 타입 및 속도 제한을 확인하십시오. |
| 리소스가 `UNAVAILABLE`을 반환함 | 활성 문서/모델 상태와 정확한 호스트 기능 승인 여부를 확인하십시오. 빈 성공 값으로 취급하지 마십시오. |
| 리소스가 권한 거부를 반환함 | 플러그인 디스크립터 승인과 위에 명시된 특정 런타임 권한을 확인하십시오. |

## 변경 이력

### 0.68.64

- `DeformPathLifecycleEvent`, `ModelExtensionLifecycleEvent`, 및 `BlendShapeLifecycleEvent` 수명 주기 이벤트 패밀리와 인터셉트 권한(정규 `PermissionIds` 98개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.

### 0.68.63

- `PhysicsSimulatorLifecycleEvent` 수명 주기 이벤트 패밀리와 인터셉트 권한(정규 `PermissionIds` 95개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.

### 0.68.62

- MCP 연결 창의 클라이언트 설정 프리셋을 11종으로 확장(WorkBuddy / CodeBuddy, Cursor, VS Code / Copilot, OpenCode, Gemini CLI, TRAE / Qoder / Cline / Kiro 추가)하고 클라이언트 선택 UI를 탭에서 클라이언트별 안내 문구가 포함된 콤보 박스로 업그레이드했습니다.

### 0.68.61

- `ModelingCommandLifecycleEvent` 수명 주기 이벤트 패밀리와 인터셉트 권한(정규 `PermissionIds` 93개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.

### 0.68.60

- `ImportLifecycleEvent` 수명 주기 이벤트 패밀리와 관찰/인터셉트 권한(정규 `PermissionIds` 92개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.

### 0.68.59

- `ModelingTempSnapshotLifecycleEvent` 및 `ModelingSoloLifecycleEvent` 수명 주기 이벤트 패밀리와 인터셉트 권한(정규 `PermissionIds` 96개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.

### 0.68.58

- `turboism.ow.model_settings`에 `extend_texture_edge_color` 액션(Cubism 5.0.03–5.3.05, 기본 8 px)을 추가하여 원자적 PNG 다시 쓰기 및 동기 GPU 텍스처 재로드를 지원하고, `update_texture_settings`의 상대 경로 저장 및 동기 GPU 텍스처 재로드를 수정했습니다.

### 0.68.57

- `DeformBrushLifecycleEvent`, `ModelingGuideLifecycleEvent`, `ArtMeshMirrorLifecycleEvent` 수명 주기 이벤트 패밀리와 인터셉트 권한(정규 `PermissionIds` 88개)에 맞춰 번들 플러그인 개발 가이드, MCP 도움말 카탈로그 및 SDK 커버리지 대장을 업데이트했습니다.
- 매개변수화 에디터 명령 `generate_mesh_in_modeling_mode` 및 `generate_mesh_in_mesh_editor_mode`에 선택적 `preset`(`light`, `standard`, `heavy`, `deformation`)과 나머지 5개 네이티브 `MeshGenerateSetting` 매개변수(`innerMargin`, `minMargin`, `densityScale`, `minBoundsPt`, `thresholdAlpha`)를 추가하고 `innerDensity` 최솟값을 `0`으로 완화했습니다.

### 0.68.55

- `turboism.export.moc.plan` / `execute`에 네이티브 `NIZIMA` 듀얼 해상도 3번들 내보내기(`export.zip`, `preview.zip`, `original.zip`)를 추가했습니다. `settings.nizimaModelName`, `settings.nizimaPreviewTextureScale`, 저장된 `.cmo3` 확인, 통합 픽셀 예산 검증, `MOC_NIZIMA_PACKAGE` 매니페스트 출력을 지원하며 `SDK` 모드는 변경되지 않습니다.

### 0.68.54

- `turboism.documents.export_physics_settings`에 선택적 `ignorePhysicsFps` 매개변수를 추가하고, 선택적 `backgroundColor`(`#RRGGBB`/`#RRGGBBAA` 16진 문자열 또는 정규화 RGBA 객체)를 지원하는 `turboism.documents.export_model_as_png` 및 `turboism.documents.export_model_as_psd` 도구를 추가했습니다.

### 0.68.53

- 타입화된 `texture_atlas` Editor 명령 계약(`turboism.editor_commands.execute`)에 선택적 `autoInsertType`(`VISIBLE`, `ALL`, `NONE`) 및 `autoLayout`(`enabled`, `margin`, `allowRotation`, `useModelImageBounds`, `scale`) 파라미터를 추가하여 최초 텍스처 아틀라스 생성 시 네이티브 자동 배치를 동기 실행할 수 있도록 했습니다.

### 0.68.52

- 자격 증명이 필요 없는 stdio 브리지와 현재 도구 형태·범위 설정을 사용하는 **Mistral Vibe** TOML 구성 출력을 추가했습니다.
- 파라미터화된 `lipsync` 명령 계약에 선택적 `fitCurve`(기본값 `true`) 및 베이크 옵션을 공개하여 네이티브 베지에 곡선 피팅과 프레임 단위 원본 베이크 모드를 지원합니다.

### 0.68.51

- 모델링 뷰 임시 스냅샷 상태 조회 도구(`turboism.temp_snapshot.get`)와 슬롯 제어 도구(`turboism.temp_snapshot.control`)를 추가하여 검토된 21개 모든 Cubism Editor 버전(`5.0.00`–`5.3.05`)에서 4개의 네이티브 임시 스냅샷 슬롯 제어(`save`, `show`, `toggle`, `hide`)를 지원합니다.

### 0.68.50

- `turboism.motion_sync.apply`(`operation="bake"`) 입력 스키마에 `options`(`makingCurve`, `adjustTrackLength`, `audioLevelLimit`, `audioLevelEffectRatio`)와 `target`(`animationName`, `sceneGuid`, `trackGuid`)을 명시하여 네이티브 커브 피팅, 선형 단순화 및 트랙/씬/작업 영역 경계 동기화 동작과 일치시켰습니다.

### 0.68.49

- 모델링 뷰 솔로 모드 도구(`turboism.modeling.solo.read`, `turboism.modeling.solo.write`)와 읽기 전용 리소스 `turboism://active/modeling/solo`(Cubism 5.3.00+ 솔로 불투명도 및 색상 표시 제어 포함)를 추가했습니다.
- 단일 UI 스레드 스냅샷에서 최대 32개의 대상 읽기 전용 도구와 후방 `$ref` 해석을 원자적으로 실행하는 도구(`turboism.transaction.read_batch`)를 추가하고, `turboism.render.pick`을 사각형 영역 히트 테스트 및 선택적 분리 포즈 오버라이드 지원으로 확장했습니다.

### 0.68.48

- OWViewer를 열지 않고 네이티브 CRI MotionSync 엔진 정보를 조회하며, WAV 파일 권한 또는 모노 PCM 샘플로부터 EDT 외부에서 무상태 헤드리스 오디오 분석을 실행하는 도구(`turboism.motion_sync.analyze_headless`)를 추가했습니다.

### 0.68.47

- 선언적 저작 의도 읽기 전용 컴파일러(`turboism.authoring.intent.compile`)와 단일 트랜잭션 원자 적용 도구(`turboism.authoring.intent.apply`)를 추가하여 `axis` 및 `physics` 의도, `expectedState` CAS 검증, `geometrySafety` 게이트를 지원합니다.

### 0.68.46

- `turboism.ui.workspace.modify` 권한(정규 `PermissionIds` 83개)에 맞춰 번들 플러그인 개발 가이드와 MCP 도움말 카탈로그를 업데이트했습니다.

### 0.68.45

- `turboism.model_objects.read` 및 `turboism.drawables.read`에 읽기 전용 리비전 기반 삭제 영향 미리보기(`preview_delete`, `preview_remove`)와 양방향 객체 참조 그래프(`relations`) 작업을 추가했습니다.

### 0.68.44

- Cubism 5.3.00+용으로 `fade_setting`(`-1` 상속 값 및 선택적 `scope`)과 `reflect_fade`(선택적 `sourceModelTrackName` 및 `targetSceneNames`)의 MCP 매개변수 명령 계약을 확장했습니다.
- `EditorSceneExportScope`를 통해 MCP 모션, 동영상, 애니메이션 GIF 및 PNG 시퀀스 내보내기 옵션에서 선택적 `sceneScope`(`ACTIVE_SCENE`, `EXPORT_FLAGGED_SCENES`, `EXPLICIT_SCENES`)를 지원합니다.

### 0.68.43

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.68.42

- 자동 연속 루프백 포트 폴백(`autoPortFallback`, 기본값 `true`)과 소유권 검증 정리가 포함된 `instances/<instanceId>.json` 인스턴스별 디스커버리 레지스트리를 추가하여 여러 Cubism Editor 인스턴스가 동시에 MCP를 실행할 수 있도록 했습니다.
- `TurboismMcpBridge`에 `--list-instances`, `--instance`, `--project`, `--endpoint` 대상 지정(및 `TURBOISM_MCP_*` 환경 변수), 이중 디렉터리 `WatchService` 탐색, ACP 인스턴스 자동 고정을 추가했습니다.

### 0.68.41

- `PartPackageService`와 `UserFileAccessService` 파일 권한을 기반으로 하는 대화 상자 없는 `.cmp3` Cubism 파츠 패키지 검사·내보내기·가져오기 도구(`turboism.documents.inspect_part_package`, `turboism.documents.export_part_package`, `turboism.documents.import_part_package`)를 추가했습니다.
- `ExternalAppLinkStateChangedEvent`와 함께 `ExternalAppLinkLifecycleEvent.After`를 구독하여 외부 애플리케이션 링크 수명 주기 변경 시 MCP 리소스 업데이트 알림을 푸시합니다.

### 0.68.40

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.68.39

- `turboism.parameter_controller.read` 및 `turboism.parameter_controller.apply`를 확장하여 4가지 평가 모드(`SINGLE_POINT_POSITION`, `DIRECTION`, `AIM`, `AREA_POSITION`), 접촉 클램프 플래그(`enablePreStartContact`, `enablePostEndContact`), 크로스 트랙 `targetTrackGuid`, 마커 `pointColor`, 그리고 Cubism 5.3+ `selectLock`을 지원합니다.

### 0.68.38

- 애니메이션 리소스 트리 검사 및 Undo 보호 편집 도구(`turboism.animation.resource.read`, `turboism.animation.resource.write`)와 디렉터리 번들 및 결정론적 ZIP 아카이브를 지원하는 2단계 대화 상자 없는 애니메이션 수집 내보내기 도구(`turboism.export.collected.plan`, `turboism.export.collected.execute`, `turboism.export.collected.result`, `turboism.export.collected.cancel`)를 추가했습니다.

### 0.68.37

- `MotionSyncService`와 `UserFileAccessService` 파일 권한을 기반으로 하는 MotionSync 프리셋 관리(`turboism.motion_sync.presets`), 독립형 `.motionsync3.json` 내보내기/가져오기(`turboism.motion_sync.io`), 그리고 이벤트 기반 Original Workflow Viewer 오디오 미리보기 및 분석 도구(`turboism.motion_sync.ow_preview`)를 추가했습니다.

### 0.68.36

- 세션 소유 이벤트 기반 MCP 드래프트 세션(`turboism.draft.create`, `turboism.draft.stage`, `turboism.draft.preview`, `turboism.draft.publish`, `turboism.draft.cancel`)을 추가하여 비파괴 후보 미리보기 diff, 낙관적 리비전 고정(`STALE_STATE`), 단일 Undo 단계 원자적 게시를 지원합니다.

### 0.68.35

- `turboism.render.pose_grid` 및 `turboism.render.interpolation`의 UI 스레드 실시간 파라미터 변경과 저작 트랜잭션을 분리된 읽기 전용 소프트웨어 포즈 평가기(`software.pose_evaluator`)로 대체하여, Undo 항목이나 라이브 슬라이더 부작용 없이 `X-Turboism-Read-Only` 클라이언트에서도 실행 가능한 읽기 전용 도구로 재분류했습니다.

### 0.68.34

- 명시적 ROI 및 대상 자동 프레이밍, 정확한 가역 `modelToPixelTransform`, 그리고 와이어프레임·변형 변형률 히트맵·디포머 계층·바운딩 박스·격리·배경 어둡게 하기 오버레이 전환을 지원하는 읽기 전용 전체 모델 소프트웨어 진단 검사 도구(`turboism.render.inspect`)와 읽기 전용 CPU 히트 피킹 도구(`turboism.render.pick`)를 추가했습니다.

### 0.68.33

- 전용 유계 실행기에서 동작하는 이벤트 기반 MCP Streamable HTTP SSE 스트림(`GET /mcp`), Turboism SDK `EventBus`에 직접 연결된 `resources/subscribe` / `resources/unsubscribe`, `Last-Event-ID` 재생과 결정적 `EVENT_GAP`(`409 Conflict`) 감지를 지원하는 유계 세션 재생 커서, 7개 비동기 작업 도메인 전체의 `notifications/turboism/job_completed` 알림 및 유계 `awaitTimeoutMs` 대기, 그리고 `TurboismMcpBridge`의 자동 동반 SSE 리더를 추가했습니다.

### 0.68.32

- SDK 플러그인 소비자 가드가 MCP의 `AutoFace` 사용을 인식하도록 `McpAutoFaceDomain`에 명시적 `AutoFace` 타입 바인딩을 복원했습니다.

### 0.68.31

- 새 `NativeExpressionPoseService`의 `UserFileHandle` 저장 오버로드(`saveExpressionTo`, `savePoseTo`)를 MCP SDK 커버리지 원장(`mcp-sdk-coverage.json`)에 등록했습니다.
- BlendShape, Parameter Interpolation, Rotate3D, AutoYure, AutoFace, Parameter Controller MCP 도메인 전반의 공용 프리미티브와 Wave 1 네이티브 확장 도구 지원을 통합했습니다.

### 0.68.30

- 네이티브 3D 회전(`turboism.rotate_3d.read`, `turboism.rotate_3d.apply`), 파라미터 컨트롤러(`turboism.parameter_controller.read`, `turboism.parameter_controller.apply`), 얼굴 모션 자동 생성(`turboism.auto_face.status`, `turboism.auto_face.apply`) 도메인을 추가했습니다.

### 0.68.29

- 눈 깜빡임 및 립싱크 효과 파라미터 그룹, MotionSync 설정/WAV 베이크, Glue 정점 가중치 편집, BlendShape 확장 편집, Cubism 5.3 Part 속성 및 클리핑 마스크, 무상태 미러 도메인, MOC 내보내기 확장, 12개 핸들 기반 문서 워크플로우, 애니메이션 타임라인 확장 기능을 추가했습니다.

### 0.68.28

- Cubism Editor 5.1.00–5.3.05용 네이티브 자동 흔들림(`AutoYure`) 검사 도구(`turboism.auto_yure.read`)와 독립 실행형 네이티브 Undo 저작 도구(`turboism.auto_yure.apply`)를 추가했습니다.
- 검증된 Glue 생성 및 Cubism 5.3 Part 합성 세터(`useOffscreen`, `invertClippingMask`, `enableDrawOrderGroup`)를 MCP 도메인 전반에 추가하고 SDK API 하한을 `[0.70.20,)`으로 올렸습니다.
- `turboism.authoring.interpolation.read`/`.apply`로 ArtMesh/Warp/Rotation 전반의 파라미터 보간(`LINEAR`, `ELLIPSE`, `SNS_CURVE`)을 일반화하고, 기존 `.apply` 엔드포인트를 CAS 보호·트랜잭션 적격 `.write` 도구(`model_objects.write`, `parameters.write`, `parameter_bindings.write`, `parameters.update_definition`)로 대체했으며 `drawables.*` 및 `textures.psd.*` 도메인을 추가했습니다.

### 0.68.27

- Cubism 5 ArtPath 검사 및 편집 도구(`turboism.art_paths.read`, `turboism.art_paths.write`)를 추가하고 MCP 모델 도구 전반에서 `art_path` 객체 종류를 지원합니다.
- MCP ArtMesh 텍스처 윤곽 추출을 공유 `ContourTracer`(자기 교차 폴백 가드 포함)에 위임했습니다.
- 와이어 계약이나 런타임 동작 변경 없이 공용 MCP 도메인 오류 코드 매핑, `parent_space` 스냅샷 검증 및 랜드마크 리깅 입력 파싱 헬퍼를 통합했습니다.

### 0.68.26

- `requireAuthForRead` 활성화 시 읽기 및 검색 메서드에 Bearer 인증을 강제합니다.
- `McpConnectionWindow`에 인라인 피드백, 빈 상태 및 새로 고침 상태를 추가했습니다.
- ArtMesh, Warp, Rotation 디포머 전반에서 기본, 비기본 축, 공유 폼 및 불투명도 키폼 쓰기를 지원합니다.

### 0.68.25

- 내장 Live2D 애니메이션, Cubism 5 고급 기능 및 얼굴·머리 보정 가이드 리소스를 게시하고 `animate_live2d_model` 워크플로우 프롬프트를 추가했으며 `rig_live2d_model` 프롬프트에서 이를 안내하도록 연결했습니다.
- 선택, 배치, 전체 모델 및 Undo 트랜잭션을 지원하는 선언적 ArtMesh 도구(`inspect_silhouette`, `apply_declarative`)를 공개했습니다.
- ArtMesh 지오메트리 도구를 0.70.17 소스 기반 자동 메시 계약에 맞추고 플러그인 개발 가이드에 Python 스크립트 플러그인 설명을 추가했습니다.

### 0.68.24

- 내장 고급 리깅 및 Live2D 핵심 개념 가이드 리소스를 게시하고 `rig_live2d_model` 프롬프트에서 이를 안내하도록 연결했습니다.
- 내장 플러그인 개발 가이드 리소스를 게시하고 공식 문서 및 공개 SDK 링크가 포함된 `develop_turboism_plugin` 워크플로우 프롬프트를 추가했습니다.
- 플러그인 개발 가이드 및 프롬프트에 Python SDK, Python 플러그인, Python 스크립트, 패키징, Manage Plugins 활성화 및 Plugin Directory 제출 워크플로우를 확장했습니다.

### 0.68.23

- 배치 `operations`를 표준 배열 스키마로 게시하고 선택적 중첩 필드를 문서화하여 MCP 클라이언트가 중첩 속성 스키마를 유지하도록 했습니다.
- 단일 응답에 모든 스키마 오류를 보고하고 `translate.x`/`translate.y`, `scale.x`/`scale.y` 및 `bounds` 별칭을 충돌 중복 없이 수락합니다.
- 네이티브 Cubism 디폼 패스용 `turboism.authoring.deform_paths.inspect` 및 `turboism.authoring.deform_paths.apply`를 추가했습니다.
- `turboism://active/canvas/hints` 및 활성 문서 리소스를 통해 활성 캔버스 힌트 경고를 노출합니다.
- 내장 Live2D 모델링 레퍼런스에 연결성, 머리카락, 속눈썹, 입, 파라미터 및 아틀라스 규칙을 확장했습니다.

### 0.68.22

- 내장 모델링 레퍼런스에서 Live2D 눈 깜빡임, 미소 및 호흡 물리 가이드를 명확히 했습니다.

### 0.68.21

- 플러그인 설정에서 서버 제한을 구성할 수 있게 하고 각 세션이 자체 결과를 유지하도록 개선했습니다.

### 0.68.20

- 이미지 그룹 및 진행률 대화 상자에 대한 SDK 커버리지를 업데이트했습니다.

### 0.68.19

- 내장 `turboism://guides/modeling-reference` 리소스에 공막 마스크 눈 깜빡임/미소 연동, 입 레이어링/클리핑과 구강 원근, 4파라미터 눈썹 분리, 눈/가슴/의상 Blend Shape 물리, 호흡 스케일링 및 탈부착 의상 토글 가이드를 추가했습니다.

### 0.68.18

- Antigravity용 도구 접근성을 개선하고 Cubism Undo 동작을 검증했습니다.

### 0.68.17

- 네이티브 리깅 보간 검사와 더 적은 요청으로 모델링 데이터를 읽는 기능을 지원합니다.

### 0.68.16

- 모델 탭 전환, 참조 모델 보호, 파라미터 및 디포머 전송, Warp 및 Rotation 인스펙터 속성 편집을 지원합니다.

### 0.68.15

- 서버 지침에 리소스 탐색 및 리비전 검증 설명을 추가했습니다.

### 0.68.14

- 텍스처 아틀라스 창 제어, 점유율 지표 및 16384px 텍스처 지원을 강화했습니다(`#513`).

### 0.68.13

- ArtMesh 텍스처 검사 및 제약 엣지/링 메싱을 추가했습니다(`#499`).
- ArtMesh, 텍스처 아틀라스, 디포머 시각 검사 및 인스펙터 이름/ID 편집을 추가했습니다(`#501`).
- 프로젝트 저장, 런타임 내보내기 번들링 및 텍스처 아틀라스 편집/알고리즘 제어를 완성했습니다(`#500`).

### 0.68.12

- API 하한을 `0.70.7`로 올리고 Cubism 네이티브 모델 템플릿 관리·적용을 공개하며 MCP 모델링 표면을 정비했습니다.
- 3D 애니메이션 머리 9축 참조 솔버, `pose_grid` 오버레이, 2.5D 스컬프트 변환, 중첩 워프 보정, 파동 물리 보정, 무손실 워프 세분화 및 3D 헤어 돔 운동학을 추가했습니다.
- 진자 세그먼트 길이, 출력 스케일·가중치, 프리셋 우선 물리 저작, 출력 스케일 보정, `.physics3.json` 교환, 커서 추적, 재생 목록 및 실시간 물리 시뮬레이터 창 제어를 공개했습니다.
- ParameterGroup, Parameter, Part, Deformer, ArtMesh용 네이티브 `labelColor` 및 선택적 팔레트 `labelTextColor` 스타일링을 공개했습니다.
- 독립형 MCP 클라이언트용 내장 읽기 전용 Live2D 모델링 가이드 리소스(`turboism://guides/modeling-reference`)와 `rig_live2d_model` 워크플로우 프롬프트를 공개했습니다.

### 0.68.11

- API 하한을 0.70.6으로 올리고 자동 메시를 네이티브 토폴로지 쓰기로 전환했으며 토폴로지 동기화 수정, 단측 파라미터 축 및 부분 키폼 쓰기, 503 유예 대기를 추가했습니다.

### 0.68.10

- API 하한을 0.70.5로 올리고 캔버스 공간 평가 Warp 디포머 읽기/쓰기 도구를 추가했으며 관리자 소유 Windows 비공개 상태 ACL에서 활성 사용자 접근 권한을 보존했습니다.

### 0.68.9

- 플러그인이 0.70.4에서 처음 제공된 SDK 스키닝 및 블렌드 셰이프 타입을 링크하므로 API 하한을 0.70.4로 올렸습니다.

### 0.68.8

- PSD 가져오기, 클리핑 마스크, 자동 메시, 블렌드 셰이프 및 스키닝 도구를 추가했습니다.

### 0.68.7

- DeepSeek 등 외부 하네스가 원활히 연결되도록 도구 스키마에 객체 루트 타입을 강제했습니다.

### 0.68.6

- 3행 입력란에 전체 에이전트 프롬프트를 표시하고 SHA-256 처리를 통합했습니다.

### 0.68.5

- Cubism 5.3.05 지원을 확장하고 SDK 커버리지 인벤토리를 업데이트했습니다.

### 0.68.2

- 프레임워크 스케줄러로 창을 정리하고 비활성화 또는 재활성화 후 오래된 창 열기 작업을 차단합니다.

### 0.68.1

- 플러그인이 실제로 사용하는 SDK 멤버에 맞춰 최소 Turboism API를 `[0.70.20,)`으로 올렸습니다.

### 0.1.0

- 초회 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** 프로젝트 라이선스
- **플러그인 ID:** `dev.turboism.plugin.mcp`

## 네이티브 모델 렌더링

`turboism.render.state({})`를 호출한 뒤 반환된 전체 `state`를 `expectedState`로, 명시적 `width` 및 `height`와 함께 `turboism.render.capture`에 전달합니다. 렌더링은 파라미터나 선택 상태를 이동하지 않고 현재 포즈를 읽습니다. 런타임은 정확한 호스트 권한과 GPU 준비 상태를 검증하며 실패 시 캐시나 썸네일 폴백을 반환하지 않습니다. 상태 조회만으로는 렌더러 가용성이 입증되지 않습니다.

제한: 각 변 최대 1024픽셀, 총 1,048,576픽셀, PNG 3 MiB, 파라미터 메타데이터 2048항목. 이미지 결과가 단계당 결과 예산을 초과할 수 있으므로 이 도구들은 저작 트랜잭션에서 제외됩니다. 문서/히스토리/포즈가 변경되면 이미지를 폐기합니다. 반환 메타데이터에는 캡처 ID, 타임스탬프, 포즈, 히스토리, 해상도 및 SHA-256이 포함됩니다. 픽셀 좌표는 좌상단 원점이며 SDK가 모델-픽셀 변환 행렬을 노출하지 않으므로 `modelToPixelTransform`은 `null`입니다. 크롭, 포즈 그리드, 범위 지정 진단은 아래에 설명되어 있습니다.

## 저장된 저작 지오메트리

`turboism.authoring.meshes.read`, `warps.read`, `rotations.read`는 검색된 `documentId`, `modelId`, `objectId`를 필요로 합니다. 최초 호출은 `snapshotId`를 생략하고 오프셋 0에서 시작하며, 이후 동일한 `snapshotId`로 `nextOffset`을 따라 페이지를 조회합니다. 각 페이지는 단일 불변 SDK 스냅샷의 타입화 행을 반환하며 파라미터·선택·평가 상태를 변경하지 않습니다. 원본 지오메트리, 저장된 폼, 평가된 지오메트리는 서로 구분되며 이 엔드포인트들은 원본/저장 데이터만 노출합니다.

ArtMesh `mesh_form` 행은 `opacity`(유한 네이티브 저장값, 또는 해당 선택자가 승인되지 않았거나 레거시 SDK 구현에 관측값이 없을 때 `null`)도 노출합니다. 알 수 없음(`null`)을 절대 `1`로 간주하지 않습니다. 저장된 Morph 값은 클램핑하거나 절대 일반 불투명도로 취급하지 않고 그대로 반환합니다. `ordinary_write_support` 행은 관측된 객체 종류에 대한 닫힌 `operationSelectors` 맵(`ART_MESH_POSITIONS`, `ART_MESH_DRAW_ORDERS`, `ART_MESH_VALUES`, `ART_MESH_VALUES_WITH_OPACITY`, `WARP_CONTROL_POINTS`, `ROTATION_FORMS`)을 포함합니다.

행은 네이티브 원본/폼/파라미터 GUID, 전체 축과 셀, 공유 참조, 기본 축 값, 부모 식별자를 보존합니다. 스냅샷 토큰은 요청 MCP 세션에 속하며 5분 후 만료됩니다. 제한: 16개 스냅샷, 스냅샷당 직렬화 행 4 MiB, 전체 직렬화 행 16 MiB, 투영 행 100,000개, 페이지당 512행/240 KiB. 히스토리나 문서가 변경되면 새 스냅샷이 필요합니다.

### 포즈 그리드 렌더링 및 크롭

`render.pose_grid`에 선택적 `expectedState`, `operationId`, `width`/`height`, `poses`, `timeBudgetMs`를 전달합니다. 각 포즈는 고유 레이블과 `{parameterId: value}` 또는 `[{parameterId, value}]` 형식의 `values`를 가집니다. 이 도구는 읽기 전용(`software.pose_evaluator`)으로 UI 스레드에서 불변 스냅샷 하나를 캡처해 오프-스레드에서 평가·래스터화하며 라이브 파라미터를 변경하거나 Undo 항목을 생성하지 않습니다. 제한: 9개 포즈, 6개 대상 파라미터, 총 1,048,576픽셀, 총 PNG 3 MiB, 결과 메타데이터 240 KiB, 계획/기준 메타데이터 128 KiB. `render.capture`와 `render.pose_grid` 모두 네이티브 래스터 픽셀(좌상단 원점) 기준의 선택적 `crop: {x, y, width, height}`를 지원합니다.

## ArtMesh 클리핑 마스크

네이티브 PSD 열기는 가져오기 버전 확인 창을 띄울 수 있으므로 활성 모델을 확인하기 전에 해당 창을 완료하십시오. `turboism.documents.read`를 새로 고치고 `turboism.documents.wait_ready`를 확인한 뒤 대상 `documentId`와 `modelId`를 일관되게 사용합니다. `turboism.authoring.masks.import_psd`를 `dryRun: true`, `overwritePolicy: "SKIP_EXISTING"`으로 미리 보고 `plannedCount`, `conflictCount`, `skippedCount` 및 페이지당 최대 64개 PSD 레이어 바인딩을 검토한 뒤, `dryRun: false`(오프셋 생략)로 전체 모델에 적용합니다.

`turboism.authoring.masks.read`로 최대 64개 대상 ID를 읽고(기본 탐색 최대 256개 고유 ArtMesh, 직접 검사는 `includeDependencies: false`), 개별 수정은 `turboism.authoring.masks.write`에 `replacements: [{objectId, maskIds, inverted}]`를 전달합니다. 빈 `maskIds` 목록은 마스크를 해제합니다. 확인된 그림자 레이어는 `turboism.authoring.properties.write`로 `colorComposition`을 `MULTIPLY`로, 발광 하이라이트는 `ADD`로 설정할 수 있습니다.

## 소스 수준 객체 속성

`authoring.properties.read`는 `kind`와 `objectId` 또는 `targets` 배열을 받으며 만료된 범위를 거부하기 위해 `documentId`와 `modelId`를 함께 전달합니다. `authoring.properties.write`는 최대 64개 대상을 지원하며 각 대상은 `kind`, `objectId`와 비어 있지 않은 `properties` 패치를 필요로 합니다. 두 디포머 종류 모두 `name`, `id`, `partId`, `parentDeformerId`, `opacity`, `multiplyColor`, `screenColor`를 지원하며 부모 디포머 분리는 `parentDeformerId: "[Root]"`를 사용합니다.

| 종류 | 인스펙터 필드 |
|---|---|
| `rotation_deformer` | `angle` 및 `baseAngle`(도 단위). 양수 `scale`은 현재 폼을 변경하며 피벗 좌표와 반전을 유지합니다. |
| `warp_deformer` | `columns` 및 `rows`는 변환 분할 수를 변경합니다. 리샘플링은 저장된 형태를 바꿀 수 있습니다. |
| `warp_deformer` | `bezierColumns` 및 `bezierRows`는 기존 핸들 그리드를 변경합니다. `bezierEditLevel` 2(기본) 또는 3을 선택하며 먼저 `bezierLevels`를 읽으십시오. |

`bezierEditType`은 Cubism 문서 간 전역 공유 설정이므로 변경 전 사용자 확인이 필요하며, 단일 Warp에 이 필드만 담아 최상위 `confirmGlobalSetting: true`로 전송합니다(문서 Undo로 복원 불가).

## 세션 파일 권한

`files.request_grant({operationId, mode, purpose, allowedExtensions})`는 인증된 변경 요청이 필요합니다. `mode`는 `READ` 또는 `WRITE`, `purpose`는 최대 200자 출력 가능 텍스트, 확장자 필터 1–8개가 필수입니다. SDK가 네이티브 파일 선택기와 권한 검사를 소유하며 원시 경로, 네이티브 핸들 또는 파일 콘텐츠는 수락·반환되지 않습니다. `files.grant_status({operationId})`로 승인 결과를 폴링해 세션/프로세스 전용 불투명 `grantId`를 획득합니다.

요청과 권한은 발급 후 5분 뒤 갱신 없이 만료됩니다. `files.revoke_grant({operationId})`, 세션 삭제 및 서버 종료는 브리지 권한을 무효화하고 네이티브 핸들을 해제합니다. 대기 중인 네이티브 선택기는 한 번에 하나만 허용되며 최대 128개 요청 ID가 퇴출 없이 유지됩니다.

## 승인된 모델 다른 이름으로 저장

`documents.save_as`는 `operationId`, `allowedExtensions: ["cmo3"]`로 제한된 동일 세션 `WRITE` `grantId`, `expectedState`(저장 저작 읽기에서 얻은 6필드 상태), `overwritePolicy: "REJECT_EXISTING"`을 받습니다. 권한 소비 전과 네이티브 디스패치 직전에 문서/모델/히스토리를 이중 검증합니다. 외부 파일시스템 부수 효과이므로 Undo할 수 없으며 `transaction.execute` 내에서 실행할 수 없습니다. 응답 유실 시 `documents.file_result({operationId})`로 조회합니다(최대 128개 작업 ID 유지). `EXECUTED`는 네이티브 `SAVE_AS` 반환을 기록하며 `persistenceVerified`와 `reopenVerified`는 `false`로 유지됩니다.

## 완전한 직사각형 아틀라스 작업

`turboism.atlas.read`는 검색된 `documentId`/`modelId`와 명시적 `maxTotalPixels`(1..67,108,864)를 받아 불투명 네이티브 대상을 5분간(서버당 최대 16개 스냅샷) 유지합니다. `turboism.atlas.plan`은 `SHELF_HEIGHT_DESCENDING` 정책, 등록된 서드파티 패킹 알고리즘(`ALGORITHM`), 또는 배치/페이지 패치(`EDIT`)로 쓰기 없이 적용 요청을 생성합니다. `turboism.atlas.apply`는 완전한 텍스처 아틀라스 레이아웃(선택적 `rotationDegrees`, `scale` 포함)을 적용하며 `turboism.transaction.execute` 내에서는 동기 실행(`transactionEligible: true`), 단독 호출 시 비동기 작업으로 동작합니다(`turboism.atlas.result`/`.cancel` 지원). `turboism.atlas.window`는 대화형 `add_page`, `delete_page`, `resize_page`도 지원합니다. 제한: 512개 이미지, 32페이지, 변당 8192픽셀, 총 외곽 정점 8192개, 240 KiB.

## 승인된 MOC 패키지

`turboism.export.moc.plan`은 `documentId`/`modelId`, `operationId`, `["zip"]` 필터로 제한된 동일 세션 `WRITE` `grantId`, `writePolicy: "REPLACE_AUTHORIZED_FILE"`, 모든 네이티브 내보내기 설정(선택적 `settings.targetFormat`, `settings.textureScale`, `settings.exportType`(기본 `SDK` 또는 `NIZIMA`), `settings.nizimaModelName`(기본 `model`), `settings.nizimaPreviewTextureScale` 포함) 및 예산(`maxMocBytes` 64..67,108,864, `maxArchiveBytes` 1..134,217,728, `maxTotalPixels` 1..33,554,432)을 검증하며, `NIZIMA` 모드에서는 저장된 `.cmo3` 가용성과 통합 듀얼 해상도 픽셀 예산을 함께 확인한 뒤 불변 `executeRequest`를 발급합니다(5분 유효, 최대 16개 유지). `turboism.export.moc.execute`는 Cubism 5.0.00–5.3.05 전반에서 공식 MOC 내보내기와 Core 검사를 수행해 ZIP을 원자적으로 기록합니다. 기본 `SDK` 단일 번들 모드(`export-manifest.json` 형식 `MOC_STATIC_PACKAGE`)는 변경 없이 `model.moc3`, `textures/texture_NN.png`, 정규화 `model.model3.json`(선택적 `.cdi3.json`, `.physics3.json`, `.userdata3.json`, `.pose3.json`, `expressions/<name>.exp3.json`, `HitAreas` 포함), `export-fidelity-report.json` 및 `export-manifest.json`을 출력합니다. `settings.exportType`이 `NIZIMA`이면 `settings.nizimaModelName`(기본 `model`)을 사용해 결정론적 3번들 아카이브(`export-manifest.json` 형식 `MOC_NIZIMA_PACKAGE`: 메인 `textureScale`의 `export.zip`, `settings.nizimaPreviewTextureScale`의 `preview.zip`, 저장된 `.cmo3`의 `original.zip`, `export-fidelity-report.json`, `export-manifest.json`)를 출력합니다.

### 파라미터 구조 읽기

`parameters.structure.read`는 유계 폴더(최대 128폴더, 512파라미터, 192 KiB), 실제 혼합 자식 순서, 정의, Combined 메타데이터 및 불투명 네이티브 파라미터 `guid`를 읽습니다.

### 탭 간 참조 모델링

1. 원본 모델을 열고 `documents.read({})`로 식별자를 확인합니다.
2. 네이티브 리그 전송이 필요하면 `templates.create`로 로컬 템플릿을 생성하기 전에 사용자에게 확인합니다.
3. `documents.set_reference({documentId, modelId, snapshotId})`로 원본을 고정하고 `referenceId`를 보관합니다.
4. `allowedExtensions: ["psd"]` READ 권한을 요청해 `documents.import_psd`로 대상 PSD를 가져옵니다.
5. `documents.wait_ready`로 새 문서 준비를 확인한 뒤 `reference.analyze`, `reference.match_parts`, `reference.compare`로 분석합니다.
6. `reference.transfer_parameters`(최대 128개), `reference.transfer_deformers`(디포머 1개), `reference.transfer_rigging`(최대 128개 명시적 1:1 매핑) 중 적합한 전송을 수행하고 검증 후 `documents.clear_reference`로 고정을 해제합니다.

### 문서 식별 정보

`documents.read({})`는 열린 문서가 없는 세션에서도 동작하며 경로가 없는 유계 프로젝트/문서/콘텐츠 식별 메타데이터와 활성 문서를 반환합니다(활성 모델 저작/히스토리 바인딩이 없을 때는 `null`). 이름은 사용자 표시 이름이며 원시 경로, 리소스 픽셀, 네이티브 핸들은 포함하지 않습니다. 제한: 최대 128개 문서, 128개 콘텐츠, 256개 연결, 192 KiB, 세션당 16개 스냅샷(5분 TTL).

### 승인된 CMO3 및 PSD 열기

`documents.open({operationId, grantId, documentSnapshotId})`는 `["cmo3"]`, `["can3"]` 또는 `["psd"]` READ 권한으로 문서를 열고 `documents.read`로 재검색하도록 `EXECUTED`를 반환합니다.

### Server-Sent Events (SSE), 리소스 구독 및 작업 대기

- **SSE 스트림(`GET /mcp`)**: `initialize` 및 `notifications/initialized` 완료 후 `Accept: text/event-stream`, `MCP-Session-Id`, `MCP-Protocol-Version` 헤더로 전용 유계 실행기 기반 SSE 스트림을 열 수 있습니다.
- **리소스 구독**: `initialize`는 `resources.subscribe: true`와 `resources.listChanged: true`를 광고합니다. `resources/subscribe`와 `resources/unsubscribe`는 Turboism SDK `EventBus`에 직접 연결되어 폴링 없이 `notifications/resources/updated` 및 `notifications/resources/list_changed`를 푸시합니다.
- **재생 커서 및 `EVENT_GAP`**: 각 세션은 단조 증가 시퀀스 ID가 부여된 유계 링 버퍼를 유지하며 `Last-Event-ID` 재연결 시 누락 이벤트를 순서대로 재생합니다. 커서가 보존 하한보다 뒤처진 경우 HTTP `409 Conflict`와 `code: "EVENT_GAP"`을 반환합니다.
- **비동기 작업 완료 및 `awaitTimeoutMs`**: 모든 비동기 작업 도메인은 종료 시 `notifications/turboism/job_completed`를 푸시하며 Cubism UI 스레드나 `McpHostWorkLane`을 차단하지 않는 유계 `awaitTimeoutMs`(`0..60000`) 대기를 지원합니다.
- **Stdio 브리지**: `TurboismMcpBridge`는 `notifications/initialized` 성공 후 자동으로 동반 `GET /mcp` SSE 리더를 열어 푸시된 JSON-RPC 알림을 stdout으로 전달합니다(`-Dturboism.mcp.bridge.sse=false`로 비활성화 가능).
