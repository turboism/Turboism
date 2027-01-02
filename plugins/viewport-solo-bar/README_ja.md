---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.viewport-solo-bar
version: 0.70.20
kind: feature
status: development
delivery: development-only
category: workflow
tags: solo, isolate, viewport, canvas, modeling
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: none
---

# ビューポートソロバー

> **Turboism 公式プラグイン** · **ステータス：開発中**

Live2D Cubism モデリングキャンバスの直上に純粋なイベント駆動のソロ切替バーを追加し、ワンクリックの非破壊分離、ライブ対象数カウント、バージョン横断の `暗転` / `非表示` 背景プリセットを提供します。

| 項目 | 値 |
|---|---|
| バージョン | `0.70.20` |
| プラグイン ID | `dev.turboism.plugin.viewport-solo-bar` |
| カテゴリ | `workflow` |
| タグ | solo, isolate, viewport, canvas, modeling |
| Cubism 必須 | はい |
| インターフェース | `none` |
| ライセンス | Project License |

## 主な機能

- モデリングキャンバス上部にコンパクトな宣言的 `HorizontalStripView` を配置し、メインの `Solo` チップボタン（有効状態と対象数を表示）と `暗転` / `非表示` プリセットメニューボタンを提供します。
- 単一のアトミックな `ModelingSoloService#update` 呼び出しで非破壊的な Cubism モデリングビューのソロモードを切り替え、モデルファイルや Undo 履歴スタックを変更しません。
- ソロチップの Shift+クリックまたは右クリック（あるいは `viewport-solo-bar.update-targets` コマンド）により、現在の選択内容でアクティブなソロ対象セットを置き換えられます。
- 審査済み全 21 バージョンの Cubism Editor（`5.0.00`–`5.3.05`）で即座に `暗転`（半透明マスク）および `非表示`（透明度ゼロマスク）プリセットを提供し、Cubism `5.3.00` 以降では `不透明度を適用` および `色を適用` トグルも利用できます。
- グローバルコマンド（`viewport-solo-bar.toggle`：既定ショートカット `Alt+/`・再割り当て可能、`viewport-solo-bar.update-targets`、`viewport-solo-bar.mode.dim`、`viewport-solo-bar.mode.hide`）を登録し、コマンドパレットから自動検索できます。
- `ModelingSoloStateChangedEvent`、`SelectionChangedEvent`、`ProjectDocumentLifecycleEvent.After` およびホスト UI 準備完了イベントのみで更新し、ポーリングタイマーは一切使用しません。

## 要件と互換性

- Turboism API `[0.70.20,)`
- Live2D Cubism Editor `5.0.00` – `5.3.05`

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

- 本プラグインは**開発専用**のソースリポジトリプラグインです。現在、標準の Turboism リリースパッケージ、インストーラーバンドル、および公式プラグインマーケット / プラグインディレクトリでは配布されていません。
- このリポジトリの開発ランタイムからビルドして読み込み、**Turboism → プラグイン管理** で **ビューポートソロバー** を有効化してください（必要に応じて Cubism を再起動してください）。

## 使い方

1. Live2D Cubism Editor でモデリングドキュメントを開き、1 つ以上のデフォーマまたは ArtMesh を選択します。
2. キャンバス上部バーの **ソロ** をクリック（またはキーバインド設定で変更可能な `Alt+/` を押下）して現在の選択を分離します。もう一度クリックすると全体表示に戻ります。
3. **ソロ** を Shift+クリックまたは右クリックすると、ソロモードを維持したまま対象セットを現在の選択へ置き換えます。
4. プリセットドロップダウン（`暗転` / `非表示`）から非対象オブジェクトの暗転・非表示を切り替えたり、Cubism `5.3.00+` では `不透明度を適用` / `色を適用` を切り替えたりできます。

## 機能宣言（Capabilities）

- `cubism.model.read`：アクティブなモデリングビューのソロ状態と表示制御の利用可否を読み取ります。
- `cubism.model.write`：モデリングビューのソロ有効化、対象オブジェクト集合、マスク色、および表示制御を更新します。
- `ui.status.notify`：未選択状態でソロ操作を実行した場合や失敗時にステータスバー通知を表示します。
- `ui.toolbar.main.contribute`：モデリングキャンバス上部に宣言的なビューポートソロバーを配置します。

## 権限（Permissions）

- `turboism.action.register`（`application`）：グローバルのソロ切替、対象更新、暗転/非表示プリセットアクションおよびショートカットを登録します。
- `turboism.ui.toolbar.main.contribute`（`application`）：モデリングキャンバス上部に宣言的なビューポートソロバーを配置します。
- `turboism.ui.status.notify`（`application`）：未選択状態でソロ操作を実行した場合や失敗時にステータスバー通知を表示します。
- `turboism.cubism.model.read`（`application`）：アクティブなモデリングビューのソロ状態と表示制御の利用可否を読み取ります。
- `turboism.cubism.model.write`（`application`）：モデリングビューのソロ有効化、対象オブジェクト集合、マスク色、および表示制御を更新し、一時的な Rest Pose プレビュー値を適用します。
- `turboism.cubism.model.observe`（`application`）：パラメーター値と構造の変更を監視し、ユーザーの編集を上書きせずに一時的な Rest Pose プレビューを自動終了します。
- `turboism.cubism.selection.observe`（`application`）：選択変更を監視し、ソロモードの開始または更新時に選択中モデルオブジェクト ID を読み取ります。
- `turboism.cubism.project.read`（`application`）：ドキュメントの切り替えや終了を監視し、ビューポートソロバーを更新または非表示にします。
- `turboism.event.subscribe`（`application`）：ソロ状態・選択・ドキュメントライフサイクルイベントを購読し、純粋なイベント駆動更新を行います。

## プライバシーとデータ

- Cubism Editor プロセス内のローカル環境のみで動作します。
- ユーザーデータ、モデル内容、テレメトリを収集・保存・送信することはありません。

## ステータスと制限事項

- ステータス：開発中。
- アクティブな Cubism モデリングビューが必要です。アニメーションタイムライン表示中やドキュメント未開時は自動的に非表示になります。
- `5.3.00` 未満の Cubism バージョン（上記の自動生成互換ブロック参照）では、`不透明度を適用` および `色を適用` メニュートグルは省略され、`暗転`/`非表示` プリセットは `maskColorRgba` のみで動作します。

## トラブルシューティング

- ソロバーが表示されない場合は、アクティブなモデリングドキュメントビューへ切り替えてください。
- プラグインを無効化するとキャンバス上部バーは即座に取り外され、すべてのイベント購読とアクション登録が破棄されます。

## 変更履歴

### 0.70.20

- ビューポートソロバーの初回リリース：イベント駆動ソロ切替、ライブ対象数インジケーター、外部化された `暗転` / `非表示` プリセット、Cubism `5.3.00+` 表示制御トグル、グローバルコマンドパレットアクション、5 言語ローカライズを実装。

## サポートとライセンス

- 不具合報告や機能要望は [Turboism イシュートラッカー](https://github.com/turboism/Turboism/issues) へお寄せください。
- Turboism Project License の下でライセンスされています。
