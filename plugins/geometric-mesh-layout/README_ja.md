---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.geometric-mesh-layout
version: 0.68.8
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing
turboismApi: "[0.70.0,)"
requiresCubism: true
interface: embedded
---

# 幾何メッシュ配置

> **Turboism 公式プラグイン** · **ステータス：プレビュー**

メッシュ編集ツールバーに「幾何メッシュ配置」ツールを追加します。有効化するとキャンバス上に中心アンカーを設定でき、ダイアログで円形または正多角形、半径、辺数を選択して頂点とエッジを生成できます。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.8` |
| プラグイン ID | `dev.turboism.plugin.geometric-mesh-layout` |
| カテゴリ | `modeling` |
| タグ | mesh, artmesh, editing |
| Cubism 必須 | はい |
| インターフェース | `embedded` |
| ライセンス | プロジェクトライセンス |

## 機能概要

メッシュ編集ツールバーに「幾何メッシュ配置」ツールを追加します。有効化するとキャンバス上に中心アンカーを設定でき、ダイアログで円形または正多角形、半径、辺数を選択して頂点とエッジを生成できます。

## 要件と互換性

Turboism API: `[0.70.0,)`. Cubism Editor: [0.70.0,)0–[0.70.0,)4.

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

この公式プラグインは Turboism に同梱され、**プラグインマーケット**からも入手できます。インストール済みプラグインの有効化、無効化、アンインストールは**プラグイン管理**で行います。

## 使い方

1. アートメッシュの手動メッシュ編集モードに入ります。
2. メッシュ編集ツールバーの**幾何メッシュ配置**をクリックします。
3. キャンバス上でクリックまたはドラッグして中心アンカーを設定します。
4. ダイアログで**形状プリセット**（円周、三角形、四角形、六角形、八角形）、**半径**、**辺数**、および**中心点を作成**・**外周点から中心への線を生成**・**同心円を生成**（周数スライダー）を設定し、**確定**をクリックします。

## 機能

| Capability | Effect |
|---|---|
| `cubism.mesh.custom-tools` | メッシュ編集ツールバーにカスタムツールを登録します。 |
| `cubism.mesh.point-and-edge-layout` | このプラグインのプレビューを描画し、生成した点と辺を 1 回の Undo で確定するランタイムのキャンバスセッションを提供します。 |

## 権限

| Permission | Scope | Effect |
|---|---|---|
| `turboism.ui.toolbar.mesh.contribute` | `application` | メッシュツールバーにボタンを追加します。 |
| `turboism.cubism.model.read` | `application` | 頂点座標とカメラ投影を読み取ります。 |
| `turboism.cubism.model.write` | `application` | 頂点とエッジを生成します。 |

## プライバシーとデータ

ネットワーク通信やテレメトリーはありません。生成された頂点とエッジはネイティブの Undo/Redo に統合されます。

## 状態と制限

メッシュ編集モード内でのみ動作します。

## トラブルシューティング

ボタンが表示されない場合は、単一のアートメッシュでメッシュ編集モードに入っていることを確認してください。

## 変更履歴

### 0.68.8

- 「インストールと有効化」に、同梱インストーラーと並べてプラグインマーケット配信を明記しました。

### 0.1.0

- 初回リリース。

## サポートとライセンス

[Issues](https://github.com/turboism/Turboism/issues) · [Project License](../../LICENSE)
