---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.artmesh-mirror
version: 0.68.7
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: mesh, artmesh, editing, symmetry
turboismApi: "[0.70.0,)"
requiresCubism: true
interface: none
---

# 아트메쉬 미러

> **Turboism 공식 플러그인** · **상태: 프리뷰**

일반 모델링 모드에서 아트메쉬 정점을 대칭 편집합니다. 선택 메쉬가 변경되면 축이 현재 선택 항목의 중심으로 재설정됩니다.

| 세부 정보 | 값 |
|---|---|
| 버전 | `0.68.7` |
| 플러그인 ID | `dev.turboism.plugin.artmesh-mirror` |
| 카테고리 | `modeling` |
| 태그 | mesh, artmesh, editing, symmetry |
| Cubism 필요 | 예 |
| 인터페이스 | `none` |
| 라이선스 | 프로젝트 라이선스 |

## 기능 개요

通常のモデリング画面でアートメッシュの頂点を対称編集します。選択するメッシュが変わると、軸は選択範囲の中心へ戻ります。

## 요구 사항 및 호환성

Turboism API: `[0.70.0,)`. Cubism Editor: [0.70.0,)0–[0.70.0,)4.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

Turboism の公式配布に同梱されます。プラグイン管理で有効・無効を切り替えます。

## 사용 방법

専用のキャンバスボタンで切り替えます。軸は既定でロックされており、ロックアイコンをクリックすると解除されます。ロック状態はアートメッシュごとに保存され、次回起動時に復元されます。中空のひし形または軸線をドラッグして移動し、中空の四角をドラッグして回転します。ダブルクリックでリセットします。角度は背景なしの大きな縁取り文字です。ハンドル位置はズームに追従し、クリックする大きさは維持します。ワープデフォーマの対称編集は独立したボタンを使用し、ショートカットは登録しません。

## 기능

| Capability | Effect |
|---|---|
| `cubism.artmesh.mirror` | 頂点の対称編集とキャンバス軸を操作します。 |

## 권한

| Permission | Scope | Effect |
|---|---|---|
| `turboism.cubism.model.write` | `application` | 頂点の対称編集とキャンバス軸を操作します。 |
| `turboism.ui.toolbar.contribute` | `application` | 頂点の対称編集とキャンバス軸を操作します。 |
| `turboism.ui.canvas.hint` | `application` | 頂点の対称編集とキャンバス軸を操作します。 |

## 개인정보 및 데이터

ネットワーク通信・テレメトリー・プラグインデータの永続化はありません。変更はネイティブ操作の Undo/Redo に含まれます。

## 상태 및 제한 사항

プレビュー版。任意の軸角度で反射位置から約 20 画面ピクセル以内を検索し、相互に一意な対応点を使用します。頂点は追加しません。メッシュ構造の編集では専用のミラーツールを使用します。

## 문제 해결

軸が表示されない場合は、プラグインとボタンを有効にし、通常のモデリング画面でアートメッシュを選択してください。対応点が動かない場合は反射位置付近に頂点があるか確認してください。

## 변경 이력

### 0.68.1

- 플러그인 로드 순서와 무관하게 캔버스 상단 버튼 위치를 고정하기 위해 최소 Turboism API를 [0.70.0,)로 올렸습니다.

### 0.1.0

- 초회 릴리스.

## 지원 및 라이선스

[Issues](https://github.com/turboism/Turboism/issues) · [프로젝트 라이선스](../../LICENSE)
