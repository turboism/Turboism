---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.acp
version: 0.68.35
kind: feature
status: preview
delivery: store-candidate
category: integration
tags: automation, acp, agent
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# Turboism ACP

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

Agent 会話ウィンドウと Agent 設定ウィンドウを開き、ユーザーがインストールした ACP v1 対応エージェントを Agent Client Protocol 経由で駆動し、認証情報を持たない stdio ブリッジでローカル Turboism MCP サーバーへ接続します。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.35` |
| プラグイン ID | `dev.turboism.plugin.acp` |
| カテゴリ | `integration` |
| タグ | automation, acp, agent |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | プロジェクトライセンス |

### 接続済みなのに応答がない場合

「接続済み」は ACP のハンドシェイク成功を示します。Agent が現在のリクエストに対してテキスト、思考、画像、ツールイベントを返さずに `end_turn` を返した場合、「完了」ではなく空の応答エラーを表示します。選択したモデル、プロバイダーの認証情報、Agent のログを確認してください。

OpenCode 1.15.13 はモデル API の認証エラーを `end_turn` とゼロトークンの使用量として返す場合があります。ローカルの模擬 API による比較では、1.18.4 は認証エラーを返しました。OpenCode を更新して再接続し、表示されたエラーに従ってモデル設定を確認してください。

### ネイティブ CLI とローカルセッション

- [Paseo の provider 設計](https://paseo.sh/docs/providers.md)を参考に、通常の `claude`、`codex`、`pi` を組み込みアダプターで直接接続します。追加の ACP パッケージや Node SDK は不要です。Gemini CLI は内蔵 ACP、Antigravity は `agy-acp` を使用します。
- harness メニューは利用可能な接続のみを表示します。未対応の権限などのコントロールは非表示になり、有効なコントロールには通常の前景色を使用します。
- `session-index/` のローカル索引を harness、起動コマンド、プロトコル、作業ディレクトリで分離し、このプラグインで作成したセッションのみを表示します。
- ネイティブセッションはコンテキストを再開できますが、過去の会話テキストの再表示にはまだ対応していません。Pi のファイルはプラグイン状態ディレクトリの `native-sessions/pi/` に保存します。


## 機能概要

- **Agent**（会話）と **Agent 設定** の 2 つの Swing ウィンドウを開きます。
- 通常の Claude Code、Codex、Pi を組み込みネイティブアダプターで起動します。Gemini CLI、OpenCode、Devin CLI、Antigravity（`agy-acp`）、カスタムコマンドには ACP を使用します。
- ACP v1 契約に従い `initialize`、`authenticate`、`session/new`、`session/load`、`session/resume`、`session/prompt`、`session/cancel`、`session/close`、`session/list`、`session/update`、`session/request_permission`、`session/set_config_option`、`logout` を駆動します。
- Turboism MCP サーバーを ACP stdio MCP サーバーとして接続し、エージェントが Cubism ツールを利用できるようにします。HTTP エンドポイントは HTTP MCP サポートのみを宣言するエージェント向けの読み取り専用フォールバックとして残ります。
- PATH および一般的なインストール先でエージェント実行ファイルを検出し、少量のプラグイン保有状態（選択エージェント、カスタムコマンド、永続セッション ID、初期指示）を保存します。
- ターンごとのネイティブ Undo チェックポイントをイベント駆動で記録し（部分的な書き込みが発生したキャンセル・失敗ターンを含む）、そのターンで追加されたモデル変更ステップ数の確認およびワンクリックでのターン全体ロールバック／やり直しを行えます。チェックポイントは主ドキュメントのネイティブ Undo スタック（`CubismHistory.snapshot()`）のみを対象とし、独立したサブエディターの `UndoManager` は含みません。永続化された会話ログには読み取り専用のステップ要約のみを保存します。

## 要件と互換性

- Turboism SDK API 範囲 `[0.70.19,)`。
- ユーザーがインストールした ACP v1 対応エージェント実行ファイル。PATH 上にあるか、**Agent を管理…** でカスタムコマンドとして設定します。
- MCP ツールを使う場合は、同梱の `dev.turboism.plugin.mcp` プラグインが Turboism MCP サーバーを提供します。
- インストール済みの Cubism Editor ホストが必要です。スタンドアロンプレビュー内では動作しません。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

- このプラグインは Turboism に同梱され、既定で有効です。
- 入力欄で Agent を選択します。カスタムコマンドは **Agent を管理…** から設定します。

## 使い方

1. Open Agent from the main toolbar.
2. 入力欄で Agent を選ぶと接続します。メニューの **Agent を管理…** から実行ファイル検出、ログイン／ログアウト、カスタムコマンド、再接続を行えます。
3. 入力欄でモデル、思考の強度、権限、対応するモードを選びます。
4. **＋** でファイルや画像を選択するか、Ctrl/Cmd+V でクリップボードの画像やファイルを貼り付けます。通常のテキストのコピー、切り取り、貼り付けも維持します。添付は送信前に削除でき、添付だけの送信も可能です。
5. 歯車ボタンは初期プロンプトと保存ボタンだけの設定画面を開きます。

### プラグインの作成、有効化、アップロード

- **ACP で作成**：クイックコマンドまたは直接の指示でプラグインを作成できます。エージェントは `turboism://guides/plugin-development` を参照し、公式ドキュメントと公開 SDK に沿ってローカルプロジェクトへファイルを生成します。Java プラグインは `dev.turboism:sdk` を `compileOnly` で参照し、Python プラグインおよびスクリプトは Python 3.10+ と `turboism-sdk` を使用します。
- **Python マニフェスト**：Python プラグインは `"schemaVersion": 3`（`3`〜`5` 対応、既定 `3`；レガシー `2` も非推奨警告付きで受理）、`"language": "py"`、および相対 `entry` ファイルまたは `entry: "file.py:Symbol"` を含む `plugin.json` を使用します。Python スクリプトは `<turboism.home>/scripts/<script-dir>/` 配下の `script.json`（`"schemaVersion": 2`）を使用します。
- **パッケージ化・有効化・提出**：Java プラグインは JAR、Python プラグインは ZIP にパッケージ化し、**Turboism → プラグイン管理… → インストール** から導入します。公開時は [プラグインディレクトリ提出ページ](https://turboism.dev/plugins/submit) の直接アップロードまたは GitHub Release インポートから事前検証と審査 PR を作成できます。エージェントはプロジェクト外への書き込み、ローカルプラグインの有効化、外部サービスへのアップロードを行う前に必ずユーザー承認を求めます。

### 画像とファイル

- ACP の画像ブロック、画像リソース、ツールが返す画像をサムネイル表示します。単独行の Markdown 画像参照も、ローカルの絶対パス、ACP セッションディレクトリからの相対パス、`file:` URI に対応します。リモート URL は自動取得しません。読み込めない参照はテキストのまま残します。
- 添付は最大8件、合計4 MiB。プレビューの元画像は2000万画素までで、560×320以内に縮小します。読み込みと画像デコードはバックグラウンドで実行します。
- ACP `promptCapabilities` に応じて画像、埋め込みリソース、ローカルリソースリンクを使い分けます。クリップボード画像には画像または `embeddedContext` の対応が必要です。失敗時は下書きを保持します。
- 添付はローカルの Agent に渡され、Agent の設定に応じてリモートプロバイダーへ送信される場合があります。プラグイン設定には保存しません。

### MCP 接続方式

- MCP サーバーが stdio 起動記述子を公開している場合、セッションは `{name:"turboism", command, args, env:[]}` で接続し、ブリッジプロセス自身が永続化された bearer token を付与します。エージェントは読み取り・書き込みツールを利用できます。
- HTTP 401 を受け取ると、stdio ブリッジはトークンを再読み込みし、変更されている場合に限り一度再試行します。認証が引き続き失敗した場合は、読み取り専用に切り替えず認証エラーを返します。ユーザーがトークンをエージェントに渡す必要はありません。
- HTTP エンドポイントのみ利用可能で、エージェントが HTTP MCP サポートを宣言している場合、セッションはエンドポイントを読み取り専用として接続します。変更系の呼び出しは引き続き bearer token でゲートされ、その token が MCP 状態ディレクトリの外に出ることはありません。
- どちらの形式も利用できない場合、セッションは MCP ツールなしで実行されます。

## 機能

| 機能 | ユーザーへの効果 |
|---|---|
| `automation.agent.acp` | Agent Client Protocol v1 経由でユーザーインストールの ACP 対応エージェントへ接続します。 |
| `cubism.editor-history.move` | ターンチェックポイントのロールバックややり直しのために、アクティブなドキュメントのネイティブ Undo カーソルを移動します。 |
| `cubism.editor-history.read` | ターンごとのチェックポイントを記録・検証するために、アクティブなドキュメントのネイティブ Undo 履歴スナップショットを読み取ります。 |
| `mcp.client` | 認証情報を持たない stdio ブリッジでローカル Turboism MCP サーバーをエージェントセッションへ接続し、HTTP エンドポイントを読み取り専用フォールバックとして使います。 |
| `ui.window` | Agent 会話ウィンドウと Agent 設定ウィンドウを開きます。 |

## 権限

| 権限 | スコープ | 要求理由 |
|---|---|---|
| `turboism.action.register` | `application` | Agent ウィンドウを開くアクションを登録します。 |
| `turboism.ui.toolbar.main.contribute` | `application` | メインツールバーの Turboism Home の隣に Agent ボタンを追加します。 |
| `turboism.config.plugin.read` | `application` | 選択エージェント ID、カスタムコマンド、永続セッション ID、初期指示を復元します。 |
| `turboism.config.plugin.write` | `application` | 上記のプラグイン保有状態を保存します。エージェント認証情報や MCP 認可は保存しません。 |
| `turboism.file.read` | `application` | PATH と一般的なインストール先でユーザーインストールのエージェント実行ファイルを検出します。 |
| `turboism.file.write` | `application` | ローカルのセッション索引とネイティブ Pi セッションを保存し、一時的な MCP 設定ファイルと拡張ファイルを作成します。 |
| `turboism.process.run` | `application` | 選択したエージェント実行ファイルを起動・管理します。 |
| `turboism.mcp.connection.read` | `application` | 認証情報を持たない stdio 起動記述子を含む現在の MCP 接続スナップショットを読み取り、エンドポイント変更を購読して接続済みセッションを再接続します。 |
| `turboism.event.subscribe` | `application` | アクティブなプロジェクト・ドキュメントおよびネイティブ Undo 履歴のライフサイクルイベントを購読し、対象プロジェクト表示とターンごとのチェックポイントを最新に保ちます。 |
| `turboism.cubism.project.read` | `application` | アクティブな Cubism プロジェクトとドキュメント名を読み取り、Agent ウィンドウ上部に表示します。 |
| `turboism.cubism.model.observe` | `application` | 確定済みのモデル設定更新およびネイティブ Undo 履歴ライフサイクルイベントを監視し、ポーリングなしで ACP のターゲット SDK セレクターとターンチェックポイントを更新します。 |
| `turboism.cubism.model.read` | `application` | アクティブな Cubism モデルのターゲット SDK バージョン、ホスト対応バージョン、およびターンチェックポイント用のネイティブ Undo 履歴スナップショットを読み取ります。 |
| `turboism.cubism.model.write` | `application` | ACP の入力欄でターゲット SDK を切り替えたときにアクティブな Cubism モデルのターゲットバージョンを更新し、ターンチェックポイントのロールバック・やり直し時にネイティブ Undo カーソルを移動します。 |

## プライバシーとデータ

- プラグインは自身のスコープにプラグイン保有設定のみを保存します：選択エージェント、カスタムコマンド、永続セッション ID、初期指示。
- MCP bearer token は ACP ペイロード、コマンドライン引数、環境変数、UI テキスト、ログのいずれにも入りません。stdio ブリッジが MCP プラグイン状態ディレクトリ内でそれを読み取ります。
- プロンプトとトランスクリプトの内容はローカルに起動したエージェントプロセスにのみ送られます。

## 状態と制限

- プレビュープラグイン：インターフェースと永続状態の形式はリリース間で変更される場合があります。
- エージェント側機能（永続セッション、モデルセレクター、モード）は各エージェントが宣言する機能に依存します。

## トラブルシューティング

- **「Executable not found」で接続に失敗する**：**Agent を管理…** でカスタムコマンドを設定するか、検出対象のいずれかのエージェントをインストールして PATH 上に置いてください。
- **「エージェントがサインインを必要としています」**：**サインイン…** を押してエージェントの認証方式を完了し、再接続してください。
- **セッションで Cubism ツールが使えない**：Agent トランスクリプトに MCP が書き込み可能（stdio ブリッジ）、読み取り専用（HTTP）、未接続のいずれで接続されたか表示されます。`dev.turboism.plugin.mcp` プラグインが有効で起動しているか確認してください。
- **セッションを読み込めない**：保存された永続セッションが古い可能性があります。プラグインは自動で新規セッションへフォールバックします。

## 変更履歴

### 0.68.35

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.68.4

- 同梱の Pi MCP 拡張リソースを `native/` から `extensions/` へ移動し、プラグインパッケージ内容検証に適合させました。

### 0.68.1

- フレームワークのスケジューラーでウィンドウを破棄し、無効化や再有効化後の古い表示タスクを拒否します。

### 0.1.0

- 初回リリース。

## サポートとライセンス

- 問題は Turboism のサポートチャンネルへ報告してください。
- Turboism と同じライセンスで配布されます。

## 入力欄のコントロール

- Agent セレクターには各 Agent のアイコンを表示します。カスタム Agent はターミナルアイコンを使用します。
- モデル、思考の強度、権限はアイコンなしのテキストセレクターです。選択肢は ACP `configOptions` に従います。
- 高速モード（稲妻）と計画モード（チェックリスト）はアイコンのみで表示し、ツールチップとアクセシブル名に現在値を含めます。接続した Agent が提供する項目のみを表示します。対応状況は Agent、アダプターのバージョン、モデル、セッションによって異なります。その他のモードはテキスト表示を維持します。
- 思考と連続したツール／コマンド呼び出しは、装飾アイコンなしの折りたたみ行です。

## UI の参考と謝辞

本プラグインのチャット UI は、コンパクトな入力欄、Agent アイコン、対応機能に応じたモード選択、思考／ツール履歴の折りたたみ表示について [Paseo](https://github.com/getpaseo/paseo) を参考にしています。Swing 実装は Turboism が保守しています。

素材の出典、上流リビジョン、変更内容、ライセンスは [Agent アイコンの謝辞](src/main/resources/META-INF/licenses/agent-icons.md) を参照してください。Paseo のライセンスと第三者に関する通知、および Lobe Icons の MIT ライセンスを同梱しています。Agent の名称とロゴは各権利者に帰属します。本プラグインは Paseo や各提供元と提携しておらず、承認を受けたものでもありません。

### 初期プロンプトと参考資料

[Initial instructions and references](README.md#initial-instructions-and-references)

機能アイコンには Lucide v0.468.0 を統一使用し、Agent のブランドマークは維持します。添付画像はトリミングしたサムネイル、ファイルは中央省略した名前と種類を表示し、完全な名前は削除ツールチップで確認できます。

ツール画像は image/resource 型を保持し、ACP 呼出しに対応する長さ制限付きサムネイル名を表示します。完全な描画メタデータではツール報告の capture・文書/モデル・revision・寸法・有効 crop オフセットを表示し、pose-grid は正確な imageContentIndex で対応付けます。曖昧・欠落・超過・別 update のメタデータでは呼出し識別だけを使い、pose を推測しません。伏字処理後に切詰め、鮮度・視覚品質・モデルによる画像消費を保証しません。通常 Agent メッセージ画像の表示は同じです。

内蔵 Pi MCP bridge は 2025-11-25 を提示し、initialize で返された対応バージョンを以後の HTTP 要求/通知に使用します。初期化では先行バージョンヘッダーを送らず、設定の古いヘッダーは協議結果を上書きしません。既知の 2025-06-18/2025-03-26/2024-11-05 応答も対応し、未知バージョンでは発見前に停止します。オフラインの fake provider/stdio/HTTP・Swing コンポーネント検証であり、実 CLI/Cubism の完全受入ではありません。


ACP ツール更新に空でない `content` がない場合は `rawOutput` を表示します。MCP 画像と埋め込みリソースの型を保持し、通常のレシートは可読性と秘匿処理を維持します。既存の `content` を優先し、rawOutput の画像を混在させません。この表示処理は Agent のツール状態を変更せず、ホストのコミットやモデルの画像認識を証明するものではありません。
