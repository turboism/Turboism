---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-step-response-diagnostics
version: 0.1.0
kind: feature
status: development
delivery: development-only
category: modeling
tags: physics, simulation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 物理ステップ応答診断

> **Turboism 公式プラグイン** · **ステータス：開発中**

Cubism の物理演算シミュレータのパラメータパネル内に、イベント駆動の 60Hz 決定論的ステップ応答診断曲線（ピーク飽和率・クリッピング警告・整定時間）を表示します。

| 項目 | 値 |
|---|---|
| バージョン | `0.1.0` |
| プラグイン ID | `dev.turboism.plugin.physics-step-response-diagnostics` |
| カテゴリ | `modeling` |
| タグ | physics, simulation |
| Cubism 必須 | はい |
| インターフェース | `swing` |
| ライセンス | Project License |

## 主な機能

- **60Hz 決定論的ステップ応答曲線：** `PhysicsSimulatorService#simulateTransientAsync` で読み取り専用の 1.0 秒保持・3.5 秒解放シミュレーションを実行し、入力波形と選択中グループの各出力チャンネルを `HostPanelSurfaceService` 内に描画します。
- **ピーク飽和率とクリッピング警告：** 非クランプ到達度に基づくチャンネル別ピーク飽和率（%）を表示し、100%（`±1.0` 境界）を超えるチャンネルを警告表示します。
- **整定時間診断：** 各出力チャンネルの整定時間（秒）を凡例に表示し、物理設定の調整を支援します。
- **完全イベント駆動・ポーリングなし：** グループ選択変更、設定リビジョン変更、展開時、または **ステップ応答を再計算** クリック時のみ再計算します。折りたたみ中はシミュレーションを実行しません。
- **折りたたみ状態の永続化と共存：** 折りたたみ設定を再起動後も保持し、**Physics Runtime Parameter Monitor** と同一スロットで共存します。

## 要件と互換性

- **SDK API 範囲：** `[0.70.19,)`。
- **Cubism：** Cubism が必要です。対応バージョンは下記の互換性ブロックを参照してください。`HostPanelSurfaceService` が利用可能な場合のみ有効化されます。
- **インターフェース：** `swing`。
- **プラグイン依存関係：** なし。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->

## インストールと有効化

これは開発専用のソースリポジトリプラグイン（**development-only**）です。現在、標準の Turboism リリースパッケージには同梱されておらず、公式プラグインマーケットでも配布されていません。

1. 本リポジトリの開発ランタイムからこのプラグインをビルドして読み込みます。
2. **Turboism → プラグイン管理** で **Physics Step Response Diagnostics** を有効にします。
3. Cubism Editor で **モデリング → 物理演算・シーンブレンド設定** を開きます。

## 使い方

1. 対象モデルの **物理演算・シーンブレンド設定** ウィンドウを開き、物理グループを選択します。
2. パラメータ一覧上部の **ステップ応答** セクションで、入力波形・出力応答曲線・`±1.0` 飽和境界・ピーク飽和率・整定時間を確認します。
3. 振り子や出力倍率を変更すると、設定変更イベントに応じて曲線が自動再計算されます。
4. **↻ ステップ応答を再計算** をクリックして手動再計算するか、ヘッダーをクリックして折りたたむことができます。

## 機能（Capabilities）

プラグインマニフェストに宣言された機能はありません。

## 権限

プラグインマニフェストに宣言された権限はありません。

## プライバシーとデータ

### ネットワーク

ネットワーク接続は行いません。

### ローカルデータ

標準の Java ユーザー設定（`turboism/plugin/physics-step-response-diagnostics`）に折りたたみ状態（`collapsed`）のみを保存します。`.cmo3` プロジェクトファイルは変更しません。

### テレメトリ

テレメトリは送信されません。プラグインのライフサイクルおよびエラー記録は、プラグイン ID 付きで Turboism セッションログおよび Cubism ホストログに記録される場合があります。

## ステータスと制限事項

- **ステータス：** 開発中。
- Cubism ホスト上で `HostPanelSurfaceService` と `PhysicsSimulatorService` が有効である必要があります。
- 読み取り専用の過渡シミュレーションを実行し、各スライス後にライブポーズを復元します。

## トラブルシューティング

| 症状 | 確認事項 |
|---|---|
| ステップ応答セクションが表示されない | 物理設定を開く前にプラグインが有効になっているか確認するか、ウィンドウを開き直してください。 |
| グラフが更新されない | **ステップ応答** ヘッダーをクリックして展開してください。折りたたみ中は計算をスキップします。 |
| 100% 超のクリッピング警告が出る | 出力倍率や入力重みを下げてピーク到達度を `±1.0` 以内に収めてください。 |

## 変更履歴

### 0.1.0

- 物理シミュレータパラメータパネル内でのイベント駆動 60Hz 決定論的ステップ応答診断曲線の初回リリース。

## サポートとライセンス

- **プロジェクトウェブサイト：** [https://turboism.dev](https://turboism.dev)
- **公開元：** Turboism Contributors
- **ライセンス：** Project License
- **プラグイン ID：** `dev.turboism.plugin.physics-step-response-diagnostics`
