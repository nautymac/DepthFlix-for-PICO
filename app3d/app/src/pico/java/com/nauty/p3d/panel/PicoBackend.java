package com.nauty.p3d.panel;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.widget.Toast;

import com.nauty.p3d.R;
import com.nauty.p3d.SourceFormat;
import com.nauty.p3d.gl.Hdr;
import com.nauty.p3d.gl.Stereo3DView;
import com.nautymac.picostereo.PicoButton;
import com.nautymac.picostereo.PicoIcons;
import com.nautymac.picostereo.PicoRow;
import com.nautymac.picostereo.PicoScreen;
import com.nautymac.picostereo.PicoStereo;
import com.nautymac.picostereo.PicoWear;

import java.util.ArrayList;
import java.util.List;

/**
 * PICO 헤드셋의 "마지막 한 단계".
 *
 * 헤드셋은 패널이 아니라 눈마다 화면이 따로 있어서 위빙이 없다. 우리 GL 이 늘 하던 대로
 * 좌우(SBS) 프레임을 만들고, 그것을 헤드셋의 입체 화면 창(:picostereo 모듈)이 내준
 * 서피스에 그린다. 그 창이 왼쪽 절반을 왼눈에, 오른쪽 절반을 오른눈에 보여 준다.
 * 화면을 캡처하는 것이 아니라 우리가 디코딩한 프레임을 직접 그리는 것이다.
 *
 * <pre>
 * 3D 소스 (SBS·TB)  GL 이 SBS 로 다시 짠 프레임 → 입체 화면 (좌우 분리)
 * 2D 소스           GL 이 모노 한 장만 그림 → 헤드셋 자체의 2D→3D 변환기 → 입체 화면
 *                   변환기를 못 쓰면(에뮬레이터 등) 다른 기기에서 하던 대로 우리 GL 의
 *                   시어(shear) 2D→3D 로 SBS 를 만들어 보낸다.
 * 2D 출력을 고르면   변환기를 거치지 않는다 (GL 이 두 눈에 같은 그림을 그린다).
 * </pre>
 *
 * 유튜브·스트림처럼 판별을 못 하는 소스는 제목에 3D 표시가 없으면 2D 로 보고 변환기로 보낸다
 * ({@link #onSourceUndetected}).
 *
 * 조작도 그 화면에 있다: 그림 아래의 막대(재생·탐색·목록·설정), 그림이 비켜 준 자리의 설정
 * 패널, 그림 위의 안내 문구. 이 앱의 창은 그림이 나오는 동안 치워 둔다
 * ({@link PicoScreen#hideApp}) — 뒤에 남겨 두면 앱이 하나 더 떠 있는 것처럼 보인다. 그래서
 * 대화상자와 토스트도 모두 여기로 온다({@link #showChoices}, {@link #showMessage}).
 * 막대는 재생 중에 저절로 사라지고 그림을 꼬집으면 다시 나온다.
 *
 * Leia 백엔드와 같은 자리를 차지한다: Stereo3DView 는 GL 스레드를 얻으려고 1x1 로 깔린다 —
 * PlayerActivity 가 그렇게 한다.
 */
public final class PicoBackend implements PanelBackend, PicoScreen.Listener {

    private static final String TAG = "PicoBackend";

    /** 눈 하나의 그림 크기. SBS 프레임은 가로가 그 두 배다. */
    private static final int EYE_W = 1920;
    private static final int EYE_H = 1080;
    private static final float EYE_ASPECT = (float) EYE_W / EYE_H;

    /** 화면이 뜨지 않아도 재생은 시작한다 (소리라도 나오게). */
    private static final long READY_TIMEOUT_MS = 4000;

    private final Handler main = new Handler(Looper.getMainLooper());

    private Activity     activity;
    private Stereo3DView gl;
    private PicoScreen   screen;

    private boolean known;              // 소스 종류가 정해졌는지
    private boolean wantMono;           // 소스가 2D 인지
    private boolean wantThreeD = true;  // 플레이어의 출력 설정(3D/2D)
    private boolean monoLayout;         // 지금 화면이 모노 한 장을 받아 변환기로 보내는 구성인지
    private boolean converterBroken;    // 변환기가 한 번 실패했다 — 이 재생에서는 다시 청하지 않는다

    /** 2D 를 헤드셋 변환기 대신 우리 GL 의 시어로 만든다. 깊이를 조절할 수 있는 쪽이다. */
    private boolean appConverts;
    private static final String PREFS = "p3d";
    private static final String KEY_APP_CONVERTS = "pico_app_converts";

    /** 헤드셋 변환기의 깊이 (약·중·강). PICO 플레이어의 세 단계와 같은 값이다. */
    private int converterDepth = PicoScreen.DEPTH_MODERATE;
    private static final String KEY_CONVERTER_DEPTH = "pico_converter_depth";

    /** HDR 영상을 낮추지 않고 보인다. */
    private boolean wantHdr = true;
    private static final String KEY_HDR = "pico_hdr";

    private boolean  hasSurface;
    private Runnable pendingReady;

    public PicoBackend() {}

    /** 지금 그림을 띄우고 있는 것. 헤드셋의 비서가 시키는 일이 이리로 온다 (PicoActions). */
    private static PicoBackend active;

    public static PlayerRemote activeRemote() {
        return active == null || active.screen == null ? null : active.remote;
    }

    public static PicoScreen activeScreen() { return active == null ? null : active.screen; }

    @Override
    public View outputView(Activity a) {
        // 그림과 조작은 입체 화면 창에 있고, 그것이 뜨면 이 창은 사라진다.
        View box = new View(a);
        box.setBackgroundColor(Color.BLACK);
        return box;
    }

    @Override
    public void attach(Activity a, Stereo3DView gl) {
        this.activity = a;
        this.gl = gl;
        // 소스 판별이 끝나기 전에는 3D 로 가정한다 — 변환기를 미리 올렸다가 뒤집으면
        // 서피스를 두 번 갈아야 한다. 2D 로 판별되면 setMonoSource 가 그때 바꾼다.
        monoLayout = false;
        appConverts = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
                .getBoolean(KEY_APP_CONVERTS, false);
        converterDepth = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
                .getInt(KEY_CONVERTER_DEPTH, PicoScreen.DEPTH_MODERATE);
        wantHdr = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).getBoolean(KEY_HDR, true);
        screen = PicoStereo.open(a, config(false), this);
        if (screen != null) screen.setDepth(converterDepth);
        // 창이 멈췄다는 것만으로는 벗었는지 알 수 없다(다른 앱을 열어도 온다). 다시 써도
        // 저절로 이어지지는 않는다 — 멈춘 자리에서 막대가 기다린다.
        wear = new PicoWear(a, () -> { if (remote != null) remote.pause(); });
        wear.start();
    }

    /** 헤드셋을 벗으면 멈춘다. */
    private PicoWear wear;

    /** 2D 소스를 3D 로 보려 하고, 변환기가 아직 멀쩡할 때만 헤드셋 변환기를 쓴다. */
    private boolean wantsConverter() {
        return known && wantMono && wantThreeD && !converterBroken && !appConverts;
    }

    private PicoScreen.Config config(boolean converter) {
        if (converter) {
            // 모노 한 장을 변환기에 넘긴다. 시차는 헤드셋이 만든다.
            return new PicoScreen.Config(EYE_W, EYE_H, EYE_ASPECT,
                    PicoScreen.LAYOUT_MONO, true, true, 30f);
        }
        // 두 눈이 나란히 담긴 전체 프레임. TB 소스도, 2D 의 시어 변환도, 2D 출력(두 눈에 같은
        // 그림)도 전부 우리 GL 이 이 모양으로 짠다.
        return new PicoScreen.Config(EYE_W * 2, EYE_H, EYE_ASPECT,
                PicoScreen.LAYOUT_SBS, false, true, 60f);
    }

    /**
     * HDR 영상을 HDR 로 내보낼 수 있는가. 우리 GL 이 바로 그리는 입체 화면에는 된다. 헤드셋
     * 변환기를 거칠 때는 아직 SDR 로 낮춰 보낸다: 변환기에 PQ·HLG 를 다루는 코드는 있지만
     * 두 눈 그림에도 HDR 이 남는지 헤드셋에서 확인하지 못했다. 확인할 때는
     * {@code setprop log.tag.DepthFlixHdr DEBUG} — 그러면 소스의 신호 그대로 넘긴다.
     */
    private boolean canShowHdr() {
        return !monoLayout || Log.isLoggable("DepthFlixHdr", Log.DEBUG);
    }

    private void applyHdr() {
        if (gl == null || screen == null) return;
        boolean on = wantHdr && canShowHdr();
        gl.setHdrOutput(!on ? Hdr.OUT_SDR : monoLayout ? Hdr.OUT_SIGNAL : Hdr.OUT_LINEAR);
        screen.setHdr(on && gl.getHdrMode() != Hdr.NONE);
    }

    private void reconfigure() {
        if (screen == null) return;
        boolean converter = wantsConverter();
        if (converter == monoLayout) return;
        monoLayout = converter;
        Log.i(TAG, "화면 구성 변경: " + (converter ? "2D → 헤드셋 변환" : "SBS (GL 이 직접)"));
        screen.reconfigure(config(converter));
    }

    @Override
    public void whenReady(Runnable r) {
        if (hasSurface) { r.run(); return; }
        pendingReady = r;
        main.postDelayed(fireReady, READY_TIMEOUT_MS);
    }

    private final Runnable fireReady = new Runnable() {
        @Override public void run() {
            Runnable r = pendingReady;
            pendingReady = null;
            if (r != null) r.run();
        }
    };

    @Override
    public void setThreeD(boolean on) {
        if (wantThreeD == on) return;
        wantThreeD = on;
        // 3D 소스는 2D 출력일 때 우리 GL 이 두 눈에 같은 그림을 그리므로 할 일이 없다.
        // 2D 소스만 변환기를 거칠지 말지가 갈린다.
        reconfigure();
    }

    /**
     * 판별이 끝난 뒤에만 불린다(임시 추측으로는 부르지 않는다 — PanelBackend 주석).
     */
    @Override
    public void setMonoSource(boolean mono) {
        known = true;
        wantMono = mono;
        reconfigure();
    }

    /** 판별을 못 한 소스(유튜브·스트림): 제목에 3D 표시가 없으면 2D 로 보고 변환기로 보낸다. */
    @Override
    public void onSourceUndetected(boolean looksMono) {
        if (known || !looksMono) return;
        Log.i(TAG, "판별 못 한 소스 — 2D 로 보고 헤드셋 변환기로 보낸다");
        setMonoSource(true);
    }

    /** 헤드셋 변환기는 강도를 받지 않는다. */
    @Override public void setConversionStrength(float v) { }

    /** 그림은 입체 화면 창에 있다. 이 창이 초점을 잃어도 재생은 이어진다. */
    @Override public boolean playsWhilePaused() { return screen != null; }

    @Override public boolean drawsWithoutWindow() { return true; }

    @Override public boolean isWindowHidden() { return screen != null && screen.isAppHidden(); }

    /** 두 눈 사이(약 63mm). 그림이 뒤로 이보다 더 벌어지면 눈이 밖으로 돌아가야 한다. */
    private static final float EYES_M = 0.063f;
    /** 한도에 조금 못 미치게 둔다. 화면을 멀리 밀면 실제 폭이 더 커지기 때문이다. */
    private static final float FAR_SHARE = 0.9f;

    @Override
    public float farLimit() {
        float width = screen == null ? 0f : screen.getPictureMeters();
        return EYES_M * FAR_SHARE / (width > 0f ? width : 2.7f);
    }

    @Override public void onFinishing() { if (screen != null) screen.showApp(); }

    @Override
    public void onScreenVisible(boolean visible) {
        if (remote != null) remote.setWatched(visible);
    }

    @Override public void onResume() { }

    @Override public void onPause() { }

    @Override
    public void onDestroy() {
        main.removeCallbacks(fireReady);
        if (wear != null) { wear.stop(); wear = null; }
        if (active == this) active = null;
        if (media != null) { media.release(); media = null; }
        PicoScreen closing = screen;
        screen = null;
        if (closing != null) {
            if (gl != null && hasSurface) {
                hasSurface = false;
                gl.detachExternalTarget();
            }
            closing.close();
        }
    }

    // --- PicoScreen.Listener (모두 메인 스레드) ---

    @Override
    public void onSurfaceReady(Surface surface, int width, int height) {
        if (gl == null || screen == null) return;
        hasSurface = true;
        applyHdr();
        if (monoLayout) {
            // 변환기의 입력이든 평면 화면이든, 우리가 그릴 것은 눈 하나 크기의 한 장이다.
            gl.setExternalMonoTarget(surface, width, height);
        } else {
            gl.setExternalSbsTarget(surface, width, height);
        }
        Log.i(TAG, "입체 화면 서피스 연결: " + width + "x" + height
                + (monoLayout ? " (모노)" : " (SBS)"));
        main.removeCallbacks(fireReady);
        fireReady.run();
        if (activity != null && !activity.isFinishing()) screen.hideApp(activity);
    }

    @Override
    public void onSurfaceLost() {
        // 한 서피스에 EGL 윈도우 표면을 둘이 만들 수 없다. 화면이 다시 만들어지기 전에
        // 우리가 먼저 놓는다.
        if (gl != null && hasSurface) {
            hasSurface = false;
            gl.detachExternalTarget();
        }
    }

    @Override
    public void onScreenClosed() {
        screen = null;
        Activity a = activity;
        // 다시 만들어지는 중인 재생 화면(다른 영상으로 바뀔 때)은 닫지 않는다.
        if (a != null && !a.isFinishing() && !a.isDestroyed() && !a.isChangingConfigurations()) {
            Toast.makeText(a, R.string.pico_screen_closed, Toast.LENGTH_LONG).show();
            a.finish();
        }
    }

    @Override
    public boolean onConverterFailed(String reason) {
        Log.w(TAG, "헤드셋 2D→3D 변환기를 쓸 수 없다: " + reason + " — 우리 GL 의 시어 변환으로 돌아간다");
        // 우리는 GL 로 그리므로 서피스를 언제든 갈아탈 수 있다. 화면을 SBS 구성으로 되돌려
        // 다른 기기에서 하던 대로 시어 2D→3D 를 직접 그린다. 화면이 지금 하던 일을 마친 뒤에
        // 바꾸도록 한 박자 미룬다.
        converterBroken = true;
        main.post(new Runnable() {
            @Override public void run() { reconfigure(); }
        });
        return false;
    }

    /** 그림을 꼬집으면 막대를 부르거나 치운다. 사진은 꼬집은 채 옆으로 밀면 다음/이전 장. */
    @Override
    public boolean onTouch(int action, float x, float y) {
        if (screen == null || remote == null) return false;
        if (action == MotionEvent.ACTION_DOWN) {
            downX = x;
        } else if (action == MotionEvent.ACTION_UP) {
            float moved = x - downX;
            if (Math.abs(moved) < TAP) {
                screen.toggleBar();
            } else if (remote.isPhoto() && Math.abs(moved) >= SWIPE) {
                remote.swipePhoto(moved < 0 ? 1 : -1);   // 왼쪽으로 밀면 다음 장
            }
        }
        return true;
    }

    // --- 조작 (PanelBackend.takeControls) ---

    /** 밀기로 치는 거리. 그림 폭에 대한 비율이다. */
    private static final float SWIPE = 0.06f;
    /** 이보다 덜 움직인 것만 누르기다. 그 사이, 밀다 만 것은 아무 일도 하지 않는다. */
    private static final float TAP = 0.02f;

    private PlayerRemote remote;
    private float downX;
    /** 지금 패널이 설정 첫 쪽이면 값이 바뀔 때마다 다시 그린다. 고르기 목록이면 건드리지 않는다. */
    private boolean settingsShown;

    @Override
    public boolean takeControls(PlayerRemote remote) {
        this.remote = remote;
        active = this;
        return true;
    }

    @Override
    public void onPlayerChanged() {
        if (screen == null || remote == null) return;
        applyHdr();
        updateBar();
        if (settingsShown && screen.isPanelOpen()) showSettings();
    }

    @Override
    public void onPosition(long positionMs, long durationMs) {
        if (screen == null || remote == null || remote.isPhoto()) return;
        if (media == null) media = new PicoMediaSession(activity, remote);
        media.update(positionMs, durationMs);
        screen.setTimeline(positionMs, durationMs, remote::seekTo);
        if (remote.isPlaying() != barPlaying) updateBar();   // 끝까지 재생돼 멈춘 경우
    }

    private boolean barPlaying;
    /** 영상에만 있다. */
    private PicoMediaSession media;

    private PicoButton button(int icon, int label, boolean showLabel, Runnable click) {
        return new PicoButton(icon, activity.getString(label), showLabel, click);
    }

    /** 꼬집고 있으면 계속 되풀이하는 버튼. 먼 곳으로 갈 때 쓴다. */
    private PicoButton repeating(int icon, int label, Runnable click) {
        return new PicoButton(icon, activity.getString(label), false, click, false, true);
    }

    private void updateBar() {
        List<PicoButton> left = new ArrayList<>();
        List<PicoButton> right = new ArrayList<>();
        // 맨 왼쪽은 목록(재생을 끝내고 큰 목록 창으로), 그 옆은 찾아보기(그림 옆에서 고른다).
        left.add(button(PicoIcons.LIST, R.string.pico_list, true, remote::backToList));
        left.add(new PicoButton(R.drawable.pico_side_list,
                activity.getString(R.string.pico_browse), false, () -> {
                    if (listShown && screen.isPanelOpen()) screen.closePanel(); else showList();
                }, listShown && screen.isPanelOpen()));
        if (remote.isPhoto()) {
            left.add(button(PicoIcons.REWIND, R.string.pico_back_10, false, () -> remote.skip(-300_000L)));
            left.add(button(PicoIcons.PREVIOUS, R.string.pico_previous, false, () -> remote.skip(-30_000L)));
            screen.showTimeText(remote.photoPosition());
            right.add(button(PicoIcons.NEXT, R.string.pico_next, false, () -> remote.skip(30_000L)));
            right.add(button(PicoIcons.FORWARD, R.string.pico_forward_10, false, () -> remote.skip(300_000L)));
        } else {
            barPlaying = remote.isPlaying();
            left.add(repeating(PicoIcons.REWIND, R.string.pico_back_30s, () -> remote.skip(-30_000L)));
            left.add(button(barPlaying ? PicoIcons.PAUSE : PicoIcons.PLAY,
                    barPlaying ? R.string.pico_pause : R.string.action_play, false, remote::togglePlay));
            left.add(repeating(PicoIcons.FORWARD, R.string.pico_forward_30s, () -> remote.skip(30_000L)));
            right.add(button(PicoIcons.SUBTITLES, R.string.btn_pick_subtitle, false, () -> {
                settingsShown = false;
                remote.pickSubtitle();
            }));
            // 멈춰 둔 동안에는 막대가 남아 있어야 다시 재생할 수 있다는 것이 보인다.
            screen.holdBar(!barPlaying && remote.duration() > 0);
        }
        right.add(button(PicoIcons.SETTINGS, R.string.pico_settings, true, () -> {
            if (screen.isPanelOpen()) screen.closePanel(); else showSettings();
        }));
        screen.setBar(PicoScreen.BAR_AUTO_HIDE, left, right);
    }

    private PicoRow stepper(int label, final PlayerRemote.Dial dial) {
        return PicoRow.stepper(activity.getString(label), remote.dialValue(dial),
                () -> remote.turn(dial, -1), () -> remote.turn(dial, 1));
    }

    private PicoRow action(int label, String value, Runnable click) {
        return PicoRow.action(activity.getString(label), value, click);
    }

    /** 지금 패널이 그림 옆 목록이다. */
    private boolean listShown;
    private com.nauty.p3d.PicoBrowser browser;

    /** 그림 옆에 목록 창과 같은 탭(영상·사진·온라인·저장소)으로 고를 것을 띄운다. 그림은 비켜난다. */
    private void showList() {
        if (screen == null || remote == null) return;
        if (browser == null) {
            browser = new com.nauty.p3d.PicoBrowser(activity, remote, (title, rows, back) -> {
                if (screen == null) return;
                settingsShown = false;
                listShown = true;
                screen.showPanel(title, rows, back);
            });
        }
        browser.open();
    }

    private void showSettings() {
        settingsShown = true;
        listShown = false;
        List<PicoRow> rows = new ArrayList<>();
        rows.add(PicoRow.header(activity.getString(R.string.pico_screen)));
        rows.add(PicoRow.stepper(activity.getString(R.string.pico_size), screen.getSizeText(),
                () -> resize(-1), () -> resize(1)));
        rows.add(action(R.string.pico_reset_place, "", () -> {
            screen.closePanel();
            screen.resetPlace();
        }));
        String[] aspects = remote.aspectNames();
        int aspect = remote.aspect();
        rows.add(action(R.string.pico_aspect, aspect < 0 ? "" : aspects[aspect], this::showAspects));
        String hdr = remote.hdrName();
        if (hdr != null && canShowHdr()) {
            rows.add(PicoRow.toggle(hdr, wantHdr, this::toggleHdr));
        }
        rows.add(PicoRow.header(activity.getString(R.string.hdr_3d)));
        rows.add(PicoRow.toggle(activity.getString(R.string.pico_show_3d), remote.isThreeD(),
                () -> remote.setThreeD(!remote.isThreeD())));
        rows.add(action(R.string.pico_source, remote.sourceFormat().label(activity)
                + "\n" + remote.sourceOrigin(), this::showSources));
        if (remote.sourceFormat() == SourceFormat.MONO_2D) {
            rows.add(action(R.string.pico_2d3d, activity.getString(monoLayout
                    ? R.string.pico_2d3d_headset : R.string.pico_2d3d_app), this::showConverters));
            // 헤드셋 변환기는 세 단계, 우리 GL 은 연속값이다.
            if (monoLayout) {
                rows.add(PicoRow.stepper(activity.getString(R.string.pico_depth), converterDepthText(),
                        () -> turnConverterDepth(-1), () -> turnConverterDepth(1)));
            } else {
                rows.add(stepper(R.string.pico_depth, PlayerRemote.Dial.DEPTH));
            }
        } else {
            rows.add(stepper(R.string.pico_convergence, PlayerRemote.Dial.CONVERGENCE));
            rows.add(action(R.string.pico_auto_converge, "", remote::autoConverge));
            rows.add(action(R.string.pico_reset_converge, "", remote::resetConvergence));
            rows.add(PicoRow.toggle(activity.getString(R.string.pico_swap), remote.isSwapped(),
                    remote::toggleSwap));
        }

        if (!remote.isPhoto()) {
            rows.add(PicoRow.header(activity.getString(R.string.hdr_subtitle)));
            rows.add(action(R.string.btn_pick_subtitle, remote.subtitleName(), remote::pickSubtitle));
            rows.add(stepper(R.string.lbl_sub_size, PlayerRemote.Dial.SUB_SIZE));
            rows.add(stepper(R.string.pico_sub_position, PlayerRemote.Dial.SUB_POSITION));
            rows.add(stepper(R.string.pico_sub_depth, PlayerRemote.Dial.SUB_DEPTH));
            rows.add(action(R.string.btn_pick_audio, "", remote::pickAudioTrack));
        }

        rows.add(PicoRow.header(activity.getString(R.string.hdr_file)));
        rows.add(PicoRow.toggle(activity.getString(R.string.pico_recent), remote.isRecentShown(), () -> {
            remote.toggleRecent();
            showSettings();
        }));
        rows.add(action(R.string.btn_delete_file, "", remote::deleteFile));
        rows.add(PicoRow.header(activity.getString(R.string.pico_status)));
        rows.add(PicoRow.text(remote.status()));
        screen.showPanel(activity.getString(R.string.pico_settings), rows, null);
    }

    private String converterDepthText() {
        return activity.getString(converterDepth == PicoScreen.DEPTH_SUBTLE ? R.string.pico_depth_subtle
                : converterDepth == PicoScreen.DEPTH_STRONG ? R.string.pico_depth_strong
                : R.string.pico_depth_moderate);
    }

    private void turnConverterDepth(int steps) {
        converterDepth = Math.max(PicoScreen.DEPTH_SUBTLE,
                Math.min(PicoScreen.DEPTH_STRONG, converterDepth + steps));
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                .putInt(KEY_CONVERTER_DEPTH, converterDepth).apply();
        screen.setDepth(converterDepth);
        showSettings();
    }

    private void toggleHdr() {
        wantHdr = !wantHdr;
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                .putBoolean(KEY_HDR, wantHdr).apply();
        applyHdr();
        showSettings();
    }

    private void resize(int steps) {
        screen.changeSize(steps);
        showSettings();
    }

    /** 바꾸면 바로 그림에 보이므로 목록에 머문다. 설정으로는 뒤로 가기로 돌아간다. */
    private void showAspects() {
        settingsShown = false;
        List<PicoRow> rows = new ArrayList<>();
        String[] names = remote.aspectNames();
        for (int i = 0; i < names.length; i++) {
            final int at = i;
            rows.add(PicoRow.option(names[i], i == remote.aspect(), () -> {
                remote.setAspect(at);
                showAspects();
            }));
        }
        screen.showPanel(activity.getString(R.string.pico_aspect), rows, this::showSettings);
    }

    private void showConverters() {
        settingsShown = false;
        List<PicoRow> rows = new ArrayList<>();
        rows.add(PicoRow.option(activity.getString(R.string.pico_2d3d_headset),
                activity.getString(R.string.pico_2d3d_headset_why), monoLayout, () -> convertWith(false)));
        rows.add(PicoRow.option(activity.getString(R.string.pico_2d3d_app),
                activity.getString(R.string.pico_2d3d_app_why), !monoLayout, () -> convertWith(true)));
        screen.showPanel(activity.getString(R.string.pico_2d3d), rows, this::showSettings);
    }

    private void convertWith(boolean app) {
        appConverts = app;
        converterBroken = false;        // 다시 골랐으면 한 번 더 청해 본다
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                .putBoolean(KEY_APP_CONVERTS, app).apply();
        reconfigure();
        showSettings();
    }

    private void showSources() {
        settingsShown = false;
        List<PicoRow> rows = new ArrayList<>();
        rows.add(action(R.string.pico_source_auto, "", () -> {
            remote.redetectSource();
            showSettings();
        }));
        for (final SourceFormat f : SourceFormat.CYCLE) {
            rows.add(PicoRow.option(f.label(activity), f == remote.sourceFormat(), () -> {
                remote.setSourceFormat(f);
                showSettings();
            }));
        }
        screen.showPanel(activity.getString(R.string.pico_source), rows, this::showSettings);
    }

    @Override
    public boolean showMessage(CharSequence text) {
        if (screen == null) return false;
        screen.showMessage(text.toString());
        return true;
    }

    @Override
    public boolean showChoices(CharSequence title, CharSequence[] items,
                               final DialogInterface.OnClickListener pick) {
        if (screen == null) return false;
        // 설정에서 들어왔으면 설정으로, 막대에서 바로 열었으면 닫힌 상태로 돌아간다.
        final boolean fromSettings = settingsShown && screen.isPanelOpen();
        final Runnable back = fromSettings ? this::showSettings : null;
        settingsShown = false;
        List<PicoRow> rows = new ArrayList<>();
        for (int i = 0; i < items.length; i++) {
            final int at = i;
            rows.add(PicoRow.action(items[i].toString(), "", () -> {
                if (back != null) back.run(); else if (screen != null) screen.closePanel();
                pick.onClick(null, at);
            }));
        }
        screen.showPanel(title.toString(), rows, back);
        return true;
    }

    @Override
    public boolean showQuestion(CharSequence title, CharSequence message, CharSequence yes,
                                final Runnable onYes) {
        if (screen == null) return false;
        settingsShown = false;
        List<PicoRow> rows = new ArrayList<>();
        rows.add(PicoRow.text(message.toString()));
        rows.add(PicoRow.action(yes.toString(), "", () -> {
            if (screen != null) screen.closePanel();
            onYes.run();
        }));
        rows.add(action(R.string.action_cancel, "", this::showSettings));
        screen.showPanel(title.toString(), rows, this::showSettings);
        return true;
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        // 화면 창을 보고 있어도 재생 키(스페이스·방향키·미디어 키)가 먹게 한다.
        Activity a = activity;
        return a != null && !a.isFinishing() && a.dispatchKeyEvent(event);
    }

    @Override
    public boolean onMotionEvent(MotionEvent event) {
        return false;
    }

    @Override public boolean onText(CharSequence text) { return false; }

    @Override public boolean onDeleteText(int before) { return false; }
}
