---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.physics-gif-recorder
version: 0.1.3
kind: feature
status: preview
delivery: store-candidate
category: modeling
tags: physics, simulation, recording
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# 물리 GIF 레코더

> **공식 Turboism 플러그인** · **상태: 프리뷰**

포커스된 물리 시뮬레이터 미리보기 화면을 녹화하고 크기 조절, 프레임 레이트 설정, 선택적 Gifsicle 용량 최적화 기능을 갖춘 GIF 또는 APNG 애니메이션으로 내보냅니다.

| 항목 | 값 |
|---|---|
| 버전 | `0.1.3` |
| 플러그인 ID | `dev.turboism.plugin.physics-gif-recorder` |
| 카테고리 | `modeling` |
| 태그 | physics, simulation, recording |
| Cubism 필요 | 예 |
| 인터페이스 | `swing` |
| 라이선스 | Project License |

## 주요 기능

- **미리보기 제어 바:** 이벤트 기반 `PreviewFrameService.subscribeFocusChanges`를 사용하여 포커스된 물리 설정 미리보기 상단에 **녹화 / 일시정지 / 재개**, **중지**, **폐기**, **FPS** 선택기(1–50, 기본 30) 및 상태 표시기를 배치합니다.
- **사용자 지정 단축키:** 포커스된 물리 미리보기에 한정된 기본 단축키(**F7** 녹화/일시정지/재개, **Shift+F7** 일시정지, **F8** 중지/내보내기, **F9** 폐기)를 등록합니다.
- **깨끗한 프레임버퍼 캡처:** UI 오버레이나 제어 바 없이 모델 프레임버퍼를 직접 캡처하며, 일시정지된 시간은 내보낸 프레임에서 제외합니다.
- **GIF 및 APNG 내보내기:** 형식 선택(GIF 또는 APNG), 백분율 배율, 픽셀 너비/높이 입력, 가로세로 비율 잠금을 지원하는 내보내기 설정 대화상자를 제공합니다.
- **선택적 Gifsicle 용량 최적화:** 로컬 `gifsicle` 바이너리를 사용하여 **목표 크기로 최적화**(기본 20 MB, 1 MB = 1,000,000바이트)를 지원하며 프레임 타이밍을 유지한 채 필요 시 팔레트나 크기를 줄입니다.
- **안전한 정리 및 재시도:** 내보내기 실패 시 캡처된 프레임을 유지하여 재시도할 수 있으며 마지막 내보내기 폴더를 기억하고, 폐기·미리보기 닫기·플러그인 비활성화 시 임시 파일을 삭제합니다.

## 요구 사항 및 호환성

- **SDK API 범위:** `[0.70.19,)`.
- **Cubism:** Cubism이 필요합니다. 지원되는 검토 완료 버전은 아래 호환성 블록을 참조하세요. `PreviewFrameService`와 선언된 미리보기 캡처 기능이 필요합니다.
- **인터페이스 모드:** `swing`.
- **외부 도구(GIF 최적화용 선택 사항):** 로컬 `PATH`에 **Gifsicle**을 설치하거나 내보내기 대화상자에서 경로를 지정하거나 `-Dturboism.gifsicle.path=<path>`를 전달하세요. 실행 파일은 자동으로 다운로드되지 않습니다.
- **플러그인 의존성:** 선언된 의존성 없음.

<!-- compatibility:begin -->
**Cubism Editor 버전 지원(자동 생성):** 검토된 모든 버전(5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05, 정확한 버전 21개).
전체 기능(검토된 버전): 5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05.
전체 매트릭스: [compatibility matrix](../../compatibility/cubism/plugins_ko.md)
<!-- compatibility:end -->

## 설치 및 활성화

1. Turboism 공식 릴리스 패키지, **플러그인 마켓(Plugin Market)**, 또는 **플러그인 관리**를 통해 이 플러그인을 설치합니다.
2. **플러그인 관리**에서 **Physics GIF Recorder**를 활성화합니다.
3. **모델링 → 물리/장면 블렌드 설정 열기**를 열고 미리보기 영역에 포커스를 맞춥니다.

## 사용 방법

1. 물리 미리보기 상단의 제어 바에서 원하는 **FPS**(1–50, 기본 30)를 설정합니다.
2. **녹화**(또는 **F7**)를 눌러 캡처를 시작하고 **일시정지**(**F7** 또는 **Shift+F7**)와 **재개**(**F7**)로 제어합니다. 녹화 중에는 미리보기 창을 닫거나 크기를 변경하지 마세요.
3. **중지**(**F8**)를 눌러 내보내기 설정 대화상자를 열거나 **폐기**(**F9**)를 눌러 녹화를 삭제합니다.
4. GIF 또는 APNG를 선택하고 크기/배율과 필요 시 **목표 크기로 최적화**를 설정한 뒤 저장 위치를 선택합니다.

## 선언된 기능

| 기능 | 선언 사유 |
|---|---|
| `cubism.preview.capture` | 포커스된 미리보기 표면에서 프레임을 읽고 녹화 제어 바를 배치합니다. |

## 권한

| 권한 | 범위 | 요청 사유 |
|---|---|---|
| `turboism.action.register` | `application` | 사용자 지정 단축키가 있는 GIF 녹화, 일시정지, 중지, 폐기 액션을 등록합니다. |
| `turboism.file.read` | `application` | 기억된 GIF 내보내기 디렉터리와 내보낸 파일 크기를 확인합니다. |
| `turboism.file.write` | `application` | 녹화 데이터, 임시 인코더 출력, 내보낸 GIF 또는 APNG 파일을 기록합니다. |
| `turboism.ui.viewport.read` | `application` | 포커스된 미리보기 표면에서 프레임을 읽어 제어 바를 연동하고 화면을 캡처합니다. |
| `turboism.process.run` | `application` | 사용자가 지정한 Gifsicle 실행 파일을 실행하여 GIF를 목표 크기로 최적화합니다. |

## 개인정보 및 데이터

### 네트워크

네트워크 연결을 수행하지 않습니다.

### 로컬 데이터

녹화 중 임시 캡처 버퍼를 기록하고 선택한 경로에 GIF 또는 APNG 파일을 저장하며, 마지막으로 성공한 내보내기 디렉터리를 로컬 사용자 환경설정에 기억합니다. `.cmo3` 프로젝트 파일은 수정하지 않습니다.

### 텔레메트리

텔레메트리를 전송하지 않습니다. 플러그인 생명주기 및 오류 기록은 플러그인 ID와 함께 Turboism 세션 로그와 Cubism 호스트 로그에 남을 수 있습니다.

## 상태 및 제한 사항

- **상태:** 프리뷰.
- `PreviewFrameService`가 제공하는 포커스된 미리보기 표면이 필요합니다.
- 녹화 중 미리보기 크기를 변경하거나 닫으면 캡처가 중지되고 임시 버퍼가 정리됩니다.
- GIF 목표 크기 최적화에는 로컬에 설치된 `gifsicle` 바이너리가 필요합니다.

## 문제 해결

| 증상 | 확인 사항 |
|---|---|
| 제어 바가 나타나지 않음 | 물리 설정 미리보기에 포커스가 있는지, 플러그인이 활성화되어 있는지 확인하세요. 세션 로그에서 `PreviewFrameService` 가용성을 확인하세요. |
| 단축키가 작동하지 않음 | 물리 설정 미리보기 창 안에 포커스가 있는지 확인하고 단축키 설정에서 충돌하는 바인딩이 없는지 확인하세요. |
| GIF 최적화가 실패함 | `gifsicle`이 `PATH`에 있는지 확인하거나 내보내기 대화상자에서 경로를 지정하거나 `-Dturboism.gifsicle.path=<path>`를 전달하세요. |
| 디스크 또는 권한 오류로 내보내기 실패 | 쓰기 가능한 출력 디렉터리를 선택하세요. 폐기하거나 미리보기를 닫기 전까지 캡처된 프레임이 유지됩니다. |

## 변경 이력

### 0.1.3

- `ApngEncoder`에서 프레임별 작업 버퍼를 재사용하고, 인덱스 컬러 및 패킹된 int 프레임용 직접 래스터 읽기 고속 경로와 압축 프레임 버퍼 복사 없이 `fdAT` 청크를 기록하는 최적화를 추가했습니다.

### 0.1.2

- 설치 및 활성화 절에 번들 설치 프로그램과 함께 플러그인 마켓 배포를 명시했습니다.

### 0.1.1

- 현지화된 README를 수정하고 Cubism 호환성 문서를 자동 생성 호환성 매트릭스와 일치시켰습니다.

### 0.1.0

- `physics-editor`에서 분리된 최초 독립 릴리스. 이벤트 기반 `PreviewFrameService.subscribeFocusChanges`를 사용하며 GIF/APNG 내보내기 및 선택적 Gifsicle 최적화를 지원합니다.

## 지원 및 라이선스

- **프로젝트 웹사이트:** [https://turboism.dev](https://turboism.dev)
- **게시자:** Turboism Contributors
- **라이선스:** Project License
- **플러그인 ID:** `dev.turboism.plugin.physics-gif-recorder`
