---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.recent-project-board
version: 0.68.17
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: recent-files, preview, viewport, navigation
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# 最近のプロジェクトボード

> **Turboism 公式プラグイン** · **ステータス：プレビュー**

ドキュメントが開いていない Cubism モデリングビューポートを「最近のプロジェクト」サムネイルボードに置き換えます。カードをダブルクリックしてプロジェクトを開けます。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.17` |
| プラグイン ID | `dev.turboism.plugin.recent-project-board` |
| カテゴリ | `workflow` |
| タグ | recent-files, preview, viewport, navigation |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 主な機能

- ドキュメント未表示時、ネイティブの「最近使ったファイル」の全項目を OpenGL ビューポート上にコンパクトかつ設定可能なレイアウトで一覧表示し、画面に収まらない場合はスクロール表示します。ヘッダーのレイアウトボタンで 1 列・3 列・6 列を循環切替し選択を記憶します。
- レイアウトボタンの左に 2 つのアイコン専用新規作成コントロール（モデル新規作成の `plus`、アニメーション新規作成の `clapperboard`）を配置します。いずれも **ファイル > 新規作成** と同じホスト経路を実行し、非対応コマンドは非表示になります。
- 公式 `recent-preview` プラグインの公開 `thumbnail.captured` イベントを利用し、有効化時にキャッシュ済みプレビューの再送を即時要求するため、再起動なしで既存サムネイルを表示できます。
- ドキュメントを開くとボードを即座に非表示にし、最後のドキュメントを閉じると再表示します。
- ヘッダーはスクロール領域外に固定され、縦スクロールバー表示時もコントロール位置がずれません。
- ネイティブ順を保持し、異なるフォルダの同名プロジェクトも別カードとして表示します。サムネイルにカーソルを合わせるとフルパスを確認できます。
- 各カードのゴミ箱ボタンでキャッシュ済みサムネイルを即座にプレースホルダへ戻せます（プロバイダが削除を拒否した場合は自動復元）。
- 履歴がない場合は中央に空状態メッセージと **Create New Project** / **Create New Animation Project** リンクを表示します。
- プロジェクトはホスト自身の「最近使ったファイル」アクション経由で開くため、ファイル内容の読み取りやファイルシステム権限を必要としません。

## 要件と互換性

- **SDK API 範囲：** `[0.70.20,)`。
- **Cubism：** Cubism が必要です。対応するレビュー済み Editor アーティファクトは下記の互換性ブロックを参照してください。各ホスト機能は宣言されたサービス・機能が利用可能な場合のみ有効になります。
- **インターフェース：** `swing`。
- **プラグイン依存関係：** `dev.turboism.plugin.recent-preview`（必須、プロバイダより後にロード）。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

この公式プラグインは Turboism に同梱されており、**プラグインマーケット** からも入手できます。**プラグイン管理** で有効化・無効化・アンインストールできます。

## 使い方

1. **Recent Preview** と **Recent Project Board** の両方を有効にします。
2. サムネイル生成のためプロジェクトを一度開きます。
3. プロジェクトを閉じると空のビューポート上にボードが表示されます。
4. ヘッダーのレイアウトボタンで 1 列・3 列・6 列を切り替えます。
5. ヘッダーの `plus` で新規モデル、`clapperboard` で新規アニメーションを作成できます。
6. カードをダブルクリックで開き、サムネイルホバーでフルパスを確認できます。
7. 履歴がない場合は中央の **Create New Project** または **Create New Animation Project** リンクを使用します。

サムネイル未取得のプロジェクトもプレースホルダとして一覧に表示され、初回の正常なオープン・保存時にサムネイルが生成されます。

## 宣言された機能（Capabilities）

| 機能 | スコープ | 宣言理由 |
|---|---|---|
| `ui.embedded-panel.contribute` | `application` | モデリングビューポート上に最近のプロジェクトボードをオーバーレイ表示するため。 |

## 権限

| 権限 | スコープ | 要求理由 |
|---|---|---|
| `turboism.cubism.recent-file.read` | `application` | 最近のプロジェクト一覧取得および選択項目のオープン実行のため。 |
| `turboism.ui.panel.contribute` | `application` | 空のビューポート領域にボードを配置するため。 |
| `turboism.cubism.model.observe` | `application` | プロジェクトの開閉・作成後に一覧を更新するため。 |
| `turboism.cubism.project.read` | `application` | アニメーションプロジェクトの開閉・保存イベントでボードを更新するため。 |
| `turboism.cubism.model.write` | `application` | ヘッダーボタンや空状態リンクから `NEW_MODEL` および新規アニメーション作成を開くため。 |
| `turboism.event.subscribe` | `application` | `thumbnail.captured` / `thumbnail.deleted` イベントを受信するため。 |
| `turboism.action.register` | `application` | ダブルクリック起動・ヘッダー新規作成・カード削除アクションを登録するため。 |
| `turboism.file.read` | `application` | プラグイン専用のレイアウト設定を読み込むため。 |
| `turboism.file.write` | `application` | 選択したレイアウト設定を永続化するため。 |
| `turboism.ui.recent-preview.manage` | `application` | 有効化時のプレビュー再送要求とカード単位のキャッシュ削除を行うため。 |

## プライバシーとデータ

### ネットワーク

ネットワーク接続は行いません。

### ローカルデータ

プラグインデータ領域 `recent-project-board/layout.txt` にレイアウト設定のみを保存します。プロジェクトパス、モデル内容、認証情報は保存しません。

### テレメトリ

テレメトリは送信しません。

## ステータスと制限事項

- **ステータス：** プレビュー。
- サムネイル表示には `recent-preview` プラグインが必要です。未取得の場合はプレースホルダを表示します。
- ネイティブのホストアクション経由でプロジェクトを開くため、ローカルファイルシステム権限は不要です。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| ボードが表示されない | モデルまたはアニメーションドキュメントが開いていないか確認してください。ドキュメント表示中は自動的に隠れます。 |
| プレースホルダ文字が表示される | `recent-preview` が有効か確認し、一度プロジェクトを開いてサムネイルを取得してください。 |
| ダブルクリックで開けない | 元のパスにプロジェクトファイルが存在するか確認してください。 |

## 変更履歴


### 0.68.17

- プラグイン内部を `service/`・`ui/` サブパッケージに整理しました。
### 0.68.16

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.68.15

- プロジェクトのピン留め（専用セクション・無効ピン整理）および全レイアウト対応の検索・種別（`.cmo3` / `.can3`）フィルタを追加。

### 0.68.14

- 起動遅延タイマーをイベント駆動の `UiHostCapabilityService.onUiHostReady` へ置換。

### 0.68.13

- 最新のランタイムイベントブローカー互換性でアーカイブを再公開。

### 0.68.12

- Turboism 0.70.19 向けのイベント駆動ライフサイクル・保守アップデート。

### 0.68.11

- Turboism 0.70.18 向けにプラグインアーカイブを再公開。

### 0.68.10

- 削除クリック時にサムネイルを即時クリアし、拒否時は復元するよう改善。

### 0.68.9

- 上位 8 件制限を撤廃し全件表示に対応（`#520`）。

### 0.68.8

- 同名エントリの保持とホバー時のフルパス表示を追加（`#511`）。

### 0.68.7

- カード枠線削除、アニメーションプロジェクトのネイティブアイコン対応、最小 API を `0.70.7` に引き上げ。

### 0.68.6

- Cubism 5.0 での全機能サポートを有効化。

### 0.68.5

- レイアウト循環時の行高保持と Cubism 5.3.05 互換性宣言を更新。

### 0.68.2

- `RecentPreviewCacheService.requestReplay()` 利用のため最小 API を `[0.70.7,)` に引き上げ。

### 0.68.1

- 初回リリース。6 列・3 列・1 行レイアウト、新規作成アイコン、空状態リンクを実装。

## サポートとライセンス

- **プロジェクトサイト：** [https://turboism.dev](https://turboism.dev)
- **パブリッシャー：** Turboism Contributors
- **ライセンス：** Project License
- **プラグイン ID：** `dev.turboism.plugin.recent-project-board`

### アイコンクレジット

ヘッダーの新規作成コントロールには Lucide v0.468.0 の `plus` と `clapperboard`、レイアウト切替には `layout-grid`、削除には `trash-2` を ISC ライセンス（Feather の帰属表記を含む）の下で使用しています。詳細は `META-INF/licenses/Lucide-LICENSE.txt` と `META-INF/licenses/Lucide-icons.md` を参照してください。
