# PICO 헤드셋 판 (PICO OS 6, Space Pro)

브랜치 `pico`, 플레이버 `pico` (변형 `picoGithub`). 2026-12-14 PICO 에뮬레이터 6.3.0 에서 시작했고
실기에서는 아직 돌려 보지 않았다.

## 무엇인가

앱은 평범한 안드로이드 앱 그대로다. PICO OS 가 액티비티들을 평면 창으로 띄운다. 추가된 것은 창 하나,
**입체 화면**이다. 영상 `Surface` 를 받아 프레임의 왼쪽 절반을 왼눈에, 오른쪽 절반을 오른눈에 보여 준다.
우리 GL 이 늘 하던 대로 SBS 프레임을 만들어 그 서피스에 그린다. 화면을 캡처하지 않는다.

```
3D 소스 (SBS·TB)   GL 이 SBS 로 다시 짠 프레임 ──► 입체 화면
2D 소스            GL 이 모노 한 장 ──► 헤드셋 2D→3D 변환기 ──► 입체 화면
                   변환기를 못 쓰면 ──► GL 의 시어 2D→3D (다른 기기와 같은 방식) ──► 입체 화면
유튜브·스트림       판별을 못 하므로, 제목에 3D 표시가 없으면 2D 로 보고 변환기로 보낸다
```

| 조각 | 위치 |
|---|---|
| 입체 화면 창, 눈별 패널, 변환기 연결, 시험 화면 | `app3d/picostereo/` (Kotlin, PICO Spatial SDK 6.3.4) |
| PICO 용 패널 백엔드 | `app3d/app/src/pico/java/com/nauty/p3d/panel/PicoBackend.java` |
| 공용 코드에서 바꾼 것 | `PanelBackend` 에 기본 메서드 둘(`playsWhilePaused`, `onSourceUndetected`), `PlayerActivity` 의 onPause/onStop |

`picostereo/` 는 Lumelight 3D 의 PICO 판(nautymac/Lumelight-3D `pico-main` 브랜치)과 파일 단위로 같다.
한쪽에서 고치면 다른 쪽에 복사한다.

## 헤드셋에서 쓰는 화면 (2026-12-15)

처음 판은 태블릿 화면을 창에 그대로 띄운 것이었다. 재생하면 정면에는 빈 조작 창이, 영상은 머리 위에
있었다. 지금은 이렇다.

- **그림이 정면이고 혼자다.** 입체 화면 창은 16:9 한 장이고, 뜨면 앱 창은 뒤로 물러나 사라진다
  (`PicoScreen.hideApp`). 뒤에 남겨 두면 앱이 하나 더 떠 있는 것처럼 보인다. 끝나면 도로 나온다.
  그동안 `PlayerActivity` 는 정지(onStop) 상태로 재생한다. 정말 안 보이게 됐는지는
  `PlayerRemote.setWatched` 로 온다. GL 은 창이 없어도 돈다 (`Stereo3DView` 의 windowless).
- **화면 크기**는 기본 78도(1600dp)이고 설정에서 52~105도로 바꾼다. PICO OS 는 창을 멀리 밀어도 보이는
  크기를 그대로 유지하고 거리에도 한계를 둔다. 실측: 열리는 거리 1.685m, 1920dp 가 88도.
- **조작은 그림에 붙어 있다.** 아래에 막대(목록·30초 이동·재생·시간줄·자막·설정), 설정 패널,
  위쪽에 안내 문구. **고르는 것은 그림 위에 겹치지 않는다**: 패널이 열리면 그림이 작아지며 비켜나고
  (`PictureArea`), 그동안 그림을 꼬집으면 패널만 닫힌다. 겹쳐 두면 시선이 어느 쪽인지 갈리지 않는다
  (헤드셋에서 확인). 막대는 8초 뒤 사라지고 그림을 꼬집으면 다시 나온다. 멈춰 두면 남아 있다.
  사진은 꼬집은 채 옆으로 밀어 넘긴다.
- **앱 창에 대화상자·토스트를 띄우면 안 된다** — 그림 뒤라서 보이지 않는다. `PlayerActivity` 의
  `toast()`·`choose()` 와 `PanelBackend.showMessage/showChoices/showQuestion` 을 거친다.
- **첫 화면**은 2026-12-17 부터 PICO 의 창(WindowContainer)이고 SpatialUI 로 그린다. 아래 "첫 화면과 브라우저".
- 창 안에 그린 것은 그림 판(창 앞 2cm) 뒤로 숨는다. 그림 위에 띄우는 것은 `Augment` 로, 앞쪽으로 60dp
  이상 내야 보인다.
- **USB**: PICO OS 는 USB 를 앱에도 색인에도 보이지 않는다(`getExternalVolumeNames` 에는 이름이 있지만
  조회하면 없다). 한 번 허락받으면 `UsbIndex` 가 하위 폴더까지 훑어 영상·사진 목록에 기기 폴더와 함께
  넣는다. 실측: 폴더 46개, 파일 9,470개에 1.1초.
- **3D 사진의 깊이**: 게임 스크린샷은 좌우가 통째로 눈 폭의 3~10% 어긋나 있다. 태블릿에서는 1~2cm지만
  이 화면에서는 10~20cm라 두 눈이 맞출 수 없다. 사진을 열기 전에 재서(`Disparity.behindScreen`) 가장 앞의
  것을 화면에 놓고, 뒤로는 두 눈 사이(63mm)를 넘지 않게 한다. 손으로 맞춘 사진은 건드리지 않는다.

플레이어가 하는 일은 하나도 바뀌지 않았다. `PlayerRemote` 가 있던 버튼과 슬라이더를 대신 눌러 줄 뿐이다.

## 이 브랜치에서 구조가 바뀐 것

- **Leia 전용 소스가 `src/github` 에서 `src/leiaGithub` 로 옮겨졌다** (시험 액티비티 4개, Leia 용
  `Panel.java`, 그 매니페스트). `lumepadGithub`·`redmagicGithub` 변형이 이 폴더와 `src/leiabridge` 를 쓴다.
  pico 변형에는 CNSDK 가 없어 이것들이 컴파일되면 안 되기 때문이다. `YouTube.java` 는 `src/github` 에 남아
  pico 도 같이 쓴다.
- AGP 8.4.0 → 8.13.0, Gradle 8.11.1 → 8.13, `compileSdk` 34 → 36. Spatial SDK 때문이다. `targetSdk` 는 그대로다.
- `picoPlay` 변형은 만들지 않는다.

## 빌드·설치

```
cd app3d
gradlew :app:assemblePicoGithubDebug        # JDK 17
adb install -r app/build/outputs/apk/picoGithub/debug/app-pico-github-debug.apk
```

패키지 `com.nauty.p3d.pico`. 빌드에는 다른 변형과 마찬가지로 `app3d/ffmpeg/src/main/jni/ffmpeg/`
(FFmpeg 정적 라이브러리, 저장소에 없음)가 있어야 한다. Leia 커넥터는 필요 없다.

## 시험 화면 (파일 없이)

```
adb shell am start -n com.nauty.p3d.pico/com.nautymac.picostereo.PicoStereoTestActivity --es mode sbs
adb shell am start -n com.nauty.p3d.pico/com.nautymac.picostereo.PicoStereoTestActivity --es make sbs
```

`mode` 는 `sbs`·`tb`·`mono`·`convert`. `make` 는 `Movies/PicoStereoTest` 에 6초짜리 시험 영상을 만든다
(`sbs` 또는 `mono`). 앱 목록에서 그 영상을 열면 파일→디코더→입체 화면 전체가 확인된다.

## 첫 화면과 브라우저 (2026-12-17)

```
MainActivity (Java, 공용)  무엇을 보일지 정한다: 폴더·파일·USB·이어보기·SMB·DLNA·유튜브
   └ HomeView (인터페이스)  태블릿에는 없고(null), pico 는 HomeBase 가 만든다
        └ :picohome (Kotlin) HomeUi 가 상태, HomeWindow·LibraryPage·OnlinePage 가 그림
             └ WebPlayer     온라인 탭의 WebView, 그 영상의 3D 화면, 막대와 설정
                  └ PageSurface  전체 화면이 된 영상 뷰를 창 대신 Surface 에 그린다
```

- `MainActivity` 는 `HomeBase` 를 잇는다. 태블릿(`src/tablet`)에서는 평범한 `Activity`, pico(`src/pico`)에서는
  `SpatialLaunchActivity` 다. **pico 에서는 `setContentView` 를 부르면 안 된다.** 대화상자·토스트도 쓰지 않고
  `choose`·`ask`·`toast` 를 거친다.
- 창의 크기와 모양은 `src/pico/AndroidManifest.xml` 의 `pico.spatial.windowcontainer.*` 에 있다. `launchMode` 는
  SDK 가 정하므로 병합에서 뺀다.
- **웹 영상은 같은 창에서 3D 화면이 된다** (`PicoStereo.openInside` + `PicoScreenInside`). 파일처럼 따로 연 창에
  그리지 않는 이유: 페이지는 제 창이 숨으면 재생과 그리기를 멈춘다. 유리 바탕은 그동안 끄고
  (`toggleMaterialBackground`), 나올 때 창 크기를 되돌린다.
- 그리기는 창의 그리기 단계 밖에서 한다(`PageSurface` 의 beat). 안에서 하면 창의 나머지가 검게 나왔다.
- Prime Video 의 플레이어는 영상만 전체 화면이 되므로 그쪽 버튼은 보이지 않는다. 자막·음성·속도·화질·다음 화는
  그 버튼을 대신 눌러 준다(`PageScripts`, 요소 이름은 2026-12-17 에 페이지에서 읽음). 마우스가 움직인 뒤 몇 초만
  버튼이 생기므로 먼저 움직임 신호를 준다. 자막은 사이트가 영상 위에 따로 그려서 우리 화면에는 없다 — 글자를 읽어
  `Augment` 로 띄운다.
- WebView 는 그대로 두면 모든 요청에 `X-Requested-With: <패키지 이름>` 을 붙이고, 구글은 그런 곳의 로그인을 막는다
  ("안전하지 않은 브라우저"). `WebPlayer.introduce` 가 AndroidX WebKit 의 공식 설정으로 그것을 빼고 엔진을 사실대로
  Chromium 으로 알린다. 헤드셋(엔진 138)에서 빠진 것을 확인, 에뮬레이터(113)는 그 설정이 없다.
- 탭 막대는 제 창을 가진다. `focusable = false` 가 없으면 키보드 초점이 거기 남아 주소창의 Enter 가 첫 탭을 누른다.
- 헤드셋에서는 singleTask 가 듣지 않는다. 열려 있는데 링크를 공유받으면 `MainActivity.onCreate` 가 열려 있던 쪽에
  넘기고 닫는다.
- 사이트가 이름을 바꾸면 그 기능만 조용히 빠진다. 영상과 3D 는 HTML 의 video 만 쓰므로 그대로다.

에뮬레이터에서 확인 (2026-12-17): 탭 넷, 그림·목록 보기, 폴더와 뒤로, 이어보기, 재생하고 돌아오기, 유튜브 첫 페이지,
웹 영상의 3D 화면(변환기는 에뮬레이터에 없어 평면), 막대·시간줄·설정·좌우 3D, 자막·속도 고르기와 자막 글자(Prime 의 버튼
구조를 흉내 낸 시험 페이지로), 뒤로 키, 공유받은 링크, DLNA 찾기. **확인 못 함:** 진짜 Prime Video 에서의 옵션과 자막,
다음 화, 인트로 건너뛰기(버튼 이름은 추정), 헤드셋의 2D→3D, USB 둘러보기, SMB.

## 2026-12-17: 변환 깊이와 창 바탕

- 설정의 "깊이"에서 헤드셋 변환을 약·중·강으로 바꾼다(`PicoScreen.setDepth`). `runAlgorithmNoOutput` 의
  다섯째 인자 1·2·3 이고 PICO 플레이어의 세 단계와 같다. 프레임마다 넘기므로 재생 중에 바로 바뀐다.
- 화면 창의 바탕은 투명하고 그림 뒤만 검다. 창의 비율도 그림에 맞춘다(DroidDeck 3D 에서 먼저 고친 것).
- 에뮬레이터에서 창과 설정 화면을 확인했다. 변환기는 에뮬레이터에서 돌지 않아 깊이는 헤드셋에서 봐야 한다.

## 헤드셋의 2D→3D 변환기

PICO 는 변환기를 Spatial SDK 가 아니라 자체 영상 플레이어(`com.picoxr.videoplayer`) 안에 넣어 두었고
인터페이스를 공개하지 않았다. `PicoConverter` 가 헤드셋에 설치된 그 플레이어의 코드를 우리 프로세스에
올려 `Mono2StereoManager` 를 이름으로 부른다. PICO 의 것은 아무것도 앱에 넣지 않고 고치지도 않는다.

- **에뮬레이터에서는 PICO 코드가 스스로 거부한다.** `initAlgorithm` 이 `EmulatorDetector` 를 먼저 보고
  네이티브 쪽을 건드리지 않은 채 -1 을 돌려준다. 그래서 에뮬레이터에서는 그 호출 직전까지만 확인된다.
- 우리가 디코딩한 프레임에만 쓸 수 있다. 보호된 영상은 여기까지 오지 않는다.
- 플레이어가 업데이트로 이름을 바꾸면 실패하고, 그때는 시어 2D→3D 로 돌아간다.

## PICO OS 가 하는 일 중 알아야 할 것

- **입체 화면이 열리면 플레이어 액티비티가 일시정지된다.** 한 앱에서 초점을 가진 창의 액티비티만
  재개 상태이고 나머지는 보이는 채로 일시정지된다. 그래서 pico 에서는 onPause 가 아니라 onStop 에서
  재생을 멈춘다 (`PanelBackend.playsWhilePaused`). 이걸 빼면 화면이 검게 나온다 — 실제로 겪었다.
- 입체 화면은 PICO OS 가 정하는 자리(정면, 앱 창 앞)에 열린다 (`Placement.none`).
- 막대·패널(`Augment`)은 `focusable = false` 다. 초점을 가져가면 화면 창으로 오던 키와 화면 키보드가 끊긴다.
- 사진은 좌우 바꿈이 기본으로 켜져 있다 (기존 동작 그대로). 설정의 Swap L/R 로 바꾼다.

### 창은 하나씩만 (2026-12-16)

- **숨은 창이 있으면 PICO OS 는 새 창을 만든다.** `singleTask` 도 지켜지지 않는다. 재생할 때마다, 또는 최소화한
  뒤 아이콘을 누를 때마다 목록 창이 쌓였다. 지금은 `PlayerActivity` 가 끝나기만 하고, `PicoStereo.OwnWindows`
  가 아이콘으로 또 열린 창을 닫고 있던 창을 앞으로 부른다.
- 숨은 창은 `AppTask` 목록에서 사라진다. `ActivityManager.moveTaskToFront(번호)` 로만 부를 수 있다
  (`REORDER_TASKS` 권한). 앱의 창이 하나라도 보이는 동안에만 된다. 시스템의 X 로 화면을 닫으면 목록은 숨은 채로
  남고, 아이콘을 누르면 그 목록이 돌아온다.
- **창의 위치는 앱이 읽을 수도 정할 수도 없다.** 그래서 화면 창을 닫지 않고 숨겼다가 다음 그림 때 다시 쓴다
  (`folded`). 앱을 완전히 끄면 위치는 잊고 크기만 남는다. SDK 의 `minimizeWindowContainer` 는 Stage 가 열려
  있을 때만 된다.
- 기본 위치로 되돌리기는 창을 닫고 0.9초 뒤 새로 여는 것이다 (`PicoStereo.newPlace`). 바로 열면 옛 창이 온다.

## 확인한 것과 못 한 것

에뮬레이터에서 확인: 빌드, 실행, 파일 권한, SBS 사진, 2D 사진(변환기 시도 → 시어로 대체), SBS 영상
파일 재생과 자동 판별, 앱 창으로 초점이 옮겨가도 화면이 유지되는 것, 설정 패널.

2026-12-15 새 화면으로 다시 확인(컨트롤러 입력): 목록 두 가지 보기, 폴더·뒤로·이어보기, 재생·일시정지·
탐색·형식 바꾸기·자막 목록, 사진 넘기기, 목록으로 돌아가기.
**에뮬레이터 6.3.0 은 H.264 시험 영상(`pico-test_sbs.mp4`)을 여는 순간 프로세스째 죽는다** (0xc0000005, GPU 를
바꿔도 같고 이전 판 앱에서도 같다). MPEG-4 파일로 시험했다. 헤드셋에서 H.264 를 꼭 확인할 것.

확인 못 함: 변환기가 실제로 쌍을 만드는 것(헤드셋 필요), 유튜브 링크(에뮬레이터에서 yt-dlp 미시험),
SMB·DLNA·USB, 자막, 화면 창을 재생 중에 닫았을 때.

## 웹 엔진 둘 (2026-12-17)

구글은 WebView 에서 하는 로그인을 막는다. 그래서 YouTube(와 그 로그인)는 Firefox 엔진인
**GeckoView** 로 열고, 나머지(Prime Video 포함)는 전처럼 WebView 로 연다. `WebEngine.kt` 가 둘의 공통 모양,
`GeckoEngine.kt` 가 Gecko 쪽이다. 어느 주소가 어디로 가는지는 `WebPlayer.wantsGecko`.

- 2026-12-18 부터 두 엔진이 든 이 판이 정식 DepthFlix(`com.nauty.p3d.pico`)다. `-Ptrial` 을 붙이면 쓰던 앱 옆에 따로 깔리는 "DepthFlix Test"(`com.nauty.p3d.pico.trial`, 2026-12-22 이름 바꿈)이 된다. APK 는 약 170MB (libxul).
- GeckoView 는 `@aar` 로 엔진만 받는다. 딸려 오는 Kotlin 2.4 / media3 1.11 은 Spatial SDK, 재생기와 맞지 않는다.
- 3D 화면: 전체 화면이 되면 세션을 GeckoView 에서 떼어 화면의 Surface 에 바로 그리게 한다 (`acquireDisplay`). 떼는 동안
  `setKeepActive(true)` 를 걸지 않으면 페이지가 "안 보임"이 되어 전체 화면을 푼다.
- YouTube 는 창이 좁아지면 플레이어를 옮기고, 옮겨진 영상은 전체 화면에서 빠진다. 그래서 YouTube 자신의 전체 화면 버튼을 누른다.
- 키보드: PICO OS 는 `onCheckIsTextEditor()` 가 참인 뷰에만, 키보드를 청한 **뒤**의 첫 연결에서 키보드를 띄운다. GeckoView 는 둘 다 안 해서 `PageView`/`Keyboard` 가 한다.
- 넷플릭스는 뺐다 (2026-12-17 헤드셋 시험). Gecko 의 PC 화면에서는 재생 직전 E100(-1044), 모바일 화면에서는 앱을 열라고만 한다. Widevine L1 은 켜지므로 넷플릭스 쪽 거절로 보인다.
- Prime Video 는 `https://www.primevideo.com/` 로 연다. PICO 브라우저 즐겨찾기의 `?tr=kr` 은 접속한 나라에 맞춰 사이트가 스스로 붙이는 값이라, 다른 나라를 넣어도 되돌아온다. 아마존 쇼핑몰 주소(amazon.co.jp 등)는 쓰지 않는다 (사용자 지시 2026-12-18). 로그인 전에는 "USD 로 가입" 화면이 나온다: 가입이 아니라 Sign in 이다.
- PC/모바일 화면 선택은 저장하지 않는다. 앱을 새로 열면 PC 화면이다.
- 페이지 안의 스크립트는 내장 확장(`assets/gecko/bridge`)이 실행한다. 로그인 페이지에는 들어가지 않는다.
- 에뮬레이터: arm64 번역기가 libxul 의 캐시 명령(`dc civac`, `ic ivau`)과 JIT 를 못 돌린다. `tools/emupatch.py` 로 그 명령을 뺀 시험용 APK 를 만들고,
  `tools/gecko-emulator.yaml` 을 `/data/local/tmp/<패키지>-geckoview-config.yaml` 로 넣은 뒤 `am set-debug-app --persistent <패키지>`. 헤드셋에는 필요 없다.
  에뮬레이터에는 Widevine 도, 2D→3D 변환기도 없다. 영상이 초록 격자로 깨질 때가 있는데 헤드셋에서 확인할 것.

## 재생 화면을 창 하나로 (2026-12-19, 에뮬레이터만)

- 전에는 파일·USB 영상과 사진을 볼 때 창이 셋이었다: 첫 화면, 재생 화면(`PlayerActivity`, 평범한 창, 뒤로 숨김),
  입체 그림 창. PICO OS 는 작업 목록을 연 뒤 숨긴 창을 마지막 그림 그대로 다시 내놓는다 (DroidDeck 3D 에서 확인).
  이제 재생 화면이 PICO 의 창(`WindowContainer`) 안에 뜨고 그림도 그 안에 나온다: `:picostereo` 의 `PicoHost`
  (DroidDeck 3D, Lumelight 와 같은 것). 웹 영상은 전부터 첫 화면 창 안이었다(`openInside`).
- `PlayerBase`(pico 는 `ComponentActivity`, 다른 판은 `Activity` 그대로): `onCreate` 맨 앞 `passOnToOwnWindow`
  (SDK 창으로 다시 열고 이 인스턴스는 끝), 뷰를 붙이기 **전에** `showInOwnWindow(root)` — 패널이 그림을 열 때
  이 창이 이미 있어야 그림이 따로 창을 만들지 않는다.
- 재생 창이 떠 있을 때 다른 영상을 고르면 SDK 에 창을 다시 청하지 않고 그 화면에 새 인텐트를 주고 `recreate()`.
  다시 청하면 PICO OS 가 화면을 바꿔 끼운 뒤 창을 닫아 버렸다. 다시 만들어지는 동안 그림 창이 닫혀도
  `PicoBackend.onScreenClosed` 는 화면을 끝내지 않는다(`isChangingConfigurations`).
- 다른 앱이 읽기 권한을 붙여 넘긴 파일(`FLAG_GRANT_READ_URI_PERMISSION`)은 넘기지 않고 예전 방식으로 연다:
  권한이 처음 인스턴스에 붙어 있다.
- 보는 동안 창은 재생 화면 하나다 (사용자 결정 2026-12-19, "한 창으로"): 재생 화면이 창에 걸리면 목록 창을 닫고,
  재생 화면이 정말 끝나면(뒤로·"목록"·창 닫기·못 여는 파일) `PlayerBase.onDestroy` 가 목록 창을 다시 연다.
  목록은 보던 폴더에서 열린다(`restorePlace`). 다른 영상으로 바뀌며 다시 만들어지는 것은 끝나는 것이 아니다.
  다시 연 목록 창은 PICO OS 가 기본 자리에 둔다 — 옮겨 둔 자리는 기억되지 않는다 (Lumelight 도 같다).
- 재생 화면 테마는 비치는 것(`PicoPlayerTheme`). 불투명하면 그림이 설정 패널에 밀려 작아질 때 그림 밖이 검다.
- 에뮬레이터 확인: 3D·2D 영상, 3D 사진, 재생 중 설정(그림 옆, 뒤 비침), 화면 크기 조절, 재생 중 다른 영상 고르기,
  "목록"·뒤로 키로 돌아가기 — 보는 동안 창은 재생 화면 하나, 돌아오면 목록 창이 그 폴더에서 열린다. 확인 못 한 것: 헤드셋, USB 의 파일, 다른 앱에서 넘긴 파일,
  작업 목록 뒤 검은 창이 정말 없어지는지, 헤드셋 2D→3D 변환기(에뮬레이터에 없음).

## 재생 화면의 "찾아보기" (2026-12-20, 에뮬레이터만)

- 재생 화면 막대의 "목록" 왼쪽에 "찾아보기"(폴더 아이콘): 그림이 설정을 열 때처럼 비켜나고 그 옆 패널에서
  목록 창과 같은 네 탭(영상·사진·온라인·저장소, 같은 아이콘)으로 고른다 (`PicoBrowser`). 고른 사진은 같은 화면에서
  넘기고, 영상은 이 창에서 화면만 새로 만든다(`PlayerBase.playInPlace`). 온라인과 공유 폴더·미디어 서버는 목록
  창의 것이라 그리로 간다(`MainActivity.EXTRA_HOME_TAB`, `EXTRA_HOME_PAGE`).
- "목록"은 전처럼 재생을 끝내고 큰 목록 창으로. 사용자 결정 (2026-12-20): 미리보기 그림, 영상을 골라도 패널 유지,
  이어보기 표시, 온라인 재생은 "목록"(큰 목록 창)으로 해결한다 — 패널에 넣지 않는다.
- 패널은 그림과 같은 높이로 고정(내용에 따라 늘었다 줄었다 하면 정신 사납다는 사용자 지적), 폴더 줄은 이름과 개수를
  한 줄에(`PicoRow.item`), 긴 목록은 60줄씩.
- 이 `:picostereo` 변경(패널 높이, `PicoRow.tabs`·`item`, `PicoHost.current`·`asHosted`)은 Lumelight 사본에도 같게 넣었다.

## 온라인: 아무 사이트의 영상을 3D로, 즐겨찾기 (2026-12-21, 에뮬레이터만)

- "링크 열기"(YouTube·Prime Video 아래): 인스타그램 같은 사이트 주소는 앱 안 브라우저(WebView)에서 열린다. 거기서
  "3D로 보기"를 누르면 페이지의 영상(`<video>`)만 입체 화면으로 가고 헤드셋 2D→3D 변환을 탄다. 글자와 페이지는 그대로.
  영상 파일·스트림 주소(확장자, m3u8·mpd, http 가 아닌 방식)는 전처럼 플레이어로, 유튜브 링크는 전처럼 화질을 골라
  재생한다 (`MainActivity.isMediaLink`).
- 브라우저 막대의 별: 지금 페이지를 즐겨찾기에 넣고 뺀다. 온라인 쪽 맨 아래 "즐겨찾기"에 새것부터 나오고, 누르면 열리고
  ×로 뺀다 (`WebFavorites`, 브라우저 설정 `web` 의 `favorites`).
- 에뮬레이터에서 instagram.com 열기(WebView), 별로 넣기·빼기, 목록에서 열기를 확인. 인스타그램 영상의 3D 변환은
  헤드셋에서만 볼 수 있다(에뮬레이터에 변환기가 없음).

## 브라우저의 자동 3D (2026-12-21)

- 막대의 순서는 **강도 약/중/강 · 자동 3D · 전체 화면 3D**다. 자동 3D는 기본으로 꺼져 있다.
  설정은 `web`의 `page_3d`에 저장한다. 강도는 두 모드가 공유하며 `depth`에 저장한다.
- 자동 3D를 켜고 페이지에서 손을 떼면 2.5초 뒤부터 재생 중인 영상 중 보이는 면적이 가장 큰 것을 찾는다.
  없으면 화면에 보이는 사진 중 가장 큰 것을 고른다. 작은 아이콘, 화면 끝에 조금만 보이는 조각,
  미디어 키가 연결된 영상은 제외한다. 터치나 스크롤 때는 원래 페이지로 돌아간다.
- Gecko의 내장 확장은 YouTube, Instagram, localhost에서 동작한다. Instagram의 계정·인증 경로는 제외한다.
  첫 주소를 열기 전에 확장 연결을 준비한다. WebView도 같은 `assets/gecko/bridge/media.js`를 사용한다.
- `PageMedia`는 실제로 보이는 사각형만 내장 브라우저 뷰에서 PICO 변환기 입력 서피스로 그린다.
  창과 페이지 크기는 유지한다. 사각형 밖의 글자와 앱 막대는 평면으로 남는다. 사이트에서 미디어 위에 겹친
  자막이나 아이콘은 사각형에 포함될 수 있다. 사용자가 전체 화면 3D를 누를 때는 기존 전체 화면 경로를 사용한다.
- 선택 규칙은 `node tools/test-page-media.mjs`로 확인한다. PICO 에뮬레이터에서는 WebView와 VP9 WebM으로
  위치와 전환만 확인할 수 있다. 실제 변환은 헤드셋에서 `Auto 3D first frame`, `converter delivered its first pair`,
  강도별 `converter accepted frame` 로그와 두 눈의 영상을 확인한다.

## DepthFlix Test: Kodi 로 4K 보기 (2026-12-22)

`-Ptrial` 판(`com.nauty.p3d.pico.trial`, "DepthFlix Test")에만 있다. 정식 DepthFlix 는 그대로다.

- 왜: 같은 헤드셋에서 디즈니+·일본 프라임 비디오의 PICO 용 TV 앱은 최대 1440p·720p 였고, Kodi(Android ARM64 21.3)와 애드온(SlyGuy Disney+ `slyguy.disney.plus`, Sandmann79 Amazon VOD `plugin.video.amazon-test`)은 본편을 3840×2160 으로 재생했다(2026-12-22 실측).
- 무엇: 온라인 탭 맨 위 "Kodi로 4K 보기" — 디즈니+·프라임 비디오 버튼과 "Kodi 보고 3840×2160 (4K) · HEVC" 같은 상태 한 줄.
  버튼은 Kodi 를 켜고 Kodi 의 JSON-RPC(`127.0.0.1:9090`, Kodi 기본값 "이 시스템의 앱에서 원격 제어 허용")로 `GUI.ActivateWindow(videos, plugin://<애드온>/)` 를 보낸다. Kodi 를 켜기만 하면 마지막 화면이 나오므로, `Container.FolderPath` 가 그 애드온일 때만 "열었습니다"라고 한다.
  상태는 3초마다 `Player.GetActivePlayers` 와 `Player.Process(videowidth/height)`(없으면 `currentvideostream`)를 읽는다. Kodi 가 보고한 값일 뿐 렌즈에 보이는 화질은 아니다.
- 하지 않는 것: 로그인·재생은 Kodi 애드온이 한다. 웹 서버·다른 기기 제어는 켜지 않는다. 넷플릭스·TV 앱 버튼은 넣지 않았다(TV 앱은 4K 가 안 나왔고 넷플릭스는 DepthFlix 에서 뺐다).
- 3D: Kodi 의 보호 영상을 우리 변환기에 넣을 길은 확인되지 않았다. PICO 의 "앱 창 실시간 3D 변환(베타)" 이 Kodi 창에서 켜지는지는 미확인. 크게 보기는 PICO 창 메뉴의 Cinematic View.
