---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.clipmask-viewer
version: 0.69.1
kind: feature
status: preview
delivery: store-candidate
category: analysis
tags: clip-mask, viewer, graph
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# クリップマスクビューア

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

クリップマスクの関係、重複、順序の競合、関連する ArtMesh を検査し、Cubism Editor との双方向選択同期および元に戻せる正規化・整理操作を提供します。

| 詳細 | 値 |
|---|---|
| バージョン | `0.69.1` |
| プラグイン ID | `dev.turboism.plugin.clipmask-viewer` |
| カテゴリ | `analysis` |
| タグ | clip-mask, viewer, graph |
| Cubism が必要 | はい |
| インターフェース | `swing` |
| ライセンス | プロジェクトライセンス |

## 機能概要

- Turboism パネルにセクションを追加し、ビューアを開く Turboism メニューアクションを追加します。
- フィルタリング、ズーム、更新に対応したグラフ、マスク主テーブル、ユーザー主テーブルのビューを提供します。
- Cubism Editor の選択内容を双方向で強調表示・同期し（オプションのビューポートフォーカス対応）、選択した GUID をシステムクリップボードにコピーできます。
- ワンクリックで元に戻せる順序競合の正規化、インラインでの単一マスク削除、反転マスク切り替え、全マスク解除のトランザクション編集を提供します。

## 要件と互換性

- **SDK API 範囲:** `[0.70.19,)`。
- **Cubism:** Cubism が必要です。Turboism は現在、下記の互換性ブロックに記載されたレビュー済みの正確な Editor アーティファクト を受け入れます。このプラグインは、宣言されたサービスと機能が利用可能な場合にのみ、各ホスト向け機能を公開します。
- **インターフェースモード:** `swing`。
- **プラグインの依存関係:** 宣言されていません。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

この公式プラグインは Turboism に同梱され、**プラグインマーケット**からも入手できます。インストール済みプラグインの有効化、無効化、アンインストールは**プラグイン管理**で行います。

## 使い方

1. Turboism パネルのセクションまたは Turboism メニューからクリップマスクビューアを開きます。
2. グラフまたはテーブルビューを選択し、フィルタリングと無関係ノード切り替えを使用して結果を絞り込みます。
3. 行またはノードを選択して関係を検査し、Cubism Editor と選択を同期します（ダブルクリックまたはビューポートフォーカス有効時にフォーカス）。操作バーやコンテキストメニューからコピー、一括選択、正規化、整理を実行できます。

## 機能

| 宣言された機能 | ユーザーへの効果 |
|---|---|
| `cubism.clipmask.read` | クリップマスクおよび ArtMesh 関係のスナップショットを読み取ります。 |
| `cubism.clipmask.replace-ordered-sources` | 正規化およびインライン編集のため、順序付きクリップマスク置換を適用します。 |
| `cubism.transaction.real-write-undo` | クリップマスク編集を元に戻せる Cubism Editor トランザクション内で実行します。 |
| `ui.embedded-panel.contribute` | Turboism パネルにランチャーセクションを追加します。 |
| `ui.menu.contribute` | Turboism メニューにビューアコマンドを追加します。 |
| `ui.status.notify` | ホストのステータス通知を通じて、クリップボードおよびビューアの結果を報告します。 |

## 権限

| 権限 | スコープ | 要求する理由 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | 重複チェッカーとビューアのため、クリップマスクおよび ArtMesh のスナップショットとエディター選択内容を読み取ります。 |
| `turboism.cubism.model.write` | `application` | Cubism Editor で ArtMesh を選択し、元に戻せるクリップマスク順序正規化および整理編集をコミットします。 |
| `turboism.cubism.mesh.read` | `application` | 双方向選択同期およびクリップマスク編集のため ArtMesh の識別子を解決します。 |
| `turboism.ui.panel.contribute` | `application` | クリップマスクビューアの折りたたみ可能なセクションを Turboism パネルに挿入します。 |
| `turboism.action.register` | `application` | Turboism タブボタンとメニュー項目の背後にある clipmask-viewer.open.viewer アクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューを通じてクリップマスク重複チェッカーを公開します。 |
| `turboism.ui.status.notify` | `application` | GUID コピーの結果を通知します。 |
| `turboism.event.subscribe` | `application` | 生成された選択観測サブスクライバーを登録します。 |
| `turboism.cubism.selection.observe` | `application` | 開いているビューアを、プル検出された選択変更と同期させます。 |

## プライバシーとデータ

### ネットワーク

ネットワーク接続は行いません。

### ローカルデータ

モデルデータやプラグイン設定を永続化しません。ユーザーが要求したコピー操作では、選択された GUID テキストがシステムクリップボードに書き込まれます。

### テレメトリー

このプラグインからテレメトリが送信されることはありません。

プラグイン ID が付与されたプラグインのライフサイクル記録および障害記録が、Turboism のセッションログと Cubism のホストログに表示される場合があります。

## 状態と制限

- **ステータス:** プレビュー。
- 選択または書き込みサービス／権限が利用できない場合は、読み取り専用モードへ安全にフォールバックします。
- レビュー済みのクリップマスクおよびエディター選択サービスが必要です。Swing ビューアはヘッドレス JVM では利用できません。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| ビューアアクションがない | プラグインが有効であり、パネル/メニュー貢献サービスが利用可能であることを確認してください。 |
| ビューアが空である | ArtMesh とクリップマスク関係を持つモデルを開き、更新してください。 |
| ウィンドウが開かない | ヘッドレス環境または利用できないクリップマスク読み取り機能がログにないか確認してください。 |

## 変更履歴

### 0.69.1

- ArtPath、オフスクリーン Part、オフスクリーン Alias のクリップマスク対象に対応し、種別列、グラフノードのバッジ／ツールチップ、対象種別フィルタを追加しました。

### 0.69.0

- オプションのビューポートフォーカスとエコーループ防止を備えた Cubism Editor 双方向選択同期を追加しました。
- 順序競合グループ化、ワンクリックで元に戻せる順序正規化、インラインの単一マスク削除・反転切り替え・全解除（読み取り専用フォールバック付き）を追加しました。

### 0.68.9

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.1.0

- 初回リリース。

## サポートとライセンス

- **プロジェクト Web サイト:** [https://turboism.dev](https://turboism.dev)
- **公開者:** Turboism Contributors
- **ライセンス:** プロジェクトライセンス
- **プラグイン ID:** `dev.turboism.plugin.clipmask-viewer`
