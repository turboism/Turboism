---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.command-palette
version: 0.68.16
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: launcher, commands, shortcut
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# コマンドパレット

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

**Ctrl+K** で起動するコマンドランチャーです。Editor の対応メニューコマンドおよび他プラグインが登録したアクションを ID またはローカライズ名で検索して実行できます。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.16` |
| プラグイン ID | `dev.turboism.plugin.command-palette` |
| カテゴリ | `workflow` |
| タグ | launcher, commands, shortcut |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 機能概要

- **Ctrl+K** でコマンドパレットを開きます（**Turboism → コマンドパレット** からも開けます）。
- ホストが現在許可しているすべての Editor コマンド、他の有効なプラグインが登録したアクション、最近使ったプロジェクト、モデルエンティティ、および Cubism 5.0+ のワークスペース（切り替え・既定レイアウトの保存・リセット）を一覧表示します。
- 入力に応じて部分列（サブシークエンス）一致で絞り込みます。表示名と安定 ID（例：`new.model` や `perf-stats.window.show`）の両方が検索対象です。
- 各結果行で一致した文字を緑色でハイライト表示します。
- 最上位候補に対してグレーのインライン補完ヒントを表示し、**Tab** で確定できます。
- **Enter** で選択中のコマンドまたはアクションを実行してパレットを閉じます。候補リストが空でも完全な ID を入力して **Enter** を押せば実行できます。
- **Up/Down** で選択移動、**Esc** またはフォーカス外クリックで何も実行せずに閉じます。

## 要件と互換性

- **SDK API 範囲:** `[0.70.20,)`。
- **Cubism:** Cubism が必要です。レビュー済みの Editor（`5.2.03`、`5.3.02`、`5.3.03` など）をサポートし、宣言されたサービスと機能が利用可能な場合にのみ各機能を提供します。
- **インターフェースモード:** `swing`。
- **プラグイン依存関係:** なし。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

この公式プラグインは Turboism に同梱され、**プラグインマーケット**からも入手できます。インストーラーで選択するか、**プラグイン管理**から有効化・無効化・アンインストールできます。

## 使い方

1. **Ctrl+K** を押します（または **Turboism → コマンドパレット** を選択します）。
2. `undo`、`new model`、`new.model` のようにコマンド名や ID の一部を入力します。
3. **Tab** で補完ヒントを受け入れるか、**Up/Down** で候補行を選択します。
4. **Enter** で実行、**Esc** でパレットを閉じます。

## 機能

| 宣言された機能 | ユーザーへの効果 |
|---|---|
| `cubism.editor-commands.execute` | パレットで選択された Editor コマンドをホストのメニューシステム経由で実行します。 |
| `action.catalog.invoke` | 他プラグインの登録アクションを一覧表示し、選択されたアクションを呼び出します。 |

## 権限

| 宣言された権限 | スコープ | ユーザーへの効果 |
|---|---|---|
| `turboism.action.register` | `application` | コマンドパレットを開くアクションと既定の Ctrl+K ショートカットを登録します。 |
| `turboism.action.invoke` | `application` | 他プラグインの登録アクションをパレット候補として列挙・実行します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism トップメニューにコマンドパレット項目を追加します。 |
| `turboism.cubism.model.read` | `application` | パレットで選択された読み取り系 Editor コマンドを実行し、現在のモデルのオブジェクトとパラメータを索引付けします。 |
| `turboism.cubism.model.write` | `application` | パレットで選択された書き込み系 Editor コマンドを実行し、選択したモデルオブジェクトやパラメータを選択状態にします。 |
| `turboism.cubism.mesh.read` | `application` | コマンドパレットにアートメッシュ（ArtMesh）を索引付けし、選択されたアートメッシュを選択状態にします。 |
| `turboism.cubism.project.read` | `application` | コマンドパレットで利用可能な Cubism ワークスペース一覧とアクティブ状態を読み取ります。 |
| `turboism.cubism.recent-file.read` | `application` | 最近開いた Cubism プロジェクトをコマンドパレットに一覧表示し、選択したプロジェクトを開きます。 |
| `turboism.ui.workspace.modify` | `application` | コマンドパレットからワークスペースを切り替え、既定のワークスペースレイアウトを保存またはリセットします。 |
| `turboism.ui.workspace.observe` | `application` | パレット表示中にアクティブなワークスペースが切り替わった際、コマンドパレットのワークスペース項目を更新します。 |
| `turboism.file.read` | `application` | プラグインストレージから最近実行したコマンド履歴を読み込みます。 |
| `turboism.file.write` | `application` | SAVE などのファイル保存系 Editor コマンドをパレットから実行し、最近実行したコマンドをプラグインストレージに保存できるようにします。 |
| `turboism.network.fetch` | `application` | Live2D ウェブページを開く Editor コマンドをパレットから起動できるようにします。 |
| `turboism.process.run` | `application` | ローカルフォルダーを開く Editor コマンドをパレットから起動できるようにします。 |

## プライバシーとデータ

### ネットワーク

プラグイン自身はネットワーク接続を行いません。Live2D ウェブページを開くコマンドはホスト Editor に処理を委譲します。

### ローカルデータ

データは永続化されません。検索クエリと選択状態はパレットが開いている間のみ保持されます。

### テレメトリー

テレメトリーは送信しません。

プラグインのライフサイクルやエラー記録は、プラグイン ID 付きで Turboism セッションログおよび Cubism ホストログに記録される場合があります。

## 状態と制限

- **ステータス:** プレビュー。
- `EditorCommandService` が公開する引数なし Editor コマンドおよび `ActionCatalogService` が公開するプラグインアクションのみを表示します。ファイルパスやパラメータを伴うコマンドは対象外です。
- 現在の状態でホストが利用可能と報告し、かつ権限が満たされているコマンドのみが表示されます。自身のアクションおよび内部 `turboism.core` アクションは除外されます。
- ユーザー自身の Ctrl+K キーバインド設定がある場合はそちらが優先されます。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| Ctrl+K を押しても反応しない | プラグインが有効であるか、他のキーバインドが Ctrl+K を上書きしていないか確認してください。 |
| コマンドが一覧に表示されない | 現在の状態ではホスト側で利用不可となっているか、必要な権限が不足しています。 |
| プラグインアクションが表示されない | 所有プラグインが無効であるか、アクションを登録していません。内部 `turboism.core` アクションは非表示です。 |
| Enter を押しても実行されない | ホストログを確認してください。拒否または失敗時には結果ステータスが記録されます。 |

## 変更履歴

### 0.68.16

- モデリングビューの一時スナップショット用 `EditorCommand` 8 項目（`SAVE_TEMP_SNAP_SHOT_0..3`、`SHOW_TEMP_SNAP_SHOT_0..3`）について、各言語のコマンド名とベースライン i18n キーを追加しました。

### 0.68.15

- ダーティなモデルエンティティの索引再構築を `PluginTaskScheduler` による非同期シングル・フライト処理（世代ガード付き）へ移行し、カタログ全体の再ソートを線形マージに置き換え、80ms の再レイアウト用タイマーを `SwingUtilities.invokeLater` によるイベント駆動の集約処理へ置き換えました。

### 0.68.14

- Cubism 5.0+ のワークスペース管理（アクティブバッジ付きワークスペース切り替え、既定レイアウトの保存、既定レイアウトのリセット）をコマンドパレットに統合し、細粒度のワークスペース変更権限に対応しました。
- テーマカラー合成ヘルパーを SDK の `TurboismThemeTokens` に委譲しました。
- Cubism 5.2–5.3 で新たに対応した 22 件の `EditorCommand` 項目について、各言語のコマンド名とベースライン i18n キーを追加しました。

### 0.68.13

- 「インストールと有効化」に、同梱インストーラーと並べてプラグインマーケット配信を明記しました。

### 0.68.12

- コマンドパレットに表示されるショートカットを `KeybindingService` と同期（ホストの `EditorCommand` 上書きや無効化されたショートカットを含む）してイベント駆動でライブ更新し、`Alt+K` または右クリックメニューからキーバインド設定の該当行へ直接ジャンプできるようにしました。

### 0.68.11

- イベント駆動のモデルエンティティ索引（`ArtMesh`、`WarpDeformer`、`RotationDeformer`、`Part`、`Parameter`）と `@`、`@mesh`、`@def`、`@part`、`@param` プレフィックス絞り込み、および `ModelSelectionService` による選択・フォーカス機能を追加しました。

### 0.68.10

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.68.1

- フレームワークのスケジューラーでウィンドウを破棄し、無効化や再有効化後の古い表示タスクを拒否します。

### 0.1.0

- 初回リリース。

## サポートとライセンス

- **プロジェクトウェブサイト:** [https://turboism.dev](https://turboism.dev)
- **発行者:** Turboism Contributors
- **ライセンス:** Project License
- **プラグイン ID:** `dev.turboism.plugin.command-palette`
