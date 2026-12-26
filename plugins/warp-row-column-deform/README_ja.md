---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.warp-row-column-deform
version: 0.1.3
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: deformer, warp, editing, temporary-deform
turboismApi: "[0.70.4,)"
requiresCubism: true
interface: none
---

# ワープデフォーマ行・列一括変形

> **Turboism 公式プラグイン** · **ステータス：プレビュー**

ワープデフォーマの制御点を行単位または列単位でまとめて移動できるカスタム一時変形ツールを追加します。外側のエッジハンドルまたはグリッド上の直接ドラッグの両方に対応します。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.3` |
| プラグイン ID | `dev.turboism.plugin.warp-row-column-deform` |
| カテゴリ | `modeling` |
| タグ | deformer, warp, editing, temporary-deform |
| Cubism 必須 | はい |
| インターフェース | `none` |
| ライセンス | Project License |

## 主な機能

- **モデリング -> 一時変形ツール** および **ツール詳細** の変形方法ドロップダウンから利用できるカスタム一時変形ツールを登録します。
- 行用の左右エッジハンドルと列用の上下エッジハンドルを描画し、**軸モード（Axis Mode）**（`Auto`、`Row Only`、`Column Only`）でグリッド上の直接選択にも対応します。
- 編集レベル 2 ではベジェアンカーハンドル、編集レベル 3 では変換の分割点を自動対象とし、**制御グリッド（Control Grid）**（`Auto`、`Bezier`、`Conversion`）で手動指定も可能です。
- すべてのドラッグ操作を Cubism ネイティブの Undo/Redo スタックに記録し、ホバー中またはドラッグ中の行・列をキャンバス上でハイライト表示します。

## 要件と互換性

- **SDK API 範囲：** `[0.70.4,)`。
- Turboism premain エージェント経由で起動された Cubism Editor 5.x セッションが必要です。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

Turboism 0.70.3-beta.4 以降に同梱されています。
互換ビルドに含まれていない場合はプラグインマーケットからインストールしてください。
旧バージョンの Turboism を使用している場合は、一時変形 SDK に対応したビルドへ更新してください。
有効化するとモデリングメニューおよびツール詳細ドロップダウンに表示されます。

## 使い方

1. モデリングビューで 1 つ以上のワープデフォーマを選択します。
2. **モデリング -> 一時変形ツール** または **ツール詳細 -> 変形方法** から **Temporary Row / Column Deform** を選択します。
3. 外側の行・列ハンドルをドラッグします（またはツール詳細で **軸モード** を `Row Only` / `Column Only` にしてグリッド点・線分を直接ドラッグ）。`Shift` キーを押しながらドラッグすると直交方向に制約できます。
4. **解除（Unbind）** をクリックするか他のツールへ切り替えると終了します。

## 宣言された機能（Capabilities）

プラグインマニフェストに宣言された機能はありません。

## 権限

- `turboism.cubism.model.read`
- `turboism.cubism.model.write`
- `turboism.ui.menu.contribute`

## プライバシーとデータ

ローカルキャンバス上の選択中ワープデフォーマのグリッドのみを読み取ります。データの保存や外部送信は行いません。

## ステータスと制限事項

- プレビュー版です。選択中のワープデフォーマが対象となります。

## トラブルシューティング

- **ツールが有効にならない場合**：編集可能なワープデフォーマが 1 つ以上選択されていること、および Turboism premain エージェントが正常にアタッチされていることを確認してください。
- **ベジェグリッドが使えない場合**：ツール詳細の **制御グリッド** を `Conversion Division` に切り替えるか、編集レベル 2 で編集してください。

## 変更履歴

### 0.1.3

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.1.2

- Turboism 0.70.19 向けの互換性およびランタイム保守アップデート。

### 0.1.1

- 0.70.4 で導入された SDK 一時変形型を参照するため、最小 API バージョンを 0.70.4 に引き上げ。

### 0.1.0

- ワープデフォーマの行・列一括一時変形を実装した初回リリース。

## サポートとライセンス

Project License の下で提供されます。不具合は通常の Turboism サポートチャネルへご報告ください。
