---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.paletteflyout
version: 0.68.15
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: palette, flyout, workflow, floating-window
turboismApi: "[0.70.11,)"
requiresCubism: false
interface: embedded
---

# 사이드바 패널 (Sidebar Panels)

> **공식 Turboism 플러그인** · **상태: 프리뷰**

Cubism 기본 팔레트(프로젝트, 파츠, 디포머, 파라미터, 인스펙터, 도구 상세, 로그 등)와 모든 커스텀 Turboism 탭을 캔버스 오른쪽 세로 툴스트립에서 재사용 가능한 플라이아웃 창으로 펼쳐서 사용할 수 있습니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.68.15` |
| 플러그인 ID | `dev.turboism.plugin.paletteflyout` |
| 카테고리 | `workflow` |
| 태그 | palette, flyout, workflow, floating-window |
| Cubism 필수 | 아니오 |
| 인터페이스 | `embedded` |
| 라이선스 | Project License |

## 주요 기능

- 현재 작업 공간의 기본 팔레트 탭과 커스텀 Turboism 탭을 자동으로 탐지합니다.
- 캔버스 오른쪽 세로 툴스트립에 고정된 순서로 고해상도 네이티브 아이콘 버튼을 배치합니다.
- 공유 플라이아웃 창에 라이브 컴포넌트를 그대로 표시하여 필터 입력창 등 확장 기능과 실시간으로 동기화합니다.
- 닫기, 탭 전환 또는 비활성화 시 원래 도킹 컨테이너로 안전하게 복원합니다.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->
