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

# Turboism MCP サーバー

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

ローカルのループバックインターフェース上で、変更系操作を Bearer トークンで保護した MCP Streamable HTTP サーバーを実行します（stdio ブリッジがトークンを自動供給）。

| 詳細 | 値 |
|---|---|
| バージョン | `0.68.64` |
| プラグイン ID | `dev.turboism.plugin.mcp` |
| 公開カタログ | 248 ツール · 27 リソース · 2 テンプレート · 11 プロンプト |
| Cubism が必要 | はい |
| インターフェース | `swing` |

## 機能概要

- 型付きのドメインレベルのモデルオブジェクト、パラメーター、バインディング、履歴、Editor コマンドツールを公開します。
- アクティブなドキュメント、モデル、ワークスペース、Cubism Core、およびサニタイズ済みランタイム診断を JSON リソースとして公開します。
- 検査、診断、編集、復旧、および範囲を限定した Editor 自動化のためのワークフロープロンプトを提供します。
- ループバッククライアントのみを処理し、オリジン、本文サイズ、プロトコル、セッション、レートの制限を適用します。
- 認証情報を持たない stdio 起動記述子（実行中 JVM のランチャー、プラグインクラスパス、ブリッジメインクラス、状態ディレクトリ）をランタイム接続境界を通じて公開し、ACP プラグインなどの同梱コンシューマーがトークンを扱わずにエージェントをプリコンパイル済みブリッジへ接続できるようにします。

## 要件と互換性

- **SDK API 範囲:** `[0.70.20,)`。
- **Cubism:** Turboism は現在、下記の互換性ブロックに記載されたレビュー済みの正確な Editor アーティファクトを受け入れます。ホスト向けリソースは、その公開 SDK 機能を利用できないとき、クローズドに失敗します。空の成功結果を捏造することはありません。
- **トランスポート:** プロトコル `2025-11-25` を使用する MCP Streamable HTTP。サポート対象の以前のプロトコルバージョンについては互換性ネゴシエーションを行います。
- **インターフェースモード:** `swing`。ローカル MCP 接続情報ウィンドウを提供します。
- **プラグイン依存関係:** 宣言されていません。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.3.05。
- アルファ合成（ブレンドモード） のみ 5.3.00–5.3.05（[Cubism 5.3.00 でBlend modes (independent RGB & Alpha composition)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 描画オブジェクトアルファ合成書き込み のみ 5.3.00–5.3.05（[Cubism 5.3.00 でBlend modes (independent RGB & Alpha composition)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- パーツクリッピングマスク ID のみ 5.3.00–5.3.05（[Cubism 5.3.00 でPart offscreen drawing (part opacity and clipping masks)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- パーツアルファ合成書き込み のみ 5.3.00–5.3.05（[Cubism 5.3.00 でBlend modes (independent RGB & Alpha composition)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- パーツクリッピングマスク書き込み のみ 5.3.00–5.3.05（[Cubism 5.3.00 でPart offscreen drawing (part opacity and clipping masks)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- パーツ不透明度書き込み のみ 5.3.00–5.3.05（[Cubism 5.3.00 でPart offscreen drawing (part opacity and clipping masks)を追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history/)）
- 自動揺れ 対象外 5.0.00–5.0.06（[Cubism 5.1.00 でAuto sway (Yure) generationを追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 自動揺れバインド 対象外 5.0.00–5.0.06（[Cubism 5.1.00 でAuto sway (Yure) generationを追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 自動揺れ設定 対象外 5.0.00–5.0.06（[Cubism 5.1.00 でAuto sway (Yure) generationを追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
- 揺れ変形設定 対象外 5.0.00–5.0.06（[Cubism 5.1.00 でAuto sway (Yure) generationを追加](https://docs.live2d.com/zh-CHS/cubism-editor-manual/updates-history5-1/)）
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

1. Turboism の公式リリースパッケージ、**プラグインマーケット**、または **Plugin Management** を通じてプラグインをインストールし、有効化します。
2. **Turboism → MCP 接続** を開きます。このウィンドウには、現在のローカルアドレスと、範囲を限定したプロセス内の接続/リクエスト履歴が表示されます。
3. **stdio クライアント設定** の行をローカル MCP クライアントにコピーします（推奨）。または HTTP アドレスを直接 HTTP クライアントへ、**エージェント向けプロンプト** をクライアントを自身で設定するエージェントへコピーします。既定の優先アドレスは `http://127.0.0.1:43123/mcp` です。ポートが使用中（例：複数の Cubism インスタンスを同時起動している場合）は、自動的に次の空きループバックポートへフォールバックします（プラグイン設定または `-Dturboism.mcp.autoPortFallback=true|false`、`-Dturboism.mcp.maxPortProbeCount=64` で制御可能）。stdio クライアントはトークンを意識しません。直接 HTTP クライアントは、変更系ツール呼び出しとセッション終了に `Authorization: Bearer <トークン>`（プラグイン状態ディレクトリ内 `mcp.token` の内容）が必要です。
4. 接続を診断するときはウィンドウを開いたままにし、**更新**で最新履歴を読み込みます。
5. プログラムから利用するローカルコンシューマーは、ユーザー単位のプラグイン状態ディレクトリにあるインスタンス登録ファイル `instances/<instanceId>.json` または所有者保護済み `mcp-connection.json` を読み取れます。複数インスタンス稼働時、`TurboismMcpBridge` は `--list-instances`、`--instance <id|pid>`（`TURBOISM_MCP_INSTANCE`）、`--project <名前|パス|documentId>`（`TURBOISM_MCP_PROJECT`）、`--endpoint <ループバック URL>`（`TURBOISM_MCP_ENDPOINT`）に対応し、未指定時は最も最近アクティブだった生存インスタンスへ接続します。
6. `initialize` を完了し、`MCP-Session-Id` を保持して `notifications/initialized` を送信し、以降のリクエストにはネゴシエート済みのプロトコルバージョンを含めます。

サーバーはループバックにのみバインドされ、接続ファイルは引き続き所有者権限で保護されます。表示履歴には MCP セッション ID は含まれず、プロセス終了時に破棄されます。

## 使い方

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

**Mistral Vibe CLI**

1. MCP 接続ウィンドウを開き、**Mistral Vibe** を選択します。
2. ツールスコープを選択し、TOML スニペットをコピーします。
3. スニペットを `~/.vibe/config.toml` に追加し、既存の `turboism` サーバーエントリがあれば置き換えます。
4. `PATH` に JDK が含まれる環境で Vibe を再起動します。

stdio ブリッジはトークンをローカルで読み取るため、スニペットに認証情報は含まれません。
Turboism ACP プラグインは Vibe の起動時にブリッジを自動的に接続します。

### オフラインヘルプとカタログ探索

プラグイン起動時、状態ディレクトリの `TurboismMcpBridge.java` と同じ場所に `help-catalog.json` がアトミックに公開されます。外部エージェントは Cubism を起動せずネットワーク接続なしで、ドメイン・操作スキーマ・同梱ガイドをオフライン参照できます。

```bash
java <plugin-state-dir>/TurboismMcpBridge.java help domains --output json
java <plugin-state-dir>/TurboismMcpBridge.java help domain blend_shapes --output json
java <plugin-state-dir>/TurboismMcpBridge.java help operation turboism.blend_shapes.write --output json
java <plugin-state-dir>/TurboismMcpBridge.java help search "blend shape" --limit 10 --output json
java <plugin-state-dir>/TurboismMcpBridge.java help guide modeling-reference --section "Workflow" --output text
```

主なオプションは `--output json|text`、`--scope read_only|modeling|animation|authoring|all`、`--type all|operation|guide`、`--domain <domain>`、`--limit <n>`、`--section <heading>`、`--start-line <n>`、`--end-line <n>`、`--state-dir <dir>`、`--catalog <path>` です。プラグイン JAR 同梱スナップショットは `java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpHelpCli <サブコマンド>` で直接参照できます。

ライブサーバーへ `minimal` または `grouped` ツール形状で接続した場合、同じカタログおよび検索エンジンが `turboism.catalog.call` とともに読み取り専用のメタ探索ツールとして公開されます。

- `turboism.catalog.list_operations`: スコープやキーワードでドメインおよび操作を一覧表示します。
- `turboism.catalog.get_operation`: 操作の完全な `inputSchema`・`outputSchema`・`scopes`・`relatedGuides` を返します。
- `turboism.catalog.search`: 操作および同梱ガイドセクションを横断するマルチトークン重み付け検索とスニペットを返します。
- `turboism.catalog.get_guide_section`: 同梱ガイド一覧、目次、または指定セクション本文（任意の `startLine`/`endLine` 範囲）を返します。

### ワンショット・バッチ CLI（`McpCallCli`）

プラグイン起動時、状態ディレクトリの `TurboismMcpBridge.java`・`help-catalog.json` と同じ場所にクロスプラットフォーム起動スクリプト（`turboism-mcp-call` / `turboism-mcp-call.cmd`）も自動公開されます。ターミナルエージェントや自動化スクリプトは MCP Host なしで直接 MCP ツールを呼び出せ、送信前にローカル `McpJsonSchema` で引数を検証し、PNG/JPEG/WebP の `ImageContent` を自動的に `--out-dir` へ保存します。

```bash
<plugin-state-dir>/turboism-mcp-call turboism.documents.read
<plugin-state-dir>/turboism-mcp-call turboism.render.pose --out-dir ./shots --width 512 --height 512
printf '{"tool":"turboism.documents.read","arguments":{}}\n' | <plugin-state-dir>/turboism-mcp-call --batch-stdin --out-dir ./shots
java -cp <mcp-plugin.jar> dev.turboism.plugin.mcp.support.McpCallCli turboism.documents.read --state-dir <plugin-state-dir>
```

`--instance`、`--project`、`--endpoint`、`--state-dir`、`--body-json`、`--stdin`、`--batch-stdin`、`--out-dir`、`--inline-images`、`--list-instances` およびスキーマ駆動の `--<param> <value>` オプションに対応します。終了コードは `0`（成功）、`1`（ツール/業務エラー）、`2`（用法/スキーマ検証エラー）、`3`（接続/認証エラー）です。

## 公開 MCP カタログ

### ツール

| ツール | 目的 |
|---|---|
| `turboism.model_objects.read` | アクティブなモデルオブジェクトと書き込み前 CAS 用の `state`（`documentId`、`modelId`、`historyGeneration`、`historyRevision`）を読み取ります。 |
| `turboism.model_objects.write` | `expectedState` CAS 検証付きで順序付けられた作成・名前変更・再親子付け・削除を実行します（`transactionEligible: true`、削除には `confirmDelete: true` が必要）。 |
| `turboism.parameters.write` | `expectedState` CAS 検証付きで型付きパラメーター値・作成・グループ・ネイティブ `labelColor`・任意の `labelTextColor` 操作を実行します（`transactionEligible: true`）。 |
| `turboism.parameters.update_definition` | `expectedState` CAS 検証とネイティブ Undo で既存パラメーター定義を更新します（`transactionEligible: true`）。 |
| `turboism.parameters.structure.read` | フォルダーとパラメーターの混合順序・定義・明示的な Combined メタデータを読み取ります。 |
| `turboism.documents.read` | 空セッションを含むプロジェクト文書 ID をパスなしで読み取ります。 |
| `turboism.documents.activate` | Cubism 5.3 でシングルビューのモデルタブを選択します。 |
| `turboism.documents.close` | 保存済みファイルがあり単一ビューの未変更アクティブモデルのみを閉じます。 |
| `turboism.documents.wait_ready` | 安定したアクティブオーサリング ID を 1 回確認します。 |
| `turboism.documents.set_reference` | アクティブな参照元モデルを固定し、そのモデルへの MCP 書き込みをブロックします。 |
| `turboism.documents.clear_reference` | このセッションの参照モデルを解放します。 |
| `turboism.reference.analyze` | タブを切り替えずに固定された参照モデルの構造を読み取ります。 |
| `turboism.reference.match_parts` | 一意に完全一致するパーツ名を検出し、曖昧な候補を報告します。 |
| `turboism.reference.compare` | 参照モデルの名前およびパラメーター ID をアクティブモデルと比較します。 |
| `turboism.reference.transfer_parameters` | ターゲットモデルに独立した通常パラメーター定義を作成します。 |
| `turboism.reference.transfer_deformers` | ワープグリッドまたは回転ピボットを 1 つのターゲットパーツに適合させます。 |
| `turboism.reference.transfer_rigging` | 一致するネイティブテンプレートから明示的なメッシュペアを ADD モードで適用します。 |
| `turboism.parameter_bindings.write` | `expectedState` CAS 検証付きで型付きパラメーターバインディング操作とネイティブのアトミック転送を実行します（`transactionEligible: true`）。 |
| `turboism.authoring.interpolation.read` | ArtMesh・ArtPath・WarpDeformer・RotationDeformer の拡張パラメーター補間設定を読み取ります。 |
| `turboism.authoring.interpolation.apply` | 検証済みの `LINEAR`・`ELLIPSE`・`SNS_CURVE` パラメーター補間設定を ArtMesh・ArtPath・デフォーマ・モーフへ書き込みます。 |
| `turboism.art_paths.read` | Cubism 5.1–5.3 の ArtPath メタデータ、制御点、カーブ/ブラシ設定、クリッピングマスク、パラメーターバインディングを読み取ります。 |
| `turboism.art_paths.write` | `expectedState` CAS 検証付きで Cubism 5.1–5.3 の ArtPath の作成・名前変更・編集・形状/ブラシ更新・削除を実行します（`transactionEligible: true`）。 |
| `turboism.drawables.read` | アクティブ ArtMesh の型付き Drawable メタデータと CAS `state` を読み取ります。 |
| `turboism.drawables.select` | アクティブモデル上の指定した Drawable ID を選択します。 |
| `turboism.drawables.write` | `expectedState` CAS 検証付きで型付き Drawable 書き込み（`create_hit_test` を含む）を実行します（`transactionEligible: true`）。 |
| `turboism.textures.psd.export` | 既存の生画像に対する許可済み PSD エクスポートを開始します。 |
| `turboism.textures.psd.status` | 非同期 PSD ラウンドトリップジョブの保持状態を照会します。 |
| `turboism.textures.psd.replace` | 許可済み PSD グラントから既存の生画像を置換します。 |
| `turboism.textures.psd.release` | 保持されている PSD ラウンドトリップジョブ状態を解放します。 |
| `turboism.glues.read` | 正確なバージョンでルーティングされた Glue の編集状態と頂点ウェイトを一覧または取得します。 |
| `turboism.glues.write` | ネイティブ Undo 対応の Glue 変更（`set_vertex_bindings` を含む）を 1 件適用します。 |
| `turboism.textures.read` | 件数を制限したテクスチャライブラリのメタデータと最新の状態トークンを読み取ります。 |
| `turboism.textures.write` | 状態を検証し、ネイティブ Undo に対応するテクスチャライブラリ操作（`resize_texture_atlas` を含む）を 1 件実行します（`transactionEligible: true`）。 |
| `turboism.atlas.read` | セッションに保持される有界な完全アトラススナップショットを読み取ります。 |
| `turboism.atlas.plan` | 書き込みなしで決定的なシェルフ配置計画、登録済みサードパーティパッキングアルゴリズム（`ALGORITHM`）、または配置/ページパッチ（`EDIT`）を生成します。 |
| `turboism.atlas.apply` | 完全なテクスチャアトラス配置（矩形および回転・拡大縮小ポリゴン配置）をネイティブ Undo 対応で適用します（`transactionEligible: true`、トランザクション内は同期実行、単独実行は非同期ジョブ）。 |
| `turboism.atlas.result` | ホストにアクセスせず、保持されたアトラスジョブ結果を読み取ります。 |
| `turboism.atlas.cancel` | ネイティブ投入前のキャンセルを要求します。 |
| `turboism.atlas.window` | テクスチャアトラス編集セッションの概要を検査し、ネイティブおよびサードパーティのパッキングアルゴリズム一覧を取得してアクティブな自動配置アルゴリズムを選択します。 |
| `turboism.export.moc.plan` | エクスポート設定とソースメタデータ（Cubism 5.0.00–5.3.05、任意の `settings.targetFormat`、`settings.exportType`（`SDK`/`NIZIMA`）、`settings.nizimaModelName`、`settings.nizimaPreviewTextureScale`、`includePhysics`、`includeUserData`、`includeHitAreas`、`includePose`/`poseGroups`、`expressions`、`settings.includeArtMeshDisplayInfo`）を検査し、`NIZIMA` モードでは保存済み `.cmo3` の利用可否と統合デュアル解像度ピクセル予算を検証して、エクスポートやグラント消費なしで不変セッション計画を発行します。 |
| `turboism.export.moc.execute` | 公式 MOC/Core 検証、ZIP 生成——既定の `SDK` 単一バンドル（`MOC_STATIC_PACKAGE`：PNG・正規化済みネイティブ `model3.json`、任意の `.cdi3.json`・`.physics3.json`・`.userdata3.json`・`.pose3.json`・`expressions/*.exp3.json`・`HitAreas`）または `NIZIMA` デュアル解像度 3 バンドル（`MOC_NIZIMA_PACKAGE`：`export.zip`・`preview.zip`・`original.zip`・`export-fidelity-report.json`・`export-manifest.json`）——および承認済みアトミックファイル書き込みを開始します。 |
| `turboism.export.moc.result` | ホストを読み取らずに保持されたエクスポート/ファイル結果とアーティファクトハッシュを読み取ります。 |
| `turboism.export.moc.cancel` | ファイル書き込み投入前のキャンセルを要求します。 |
| `turboism.history.read` | 不変のネイティブ Undo 履歴スナップショットを読み取ります。 |
| `turboism.history.undo` | 世代、リビジョン、および任意の項目 ID を使って安全に Undo します。 |
| `turboism.history.redo` | 世代、リビジョン、および任意の項目 ID を使って安全に Redo します。 |
| `turboism.transaction.execute` | 対象の読み取りと Undo 対応書き込みを 1 つのオーサリングトランザクションにまとめます。 |
| `turboism.transaction.read_batch` | 最大 32 個の対象読み取り専用ツールを単一の UI スレッドスナップショットで原子的に実行し、後方 `$ref` 解決と一貫した状態検証を行います。 |
| `turboism.draft.create` | モデルを変更せずに、現在のドキュメント/モデル/履歴リビジョンへ固定されたセッション所有のステージングドラフトを作成します。 |
| `turboism.draft.stage` | 開いているドラフトに順序付きトランザクション適格ステップを検証・ステージし、単調増加する `draftSequence` を進めます。 |
| `turboism.draft.preview` | ステージ済みドラフトの非破壊候補差分（パラメーター、モデルオブジェクト、スナップショット、対象サマリー）と鮮度状態を計算します。 |
| `turboism.draft.publish` | 固定されたドキュメント/モデル/履歴状態を再検証し、ステージ済みステップを単一の Undo ラップ済みオーサリングトランザクションでアトミックに確定します（古いドラフトは `STALE_STATE` で拒否）。 |
| `turboism.draft.cancel` | Cubism の Undo 履歴に触れずに、開いているドラフトを破棄してセッションローカルのステージング状態を解放します。 |
| `turboism.authoring.meshes.read` | 不変の ArtMesh ソース形状、GUID 軸・セル・形状、およびモーフ ID をページ単位で読み取ります。 |
| `turboism.authoring.warps.read` | 保存された Warp グリッド、完全な GUID 軸・セル・形状、および制御点を読み取ります。 |
| `turboism.authoring.rotations.read` | Rotation の基準角と保存された各形状、および完全な GUID 軸・セルを読み取ります。 |
| `turboism.render.state` | レンダラーを呼び出さずに、アクティブなドキュメント・履歴・姿勢バインディングと描画上限を読み取ります。 |
| `turboism.render.capture` | 期待状態に結び付けたネイティブモデル描画を型付き MCP PNG 画像として取得します。 |
| `turboism.render.pose_grid` | ライブパラメーターを変更せず Undo 項目も追加せずに、分離された不変スナップショット上で最大 9 姿勢を描画します。 |
| `turboism.render.interpolation` | ラベル付き PNG シート、個別 PNG、または GIF プレビューでキー区間・パラメーター行列・経路を検査します。 |
| `turboism.authoring.masks.read` | ソース GUID を含む ArtMesh または Cubism 5.3 Part（`kind: "art_mesh" \| "part"`）の有界クリッピングマスク依存スナップショットを読み取ります。 |
| `turboism.authoring.masks.write` | 単一の SDK トランザクション内で ArtMesh または Cubism 5.3 Part のクリッピングマスク一覧と `replacements[].inverted` を条件付き置換します。 |
| `turboism.authoring.mirror.warp` | 保存されたモデル状態を変更せずに、明示的な軸を基準として Warp Deformer の形状をミラーリングします。 |
| `turboism.authoring.mirror.inspect` | アクティブモデルオブジェクトの対称ミラーペアリングと対応先診断を検査します。 |
| `turboism.authoring.mirror.apply` | 検証済みの対称ミラー更新を Warp Deformer およびペアオブジェクトへ適用します。 |
| `turboism.authoring.mirror.art_mesh.read` | ArtMesh のミラー対応候補と対称性メタデータを読み取ります。 |
| `turboism.authoring.mirror.art_mesh.control` | ペア頂点間で有界な ArtMesh ミラー対称制御を適用します。 |
| `turboism.authoring.deform_paths.inspect` | ArtMesh または Warp Deformer 上のネイティブ変形パス曲線と制御点を検査します（キーフォーム曲線には任意の `coordinates` を指定）。 |
| `turboism.authoring.deform_paths.apply` | オーサリングトランザクション内で ArtMesh または Warp Deformer のネイティブ変形パスを作成・更新・変形・削除します（`transactionEligible: true`）。 |
| `turboism.authoring.properties.read` | ソースの表示/ロック/カリング/色、Cubism 5.3 の `alphaComposition` および Part 合成属性（`maskIds`、`defaultOrder`、`shortName`、`editColor`、`sketch`）、ネイティブ `labelColor`、任意の `labelTextColor` を読み取ります。 |
| `turboism.authoring.properties.write` | 最大 64 オブジェクトのソース属性（Cubism 5.3 の `alphaComposition` および Part 属性を含む）、ネイティブ `labelColor`、任意のパレット `labelTextColor` を一括更新します。 |
| `turboism.files.request_grant` | ユーザー選択によるセッションファイルグラントを非同期で要求します（複数ファイルの組み込みエクスポート向けに `bundleScoped: true` をサポート）。 |
| `turboism.files.grant_status` | ネイティブ選択画面を待たずに承認状態を照会します。 |
| `turboism.files.revoke_grant` | グラントを失効させ、遅れて届いたネイティブ許可も破棄します。 |
| `turboism.documents.open` | 1 回限りの READ グラントで `.cmo3`・`.can3`・`.psd` ファイルを開きます。 |
| `turboism.documents.import_psd` | 承認済み PSD を新しいモデリングドキュメントとしてインポートします（任意の `blendModePolicy` は既定 `FOLLOW_TARGET_VERSION` または Cubism `5.3.01+` 向け `FORCE_5_2_EARLIER`、任意の `previewReductionRatio` は `1`・`2`・`4`・`8`）。 |
| `turboism.documents.reimport_psd` | 承認済み PSD をアクティブなモデリングドキュメントへ Undo 対応で再インポートします（`REPLACE_RAW_IMAGES` または `ADD_AS_NEW_LAYERED_IMAGE`；任意の `blendModePolicy` は `FOLLOW_TARGET_VERSION`、または Cubism `5.3.01+` の `ADD_AS_NEW_LAYERED_IMAGE` 向け `FORCE_5_2_EARLIER`）。 |
| `turboism.documents.save` | CAS 検証付きで期待されるアクティブモデルを上書き保存します。 |
| `turboism.documents.save_as` | 期待されるアクティブモデルをユーザー承認済みの保存先へ保存します（`REJECT_EXISTING` または `REPLACE_EXISTING`）。 |
| `turboism.documents.csv_import_model_ids` | 承認済み READ グラント経由で CSV からモデルオブジェクト ID をインポートします。 |
| `turboism.documents.csv_import_parameters` | 承認済み READ グラント経由で CSV からパラメーター定義をインポートします。 |
| `turboism.documents.csv_export_model_ids` | 承認済み WRITE グラント経由でモデルオブジェクト ID を CSV へエクスポートします。 |
| `turboism.documents.csv_export_parameters` | 承認済み WRITE グラント経由でパラメーター定義を CSV へエクスポートします。 |
| `turboism.documents.import_scene_from_animation` | 承認済み `READ` グラント経由で `.can3` アニメーションファイルからシーンをインポートします（任意の `sceneNames`・`sceneGuids`・`tagSuffix`・`openImportedScenes` に対応、単一のアニメーションドキュメント Undo グループにまとめられます）。 |
| `turboism.documents.export_as_template` | 承認済み WRITE グラント経由でアクティブモデルを `.cmo3` テンプレートとしてエクスポートします。 |
| `turboism.documents.export_embedded_model` | バンドルスコープ WRITE グラントと型付きエクスポートオプションで組み込み MOC3 モデルアーティファクトをエクスポートします。 |
| `turboism.documents.export_motion` | 承認済み WRITE グラントと型付きエクスポートオプションで `.motion3.json` モーションファイルをエクスポートします。 |
| `turboism.documents.import_motion` | 承認済み READ グラントと型付きインポートオプションで `.motion3.json` または旧形式 `.mtn` モーションファイルを Live2D モデルトラックへインポートします。 |
| `turboism.documents.export_physics_settings` | 承認済み WRITE グラント経由で `.physics3.json` 設定をエクスポートします（任意の `ignorePhysicsFps` に対応）。 |
| `turboism.documents.export_model_as_png` | 承認済み WRITE グラント経由で現在のモデルを PNG 画像としてエクスポートします（`widthPixels`、`heightPixels`、任意の `backgroundColor`）。 |
| `turboism.documents.export_model_as_psd` | 承認済み WRITE グラント経由で現在のモデルをレイヤー付き PSD 画像としてエクスポートします（`widthPixels`、`heightPixels`、任意の `backgroundColor`）。 |
| `turboism.documents.apply_modeling_template` | 承認済み READ グラント経由で `.cmo3` モデリングテンプレートを適用します。 |
| `turboism.documents.replace_model` | 承認済み READ グラント経由でアニメーショントラックのモデル参照を置換します。 |
| `turboism.documents.replace_model_resource` | 承認済み READ グラント経由でモデルリソースを置換します。 |
| `turboism.documents.inspect_part_package` | アクティブモデルを変更せずに、承認済み READ グラント経由で `.cmp3` Cubism パーツパッケージのヘッダーとメタデータを検査します。 |
| `turboism.documents.export_part_package` | 承認済み WRITE グラント経由で選択したモデルパーツを再利用可能な `.cmp3` パーツパッケージへエクスポートします。 |
| `turboism.documents.import_part_package` | 承認済み READ グラント経由で `.cmp3` Cubism パーツパッケージをアクティブなモデリングドキュメントへインポートします。 |
| `turboism.documents.file_result` | UI を待たずに保持されたネイティブファイルコマンド結果を読み取ります。 |
| `turboism.capabilities.read` | 操作効果、バージョン対応、トランザクション適格性、SDK カバレッジを読み取ります。 |
| `turboism.editor_commands.execute` | 検出可能な直接 Editor コマンドおよび検証済み型付き非ファイル Editor コマンド（`canvas_settings`、`external_app_settings`、`grid_settings`、`resize_model`、`modeling_reflection`、`new_animation`、および検証済み Wave 1/2 モデリング/アニメーションコマンド；`turboism://host/editor-commands` に動的一覧表示）を実行します。 |
| `turboism.physics.presets` | 物理演算プリセットの一覧取得・編集・適用・リセット、およびプリセット XML のインポート/エクスポートを行います。 |
| `turboism.physics.simulate` | 物理演算スイープのシミュレーション、60Hz 過渡・リリース応答監査（`audit_transient`、`audit_release_response`）、出力スケールのキャリブレーション、および `.physics3.json` の入出力を行います。 |
| `turboism.physics.window` | 物理演算シミュレーターウィンドウ、カーソル追従、プレイリスト、シーングループを制御します。 |
| `turboism.animation.read` | Cubism 5.0.00–5.3.05 全般でアクティブな `.can3` アニメーションシーン、トラック、属性、キーフレーム、マーカー、UserData イベントを読み取ります。 |
| `turboism.animation.scene.write` | `addTrack`、`addChildTrack`、`setTrackUserDataEvent`、`removeTrackUserDataEvent` を含むアニメーションシーンおよびトラックを変更します。 |
| `turboism.animation.keyframe.write` | アニメーションキーフレーム、カーブ種別、ベジェハンドル、および `setAttributeProperties`（`active`/`editable`）を編集します。 |
| `turboism.animation.playback` | Cubism 5.0.00–5.3.05 全般でアニメーションタイムラインの再生ヘッド、再生状態、プレビュー範囲を制御します。 |
| `turboism.animation.bake` | ネイティブのアニメーションベイクを実行します。`mode: "evaluated"`（既定、5.2.00–5.3.05）は単一属性の評価カーブベイク、`mode: "physics"`（5.0.00–5.3.05）はダイアログなしの多出力物理→アニメーションベイク（2 周セトルパス、`OPTIMAL_CURVE`/`EVERY_FRAME` フィッティング、`ParamBreath` 除外、任意 `_COPY` シーンバックアップ、単一ネイティブ Undo ステップ）を行います。 |
| `turboism.animation.form.read` | Live2D モデルアニメーショントラック上のフォームアニメーションオブジェクトトラックとキーフレームを読み取ります（`GLOBAL` / `LOCAL` スコープ）。 |
| `turboism.animation.form.write` | ネイティブ Undo 対応で Live2D モデルアニメーショントラック上のフォームアニメーションキーフレームを作成・更新・削除します。 |
| `turboism.animation.frame.evaluate` | 不変スナップショット上でアニメーションタイムラインフレームをオフライン評価（パラメーター、パーツ不透明度、任意フォームアニメーション、非破壊 `onlyTrackGuids` / `excludeTrackGuids` トラック絞り込み、ネストされたシーントラック）し、任意でソフトウェア PNG レンダリングを行います。再生ヘッド、`soloSwitch`、パラメーター、Undo 履歴を一切変更しません（Cubism 5.0.00–5.3.05）。 |
| `turboism.animation.frame.trace` | 不変スナップショット上で指定フレームの順序付きチャンネル書き込みと上書き理由（`applied`、`overridden`、`muted`、`hidden`、`filtered_out`、`zero_weight`、`inactive_attribute`、`out_of_range`、`unsupported_dynamic_effect`）を副作用なしでオフライン追跡します（Cubism 5.0.00–5.3.05）。 |
| `turboism.effect_parameter_groups.read` | Cubism 5.0.00–5.3.05 全般でまばたきおよびリップシンクのエフェクトパラメーターグループを読み取ります。 |
| `turboism.effect_parameter_groups.apply` | CAS 検証とネイティブ Undo 付きでまばたきおよびリップシンクのエフェクトパラメーターグループを置換します。 |
| `turboism.motion_sync.read` | Cubism 5.0.00–5.3.05 全般でアクティブモデルの MotionSync 設定を読み取ります。 |
| `turboism.motion_sync.apply` | MotionSync 設定を置換するか、承認済み音声グラントからダイアログなしで WAV MotionSync ベイクを実行します。 |
| `turboism.rotate_3d.read` | Cubism 5.1.00–5.3.05 全般でネイティブ 3D 回転表現適用（`CRotate3DExtension`）バインディングを最新 CAS 状態トークン付きで読み取ります。 |
| `turboism.rotate_3d.apply` | `expectedState` CAS 検証と独立ネイティブ Undo でデフォーマ・ArtMesh・ArtPath の 3D 回転バインディングを適用または削除します（`5.1.00–5.3.05`）。 |
| `turboism.parameter_controller.read` | Cubism 5.2.00–5.3.05 のアクティブモデルトラック上のアニメーションパラメーターコントローラーを読み取り、任意で `.paramctrl3.json` をエクスポートするとともに、`previewCacheFrame` または `previewCacheRange` で非破壊 `PreviewSceneCache` プレビューキャッシュ状態を参照します。 |
| `turboism.parameter_controller.apply` | `expectedState` CAS 検証と独立ネイティブ Undo でパラメーターコントローラーの作成・更新・削除または `.paramctrl3.json` インポート、永続ヘッドレスベイク `bake`（`headControllerGuids` 絞り込み対応、`preview_bake` は永続ベイクの非推奨互換エイリアス）、および非破壊 `PreviewSceneCache` プレビューキャッシュ管理（`refresh_preview_cache`、`clear_preview_cache`）を行います（`5.2.00–5.3.05`）。 |
| `turboism.auto_face.status` | Cubism 5.0.00–5.3.05 全般でネットワークダウンロードなしにローカルの顔の動き自動生成 ONNX モデルの準備状態を確認し、7 領域モーションスライダー状態（`motionSliders`）と最新 CAS 状態トークンを返します。 |
| `turboism.auto_face.apply` | ローカル ONNX モデルを検証した上で、独立ネイティブ Undo 内で顔デフォーマ生成（パーツ別メッシュ分割上書き `divisionOverrides` 対応）、XY/4 隅の顔モーションキーフォーム生成、または 7 領域モーションスライダー調整（`adjust_motion_sliders`）をヘッドレス実行します（`5.0.00–5.3.05`）。 |
| `turboism.export.animation.plan` | Cubism 5.0.00–5.3.05 全般で `RuntimeAnimationExporter` 同等の有界 `.motion3.json`・`.userdata3.json` エクスポートを計画します。 |
| `turboism.export.animation.execute` | 計画済みアニメーションエクスポートを承認済み WRITE グラントへ実行します。 |
| `turboism.export.animation.result` | ホストを読み取らずに保持されたアニメーションエクスポート結果とアーティファクトハッシュを読み取ります。 |
| `turboism.export.animation.cancel` | ファイル書き込み投入前の協調キャンセルを要求します。 |
| `turboism.export.media.plan` | ファイルを書き込まずに承認済みシーンメディアエクスポート（`VIDEO`、`ANIMATED_GIF`、`PNG_SEQUENCE`）を計画します。 |
| `turboism.export.media.execute` | 計画済みシーンメディアエクスポートを非同期実行します（`PNG_SEQUENCE` には `bundleScoped: true` WRITE グラントが必要、`VIDEO` は `ffmpeg` 経由で EDT 外エンコードし `includeAudio: true` 時は有効な非ミュート音声トラックをミックス）。 |
| `turboism.export.media.result` | ホストを読み取らずに保持されたシーンメディアエクスポート結果を読み取ります。 |
| `turboism.export.media.cancel` | 書き込み投入前のシーンメディアエクスポートの協調キャンセルを要求します。 |
| `turboism.export.collected.plan` | ファイルを書き込まずに収集ランタイムエクスポートバンドル（`.moc3`、テクスチャ、モーション、表情、ポーズ、物理演算、`model3.json`）を計画します。 |
| `turboism.export.collected.execute` | 計画済みの収集ランタイムエクスポートバンドルを承認済みバンドルスコープ WRITE グラントへ非同期実行します。 |
| `turboism.export.collected.result` | ホストを読み取らずに保持された収集ランタイムエクスポート結果とアーティファクトハッシュを読み取ります。 |
| `turboism.export.collected.cancel` | ファイル書き込み投入前の収集ランタイムエクスポートの協調キャンセルを要求します。 |
| `turboism.export.preflight` | 副作用なしで `moc3`・テクスチャ・`motion3`・`exp3`・`pose3`・`userdata3`・`fade`・`cdi3`・`model3`・`physics3` の多段階エクスポート事前検査を実行します。 |
| `turboism.templates.list` | ホストライブラリ内のローカルおよび公式 Cubism モデルテンプレートを一覧表示します（Cubism `5.1.00+`）。 |
| `turboism.templates.create` | アクティブなモデリング文書をダイアログなしでローカルモデルテンプレートとして保存します（Cubism `5.1.00+`）。 |
| `turboism.templates.import` | ユーザー承認済み `.cmo3` ファイルグラントをローカルモデルテンプレートライブラリへインポートします（Cubism `5.1.00+`）。 |
| `turboism.templates.delete` | `templateId` 指定でローカルユーザーテンプレートを削除します（公式テンプレートは読み取り専用、Cubism `5.1.00+`）。 |
| `turboism.templates.preview` | テンプレートの ArtMesh・デフォーマ・パラメーターを確認し、モデルを変更せず自動対応付けをプレビューします（Cubism `5.1.00+`）。 |
| `turboism.templates.apply` | 独立したネイティブ Undo グループで Cubism モデルテンプレートをアクティブ文書へ適用します（Cubism `5.1.00+`）。 |
| `turboism.external_app.read` | Cubism `5.1.00+` 外部アプリケーション WebSocket サーバーの状態、アクティブセッション、認可済みクライアント情報（トークンはマスク済み）、またはトークン別認可状態を読み取ります。 |
| `turboism.external_app.write` | Cubism `5.1.00+` 外部アプリケーション WebSocket サーバーの起動・停止・再起動およびクライアント認可エントリ（`set_auth`、`revoke_auth`、`save_auth`、`clear_old_auth`、`reset_auth`）を管理します。 |
| `turboism.modeling.solo.read` | アクティブな Cubism モデリングビューのソロ状態、対象オブジェクト ID、マスク色、一時ロック概要、および Cubism `5.3.00+` 表示制御フラグ（`applyOpacity`、`applyColor`）を読み取ります。 |
| `turboism.modeling.solo.write` | モデルファイルや Undo 履歴を変更せず、Swing EDT 上でアクティブな Cubism モデリングビューのソロ状態、対象オブジェクト ID、マスク色、および Cubism `5.3.00+` 表示制御フラグを更新します。 |
| `turboism.plugins.list` | インストール済みプラグインの実行状態、アクティブ世代、`hotReloadSafe` フラグ、パス秘匿済み診断一覧を取得します。 |
| `turboism.plugins.details` | 指定 `pluginId` の詳細メタデータ、権限、機能、依存関係、パス秘匿済み診断を取得します。 |
| `turboism.plugins.dev_contract` | 機械可読なホストプラグイン開発契約（SDK/ホストバージョン、権限 ID、サービス型、ホットリロード前提条件）を返します。 |
| `turboism.plugins.inspect_package` | `turboism.files.request_grant` の `READ` `grantId` を用いて JAR/ZIP パッケージをゼロ実行・非展開でオフライン事前検査します。 |
| `turboism.plugins.hot_reload` | ユーザー認可済み `.jar`/`.zip` パッケージの制御付きホットリロードを実行します（`EXTERNAL_SIDE_EFFECT`、Bearer 必須・読み取り専用モード拒否、コア/自身/非対応プラグイン拒否）。 |
| `turboism.plugins.set_enabled` | コアおよび自身以外のプラグインの有効状態をランタイムで切り替えます（`EXTERNAL_SIDE_EFFECT`、Bearer 必須・読み取り専用モード拒否）。 |
| `turboism.ow.hit_areas` | OWViewer のネイティブ HitArea エントリを一覧・検査・作成・名前変更・再バインド・削除します。 |
| `turboism.ow.motions` | OWViewer で `.motion3.json` モーションおよび UserData イベントの一覧・インポート（グラント経由）・グループ化・フェード/ループ/音声設定・削除・プレビューを行います。 |
| `turboism.ow.user_data` | OWViewer で読み込み済み `.userdata3.json` の一覧表示、承認済みインポート、アンロードを行います。 |
| `turboism.ow.model_settings` | OWViewer で機能照会、モデル/パーツ・テクスチャ設定の読み書き、およびライブ物理ステップ評価を行います。 |
| `turboism.ow.preview` | OWViewer のプレビュー機能照会と、カメラ倍率・フレーミング・中央揃え・マウス追従リセット・背景色・半透明モード・目標 FPS を制御します。 |
| `turboism.ow.project` | `OWData_Project` 状態（`projectLoaded`、`projectPath`、`model3JsonName`、`dirty`）の照会・更新およびヘッドレス `save_project`／グラント経由 `save_project_as` を実行します。 |
| `turboism.ow.diagnostics` | OWViewer の診断機能照会と、オンデマンドのモデル統計および Cubism `5.3.00+` 描画順スナップショットを取得します。 |
| `turboism.expression_pose.expressions` | アクティブな Cubism Original Workflow プロジェクト内のネイティブ `.exp3.json` 表情の一覧・読み取り・作成・インポート・更新・保存・別名保存（グラント経由）・削除を行います。 |
| `turboism.expression_pose.pose` | アクティブな Cubism Original Workflow プロジェクト内のネイティブ `.pose3.json` 設定の読み取り・作成・インポート・更新・保存・別名保存（グラント経由）・削除を行います。 |
| `turboism.expression_pose.window` | OWViewer の読み取り・開閉、承認済みファイルグラント経由の `.model3.json` プロジェクト開閉/保存、およびライブ表情/ポーズプレビューを実行します。 |
| `turboism.animation.keyframe.batch_write` | 1 つのネイティブ Undo ステップで複数トラックにまたがるアニメーションキーフレーム・カーブ・属性を一括書き込みします。 |
| `turboism.animation.selection.retime` | 1 つのネイティブ Undo ステップで複数トラックの明示選択キーフレーム・シーンマーカー・ユーザーデータイベントを `EARLIEST`/`LATEST` 基準でリタイムします（`dryRun` プレビュー対応）。 |
| `turboism.animation.keyframe.paste` | 1 つのネイティブ Undo ステップでインカミングベジェセグメントまたはイージングプリセット付きキーフレームをオフセット貼り付けし、不足パラメータ属性を自動作成/有効化します（`dryRun` プレビュー対応）。 |
| `turboism.animation.loop.phase_offset` | 1 つのネイティブ Undo ステップで `[loopStartFrame, loopEndFrame]` 内のループカーブを解析的 de Casteljau ベジェ分割で巡回位相オフセットし、複数属性のカスケード位相差も一括適用します（`dryRun` プレビュー対応）。 |
| `turboism.animation.effects.read` | `.can3` シーン上のアクティブなアニメーショントラックエフェクト（まばたき、リップシンク、MotionSync 再生バインディング）を読み取ります。 |
| `turboism.animation.effects.write` | ネイティブ Undo 対応で `.can3` シーン上のアニメーショントラックエフェクト設定を更新します。 |
| `turboism.animation.bookmark.read` | アクティブな `.can3` アニメーションシーン上のタイムラインブックマークとマーカーを読み取ります。 |
| `turboism.animation.bookmark.write` | ネイティブ Undo 対応でアクティブな `.can3` アニメーションシーン上のタイムラインブックマークを作成・更新・削除します。 |
| `turboism.animation.template.read` | アクティブな `.can3` シーンで利用可能なアニメーションテンプレートとトラック対応付けメタデータを読み取ります。 |
| `turboism.animation.template.apply` | ネイティブ Undo 対応でアニメーションテンプレートをアクティブな `.can3` シーンへ適用します。 |
| `turboism.animation.resource.read` | アクティブな `.can3` ドキュメント内のアニメーションリソースツリー項目（モデル、音声、画像、参照）を読み取ります。 |
| `turboism.animation.resource.write` | ネイティブ Undo 対応でアクティブな `.can3` ドキュメント内のアニメーションリソース項目を更新または整理します。 |
| `turboism.physics.read` | アクティブな Cubism 物理演算設定、振り子頂点、入力、出力スケールを読み取ります。 |
| `turboism.physics.apply` | 1 回のネイティブ書き込みで Cubism 物理演算グループを管理します（`upsert`、`replace`、`delete`、`duplicate`、`reorder`、`set_enabled`、`separate_groups`、`clean_invalid`、`reset_fps`、`reset_parameters`）。 |
| `turboism.motion_sync.presets` | ネイティブ Cubism MotionSync プリセットの一覧取得・読み取り・適用・管理を行います。 |
| `turboism.motion_sync.io` | ユーザー承認済みファイルグラント経由で `.motionsync3.json` 設定をインポートおよびエクスポートします。 |
| `turboism.motion_sync.ow_preview` | OWViewer でのライブ MotionSync プレビュー再生および診断を制御します。 |
| `turboism.motion_sync.analyze_headless` | ネイティブ CRI MotionSync エンジンの情報を取得し、OWViewer を開かずに WAV 許可またはモノラル PCM サンプルから EDT 外でステートレスなヘッドレス音声解析を実行します。 |
| `turboism.auto_yure.read` | ネイティブ Cubism 自動揺れ（`AutoYure`）バインディングと変形設定を読み取ります（Cubism `5.1.00+`）。 |
| `turboism.auto_yure.apply` | `expectedState` CAS 検証と独立ネイティブ Undo で自動揺れ（`AutoYure`）バインディングを適用または削除します（Cubism `5.1.00+`）。 |
| `turboism.deformer.auto_create` | 1 つのネイティブ Undo ステップで選択または指定された子オブジェクトを囲むサイズの Warp または Rotation デフォーマを作成します。 |
| `turboism.deformer.smart_expand` | ネイティブ Undo 対応で子 ArtMesh および子デフォーマを内包するように Warp Deformer の境界を拡張します。 |
| `turboism.deformer.reshape` | ネイティブ Undo 対応で子の変形を維持しながら Warp Deformer のベジェ/変換分割グリッドを再構成します。 |
| `turboism.deformer.original_shape` | ネイティブ Undo 対応でデフォーマの未変形オリジナル形状をリセットまたは復元します。 |
| `turboism.deformer.add_rotation_parameter` | ネイティブ Undo 対応で回転パラメーターを作成して Rotation Deformer にバインドします。 |
| `turboism.rig.rotation_chain.solve_preview` | 2D Rotation Deformer チェーンの IK（1 ボーン／2 ボーン）または親優先 FK ポーズを Undo 汚染なしのドライランで評価し、解かれた角度・キャンバス座標・残差を返します。 |
| `turboism.rig.rotation_chain.apply_pose` | 2D Rotation Deformer チェーンの IK/FK ポーズを単一のネイティブ Undo グループ（または進行中のトランザクション／ドラフト参加）でアトミックに適用し、任意の CAS スナップショット検証を行います。 |
| `turboism.deformer.validate_containment` | 子 ArtMesh および子デフォーマが親 Warp Deformer の境界内に収まっているかを検査します。 |
| `turboism.deformer.delete_and_reflect` | 1 つのネイティブ Undo ステップで現在の変形を子オブジェクトへ反映しながらデフォーマを削除します。 |
| `turboism.draft.reset_from_baseline` | Cubism 状態や Undo 履歴を変更せずに、開いているセッション所有ドラフトの全ステージ済みステップを固定済み `baseState` へクリアまたはアトミック置換します。 |
| `turboism.authoring.aliases.read` | オーサリングスナップショットから保存済み ArtMesh/デフォーマのエイリアスエントリを読み取ります。 |
| `turboism.authoring.art_paths.read` | オーサリングスナップショットから保存済み ArtPath 形状とキーフォームを読み取ります。 |
| `turboism.authoring.glues.read` | オーサリングスナップショットから保存済み Glue エントリと頂点バインディングを読み取ります。 |
| `turboism.authoring.parts.read` | オーサリングスナップショットから保存済み Part 階層と属性を読み取ります。 |
| `turboism.authoring.spatial_summary.read` | 任意の `partIds` および `nameContains` フィルタ付きで、有界なアクティブモデルの空間境界とオブジェクト数を返します。 |
| `turboism.authoring.blend_shapes.read` | オーサリングスナップショットからブレンドシェイプのパラメーター定義、ウェイト、保存済み形状を読み取ります。 |
| `turboism.authoring.blend_shapes.apply` | ネイティブ Undo 付きで型付きブレンドシェイプのパラメーターウェイトと形状更新を適用します。 |
| `turboism.authoring.head3d.load` | 1 回限りの READ グラントからユーザー承認済み `.glb` または `.obj` 3D 頭部参照メッシュを現在の MCP セッションへ読み込みます。 |
| `turboism.authoring.intent.compile` | 宣言的な `axis` または `physics` オーサリング意図を、モデルや Undo 履歴を変更せずに任意の `expectedState` 検証付きでスキーマ検証済みトランザクション `steps` にコンパイルします。 |
| `turboism.authoring.intent.apply` | `expectedState` CAS 検証と `geometrySafety`（`enforce` または `warn_only`）ゲート付きで、宣言的な `axis` または `physics` オーサリング意図を単一の名前付き Undo トランザクションでコンパイル・適用します。 |
| `turboism.authoring.keyforms.manage` | ネイティブ Undo 対応で ArtMesh・Warp Deformer・Rotation Deformer の通常キーフォームエントリを追加・削除・コピー・反転・正規化します。 |
| `turboism.authoring.masks.import_psd` | 承認済み PSD からクリッピングマスク関係をプレビュー（`dryRun: true`）またはネイティブ Undo 付きでアクティブモデルへインポートします。 |
| `turboism.authoring.meshes.inspect_texture` | ArtMesh の切り抜き PNG テクスチャ（任意のワイヤーフレーム重ね合わせ）、座標アフィン変換、およびアルファ輪郭を返します。 |
| `turboism.authoring.meshes.inspect_silhouette` | 宣言的メッシング向けに 1 つ以上の ArtMesh のシルエットと固有ジオメトリを検査します。 |
| `turboism.authoring.meshes.apply_declarative` | 1 つのネイティブ Undo ステップで単一メッシュ・選択対象・バッチ・または全メッシュへ宣言的セマンティック ArtMesh トポロジーを適用します。 |
| `turboism.authoring.meshes.replace_geometry` | 1 つのネイティブ Undo ステップで既存 ArtMesh の頂点座標、UV、三角形トポロジーを置換します。 |
| `turboism.authoring.meshes.auto_mesh` | Cubism ネイティブのテクスチャ輪郭自動メッシュ生成または登録済み AutoMesh アルゴリズムを一括実行します。 |
| `turboism.authoring.meshes.resize_with_scale` | 1 つのネイティブ Undo ステップでアンカー点を中心に ArtMesh のソース形状と全保存キーフォームを拡大縮小します。 |
| `turboism.authoring.meshes.shift_draw_orders` | 明示的メッシュ・パーツ・または全 ArtMesh の描画順を一括シフトします（相対差分または絶対値、`[0, 1000]` にクランプ）。 |
| `turboism.authoring.meshes.topology_op` | UI 選択を必要とせずに、対象指定の ArtMesh トポロジー操作（`fit_contour`、`auto_connect`、`reset`）を実行します。 |
| `turboism.authoring.meshes.get_extensions` | ArtMesh 拡張機能（スムージング細分割設定、メッシュトポロジーロック状態、永続化された自動メッシュオプション）を読み取ります。 |
| `turboism.authoring.meshes.set_smoothing` | 1 つのネイティブ Undo ステップで ArtMesh の `CSubdivisionExtension` スムージング設定（`enabled`、`divisions`、`useEdgeRefine`）を更新します。 |
| `turboism.authoring.meshes.set_mesh_lock` | 1 つのネイティブ Undo ステップでオブジェクトロックとは独立して `CEditableMeshExtension` メッシュトポロジーロック状態を更新します。 |
| `turboism.authoring.meshes.set_auto_mesh_options` | 1 つのネイティブ Undo ステップで `updateMesh` を呼び出さずに ArtMesh へ `MeshGenerateSetting` 自動メッシュオプションを永続化します。 |
| `turboism.authoring.meshes.list_auto_mesh_presets` | 組み込み既定およびユーザー保存済みのネイティブ Cubism `MeshGeneratePreset` エントリを一覧表示します。 |
| `turboism.authoring.meshes.apply_auto_mesh_preset` | 1 つのネイティブ Undo ステップで名前付きネイティブ `MeshGeneratePreset` を ArtMesh の永続化 `MeshGenerateSetting` へ適用します。 |
| `turboism.authoring.meshes.algorithms_inspect` | `AutoMeshAlgorithmRegistry` に登録された AutoMesh アルゴリズムと、そのパラメーター、プリセット、アクティブ選択状態を一覧表示します。 |
| `turboism.authoring.meshes.algorithms_configure` | セッション内で登録済み AutoMesh アルゴリズムやプリセットを選択し、アルゴリズムパラメーター値を更新します。 |
| `turboism.authoring.meshes.edit_snapshot` | 明示的な `artMeshId` の頂点・辺トポロジーまたはページ分割された `vertices`/`triangles`/`outline` セクションと楽観的同時実行 `state` トークンを読み取ります（`artMeshId` 省略時はアクティブな `MeshEditService` セッションを読み取ります）。 |
| `turboism.authoring.meshes.edit_points_edges` | ネイティブ Undo 対応で ArtMesh またはアクティブメッシュ編集セッションに対し `add_points`、`move_points`、`delete_points`、`add_edges`、`delete_edges` を適用します。 |
| `turboism.authoring.meshes.topology_edit` | 1 つのネイティブ Undo トランザクションで ArtMesh に対しリグ保持ローカルメッシュトポロジー編集（`knife`、`subdivide`、`merge`、`connect`、`delete_with_fill`、`local_retriangulate`）を適用します。楽観的同時実行 `expectedState`、`dryRun` プレビュー、静止/通常/モーフキーフォーム全体の凸性検証、および Glue バインディング移行に対応します。 |
| `turboism.authoring.skinning.inspect` | スキニングワークフロー向けに ArtMesh ID、親優先の連結回転チェーン候補、および既存 Glue ID を一覧表示します。 |
| `turboism.authoring.skinning.apply` | ネイティブ Undo 対応で連結 Rotation Deformer チェーンに沿って単一 ArtMesh へネイティブスキニングを適用します。 |
| `turboism.authoring.skinning.apply_from_deform_path` | ネイティブ Undo 対応で ArtMesh の変形パスから Rotation Deformer チェーンを生成し、ネイティブスキニングを適用します。 |
| `turboism.authoring.skinning.apply_multi` | 1 つのネイティブ Undo ステップで連結 Rotation Deformer チェーンを共有する複数 ArtMesh へネイティブスキニングを適用します。 |
| `turboism.authoring.skinning.transfer_weights.preview` | モデル変更や Undo 履歴の追加を行わずに、ArtMesh 間の Glue スキニングウェイト転送（INTERPOLATE / NEAREST / TOPOLOGY）をプレビューします。 |
| `turboism.authoring.skinning.transfer_weights.apply` | `expectedState` を検証した後、単一のネイティブ Undo グループ内で転送元 ArtMesh から転送先 ArtMesh へ Glue スキニングウェイトを転送します。 |
| `turboism.authoring.skinning.cleanup_weights` | ArtMesh の低ウェイトや上限超過の Glue 影響をトリミングして決定論的に正規化します（`dryRun` 対応）。 |
| `turboism.render.art_mesh` | 単一 ArtMesh の読み取り専用ビジュアル検査 PNG（任意のワイヤーフレームおよび UV/境界オーバーレイ付き）を描画します。 |
| `turboism.render.texture_atlas` | メッシュ UV 輪郭とラベル付きのテクスチャアトラスページの読み取り専用ビジュアル検査 PNG を描画します。 |
| `turboism.render.deformer` | 現在姿勢におけるデフォーマサブツリーとグリッド/ピボットオーバーレイの読み取り専用ビジュアル検査 PNG を描画します。 |
| `turboism.render.inspect` | 任意のバウンディングボックス、ピボット、ラベルを含むアクティブモデルの読み取り専用診断合成 PNG を描画します。 |
| `turboism.render.compare` | 同一セッション内に保持された 2 つのキャプチャを正確な位置合わせ検証付きで比較し、RGB/アルファ/領域差分統計および任意の差分ハイライト PNG を返します。 |
| `turboism.render.release_capture` | 現在の MCP セッションのキャプチャストアから、指定した 1 件・複数件またはすべての保持キャプチャを解放します。 |
| `turboism.render.pick` | 選択・パラメーター・Undo 履歴を変更せずに、明示的なキャンバス座標点または矩形領域（任意の分離ポーズパラメーター指定対応）で表示中の ArtMesh とデフォーマをヒットテストします。 |
| `turboism.validation.check` | 事前スナップショットトークンなしで最大 64 個のアクティブモデルオブジェクトに対し、直接ワープ Jacobian 折り返し検査、ArtMesh トポロジー/重複検査、キーフォーム傾き連続性検査を実行します。 |
| `turboism.validation.interval_scan` | パラメータ経路またはアニメーションタイムラインに沿って、中間ポーズの ArtMesh 反転・縮退・辺ストレッチおよび追跡頂点軌道偏差をラスタライズなしで適応二分スキャンする読み取り専用ツールです。 |
| `turboism.validation.vts_audit` | `.vtube.json` を用いた決定論的 60Hz VTube Studio クローズドループ顔トラッキング監査（うなずき口漏れ、16 種極端ポーズでの片目白目漏れ、視線極性、高速瞬き・発話応答、ピッチ/眉ゲインの G-VTS1〜G-VTS5）を実行する読み取り専用ツールです。 |
| `turboism.deform_brush.get` | ネイティブ Cubism Editor の変形ブラシ機能と現在の設定スナップショット（単一または対応済み全種類：`DEFORM`、`RESHAPE_WARP_DEFORMER`、`5.3.00+` の `EXPANSION`、`5.3.04+` の `MESH_EDITOR_DEFORM`、`5.3.00+` の形状・回転を含む）を読み取ります。 |
| `turboism.deform_brush.update` | 指定した変形ブラシ設定（`size`、`hardness`、`level`、`pressureAdjustsSize`、`5.3.00+` の `shape`/`rotationDegrees`）を部分更新します。`kind` が `MESH_EDITOR_DEFORM` で `activateTool=true` の場合はメッシュ編集変形ブラシツールも有効化します。 |
| `turboism.temp_snapshot.get` | ネイティブ Cubism Editor モデリングビューの一時スナップショット 4 スロット（`0..3`）の保存済み・表示中・保存待ち状態を読み取ります（モデリングビュー外ではフェイルクローズ）。 |
| `turboism.temp_snapshot.control` | モデリングビューの一時スナップショット（スロット `0..3`）に対して `SAVE`・`SHOW`・`TOGGLE`・`HIDE` 操作を実行します（モデリングビュー外ではフェイルクローズ）。 |
| `turboism.shape.copy` | ダイアログを開かず、システムクリップボードも変更せずに、指定したモデルオブジェクト ID の現在の補間済みシェイプをヘッドレスセッションのスナップショットへコピーします。 |
| `turboism.shape.blend_paste` | コピー済みシェイプセッションから単一または複数ターゲットへのブレンドペーストを 1 つのアトミックなネイティブ Undo トランザクションで適用します。 |
| `turboism.shape.mapped_paste` | 明示的なソース・ターゲット対応付けによる複数オブジェクトのシェイプペーストを 1 つのアトミックなネイティブ Undo トランザクションで適用します（Cubism `5.2.00+`、`5.3.00+` では `CPart` と `CAlias` に対応）。 |
| `turboism.shape.constraint_paste` | 単一ソースオブジェクトのモーフターゲット・ブレンドウェイト制約をターゲットオブジェクト群へ 1 つのアトミックなネイティブ Undo トランザクションでコピーします（Cubism `5.3.00+`）。 |
| `turboism.shape.paste_blend_settings` | Cubism `5.0.00–5.3.05` 全般でホストのペーストブレンド設定（`overwriteKeyform`、`blendWeight`）を読み取りまたは更新し、読み戻し検証と失敗時ロールバックを行います。 |

最初の書き込み前にバッチ全体の入力 Schema を検証します。後続要素の形式が不正な場合、先行要素も実行しません。形式が正しいバッチでも実行時エラーによって部分成功することはありますが、完了済みの結果は保持し、`stopOnError` に従って後続処理を止めます。単一のネイティブ操作がアトミックでも、MCP バッチ全体がトランザクションになるわけではありません。

##### バッチヘルプとパラメーター作成

モデルへアクセスせずに操作シグネチャとサンプルを取得するには、`{"operations":[{"operation":"help"}]}` のみを送信します。
モデルオブジェクト、パラメーター、バインディング、ブレンドシェイプ、およびキーフォームの各バッチツールがこのリクエストをサポートしています。

次の例では、`expectedState`、グループエイリアス、フラットな定義を指定して `turboism.parameters.write` を呼び出します。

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

グループ ID は Cubism が割り当てます。同一バッチの後続操作から参照する一意のエイリアスを宣言するには、`create_group` で `tempId` または `groupId` を指定します。
後続リクエストでは返却された `results[0].result.groupId` を使用してください。

作成フィールドはトップレベルまたは `definition` の下に指定できます。識別子フィールドは `id` または `parameterId` のいずれか一方を選択します。
`create_many` では、これらの定義の配列を `definitions` に渡します。
作成時の既定値は `type: "normal"` および `repeat: false` です。`update_definition` ではすべてのフィールドを指定してください。
サーバーは書き込み前に作成範囲を検証します。実行時エラーでは先行する変更が残る場合があるため、再試行前にレシートを確認してください。

##### 書き込み結果と反転操作の移行

確定したパラメーター書き込みの `outcome`、`retryable: false`、識別子は後続の読み戻し失敗でも保持されます。詳細の読み戻し失敗は `APPLIED_WITH_READBACK_WARNING` です。最後の任意スナップショットが取得できない場合、`parameters` は `null` となり、`parameterSnapshotWarning` が理由を示します。完了済みの `results` は失われません。読み戻しだけが失敗した確定済みの書き込みを再試行しないでください。

**プロトコルレベルの書き込み冪等性とレスポンスリプレイ:** 非読み取りツール（`McpOperationEffect != READ`）の呼び出し中に HTTP 接続が切断された場合、stdio ブリッジがトランスポート中断を報告した場合（`OUTCOME_UNKNOWN` かつ `retryWithSameId: true`）、またはクライアントの読み取りがタイムアウトした場合、新しい JSON-RPC `id` を生成して変更操作を盲目的に再送信しないでください。代わりに、同一 MCP セッション内で**元の JSON-RPC `tools/call` エンベロープをそのまま**（同一の `MCP-Session-Id`、`id`、ツール `name`、`arguments`）再送信してください。

- **完了済みの書き込み:** 正規化されたリクエストダイジェスト（オブジェクトキー順や `1` と `1.0` などの等価な JSON 数値表現を正規化）が一致する場合、サーバーはホスト書き込みを再実行せず重複する Undo エントリも追加せずに、正規化された JSON-RPC `id` を持つキャッシュ済みレスポンスエンベロープ（成功または構造化された業務エラー）をリプレイします。
- **実行中の書き込み:** 元の呼び出しがまだ実行中の場合、重複リクエストはホスト作業レーンからオフロードされ、元の呼び出しが完了するまで有界タイムアウトで待機して同じ結果を受け取ります。待機側がタイムアウトまたは切断しても元の書き込みは中断されません（まだ実行中の場合は `REQUEST_IN_FLIGHT` と `retryWithSameId: true` を含む JSON-RPC `-32000` を返します）。
- **競合する再利用:** 同一セッション内で以前の `id` を異なるツールまたは異なる `arguments` とともに再利用した場合、実行前に JSON-RPC `-32602`（`IDEMPOTENCY_CONFLICT`）で拒否されます。別の書き込みには新しい一意の `id` を生成してください。
- **適用範囲と上限:** 読み取り専用ツール（`McpOperationEffect.READ`）および実行前拒否（HTTP `401`/`403`/`429`/`503`、スキーマ検証失敗、またはホスト投入前の厳密なコミット前キャンセル）はキャッシュされません。ホスト投入後のキャンセル（またはコミット前保証のないキャンセル）はキャッシュ済みの非再試行 `OUTCOME_UNKNOWN` レシートを返し、曖昧な書き込みの再実行を防ぎます。サイズ上限を超える書き込みレスポンスは、セッション単位のメモリを制限するためコンパクトな非リプレイ可能レシート（`REPLAY_PAYLOAD_TOO_LARGE`、`replayable: false`）へ縮退します。リプレイキャッシュはセッション単位（エントリ数、バイト予算、アイドル TTL で制限）であり、`DELETE /mcp` またはセッションのアイドル期限切れ時に即時クリアされ（待機中の実行中ウェーターは `SESSION_CLOSED` で失敗）、Cubism プロセス再起動をまたいでは永続化されません。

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

型付きの `turboism.model_objects.write`、`turboism.parameters.write`、`turboism.parameters.update_definition`、`turboism.parameter_bindings.write` は旧 `.apply` エンドポイントを置き換え、`expectedState` CAS 検証と `transactionEligible: true` により `turboism.transaction.execute` へ参加できます。各ツールの効果・トランザクション適格性・カバレッジ台帳は `turboism.capabilities.read` で確認できます。

### テクスチャライブラリの編集

`turboism.textures.read` を `{"operation":"list"}` で呼び出し、返された **`state` オブジェクト** をそのまま書き込みの `expectedState` に渡します。別の `stateToken` 文字列は読み取りの関連付け用であり、書き込みの前提条件や認可トークンではありません。書き込みや Undo／Redo の後は状態を再取得してください。ネイティブ履歴が利用できない場合、書き込みを拒否します。

対象バージョンの詳細は下記の互換性ブロックを参照してください。操作は `add_model_image_group`（`name`）、`remove_model_image`（`id`）、`add_texture_atlas`（`name`、`widthPixels`、`heightPixels`）、`remove_texture_atlas`（`id`）、`remove_raw_image`（`id`）です。すべての削除には明示的な `confirmDelete: true` が必要です。モデル画像グループは名前で識別し、架空の GUID は作成しません。同名グループの作成は変更前に拒否します。

名前と ID は 256 Unicode コードポイント以内、アトラスの各辺は 1–16384 ピクセルです。読み取りは各トップレベル集合を 1024 件、入れ子のモデル画像の合計を 1024 件に制限し、超過時には黙って省略せずエラーを返します。確定した書き込み後の読み戻し失敗では識別子を保持し、`APPLIED_WITH_READBACK_WARNING` と `postState: null` を返します。結果を証明できないネイティブ例外は `OUTCOME_UNKNOWN` であり、`NOT_APPLIED` と誤って報告せず、自動再試行も促しません。ホスト例外中のパスは公開しません。

これらの操作はネイティブ Undo に対応し、`transactionEligible` は `true`（`MCP_WRITE_UNDOABLE`）として `turboism.transaction.execute` のグループ化トランザクションへ参加できます。生画像の削除は指定された画像とその入力接続のみを処理し、モデル画像、ArtMesh、アトラスを保持します。5.2 ではネイティブ Undo 操作を組み合わせ、削除ダイアログは呼び出しません。

これはライブラリの追加・削除機能であり、ピクセルのアップロード、任意ファイルの入出力、MCP 経由のアトラス配置ではありません。バージョンメタデータはアダプターとテストの対象を示します。実機検証は別に記録され、注釈や単体テストから実機での成功を推測することはできません。

### パラメーター補間の検査

パラメーター ID を指定して `turboism.render.interpolation` を呼び出します。UI スレッド上で不変モデルスナップショットを 1 回取得し、オフスレッドの `software.pose_evaluator` でポーズを評価するため、ライブパラメーターを変更したり Undo エントリを作成したりしません。
読み取り専用であり、`X-Turboism-Read-Only` クライアントで利用できます。スキャンごとに新しい操作 ID を使用してください。
ツールはプレビューピクセル返却後に画像を解放するため、操作 ID のリプレイで解放済み画像を再生成することはできません。
レスポンスの `outcome`、`renderer`、`diagnostics`、`evidence` を確認してください。

```json
{
  "parameterId": "ParamMouthForm",
  "secondaryParameterId": "ParamMouthOpenY",
  "sampling": {"mode": "matrix", "count": 5},
  "fixedParameters": {"ParamAngleX": -30},
  "output": ["contact_sheet"]
}
```

| サンプリングモード | 入力 |
|---|---|
| `between_keys`（既定） | バインディングキーを昇順に統合します。バインディングにキーがない場合は宣言キーを使用します。両端を含み、共通端点を共有します。`samplesPerInterval` は 3–49（既定 5）。`from` と `to` は実在するキーに制限されます。 |
| `uniform` | `count` に 2–49 を指定します。`from` と `to` を省略するとパラメーター全範囲を対象にします。 |
| `matrix` | `secondaryParameterId` を指定します。各辺 2–7 サンプルを使用し、第 1 軸が列、第 2 軸が行に展開されます。 |
| `path` | `secondaryParameterId` を指定して両軸を同時に移動します。2 軸モードはいずれも `secondaryFrom` と `secondaryTo` を受け付けます。 |

サンプル数の既定値は 5 です。`sampling.refine` を指定すると、変化が最も大きい区間へ最大 8 個の中間点を追加できます（元の 1 区間につき最大 1 個、`matrix` スキャンでは非対応）。
`samples` は表示順で返されます。`intervals` は隣接サンプル間の変化ピクセル数を報告しますが、遮蔽や品質の証明にはなりません。
`fixedParameters` を含め最大 24 軸を保持でき、未指定の軸はベースライン値を維持します。

既定の `region.mode` は `affected_region`（別名 `affected_objects`）で、すべての可視ピクセル変化を各辺 15% の余白付きで囲みます。
`region.paddingRatio` には 0〜1 を指定します。可視変化がない場合は全体画像を返します。
ネイティブ文脈を見るには `full_model`、ソースピクセル単位の固定切り抜きには `crop` を使用します（切り抜きはネイティブ解像度を維持します）。
`changed_pixels` は全フレームで静的ピクセルを透明化し、変化箇所ごとにネイティブ合成を保持します。
変化のないシーケンスでは透明な PNG フレームを生成し、完全に非表示のオブジェクトは可視ピクセルに寄与しません。

`output` には `contact_sheet`、`frames`、`gif` の任意の組み合わせを指定でき、既定はコンタクトシートです。
PNG フレームはアルファを保持します。シートと GIF は暗色背景を使用し、GIF は物理演算なしで 120 ms ごとに進みます。
各画像は `attachments[].imageContentIndex` で参照します。ラベル領域が不足すると軸値からサンプル番号へフォールバックします。
上限は 49 サンプル、個別 PNG 9 枚、各辺 1024 ピクセル、合計 4,194,304 ソースピクセルです。
明示的なサイズ指定には細分化予算が含まれ、高密度グリッドではより小さな既定サイズが自動選択されます。
添付ファイルの合計予算は 3 MiB です。超過時はサイズや出力形式を縮小して再スキャンしてください。

### リソース

| リソース URI | 目的 |
|---|---|
| `turboism://active/document` | アクティブなプロジェクト、ドキュメント、モデル、選択状態、ワークスペース、テーマのスナップショット。 |
| `turboism://active/canvas/hints` | アクティブな Cubism キャンバス右下のオーバーレイ警告およびヒント。 |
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
| `turboism://external-app/status` | Cubism 5.1.00+ 外部アプリケーション WebSocket サーバーのライブ状態、アクティブセッション、認可済みクライアント概要（トークンはマスク済み）。 |
| `turboism://active/modeling/solo` | アクティブな Cubism モデリングビューのソロ状態、対象オブジェクト ID、マスク色、一時ロック概要、および Cubism 5.3.00+ 表示制御フラグ。 |
| `turboism://plugins/catalog` | インストール済みプラグインカタログのライブスナップショット（パス秘匿、`PluginLifecycleEvent` により自動通知）。 |
| `turboism://plugins/dev-contract` | 機械可読なホストプラグイン開発契約（SDK/ホストバージョン、権限 ID、サービス型、ホットリロード前提条件）。 |
| `turboism://guides/modeling-reference` | 同梱の Live2D Cubism リギング階層、命名規約、顔/頭/体ワークフロー、物理演算ルール、および MCP 実行ガイド（`text/markdown`）。 |
| `turboism://guides/advanced-rigging-reference` | デフォーマ設計、反転マスク、頭部調整、胸・衣装の物理演算、Glue ヘルパー、顔の微細モーション、検証を扱う同梱の上級 Live2D リギングガイド（`text/markdown`）。 |
| `turboism://guides/face-head-refinement-reference` | アートワークレイヤー、顎ライン反転マスク、姿勢連動影の引き継ぎ、鼻筋合わせ、四隅補正、閉じ目 QA、高密度口グリッド、目の対称性を扱う同梱の顔・頭部仕上げガイド（`text/markdown`）。 |
| `turboism://guides/live2d-concepts` | ファイル、モデルオブジェクト、デフォーマ、パラメーター、ブレンドシェイプ、補間、物理演算、アニメーション、SDK 契約を扱う同梱の Live2D Cubism 概念リファレンス（`text/markdown`）。 |
| `turboism://guides/cubism5-advanced-features` | Glue、スキニング、3D 回転表現適用、AI ジェネレーター、5.2 シェイプツール、5.3 ブラシ、オフスクリーン描画、ブレンドモード、VTuber SDK 5.0 制限を扱う同梱の Cubism 5 高度な機能ガイド（`text/markdown`）。 |
| `turboism://guides/live2d-animation-reference` | 出力ルート、シーン構築、キーフレーム編集、オニオンスキン、グラフエディターカーブ、フォロースルー、シームレスループ、物理・リップシンクベイク、エクスポートを扱う同梱の Live2D アニメーションガイド（`text/markdown`）。 |
| `turboism://guides/plugin-development` | Java プラグイン、Python プラグインおよび Python SDK によるスクリプト、マニフェスト、ライフサイクル、パッケージング、インストール・有効化、Plugin Directory 申請、公式ドキュメントリンクを扱う同梱の Turboism プラグイン開発ガイド（`text/markdown`）。 |

リソースはある時点のスナップショットです。サーバーは `resources.subscribe: true` および `resources.listChanged: true` を宣言しており、`GET /mcp` SSE 経由で `notifications/resources/updated` と `notifications/resources/list_changed`（および `Last-Event-ID` リプレイ・`EVENT_GAP` 検出）をプッシュします。

ワークスペースおよびレイアウトリソースは、診断コードとともに `availability: "UNAVAILABLE"` を正常に返す場合があります。これは型付きホスト状態であり、権限拒否（`-32001`）、リソース不在（`-32002`）、未対応の機能（`-32003`）、タイムアウト（`-32004`）、キャンセル（`-32800`）に対する JSON-RPC エラーとは異なります。

### リソーステンプレート

- `turboism://active/model/parameters/{parameterId}`
- `turboism://active/model/parameters/{parameterId}/bindings`

### プロンプト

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

プロンプトは引数を受け付けません。2 つの診断プロンプトは、変更操作を明示的に禁止します。

## 機能

| 機能 | ユーザーへの効果 |
|---|---|
| `mcp.streamable-http` | 数値ループバック上でトークン保護された MCP Streamable HTTP を提供します（変更系操作は Bearer 必須）。 |
| `mcp.tools` | 248 個の型付きツールワークフローを公開します。 |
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
| `cubism.mesh.automesh-algorithms` | 登録済み AutoMesh アルゴリズムの検査、選択、構成、実行を行います。 |
| `ui.appearance.modify` | ArtMesh、デフォーマ、パーツ、パラメーターグループ、パラメーターに対する任意のパレットラベル文字色の上書きを適用します。 |

## 権限

| 権限 | スコープ | 要求する理由 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | アクティブなモデルオブジェクト、Core メタデータ、統計、テクスチャメタデータを読み取ります。 |
| `turboism.cubism.parameter.read` | `application` | ツール面でのパラメーター読み取り意図を宣言します。実際のパラメーター読み取りは実行時に上記のモデル読み取り権限によって強制されます。 |
| `turboism.cubism.project.read` | `application` | アクティブなプロジェクト、ワークスペース、レイアウト、テーマ状態を読み取ります。 |
| `turboism.cubism.model.write` | `application` | 型付きのモデル、パラメーター、バインディング、履歴、モデル設定の書き込みを適用します。 |
| `turboism.cubism.edit` | `application` | MCP 経由で要求されたネイティブ Undo 対応の変形パスおよびスキニング編集を実行します。 |
| `turboism.cubism.mesh.automesh.contribute` | `application` | `AutoMeshAlgorithmRegistry` を通じて登録済み AutoMesh アルゴリズムを検査、選択、構成、実行します。 |
| `turboism.ui.file-chooser.request` | `application` | セッション内のファイル許可を発行する前に、ファイル選択画面でユーザーの承認を求めます。 |
| `turboism.file.read` | `application` | loopback エンドポイントを公開する前に MCP 接続ファイルのメタデータ（存在、所有者、シンボリックリンク検査）を検証します。 |
| `turboism.file.write` | `application` | 直接 Editor `SAVE` コマンドを許可し、MCP 状態ディレクトリに所有者専用の loopback 接続ファイルを書き込みます。 |
| `turboism.network.fetch` | `application` | 型付きの外部アプリケーション設定コマンドを許可し、Origin 保護付きの loopback HTTP トランスポートをバインドします。 |
| `turboism.process.run` | `application` | 型付きの外部アプリケーション設定コマンドを許可します。 |
| `turboism.mcp.connection.publish` | `application` | 権限が承認された自動化プラグインに、ループバックエンドポイントをプロセス内ランタイム交換経由で公開します。 |
| `turboism.action.register` | `application` | ローカルの MCP 接続ウィンドウを開くアクションを登録します。 |
| `turboism.plugin.lifecycle.observe` | `application` | `PluginLifecycleEvent` を購読し、ポーリングなしで `turboism://plugins/catalog` の `notifications/resources/updated` 通知をプッシュします。 |
| `turboism.plugin.catalog.read` | `application` | ホストパスを公開せずにインストール済みプラグインカタログ、詳細メタデータ、および機械可読なホスト開発契約を読み取ります。 |
| `turboism.plugin.package.inspect` | `application` | ユーザー認可済みファイルグラント経由で JAR/ZIP プラグインパッケージのゼロ実行オフライン事前検査を実行します。 |
| `turboism.plugin.dev.reload` | `application` | ユーザー認可済みファイルグラント経由でコアおよび自身以外の開発プラグインに対する制御付きホットリロードと有効化切り替えを実行します。 |
| `turboism.config.plugin.read` | `application` | MCP サーバー設定を読み取ります。 |
| `turboism.config.plugin.write` | `application` | MCP サーバー設定の変更を保存します。 |
| `turboism.ui.settings.contribute` | `application` | プラグイン設定に MCP サーバーコントロールを追加します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューに **MCP 接続** を追加します。 |
| `turboism.ui.appearance.modify` | `application` | Cubism UI パレット API を通じて任意のパレットラベル文字色の上書きを適用します。 |
| `turboism.event.subscribe` | `application` | Cubism のドキュメント、履歴、モデル更新、選択、テクスチャアトラスのライフサイクルイベントを購読し、ポーリングせずに SSE 経由で MCP リソースサブスクリプション通知をプッシュし、モデルやアクティブドキュメント変更時に開いている MCP ドラフトセッションを無効化します。 |
| `turboism.cubism.model.observe` | `application` | Cubism の履歴、モデル更新、選択、テクスチャアトラスのライフサイクルイベントを監視し、ポーリングせずに SSE 経由で MCP リソースサブスクリプション通知をプッシュし、Undo・Redo やモデル編集時に開いている MCP ドラフトセッションを無効化します。 |
| `turboism.cubism.selection.observe` | `application` | Cubism の選択変更を監視し、ポーリングせずに SSE 経由で MCP リソースサブスクリプション通知をプッシュします。 |

診断拡張によって `host.unsafe`、パフォーマンス、ファイル読み取り、設定、イベント、UI 変更の権限が追加されることはありません。

## プライバシーとデータ

### ネットワーク

サーバーは `127.0.0.1` でのみ待ち受けます。リクエストの `Host` ヘッダーはループバック（`127.0.0.1`、`localhost`、または `[::1]`、任意で `:port` 付き）を指す必要があり、受け入れ可能なループバックオリジン、MCP プロトコルとセッション、1 MiB 以下の本文、および設定済みのレート制限が必要です。変更系ツール呼び出しとセッション終了にはさらに `Authorization: Bearer <トークン>`（`mcp.token` の内容）が必要で、読み取り専用メソッドには認証は不要です。システムプロパティ `turboism.mcp.requireAuthForRead=true` を設定すると、読み取り系を含むすべての `tools/call`、`resources/read`、および初期化後のディスカバリーメソッド（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list`、`prompts/get`）に Bearer 認証が必須になります。リモートアクセス用には設計されていません。

### ローカルデータ

プラグインは、接続メタデータ、ユーザー単位の Bearer トークン、stdio ブリッジソースのみをプラグイン状態ストレージへ所有者権限で書き込みます。POSIX システムでは、所有者のみの権限を設定しようとします。診断およびモデルリソースは、生のファイルシステムパス、ネイティブホストオブジェクト、画像バイトを公開しません。

`turboism://environment/diagnostics` は `DiagnosticReport.Problem.path()` を省略し、問題リストを制限し、メッセージを 1 行に変換し、メッセージ長を上限設定し、Unix パス、Windows パス、`file:` URI を伏せます。

### テレメトリー

このプラグインからテレメトリーが送信されることはありません。プラグイン ID を付して、プラグインのライフサイクルおよび障害の記録が Turboism のセッションログと Cubism のホストログに表示される場合があります。

## 状態と制限

- **ステータス:** プレビュー。
- 安定したデフォルトポートは `43123` です。`turboism.mcp.port=0` を明示的に設定した場合のみエフェメラルポートを選択します。`turboism.mcp.requestsPerMinute` は高度なレート制限システムプロパティです。`turboism.mcp.requireAuthForRead`（`true`/`false`、デフォルト `false`）を設定すると、読み取り系 `tools/call`、`resources/read`、およびディスカバリーメソッド（`resources/list`、`resources/templates/list`、`tools/list`、`prompts/list`、`prompts/get`）にも Bearer トークンが必須になります。
- `GET /mcp` SSE ストリーム、`resources/subscribe` / `resources/unsubscribe`、`notifications/resources/updated`、`notifications/resources/list_changed`、`Last-Event-ID` リプレイ（`EVENT_GAP`）、非同期ジョブの `notifications/turboism/job_completed` / `awaitTimeoutMs` をサポートしています。進行状況通知、`tools`/`prompts` のリスト変更通知、および MCP Tasks は未実装です。
- MCP プラグインは `turboism.ui.workspace.modify` を宣言していないため、ワークスペース切り替えおよびデフォルトレイアウトの変更は MCP 経由では意図的に利用不可です。
- ハンドルベースの `EditorFileCommandRequest` ワークフロー（`.cmo3`/`.can3` を開く、PSD インポート、別名保存、CSV 入出力、テンプレート入出力、物理演算エクスポート、バンドルスコープ書き込み付与による組み込み MOC3 エクスポート、アニメーションシーンインポート、モーションエクスポート、モデル置換）は、生のファイルパスを受け取らずに `turboism.files.request_grant` からの 1 回限り `UserFileHandle` 認可を使用する専用の `turboism.documents.*` ツールとして公開されています。このうち `turboism.documents.import_scene_from_animation` は単一のアニメーションドキュメント Undo グループにまとめられますが、外部ファイルへの副作用は Undo 不可であり、ネイティブ `EXECUTED` はディスク永続化や再オープン確認の証明ではありません。
- 汎用 SDK 呼び出し、リフレクション、任意のネイティブメンバー、シェル実行、生のパス、ダイアログ自動化、ライフサイクル登録 API は公開されません。
- パフォーマンスサンプリング、キャンバス/プロファイル、テクスチャのピクセル入力、スクリーンショット、バイナリリソースは、独自の権限および正確なホスト証跡要件を持つ独立した将来の機能のままです。テクスチャライブラリの追加・削除、物理演算プリセット/シミュレーション、アニメーション編集/エクスポート、アトラス配置計画・適用は上記の型付きツールで提供されます。
- 削除は破壊的です。デフォルトでは参照されているオブジェクトを拒否します。カスケードは明示的に要求する必要があります。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| MCP クライアントが接続できない | **Turboism → MCP 接続** を開き、プロセスが実行中であることを確認し、表示された正確なループバックアドレスを使用します。ポート `43123` が使用中なら、競合プロセスを停止するか明示的な高度なポート設定を使います。 |
| リクエストがディスパッチ前に拒否される | メソッド、オリジン、セッション、MCP プロトコルバージョン、本文サイズ、コンテンツタイプ、レート制限を確認します。 |
| リソースが `UNAVAILABLE` を返す | アクティブなドキュメント/モデル状態と正確なホスト機能の受け入れを確認してください。空の成功値として扱わないでください。 |
| リソースが権限拒否を返す | プラグインディスクリプターの許可と、上記で指定した特定のランタイム権限を確認します。 |

## 変更履歴

### 0.68.64

- `DeformPathLifecycleEvent`、`ModelExtensionLifecycleEvent`、および `BlendShapeLifecycleEvent` ライフサイクルイベントと対応するインターセプト権限（正規 `PermissionIds` 98 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。

### 0.68.63

- `PhysicsSimulatorLifecycleEvent` ライフサイクルイベントと対応するインターセプト権限（正規 `PermissionIds` 95 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。

### 0.68.62

- MCP 接続ウィンドウのクライアント設定プリセットを 11 種類に拡張し（WorkBuddy / CodeBuddy、Cursor、VS Code / Copilot、OpenCode、Gemini CLI、TRAE / Qoder / Cline / Kiro を追加）、選択 UI をタブからクライアント別ヒント付きのドロップダウンに変更しました。

### 0.68.61

- `ModelingCommandLifecycleEvent` ライフサイクルイベントと対応するインターセプト権限（正規 `PermissionIds` 93 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。

### 0.68.60

- `ImportLifecycleEvent` ライフサイクルイベントと対応する監視・インターセプト権限（正規 `PermissionIds` 92 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。

### 0.68.59

- `ModelingTempSnapshotLifecycleEvent` および `ModelingSoloLifecycleEvent` ライフサイクルイベントと対応するインターセプト権限（正規 `PermissionIds` 96 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。

### 0.68.58

- `turboism.ow.model_settings` に `extend_texture_edge_color` アクション（Cubism 5.0.03–5.3.05、デフォルト 8 px）を追加し、アトミックな PNG 書き戻しと同期 GPU テクスチャ再読み込みに対応。また `update_texture_settings` での相対パス保存と同期 GPU テクスチャ再読み込みを修正。

### 0.68.57

- `DeformBrushLifecycleEvent`、`ModelingGuideLifecycleEvent`、`ArtMeshMirrorLifecycleEvent` ライフサイクルイベントと対応するインターセプト権限（正規 `PermissionIds` 88 件）に合わせて、同梱のプラグイン開発ガイド、MCP ヘルプカタログ、および SDK カバレッジ台帳を更新しました。
- パラメータ化エディターコマンド `generate_mesh_in_modeling_mode` および `generate_mesh_in_mesh_editor_mode` にオプションの `preset`（`light`、`standard`、`heavy`、`deformation`）と残り 5 項目のネイティブ `MeshGenerateSetting` パラメータ（`innerMargin`、`minMargin`、`densityScale`、`minBoundsPt`、`thresholdAlpha`）を追加し、`innerDensity` の下限を `0` に緩和しました。

### 0.68.55

- `turboism.export.moc.plan` / `execute` において、ネイティブ `NIZIMA` デュアル解像度 3 バンドル書き出し（`export.zip`・`preview.zip`・`original.zip`）に対応。`settings.nizimaModelName`・`settings.nizimaPreviewTextureScale`、保存済み `.cmo3` の検証、統合ピクセル予算チェック、`MOC_NIZIMA_PACKAGE` マニフェスト出力を追加（`SDK` モードは変更なし）。

### 0.68.54

- `turboism.documents.export_physics_settings` に任意の `ignorePhysicsFps` パラメータを追加し、任意の `backgroundColor`（`#RRGGBB`/`#RRGGBBAA` 16 進文字列または正規化 RGBA オブジェクト）を指定できる `turboism.documents.export_model_as_png` および `turboism.documents.export_model_as_psd` ツールを追加しました。

### 0.68.53

- 型付き `texture_atlas` Editor コマンド契約（`turboism.editor_commands.execute`）にオプションの `autoInsertType`（`VISIBLE`・`ALL`・`NONE`）および `autoLayout`（`enabled`・`margin`・`allowRotation`・`useModelImageBounds`・`scale`）パラメーターを追加し、初回テクスチャアトラス作成時のネイティブ自動配置を同期実行できるようにしました。

### 0.68.52

- 認証情報不要の stdio ブリッジと現在のツール形状・スコープ設定を使用する **Mistral Vibe** 向け TOML 設定出力を追加しました。
- パラメータ化 `lipsync` コマンド契約にオプションの `fitCurve`（既定値 `true`）とベイク設定を公開し、ネイティブベジェ曲線フィッティングおよびフレーム単位の生ベイクモードに対応しました。

### 0.68.51

- モデリングビューの一時スナップショット状態取得ツール（`turboism.temp_snapshot.get`）およびスロット制御ツール（`turboism.temp_snapshot.control`）を追加し、全 21 個の審査済み Cubism Editor バージョン（`5.0.00`–`5.3.05`）で 4 つのネイティブ一時スナップショットスロットの操作（`save`、`show`、`toggle`、`hide`）に対応しました。

### 0.68.50

- `turboism.motion_sync.apply`（`operation="bake"`）の入力スキーマに `options`（`makingCurve`、`adjustTrackLength`、`audioLevelLimit`、`audioLevelEffectRatio`）および `target`（`animationName`、`sceneGuid`、`trackGuid`）を明示し、ネイティブのカーブフィッティング・線形簡略化およびトラック／シーン／ワークエリア境界同期と整合させました。

### 0.68.49

- モデリングビューのソロモード操作ツール（`turboism.modeling.solo.read`、`turboism.modeling.solo.write`）と読み取り専用リソース `turboism://active/modeling/solo`（Cubism 5.3.00+ のソロ不透明度・カラー表示制御を含む）を追加しました。
- 単一の UI スレッドスナップショットで最大 32 個の対象読み取り専用ツールと後方 `$ref` 解決を原子的に実行するツール（`turboism.transaction.read_batch`）を追加し、`turboism.render.pick` を矩形領域のヒットテストと任意の分離ポーズオーバーライドに対応させました。

### 0.68.48

- OWViewer を開かずにネイティブ CRI MotionSync エンジンの情報を取得し、WAV ファイル許可またはモノラル PCM サンプルから EDT 外でステートレスなヘッドレス音声解析を実行するツール（`turboism.motion_sync.analyze_headless`）を追加しました。

### 0.68.47

- 宣言的オーサリング意図の読み取り専用コンパイラ（`turboism.authoring.intent.compile`）と単一トランザクション適用ツール（`turboism.authoring.intent.apply`）を追加し、`axis`・`physics` 意図、`expectedState` CAS 検証、`geometrySafety` ゲートに対応しました。

### 0.68.46

- `turboism.ui.workspace.modify` 権限（正規 `PermissionIds` 83 件）に合わせて同梱のプラグイン開発ガイドと MCP ヘルプカタログを更新しました。

### 0.68.45

- `turboism.model_objects.read` と `turboism.drawables.read` に、読み取り専用かつリビジョン状態に紐付いた削除影響プレビュー（`preview_delete`、`preview_remove`）および双方向オブジェクト参照グラフ（`relations`）操作を追加しました。

### 0.68.44

- Cubism 5.3.00+ 向けに `fade_setting`（`-1` 継承値および任意の `scope`）と `reflect_fade`（任意の `sourceModelTrackName` および `targetSceneNames`）の MCP パラメータ化コマンド契約を拡張しました。
- `EditorSceneExportScope` を通じて、MCP のモーション・動画・アニメーション GIF・PNG 連番エクスポートオプションで任意の `sceneScope`（`ACTIVE_SCENE`、`EXPORT_FLAGGED_SCENES`、`EXPLICIT_SCENES`）に対応しました。

### 0.68.43

- 「インストールと有効化」に、同梱インストーラーと並べてプラグインマーケット配信を明記しました。

### 0.68.42

- 自動連続ループバックポートフォールバック（`autoPortFallback`、デフォルト `true`）と `instances/<instanceId>.json` のインスタンス別ディスカバリレジストリ（所有者検証付きクリーンアップ）を追加し、複数の Cubism Editor インスタンスで MCP を同時実行できるようにしました。
- `TurboismMcpBridge` に `--list-instances`、`--instance`、`--project`、`--endpoint` 指定（および `TURBOISM_MCP_*` 環境変数）、2 ディレクトリ監視の `WatchService` ディスカバリ、ACP インスタンス自動ピン留めを追加しました。

### 0.68.41

- `PartPackageService` と `UserFileAccessService` のファイル許可に裏打ちされたダイアログなしの `.cmp3` Cubism パーツパッケージ検査・エクスポート・インポートツール（`turboism.documents.inspect_part_package`、`turboism.documents.export_part_package`、`turboism.documents.import_part_package`）を追加しました。
- `ExternalAppLinkStateChangedEvent` とあわせて `ExternalAppLinkLifecycleEvent.After` を購読し、外部アプリケーション連携のライフサイクル変更時に MCP リソース更新通知をプッシュするようにしました。

### 0.68.40

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.68.39

- `turboism.parameter_controller.read` および `turboism.parameter_controller.apply` を拡張し、全 4 種の評価モード（`SINGLE_POINT_POSITION`、`DIRECTION`、`AIM`、`AREA_POSITION`）、接触クランプフラグ（`enablePreStartContact`、`enablePostEndContact`）、トラック横断の `targetTrackGuid`、マーカーの `pointColor`、および Cubism 5.3+ の `selectLock` に対応しました。

### 0.68.38

- アニメーションリソースツリーの検査および Undo 保護付き編集ツール（`turboism.animation.resource.read`、`turboism.animation.resource.write`）と、ディレクトリバンドルおよび決定論的 ZIP アーカイブに対応する 2 段階・ダイアログなしのアニメーション収集エクスポートツール（`turboism.export.collected.plan`、`turboism.export.collected.execute`、`turboism.export.collected.result`、`turboism.export.collected.cancel`）を追加しました。

### 0.68.37

- `MotionSyncService` と `UserFileAccessService` のファイル許可に裏打ちされた MotionSync プリセット管理（`turboism.motion_sync.presets`）、単体 `.motionsync3.json` エクスポート/インポート（`turboism.motion_sync.io`）、およびイベント駆動の Original Workflow Viewer 音声プレビュー・解析ツール（`turboism.motion_sync.ow_preview`）を追加しました。

### 0.68.36

- セッション所有のイベント駆動 MCP ドラフトセッション（`turboism.draft.create`、`turboism.draft.stage`、`turboism.draft.preview`、`turboism.draft.publish`、`turboism.draft.cancel`）を追加し、非破壊の候補プレビュー差分、楽観的リビジョン固定（`STALE_STATE`）、および単一 Undo ステップでのアトミック公開に対応しました。

### 0.68.35

- `turboism.render.pose_grid` と `turboism.render.interpolation` の UI スレッド上でのライブパラメーター変更およびオーサリングトランザクションを、分離された読み取り専用ソフトウェアポーズ評価器（`software.pose_evaluator`）へ置き換え、Undo 履歴やライブスライダーへの副作用なしに `X-Turboism-Read-Only` クライアントから利用可能な読み取り専用ツールとして再分類しました。

### 0.68.34

- 明示的な ROI／ターゲット自動フレーミング、正確な可逆 `modelToPixelTransform`、およびワイヤーフレーム・変形ひずみヒートマップ・デフォーマ階層・バウンディングボックス・分離・背景減光オーバーレイを切り替えて出力する読み取り専用のフルモデルソフトウェア診断検査ツール（`turboism.render.inspect`）と、読み取り専用の CPU ヒットピッキングツール（`turboism.render.pick`）を追加しました。

### 0.68.33

- 専用の有界エグゼキューター上で動作するイベント駆動の MCP Streamable HTTP SSE ストリーム（`GET /mcp`）、Turboism SDK `EventBus` に直接接続された `resources/subscribe` / `resources/unsubscribe`、`Last-Event-ID` リプレイと決定的な `EVENT_GAP`（`409 Conflict`）検出を備えた有界セッションリプレイカーソル、全 7 つの非同期ジョブドメインにおける `notifications/turboism/job_completed` 通知と有界 `awaitTimeoutMs` 待機、および `TurboismMcpBridge` の自動コンパニオン SSE リーダーを追加しました。

### 0.68.32

- SDK プラグイン利用者ガードが MCP の `AutoFace` 利用を認識できるよう、`McpAutoFaceDomain` で `AutoFace` 型バインディングを明示しました。

### 0.68.31

- 新しい `NativeExpressionPoseService` の `UserFileHandle` 保存オーバーロード（`saveExpressionTo`、`savePoseTo`）を MCP SDK カバレッジ台帳（`mcp-sdk-coverage.json`）に登録しました。
- BlendShape、Parameter Interpolation、Rotate3D、AutoYure、AutoFace、Parameter Controller の各 MCP ドメインで共通プリミティブと Wave 1 ネイティブ拡張ツール基盤を統合し、`McpParameterInterpolationDomain` のモデル未選択および上限超過エラーを `NO_ACTIVE_MODEL` / `BUDGET_EXCEEDED` に統一しました。

### 0.68.30

- ネイティブ 3D 回転（`turboism.rotate_3d.read`、`turboism.rotate_3d.apply`、Cubism 5.1.00–5.3.05）、パラメータコントローラー（`turboism.parameter_controller.read`、`turboism.parameter_controller.apply`、Cubism 5.2.00–5.3.05）、および顔のモーション自動生成（`turboism.auto_face.status`、`turboism.auto_face.apply`、Cubism 5.0.00–5.3.05）ドメインを追加し、`expectedState` 楽観的同時実行トークンとスタンドアロンネイティブ Undo リードバックに対応しました。

### 0.68.29

- Cubism Editor 5.0.00–5.3.05 向けに、UI パレットのパラメーターフォルダーとは区別されるまばたき・リップシンク効果パラメーターグループツール（`turboism.effect_parameter_groups.read`、`turboism.effect_parameter_groups.apply`）を追加しました。
- Cubism Editor 5.1.00–5.3.05 向けに、MotionSync 設定の読み取り・Undo 対応置換・非ダイアログ WAV ベイクツール（`turboism.motion_sync.read`、`turboism.motion_sync.apply`）を追加しました。
- Glue 頂点ウェイト編集（`turboism.glues.read` のウェイト読み取り、`turboism.glues.write` の `set_vertex_bindings`）および `turboism.parameter_bindings.write` のトランザクション対応 `GLUE` パラメーターバインディングを追加しました。
- `turboism.authoring.blend_shapes.read`/`.apply` を拡張し、`delete_key`、`unbind`、`move_key`、`drawOrder`、`multiplyColor`、`screenColor` のブレンドシェイプ編集に対応しました。
- `turboism.authoring.properties.read`/`.write` に Cubism 5.3 Part プロパティの読み書き（`alphaComposition`、`multiplyColor`、`screenColor`、`maskIds`、`defaultOrder`、`shortName`、`editColor`、`sketch`）および `Drawable#setAlphaComposition` を追加しました。
- `turboism.authoring.masks.read`/`.write` に任意の `kind` セレクター（既定 `art_mesh`、`part` 対応）を追加し、Cubism 5.3 Part クリッピングマスクと `invertClippingMask` の一括更新に対応しました。
- ステートレスな `turboism.authoring.mirror.*` ドメイン（`warp`、`inspect`、`apply`、`art_mesh.read`、`art_mesh.control`）を追加し、`McpSdkCoverageGuardTest` を公開 `dev.turboism.sdk.cubism` 面の自動スキャンへアップグレードしました。
- `turboism.export.moc.*` を Cubism 5.0.00–5.3.05 へ拡大し、`settings.targetFormat` と正規化ネイティブ `model3.json` 出力に対応するとともに、`McpRegisteredTool` 登録整合性を厳格化しました。
- 12 個のハンドルベース `turboism.documents.*` ワークフローツール（CSV 入出力、テンプレート、物理/モーション/組み込み MOC3 エクスポート、アニメーションシーンインポート、モデル置換）、`turboism.documents.open` の `.can3` 対応、`turboism.files.request_grant` の `bundleScoped` 付与を追加しました。
- `turboism.animation.*` と `turboism.export.animation.*` のゲートを Cubism 5.0.00–5.3.05 に揃え、`RuntimeAnimationExporter` 整合性と新しいタイムライン操作（`addTrack`、`addChildTrack`、`setTrackUserDataEvent`、`removeTrackUserDataEvent`、`setAttributeProperties`）を追加しました。

### 0.68.28

- Cubism Editor 5.1.00–5.3.05 向けにネイティブの揺れ自動生成（`AutoYure`）検査ツール（`turboism.auto_yure.read`）と独立ネイティブ Undo 対応オーサリングツール（`turboism.auto_yure.apply`）を追加しました。
- 検証済み Glue 作成および Cubism 5.3 Part 合成セッター（`useOffscreen`、`invertClippingMask`、`enableDrawOrderGroup`）を各 MCP ドメインへ追加し、SDK API 下限を `[0.70.20,)` に引き上げました。
- `turboism.authoring.interpolation.read`/`.apply` により ArtMesh/Warp/Rotation 全体のパラメーター補間（`LINEAR`、`ELLIPSE`、`SNS_CURVE`）を一般化し、旧 `.apply` エンドポイントを CAS 保護・トランザクション適格な `.write` ツール（`model_objects.write`、`parameters.write`、`parameter_bindings.write`、`parameters.update_definition`）へ置き換え、`drawables.*` と `textures.psd.*` ドメインを追加しました。

### 0.68.27

- Cubism 5 の ArtPath 検査・編集ツール（`turboism.art_paths.read`、`turboism.art_paths.write`）を追加し、各 MCP モデルツールで `art_path` オブジェクト種別に対応しました。
- MCP の ArtMesh テクスチャ輪郭抽出を共通の `ContourTracer`（自己交差フォールバック保護付き）へ委譲しました。
- ワイヤー契約やランタイム動作を変更せずに、共通の MCP ドメインエラーコード変換、`parent_space` スナップショット検証、およびランドマークリグ入力解析ヘルパーを統合しました。

### 0.68.26

- `requireAuthForRead` 有効時に読み取りおよびディスカバリーメソッドへ Bearer 認証を強制しました。
- `McpConnectionWindow` にインラインフィードバック、空状態表示、および更新ステータスを追加しました。
- ArtMesh・Warp・Rotation デフォーマにおける既定・非既定軸・共有フォーム・不透明度キーフォームの書き込みを解放しました。

### 0.68.25

- 同梱の Live2D アニメーション、Cubism 5 高度な機能、顔・頭部仕上げガイドリソースを公開し、`animate_live2d_model` ワークフロープロンプトを追加して `rig_live2d_model` から誘導するようにしました。
- 選択・バッチ・モデル全体および Undo 対応トランザクションをサポートする宣言的 ArtMesh ツール（`inspect_silhouette`、`apply_declarative`）を公開しました。
- ArtMesh ジオメトリツールを 0.70.17 のソースベース自動メッシュ契約へ揃え、プラグイン開発ガイドに Python スクリプトプラグインの説明を追加しました。

### 0.68.24

- 同梱の上級リギングおよび Live2D 概念ガイドリソースを公開し、`rig_live2d_model` プロンプトから誘導するようにしました。
- 同梱のプラグイン開発ガイドリソースを公開し、公式ドキュメントおよび公開 SDK リンクを備えた `develop_turboism_plugin` ワークフロープロンプトを追加しました。
- プラグイン開発ガイドとプロンプトに Python SDK、Python プラグイン、Python スクリプト、パッケージング、Manage Plugins 有効化、および Plugin Directory 申請ワークフローを追加しました。

### 0.68.23

- バッチの `operations` を標準配列スキーマとして公開し、任意のネストフィールドを明記して MCP クライアントがネストプロパティスキーマを保持できるようにしました。
- すべてのスキーマ問題を 1 回の応答で報告し、`translate.x`/`translate.y`、`scale.x`/`scale.y`、`bounds` エイリアスを競合重複なしで受け入れるようにしました。
- ネイティブ Cubism デフォームパス向けの `turboism.authoring.deform_paths.inspect` と `turboism.authoring.deform_paths.apply` を追加しました。
- `turboism://active/canvas/hints` とアクティブドキュメントリソース経由でキャンバスヒント警告を公開しました。
- 同梱の Live2D モデリングリファレンスに連結性、髪、まつげ、口、パラメーター、アトラスのルールを追加しました。

### 0.68.22

- 同梱のモデリングリファレンスで Live2D のまばたき・笑顔・呼吸の物理演算ガイダンスを明確化しました。

### 0.68.21

- プラグイン設定からサーバー上限を構成できるようにし、各セッションが独自の結果を保持するようにしました。

### 0.68.20

- 画像グループと進行状況ダイアログの SDK カバレッジを更新しました。

### 0.68.19

- 同梱の `turboism://guides/modeling-reference` リソースを拡張し、白目マスクによるまばたき/笑顔連動、口のレイヤー/クリッピングと口腔パース、4 パラメーター眉分離、目/胸/衣装のブレンドシェイプ物理、呼吸スケーリング、着脱衣装トグルを追加しました。

### 0.68.18

- Antigravity からのツールアクセスを改善し、Cubism の Undo 操作を検証しました。

### 0.68.17

- ネイティブのリグ補間検査と、より少ないリクエストでのモデリングデータ読み取りに対応しました。

### 0.68.16

- モデルタブの切り替え、参照モデルの保護、パラメーターとデフォーマの転送、および Warp / Rotation インスペクター属性の編集に対応しました。

### 0.68.15

- サーバー指示文にリソース探索とリビジョン確認の説明を追加しました。

### 0.68.14

- テクスチャアトラスウィンドウ制御、占有率メトリクス、および 16384px テクスチャ対応を強化しました（`#513`）。

### 0.68.13

- ArtMesh テクスチャ検査および制約エッジ/リングメッシングを追加しました（`#499`）。
- ArtMesh・テクスチャアトラス・デフォーマの視覚検査とインスペクター名/ID 編集を追加しました（`#501`）。
- プロジェクト保存、ランタイムエクスポートバンドル、およびテクスチャアトラス編集/アルゴリズム制御を拡充しました（`#500`）。

### 0.68.12

- API 下限を `0.70.7` に引き上げ、Cubism ネイティブのモデルテンプレート管理・適用を公開し、MCP モデリング面を整理しました。
- 3D アニメ頭部 9 軸参照ソルバー、`pose_grid` オーバーレイ、2.5D スカルプト変換、ネストワープ補正、波動物理キャリブレーション、ロスレスワープ細分化、および 3D 髪ドーム運動学を追加しました。
- 振り子セグメント長、出力スケールとウェイト、プリセット優先の物理演算オーサリング、出力スケール調整、`.physics3.json` 交換、カーソル追従、プレイリスト、およびライブ物理演算シミュレーターウィンドウ制御を公開しました。
- ParameterGroup・Parameter・Part・Deformer・ArtMesh 向けにネイティブ `labelColor` と任意のパレット `labelTextColor` スタイリングを公開しました。
- スタンドアロン MCP クライアント向けに同梱の読み取り専用 Live2D モデリングガイドリソース（`turboism://guides/modeling-reference`）と `rig_live2d_model` ワークフロープロンプトを公開しました。

### 0.68.11

- API 下限を 0.70.6 に引き上げ、自動メッシュをネイティブトポロジー書き込みへ切り替え、トポロジー同期を修正し、片側パラメーター軸・部分キーフォーム書き込みと 503 猶予待機に対応しました。

### 0.68.10

- API 下限を 0.70.5 に引き上げ、キャンバス空間評価済み Warp デフォーマの読み書きツールを追加し、管理者所有の Windows プライベート状態 ACL 上でアクティブユーザーアクセスを保持しました。

### 0.68.9

- プラグインが 0.70.4 で初導入された SDK スキニングおよびブレンドシェイプ型をリンクするため、API 下限を 0.70.4 に引き上げました。

### 0.68.8

- PSD インポート、クリッピングマスク、自動メッシュ、ブレンドシェイプ、およびスキニング向けツールを追加しました。

### 0.68.7

- DeepSeek などの外部ハーネスが円滑に接続できるよう、ツールスキーマにオブジェクトルート型を強制しました。

### 0.68.6

- エージェントプロンプト全文を 3 行フィールドに表示し、SHA-256 処理を統合しました。

### 0.68.5

- Cubism 5.3.05 対応を拡張し、SDK カバレッジインベントリを更新しました。

### 0.68.2

- フレームワークのスケジューラーでウィンドウを破棄し、無効化や再有効化後の古い表示タスクを拒否します。

### 0.68.1

- 実際に使用する SDK メンバーに合わせて、必要な Turboism API の下限を [0.70.20,) に引き上げました。

### 0.1.0

- 初回リリース。

## サポートとライセンス

- **プロジェクト Web サイト:** [https://turboism.dev](https://turboism.dev)
- **発行者:** Turboism Contributors
- **ライセンス:** Project License
- **プラグイン ID:** `dev.turboism.plugin.mcp`

## モデルのネイティブ描画

`turboism.render.state({})` の完全な `state` を `expectedState` とし、明示した `width` と `height` を `turboism.render.capture` に渡します。パラメータと選択は変更しません。Runtime が精密バージョン、権限、GPU を検証します。失敗時にキャッシュやサムネイルを返しません。状態取得だけでは描画の可用性を証明しません。

上限：各辺 1024、1,048,576 ピクセル、PNG 3MiB、パラメータ 2048 件。画像がトランザクション結果上限を超えるため、両ツールはトランザクション対象外です。描画中にドキュメント、履歴、姿勢が変化すると画像を破棄します。画像には姿勢、履歴、時刻、寸法、SHA-256 が対応します。原点は左上です。SDK はモデルから画像への行列を公開しないため `modelToPixelTransform` は null です。切り抜き、pose grid と限定検査は後述します。実機受入は未完了です。

## 保存キーフォームの読み取り

`turboism.authoring.meshes.read`、`warps.read`、`rotations.read` は発見済みの `documentId`、`modelId`、`objectId` を要求します。最初は `snapshotId` を省略し offset 0 から開始します。以後は同じ `snapshotId` と `nextOffset` でページを取得します。同一の不変 SDK スナップショットから source/stored データを返し、パラメータ、選択、評価を変更しません。GUID、軸、セル、共有形状、既定値、親 ID を保持します。

ArtMesh の `mesh_form` 行は `opacity` も返します。独立した selector 准入がある場合は有限のネイティブ保存値、未対応 selector または旧 SDK 実装では `null` です。不明を 1 とみなしません。Morph の保存値はクランプせず、通常 form の絶対不透明度とも解釈しません。この観測は不変スナップショットの等価性/CAS に含まれ、頂点・描画順 writer とランドマーク計画は保持します。読み取りは opacity や pose を変更せず、通常キーフォームの管理には `turboism.authoring.keyforms.manage` を使用します。Warp/Rotation の不透明度と保存色は別契約が必要です。

`ordinary_write_support` 行には閉じた `operationSelectors` map が含まれます。対象の種類に応じ ART_MESH_POSITIONS、ART_MESH_DRAW_ORDERS、ART_MESH_VALUES（頂点/順序）、ART_MESH_VALUES_WITH_OPACITY、WARP_CONTROL_POINTS または ROTATION_FORMS を返します。opacity の native selector 拡張は別に調べるため、幾何 PRESENT と opacity ABSENT が共存できます。欠落項目は UNKNOWN、旧 provider は空 map です。スナップショット時の selector 観測であり、reviewedHost/historySelectors/transactionCoordinator/writePermission/form 資格とは別です。PRESENT は書込み許可ではなく、default/shared/Morph/編集状態/CAS/予算/transaction の検査を省略しません。状態変更後は再発見し、writer は実行時にも検証します。動的セッションはこの観測と実際の Warp/Rotation 型を generic deformers.find/all 経由でも保持し、世代 guard を適用します。

座標は SDK の保存値です。画布・ピクセル変換を合成しません。スナップショットは MCP セッションに属し、5 分で期限切れになります。上限：16 件、各 4MiB、合計 16MiB のシリアライズ行、100,000 行、各ページ 512 行/240KiB。文書・履歴が変わった場合は再取得します。完全な SDK 状態を将来の CAS 用に保持しますが、token は書込権限を与えません。通常キーフォームの管理には `turboism.authoring.keyforms.manage` を使用します。実機受入は未完了です。

### 復元必須のポーズスキャン

任意の `expectedState`、`operationId`、`width`/`height`、`poses`、`timeBudgetMs`、および `restorePolicy:"always"` を `render.pose_grid` に渡します。各ポーズは一意な `label` と、`{parameterId: value}` または `[{parameterId,value}]` 形式の `values` を持ちます。部分ポーズは前のポーズではなく元のベースラインに対する差分です。このツールは読み取り専用（`software.pose_evaluator`）であり、UI スレッドで不変スナップショットを 1 回取得してオフスレッドで評価・ラスタライズするため、ライブパラメーターを変更せず、オーサリングトランザクションも開かず、Undo エントリも作成しません（`receipt` と `transactionOutcome` は `null`）。

上限は 9 ポーズ、6 対象パラメーター、合計 1,048,576 ピクセル、PNG 合計 3 MiB、結果メタデータ 240 KiB、計画/ベースラインメタデータ 128 KiB です。`render.capture` と `render.pose_grid` は、ネイティブラスターピクセル座標（左上原点、右が x、下が y）で任意の `crop:{x,y,width,height}` を受け付けます。入力の `width`/`height` は最大 1024 のフルラスター寸法のままであり、`crop` はラスター内に完全に収まる正の矩形でなければなりません。`renderWidth`/`renderHeight` が元のラスターを表し、元ピクセル = 出力ピクセル + crop 原点となります。`modelToPixelTransform` は `null` のままです。

## ArtMesh クリッピングマスク

ネイティブ PSD オープンはインポートバージョンの確認ダイアログを出す場合があるため、アクティブモデルを確認する前に完了させてください。
`turboism.documents.read` を更新して `turboism.documents.wait_ready` を確認し、対象の `documentId` と `modelId` を一貫して使用します。
`turboism.authoring.masks.import_psd` を `dryRun:true`、`overwritePolicy:"SKIP_EXISTING"` でプレビューし、`plannedCount`、`conflictCount`、`skippedCount` および最大 64 件の提案割り当てと PSD レイヤーバインディングを確認します。後続ページでは `nextLayerOffset` を `layerOffset` に渡し、モデル全体へ適用する際は `dryRun:false` でオフセットを省略します。手動マスクを意図的に置き換える場合のみ `OVERWRITE_EXISTING` を使用します。

`turboism.authoring.masks.read` は最大 64 個の対象 ID を読み取ります（既定の探索は最大 256 個の固有 ArtMesh、直接検査は `includeDependencies:false`）。個別の修正には `turboism.authoring.masks.write` へ `replacements:[{objectId,maskIds,inverted}]` を送信し、空の `maskIds` でマスクを解除します。確認済みの影レイヤーには `turboism.authoring.properties.write` で `colorComposition` を `MULTIPLY`、発光ハイライトには `ADD` を設定できます。

## ソースレベルのオブジェクトプロパティ

`authoring.properties.read` は `kind` と `objectId`、または `targets` 配列を受け付けます。古いスコープを拒否するため `documentId` と `modelId` を渡してください。`authoring.properties.write` は最大 64 対象を受け付け、各対象には `kind`、`objectId`、および空でない `properties` パッチが必要です。

両デフォーマ種別とも `name`、`id`、`partId`、`parentDeformerId`、`opacity`、`multiplyColor`、`screenColor` に対応しています。親デフォーマを切り離すには `parentDeformerId` に `[Root]` を指定します。

| 種別 | インスペクターフィールド |
|---|---|
| `rotation_deformer` | `angle` と `baseAngle` は度数法です。正の `scale` は現在のフォームを変更し、ピボット座標と反転は維持します。 |
| `warp_deformer` | `columns` と `rows` は変換の分割数を変更します。再サンプリングにより保存形状が変化する場合があります。 |
| `warp_deformer` | `bezierColumns` と `bezierRows` は既存のハンドルグリッドを変更します。`bezierEditLevel` は 2（既定）または 3 を指定し、事前に `bezierLevels` を確認します。 |

`bezierEditType` は Cubism ドキュメント間で共有されるグローバル設定であるため、変更前にユーザーへ確認し、単一の Warp に対してこのフィールドのみとトップレベルの `confirmGlobalSetting: true` を送信してください（ドキュメント Undo では復元不可）。

## セッションファイル許可

`files.request_grant({operationId,mode,purpose,allowedExtensions})` には認証済み変更リクエストが必要です。`mode` は `READ` または `WRITE`、`purpose` は 200 文字以内の表示可能テキスト、拡張子フィルターは 1–8 件必須です（複数ファイル組み込みエクスポート向けに `bundleScoped: true` に対応）。SDK がネイティブファイル選択画面と権限チェックを管理し、生のパス・ネイティブハンドル・ファイル内容は一切受け渡ししません。`files.grant_status({operationId})` をポーリングして、セッション/プロセス限定の不透明な `grantId` を取得します。

リクエストとグラントは受理から 5 分で更新なしに失効します。`files.revoke_grant({operationId})`、セッション削除、サーバー停止によりブリッジ権限は無効化されハンドルが解放されます。待機可能なネイティブ選択画面はサーバー全体で同時に 1 件のみ、最大 128 件のリクエスト ID が退去なしで保持されます。

## 承認済みモデルの別名保存

`documents.save_as` は `operationId`、`allowedExtensions=["cmo3"]` に限定された同一セッションの `WRITE` `grantId`、`expectedState`（保存オーサリング読み取りの 6 フィールド状態）、および `overwritePolicy`（`REJECT_EXISTING` または `REPLACE_EXISTING`）を受け付けます。グラント消費前とネイティブディスパッチ直前にドキュメント/モデル/履歴を二重検証します。外部ファイルシステムへの副作用であるため Undo 不可であり、`transaction.execute` 内では実行できません。応答喪失時は `documents.file_result({operationId})` を照会してください（最大 128 件保持）。`EXECUTED` はネイティブ `SAVE_AS` の成功復帰のみを記録し、`persistenceVerified` と `reopenVerified` は `false` のままです。

## 完全矩形アトラスジョブ

`turboism.atlas.read` は発見済みの `documentId`/`modelId` と明示的な `maxTotalPixels`（1..67108864）を受け付け、不透明なネイティブターゲットをセッションおよび完全なドキュメント/モデル/履歴/計画状態に紐づけて 5 分間（最大 16 スナップショット）保持します。

`turboism.atlas.plan` は `snapshotId`、`operationId`、ポリシー（`SHELF_HEIGHT_DESCENDING`、`ALGORITHM`、または `EDIT`）を受け取り、書き込みや `operationId` 予約を行わずに `applyRequest` を返します。`turboism.atlas.apply` は任意の `rotationDegrees`・`scale` を含む完全レイアウトを受け付け、`turboism.transaction.execute` 内では同期実行（`transactionEligible: true`）、単独呼び出し時は非同期ジョブとして `turboism.atlas.result` / `turboism.atlas.cancel` で管理されます。`turboism.atlas.window` は対話的な `add_page`、`delete_page`、`resize_page` にも対応します。上限は 512 画像、32 ページ、各辺 8192、総輪郭頂点 8192、投影/リクエスト 240 KiB です。

## 承認済み MOC パッケージ

`turboism.export.moc.plan` は `documentId`/`modelId`、`operationId`、`["zip"]` フィルター限定の同一セッション `WRITE` `grantId`、`writePolicy=REPLACE_AUTHORIZED_FILE`、ネイティブエクスポート設定（任意の `settings.targetFormat`、`settings.textureScale`、`settings.exportType`（既定の `SDK` または `NIZIMA`）、`settings.nizimaModelName`（既定 `model`）、`settings.nizimaPreviewTextureScale` を含む）、および予算（`maxMocBytes` 64..67108864、`maxArchiveBytes` 1..134217728、`maxTotalPixels` 1..33554432）を検証し、`NIZIMA` モードでは保存済み `.cmo3` の利用可否と統合デュアル解像度ピクセル予算も検証した上で不変の `executeRequest` を返します（5 分有効、最大 16 件）。

発行された `executeRequest` をそのまま `turboism.export.moc.execute` へ送信し、`turboism.export.moc.result` でポーリング、ファイル書き込み投入前のキャンセルには `turboism.export.moc.cancel` を使用します。非同期ジョブは Cubism 5.0.00–5.3.05 全般で公式 MOC エクスポートと Core 検査を実行して ZIP をアトミックに書き込みます。既定の `SDK` 単一バンドルモードは変更なく（`export-manifest.json` 形式 `MOC_STATIC_PACKAGE`）、`model.moc3`、`textures/texture_NN.png`、正規化 `model.model3.json`（任意の `.cdi3.json`、`.physics3.json`、`.userdata3.json`、`.pose3.json`、`expressions/<name>.exp3.json`、`HitAreas` を含む）、`export-fidelity-report.json`、および `export-manifest.json` を出力します。`settings.exportType` が `NIZIMA` の場合は、`settings.nizimaModelName`（既定 `model`）を使用して決定的な 3 バンドルアーカイブ（`export-manifest.json` 形式 `MOC_NIZIMA_PACKAGE`：`export.zip`（メイン `textureScale`）、`preview.zip`（`settings.nizimaPreviewTextureScale`）、`original.zip`（保存済み `.cmo3`）、`export-fidelity-report.json`、`export-manifest.json`）を出力します。Undo や自動再試行はなく、結果にはハッシュとメタデータのみが含まれます。

### パラメーター構造の読み取り

`parameters.structure.read` は `documentId`/`modelId` を要求し、有界フォルダー（最大 128 フォルダー、512 パラメーター、192 KiB）、実際のフォルダー/パラメーター混在子順、定義、不透明なネイティブ `guid`、および Combined メタデータを読み取ります。現在値・バインディング・ジオメトリ・ポーズ・選択は変更せず、重複表示 ID や不整合なツリーはフェイルクローズします。

### タブ間リファレンスモデリング

以下の各ツールには `turboism.` プレフィックスを付けてください。タスク全体を通して同じ認証済み MCP セッションを維持します。

1. 参照元モデルを開き、`documents.read({})` を呼び出してユーザーと識別情報を確認します。
2. ネイティブリグ転送を行う場合、`templates.create` で永続的なローカルテンプレートを作成する前にユーザーへ確認し、既存テンプレートを上書きしないでください。
3. 現在の参照元識別情報で `documents.set_reference({documentId,modelId,snapshotId})` を呼び出し、返された `referenceId` を保持します。
4. `allowedExtensions:["psd"]` の `READ` グラントを要求し、ユーザーに対象 PSD を選択してもらいます。
5. `files.grant_status` をポーリングし、グラントと最新のインベントリスナップショットを `documents.import_psd({operationId,grantId,documentSnapshotId})` に渡します。
6. 新しいドキュメント ID とモデル ID を再発見し、`documents.wait_ready({documentId,modelId})` が `ready:true` になるまで有界タイムアウト内でポーリングします。
7. `reference.analyze({referenceId})` を確認し、アクティブ対象に対して `reference.match_parts` または `reference.compare`（`referenceId`、`documentId`、`modelId`）を呼び出します。
8. 候補を確認し、ネイティブテンプレート転送または個別の構造編集を選択します。各変更後に対象を検査してください。
9. 対象を別ファイルとして保存し、検証後に `documents.clear_reference({referenceId})` を呼び出します。

各転送には `referenceId`、対象 `documentId`、対象 `modelId`、および最新の対象 `documents.read` `snapshotId` が必要です。

| 転送ツール | 追加引数 | 上限 |
| --- | --- | --- |
| `reference.transfer_parameters` | `parameterIds` | 一意で未存在の通常パラメーター最大 128 件。フォルダーやペアは移行しません。 |
| `reference.transfer_deformers` | `sourceDeformerId`, `targetPartId` | デフォーマを 1 つ作成。キーフォーム複製・メッシュ再親子付け・ツリー再構築は行いません。 |
| `reference.transfer_rigging` | `templateId`, `artMeshMappings:[{templateArtMeshId,targetArtMeshId}]` | 事前にテンプレートをプレビュー。明示的な 1 対 1 ペア最大 128 件。 |

各セッションは 1 つの参照元をピン留めでき、サーバー全体で最大 8 件（各 2 MiB）の参照を受け付けます。ピン留めされたドキュメントへの MCP セッション横断のモデル書き込みはブロックされます。タブ切り替えには `documents.activate({snapshotId,expectedActiveDocumentId,documentId})`、クローズには `documents.close` を使用し、切り替えのたびにインベントリを更新してください。

### ドキュメント識別情報

`documents.read({})` はドキュメントが開かれていないセッションでも動作し、パスを含まない有界のプロジェクト/ドキュメント/コンテンツ識別メタデータとアクティブドキュメントを返します（モデル/履歴バインディングが利用不可のときは `null`）。上限は 128 ドキュメント、128 コンテンツ、256 関連付け、192 KiB、セッションあたり 16 スナップショット（TTL 5 分）です。

### 承認済み CMO3 および PSD の OPEN

`documents.open({operationId,grantId,documentSnapshotId})` は、`["cmo3"]`、`["can3"]`、または `["psd"]` に限定された同一セッションの 1 回限り `READ` グラントと最新の `documents.read` スナップショットを消費します。`EXECUTED` / `NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS` はネイティブディスパッチからの復帰のみを意味するため、続けて `documents.read` で再発見し、結果が不明確な場合は `documents.file_result` を照会してください。

`documents.read.state.hostObserved=false` は観測済みプロジェクト/ドキュメントがない状態を示す場合があり、Editor コマンドサービスが利用可能であればそれ自体で承認済み OPEN を拒否しません。

### Server-Sent Events (SSE)、リソース購読、およびジョブ待機

- **SSE ストリーム（`GET /mcp`）**: `initialize` と `notifications/initialized` の完了後、`Accept: text/event-stream`、`MCP-Session-Id`、`MCP-Protocol-Version`（`requireAuthForRead` 有効時は `Authorization: Bearer <token>` も必要）を付与して `GET /mcp` ストリームを開けます。ストリームは 4 スレッドの POST リクエストプールから分離された専用の有界エグゼキューターで実行されるため、ツール呼び出しやリソース読み取りを枯渇させません。
- **リソース購読**: `initialize` は `resources.subscribe: true` と `resources.listChanged: true` を通知します。対応するリソース URI で `resources/subscribe` および `resources/unsubscribe` を呼び出せます（未知の URI は JSON-RPC `-32002`）。サーバーは Turboism SDK `EventBus`（`ProjectDocumentLifecycleEvent.After`、`HistoryLifecycleEvent.After`、`ModelUpdateEvent.After`、`SelectionChangedEvent`、`TextureAtlasLifecycleEvent`、`PluginLifecycleEvent`）を直接購読し、ポーリングなしで `notifications/resources/updated` と `notifications/resources/list_changed` をプッシュします。
- **リプレイカーソルと `EVENT_GAP`**: 各セッションは単調増加シーケンス ID 付きの有界リングバッファーを保持します。`Last-Event-ID: <seq>` で再接続すると欠落イベントを順序通りリプレイし、`<seq>` が保持下限より古い場合は HTTP `409 Conflict` と `code: "EVENT_GAP"` を返して最新スナップショットからの再同期を促します。
- **非同期ジョブ完了と `awaitTimeoutMs`**: すべての非同期ジョブドメインは終了遷移時に `notifications/turboism/job_completed` をプッシュし、Cubism UI スレッドや `McpHostWorkLane` をブロックせずに `CompletableFuture` またはリクエストキャンセルで即座に復帰する有界 `awaitTimeoutMs`（`0..60000`）を受け付けます。
- **Stdio ブリッジ**: `TurboismMcpBridge` は `notifications/initialized` 成功後に自動的にコンパニオン `GET /mcp` SSE リーダーを開き、プッシュされた JSON-RPC 通知を POST レスポンスと並べて stdout へ転送します（`-Dturboism.mcp.bridge.sse=false` で無効化可能）。セッション終了（`DELETE /mcp` またはアイドル期限切れ）時には購読・リングバッファー・開いている SSE ストリームがすべて解放されます。
