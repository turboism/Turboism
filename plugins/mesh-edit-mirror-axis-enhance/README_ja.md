---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.mesh-edit-mirror-axis-enhance
version: 0.68.6
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: embedded
---

# メッシュ編集ミラー軸拡張

> **Turboism 公式プラグイン** · **ステータス: プレビュー**

メッシュとデフォーマの状態を検査し、対応するメッシュ編集 UI に範囲が限定されたミラー軸角度コントロールを追加します。

| 詳細 | 値 |
|---|---|
| バージョン | `0.68.6` |
| プラグイン ID | `dev.turboism.plugin.mesh` |
| カテゴリー | `modeling` |
| タグ | mesh, artmesh, editing |
| Cubism が必要 | はい |
| インターフェース | `embedded` |
| ライセンス | プロジェクトライセンス |

## 機能概要

- メッシュ、デフォーマ、コンテキストの数を報告する「Inspect Meshes」アクションを登録します。
- -180° から 180°、0.1° 刻み、リセット対応のミラー軸角度コントロールを提供します。
- 検査と角度変更の両方に、検証済みの型付きサービスを使用します。

## 要件と互換性

- **SDK API 範囲:** `[0.70.4,)`。
- **Cubism:** Cubism が必要です。Turboism は現在、下記の互換性ブロックに記載されたレビュー済みの正確な Editor アーティファクト を受け入れます。本プラグインは、宣言されたサービスと機能が利用できる場合にのみ、各ホスト向け機能を公開します。
- **インターフェースモード:** `embedded`。
- **プラグイン依存関係:** 宣言されていません。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

この公式プラグインは Turboism に同梱され、**プラグインマーケット**からも入手できます。インストール済みプラグインの有効化、無効化、アンインストールは**プラグイン管理**で行います。

## 使い方

1. 提供されたアクション画面から **Inspect Meshes** を実行し、現在のメッシュ/デフォーマコンテキストを報告します。
2. Cubism の対応するメッシュ編集モードに入り、ミラー軸角度コントロールを見つけます。
3. 角度を調整するかリセットを使用します。このコントロールが変更するのは、保存済みプラグイン設定ではなく、現在のメッシュ編集ツールの角度です。

## 機能

| 宣言された機能 | ユーザーへの効果 |
|---|---|
| `cubism.mesh.read` | 検査用にメッシュスナップショットを読み取ります。 |
| `cubism.deformer.read` | 検査用にデフォーマスナップショットを読み取ります。 |
| `cubism.mesh.mirror-axis-angle` | 現在のミラー軸ツール角度を読み取り、書き込みます。 |
| `ui.mesh-edit.mirror-axis-angle` | 対応するメッシュ編集 UI に、範囲が限定されたコントロールを追加します。 |
| `ui.context-source.read` | 検査で使用する型付きアクションコンテキストを読み取ります。 |
| `ui.status.notify` | 検査結果とフォールバック結果を報告します。 |

## 権限

| 権限 | スコープ | 要求する理由 |
|---|---|---|
| `turboism.cubism.model.read` | `application` | インスペクター用にメッシュおよびデフォーマスナップショットを読み取ります。 |
| `turboism.ui.context-source.read` | `application` | 検査コンテキスト用の型付きコンテキストソースを読み取ります。 |
| `turboism.ui.status.notify` | `application` | 検査結果と空のフォールバックを通知します。 |
| `turboism.action.register` | `application` | メッシュ検査アクションを登録します。 |
| `turboism.cubism.model.write` | `application` | 現在のメッシュのミラー軸ツール角度を変更します。 |
| `turboism.ui.panel.contribute` | `application` | Cubism のメッシュエディターにミラー軸角度コントロールを追加します。 |
| `turboism.event.subscribe` | `application` | プロジェクトドキュメントのライフサイクルおよびアーカイブ設定変更イベントを購読します。 |
| `turboism.cubism.project.read` | `application` | モデルごとのミラー軸角度を復元または移行する際に、アクティブなプロジェクトドキュメントを識別します。 |
| `turboism.file.read` | `application` | プラグインストレージからモデルごとに保存されたミラー軸角度を読み込みます。 |
| `turboism.file.write` | `application` | モデルごとのミラー軸角度をプラグインストレージへアトミックに保存します。 |
| `turboism.cubism.archive.read` | `application` | プロジェクトアーカイブ内に埋め込まれた `turboism/mirror-axis.json` エントリが存在する場合に読み取ります。 |
| `turboism.cubism.archive.write` | `application` | Turboism の設定に従ってプロジェクトアーカイブ内の `turboism/mirror-axis.json` エントリを書き込みまたは削除します。 |

## プライバシーとデータ

### ネットワーク

ネットワーク接続を行いません。

### ローカルデータ

プラグインデータを永続化しません。検査はモデル/コンテキストのスナップショットを読み取り、角度コントロールはアクティブなメッシュ編集ツールの角度のみを書き込みます。

### テレメトリー

このプラグインからテレメトリーが送信されることはありません。

プラグイン ID を付して、プラグインのライフサイクルおよび障害の記録が Turboism のセッションログと Cubism のホストログに表示される場合があります。

## 状態と制限

- **ステータス:** プレビュー。
- レビュー済みのメッシュ、デフォーマ、コンテキストソース、ミラー軸、メッシュ編集 UI サービスが必要です。
- 検査は読み取り専用です。正確なホスト統合を利用できない場合、ミラー軸コントロールは省略されます。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| ミラーコントロールがない | プラグインが有効で、メッシュ編集モードがアクティブであり、ホストがレビュー済みミラー軸 UI サービスを公開していることを確認します。 |
| 検査でオブジェクトが報告されない | メッシュまたはデフォーマを含むモデルを開き、該当するエディターコンテキストがアクティブであることを確認します。 |
| 角度変更が拒否される | 対応する -180° から 180° の範囲を確認し、プラグインログでホストサービスの可用性を確認します。 |

## 変更履歴

### 0.68.6

- 「インストールと有効化」を、現在の同梱およびプラグインマーケット配信に合わせて更新しました。

### 0.68.5

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.1.0

- 初回リリース。

## サポートとライセンス

- **プロジェクト Web サイト:** [https://turboism.dev](https://turboism.dev)
- **発行者:** Turboism Contributors
- **ライセンス:** プロジェクトライセンス
- **プラグイン ID:** `dev.turboism.plugin.mesh`
