---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.shape-paste-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: shape, paste, mirror, keyform, rigging, workbench
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# シェイプペーストワークベンチ (Shape Paste Workbench)

> **Turboism 公式プラグイン** · **ステータス：開発中**

11 項目のネイティブ属性選択フィルタ、水平／垂直ミラーペースト、ブレンド率調整、ホスト設定同期、および再利用可能なカスタムプリセット管理を備えたイベント駆動・非モーダル Swing ワークベンチプラグインです。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.0` |
| プラグイン ID | `dev.turboism.plugin.shape-paste-workbench` |
| カテゴリ | `modeling` |
| タグ | shape, paste, mirror, keyform, rigging, workbench |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 主な機能

- **非モーダル・ヘッドレスな形状スナップショット取得：** `ShapeCopyPasteService.copyShapes` を使ってシステムクリップボードを変更せずに現在の補間形状を取得し、オブジェクト ID・種別・頂点数・ウェイト数を一覧確認できます。再取得やドキュメント切替・プラグイン終了時にはセッションを自動解放します。
- **11 属性の選択フィルタ（Cubism 5.2+）：** ジオメトリ＆外観（頂点位置、不透明度、描画順、乗算色、スクリーン色）、回転デフォーマ（角度、拡大率）、アートパス線（線幅、色、不透明度、角）を個別にオン／オフでき、全選択・全解除・反転ボタンも利用可能です。
- **ミラーペーストとブレンド率制御：** Cubism 5.2+ で `MirrorAxis`（`NONE`・`HORIZONTAL`・`VERTICAL`）、軸位置、ワープデフォーマ頂点順序調整、回転角度反転を設定できます。全対応バージョンで `[0.0, 1.0]` ブレンド率・上書き設定およびホスト設定の読込／同期が可能です。
- **プリセット管理とコマンドパレット連携：** 5 種類の組み込みプリセットに加え、カスタムプリセットの保存・名前変更・削除を `StorageRoot.DATA` 配下に UTF-8 JSON で永続化します。すべてのペーストは単一のネイティブ Undo ステップとして実行されます。
- **完全イベント駆動・ポーリングなし：** `ProjectDocumentLifecycleEvent.After`、`HistoryLifecycleEvent.After`、`ModelObjectLifecycleEvent.After`、`ShapeCopyPasteLifecycleEvent.After` のみを購読し、タイマーやポーリングループを使用しません。

## 要件と互換性

- **SDK API 範囲：** `[0.70.20,)`。
- **Cubism 要件：** Cubism が必要です。公開 `dev.turboism.sdk` コントラクトのみを使用します（詳細は下の自動生成互換ブロックを参照）。Cubism 5.2 未満では属性フィルタとミラー設定が自動的に無効化されバージョン案内を表示しつつ、コアのブレンドペーストとホスト設定同期は利用可能です。Cubism 5.3+ では `PART` と `ALIAS` オブジェクトも選択可能です。
- **インターフェース：** `swing`。
- **プラグイン依存関係：** なし。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

本プラグインは現在**開発専用**のソースリポジトリ内プラグインです。開発ランタイムからビルド・読み込みを行い、**Turboism -> プラグイン管理** で **シェイプペーストワークベンチ** を有効にしてください。

## 使い方

1. Cubism Editor でモデルドキュメントを開きます。
2. **Turboism -> シェイプペーストワークベンチ...** を開くか、`Turboism` メニューまたはコマンドパレットから次の登録済みコマンドを実行します。
   - `dev.turboism.plugin.shape-paste-workbench.open-workbench`: ノンモーダルのシェイプペーストワークベンチダイアログを開きます。
   - `dev.turboism.plugin.shape-paste-workbench.capture-selection`: 現在の選択をヘッドレス形状コピーセッションに取得します。
   - `dev.turboism.plugin.shape-paste-workbench.apply-last-preset`: 最後に使用したプリセットを現在の選択に適用します。
   - `dev.turboism.plugin.shape-paste-workbench.apply-mirror-positions`: 現在の選択に水平ミラー（位置のみ）ペーストを適用します。
3. 現在の選択または検索リストからコピー元スナップショットを取得します。
4. プリセットまたは 11 属性フィルタ・ミラー設定・ブレンド率を調整します。
5. ペースト先オブジェクトを選択し、**ペーストを適用（単一アンドゥ）** をクリックします。

## 機能宣言 (Capabilities)

宣言なし。

## 権限一覧

| 権限 | スコープ | 用途 |
|---|---|---|
| `turboism.event.subscribe` | `application` | ドキュメント・履歴・モデルオブジェクト・形状コピーペーストのライフサイクルイベントを購読し、ポーリングなしでスナップショット更新と解放を行います。 |
| `turboism.action.register` | `application` | コマンドパレットから呼び出せるワークベンチ起動およびワンクリック取得／ペーストアクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューにワークベンチおよびクイックアクション項目を追加します。 |
| `turboism.cubism.model.read` | `application` | アクティブモデルのオブジェクト一覧、選択状態、ヘッドレス形状スナップショット、ホスト設定を読み取ります。 |
| `turboism.cubism.model.write` | `application` | 単一アンドゥグループ内で選択・ミラー・ブレンドペーストを実行し、ホスト設定を更新します。 |
| `turboism.file.read` | `application` | プラグインデータ領域からカスタムプリセットを読み込みます。 |
| `turboism.file.write` | `application` | カスタムプリセットを UTF-8 JSON としてプラグインデータ領域へ保存します。 |

## プライバシーとデータ

### ネットワーク

ネットワーク通信は一切行いません。

### ローカルデータ

カスタムプリセットおよび最後に使用したプリセット ID のみを `PluginStorage` 経由で `StorageRoot.DATA`（`shape-paste-workbench/presets.json`）に保存します。

### テレメトリ

テレメトリは送信しません。

## ステータスと制限事項

- **ステータス：** 開発中。
- 11 属性の選択フィルタとミラーペーストには Cubism Editor 5.2.00 以降が必要です。
- `PART` および `ALIAS` オブジェクト選択には Cubism Editor 5.3.00 以降が必要です。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| 属性チェックボックスとミラー設定が無効になっている | Cubism 5.2 未満で実行しています。コアのブレンドペーストとホスト設定は引き続き利用できます。 |
| ペースト時に型不一致または状態エラーが表示される | コピー元とペースト先のオブジェクト種別および有効なキーフォームを確認してください。現在の設定とスナップショットは保持されます。 |
| スナップショットが古いと表示される | **スナップショット更新** をクリックするか、コピー元を再取得してください。 |

## 変更履歴

### 0.1.0

- 初回開発リリース：非モーダル形状スナップショット取得、11 属性選択フィルタ、水平／垂直ミラーペースト、ブレンド率とホスト設定同期、5 種の組み込みプリセット＋JSON カスタムプリセット永続化、コマンドパレットクイック操作を追加。

## サポートとライセンス

- **プロジェクトサイト：** [https://turboism.dev](https://turboism.dev)
- **公開元：** Turboism Contributors
- **ライセンス：** Project License
- **プラグイン ID：** `dev.turboism.plugin.shape-paste-workbench`
