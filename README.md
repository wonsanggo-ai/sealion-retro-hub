# BYD Sealion 7 Retro Hub (`com.sealion.retrohub`)

BYD 씨라이언 7 차량의 15.6인치 디스플레이(및 Android AI 박스)에 최적화된 올인원 레트로 게임 에뮬레이터 런처입니다.

## 주요 특징
- **Kotlin + Jetpack Compose (Material 3, Dark Theme 전용)** — XML 레이아웃 미사용, 차량 야간 주행 시인성 최적화
- **No GMS / `arm64-v8a` 전용** — `minSdk = 29`, `targetSdk = 33`, Google Play Services / Firebase 의존성 없음
- **반응형 UI** — 가로(좌측 사이드 레일) / 세로(상단 탭 바) 회전 시 상태 유지 및 대형 카드 `LazyVerticalGrid`
- **터치 & 게임패드 동시 지원** — D-Pad 포커스 이동 + 시안 테두리 하이라이트, `BUTTON_A` 실행, `BUTTON_B` 뒤로가기
- **올인원 자동 설정 & OTA 업데이트**:
  - 저장소 권한 승인 시 `/storage/emulated/0/Roms/{ARCADE,FC,SFC,GBA,PS1}/media` 자동 생성
  - RetroArch 64비트(`com.retroarch.aarch64`) 미설치 시 앱 내에서 공식 64비트 APK 원클릭 다운로드 및 설치
  - GitHub Releases 기반 자동 업데이트 확인 및 앱 내 APK 다운로드/설치 (무선 OTA)

## 지원 기종 및 롬 폴더 구조
| 폴더 (`/storage/emulated/0/Roms/`) | 지원 확장자 | RetroArch 코어 |
| :--- | :--- | :--- |
| `ARCADE` | `.zip` | `fbneo_libretro_android.so` |
| `FC` | `.nes`, `.zip` | `nestopia_libretro_android.so` |
| `SFC` | `.sfc`, `.smc`, `.zip` | `snes9x_libretro_android.so` |
| `GBA` | `.gba`, `.zip` | `mgba_libretro_android.so` |
| `PS1` | `.chd`, `.cue`, `.pbp` | `pcsx_rearmed_libretro_android.so` |

- 표지 이미지는 각 기종 폴더의 `media/` 하위 폴더에 롬 파일명과 동일한 이름(`.png`, `.jpg`)으로 넣으면 자동 표시됩니다.

## OTA 자동 업데이트 배포 방법
1. `app/build.gradle.kts`에서 `versionName` (예: `1.0.1`)과 `versionCode`를 올립니다.
2. Git 태그(`git tag v1.0.1 && git push origin v1.0.1`)를 푸시하면 GitHub Actions가 자동으로 APK를 빌드해 **GitHub Release**에 등록합니다.
3. 차량에 설치된 앱을 열면 자동으로 새 버전을 감지해 상단 배너에서 원클릭으로 업데이트할 수 있습니다.
