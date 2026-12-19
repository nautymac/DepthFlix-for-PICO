package com.nauty.p3d;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.nauty.p3d.panel.PlayerRemote;
import com.nautymac.picostereo.PicoButton;
import com.nautymac.picostereo.PicoRow;

import java.util.ArrayList;
import java.util.List;

/**
 * 재생 화면의 "목록": 그림 옆 패널에서 목록 창과 같은 네 탭(영상·사진·온라인·저장소)으로 고른다.
 *
 * 전에는 "목록"이 재생을 끝내고 목록 창을 다시 열었다. 창을 여는 데 시간이 걸리고 폴더도 매번
 * 처음부터 읽었다. 이제 그림은 설정을 열 때처럼 비켜나고 그 옆에서 고른다. 고른 영상은 이
 * 화면에서 열린다. 온라인과 네트워크(SMB·DLNA)는 목록 창의 것이라 그리로 간다.
 */
public final class PicoBrowser {

    /** 패널에 띄운다. back 이 있으면 제목 옆에 뒤로 단추가 생긴다. */
    public interface Shower {
        void show(String title, List<PicoRow> rows, Runnable back);
    }

    private enum Tab { VIDEOS, PHOTOS, ONLINE, STORAGE }

    /** 한 번에 그리는 줄 수. 수백 장 폴더를 다 그리면 패널이 느려진다. */
    private static final int PAGE = 60;

    private final Activity activity;
    private final PlayerRemote remote;
    private final Shower shower;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Tab tab = Tab.VIDEOS;
    /** 영상·사진 탭에서 들어간 폴더. null 이면 폴더 목록. "usb:" 로 시작하면 USB 의 것. */
    private String folder;
    /** 저장소 탭에서 들어간 USB 폴더(문서 ID). null 이면 저장소 첫 쪽. */
    private String usbDoc;
    /** 긴 목록에서 보이는 첫 줄. -1 이면 지금 것이 보이는 자리. */
    private int from = -1;
    /** 그리는 중 다른 쪽으로 넘어갔으면 늦게 온 결과는 버린다. */
    private int asked;

    public PicoBrowser(Activity activity, PlayerRemote remote, Shower shower) {
        this.activity = activity;
        this.remote = remote;
        this.shower = shower;
    }

    /** "목록"을 눌렀다: 지금 보는 것이 든 곳에서 시작한다. */
    public void open() {
        Intent now = activity.getIntent();
        String tree = now.getStringExtra(PlayerActivity.EXTRA_USB_TREE);
        String doc = now.getStringExtra(PlayerActivity.EXTRA_USB_DOC);
        boolean photo = remote.isPhoto();
        tab = photo ? Tab.PHOTOS : Tab.VIDEOS;
        folder = null;
        usbDoc = null;
        if (tree != null && doc != null) {
            if (UsbIndex.active() && Uri.parse(tree).equals(UsbIndex.tree())) {
                folder = UsbIndex.folderOf(doc);
            } else {
                tab = Tab.STORAGE;
                usbDoc = doc;
            }
        } else {
            String f = now.getStringExtra(PlayerActivity.EXTRA_FOLDER);
            folder = f != null ? f : MediaLibrary.folderOf(activity, remote.current());
        }
        from = -1;
        show();
    }

    // ---- 쪽 ----

    private void show() {
        final int mine = ++asked;
        final Tab t = tab;
        final String f = folder;
        final String d = usbDoc;
        new Thread(() -> {
            final Page page = build(t, f, d);
            ui.post(() -> {
                if (mine != asked || activity.isFinishing()) return;
                List<PicoRow> rows = new ArrayList<>();
                rows.add(PicoRow.tabs(tabs()));
                rows.addAll(page.rows);
                shower.show(page.title, rows, page.back);
            });
        }, "panel-list").start();
    }

    private static final class Page {
        String title = "";
        final List<PicoRow> rows = new ArrayList<>();
        Runnable back;
    }

    /** 배경 스레드에서. 폴더를 읽는 것은 느릴 수 있다 (USB). */
    private Page build(Tab t, String f, String d) {
        Page p = new Page();
        switch (t) {
            case VIDEOS:
            case PHOTOS: {
                MediaLibrary.Kind kind = t == Tab.PHOTOS ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO;
                if (f == null) {
                    p.title = text(t == Tab.PHOTOS ? com.nauty.p3d.home.R.string.home_photos
                            : com.nauty.p3d.home.R.string.home_videos);
                    folders(p, kind);
                } else {
                    p.title = UsbIndex.isUsb(f) ? UsbIndex.shortPath(activity, f) : MediaLibrary.shortPath(activity, f);
                    p.back = () -> go(t, null, null);
                    List<MediaLibrary.Item> items = UsbIndex.isUsb(f)
                            ? UsbIndex.items(kind, f) : MediaLibrary.list(activity, kind, f);
                    files(p, items, kind == MediaLibrary.Kind.IMAGE, f);
                }
                break;
            }
            case ONLINE:
                p.title = text(com.nauty.p3d.home.R.string.home_online);
                p.rows.add(PicoRow.item("YouTube", "", () -> remote.goHome("ONLINE", "https://www.youtube.com/")));
                p.rows.add(PicoRow.item("Prime Video", "",
                        () -> remote.goHome("ONLINE", "https://www.primevideo.com/")));
                p.rows.add(PicoRow.item(text(R.string.pico_browse_more_online), "",
                        () -> remote.goHome("ONLINE", null)));
                break;
            case STORAGE:
                p.title = text(com.nauty.p3d.home.R.string.home_storage);
                storage(p, d);
                break;
        }
        return p;
    }

    private void folders(Page p, MediaLibrary.Kind kind) {
        List<MediaLibrary.Folder> all = new ArrayList<>();
        UsbIndex.update(activity);
        List<MediaLibrary.Folder> usb = UsbIndex.folders(kind, MediaLibrary.favorites(activity));
        List<MediaLibrary.Folder> here = MediaLibrary.folders(activity, kind);
        for (boolean pinned : new boolean[]{true, false}) {
            for (MediaLibrary.Folder f : usb)  if (f.favorite == pinned) all.add(f);
            for (MediaLibrary.Folder f : here) if (f.favorite == pinned) all.add(f);
        }
        if (all.isEmpty()) {
            p.rows.add(PicoRow.text(text(R.string.pico_browse_empty)));
            return;
        }
        final Tab t = tab;
        for (MediaLibrary.Folder f : all) {
            String name = UsbIndex.isUsb(f.path) ? UsbIndex.shortPath(activity, f.path)
                    : MediaLibrary.shortPath(activity, f.path);
            p.rows.add(PicoRow.item((f.favorite ? "★ " : "") + name, String.valueOf(f.count),
                    () -> go(t, f.path, null)));
        }
    }

    private void files(Page p, List<MediaLibrary.Item> items, boolean photo, String f) {
        if (items.isEmpty()) {
            p.rows.add(PicoRow.text(text(R.string.pico_browse_empty)));
            return;
        }
        Uri now = remote.current();
        int current = MediaLibrary.indexOf(items, now);
        paged(p, items.size(), current, i -> {
            MediaLibrary.Item it = items.get(i);
            return PicoRow.option(it.name, i == current, () -> open(it.uri, it.name, photo, f, null));
        });
    }

    private void storage(Page p, String doc) {
        Uri tree = UsbLibrary.savedTree(activity);
        String volume = UsbLibrary.mountedVolume(activity);
        if (tree == null || volume == null || !UsbLibrary.attached(activity, tree)) {
            p.rows.add(PicoRow.text(text(R.string.pico_browse_no_usb)));
        } else {
            String root = UsbLibrary.rootDocId(tree);
            String here = doc == null ? root : doc;
            if (doc != null && !doc.equals(root)) {
                p.title = here.substring(here.indexOf(':') + 1);
                p.back = () -> go(Tab.STORAGE, null, parentOf(here, root));
            } else {
                p.title = "USB";
            }
            List<UsbLibrary.Entry> entries = UsbLibrary.children(activity, tree, here);
            Uri now = remote.current();
            int current = -1;
            for (int i = 0; i < entries.size(); i++) if (!entries.get(i).dir && entries.get(i).uri.equals(now)) current = i;
            final int shown = current;
            paged(p, entries.size(), current, i -> {
                UsbLibrary.Entry e = entries.get(i);
                if (e.dir) return PicoRow.item(e.name, "›", () -> go(Tab.STORAGE, null, e.docId));
                return PicoRow.option(e.name, i == shown,
                        () -> open(e.uri, e.name, e.photo, null, new String[]{tree.toString(), here}));
            });
            if (entries.isEmpty()) p.rows.add(PicoRow.text(text(R.string.pico_browse_empty)));
        }
        p.rows.add(PicoRow.header(""));
        p.rows.add(PicoRow.item(text(com.nauty.p3d.home.R.string.home_shares),
                text(R.string.pico_browse_in_list), () -> remote.goHome("STORAGE", null)));
        p.rows.add(PicoRow.item(text(com.nauty.p3d.home.R.string.home_servers),
                text(R.string.pico_browse_in_list), () -> remote.goHome("STORAGE", null)));
    }

    private static String parentOf(String doc, String root) {
        int cut = doc.lastIndexOf('/');
        if (cut < 0) return null;
        String up = doc.substring(0, cut);
        return up.length() <= root.length() ? null : up;
    }

    private interface RowAt {
        PicoRow at(int index);
    }

    /** 긴 목록은 PAGE 줄씩: 지금 것이 보이는 자리에서 시작하고, 앞뒤는 "더 보기"로. */
    private void paged(Page p, int size, int current, RowAt row) {
        int first = from >= 0 ? from : Math.max(0, current - PAGE / 3);
        first = Math.max(0, Math.min(first, Math.max(0, size - PAGE)));
        int end = Math.min(size, first + PAGE);
        if (first > 0) {
            final int earlier = Math.max(0, first - PAGE);
            p.rows.add(PicoRow.item(activity.getString(R.string.pico_list_earlier, first), "", () -> {
                from = earlier;
                show();
            }));
        }
        for (int i = first; i < end; i++) p.rows.add(row.at(i));
        if (end < size) {
            final int later = end;
            p.rows.add(PicoRow.item(activity.getString(R.string.pico_list_later, size - end), "", () -> {
                from = later;
                show();
            }));
        }
    }

    // ---- 움직이기 ----

    private void go(Tab t, String f, String d) {
        tab = t;
        folder = f;
        usbDoc = d;
        from = -1;
        show();
    }

    private void open(Uri uri, String name, boolean photo, String f, String[] usb) {
        Intent i = new Intent(activity, PlayerActivity.class);
        i.setData(uri);
        i.putExtra(PlayerActivity.EXTRA_TITLE, name);
        if (usb != null) {
            i.putExtra(PlayerActivity.EXTRA_USB_TREE, usb[0]);
            i.putExtra(PlayerActivity.EXTRA_USB_DOC, usb[1]);
        } else if (f != null && UsbIndex.isUsb(f) && UsbIndex.tree() != null) {
            i.putExtra(PlayerActivity.EXTRA_USB_TREE, UsbIndex.tree().toString());
            i.putExtra(PlayerActivity.EXTRA_USB_DOC, UsbIndex.docIdOf(f));
        } else if (photo && f != null) {
            i.putExtra(PlayerActivity.EXTRA_FOLDER, f);
        }
        if (photo) i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
        remote.open(i);
        // 사진은 같은 화면에서 넘어가니 표시만 고친다. 영상은 화면이 새로 만들어진다.
        if (photo && remote.isPhoto()) {
            from = -1;
            show();
        }
    }

    private List<PicoButton> tabs() {
        List<PicoButton> out = new ArrayList<>();
        out.add(tab(Tab.VIDEOS, com.nauty.p3d.home.R.string.home_videos,
                com.nauty.p3d.home.R.drawable.home_film, com.nauty.p3d.home.R.drawable.home_film_on));
        out.add(tab(Tab.PHOTOS, com.nauty.p3d.home.R.string.home_photos,
                com.nauty.p3d.home.R.drawable.home_picture, com.nauty.p3d.home.R.drawable.home_picture_on));
        out.add(tab(Tab.ONLINE, com.nauty.p3d.home.R.string.home_online,
                com.nauty.p3d.home.R.drawable.home_globe, com.nauty.p3d.home.R.drawable.home_globe));
        out.add(tab(Tab.STORAGE, com.nauty.p3d.home.R.string.home_storage,
                com.nauty.p3d.home.R.drawable.home_folder, com.nauty.p3d.home.R.drawable.home_folder_on));
        return out;
    }

    private PicoButton tab(Tab t, int label, int icon, int iconOn) {
        boolean on = t == tab;
        return new PicoButton(on ? iconOn : icon, text(label), true, () -> {
            if (t == tab && folder == null && usbDoc == null) return;
            go(t, null, null);
        }, on);
    }

    private String text(int id) {
        return activity.getString(id);
    }
}
