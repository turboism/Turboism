---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.main-view-ime-lock
version: 0.1.5
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: ime, input-method, shortcuts, viewport, workspace
turboismApi: "[0.68.1,)"
requiresCubism: true
interface: none
---

# メインビュー IME ロック

> **Turboism 公式プラグイン** · **ステータス：プレビュー**

Cubism のメインビュー操作中に IME 変換を一時停止し、単一文字ショートカットの誤作動を防ぎながら、テキスト入力欄や他ウィンドウでは通常どおり IME を利用できるようにします。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.5` |
| プラグイン ID | `dev.turboism.plugin.main-view-ime-lock` |
| カテゴリ | `workflow` |
| タグ | ime, input-method, shortcuts, viewport, workspace |
| Cubism 必須 | はい |
| インターフェース | `none` |
| ライセンス | Project License |

## 主な機能

- Cubism メインウィンドウ内の非テキストコンポーネントで IME 変換を停止し、単一文字のモデリングショートカットや `Shift` 修飾キーで CJK IME ポップアップが開かないようにします。
- 編集可能なテキスト欄（`JTextComponent` / `TextComponent`）、モーダル・モードレスダイアログ、プラグインウィンドウ、外部アプリケーションには干渉せず、文字入力時は通常どおり IME を使用できます。
- 行ラベルが `ID` で終わる識別子入力欄では Cubism が ASCII 識別子のみを受け付けるため英数入力モードを維持し、通常のテキスト入力欄では直前の入力モードを復元します。
- **プラグイン設定 -> Main View IME Lock** に有効化チェックボックスとロック範囲セレクターを追加します：
  - **Cubism メインウィンドウ（非テキスト領域）** *（既定）*：メインウィンドウ内の非編集コントロールで IME をロックし、ダイアログや他ウィンドウはそのままにします。
  - **メインビューキャンバスのみ（OpenGL ビューポート）**：OpenGL ビューポート（`GLJPanel` / `GLCanvas`）にフォーカスがある場合のみ IME をロックします。
  - **すべての Cubism ウィンドウ（非テキスト領域）**：すべての Cubism ウィンドウおよびダイアログの非編集コントロールで IME をロックし、テキスト入力欄と外部アプリは対象外とします。
- チェック解除、ロック範囲の変更、またはプラグイン無効化時に、変更したすべてのコンポーネントの IME 状態を自動復元します。

## 要件と互換性

- **SDK API 範囲：** `[0.68.1,)`。
- Turboism premain エージェント経由で起動された Cubism Editor 5.x セッションが必要です。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

Turboism の標準リリースパッケージに同梱されており、プラグインディレクトリにも公開されています。
**プラグイン管理** で **Main View IME Lock** を有効にし、指示があれば Cubism Editor を再起動してください。

## 使い方

1. **プラグイン管理** で **Main View IME Lock** を有効にします。
2. **プラグイン設定 -> Main View IME Lock** を開き、**IME を英数にロック** の切り替えと **ロック範囲** を選択します。
3. 通常どおり Cubism のメインビューを操作します。非テキスト領域では IME が自動的に停止し、テキスト入力欄や他ウィンドウへ移動すると自動的に再開します。

## 宣言された機能（Capabilities）

プラグインマニフェストに宣言された機能はありません。

## 権限

- `turboism.config.plugin.read`
- `turboism.config.plugin.write`
- `turboism.ui.settings.contribute`

## プライバシーとデータ

有効化フラグと選択したロック範囲のみをプラグイン設定に保存します。ユーザーデータの収集や外部送信は行いません。

## ステータスと制限事項

- プレビュー版です。文字サブセットを変更せずに AWT `InputContext` の変換状態を切り替えることで Windows の半角変換モードを維持しつつ、フォールバックとしてコンポーネントの入力メソッドを無効化します。AWT `InputContext` の変換状態変更を無視するサードパーティ製 TSF IME では、IME 側の表示インジケーターが変わらない場合があります。

## トラブルシューティング

- **ツールバーやパレットで IME が有効になる場合**：**プラグイン設定 -> Main View IME Lock** の **ロック範囲** を **Cubism メインウィンドウ（非テキスト領域）** または **すべての Cubism ウィンドウ（非テキスト領域）** に切り替えてください。
- **一時的に無効化したい場合**：**プラグイン設定 -> Main View IME Lock** で **IME を英数にロック** のチェックを外して **適用** または **OK** をクリックすると、すべてのコンポーネントが即座に復元されます。

## 変更履歴

### 0.1.5

- 有効化トグルと適用範囲セレクターのデフォルト値を宣言し、インラインおよびページ単位のリセット操作で既定値に戻せるようにしました。
- 同梱の `:plugins:shared:settings-binding` ヘルパーを更新しました。

### 0.1.4

- ローカライズされた README を修正し、Cubism 互換性ドキュメントを自動生成の互換性マトリクスと整合させました。

### 0.1.3

- 文字サブセットを設定せずに AWT `InputContext` の変換状態を切り替えることで、Windows の半角英数字および記号の変換モードを維持するようにしました。

### 0.1.2

- Turboism 0.70.19 向けのイベント駆動ライフサイクルおよびランタイム保守アップデート。

### 0.1.1

- フォーカス有効化後に AWT `InputContext` サブセットで入力モードを切り替え、`ID` 接尾辞ラベルの識別子欄を英数入力モードに維持するよう改善。

### 0.1.0

- 初回リリース。プラグイン設定のトグルと 3 種類のロック範囲（メインウィンドウ、メインビューキャンバスのみ、全 Cubism ウィンドウ）を追加。

## サポートとライセンス

不具合は [Turboism Issues](https://github.com/turboism/Turboism/issues) へご報告ください。Project License の下で提供されます。
