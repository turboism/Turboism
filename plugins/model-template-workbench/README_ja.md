---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.model-template-workbench
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: template, rigging, artmesh, mapping, workflow
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# モデルテンプレート ワークベンチ

> **Turboism 公式プラグイン** · **ステータス：開発中**

Cubism モデルテンプレートの閲覧、ローカルテンプレート管理、ドライラン ArtMesh マッピングプレビュー、マージ設定、および Cubism 5.0 向け `.cmo3` フォールバックを提供するイベント駆動型非モーダルワークベンチです。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.0` |
| プラグイン ID | `dev.turboism.plugin.model-template-workbench` |
| カテゴリ | `modeling` |
| タグ | template, rigging, artmesh, mapping, workflow |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 主な機能

- **テンプレートカタログ閲覧：** `ModelTemplateService.list()` により `LOCAL` / `OFFICIAL` テンプレートを一覧表示し、スコープとキーワードで絞り込みできます。
- **テンプレートライブラリ管理：** 現在のモデルからのローカルテンプレート作成（`create`）、`UserFileAccessService` 経由での `.cmo3` インポート（`importTemplate`）、`LOCAL` テンプレートの確認付き削除（`OFFICIAL` は自動で保護）に対応しています。
- **ドライラン ArtMesh マッピングプレビュー：** `preview(PreviewRequest)` で適用前に対象 ArtMesh 対応を確認し、すべて／一致済み／未一致のみで絞り込み、行内で再割り当てやクリア、`replaceAutoMappings` の切り替え、ネイティブ自動対応へのリセットが可能です。
- **マージ設定：** `IdMergeMode`（`OVERWRITE` / `ADD`）と `MergeOptions` の 6 項目（物理演算名・MotionSync 名・4 種のラベル色ルール）を設定でき、ワンクリックでホスト既定値に戻せます。
- **Cubism 5.0 互換フォールバック：** Cubism 5.0.x では 5.1+ 機能境界を明示し、`EditorFileCommand.MODELING_TEMPLATE` 経由で `.cmo3` テンプレートを単一 Undo 付きで直接適用できます。
- **純粋なイベント駆動同期：** タイマーやポーリングを一切使用せず、ライフサイクルイベントでカタログ更新やプレビュー失効を通知します。

## 要件と互換性

- **SDK API 範囲：** `[0.70.20,)`。
- **Cubism：** Cubism が必要です。公開 `dev.turboism.sdk` 契約のみを使用します（正確な対応バージョンは下記の自動生成ブロックを参照）。
- **インターフェースモード：** `swing`。
- **プラグイン依存関係：** なし。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

本プラグインは**開発専用**のソースリポジトリプラグインです。開発ランタイムでビルド・読み込み後、**Turboism -> プラグイン管理** から **Model Template Workbench** を有効にしてください。

## 使い方

1. Cubism Editor でモデルドキュメントを開きます。
2. **Turboism -> モデルテンプレート ワークベンチ...** を開きます。
3. Cubism 5.1+ ではテンプレートを選択して ArtMesh マッピングとマージ設定を確認後、**テンプレートを適用（単一 Undo）** をクリックします。
4. Cubism 5.0.x では **.cmo3 ファイルを選択して適用...** から直接適用できます。

## 機能宣言（Capabilities）

- `cubism.editor-commands.execute`

## 権限

| 権限 | スコープ | 理由 |
|---|---|---|
| `turboism.event.subscribe` | `application` | ポーリングなしでカタログ更新やプレビュー失効を行うためライフサイクルイベントを購読します。 |
| `turboism.action.register` | `application` | コマンドパレットから呼び出せるアクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニューにエントリを追加します。 |
| `turboism.ui.file-chooser.request` | `application` | `.cmo3` インポートおよび Cubism 5.0 互換適用のためユーザー承認ファイル選択を要求します。 |
| `turboism.file.read` | `application` | パスを露出せずに承認済み `.cmo3` データを読み込みます。 |
| `turboism.cubism.model.read` | `application` | テンプレート一覧取得とドライラン ArtMesh マッピングプレビューを実行します。 |
| `turboism.cubism.model.write` | `application` | ローカルテンプレートの作成・インポート・削除および単一 Undo でのテンプレート適用を行います。 |

## プライバシーとデータ

### ネットワーク

ネットワーク通信は一切行いません。

### ローカルデータ

プラグイン固有のローカルファイルは保存しません。

### テレメトリ

テレメトリは送信しません。

## ステータスと制限事項

- **ステータス：** 開発中。
- テンプレートライブラリ管理と詳細マージ設定には Cubism Editor 5.1.00 以降が必要です。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| 互換モードが表示される | Cubism 5.0.x 環境では `.cmo3` 直接適用を使用するか、5.1.00 以降へ更新してください。 |
| 削除ボタンが無効 | `OFFICIAL` テンプレートは読み取り専用です。`LOCAL` テンプレートを選択してください。 |

## 変更履歴

### 0.1.0

- 初回リリース。

## サポートとライセンス

- **プロジェクト Web サイト：** [https://turboism.dev](https://turboism.dev)
- **公開元：** Turboism Contributors
- **ライセンス：** Project License
- **プラグイン ID：** `dev.turboism.plugin.model-template-workbench`
