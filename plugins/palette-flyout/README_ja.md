---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.11,)"
requiresCubism: false
interface: embedded
---

# サイドバーパネル（Sidebar Panels）

> **Turboism 公式プラグイン** · **ステータス：プレビュー**

ネイティブの Cubism パレットおよびカスタム Turboism タブ向けに Photoshop 風の縦型ストリップ・フライアウトトグルを追加し、リアルタイム同期された 1 つの共有フライアウトウィンドウで表示します。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.17` |
| プラグイン ID | `dev.turboism.plugin.paletteflyout` |
| カテゴリ | `workflow` |
| タグ | palette, flyout, workflow, floating-window |
| Cubism 必須 | いいえ |
| インターフェース | `embedded` |
| ライセンス | Project License |

## 主な機能

- アクティブなワークスペース内のネイティブ Cubism パレットタブ（プロジェクト、パーツ、デフォーマ、パラメータ、インスペクタ、ツール詳細、ログなど）とカスタム Turboism タブを自動検出します。
- モデリングキャンバス右側の縦型ツールストリップに、ネイティブ HiDPI アイコンボタンを固定順で配置します。
- ライブのパレットコンポーネントを共有フライアウトウィンドウへ一時的に借り出して表示するため、ネイティブ操作や Turboism 拡張機能（フィルターボックスなど）がリアルタイムに同期されます。
- 閉じる・切り替え・プラグイン無効化時には、パレットコンポーネントを元のドック位置へきれいに復元します。

## 要件と互換性

- Turboism API `[0.70.11,)`
- Live2D Cubism Editor（詳細は下記の互換性ブロックを参照）

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

- Turboism インストーラーバンドルに同梱されており、Turboism プラグインディレクトリからも利用可能です。
- **Turboism → プラグイン管理** で **Sidebar Panels** を有効にし、必要なら Cubism を再起動してください。

## 使い方

1. Live2D Cubism Editor で任意のモデリングまたはアニメーションドキュメントを開きます。
2. 右側の縦型ツールストリップ上のアイコンをクリックすると、共有フライアウトウィンドウで対象タブが開きます。
3. 別のアイコンをクリックすると対象タブが切り替わり、アクティブなアイコンを再クリックするとフライアウトを閉じて元のドックへ戻します。

## 宣言された機能（Capabilities）

- `ui.embedded-panel.contribute`：ワークスペースのパレットタブを検出し、ライブのパレット内容を共有縦型ツールバーのフライアウトへ表示します。

## 権限

- `turboism.ui.panel.contribute`（`application`）：ワークスペースのパレットタブを検出し共有フライアウトへ表示するため。
- `turboism.ui.toolbar.main.contribute`（`application`）：縦型ツールストリップにパレットアイコンボタンを追加するため。
- `turboism.action.register`（`application`）：縦型ツールストリップ用の各パレット切替アクションを登録するため。
- `turboism.config.plugin.read`（`application`）：右サイドバーのパネルごとの表示設定を読み込むため。
- `turboism.config.plugin.write`（`application`）：右サイドバーのパネルごとの表示設定を保存するため。
- `turboism.ui.settings.contribute`（`application`）：プラグイン設定にパネルごとの表示切替を追加するため。
- `turboism.event.subscribe`（`application`）：エディタ起動・プラグイン変更・ドキュメント変更イベントを購読するため。
- `turboism.plugin.lifecycle.observe`（`application`）：他プラグインのカスタムパネル増減時にサイドバーボタンを再同期するため。
- `turboism.cubism.project.read`（`application`）：ドキュメントの開閉・切替時にサイドバーボタンを再同期するため。
- `turboism.cubism.model.observe`（`application`）：Cubism Editor の起動完了後にサイドバーボタンを再同期するため。

## プライバシーとデータ

- Cubism Editor プロセス内のローカル環境のみで動作します。
- ユーザーデータ、モデル内容、テレメトリの収集・保存・送信は一切行いません。

## ステータスと制限事項

- ステータス：プレビュー。
- 右側の縦型ツールストリップ表示にはアクティブな Cubism モデリングキャンバスコンテナが必要です。

## トラブルシューティング

- プラグインの読み込み・解除やドキュメントの開閉・切替時にアイコンが自動更新されます。
- プラグインを無効化するとアクティブなフライアウトは即座に閉じられ、元のドックへ復元されます。

## 変更履歴

### 0.68.17

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.68.16

- 定期的なドックポーリングを、イベント駆動のドキュメント・操作・プラグインライフサイクルフックへ置換。

### 0.68.15

- Turboism 0.70.18 向けにプラグインアーカイブを再公開。

### 0.68.14

- イベント購読権限を宣言し、マウント失敗時のリトライと複雑なドック構造向けの深いキャンバス探索に対応。

### 0.68.13

- プラグイン設定および展開モードのドラッグ＆ドロップで最大 3 グループ編成に対応し、展開幅・スプリッター比率を永続化。

### 0.68.12

- プラグイン設定にパネルごとの表示切替トグルを追加。

### 0.68.11

- 折りたたみアイコンモードで複数の独立フローティングウィンドウ同時表示に対応。

### 0.68.10

- パラメータインスペクタ・リソース・ライブラリ向けに専用アイコンを採用。

### 0.68.9

- パフォーマンス統計専用アイコンを追加し、Turboism メインパネルを先頭固定。

### 0.68.8

- 初回リリース。ネイティブ Cubism パレットとカスタム Turboism タブの共有フライアウトに対応。

## サポートとライセンス

- ウェブサイト：<https://turboism.dev>
- ライセンス：Project License
