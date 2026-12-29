[English](../en/README.md) / [简体中文](../zh/README.md) / [日本語](../ja/README.md) / [한국어](../ko/README.md)

# Turboism

[![CI ステータス](https://img.shields.io/github/actions/workflow/status/turboism/Turboism/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/turboism/Turboism/actions/workflows/ci.yml)
[![最新リリース](https://img.shields.io/github/v/release/turboism/Turboism?include_prereleases&sort=semver&style=flat-square&label=release)](https://github.com/turboism/Turboism/releases)
[![ライセンス：AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-blue?style=flat-square)](../../LICENSE)
[![対応プラットフォーム：Windows x64](https://img.shields.io/badge/platform-Windows%20x64-0078D6?style=flat-square)](#対応プラットフォーム)
[![Cubism Editor 5.0-5.3](https://img.shields.io/badge/Cubism%20Editor-5.0%20--%205.3-31A8FF?style=flat-square)](#cubism-対応状況)
[![ACP v1](https://img.shields.io/badge/ACP-v1-6E56CF?style=flat-square)](../../plugins/acp/README_ja.md)
[![MCP サーバー](https://img.shields.io/badge/MCP-server-6E56CF?style=flat-square&logo=modelcontextprotocol&logoColor=white)](../../plugins/mcp/README_ja.md)
[![Discord](https://img.shields.io/badge/Discord-join-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/bect4anknH)
[![QQ グループ](https://img.shields.io/badge/QQ-726739398-1EBAFC?style=flat-square&logo=qq&logoColor=white)](#コミュニティ)

<p align="center">
  <img src="../assets/readme/Turboism-loading-beta.gif" alt="Turboism ベータ版の起動画面" width="428" height="135">
</p>

## 免責事項

Turboism は独立したサードパーティープロジェクトであり、Live2D Inc. との提携・推奨・スポンサー関係はなく、Cubism 公式製品ではありません（Live2D、Cubism および関連標章は Live2D Inc. または各権利者に帰属します）。

Turboism は Cubism Editor を配布せず、ライセンス認証の回避、制限機能の解除、保有ライセンスの範囲を超えた権限取得・利用を補助することは一切ありません。別途、正規ライセンスを取得した Cubism Editor が必要です。

本ソフトウェアは [AGPL-3.0-only](../../LICENSE) の下で**現状のまま**提供されます。導入前に [EULA](EULA.md) をご確認のうえ、プロジェクトのバックアップを各自で保管してください。

## 概要

Turboism は **Live2D Cubism Editor** 向けのランタイム拡張ツール兼プラグインフレームワーク（Windows 主軸）です。Java Agent と公開 SDK をベースに、パラメータ・メッシュ編集支援、PSD 補助、パレット拡張、ローカル自動化などの機能を追加します（利用可能な機能はプラグインと Editor バージョンに依存します）。

## スクリーンショット

<p align="center">
  <img src="../assets/readme/Turboism-sidebar.gif" alt="Live2D Cubism Editor のサイドバーに表示された Turboism パネル" width="49%">
  <img src="../assets/readme/performance-opt.png" alt="最適化プリセットと Python 実行環境の状態を表示する Turboism 設定のパフォーマンス画面" width="49%">
  <br>
  <img src="../assets/readme/plugin-market.png" alt="プラグイン詳細を表示した Turboism プラグインマーケット" width="49%">
  <img src="../assets/readme/recent-board-and-worktime.png" alt="Cubism Editor の最近のファイル画面" width="49%">
</p>

## 現在の機能

### フレームワーク

- **パフォーマンス** — 「設定 → パフォーマンス」で JVM プロファイルを選び、描画、モデルの読み込み、メッシュ編集、デフォーマのドラッグ、テクスチャアトラスの操作、書き出しを最適化できます。
- **プラグインと更新** — マーケットでプラグインをインストール、更新、無効化できます。Turboism は署名、権限、SDK と Editor の互換性を確認します。署名を検証したフレームワークの更新は、次回の Turboism 経由の起動時に反映されます。
- **ワークスペースと開発ツール** — Turboism メニューから設定、ショートカット、診断ツールを開けます。開発者は Java SDK（`dev.turboism:sdk`）または別プロセスの Python SDK（`turboism-sdk`）を利用できます。

### ファーストパーティプラグイン

標準パッケージには **44 個のファーストパーティプラグイン**が含まれます。これらのプラグインはプラグインマーケットでも独立して配信されます。対応バージョンと実機テストの結果は[プラグイン互換性マトリクス](../../compatibility/cubism/plugins_ja.md)をご覧ください。

| 用途 | 同梱プラグイン |
| --- | --- |
| メッシュの頂点配置、三角形分割、ブラシ選択 | `turbo-mesh`, `geometric-mesh-layout`, `selection-brush` |
| アートメッシュとデフォーマのミラーリング、行・列の変形、一括リネーム、その場複製 | `artmesh-mirror`, `mesh-edit-mirror-axis-enhance`, `mirror-relation`, `boundingbox-warp-mirror`, `warp-deformer-alt-symmetry`, `warp-row-column-deform`, `deformer-batch-rename`, `paste-in-place` |
| パラメータの一括転送と同期、物理演算の設定・録画、連番画像の読み込み | `parameter-batch-transfer`, `parameter-sync`, `physics-editor-group-batch`, `physics-gif-recorder`, `physics-runtime-parameter-monitor`, `frame-animation-import` |
| PSD の外部編集、複数の PSD からのクリッピングマスクの読み込み、GLB・glTF・OBJ モデルの読み込み | `external-psd-edit`, `psd-clip-mask-import`, `model-import-3d` |
| テクスチャアトラスの配置と使用率の確認 | `atlas-maxrects-bssf`, `atlas-dalsoo-polygon`, `atlas-bitmask-nesting`, `atlas-folder-layout`, `texture-atlas-stats` |
| パネルとフライアウトのカスタマイズ、コマンド検索（`Ctrl+K`）、メインビューでの IME 制御 | `ui-theme`, `command-palette`, `main-view-ime-lock`, `cubism-tab-filter`, `palette-flyout`, `palette-label-style`, `scene-palette-enhancer` |
| 最近のプロジェクトの再表示、取り消し履歴、マスク、性能、作業時間の確認 | `recent-project-board`, `recent-preview`, `history-panel`, `clipmask-viewer`, `perf-stats`, `project-work-time` |
| WebDAV バックアップと保護付き書き出し | `webdav-backup`, `protected-export` |
| ローカル MCP サーバーによる編集の自動化と ACP エージェントとの対話 | `mcp`, `acp` |
| 自由角度のモデリングガイドとパラメータの誤編集防止ロック | `modeling-guide`, `parameter-lock` |

### GraalVM と Python SDK

#### JVM ランタイム

Cubism は既定で付属の Java を使用します。別の Java 実行環境である GraalVM に切り替えると、複雑なモデルの編集中にフレームレートが向上する場合があります。

「設定 → パフォーマンス」で **GraalVM** を選択します。Windows x64 では、Turboism 専用の GraalVM をインストールするか、既存のインストール先を指定できます。Turboism から Cubism を再起動すると設定が反映されます。

#### Python SDK とスクリプト

Python SDK（`turboism-sdk`、`:sdk` から自動生成）を使うと、完全な `.pyi` 型ヒント、遅延コミット `authoring_transaction(...)` バッチ、共有メモリによるゼロコピー転送を備えた Python 3.10+ で Cubism の編集作業を自動化できます。Turboism は別プロセスで Python ワーカーを実行し、各 SDK 呼び出しの権限を確認します。

「設定 → パフォーマンス」で Python 3.10+ の状態を確認できます。開発者は Turboism の `scripts/` 内にサブフォルダーを作り、`script.json`（`"language": "py"`）と `main.py` を配置し、`context.scripts().run(...)` でスクリプト ID を指定して実行します。

## 対応プラットフォーム

- **Windows (x64)** — 主なサポート対象です。EXE インストーラーまたはポータブル ZIP を利用できます。
- **Linux** — 開発者は Proton（Wine）経由で Cubism の動作を検証します。Linux ネイティブのインストーラーは提供していません。
- **macOS** — ZIP 版は macOS では動作未検証のプレビュー版です。動作報告は [GitHub Issues](https://github.com/turboism/Turboism/issues) にお寄せください。

## Cubism 対応状況

| Cubism Editor | 主な機能と制限 |
| --- | --- |
| 5.0.00 – 5.0.06 | アニメーションには一部対応します。Turboism では自動バックアップ、メッシュ形状の読み取り、保護付き書き出しは利用できません。 |
| 5.1.00 – 5.1.03 | 自動バックアップ、揺れの自動設定の読み取り、保護付き書き出しに対応します。Edit API ブリッジは 5.1.02 以降で利用できます。 |
| 5.2.00 – 5.2.03 | `turbo-mesh`、モデリング用選択ブラシ、タイムライン編集、多角形に沿ったアトラス配置に対応します。 |
| 5.3.00 – 5.3.04 | パーツのインスペクタ項目と不透明度を編集できます。MOC 書き出し設定を読み取れますが、表示情報は取得できません。 |
| 5.3.05 | MOC 書き出しの表示情報を含め、すべての機能グループを利用できます。 |

Turboism は表にある **21 種類の Editor バージョン**にのみ対応し、非対応の機能を無効にします。API ごとの対応状況は[機能マトリクス](../../compatibility/cubism/capabilities_ja.md)をご覧ください。実機テストの範囲はプラグインごとに異なります。

## インストール

Cubism Editor を終了してプロジェクトをバックアップしたうえで、[最新の GitHub Release](https://github.com/turboism/Turboism/releases/latest) からパッケージをダウンロードしてください。標準パッケージにはすべての公式プラグインが含まれます。

現在のインストーラーにはコード署名がないため、実行前に `.sha256` でハッシュを確認することを推奨します：

```powershell
Get-FileHash ".\TurboismInstaller-<version>.exe" -Algorithm SHA256
```

### EXE インストーラー（Windows 推奨）

`TurboismInstaller-<version>.exe` を実行し、ウィザードに従ってインストールしてください（インストーラー UI は英語・簡体字中国語・日本語・韓国語に対応。実行時言語は `config.json` で設定します）。Cubism 公式の起動 `.bat` との統合は既定で有効（アンインストール時に自動復元）となり、アップグレード時は既存の `disabledPlugins` 設定を引き継ぎます。導入後は生成されたショートカットから起動してください。

### ZIP（ポータブル版）

1. `turboism-<version>.zip` を Cubism 本体とは別のフォルダーに展開します。
2. 設定ツールを実行し、対象の Cubism とプラグインを選択して保存します：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File ".\configure_turboism.ps1"
   ```
3. 生成されたショートカット、またはフォルダー内の `launch-cubism-turboism.bat` から Cubism を起動します。

## 開発

### プラグイン開発

プラグインを作るだけなら Turboism 本体のクローンやビルドは不要で、**JDK 17 以上**があれば開発できます：

1. [プラグインテンプレート](https://github.com/turboism/turboism-plugin-template) から新規リポジトリを作成し、`./scripts/setup.sh`（Windows は `.\scripts\setup.ps1`）を実行して `turboism-sdk-<version>.jar` と `turboism-event-processor-<version>.jar` を取得・検証します（手動で `libs/` に配置することも可能です）。
2. `./gradlew build`（Windows は `gradlew.bat build`）でビルドします。

このリポジトリ内で試す場合は、[デモプラグイン](../../plugins/demo/README.md)（[build.gradle.kts](../../plugins/demo/build.gradle.kts)、[plugin.json](../../plugins/demo/src/main/resources/META-INF/turboism/plugin.json)）を参照し、次のコマンドでビルドできます：

```bash
./gradlew :plugins:demo:test :plugins:demo:jar
```

> 注：`plugins:demo` は開発専用であり、配布パッケージには含まれません。プラグインは `:sdk`（`dev.turboism:sdk`）のみを `compileOnly` で参照し、SDK の同梱やランタイム内部・`com.live2d.*` への直接依存は避けてください。ライフサイクルや権限ルールは[プラグイン開発ガイド](../../sdk/plugin-author-guide.md)に記載しています。

### フレームワーク開発

**Git** と **JDK 17** が必要です（リポジトリ内の `./gradlew` / Windows では `gradlew.bat` を使用）：

```bash
git clone https://github.com/turboism/Turboism.git
cd Turboism
./gradlew devCheck
```

- **開発・検証環境**：**Windows x64** ではネイティブの Cubism ホスト検証を実行でき、**Linux** では Xvfb 上でのヘッドレス検査・単体テストと Proton（Wine）経由の Cubism ホスト検証に対応しています。
- **ローカル SDK 検証**：スタンドアロンプラグインからローカル変更を参照したい場合は、SDK と `@SubscribeEvent` アノテーションプロセッサを `~/.m2` に公開できます：
  ```bash
  ./gradlew :sdk:publishToMavenLocal :event-processor:publishToMavenLocal
  ```
- モジュール境界、トランザクション、検証ゲートの詳細は[アーキテクチャ](../architecture/ARCHITECTURE.md)を参照してください。

## ドキュメント

- [ユーザー・開発者向けドキュメント](https://docs.turboism.dev)
- [アーキテクチャ](../architecture/ARCHITECTURE.md) · [ロードマップ](../ROADMAP.md)
- [SDK API 契約](../../sdk/api-contracts/) · [現在の公開 SDK サーフェス](../../sdk/api-contracts/current.txt)
- [プラグイン開発ガイド](../../sdk/plugin-author-guide.md) · [Java プラグインテンプレート](https://github.com/turboism/turboism-plugin-template) · [Python プラグインテンプレート](https://github.com/turboism/turboism-python-plugin-template) · [デモプラグイン](../../plugins/demo/README.md)
- [リリース手順](../RELEASING.md) · [変更履歴](CHANGELOG.md)

## コミュニティ

- **Discord** — サポートの依頼やフレームワーク・プラグインの相談：https://discord.gg/bect4anknH
- **QQ グループ** — `726739398`（QQ を利用するコミュニティメンバー向け）。
- **フィードバック** — 不具合報告や機能要望に必要な情報は[フィードバックとリクエスト](https://turboism.dev/docs/ja/report-a-bug)をご覧ください。

## ライセンス

Copyright © 2026 Turboism Contributors. 本ソフトウェアは [AGPL-3.0-only](../../LICENSE) の下で公開されています（サードパーティー部品には各ライセンスが適用されます）。
