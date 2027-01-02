---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.animation-curve-tools
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: workflow
tags: animation, curve, easing, retime, timeline
turboismApi: "[0.70.20,)"
requiresCubism: true
interface: swing
---

# アニメーションカーブツール

> **Turboism 公式プラグイン** · **ステータス: 開発中**

対話型のアニメーションカーブイージングプリセット、お気に入り、ハンドル整理、フレームステップベイク、カーブ保持クロストラック貼り付け、複数トラック選択リタイム、リップシンク/まばたきエフェクトベイク、パラメータブックマーク管理のワークベンチを提供します。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.0` |
| プラグイン ID | `dev.turboism.plugin.animation-curve-tools` |
| カテゴリー | `workflow` |
| タグ | animation, curve, easing, retime, timeline |
| Cubism が必要 | はい |
| インターフェース | `swing` |
| ライセンス | プロジェクトライセンス |

## 機能概要

- **イージングプリセット＆カーブ調整:** 8 ファミリー全 25 種の `AnimationEasingPreset` を静的 Java2D 3 次ベジェ曲線サムネイル、カテゴリー/検索フィルター、永続的な `★` お気に入りとともに一覧表示し、プリセット適用・ハンドル整理・フレームステップベイク（`stepFrames >= 2`）を単一のネイティブ Undo ステップで実行します。
- **クロストラックカーブ貼り付け:** ベジェハンドル情報を含むソース浮動小数点パラメータのキーフレーム範囲を取得し、副作用のないドライラン計画で競合や未検出パラメータポリシー（`FAIL_ON_MISSING`、`SKIP_MISSING`、`AUTO_CREATE_OR_ACTIVATE`）を確認してからアトミックに貼り付けます。
- **複数トラック選択リタイム:** 選択した属性・シーンマーカー・トラックのユーザーデータイベントを固定アンカー（`EARLIEST`、`LATEST`、`ORIGIN`、`CUSTOM`）とスケール倍率、任意の区間イージングプリセットでドライラン検証後に単一 Undo でリタイムします。
- **エフェクトベイク（リップシンク＆まばたき）:** Live2D モデルおよび MOC3 トラック上の LipSync / EyeBlink エフェクト状態と対象パラメータを確認し、元のエフェクトのクリアオプション付きで編集可能な浮動小数点パラメータキーフレームへ単一 Undo でベイクします。
- **パラメータブックマーク:** Cubism のモーダルダイアログを表示せずに、キャリアモデルトラック間でアニメーターのパラメータブックマークを一覧・検索・作成・名前変更・登録パラメータ更新・並び替え・削除・競合ポリシー（`SKIP_DUPLICATE_PARAMETERS`、`OVERWRITE_SAME_TITLE`、`APPEND_COPY`）指定の一括コピーまで単一 Undo で実行します。
- **イベント駆動シーン同期:** ポーリングタイマーを使用せず、Undo/Redo・アニメーションリソース変更・パラメータブックマーク変更イベント（`AnimationParameterBookmarkLifecycleEvent.After`）でプレビューを自動失効させ、アクティブドキュメント切替時に自動再バインドします。

## 要件と互換性

- **SDK API 範囲:** `[0.70.20,)`。
- **Cubism:** Cubism が必要です。新規ハードコード済みホストシンボルを追加せず公開 `dev.turboism.sdk` アニメーションタイムライン API のみを使用し、全 21 個の正確なレビュー済み Cubism Editor 5.0.00–5.3.05 リリースに対応します。
- **インターフェースモード:** `swing`。
- **プラグイン依存関係:** 宣言されていません。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

これは開発専用のソースリポジトリプラグイン（**development-only**）です。現在、標準の Turboism リリースパッケージには同梱されておらず、公式プラグインマーケットでも配布されていません。本リポジトリの開発ランタイムからビルドして読み込み、**Turboism -> プラグイン管理** で **アニメーションカーブツール** を有効にしてください。

## 使い方

1. Cubism Editor でアニメーションドキュメントを開きます。
2. **Turboism -> アニメーションカーブツール...**（または **Turboism -> アニメーションカーブツール** サブメニューおよびコマンドパレットの登録済みコマンド）からノンモーダルワークベンチを開きます。
   - `dev.turboism.plugin.animation-curve-tools.open-workbench`: **イージングプリセット＆カーブ調整** タブでワークベンチを開きます。
   - `dev.turboism.plugin.animation-curve-tools.open-bezier-paste`: **クロストラックカーブ貼り付け** タブを開きます。
   - `dev.turboism.plugin.animation-curve-tools.open-selection-retime`: **複数トラック選択リタイム** タブを開きます。
   - `dev.turboism.plugin.animation-curve-tools.quick-tidy-handles`: ハンドル整理モードで **イージングプリセット＆カーブ調整** を開きます。
   - `dev.turboism.plugin.animation-curve-tools.open-effect-bake`: **エフェクトベイク**（LipSync & EyeBlink）タブを開きます。
   - `dev.turboism.plugin.animation-curve-tools.open-parameter-bookmarks`: **パラメータブックマーク** タブを開きます。
3. 5 つのワークベンチタブ（**イージングプリセット＆カーブ調整**、**クロストラックカーブ貼り付け**、**複数トラック選択リタイム**、**エフェクトベイク**、**パラメータブックマーク**）を使い分けます。
   - カーブ調整・貼り付け・リタイムの各タブでは **ドライランプレビュー** で件数と競合を確認してから **適用（単一 Undo）** を実行します。
   - **エフェクトベイク** タブでは Live2D モデルまたは MOC3 トラックを選び、必要に応じて **ベイク後に元のエフェクトをクリアする** を有効にして **LipSync をベイク（1回のUndo）** または **EyeBlink をベイク（1回のUndo）** をクリックします。
   - **パラメータブックマーク** タブではキャリアモデルトラックを選択してブックマークを作成・編集・並び替え・削除するか、競合ポリシーを選んで対象トラックへ一括コピーします。

## 機能

プラグインマニフェストには機能は宣言されていません。

## 権限

| 権限 | スコープ | 要求理由 |
|---|---|---|
| `turboism.event.subscribe` | `application` | ポーリングなしでワークベンチを同期するため、履歴・プロジェクトドキュメント・アニメーションリソース・パラメータブックマークのライフサイクルイベントを購読します。 |
| `turboism.action.register` | `application` | コマンドパレットから検索可能なアニメーションカーブツールワークベンチアクションを登録します。 |
| `turboism.ui.menu.contribute` | `application` | Turboism メニュー配下にアニメーションカーブツールワークベンチ項目を追加します。 |
| `turboism.cubism.model.read` | `application` | アクティブなアニメーションシーン、トラック、キーフレーム、マーカー、LipSync/EyeBlink エフェクト、パラメータブックマークを読み取り、副作用のない貼り付け・リタイムのドライラン計画を実行します。 |
| `turboism.cubism.model.write` | `application` | イージングプリセット、ハンドル整理、フレームステップベイク、カーブ保持貼り付け、複数トラック選択リタイム、LipSync/EyeBlink エフェクトベイク、パラメータブックマーク編集を単一のネイティブ Undo ステップでコミットします。 |
| `turboism.file.read` | `application` | プラグイン状態ストレージからお気に入りイージングプリセットを読み込みます。 |
| `turboism.file.write` | `application` | プラグイン状態ストレージにお気に入りイージングプリセットを保存します。 |

## プライバシーとデータ

### ネットワーク

ネットワーク接続は行いません。

### ローカルデータ

バージョンヘッダー `# turboism.animation-curve-tools.favorites v1` と改行区切りの `AnimationEasingPreset` 名をプラグイン状態ファイル `favorite-easing-presets.txt` にアトミックに保存します。状態ストレージが利用できない場合は、現在のセッション中メモリ内で動作します。プロジェクトパスやユーザーのアニメーション内容は保存しません。

### テレメトリー

このプラグインはテレメトリーを送信しません。

プラグイン ID が付加されたプラグインのライフサイクル記録と障害記録が、Turboism のセッションログおよび Cubism のホストログに記録されることがあります。

## 状態と制限

- **ステータス:** 開発中。
- バッチ調整操作は `AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS`（1 コミットあたり最大 4096 操作）で制限されます。
- フレームステップベイクは中間ベジェ曲線を破壊的に置き換えるため、コミット前に警告を表示します。
- ホスト契約が書き込み操作をサポートしない場合や `AnimationParameterBookmarkService` が利用できない場合、ワークベンチは安全に縮退し書き込み操作を無効のまま維持します。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| アクティブなアニメーションシーンがない | Cubism Editor でアニメーション（`.can3`）ドキュメントを開き、**シーンを更新** をクリックしてください。 |
| 適用ボタンが無効 | 先に **ドライランプレビュー** を実行し、報告された検証エラーやフレーム競合を解消してください。 |
| 再起動後にお気に入りが残らない | 状態ストレージの診断情報を確認してください。セッション中はメモリ内のお気に入りが引き続き機能します。 |

## 変更履歴

### 0.1.0

- イージングプリセット＆カーブ調整、クロストラックカーブ貼り付け、複数トラック選択リタイム、エフェクトベイク（LipSync & EyeBlink）、パラメータブックマークの 5 タブおよび `open-effect-bake`・`open-parameter-bookmarks` コマンド入口とブックマークイベント同期を備えた初回リリース。

## サポートとライセンス

- **プロジェクトウェブサイト:** [https://turboism.dev](https://turboism.dev)
- **パブリッシャー:** Turboism Contributors
- **ライセンス:** プロジェクトライセンス
- **プラグイン ID:** `dev.turboism.plugin.animation-curve-tools`
