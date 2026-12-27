---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mcp
version: 0.68.40
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: mcp, automation, external-tools
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---
# Turboism MCP ìë²

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

ローカルのループバックインターフェース上で、変更系操作を Bearer トークンで保護した MCP Streamable HTTP サーバーを実行します（stdio ブリッジがトークンを自動供給）。

| 詳細 | 値 |
|---|---|
| 버전 | `0.68.40` |
| 플러그인 ID | `dev.turboism.plugin.mcp` |
| 공개 카탈로그 | 210 도구 · 24 리소스 · 2 템플릿 · 11 프롬프트 |
| Cubism 필요 여부 | 예 |
| 인터페이스 | `swing` |

## 기능 개요

- 型付きのドメインレベルのモデルオブジェクト、パラメーター、バインディング、履歴、Editor コマンドツールを公開します。
- アクティブなドキュメント、モデル、ワークスペース、Cubism Core、およびサニタイズ済みランタイム診断を JSON リソースとして公開します。
- 検査、診断、編集、復旧、および範囲を限定した Editor 自動化のためのワークフロープロンプトを提供します。
- ループバッククライアントのみを処理し、オリジン、本文サイズ、プロトコル、セッション、レートの制限を適用します。
- 認証情報を持たない stdio 起動記述子（実行中 JVM のランチャー、プラグインクラスパス、ブリッジメインクラス、状態ディレクトリ）をランタイム接続境界を通じて公開し、ACP プラグインなどの同梱コンシューマーがトークンを扱わずにエージェントをプリコンパイル済みブリッジへ接続できるようにします。

## 요구 사항 및 호환성

- **SDK API 範囲:** `[0.70.20,)`。
- **Cubism:** Turboism は現在、レビュー済みの正確な Editor アーティファクト `5.0.00` から `5.3.04` を受け入れます。ホスト向けリソースは、その公開 SDK 機能を利用できないとき、クローズドに失敗します。空の成功結果を捏造することはありません。
- **トランスポート:** プロトコル `2025-11-25` を使用する MCP Streamable HTTP。サポート対象の以前のプロトコルバージョンについては互換性ネゴシエーションを行います。
- **インターフェースモード:** `swing`。ローカル MCP 接続情報ウィンドウを提供します。
- **プラグイン依存関係:** 宣言されていません。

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

1. Turboism の公式リリースパッケージおよび **Plugin Management** を通じてプラグインをインストールし、有効化します。
2. **Turboism → MCP 接続** を開きます。このウィンドウには、現在のローカルアドレスと、範囲を限定したプロセス内の接続/リクエスト履歴が表示されます。
3. **stdio クライアント設定** の行をローカル MCP クライアントにコピーします（推奨）。または HTTP アドレスを直接 HTTP クライアントへコピーします。デフォルトは `http://127.0.0.1:43123/mcp` です。stdio クライアントはトークンを意識しません。直接 HTTP クライアントは、変更系ツール呼び出しとセッション終了に `Authorization: Bearer <トークン>`（プラグイン状態ディレクトリ内 `mcp.token` の内容）が必要です。
4. 接続を診断するときはウィンドウを開いたままにし、**更新**で最新履歴を読み込みます。
5. プログラムから利用するローカルコンシューマーは、引き続きユーザー単位のプラグイン状態ディレクトリにある所有者保護済み `mcp-connection.json` を読み取れます。
6. `initialize` を完了し、`MCP-Session-Id` を保持して `notifications/initialized` を送信し、以降のリクエストにはネゴシエート済みのプロトコルバージョンを含めます。

サーバーはループバックにのみバインドされ、接続ファイルは引き続き所有者権限で保護されます。表示履歴には MCP セッション ID は含まれず、プロセス終了時に破棄されます。

## 사용 방법

**Turboism → MCP 接続** に表示される設定でローカルクライアントを接続します。stdio ブリッジ経由なら追加の認証設定は不要です。

### 一般的なコーディングエージェント

**Claude Code**

```bash
claude mcp add --transport http turboism \
  http://127.0.0.1:43123/mcp
```

同等の Claude Code JSON 設定：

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

次を追加します。

```toml
[mcp_servers.turboism]
url = "http://127.0.0.1:43123/mcp"
```

### 公開 MCP カタログ

#### ツール

| ツール | 目的 |
|---|---|
| `turboism.model_objects.read` | アクティブなモデルオブジェクトと書き込み前 CAS 用の `state` を読み取ります。 |
| `turboism.model_objects.write` | `expectedState` CAS 検証付きで順序付けられた作成、名前変更、再親子付け、削除操作を適用します。 |
| `turboism.parameters.write` | `expectedState` CAS 検証付きで型付きパラメーター値およびグループ操作を適用します。 |
| `turboism.parameters.update_definition` | `expectedState` CAS 検証付きで既存パラメーター定義を更新します。 |
| `turboism.parameter_bindings.write` | `expectedState` CAS 検証付きで型付きパラメーターバインディング操作とネイティブのアトミック転送を適用します。 |
| `turboism.glues.read` | 正確なバージョンでルーティングされた Glue の編集状態を一覧または取得します。 |
| `turboism.glues.write` | ネイティブ Undo 対応の Glue 変更を 1 件適用します。 |
| `turboism.textures.read` | 件数を制限したテクスチャライブラリのメタデータと現在の状態を読み取ります。 |
| `turboism.textures.write` | 状態を検証し、独立したネイティブ Undo に対応するテクスチャ操作を 1 件実行します。 |
| `turboism.history.read` | 不変のネイティブ Undo 履歴スナップショットを読み取ります。 |
| `turboism.history.undo` | 世代、リビジョン、および任意の項目 ID を使って安全に Undo します。 |
| `turboism.history.redo` | 世代、リビジョン、および任意の項目 ID を使って安全に Redo します。 |
| `turboism.transaction.execute` | 対象の読み取りと Undo 対応書き込みを 1 つの編集トランザクションにまとめます。 |
| `turboism.capabilities.read` | 操作効果、バージョン対応、トランザクション適格性、SDK カバレッジを読み取ります。 |
| `turboism.editor_commands.execute` | 検出可能な直接 Editor コマンドと型付き非ファイル Editor コマンドを実行します。 |
| `turboism.templates.list` | 호스트 라이브러리의 로컬 및 공식 Cubism 모델 템플릿 목록을 조회합니다(Cubism `5.1.00+`). |
| `turboism.templates.create` | 활성 모델링 문서를 대화 상자 없이 로컬 Cubism 모델 템플릿으로 저장합니다(Cubism `5.1.00+`). |
| `turboism.templates.import` | 사용자가 승인한 `.cmo3` 파일 권한을 로컬 모델 템플릿 라이브러리로 가져옵니다(Cubism `5.1.00+`). |
| `turboism.templates.delete` | `templateId`로 로컬 사용자 모델 템플릿을 삭제합니다(공식 템플릿은 읽기 전용, Cubism `5.1.00+`). |
| `turboism.templates.preview` | 템플릿의 ArtMesh, 디포머, 파라미터를 검사하고 모델을 변경하지 않고 자동 매핑을 미리 봅니다(Cubism `5.1.00+`). |
| `turboism.templates.apply` | 단일 네이티브 Undo 그룹으로 Cubism 모델 템플릿을 활성 모델링 문서에 적용합니다(Cubism `5.1.00+`). |
| `turboism.export.preflight` | 부작용 없이 `moc3`, 텍스처, `motion3`, `exp3`, `pose3`, `userdata3`, `fade`, `cdi3`, `model3`, `physics3` 다단계 내보내기 사전 점검을 실행합니다. |
| `turboism.external_app.read` | Cubism `5.1.00+` 외부 애플리케이션 WebSocket 서버 상태, 활성 세션 및 승인된 클라이언트 항목을 조회합니다(토큰 마스킹됨). |
| `turboism.external_app.write` | Cubism `5.1.00+` 외부 애플리케이션 WebSocket 서버를 시작·중지·재시작하고 클라이언트 승인 항목을 관리합니다. |
| `turboism.ow.hit_areas` | OWViewer에서 네이티브 HitArea 항목을 조회·검사·생성·이름 변경·재바인딩·삭제합니다. |
| `turboism.ow.motions` | OWViewer에서 `.motion3.json` 모션과 UserData 이벤트를 조회·가져오기(파일 권한)·그룹화·설정·미리보기합니다. |
| `turboism.ow.user_data` | OWViewer에서 `.userdata3.json` 항목을 조회하거나 권한을 통해 가져오기/언로드합니다. |
| `turboism.ow.model_settings` | OWViewer에서 모델·파트·텍스처 설정을 읽고 업데이트하며 실시간 물리 스텝을 평가합니다. |
| `turboism.ow.preview` | OWViewer 카메라 배율, 프레이밍, 중앙 정렬, 배경색, 반투명 모드 및 목표 FPS를 제어합니다. |
| `turboism.ow.project` | `OWData_Project` 상태를 조회·갱신하고 헤드리스 저장 또는 권한 기반 다른 이름으로 저장을 실행합니다. |
| `turboism.ow.diagnostics` | OWViewer에서 모델 통계 및 Cubism `5.3.00+` 렌더 순서 스냅샷을 조회합니다. |
| `turboism.animation.keyframe.batch_write` | 단일 네이티브 Undo 단계에서 애니메이션 키프레임, 커브 및 속성을 일괄 기록합니다. |

最初の書き込み前にバッチ全体の入力 Schema を検証します。後続要素の形式が不正な場合、先行要素も実行しません。形式が正しいバッチでも実行時エラーによって部分成功することはありますが、完了済みの結果は保持し、`stopOnError` に従って後続処理を止めます。単一のネイティブ操作がアトミックでも、MCP バッチ全体がトランザクションになるわけではありません。

##### 書き込み結果と反転操作の移行

確定したパラメーター書き込みの `outcome`、`retryable: false`、識別子は後続の読み戻し失敗でも保持されます。詳細の読み戻し失敗は `APPLIED_WITH_READBACK_WARNING` です。最後の任意スナップショットが取得できない場合、`parameters` は `null` となり、`parameterSnapshotWarning` が理由を示します。完了済みの `results` は失われません。読み戻しだけが失敗した確定済みの書き込みを再試行しないでください。

曖昧なバインディング操作 `invert` は書き込み前に拒否します。対象の**すべての通常キーフォーム・バインディング**を明示的に反転するには、次を使用します。

```json
{
  "operations": [{
    "operation": "invert_all_bindings",
    "scope": "all_target_bindings",
    "targets": [{"type": "art_mesh", "id": "ArtMesh1"}]
  }]
}
```

単一パラメーターの反転ではなく、ブレンドシェイプのバインディングも反転しません。結果には範囲と影響するパラメーター ID が含まれ、読み戻し成功時には該当する通常バインディングも含まれます。この操作では `parameterId` を受け付けません。単一パラメーターの反転には別の検証済み Provider 契約が必要です。

3 つの `*.apply` は引き続き `transactionEligible: false` であり、`turboism.transaction.execute` はトランザクション開始前に拒否します。個々のネイティブ操作に Undo がないという意味ではありません。`turboism.capabilities.read` で例外を確認できます。カバレッジ台帳はモデルオブジェクト、パラメーター、バインディング、テクスチャを含む明示された 13 型を対象とし、SDK 全体の網羅を保証しません。`MCP_LEGACY_WRITE` は公開済みの旧式書き込みを示し、グループ化トランザクションの検証完了を意味しません。追加行の空の `supportedVersions` は台帳が厳密なバージョン保証を行わないことを示し、実行時には Provider の准入判定が適用されます。

#### テクスチャライブラリの編集

`turboism.textures.read` を `{"operation":"list"}` で呼び出し、返された **`state` オブジェクト** をそのまま書き込みの `expectedState` に渡します。別の `stateToken` 文字列は読み取りの関連付け用であり、書き込みの前提条件や認可トークンではありません。書き込みや Undo／Redo の後は状態を再取得してください。ネイティブ履歴が利用できない場合、書き込みを拒否します。

正確な対象バージョンは `5.2.03 / 5.3.00–5.3.04` です。操作は `add_model_image_group`（`name`）、`remove_model_image`（`id`）、`add_texture_atlas`（`name`、`widthPixels`、`heightPixels`）、`remove_texture_atlas`（`id`）、`remove_raw_image`（`id`）です。すべての削除には明示的な `confirmDelete: true` が必要です。モデル画像グループは名前で識別し、架空の GUID は作成しません。同名グループの作成は変更前に拒否します。

名前と ID は 256 Unicode コードポイント以内、アトラスの各辺は 1–16384 ピクセルです。読み取りは各トップレベル集合を 1024 件、入れ子のモデル画像の合計を 1024 件に制限し、超過時には黙って省略せずエラーを返します。確定した書き込み後の読み戻し失敗では識別子を保持し、`APPLIED_WITH_READBACK_WARNING` と `postState: null` を返します。結果を証明できないネイティブ例外は `OUTCOME_UNKNOWN` であり、`NOT_APPLIED` と誤って報告せず、自動再試行も促しません。ホスト例外中のパスは公開しません。

これらの操作は個別のネイティブ Undo に対応しますが、`transactionEligible` は `false` のままです。台帳の `MCP_WRITE_STANDALONE_UNDO` はグループ化トランザクションの子操作と区別します。生画像の削除は指定された画像とその入力接続のみを処理し、モデル画像、ArtMesh、アトラスを保持します。5.2 ではネイティブ Undo 操作を組み合わせ、削除ダイアログは呼び出しません。

これはライブラリの追加・削除機能であり、ピクセルのアップロード、任意ファイルの入出力、MCP 経由のアトラス配置ではありません。バージョンメタデータはアダプターとテストの対象を示します。実機検証は別に記録され、注釈や単体テストから実機での成功を推測することはできません。

#### リソース

| リソース URI | 目的 |
|---|---|
| `turboism://active/document` | アクティブなプロジェクト、ドキュメント、モデル、選択状態、ワークスペース、テーマのスナップショット。 |
| `turboism://active/model/overview` | コンパクトなアクティブモデルおよび選択状態の概要。 |
| `turboism://active/model/hierarchy` | アクティブなモデルオブジェクト階層。 |
| `turboism://active/model/clip-masks` | アクティブモデルの ArtMesh クリッピングマスクレコード。 |
| `turboism://active/model/parameters` | 実際のアクティブモデルパラメーター状態。 |
| `turboism://active/model/statistics` | 構造、ジオメトリー、テクスチャ、マスク、および任意のオフスクリーン数。 |
| `turboism://active/model/textures` | パスやバイトを含まない、生画像、モデル画像グループ、テクスチャアトラスのメタデータ。 |
| `turboism://active/model/parameter-bindings` | アクティブモデルの集約済みパラメーターバインディング状態。 |
| `turboism://active/document/history` | ネイティブ Undo の可用性、項目、世代、リビジョン、位置。 |
| `turboism://environment/cubism-core` | 受け入れられた Cubism Core バージョンと公開機能フラグ。 |
| `turboism://environment/workspace` | 現在および利用可能なワークスペースと型付き可用性。 |
| `turboism://environment/workspace/layout` | 型付き可用性を備えた順序付き読み取り専用ドックレイアウトツリー。 |
| `turboism://environment/diagnostics` | 範囲が限定され、パスが伏せられた Turboism 起動診断問題。 |
| `turboism://environment/runtime-diagnostics` | 最近の、範囲が限定されサニタイズ済みの MCP ランタイム結果。 |
| `turboism://host/editor-commands` | 現在利用できる対応 Editor コマンドと型付きリクエストスキーマ。 |
| `turboism://external-app/status` | Cubism 5.1.00+ 외부 애플리케이션 WebSocket 서버 실시간 상태, 활성 세션 및 승인된 클라이언트 요약(토큰 마스킹됨). |

リソースはある時点のスナップショットです。サーバーは現在、サブスクリプションまたはリソース更新通知を宣言していません。

ワークスペースおよびレイアウトリソースは、診断コードとともに `availability: "UNAVAILABLE"` を正常に返す場合があります。これは型付きホスト状態であり、権限拒否（`-32001`）、リソース不在（`-32002`）、未対応の機能（`-32003`）、タイムアウト（`-32004`）、キャンセル（`-32800`）に対する JSON-RPC エラーとは異なります。

#### リソーステンプレート

- `turboism://active/model/parameters/{parameterId}`
- `turboism://active/model/parameters/{parameterId}/bindings`

#### プロンプト

- `inspect_active_document`
- `edit_model_structure`
- `normalize_parameters`
- `repair_parameter_bindings`
- `recover_document_history`
- `run_editor_command`
- `diagnose_environment`
- `inspect_model_diagnostics`

プロンプトは引数を受け付けません。2 つの診断プロンプトは、変更操作を明示的に禁止します。

## 기능

### 宣言された機能

| 機能 | ユーザーへの効果 |
|---|---|
| `mcp.streamable-http` | 数値ループバック上でトークン保護された MCP Streamable HTTP を提供します（変更系操作は Bearer 必須）。 |
| `mcp.tools` | 210개의 타입화된 도구 워크플로우를 제공합니다. |
| `mcp.resources` | 静的およびテンプレート化された JSON リソースを公開します。 |
| `mcp.prompts` | ユーザー制御のワークフロープロンプトを公開します。 |
| `cubism.workspace.read` | 型付きワークスペース状態とドックレイアウトのスナップショットを読み取ります。 |
| `cubism.model.objects.read` | 対応するモデルオブジェクトを検査します。 |
| `cubism.model.objects.write` | 対応するモデルオブジェクトを作成、名前変更、再親子付け、削除します。 |
| `cubism.parameter.read` | アクティブモデルのパラメーターを読み取ります。 |
| `cubism.parameter.write` | 型付きパラメーター値および定義操作を適用します。 |
| `cubism.parameter-bindings.read` | パラメーターバインディングを読み取ります。 |
| `cubism.parameter-bindings.write` | 型付きバインディング操作とネイティブのアトミック転送を適用します。 |
| `cubism.editor-history.read` | ネイティブ Undo 履歴を読み取ります。 |
| `cubism.editor-history.move` | 世代およびリビジョンガードを使ってネイティブ Undo 履歴を移動します。 |
| `cubism.editor-commands.execute` | 範囲が限定された、対応する Editor コマンド画面を実行します。 |

## 권한

| 権限 | スコープ | 要求する理由 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 폴링 없이 모델이나 활성 문서가 변경될 때 열린 MCP 드래프트 세션을 즉시 무효화하도록 히스토리 및 프로젝트 문서 수명 주기 이벤트를 구독합니다. |
| `turboism.cubism.model.observe` | `application` | Undo, Redo 또는 모델 편집이 발생할 때 열린 MCP 드래프트 세션을 무효화하도록 히스토리 수명 주기 이벤트를 수신합니다. |
| `turboism.cubism.model.read` | `application` | アクティブなモデルオブジェクト、Core メタデータ、統計、テクスチャメタデータを読み取ります。 |
| `turboism.cubism.parameter.read` | `application` | ツール面でのパラメーター読み取り意図を宣言します。実際のパラメーター読み取りは実行時に上記のモデル読み取り権限によって強制されます。 |
| `turboism.cubism.project.read` | `application` | アクティブなプロジェクト、ワークスペース、レイアウト、テーマ状態を読み取ります。 |
| `turboism.cubism.model.write` | `application` | 型付きのモデル、パラメーター、バインディング、履歴、モデル設定の書き込みを適用します。 |
| `turboism.cubism.edit` | `application` | MCP를 통해 요청된 네이티브 Undo 기반 변형 경로 및 스키닝 편집을 실행합니다. |
| `turboism.ui.file-chooser.request` | `application` | 세션 파일 권한을 발급하기 전에 파일 선택기에서 사용자 승인을 요청합니다. |
| `turboism.file.read` | `application` | loopback エンドポイントを公開する前に MCP 接続ファイルのメタデータ（存在、所有者、シンボリックリンク検査）を検証します。 |
| `turboism.file.write` | `application` | 直接 Editor `SAVE` コマンドを許可し、MCP 状態ディレクトリに所有者専用の loopback 接続ファイルを書き込みます。 |
| `turboism.network.fetch` | `application` | 型付きの外部アプリケーション設定コマンドを許可し、Origin 保護付きの loopback HTTP トランスポートをバインドします。 |
| `turboism.process.run` | `application` | 型付きの外部アプリケーション設定コマンドを許可します。 |
| `turboism.mcp.connection.publish` | `application` | 権限が承認された自動化プラグインに、ループバックエンドポイントをプロセス内ランタイム交換経由で公開します。 |
| `turboism.action.register` | `application` | ローカルの MCP 接続ウィンドウを開くアクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューに **MCP 接続** を追加します。 |

診断拡張によって `host.unsafe`、パフォーマンス、ファイル読み取り、設定、イベント、UI 変更の権限が追加されることはありません。

## 개인정보 및 데이터

### 네트워크

サーバーは `127.0.0.1` でのみ待ち受けます。リクエストの `Host` ヘッダーはループバック（`127.0.0.1`、`localhost`、または `[::1]`、任意で `:port` 付き）を指す必要があり、受け入れ可能なループバックオリジン、MCP プロトコルとセッション、1 MiB 以下の本文、および設定済みのレート制限が必要です。変更系ツール呼び出しとセッション終了にはさらに `Authorization: Bearer <トークン>`（`mcp.token` の内容）が必要で、読み取り専用メソッドには認証は不要です。システムプロパティ `turboism.mcp.requireAuthForRead=true` を設定すると、読み取り系を含むすべての `tools/call`、`resources/read`、および初期化後のディスカバリーメソッド（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list`、`prompts/get`）に Bearer 認証が必須になります。リモートアクセス用には設計されていません。

### 로컬 데이터

プラグインは、接続メタデータ、ユーザー単位の Bearer トークン、stdio ブリッジソースのみをプラグイン状態ストレージへ所有者権限で書き込みます。POSIX システムでは、所有者のみの権限を設定しようとします。診断およびモデルリソースは、生のファイルシステムパス、ネイティブホストオブジェクト、画像バイトを公開しません。

`turboism://environment/diagnostics` は `DiagnosticReport.Problem.path()` を省略し、問題リストを制限し、メッセージを 1 行に変換し、メッセージ長を上限設定し、Unix パス、Windows パス、`file:` URI を伏せます。

### 원격 측정ー

このプラグインからテレメトリーが送信されることはありません。プラグイン ID を付して、プラグインのライフサイクルおよび障害の記録が Turboism のセッションログと Cubism のホストログに表示される場合があります。

## 상태 및 제한 사항

- **ステータス:** プレビュー。
- 安定したデフォルトポートは `43123` です。`turboism.mcp.port=0` を明示的に設定した場合のみエフェメラルポートを選択します。`turboism.mcp.requestsPerMinute` は高度なレート制限システムプロパティです。`turboism.mcp.requireAuthForRead`（`true`/`false`、デフォルト `false`）を設定すると、読み取り系 `tools/call`、`resources/read`、およびディスカバリーメソッド（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list`、`prompts/get`）にも Bearer トークンが必須になります。
- GET SSE、リソースサブスクリプション、リスト変更通知、進行状況通知、MCP Tasks は実装されていません。
- ワークスペース切り替えおよびデフォルトレイアウトの変更は、ランタイムが現在 `turboism.host.unsafe` でそれらをゲートしているため、意図的に利用不可です。
- 핸들 기반 `EditorFileCommandRequest` 워크플로우(`.cmo3`/`.can3` 열기, PSD 가져오기, 다른 이름으로 저장, CSV 입출력, 템플릿 입출력, 물리 설정 내보내기, 번들 범위 쓰기 권한을 통한 임베디드 MOC3 내보내기, 애니메이션 씬 가져오기, 모션 내보내기, 모델 교체)는 원시 파일 경로를 받지 않고 `turboism.files.request_grant`의 일회성 `UserFileHandle` 권한을 사용하는 전용 `turboism.documents.*` 도구로 제공됩니다. 외부 파일 부수 효과는 Undo할 수 없으며 네이티브 `EXECUTED`는 디스크 영속성이나 재오픈 증명이 아닙니다.
- 汎用 SDK 呼び出し、リフレクション、任意のネイティブメンバー、シェル実行、生のパス、ダイアログ自動化、ライフサイクル登録 API は公開されません。
- 성능 샘플링, 캔버스/프로필, 텍스처 픽셀 입력, 스크린샷, 바이너리 리소스는 별도의 권한과 정확한 호스트 검증 요건을 갖는 향후 기능으로 남아 있습니다. 텍스처 라이브러리 CRUD, 물리 프리셋/시뮬레이션, 애니메이션 편집/내보내기, 아틀라스 배치 계획/적용은 위의 타입화된 도구로 제공됩니다.
- 削除は破壊的です。デフォルトでは参照されているオブジェクトを拒否します。カスケードは明示的に要求する必要があります。

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| MCP クライアントが接続できない | **Turboism → MCP 接続** を開き、プロセスが実行中であることを確認し、表示された正確なループバックアドレスを使用します。ポート `43123` が使用中なら、競合プロセスを停止するか明示的な高度なポート設定を使います。 |
| リクエストがディスパッチ前に拒否される | メソッド、オリジン、セッション、MCP プロトコルバージョン、本文サイズ、コンテンツタイプ、レート制限を確認します。 |
| リソースが `UNAVAILABLE` を返す | アクティブなドキュメント/モデル状態と正確なホスト機能の受け入れを確認してください。空の成功値として扱わないでください。 |
| リソースが権限拒否を返す | プラグインディスクリプターの許可と、上記で指定した特定のランタイム権限を確認します。 |

## 변경 이력

### 0.68.40

- `PartPackageService`와 `UserFileAccessService` 파일 권한을 기반으로 하는 대화 상자 없는 `.cmp3` Cubism 파츠 패키지 검사·내보내기·가져오기 도구(`turboism.documents.inspect_part_package`, `turboism.documents.export_part_package`, `turboism.documents.import_part_package`)를 추가했습니다.

### 0.68.39

- `turboism.parameter_controller.read` 및 `turboism.parameter_controller.write`를 확장하여 4가지 평가 모드(`SINGLE_POINT_POSITION`, `DIRECTION`, `AIM`, `AREA_POSITION`), 접촉 클램프 플래그(`enablePreStartContact`, `enablePostEndContact`), 크로스 트랙 `targetTrackGuid`, 마커 `pointColor`, 그리고 Cubism 5.3+ `selectLock`을 지원합니다.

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
- BlendShape, Parameter Interpolation, Rotate3D, AutoYure, AutoFace, Parameter Controller MCP 도메인 전반의 공용 프리미티브와 Wave 1 네이티브 확장 도구 지원을 통합하고, `McpParameterInterpolationDomain`의 활성 모델 없음 및 예산 초과 오류를 `NO_ACTIVE_MODEL`과 `BUDGET_EXCEEDED`로 정렬했습니다.

### 0.68.30

- 네이티브 3D 회전(`turboism.rotate_3d.read`, `turboism.rotate_3d.apply`, Cubism 5.1.00–5.3.05), 파라미터 컨트롤러(`turboism.parameter_controller.read`, `turboism.parameter_controller.apply`, Cubism 5.2.00–5.3.05), 얼굴 모션 자동 생성(`turboism.auto_face.status`, `turboism.auto_face.apply`, Cubism 5.0.00–5.3.05) 도메인을 추가하고 `expectedState` 낙관적 동시성 토큰 및 독립 실행형 네이티브 Undo 리드백을 지원합니다.

### 0.68.29

- Cubism Editor 5.0.00–5.3.05용 눈 깜빡임 및 립싱크 효과 파라미터 그룹 도구(`turboism.effect_parameter_groups.read`, `turboism.effect_parameter_groups.apply`)를 추가했으며 UI 팔레트 파라미터 폴더와 구분됩니다.
- Cubism Editor 5.1.00–5.3.05용 MotionSync 설정 조회, Undo 지원 교체 및 비대화형 프로그래밍 WAV 베이크 도구(`turboism.motion_sync.read`, `turboism.motion_sync.apply`)를 추가했습니다.
- Glue 정점 가중치 편집(`turboism.glues.read` 조회 및 `turboism.glues.write`의 `set_vertex_bindings`)과 `turboism.parameter_bindings.write`의 트랜잭션 `GLUE` 파라미터 바인딩 대상을 추가했습니다.
- `turboism.authoring.blend_shapes.read`/`.apply`에 `delete_key`, `unbind`, `move_key`, `drawOrder`, `multiplyColor`, `screenColor` 모프 편집 지원을 추가했습니다.
- `turboism.authoring.properties.read`/`.write`에 Cubism 5.3 Part 속성 읽기/쓰기(`alphaComposition`, `multiplyColor`, `screenColor`, `maskIds`, `defaultOrder`, `shortName`, `editColor`, `sketch`)와 `Drawable#setAlphaComposition` 지원을 추가했습니다.
- `turboism.authoring.masks.read`/`.write`에 선택적 `kind` 선택자(기본값 `art_mesh`, `part` 지원)를 추가하여 Cubism 5.3 Part 클리핑 마스크 및 `invertClippingMask` 일괄 업데이트를 지원합니다.
- 무상태 `turboism.authoring.mirror.*` 도메인(`warp`, `inspect`, `apply`, `art_mesh.read`, `art_mesh.control`)을 추가하고, `McpSdkCoverageGuardTest`가 전체 공개 `dev.turboism.sdk.cubism` 인터페이스를 자동 스캔하도록 업그레이드했습니다.
- `turboism.export.moc.*`를 Cubism 5.0.00–5.3.05로 확장하고 `settings.targetFormat` 및 정규화된 네이티브 `model3.json` 출력을 지원하며 `McpRegisteredTool` 등록 일관성 검증을 강화했습니다.
- 12개의 핸들 기반 `turboism.documents.*` 워크플로우 도구(CSV 입출력, 템플릿, 물리/모션/임베디드 MOC3 내보내기, 애니메이션 씬 가져오기, 모델 교체), `turboism.documents.open`의 `.can3` 지원, `turboism.files.request_grant`의 `bundleScoped` 권한을 추가했습니다.
- `turboism.animation.*` 및 `turboism.export.animation.*` 게이트를 Cubism 5.0.00–5.3.05로 정렬하고 `RuntimeAnimationExporter` 일관성과 새 타임라인 작성 작업(`addTrack`, `addChildTrack`, `setTrackUserDataEvent`, `removeTrackUserDataEvent`, `setAttributeProperties`)을 추가했습니다.

### 0.68.2

- 프레임워크 스케줄러로 창을 정리하고 비활성화 또는 재활성화 후 오래된 창 열기 작업을 차단합니다.

### 0.68.1

- 플러그인이 실제로 사용하는 SDK 멤버에 맞춰 최소 Turboism API를 [0.70.20,)으로 올렸습니다.

### 0.1.0

- 초회 릴리스.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** 프로젝트 라이선스
- **플러그인 ID:** `dev.turboism.plugin.mcp`
