---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.11
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.11,)"
requiresCubism: false
interface: embedded
---

# サイドバーパネル (Sidebar Panels)

> **公式 Turboism プラグイン** · **ステータス：プレビュー**

Cubism のネイティブパレット（プロジェクト、パーツ、デフォーマ、パラメータ、インスペクタ、ツール詳細、ログなど）およびカスタム Turboism タブをキャンバス右側の縦型ツールストリップから再利用可能なフライアウトで展開します。

| 項目 | 値 |
|---|---|
| バージョン | `0.68.11` |
| プラグイン ID | `dev.turboism.plugin.paletteflyout` |
| カテゴリ | `workflow` |
| タグ | palette, flyout, workflow, floating-window |
| Cubism 必須 | いいえ |
| インターフェース | `embedded` |
| ライセンス | Project License |

## 主な機能

- 現在のワークスペースにドックされているネイティブパレットとカスタム Turboism タブを自動検出します。
- キャンバス右側の縦型ツールストリップに固定順でネイティブアイコンボタンを配置します。
- 共有フライアウトウィンドウにライブコンポーネントを借用し、フィルタボックスなどの拡張機能も含めてリアルタイム同期します。
- フライアウトを閉じる・切り替える・無効化すると元のドック位置へ安全に復元します。

<!-- compatibility:begin -->
**Cubism Editor バージョン対応（自動生成）：** 全審査済みバージョン（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05、21 個の正確なバージョン）.
全機能（審査済みバージョン）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完全なマトリクス: [compatibility matrix](../../compatibility/cubism/plugins_ja.md)
<!-- compatibility:end -->
