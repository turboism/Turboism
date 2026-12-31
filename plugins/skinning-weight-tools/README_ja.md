---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.skinning-weight-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: skinning, glue, weights, rigging, artmesh
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# スキニングウェイトワークベンチ

> **Turboism 公式プラグイン** · **ステータス: 開発中**

ArtMesh 間の Glue スキニングウェイト転送、ドライラン診断、キャンバス不一致頂点プレビュー、ウェイト整理を行う独立ノンモーダルワークベンチです。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.0` |
| プラグイン ID | `dev.turboism.plugin.skinning-weight-tools` |
| カテゴリ | `modeling` |
| タグ | skinning, glue, weights, rigging, artmesh |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 主な機能

- **クロス・メッシュウェイト転送:** `INTERPOLATE`、`NEAREST`、`TOPOLOGY` と `SOURCE` / `CURRENT_KEYFORM` 空間をサポートし、ミラー X 軸、明示的な Glue マッピング、転送後自動整理を単一 Undo で適用します。
- **ドライラン診断とキャンバスオーバーレイ:** 一致/不一致頂点数や新規作成予定 Glue を副作用なしでプレビューし、`CanvasOverlaySurface` 利用可能時は不一致頂点をキャンバス上で強調表示します。
- **ウェイト整理とクイックプリセット:** しきい値剪定、最大影響数制限、空頂点ポリシー（`KEEP_DOMINANT` / `REJECT`）およびワンクリック整理プリセットを提供します。
- **純イベント駆動同期:** タイマーやポーリングを一切使用せず、`@SubscribeEvent` でモデル変更や Undo/Redo に追従します。

## 要件と互換性

- **SDK API 範囲:** `[0.70.20,)`。
- **Cubism:** Cubism 必須。公開 `dev.turboism.sdk` 契約のみを使用し、審査済み Cubism Editor 5.0.00–5.3.05 全 21 バージョンに対応します。
- **インターフェース:** `swing`。
- **依存プラグイン:** なし。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

このプラグインは現在**開発専用**です。リポジトリの開発ランタイムでビルド・読み込み後、**Turboism -> プラグイン管理**から有効化してください。

## 使い方

1. Cubism Editor でモデルドキュメントを開きます。
2. **Turboism -> スキニングウェイトワークベンチ...** または Command Palette から起動します。
3. **ウェイト転送**または**ウェイト整理**タブでドライランプレビューを確認してから適用します。

## ケーパビリティ

マニフェストに宣言されたケーパビリティはありません。

## 権限

| 権限 | スコープ | 理由 |
|---|---|---|
| `turboism.event.subscribe` | `application` | 履歴・ドキュメント・モデルオブジェクト・ジオメトリ変更イベントを購読し、ポーリングなしで状態を同期します。 |
| `turboism.action.register` | `application` | Command Palette から利用可能なワークベンチおよびクイック整理アクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューにワークベンチおよびクイック整理項目を追加します。 |
| `turboism.ui.overlay.contribute` | `application` | ウェイト転送プレビュー時に不一致頂点をモデリングキャンバス上で強調表示します。 |
| `turboism.cubism.model.read` | `application` | ArtMesh ジオメトリ・Glue バインディング・選択状態を読み取り、副作用のないプレビューを実行します。 |
| `turboism.cubism.model.write` | `application` | 単一のネイティブ Undo グループ内でウェイト転送および整理をコミットします。 |

## プライバシーとデータ

### ネットワーク

ネットワーク通信は行いません。

### ローカルデータ

ローカルファイルへの保存は行いません。

### テレメトリ

テレメトリは送信しません。

## ステータスと制限

- **ステータス:** 開発中。
- SDK 予算上限（頂点数 100,000、三角形数 200,000、リクエストあたり Glue 256 件）に従います。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| アクティブなモデルがない | モデルドキュメントを開き、**モデルスナップショットを更新**をクリックしてください。 |
| 選択中の ArtMesh が取得できない | 検索フィルタから手動で ArtMesh を選択してください。 |

## 変更履歴

### 0.1.0

- 初回リリース：ウェイト転送、ウェイト整理、クイックプリセット、不一致頂点オーバーレイプレビューを追加。

## サポートとライセンス

- **プロジェクトサイト:** [https://turboism.dev](https://turboism.dev)
- **発行元:** Turboism Contributors
- **ライセンス:** Project License
- **プラグイン ID:** `dev.turboism.plugin.skinning-weight-tools`
