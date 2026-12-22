package com.nauty.p3d;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.nauty.p3d.net.NetException;
import com.nauty.p3d.net.Dlna;
import com.nauty.p3d.net.SmbBrowser;
import com.nauty.p3d.net.SmbCredentials;
import com.nauty.p3d.net.SmbDiscovery;
import com.nauty.p3d.net.SmbUri;
import com.nauty.p3d.net.Ssdp;
import com.nauty.p3d.net.YouTube;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 목록 화면. 폴더 -> 파일 두 단계다.
 *
 * 한 줄로 늘어놓던 것을 폴더로 나눈 이유는 단순하다. 사진이 1883장이고 연도 폴더로
 * 정리돼 있는데 평평한 목록으로는 찾을 수가 없었다. 영상도 같은 방식으로 묶는다.
 */
public class MainActivity extends HomeBase {

    private static final int REQ_PERM = 1;
    private static final int REQ_USB = 2;

    // ---- USB 드라이브 (UsbLibrary) ----
    /** USB 를 둘러보는 중인가. 그동안 목록은 USB 의 폴더·파일이다. */
    private boolean usbMode = false;
    private Uri usbTree;
    /** 들어온 폴더들: {문서 ID, 이름}. 맨 앞이 고른 폴더(뿌리). */
    private final List<String[]> usbPath = new ArrayList<>();
    private List<UsbLibrary.Entry> usbEntries = new ArrayList<>();
    /** 늦게 끝난 목록 읽기가 그 사이 옮겨 간 화면을 덮어쓰지 않게. */
    private int usbLoadSeq = 0;
    /** 마지막으로 보여준 USB 폴더. 다른 폴더로 옮겼을 때만 맨 위로 보낸다. */
    private String usbShownDoc;

    private final List<String> titles = new ArrayList<>();
    private final List<Uri>    uris   = new ArrayList<>();
    private List<MediaLibrary.Folder> folders = new ArrayList<>();

    private AbsListView list;
    private TextView empty, crumb;
    private Button   btnMode;

    /** 영상 목록이냐 사진 목록이냐. 목록만 갈릴 뿐 여는 화면은 같다. */
    private MediaLibrary.Kind kind = MediaLibrary.Kind.VIDEO;

    /** null 이면 폴더 목록, 아니면 그 폴더의 파일 목록. USB 의 폴더면 {@link UsbIndex} 의 이름이다. */
    private String openFolder = null;
    /** 폴더가 하나뿐이라 저절로 들어온 것인가. 그사이 폴더가 늘면 폴더 목록으로 되돌린다. */
    private boolean autoOpened;
    /** 방금 USB 를 허락했다: 다 훑으면 찾은 것이 있는 쪽(영상·사진)을 보여준다. */
    private boolean usbJustAllowed;

    /**
     * 어댑터는 한 번만 만들고 내용만 갈아 끼운다.
     *
     * setAdapter 로 새 어댑터를 줄 때마다 ListView 는 스크롤을 맨 위로 되돌린다.
     * 플레이어에서 뒤로 나올 때마다 onResume -> reload 가 도는데, 그때마다 사진
     * 800장짜리 목록이 처음으로 튀어서 보던 자리를 다시 찾아 내려가야 했다. 같은
     * 어댑터의 데이터만 바꾸면 ListView 가 보던 위치를 그대로 지킨다 — 따로
     * 스크롤을 옮길 필요가 없다. 다른 폴더나 다른 종류로 옮겨 갈 때만 맨 위로 보낸다
     * ({@link #reload()} 의 sameView).
     */
    private ArrayAdapter<String> adapter;
    private boolean shownOnce = false;
    private MediaLibrary.Kind shownKind;
    private String shownFolder;

    private static java.lang.ref.WeakReference<MainActivity> current =
            new java.lang.ref.WeakReference<>(null);

    /** 열 때 보일 탭 (HomeView.Tab 이름). 재생 화면의 목록에서 "온라인" 등을 고르면 온다. */
    static final String EXTRA_HOME_TAB = "home_tab";
    /** 열자마자 띄울 웹 주소. */
    static final String EXTRA_HOME_PAGE = "home_page";

    /** 살아 있는 목록 화면. 없으면 null. */
    static MainActivity alive() {
        MainActivity m = current.get();
        return m == null || m.isFinishing() || m.isDestroyed() ? null : m;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 헤드셋에서는 singleTask 가 듣지 않아, 열려 있는데 링크를 공유받으면 같은 창에 하나 더
        // 만들어진다. 열려 있던 쪽이 받는다.
        MainActivity open = alive();
        if (open != null && open != this && open.getTaskId() == getTaskId()) {
            open.handleShareIntent(getIntent());
            finish();
            return;
        }
        // 이미 열려 있어 곧바로 닫히는 창일 수 있다 (PicoStereo).
        if (!isFinishing()) current = new java.lang.ref.WeakReference<>(this);

        view = homeView(new HeadsetListener());
        if (view != null) restorePlace();
        else buildTabletUi();

        // The PICO trial opens the online tab without asking for local media.
        if (view != null && "com.nauty.p3d.pico.trial".equals(getPackageName())) {
            new HeadsetListener().onTab(HomeView.Tab.ONLINE);
        } else if (!hasStoragePermission()) {
            requestPermissions(storagePermissions(), REQ_PERM);
        } else {
            reload();
        }

        handleShareIntent(getIntent());
        if (view != null) openAsked(getIntent());
    }

    private void buildTabletUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnMode = addButton(row, getString(R.string.mode_photos), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (usbMode) {
                    // USB 에서 나와 기기 목록으로 돌아간다. 종류는 그대로.
                    usbMode = false;
                } else {
                    kind = (kind == MediaLibrary.Kind.VIDEO)
                            ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO;
                }
                openFolder = null;
                reload();
            }
        });
        addButton(row, getString(R.string.open_url), new View.OnClickListener() {
            @Override public void onClick(View v) { chooseNetworkSource(); }
        });
        // USB 드라이브 해제. 이 기기들에서는 USB 의 영상이 기기 목록에 이미 나오므로
        // (미디어 색인이 USB 도 읽는다) 따로 둘러볼 필요가 없다 — 누르면 바로 해제 화면이다.
        // 길게 누르면 USB 안을 DepthFlix 안에서 폴더째 둘러본다. 둘러보는 중에 다시 누르면
        // 둘러보기를 끝내고 해제한다.
        Button usb = addButton(row, getString(R.string.usb), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (usbMode) {
                    if (android.os.SystemClock.elapsedRealtime() - usbEnteredAt > USB_AGAIN_MS) {
                        releaseUsb();
                    }
                    return;
                }
                String volume = UsbLibrary.mountedVolume(MainActivity.this);
                if (volume == null) {
                    toastLong(R.string.usb_not_attached);
                    showUsbButton();
                } else {
                    openReleaseScreen(UsbLibrary.volumeTree(volume));
                }
            }
        });
        usbButton = usb;
        usb.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { openUsb(usbMode); return true; }
        });
        ((LinearLayout.LayoutParams) usb.getLayoutParams()).weight = 0.8f;
        root.addView(row);

        crumb = new TextView(this);
        crumb.setTextColor(Color.parseColor("#00D8FF"));
        crumb.setTextSize(13f);
        crumb.setPadding(0, dp(8), 0, dp(4));
        root.addView(crumb);

        // 이어보기: 마지막으로 본 것 한 줄 (Recents).
        recentBox = new LinearLayout(this);
        recentBox.setOrientation(LinearLayout.VERTICAL);
        recentBox.setVisibility(View.GONE);
        root.addView(recentBox);

        empty = new TextView(this);
        empty.setTextColor(Color.GRAY);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, 48, 0, 48);
        empty.setText(R.string.searching);
        root.addView(empty);

        list = new ListView(this);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (usbMode) {
                    onUsbItem(pos);
                    return;
                }
                if (openFolder == null) {
                    if (pos >= 0 && pos < folders.size()) {
                        openFolder = folders.get(pos).path;
                        reload();
                    }
                } else if (pos >= 0 && pos < uris.size()) {
                    openFromList(uris.get(pos), titles.get(pos));
                }
            }
        });
        // 자주 여는 폴더는 위로 고정한다. 길게 눌러 켜고 끈다.
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (usbMode || openFolder != null || pos < 0 || pos >= folders.size()) return false;
                String path = folders.get(pos).path;
                boolean on = MediaLibrary.toggleFavorite(MainActivity.this, path);
                Toast.makeText(MainActivity.this,
                        getString(on ? R.string.folder_pinned : R.string.folder_unpinned,
                                MediaLibrary.shortPath(MainActivity.this, path)),
                        Toast.LENGTH_SHORT).show();
                reload();
                return true;
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    // ---------------------------------------------------------- 헤드셋용 화면

    /**
     * 헤드셋의 첫 화면. 태블릿이면 null — 그때는 아래 것들도 전부 쓰이지 않는다. 하는 일은 태블릿
     * 화면과 같고, 거기서 길게 눌러야 하던 것(폴더 고정, USB 둘러보기, 이어보기 지우기)과 뒤로
     * 가기가 여기서는 보이는 버튼이다 — 헤드셋에는 안드로이드의 뒤로 버튼이 없다.
     */
    private HomeView view;
    private HomeView.Tab tab = HomeView.Tab.VIDEOS;
    private final List<HomeView.Row> rows = new ArrayList<>();

    private final class HeadsetListener implements HomeView.Listener {
        @Override public void onTab(HomeView.Tab t) {
            switch (t) {
                case VIDEOS: showKind(MediaLibrary.Kind.VIDEO); break;
                case PHOTOS: showKind(MediaLibrary.Kind.IMAGE); break;
                default:
                    tab = t;
                    usbMode = false;
                    updateHeadsetBar();
            }
        }
        @Override public void onOpen(int index)         { openItem(index); }
        @Override public void onPin(int index)          { togglePin(index); }
        @Override public void onHomeBack()              { goBack(); }
        @Override public void onRecent(int index)       { if (index < recents.size()) openRecent(recents.get(index)); }
        @Override public void onForgetRecent(int index) {
            if (index >= recents.size()) return;
            Recents.Entry e = recents.get(index).entry;
            Recents.forget(MainActivity.this, e.key);
            showRecent(e.photo);
        }
        @Override public void onPlayLink()              { askUrl(); }
        @Override public void onShares()                { askSmbHost(); }
        @Override public void onMediaServers()          { askDlnaHost(); }
        @Override public void onDrive()                 { openUsb(false); }
        @Override public void onEjectDrive() {
            if (usbMode) { releaseUsb(); return; }
            String volume = UsbLibrary.mountedVolume(MainActivity.this);
            if (volume != null) openReleaseScreen(UsbLibrary.volumeTree(volume));
            else toastLong(R.string.usb_not_attached);
        }
    }

    /** 이어보기 줄에 지금 나와 있는 것. */
    private List<HomeView.Recent> recents = new ArrayList<>();

    private void showKind(MediaLibrary.Kind k) {
        usbMode = false;
        kind = k;
        tab = k == MediaLibrary.Kind.IMAGE ? HomeView.Tab.PHOTOS : HomeView.Tab.VIDEOS;
        openFolder = null;
        savePlace();
        if ("com.nauty.p3d.pico.trial".equals(getPackageName()) && !hasStoragePermission()) {
            updateHeadsetBar();
            requestPermissions(storagePermissions(), REQ_PERM);
            return;
        }
        reload();
    }

    /** 재생 화면에서 고른 탭과 주소 (EXTRA_HOME_TAB, EXTRA_HOME_PAGE). */
    private void openAsked(Intent i) {
        String wanted = i == null ? null : i.getStringExtra(EXTRA_HOME_TAB);
        if (wanted != null) {
            try {
                new HeadsetListener().onTab(HomeView.Tab.valueOf(wanted));
            } catch (IllegalArgumentException ignored) {
            }
        }
        String page = i == null ? null : i.getStringExtra(EXTRA_HOME_PAGE);
        if (page != null) view.openPage(page);
    }

    // ---- 보던 자리 기억 (헤드셋) ----
    //
    // 헤드셋에서는 창을 닫는 것이 앱을 끝내는 것이라, 다시 열 때마다 처음부터 찾아 들어가야
    // 했다. 사용자가 옮겨 다닐 때마다 적어 두고 다음에 그 자리에서 시작한다.

    private static final String KEY_PLACE_KIND = "place_kind";
    private static final String KEY_PLACE_FOLDER = "place_folder";
    private static final String KEY_PLACE_USB = "place_usb";
    /** 종류마다 마지막으로 들어갔던 폴더. 폴더 목록으로 나왔을 때 그 줄이 보이게 한다. */
    private static final String KEY_LAST_FOLDER = "place_last:";

    private void savePlace() {
        if (view == null) return;
        android.content.SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_PLACE_KIND, kind.name())
                .putString(KEY_PLACE_FOLDER, usbMode ? null : openFolder)
                .putString(KEY_PLACE_USB, usbMode ? usbPath.get(usbPath.size() - 1)[0] : null);
        if (!usbMode && openFolder != null) e.putString(KEY_LAST_FOLDER + kind.name(), openFolder);
        e.apply();
    }

    private void restorePlace() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        kind = MediaLibrary.Kind.IMAGE.name().equals(sp.getString(KEY_PLACE_KIND, null))
                ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO;
        openFolder = sp.getString(KEY_PLACE_FOLDER, null);
        String doc = sp.getString(KEY_PLACE_USB, null);
        Uri tree = doc == null ? null : UsbLibrary.treeFor(this, UsbLibrary.mountedVolume(this));
        if (tree != null && doc.startsWith(UsbLibrary.rootDocId(tree))) {
            usbMode = true;
            usbTree = tree;
            usbPathTo(doc);
        }
        tab = usbMode ? HomeView.Tab.STORAGE
                : kind == MediaLibrary.Kind.IMAGE ? HomeView.Tab.PHOTOS : HomeView.Tab.VIDEOS;
    }

    /** 첫 화면의 탭과 제목 줄을 지금 보는 것에 맞춘다. */
    private void updateHeadsetBar() {
        if (view == null) return;
        view.showTab(tab);
        view.showPlace(placeName, placeDetail, canGoBack(), usbMode);
    }

    private String placeName = "", placeDetail = "";

    private void showPlaceName(String name, String detail) {
        placeName = name;
        placeDetail = detail;
        updateHeadsetBar();
    }

    /** 폴더가 하나뿐이면 바로 그 안을 보여주므로 돌아갈 곳이 없다. */
    private boolean canGoBack() { return usbMode || (openFolder != null && !autoOpened); }

    private void openItem(int pos) {
        if (usbMode) {
            onUsbItem(pos);
        } else if (openFolder == null) {
            if (pos < 0 || pos >= folders.size()) return;
            openFolder = folders.get(pos).path;
            savePlace();
            reload();
        } else if (pos >= 0 && pos < uris.size()) {
            openFromList(uris.get(pos), titles.get(pos));
        }
    }

    private void togglePin(int pos) {
        if (usbMode || openFolder != null || pos < 0 || pos >= folders.size()) return;
        MediaLibrary.toggleFavorite(this, folders.get(pos).path);
        reload();
    }

    private HomeView.Row fileRow(String name, String detail, Uri image, boolean photo) {
        HomeView.Row r = new HomeView.Row();
        r.key = image == null ? name : image.toString();
        r.title = name;
        r.image = image;
        r.photo = photo;
        r.format = SourceFormat.fromName(name);
        String kindOf = photo || r.format == null ? "" : r.format.label(this);
        r.detail = kindOf.isEmpty() ? detail : detail.isEmpty() ? kindOf : kindOf + "  ·  " + detail;
        return r;
    }

    /**
     * play 배포판(targetSdk 35)은 READ_EXTERNAL_STORAGE 가 아무 뜻이 없고 미디어 종류별
     * 권한을 받아야 MediaStore 가 남의 파일을 보여준다. github 판(targetSdk 28)은 예전대로.
     */
    private static String[] storagePermissions() {
        if (BuildConfig.PLAY && Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.READ_MEDIA_VIDEO,
                                Manifest.permission.READ_MEDIA_IMAGES};
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        for (String p : storagePermissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    /**
     * 유튜브에서 "공유" -> 이 앱을 고르면 온다(매니페스트의 SEND 인텐트 필터 참고).
     * singleTask 라서 이미 떠 있을 때는 onNewIntent() 로 온다.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    /** 어느 목록을 보일지: "videos" 또는 "photos" (헤드셋의 비서가 부를 때). */
    static final String EXTRA_SHOW = "show";

    /** 헤드셋의 비서가 부를 때. */
    void show(boolean photos) {
        if (view != null && hasStoragePermission()) {
            showKind(photos ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO);
        }
    }

    private void handleShareIntent(Intent intent) {
        String show = intent == null ? null : intent.getStringExtra(EXTRA_SHOW);
        if (show != null && view != null && hasStoragePermission()) {
            showKind(show.equals("photos") ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO);
            return;
        }
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null) return;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://\\S+").matcher(text);
        if (!m.find()) return;
        String url = m.group();
        if (YouTube.isYoutubeUrl(url)) {
            boolean wantSubtitle = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(KEY_YT_WANT_SUBTITLE, true);
            openYoutube(url, wantSubtitle);
        } else if (view != null && !looksLikeVideo(url)) {
            // 헤드셋에는 브라우저가 있다: 영상 파일의 주소가 아니면 페이지로 연다 (Prime Video 등).
            tab = HomeView.Tab.ONLINE;
            usbMode = false;
            updateHeadsetBar();
            view.openPage(url);
        } else {
            // 유튜브가 아닌 일반 영상/스트림 URL 도 공유로 받아 바로 재생한다 —
            // "Open URL" 버튼의 비-유튜브 경로(open())와 같다. 재생 못 하는 주소면
            // PlayerActivity 가 알아서 오류 처리한다. 2D→3D 변환은 소스와 무관하게
            // 재생 쪽에서 동일하게 적용되므로 여기서 따로 손댈 것이 없다.
            open(Uri.parse(url), url);
        }
    }

    /** 주소가 페이지가 아니라 영상·사진 파일이나 스트림을 가리키는가. */
    private static boolean looksLikeVideo(String url) {
        Uri u = Uri.parse(url);
        String name = u.getLastPathSegment();
        if (u.getScheme() == null || !u.getScheme().startsWith("http")) return true;
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return MediaLibrary.isVideoName(n) || MediaLibrary.isPhotoName(n)
                || n.endsWith(".m3u8") || n.endsWith(".mpd");
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req == REQ_PERM) reload();
    }

    /** 폴더 목록에서 뒤로 = 앱 종료, 파일 목록에서 뒤로 = 폴더 목록. */
    @Override
    public void onBackPressed() {
        if (view != null && view.handleBack()) return;
        if (!goBack()) super.onBackPressed();
    }

    /** 한 단계 위로. 더 나갈 곳이 없으면 false. */
    private boolean goBack() {
        if (usbMode) {
            // 고른 폴더(뿌리)에서 더 나가면 기기 목록으로, 헤드셋에서는 저장소 탭으로 돌아간다.
            if (usbPath.size() > 1) {
                usbPath.remove(usbPath.size() - 1);
            } else {
                usbMode = false;
            }
            savePlace();
            reload();
            return true;
        }
        if (openFolder != null && !autoOpened) {
            openFolder = null;
            savePlace();
            reload();
            return true;
        }
        return false;
    }

    /**
     * 돌아올 때마다 다시 읽는다. 다른 앱으로 영상을 받아온 직후에도 목록에 나와야 한다.
     */
    /** USB 를 꽂거나 빼면 버튼 둘째 줄과 목록을 바로 고친다. */
    private final android.content.BroadcastReceiver mediaWatch = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            if (hasStoragePermission()) reload();
            else showUsbButton();
        }
    };

    @Override
    protected void onPause() {
        super.onPause();
        UsbIndex.listen(null);
        try {
            unregisterReceiver(mediaWatch);
        } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        android.content.IntentFilter media = new android.content.IntentFilter();
        media.addAction(Intent.ACTION_MEDIA_MOUNTED);
        media.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        media.addAction(Intent.ACTION_MEDIA_EJECT);
        media.addAction(Intent.ACTION_MEDIA_REMOVED);
        media.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        media.addDataScheme("file");
        registerReceiver(mediaWatch, media);
        if (view != null) UsbIndex.listen(this::onUsbIndex);
        checkUsbReleased();
        if (!hasStoragePermission()) return;
        reload();
        // 스코프드 스토리지(play)에서는 저장소를 직접 훑을 수 없다 — MediaStore 가 색인한
        // 파일만 보인다. 색인은 Android 의 미디어 스캐너가 한다.
        if (!BuildConfig.PLAY) scanUnindexed();
    }

    private void reload() {
        boolean photo = (kind == MediaLibrary.Kind.IMAGE);
        if (view != null) UsbIndex.update(this);
        showUsbButton();
        showRecent(photo);
        if (usbMode) {
            // USB 에서는 이 버튼이 "기기 목록으로" 다.
            if (btnMode != null) btnMode.setText(photo ? R.string.mode_photos : R.string.mode_videos);
            updateHeadsetBar();
            loadUsb();
            return;
        }
        if (btnMode != null) btnMode.setText(photo ? R.string.mode_videos : R.string.mode_photos);

        showLists(photo);
    }

    private void showLists(boolean photo) {
        // 저절로 들어온 폴더와, 뽑힌 USB 의 폴더에서는 나와서 다시 본다.
        if (autoOpened || (UsbIndex.isUsb(openFolder) && !UsbIndex.active())) openFolder = null;
        autoOpened = false;
        // 다 훑었는데 그 폴더에 이 종류가 없다 (지워졌거나 다른 드라이브다).
        if (UsbIndex.isUsb(openFolder) && !UsbIndex.scanning()
                && UsbIndex.items(kind, openFolder).isEmpty()) openFolder = null;
        if (openFolder == null) loadFolders(photo);
        else                    loadFiles(photo);
    }

    /** USB 를 훑다가 더 찾았거나 다 훑었다. */
    private void onUsbIndex() {
        if (isFinishing()) return;
        if (usbMode) {
            loadUsb();
            return;
        }
        if (usbJustAllowed && !UsbIndex.scanning()) {
            usbJustAllowed = false;
            MediaLibrary.Kind other = kind == MediaLibrary.Kind.VIDEO
                    ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO;
            java.util.Set<String> none = java.util.Collections.emptySet();
            if (UsbIndex.folders(kind, none).isEmpty() && !UsbIndex.folders(other, none).isEmpty()) {
                showKind(other);
                return;
            }
        }
        // 기기의 폴더를 보고 있으면 달라질 것이 없다.
        if (openFolder == null || autoOpened || UsbIndex.isUsb(openFolder)) {
            showLists(kind == MediaLibrary.Kind.IMAGE);
        }
    }

    /**
     * 직전에 보여준 것과 같은 화면인가 (같은 종류, 같은 폴더 — 폴더 목록끼리도 같은
     * 화면이다). 같으면 스크롤을 건드리지 않고, 다르면 맨 위로 보낸다.
     * loadFolders 가 폴더 하나뿐일 때 openFolder 를 바꾼 뒤 loadFiles 를 부르므로,
     * reload() 시점이 아니라 show() 시점의 openFolder 로 판단해야 한다.
     */
    private boolean sameView() {
        return shownOnce && shownKind == kind
                && (openFolder == null ? shownFolder == null : openFolder.equals(shownFolder));
    }

    private void loadFolders(boolean photo) {
        folders = MediaLibrary.folders(this, kind);
        if (view != null) addUsbFolders();
        titles.clear();
        uris.clear();

        // 폴더가 하나뿐이면 한 단계를 아낄 이유가 있다. 눌러 들어갈 곳이 하나뿐이다.
        if (folders.size() == 1 && !UsbIndex.scanning()) {
            openFolder = folders.get(0).path;
            autoOpened = true;
            loadFiles(photo);
            return;
        }

        if (view != null) showPlaceName(getString(photo ? R.string.lib_photos : R.string.lib_videos),
                UsbIndex.scanning() ? getString(R.string.lib_usb_scanning) : "");
        else crumb.setText(photo ? R.string.crumb_photo_folders : R.string.crumb_video_folders);
        List<String> display = new ArrayList<>();
        rows.clear();
        for (MediaLibrary.Folder f : folders) {
            display.add(f.display(this));
            HomeView.Row r = new HomeView.Row();
            r.key = (photo ? "photos:" : "videos:") + f.path;
            r.title = MediaLibrary.shortPath(this, f.path);
            r.detail = getString(R.string.lib_count, f.count);
            r.folder = true;
            r.photo = photo;
            r.pinned = f.favorite;
            r.coverOf = f.path;
            rows.add(r);
        }
        boolean freshList = !sameView();
        show(display, getString(UsbIndex.scanning() ? R.string.lib_usb_scanning
                : photo ? R.string.empty_photos : R.string.empty_videos));
        if (view == null) return;
        // 방금 나온(또는 지난번에 보던) 폴더의 줄로. USB 를 훑는 중이면 나타날 때까지 기다린다.
        if (freshList) lookForFolder = true;
        if (!lookForFolder) return;
        String last = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_FOLDER + kind.name(), null);
        for (int i = 0; last != null && i < folders.size(); i++) {
            if (last.equals(folders.get(i).path)) { view.bringIntoView(i); lookForFolder = false; break; }
        }
        if (!UsbIndex.scanning()) lookForFolder = false;
    }

    /**
     * 허락받은 USB 의 폴더를 기기 폴더 앞에 넣는다. 안드로이드가 USB 를 색인하는 기기에서도
     * 그 순서다. 고정한 폴더는 어느 쪽 것이든 맨 위다.
     */
    private void addUsbFolders() {
        List<MediaLibrary.Folder> all = new ArrayList<>();
        List<MediaLibrary.Folder> usb = UsbIndex.folders(kind, MediaLibrary.favorites(this));
        for (boolean pinned : new boolean[]{true, false}) {
            for (MediaLibrary.Folder f : usb)     if (f.favorite == pinned) all.add(f);
            for (MediaLibrary.Folder f : folders) if (f.favorite == pinned) all.add(f);
        }
        folders = all;
    }

    private boolean lookForFolder;
    /** 마지막으로 그 자리를 맞춰 준 파일. 사진을 넘겨 보다 돌아오면 달라져 있다. */
    private String placedAt;

    private void markLast(List<String> display, int at, boolean photo) {
        String mark = getString(photo ? R.string.folder_last_mark : R.string.folder_last_mark_video);
        display.set(at, display.get(at) + "   " + mark);
        HomeView.Row r = rows.get(at);
        r.detail = r.detail.isEmpty() ? mark : mark + "  ·  " + r.detail;
    }

    /** 이어보기 기록의 열쇠. USB 의 것은 문서 ID 로, 기기의 것은 경로로 찾는다. */
    private static String recentKey(MediaLibrary.Item it) {
        return UsbIndex.isUsb(it.folder)
                ? Recents.usbKey(android.provider.DocumentsContract.getDocumentId(it.uri))
                : Recents.fileKey(it.path);
    }

    private void loadFiles(boolean photo) {
        titles.clear();
        uris.clear();
        List<MediaLibrary.Item> items = UsbIndex.isUsb(openFolder)
                ? UsbIndex.items(kind, openFolder) : MediaLibrary.list(this, kind, openFolder);
        if (view != null && items.isEmpty() && !UsbIndex.isUsb(openFolder)) {
            // 지난번에 보던 폴더가 그사이 비었거나 없어졌다.
            openFolder = null;
            loadFolders(photo);
            return;
        }
        List<String> display = new ArrayList<>();
        rows.clear();
        for (MediaLibrary.Item it : items) {
            String key = recentKey(it);
            rows.add(fileRow(it.name, photo ? "" : Recents.progress(this, key, it.name), it.uri, photo));
            titles.add(it.name);
            uris.add(it.uri);
            // 영상은 이름으로 3D 를 추측해 같이 보여준다. 사진은 그럴 필요가 없다 —
            // 원본 해상도를 정확히 읽을 수 있어서 뷰어가 열면서 바로 판별한다.
            SourceFormat f = photo ? null : SourceFormat.fromName(it.name);
            String line = f == null ? it.name : it.name + "   [" + f.label(this) + "]";
            display.add(photo ? line : withProgress(line, key, it.name));
        }
        String where = MediaLibrary.shortPath(this, openFolder);
        if (view != null) showPlaceName(where, getString(R.string.lib_count, items.size()));
        else crumb.setText(getString(R.string.crumb_in_folder, where, items.size()));
        // 이 폴더에서 마지막으로 본 것: 표시하고, 새로 연 폴더면 그 근처로 간다.
        boolean onUsb = UsbIndex.isUsb(openFolder);
        String lastKey = Recents.folderLastKey(this, onUsb,
                onUsb ? UsbIndex.docIdOf(openFolder) : openFolder, photo);
        int lastAt = -1;
        for (int i = 0; lastKey != null && i < items.size(); i++) {
            if (lastKey.equals(recentKey(items.get(i)))) { lastAt = i; break; }
        }
        if (lastAt >= 0) markLast(display, lastAt, photo);
        boolean freshView = !sameView();
        show(display, getString(onUsb && UsbIndex.scanning() ? R.string.lib_usb_scanning : R.string.empty_folder));
        if (view != null) {
            // 새로 연 폴더이거나 그사이 다른 것을 봤으면 그 줄이 보이게 한다.
            if (lastAt >= 0 && focusRecent == null && (freshView || !lastKey.equals(placedAt))) {
                view.bringIntoView(lastAt);
                placedAt = lastKey;
            }
        } else if (lastAt >= 0 && freshView && focusRecent == null) {
            list.setSelection(Math.max(0, lastAt - 2));
        }
        if (focusRecent != null) {
            List<String> keys = new ArrayList<>();
            for (MediaLibrary.Item it : items) keys.add(recentKey(it));
            focusOn(keys);
        }
    }

    /**
     * MediaStore 가 모르는 영상·사진 파일을 찾아 미디어 스캐너에 넘긴다.
     *
     * 목록은 MediaStore 를 조회해서 만드는데, 파일을 만든 앱이 스캔을 요청하지 않으면
     * 그 파일은 색인되지 않아 목록에 나오지 않는다. 실제로 Download/Seal/ 의 두 mkv 중
     * 하나만 색인돼 있었다 — 받아온 영상이 안 보이던 이유가 이것이다. adb 로 밀어 넣은
     * 스크린샷 폴더도 같은 이유로 통째로 안 보일 수 있다.
     *
     * 색인만 시켜주면 그 뒤로는 평소 경로(content://)로 열리므로, 자막 탐색이나
     * 이어보기 키 같은 나머지 동작은 손댈 필요가 없다.
     */
    private void scanUnindexed() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String> missing = new ArrayList<>();
                try {
                    java.util.Set<String> known = new java.util.HashSet<>();
                    collectKnown(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            MediaStore.Video.Media.DATA, known);
                    collectKnown(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            MediaStore.Images.Media.DATA, known);
                    collect(android.os.Environment.getExternalStorageDirectory(),
                            0, known, missing);
                } catch (Throwable t) {
                    return;   // 색인은 보조 기능이다. 실패해도 조용히 넘어간다
                }
                if (missing.isEmpty()) return;

                final String[] paths = missing.toArray(new String[0]);
                final int[] done = {0};
                android.media.MediaScannerConnection.scanFile(
                        MainActivity.this, paths, null,
                        new android.media.MediaScannerConnection.OnScanCompletedListener() {
                            @Override public void onScanCompleted(String path, Uri uri) {
                                synchronized (done) {
                                    if (++done[0] < paths.length) return;
                                }
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        reload();
                                        toast(getString(R.string.scanned_new, paths.length));
                                    }
                                });
                            }
                        });
            }
        }).start();
    }

    private void collectKnown(Uri content, String dataCol, java.util.Set<String> out) {
        Cursor c = getContentResolver().query(content, new String[]{dataCol}, null, null, null);
        if (c == null) return;
        try {
            while (c.moveToNext()) {
                String d = c.getString(0);
                if (d != null) out.add(d);
            }
        } finally { c.close(); }
    }

    /** 영상·사진 확장자를 가진 파일 중 MediaStore 에 없는 것을 모은다. */
    private void collect(java.io.File dir, int depth,
                         java.util.Set<String> known, List<String> out) {
        // 스크린샷 폴더가 1883장이라 상한을 넉넉히 잡는다. 한 번 색인되면 다시 걸리지 않는다.
        if (dir == null || depth > 6 || out.size() > 4000) return;
        // Android/ 밑은 앱 전용 데이터라 볼 이유가 없고, .nomedia 는 사용자가 숨긴 것이다.
        if (depth > 0 && ("Android".equals(dir.getName())
                || new java.io.File(dir, ".nomedia").exists())) return;

        java.io.File[] fs = dir.listFiles();
        if (fs == null) return;
        for (java.io.File f : fs) {
            if (f.isDirectory()) {
                collect(f, depth + 1, known, out);
            } else if (!known.contains(f.getAbsolutePath())
                    && (MediaLibrary.isVideoName(f.getName())
                        || MediaLibrary.isPhotoName(f.getName()))) {
                out.add(f.getAbsolutePath());
            }
        }
    }

    private Button addButton(LinearLayout parent, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        parent.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    private void show(List<String> display, String emptyText) {
        boolean keepScroll = sameView();
        shownOnce   = true;
        shownKind   = kind;
        shownFolder = openFolder;
        if (view != null) {
            view.showRows(rows, emptyText, keepScroll);
            return;
        }
        if (adapter == null) {
            adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1,
                    new ArrayList<String>());
            list.setAdapter(adapter);
        }
        adapter.setNotifyOnChange(false);
        adapter.clear();
        adapter.addAll(display);
        adapter.notifyDataSetChanged();
        if (!keepScroll) list.setSelection(0);

        empty.setVisibility(display.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(emptyText);
    }

    // ------------------------------------------------------- 물음과 알림
    //
    // 헤드셋의 첫 화면은 안드로이드의 대화상자·토스트 대신 그 화면의 부품으로 묻고 알린다.

    private void choose(String title, String[] items, HomeView.Choice c) {
        if (view != null) { view.choose(title, items, c); return; }
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(items, (d, which) -> c.onChosen(which)).show();
    }

    private void ask(String title, String message, HomeView.Field[] fields, String label, boolean on,
                     int ok, HomeView.Answer a) {
        if (view != null) {
            view.ask(title, message == null ? "" : message, fields, label, on, getString(ok), a);
            return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        form.setPadding(pad, dp(8), pad, dp(8));
        final EditText[] in = new EditText[fields.length];
        for (int i = 0; i < fields.length; i++) {
            EditText e = in[i] = new EditText(this);
            e.setHint(fields[i].hint);
            e.setText(fields[i].value);
            if (fields[i].secret) {
                e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            } else if (fields[i].address) {
                // URI 입력용 힌트를 줘야 한다. 안 주면 기기의 현재 입력 언어(한글 등)를
                // 그대로 띄워서, 주소를 치는데 한글 자모가 찍히는 일이 실제로 있었다.
                e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_URI);
                // TYPE_TEXT_VARIATION_URI 는 자동완성/대문자화만 바꾸지, 키보드가 띄우는
                // 언어(한글 등)는 안 바뀐다 — Gboard 가 최근에 쓴 언어를 그대로 기억해서
                // 계속 한글로 뜬다는 사용자 보고가 있었다. 이 입력칸만 영어를 쓰라고
                // 명시적으로 힌트를 준다(Gboard 가 이 힌트를 따른다).
                e.setImeHintLocales(android.os.LocaleList.forLanguageTags("en"));
            }
            form.addView(e);
        }
        final CheckBox check = label == null ? null : new CheckBox(this);
        if (check != null) {
            check.setText(label);
            check.setChecked(on);
            form.addView(check);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title)
                .setPositiveButton(ok, (d, w) -> {
                    String[] values = new String[in.length];
                    for (int i = 0; i < in.length; i++) values[i] = in[i].getText().toString();
                    a.onAnswered(values, check != null && check.isChecked());
                })
                .setNegativeButton(R.string.action_cancel, null);
        if (message != null) b.setMessage(message);
        if (fields.length > 0 || check != null) b.setView(form);
        b.show();
    }

    private void toast(String text) {
        if (view != null) view.say(text);
        else Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void toastLong(String text) {
        if (view != null) view.say(text);
        else Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void toast(int text)     { toast(getString(text)); }
    private void toastLong(int text) { toastLong(getString(text)); }

    private static final HomeView.Field[] NO_FIELDS = {};

    /**
     * "URL/스트리밍 열기" 를 DLNA·SMB 까지 넓힌다 (HANDOFF 1-② 참고).
     * URL 을 직접 넣는 기존 방식과, IP/포트만 넣으면 되는 DLNA·SMB 탐색을 고르게 한다.
     */
    private void chooseNetworkSource() {
        final String[] items = {
                getString(R.string.net_url), getString(R.string.net_dlna), getString(R.string.net_smb)
        };
        choose(getString(R.string.open_url), items, which -> {
            if (which == 0) askUrl();
            else if (which == 1) askDlnaHost();
            else askSmbHost();
        });
    }

    private static final String PREFS = "p3d";
    private static final String KEY_YT_WANT_SUBTITLE = "yt_want_subtitle";
    private static final String KEY_YT_CAPTION_LANG  = "yt_caption_lang";
    private static final String KEY_YT_QUALITY       = "yt_quality";

    /**
     * 플레이어가 바로 여는 주소인가: 영상 파일, 스트림 목록(m3u8·mpd), 브라우저가 못 여는 방식.
     * 아니면 웹 페이지다 (헤드셋에서는 브라우저로 연다).
     */
    static boolean isMediaLink(String u) {
        String s = u.trim().toLowerCase(java.util.Locale.ROOT);
        if (!s.startsWith("http://") && !s.startsWith("https://") && s.contains("://")) return true;
        String path = s.replaceFirst("^[a-z]+://", "");
        int cut = path.indexOf('?');
        if (cut >= 0) path = path.substring(0, cut);
        return path.matches(".*\\.(mp4|m4v|mkv|webm|mov|avi|ts|m2ts|m3u8|mpd|flv|wmv)$")
                || MediaLibrary.isVideoName(path) || MediaLibrary.isPhotoName(path);
    }

    private void askUrl() {
        boolean want = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_YT_WANT_SUBTITLE, true);
        ask(getString(R.string.dlg_url_title), null,
                new HomeView.Field[]{new HomeView.Field(getString(R.string.url_hint), "", false, true)},
                getString(R.string.yt_load_subtitle), want, R.string.action_play, (values, wantSubtitle) -> {
                    String u = values[0].trim();
                    if (u.isEmpty()) return;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putBoolean(KEY_YT_WANT_SUBTITLE, wantSubtitle).apply();
                    if (YouTube.isYoutubeUrl(u)) openYoutube(u, wantSubtitle);
                    else if (view != null && !isMediaLink(u)) view.openPage(u);   // 인스타그램 같은 사이트: 브라우저에서 "3D로 보기"
                    else open(Uri.parse(u), u);
                });
    }

    /**
     * 유튜브 링크(실시간 방송 포함)는 바로 열 수 없다 — yt-dlp 로 화질별 스트림 주소를
     * 뽑아낸 뒤 하나를 고르게 하고 나서야 ExoPlayer 가 연다. 조회가 몇 초 걸릴 수
     * 있어 배경 스레드에서 돌린다. 화질을 고르면 평소 재생 경로(open())를 그대로
     * 탄다 — 2D→3D 변환은 소스가 무엇이든 이미 똑같이 적용되므로 여기서 따로
     * 손댈 것이 없다.
     */
    private void openYoutube(final String youtubeUrl, final boolean wantSubtitle) {
        toast(R.string.yt_resolving);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final YouTube.Probe p = YouTube.probe(MainActivity.this, youtubeUrl);
                    runOnUiThread(new Runnable() {
                        @Override public void run() { showYoutubeQualityPicker(p, wantSubtitle); }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            toastLong(getString(R.string.yt_failed, e.getMessage()));
                        }
                    });
                }
            }
        }, "yt-resolve").start();
    }

    /**
     * 전에 고른 화질이 있으면(한 번 고르면 다음부터 기본값이 된다) 맨 위로 올리고
     * "(기본값)" 을 붙인다 — 캡션 선택과 같은 방식. 화질 자체는 영상마다 라벨이
     * 달라서("1080p · 한국어" 처럼 언어가 붙기도 한다) 앞의 숫자(세로 해상도)만
     * 뽑아 비교한다 — "자동" 은 숫자가 없으니 그 자체로 하나의 값이다.
     */
    private void showYoutubeQualityPicker(final YouTube.Probe p, final boolean wantSubtitle) {
        String defaultKey = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_YT_QUALITY, null);
        final List<YouTube.Quality> qualities = new ArrayList<>(p.qualities);
        if (defaultKey != null) {
            for (int i = 0; i < qualities.size(); i++) {
                if (defaultKey.equals(qualityKey(qualities.get(i)))) {
                    Collections.swap(qualities, 0, i);
                    break;
                }
            }
        }

        final String[] items = new String[qualities.size()];
        for (int i = 0; i < items.length; i++) {
            YouTube.Quality q = qualities.get(i);
            items[i] = qualityKey(q).equals(defaultKey)
                    ? getString(R.string.yt_marked_default, q.label) : q.label;
        }

        choose(getString(R.string.yt_pick_quality), items, which -> {
                    YouTube.Quality q = qualities.get(which);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(KEY_YT_QUALITY, qualityKey(q)).apply();
                    if (wantSubtitle && !p.captions.isEmpty()) {
                        showYoutubeCaptionPicker(p, q);
                    } else {
                        open(q.playUri(), p.title, null);
                    }
                });
    }

    private static final java.util.regex.Pattern HEIGHT_PREFIX =
            java.util.regex.Pattern.compile("^(\\d+)p");

    private static String qualityKey(YouTube.Quality q) {
        java.util.regex.Matcher m = HEIGHT_PREFIX.matcher(q.label);
        return m.find() ? m.group(1) : "auto";
    }

    /**
     * 화질을 고른 뒤 — 자막을 쓰기로 했고 고를 자막이 있을 때만 온다.
     * 전에 고른 언어가 있으면(한 번 고르면 다음부터 기본값이 된다) 맨 위로 올리고
     * "(기본값)" 을 붙여 보여준다 — 그래도 매번 확인·변경은 할 수 있게 목록은 그대로 둔다.
     */
    private void showYoutubeCaptionPicker(final YouTube.Probe p, final YouTube.Quality q) {
        String defaultLang = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_YT_CAPTION_LANG, null);
        final List<YouTube.Caption> captions = new ArrayList<>(p.captions);
        if (defaultLang != null) {
            for (int i = 0; i < captions.size(); i++) {
                if (defaultLang.equals(captions.get(i).code)) {
                    Collections.swap(captions, 0, i);
                    break;
                }
            }
        }

        final String[] items = new String[captions.size() + 1];
        items[0] = getString(R.string.sub_none);
        for (int i = 0; i < captions.size(); i++) {
            YouTube.Caption c = captions.get(i);
            items[i + 1] = c.code.equals(defaultLang)
                    ? getString(R.string.yt_marked_default, c.label) : c.label;
        }

        choose(getString(R.string.yt_pick_caption), items, which -> {
                    if (which == 0) { open(q.playUri(), p.title, null); return; }
                    final YouTube.Caption c = captions.get(which - 1);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString(KEY_YT_CAPTION_LANG, c.code).apply();
                    toast(R.string.yt_resolving);
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final java.io.File f = YouTube.downloadCaption(MainActivity.this, c);
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    if (f == null) {
                                        toastLong(R.string.yt_caption_failed);
                                    }
                                    open(q.playUri(), p.title, f != null ? f.getAbsolutePath() : null);
                                }
                            });
                        }
                    }, "yt-caption").start();
                });
    }

    // ------------------------------------------------------------ DLNA
    //
    // SSDP(M-SEARCH) 로 같은 네트워크의 미디어 서버를 먼저 찾아 보여준다 — IP 를
    // 몰라도 이름만 보고 고르면 된다. 광고하지 않는 서버나 다른 서브넷에 있는
    // 서버를 위해 "직접 입력" 도 남겨 둔다. description.xml 을 읽어 ContentDirectory
    // 의 controlURL 을 찾고, Browse 로 목록을 받아 재생 URL(평범한 http 주소)을
    // 그대로 연다 — 재생 엔진은 손댈 것이 없다.

    private void askDlnaHost() {
        toast(R.string.dlna_searching);
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Ssdp.Device> devices = Ssdp.discover(MainActivity.this, 3000);
                for (Ssdp.Device d : devices) {
                    try { d.friendlyName = Dlna.fetchFriendlyName(d.location); }
                    catch (Exception ignored) { }
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() { showDlnaHostPicker(devices); }
                });
            }
        }, "ssdp-discover").start();
    }

    private void showDlnaHostPicker(final List<Ssdp.Device> devices) {
        final String[] items = new String[devices.size() + 1];
        for (int i = 0; i < devices.size(); i++) {
            Ssdp.Device d = devices.get(i);
            items[i] = d.friendlyName != null ? d.friendlyName : d.location;
        }
        items[devices.size()] = getString(R.string.net_manual_entry);

        choose(getString(devices.isEmpty() ? R.string.dlna_none_found : R.string.net_dlna), items, which -> {
                    if (which == devices.size()) {
                        askDlnaHostManual();
                    } else {
                        Ssdp.Device dev = devices.get(which);
                        startDlnaBrowseFromLocation(dev.location, items[which]);
                    }
                });
    }

    private void askDlnaHostManual() {
        ask(getString(R.string.net_dlna), getString(R.string.dlna_common_ports),
                new HomeView.Field[]{new HomeView.Field(getString(R.string.dlna_host_hint), "", false, true)},
                null, false, R.string.action_next, (values, x) -> {
                    String hp = values[0].trim();
                    if (hp.isEmpty()) return;
                    String host = hp;
                    int port = 8200;                    // MiniDLNA 기본값
                    int c = hp.lastIndexOf(':');
                    if (c > 0) {
                        host = hp.substring(0, c);
                        try { port = Integer.parseInt(hp.substring(c + 1)); }
                        catch (NumberFormatException ignored) { }
                    }
                    startDlnaBrowse(host, port);
                });
    }

    private void startDlnaBrowseFromLocation(final String descriptionUrl, final String title) {
        toast(R.string.dlna_connecting);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final String controlUrl = Dlna.findControlUrl(descriptionUrl);
                    dlnaBrowseTo(controlUrl, "0", title);
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { dlnaFailed(e); }
                    });
                }
            }
        }, "dlna-connect").start();
    }

    /** "직접 입력" 경로. description.xml 이 "/description.xml" 에 있다고 가정한다. */
    private void startDlnaBrowse(final String host, final int port) {
        toast(R.string.dlna_connecting);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final String controlUrl = Dlna.findControlUrl(host, port);
                    dlnaBrowseTo(controlUrl, "0", getString(R.string.net_dlna));
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { dlnaFailed(e); }
                    });
                }
            }
        }, "dlna-connect").start();
    }

    /** id 아래 목록을 받아 대화상자로 보여준다. 폴더를 고르면 재귀적으로 더 들어간다. */
    private void dlnaBrowseTo(final String controlUrl, final String objectId, final String title) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<Dlna.Item> items = Dlna.browse(controlUrl, objectId);
                    runOnUiThread(new Runnable() {
                        @Override public void run() { showDlnaItems(controlUrl, title, items); }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { dlnaFailed(e); }
                    });
                }
            }
        }, "dlna-browse").start();
    }

    private void dlnaFailed(Exception e) {
        toastLong(getString(R.string.dlna_failed, NetException.reason(this, e)));
    }

    private void showDlnaItems(final String controlUrl, String title, final List<Dlna.Item> items) {
        if (items.isEmpty()) {
            toast(R.string.dlna_empty);
            return;
        }
        final String[] names = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            Dlna.Item it = items.get(i);
            names[i] = it.container ? "📁 " + it.title : it.title;
        }
        choose(title, names, which -> {
                    Dlna.Item it = items.get(which);
                    if (it.container) dlnaBrowseTo(controlUrl, it.id, it.title);
                    else open(Uri.parse(it.url), it.title);
                });
    }

    // ------------------------------------------------------------ SMB
    //
    // mDNS(_smb._tcp.) 로 서버를 먼저 찾는다. Synology·QNAP·macOS 공유는 기본으로
    // 이걸 광고한다 (평범한 Windows 공유 PC 는 안 할 수 있어 "직접 입력" 도 둔다).
    // 서버를 고르면 계정만 물어보고, 공유 이름은 로그인한 계정이 접근 가능한
    // 목록을 SRVSVC 로 직접 받아 고르게 한다 — 사용자가 공유 이름을 몰라도 된다.
    // 재생 자체(DataSource)는 SmbDataSource(엔진 쪽)가 맡고 여기서는 목록만 본다.

    private void askSmbHost() {
        toast(R.string.smb_searching);
        SmbDiscovery.discover(this, 3000, new SmbDiscovery.Callback() {
            @Override public void onFinished(List<SmbDiscovery.Host> hosts) {
                showSmbHostPicker(hosts);
            }
        });
    }

    private void showSmbHostPicker(final List<SmbDiscovery.Host> hosts) {
        final String[] items = new String[hosts.size() + 1];
        for (int i = 0; i < hosts.size(); i++) {
            SmbDiscovery.Host h = hosts.get(i);
            items[i] = h.name + "  (" + h.address + ")";
        }
        items[hosts.size()] = getString(R.string.net_manual_entry);

        choose(getString(hosts.isEmpty() ? R.string.smb_none_found : R.string.net_smb), items, which -> {
                    if (which == hosts.size()) {
                        askSmbHostManual();
                    } else {
                        SmbDiscovery.Host h = hosts.get(which);
                        askSmbCredentials(h.address, h.port > 0 ? h.port : 445);
                    }
                });
    }

    private void askSmbHostManual() {
        ask(getString(R.string.net_smb), null,
                new HomeView.Field[]{new HomeView.Field(getString(R.string.smb_host_hint), "", false, true)},
                null, false, R.string.action_next, (values, x) -> {
                    String hp = values[0].trim();
                    if (hp.isEmpty()) return;
                    String host = hp;
                    int port = 445;
                    int c = hp.lastIndexOf(':');
                    if (c > 0) {
                        host = hp.substring(0, c);
                        try { port = Integer.parseInt(hp.substring(c + 1)); }
                        catch (NumberFormatException ignored) { }
                    }
                    askSmbCredentials(host, port);
                });
    }

    private void askSmbCredentials(final String host, final int port) {
        // 이 호스트로 전에 로그인한 적이 있으면 미리 채워 둔다 — 매번 다시
        // 입력하지 않아도 되게 (사용자 요청).
        SmbCredentials.Entry saved = SmbCredentials.find(this, host);
        ask(host, null, new HomeView.Field[]{
                        new HomeView.Field(getString(R.string.smb_user_hint), saved == null ? "" : saved.user, false, false),
                        new HomeView.Field(getString(R.string.smb_pass_hint), saved == null ? "" : saved.pass, true, false)},
                null, false, R.string.action_connect, (values, x) -> {
                    String u = values[0].trim();
                    if (!u.isEmpty()) SmbCredentials.save(this, host, u, values[1], null);
                    startSmbShareList(host, port, u, values[1]);
                });
    }

    private void startSmbShareList(final String host, final int port,
                                    final String user, final String pass) {
        toast(R.string.smb_connecting);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<String> shares = SmbBrowser.listShares(host, port, user, pass);
                    runOnUiThread(new Runnable() {
                        @Override public void run() { showSmbShareList(host, port, user, pass, shares); }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            toastLong(getString(R.string.smb_failed,
                                            NetException.reason(MainActivity.this, e)));
                        }
                    });
                }
            }
        }, "smb-shares").start();
    }

    private void showSmbShareList(final String host, final int port,
                                   final String user, final String pass, final List<String> shares) {
        if (shares.isEmpty()) {
            toastLong(R.string.smb_no_shares);
            return;
        }
        choose(getString(R.string.smb_pick_share), shares.toArray(new String[0]), which -> {
                    String share = shares.get(which);
                    // 계정은 이미 askSmbCredentials() 에서 저장했다 — 여기선 공유만 고른다.
                    startSmbBrowse(host, port, share, user, pass, "");
                });
    }

    private void startSmbBrowse(final String host, final int port, final String share,
                                 final String user, final String pass, final String path) {
        toast(R.string.smb_connecting);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final List<SmbBrowser.Entry> entries =
                            SmbBrowser.list(host, port, share, user, pass, path);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            showSmbItems(host, port, share, user, pass, path, entries);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            toastLong(getString(R.string.smb_failed,
                                            NetException.reason(MainActivity.this, e)));
                        }
                    });
                }
            }
        }, "smb-browse").start();
    }

    private void showSmbItems(final String host, final int port, final String share,
                               final String user, final String pass, final String path,
                               final List<SmbBrowser.Entry> entries) {
        if (entries.isEmpty()) {
            toast(R.string.smb_empty);
            return;
        }
        final String[] names = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            SmbBrowser.Entry e = entries.get(i);
            names[i] = e.directory ? "📁 " + e.name : e.name;
        }
        choose(path.isEmpty() ? share : path, names, which -> {
                    SmbBrowser.Entry e = entries.get(which);
                    String childPath = path.isEmpty() ? e.name : path + "\\" + e.name;
                    if (e.directory) {
                        startSmbBrowse(host, port, share, user, pass, childPath);
                    } else {
                        Uri uri = SmbUri.build(host, port, share, childPath, user, pass);
                        open(uri, e.name);
                    }
                });
    }

    // ------------------------------------------------------------- USB

    /**
     * USB 드라이브를 연다. 전에 골라 둔 것이 있으면 바로, 없거나 repick 이면 폴더 선택 창.
     * 꽂은 USB 는 일반 목록에 안 잡혀서(UsbLibrary 주석) 이 길로만 읽힌다.
     */
    private void openUsb(boolean repick) {
        Uri tree = repick ? null : view == null ? UsbLibrary.savedTree(this)
                : UsbLibrary.treeFor(this, UsbLibrary.mountedVolume(this));
        if (tree == null) {
            if (repick) {
                toastLong(R.string.usb_pick_hint);
                pickUsb();
                return;
            }
            // 처음 한 번은 안드로이드의 허락 창(파일 선택 화면)을 거쳐야 한다. 그 창이 무엇인지
            // 모르면 USB 를 눌렀는데 엉뚱한 파일 앱이 열린 것처럼 보이므로 먼저 알린다.
            ask(getString(R.string.usb_first_title), getString(R.string.usb_first_msg), NO_FIELDS,
                    null, false, R.string.usb_first_go, (values, x) -> pickUsb());
            return;
        }
        enterUsb(tree);
    }

    private void pickUsb() {
        try {
            startActivityForResult(UsbLibrary.pickIntent(this), REQ_USB);
        } catch (Exception e) {
            toastLong(R.string.usb_no_access);
        }
    }

    private void enterUsb(Uri tree) {
        usbTree = tree;
        usbPath.clear();
        usbPath.add(new String[]{UsbLibrary.rootDocId(tree), getString(R.string.usb_root)});
        usbMode = true;
        tab = HomeView.Tab.STORAGE;
        usbEnteredAt = android.os.SystemClock.elapsedRealtime();
        savePlace();
        reload();
        // 지금 USB 를 보고 있다는 것과 빼는 법을 처음에 알린다 (경로 줄에도 늘 적혀 있다).
        if (view == null && UsbLibrary.removable(tree)) toastLong(R.string.usb_entered);
    }

    // ---- USB 해제 ----
    private TextView usbButton;
    // ---- 이어보기 ----
    private LinearLayout recentBox;
    private int recentSeq;

    /** 영상 목록의 한 줄 뒤에 본 위치(또는 ✓)를 붙인다. */
    private String withProgress(String line, String key, String name) {
        String p = Recents.progress(this, key, name);
        return p.isEmpty() ? line : line + "   " + p;
    }

    /**
     * 목록 위의 이어보기 줄. 마지막으로 본 것 하나를 보이되, 그것이 뽑아 둔 USB 의 것이면
     * 기기에서 마지막으로 보던 것도 함께 보인다.
     */
    private void showRecent(final boolean photo) {
        final int seq = ++recentSeq;
        final List<Recents.Entry> last = Recents.last(this, photo);
        if (last.isEmpty()) {
            showRecentRows(Collections.<Recents.Entry>emptyList(), Collections.<Boolean>emptyList());
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Recents.Entry> rows = new ArrayList<>();
                final List<Boolean> ready = new ArrayList<>();
                for (Recents.Entry e : last) {
                    boolean ok = !e.usb()
                            || UsbLibrary.attached(MainActivity.this, Uri.parse(e.usbTree));
                    if (!Recents.locate(MainActivity.this, e)) {
                        Recents.forget(MainActivity.this, e.key);   // 지워진 파일
                        continue;
                    }
                    rows.add(e);
                    ready.add(ok);
                    if (ok) break;
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (seq != recentSeq || isFinishing()) return;
                        showRecentRows(rows, ready);
                    }
                });
            }
        }, "recent").start();
    }

    private void showRecentRows(List<Recents.Entry> entries, List<Boolean> ready) {
        if (view == null) {
            recentBox.removeAllViews();
            for (int i = 0; i < entries.size(); i++) addRecentRow(entries.get(i), ready.get(i));
            recentBox.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
            return;
        }
        recents = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Recents.Entry e = entries.get(i);
            HomeView.Recent r = new HomeView.Recent();
            r.entry = e;
            r.ready = ready.get(i);
            String where = e.photo ? e.note : Recents.progress(this, e.key, e.title).replace("▸ ", "");
            if (!r.ready) where = getString(R.string.recent_usb_away);
            r.row = fileRow(e.title, where == null ? "" : where, e.uri, e.photo);
            if (!e.photo) r.progress = Recents.share(this, e.key, e.title);
            recents.add(r);
        }
        view.showRecents(recents);
    }

    private void openRecent(HomeView.Recent r) {
        if (!r.ready) { toastLong(R.string.recent_plug_usb); return; }
        goToFolderOf(r.entry);
        startActivity(Recents.playerIntent(this, r.entry));
    }

    /** 다음에 목록을 그릴 때 이 파일(또는 그사이 마지막으로 본 파일) 자리로 간다. */
    private Recents.Entry focusRecent;

    /**
     * 이어보기로 열기 전에 목록을 그 파일이 든 폴더로 옮겨 둔다. 보고 돌아오면 그 폴더다.
     * 목록은 돌아왔을 때(onResume) 다시 그려진다.
     */
    private void goToFolderOf(Recents.Entry e) {
        focusRecent = e;
        kind = e.photo ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO;
        tab = e.photo ? HomeView.Tab.PHOTOS : HomeView.Tab.VIDEOS;
        if (!e.usb()) {
            usbMode = false;
            openFolder = e.folder;
            savePlace();
            return;
        }
        if (view != null && e.usbDoc != null) {
            // 헤드셋에서는 USB 의 것도 영상·사진 목록 안에 있다.
            usbMode = false;
            openFolder = UsbIndex.folderOf(e.usbDoc);
            savePlace();
            return;
        }
        usbMode = true;
        openFolder = null;
        usbEnteredAt = android.os.SystemClock.elapsedRealtime();
        usbTree = Uri.parse(e.usbTree);
        usbPathTo(e.usbDoc);
    }

    /** 고른 폴더(뿌리)부터 이 폴더까지. 이 제공자의 문서 ID 는 "볼륨:경로"다. */
    private void usbPathTo(String doc) {
        String root = UsbLibrary.rootDocId(usbTree);
        usbPath.clear();
        usbPath.add(new String[]{root, getString(R.string.usb_root)});
        if (doc == null || !doc.startsWith(root)) return;
        String rest = doc.substring(root.length());
        String at = root;
        for (String name : rest.split("/")) {
            if (name.isEmpty()) continue;
            at = at.endsWith(":") ? at + name : at + "/" + name;
            usbPath.add(new String[]{at, name});
        }
    }

    /** 이어보기에서 돌아온 폴더에서 보던 파일이 보이게 한다. keys 는 목록의 줄 순서. */
    private void focusOn(List<String> keys) {
        Recents.Entry e = focusRecent;
        if (e == null) return;
        focusRecent = null;
        // 사진은 넘겨 보다 다른 장에서 돌아올 수 있다: 마지막으로 본 장을 먼저 찾는다.
        for (Recents.Entry l : Recents.last(this, e.photo)) {
            int at = l.usb() == e.usb() ? keys.indexOf(l.key) : -1;
            if (at >= 0) { goToRow(at); return; }
        }
        int at = keys.indexOf(e.key);          // 다 봐서 기록이 없어진 영상
        if (at >= 0) goToRow(at);
    }

    private void goToRow(int at) {
        if (view != null) view.bringIntoView(at); else list.setSelection(at);
    }

    private void addRecentRow(final Recents.Entry e, final boolean ready) {
        String where = e.photo ? e.note : Recents.progress(this, e.key, e.title);
        StringBuilder s = new StringBuilder(getString(R.string.recent_row, e.title));
        if (where != null && !where.isEmpty()) s.append("  ·  ").append(where.replace("▸ ", ""));
        if (e.usb()) s.append("  ·  ").append(getString(ready ? R.string.usb_root : R.string.recent_usb_away));

        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15f);
        t.setTextColor(Color.parseColor(ready ? "#FFFFFF" : "#9E9E9E"));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#1F4E5A"));
        bg.setCornerRadius(dp(6));
        t.setBackground(bg);
        t.setClickable(true);
        t.setFocusable(true);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!ready) { toastLong(R.string.recent_plug_usb); return; }
                goToFolderOf(e);
                startActivity(Recents.playerIntent(MainActivity.this, e));
            }
        });
        t.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(e.title)
                        .setItems(new String[]{getString(R.string.recent_remove),
                                getString(R.string.recent_turn_off)}, (d, which) -> {
                            if (which == 0) {
                                Recents.forget(MainActivity.this, e.key);
                            } else {
                                Recents.setOn(MainActivity.this, false);
                                toastLong(R.string.recent_off_hint);
                            }
                            showRecent(e.photo);
                        })
                        .setNegativeButton(R.string.action_cancel, null)
                        .show();
                return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        recentBox.addView(t, lp);
    }

    /** 이보다 빨리 다시 누른 것은 두 번 누르기로 보고 해제하지 않는다. */
    private static final long USB_AGAIN_MS = 800;
    private long usbEnteredAt;
    /** 시스템 화면에서 해제하고 돌아오기를 기다리는 드라이브. */
    private Uri usbReleasing;

    /** USB 를 보는 동안에는 버튼 둘째 줄에 "한 번 더: 해제"를 작게 적는다. */
    /** 버튼 이름이 곧 하는 일(USB 안전제거)이다. 꽂힌 드라이브가 없으면 흐리게 둔다. */
    private void showUsbButton() {
        if (usbButton == null && view == null) return;
        boolean drive = usbMode || UsbLibrary.mountedVolume(this) != null;
        if (view != null) {
            view.showDrive(drive);
            return;
        }
        usbButton.setAlpha(drive ? 1f : 0.45f);
    }

    /**
     * USB 를 그만 보고, 해제할 수 있는 시스템 화면을 연다 (앱은 직접 해제할 수 없다 —
     * UsbLibrary.myFilesIntent). 돌아왔을 때 정말 해제됐는지 보고 알린다 — 확인 없이
     * "뽑아도 된다"고 하지 않는다.
     */
    private void releaseUsb() {
        final Uri tree = usbTree;
        usbLoadSeq++;            // 읽던 목록은 버린다
        usbMode = false;
        openFolder = null;
        reload();
        if (!UsbLibrary.removable(tree)) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean there = UsbLibrary.isMounted(MainActivity.this, UsbLibrary.volumeOf(tree));
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing()) return;
                        if (there) openReleaseScreen(tree);
                        else toastLong(R.string.usb_not_attached);
                    }
                });
            }
        }, "usb-release").start();
    }

    private void openReleaseScreen(Uri tree) {
        UsbIndex.stop();
        usbReleasing = tree;
        Intent files = UsbLibrary.myFilesIntent(this, tree);
        if (files != null) {
            try {
                startActivity(files);
                toastLong(R.string.usb_release_in_files);
                return;
            } catch (Exception ignored) { }
        }
        Intent root = UsbLibrary.rootSettingsIntent(this, tree);
        for (Intent i : new Intent[]{root,
                new Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)}) {
            if (i == null) continue;
            try {
                startActivity(i);
                break;
            } catch (Exception ignored) { }
        }
        toastLong(R.string.usb_release_in_settings);
    }

    /** 시스템 화면에서 돌아왔다: 해제됐는지 보고 알린다. */
    private void checkUsbReleased() {
        final Uri tree = usbReleasing;
        if (tree == null) return;
        usbReleasing = null;
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean there = UsbLibrary.isMounted(MainActivity.this, UsbLibrary.volumeOf(tree));
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing()) {
                            toastLong(there ? R.string.usb_still_attached : R.string.usb_released);
                        }
                    }
                });
            }
        }, "usb-check").start();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_USB || result != RESULT_OK || data == null || data.getData() == null) return;
        UsbLibrary.saveTree(this, data.getData());
        if (view == null) {
            enterUsb(data.getData());
            return;
        }
        // 헤드셋: 허락을 받았으니 훑어서 영상·사진 쪽에 바로 보여준다. 폴더째 둘러보는 것은
        // USB 를 다시 누르면 된다.
        if (UsbLibrary.treeFor(this, UsbLibrary.mountedVolume(this)) == null) {
            toastLong(R.string.usb_pick_hint);      // 다른 저장소를 골랐다
            return;
        }
        usbJustAllowed = true;
        showKind(kind);
    }

    /** 지금 USB 폴더의 내용. 드라이브가 느릴 수 있어 따로 읽는다. */
    private void loadUsb() {
        final Uri tree = usbTree;
        final String[] here = usbPath.get(usbPath.size() - 1);
        final int seq = ++usbLoadSeq;
        StringBuilder where = new StringBuilder();
        for (String[] p : usbPath) {
            if (where.length() > 0) where.append('/');
            where.append(p[1]);
        }
        // 경로 줄 끝에 빼는 법을 붙여 둔다: 버튼의 작은 둘째 줄만으로는 눈에 잘 안 띈다.
        if (view == null && UsbLibrary.removable(tree)) {
            where.append("   ·   ").append(getString(R.string.usb_crumb_release));
        }
        final String crumbText = where.toString();
        if (view != null) showPlaceName(here[1], "");
        else crumb.setText(getString(R.string.crumb_in_folder, crumbText, 0));
        new Thread(new Runnable() {
            @Override public void run() {
                final List<UsbLibrary.Entry> entries = UsbLibrary.children(MainActivity.this, tree, here[0]);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (seq != usbLoadSeq || !usbMode) return;
                        // 볼 것이 없는 폴더는 숨긴다. 훑는 중에는 찾은 것부터 나온다.
                        if (view != null && UsbIndex.active()) {
                            entries.removeIf(e -> e.dir && !UsbIndex.hasMedia(e.docId));
                        }
                        usbEntries = entries;
                        titles.clear();
                        uris.clear();
                        List<String> display = new ArrayList<>();
                        int files = 0;
                        rows.clear();
                        for (UsbLibrary.Entry e : entries) {
                            if (e.dir) {
                                display.add("📁 " + e.name);
                                HomeView.Row r = new HomeView.Row();
                                r.key = "usb:" + e.docId;
                                r.title = e.name;
                                r.folder = true;
                                rows.add(r);
                            } else {
                                rows.add(fileRow(e.name, e.photo ? "" : Recents.progress(
                                        MainActivity.this, Recents.usbKey(e.docId), e.name), e.uri, e.photo));
                                files++;
                                SourceFormat f = e.photo ? null : SourceFormat.fromName(e.name);
                                String line = (e.photo ? "🖼 " : "🎬 ") + e.name
                                        + (f == null ? "" : "   [" + f.label(MainActivity.this) + "]");
                                display.add(e.photo ? line
                                        : withProgress(line, Recents.usbKey(e.docId), e.name));
                            }
                        }
                        // 이 폴더에서 마지막으로 본 사진과 영상. 여기는 둘이 함께 있으므로 둘 다
                        // 표시하고, 더 나중에 본 쪽으로 간다.
                        String photoKey = Recents.folderLastKey(MainActivity.this, true, here[0], true);
                        String videoKey = Recents.folderLastKey(MainActivity.this, true, here[0], false);
                        int photoAt = -1, videoAt = -1;
                        for (int i = 0; i < entries.size(); i++) {
                            if (entries.get(i).dir) continue;
                            String k = Recents.usbKey(entries.get(i).docId);
                            if (photoAt < 0 && k.equals(photoKey)) photoAt = i;
                            if (videoAt < 0 && k.equals(videoKey)) videoAt = i;
                        }
                        if (photoAt >= 0) markLast(display, photoAt, true);
                        if (videoAt >= 0) markLast(display, videoAt, false);
                        boolean videoLater = videoAt >= 0 && (photoAt < 0
                                || Recents.folderLastTime(MainActivity.this, true, here[0], false)
                                > Recents.folderLastTime(MainActivity.this, true, here[0], true));
                        int lastAt = videoLater ? videoAt : photoAt;
                        if (view == null) crumb.setText(getString(R.string.crumb_in_folder, crumbText, files));
                        else showPlaceName(here[1], getString(R.string.lib_count, files)
                                + (UsbIndex.scanning() ? "  ·  " + getString(R.string.lib_usb_scanning) : ""));
                        openFolder = null;
                        if (view != null) {
                            view.showRows(rows, getString(UsbIndex.scanning()
                                    ? R.string.lib_usb_scanning : R.string.usb_empty), here[0].equals(usbShownDoc));
                            shownOnce = false;      // 다음에 영상·사진 목록은 새로 여는 것이다
                        } else {
                            show(display, getString(R.string.usb_empty));
                        }
                        // 다른 USB 폴더로 옮겼으면 맨 위부터. 플레이어에서 돌아온 같은
                        // 폴더면 보던 자리 그대로 (show 의 sameView 는 USB 폴더를 모른다).
                        if (!here[0].equals(usbShownDoc)) {
                            if (view == null) {
                                list.setSelection(lastAt >= 0 && focusRecent == null ? Math.max(0, lastAt - 2) : 0);
                            } else if (lastAt >= 0) {
                                view.bringIntoView(lastAt);
                            }
                        }
                        usbShownDoc = here[0];
                        if (focusRecent != null) {
                            List<String> keys = new ArrayList<>();
                            for (UsbLibrary.Entry e : entries) keys.add(Recents.usbKey(e.docId));
                            focusOn(keys);
                        }
                    }
                });
            }
        }).start();
    }

    private void onUsbItem(int pos) {
        if (pos < 0 || pos >= usbEntries.size()) return;
        UsbLibrary.Entry e = usbEntries.get(pos);
        if (e.dir) {
            usbPath.add(new String[]{e.docId, e.name});
            savePlace();
            reload();
            return;
        }
        Intent i = new Intent(this, PlayerActivity.class);
        i.setData(e.uri);
        i.putExtra(PlayerActivity.EXTRA_TITLE, e.name);
        // 사진은 이전/다음을, 영상은 옆의 자막을 이 USB 폴더 안에서 찾는다.
        i.putExtra(PlayerActivity.EXTRA_USB_TREE, usbTree.toString());
        i.putExtra(PlayerActivity.EXTRA_USB_DOC, usbPath.get(usbPath.size() - 1)[0]);
        if (e.photo) i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
        startActivity(i);
    }

    private void open(Uri uri, String title) { open(uri, title, null); }

    /**
     * 링크·유튜브·DLNA·SMB 처럼 목록 밖에서 여는 것. 목록이 사진 쪽에 있어도 영상은 영상으로
     * 연다 — 사진인지는 이름으로만 본다.
     */
    private void open(Uri uri, String title, String subtitlePath) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.setData(uri);
        i.putExtra(PlayerActivity.EXTRA_TITLE, title);
        if (subtitlePath != null) i.putExtra(PlayerActivity.EXTRA_SUBTITLE_PATH, subtitlePath);
        else if (MediaLibrary.isPhotoName(title) || MediaLibrary.isPhotoName(uri.getLastPathSegment())) {
            i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
        }
        startActivity(i);
    }

    /** 영상·사진 목록에서 고른 것. 이전/다음과 자막은 그 폴더 안에서 찾는다. */
    private void openFromList(Uri uri, String title) {
        Intent i = new Intent(this, PlayerActivity.class);
        i.setData(uri);
        i.putExtra(PlayerActivity.EXTRA_TITLE, title);
        Uri usb = UsbIndex.tree();
        if (UsbIndex.isUsb(openFolder) && usb != null && usb.getAuthority().equals(uri.getAuthority())) {
            // 사진은 이전/다음을, 영상은 옆의 자막을 이 USB 폴더 안에서 찾는다.
            i.putExtra(PlayerActivity.EXTRA_USB_TREE, usb.toString());
            i.putExtra(PlayerActivity.EXTRA_USB_DOC, UsbIndex.docIdOf(openFolder));
            if (kind == MediaLibrary.Kind.IMAGE) i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
        } else if (kind == MediaLibrary.Kind.IMAGE) {
            i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
            // 이전/다음은 지금 보고 있는 폴더 안에서만 돈다.
            i.putExtra(PlayerActivity.EXTRA_FOLDER, openFolder);
        }
        startActivity(i);
    }
}
