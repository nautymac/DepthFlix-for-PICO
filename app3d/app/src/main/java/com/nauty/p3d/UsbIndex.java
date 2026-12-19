package com.nauty.p3d;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Log;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 허락받은 USB 드라이브를 하위 폴더까지 훑어, 영상·사진이 든 폴더를 알아 둔다.
 *
 * 왜 있나. RedMagic 같은 기기는 안드로이드가 USB 를 색인해서 그 안의 영상·사진이 보통
 * 목록({@link MediaLibrary})에 저절로 나온다. PICO OS 는 USB 를 앱에도 색인에도 보이지 않게
 * 붙이므로(UsbLibrary 주석) 같은 목록이 되려면 앱이 직접 훑어야 한다.
 *
 * 여기서 나온 폴더는 "usb:2CB8-C259:Movies/3D" 같은 이름으로 기기 폴더와 섞여 다닌다.
 * 화면이 다시 만들어져도 다시 훑지 않도록 앱에 하나만 둔다. 부르는 것은 UI 스레드에서.
 */
final class UsbIndex {

    /** 이 이름으로 시작하는 폴더는 USB 의 것이다. 뒤는 문서 ID("볼륨:경로"). */
    private static final String PREFIX = "usb:";

    /** 이만큼 지났으면 돌아왔을 때 뒤에서 다시 훑는다. 그동안은 전의 것을 보여준다. */
    private static final long FRESH_MS = 10 * 60 * 1000;
    /** 훑는 동안 새로 찾은 것을 알리는 간격. 너무 잦으면 고르려던 줄이 밀린다. */
    private static final long TELL_MS = 1200;
    private static final int MAX_DEPTH = 12;
    private static final int MAX_FILES = 50_000;

    /** 영상이나 사진이 든 폴더 하나. */
    private static final class Dir {
        final String docId;
        final List<UsbLibrary.Entry> videos = new ArrayList<>(), photos = new ArrayList<>();
        Dir(String docId) { this.docId = docId; }
        List<UsbLibrary.Entry> of(MediaLibrary.Kind k) {
            return k == MediaLibrary.Kind.VIDEO ? videos : photos;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Uri tree;
    private static volatile List<Dir> dirs = Collections.emptyList();
    private static long doneAt;                 // 0: 아직 끝까지 훑지 못했다
    private static Scan running;
    private static Runnable listener;

    private UsbIndex() {}

    /** 찾은 것이 늘거나 다 훑었을 때 부른다. null 이면 그만. */
    static void listen(Runnable r) { listener = r; }

    /**
     * 지금 꽂힌 드라이브에 맞춘다: 새 드라이브면 훑기 시작하고, 뽑혔으면 비운다.
     * 목록을 그리기 전마다 불러도 된다.
     */
    static void update(Context c) {
        String volume = UsbLibrary.mountedVolume(c);
        Uri now = volume == null || systemIndexes(c, volume) ? null : UsbLibrary.treeFor(c, volume);
        if (now == null) {
            stop();
            if (volume == null) askedVolume = null;
            tree = null;
            dirs = Collections.emptyList();
            doneAt = 0;
            return;
        }
        if (!now.equals(tree)) {
            stop();
            tree = now;
            dirs = Collections.emptyList();
            doneAt = 0;
        }
        boolean fresh = doneAt != 0 && SystemClock.elapsedRealtime() - doneAt < FRESH_MS;
        if (running == null && !fresh) {
            running = new Scan(c.getApplicationContext(), now, doneAt != 0);
            new Thread(running, "usb-index").start();
        }
    }

    /** 훑기를 멈춘다. 드라이브를 해제하려는데 읽고 있으면 안 된다. */
    static void stop() {
        if (running != null) running.cancelled = true;
        running = null;
    }

    /** 마지막으로 물어본 드라이브, 그 답, 물어본 때. */
    private static String askedVolume;
    private static boolean askedAnswer;
    private static long askedAt;
    /** "색인하지 않는다" 는 답은 이만큼 지나면 다시 물어본다. 색인이 늦게 시작되는 기기가 있다. */
    private static final long ASK_AGAIN_MS = 30_000;

    /**
     * 이 드라이브를 안드로이드가 스스로 색인하는가. 그러면 보통 목록에 이미 나온다.
     *
     * MediaStore.getExternalVolumeNames 로는 알 수 없다: PICO OS 에서 거기에는 이름이 있지만
     * 정작 조회하면 그런 볼륨이 없다고 한다 (Space Pro 에서 확인). 그래서 조회해 본다.
     *
     * 조회가 된다는 것만으로도 알 수 없다. Space Pro 에서 USB 의 영상을 한 번 틀고 나면
     * 그 볼륨 이름으로 조회가 되기 시작하는데(빈 목록이 온다), 색인은 여전히 하지 않는다
     * (ModernMediaScanner 가 /mnt/media_rw 경로를 거절한다). 그때 "색인한다" 고 믿고 훑기를
     * 그만둬서 USB 의 사진·영상이 목록에서 통째로 사라졌다. 그래서 실제로 든 것이 있는지를 본다.
     */
    private static boolean systemIndexes(Context c, String volume) {
        if (Build.VERSION.SDK_INT < 29) return false;
        long now = SystemClock.elapsedRealtime();
        if (volume.equals(askedVolume) && (askedAnswer || now - askedAt < ASK_AGAIN_MS)) {
            return askedAnswer;
        }
        boolean was = askedAnswer, same = volume.equals(askedVolume);
        askedVolume = volume;
        askedAt = now;
        String name = volume.toLowerCase(Locale.US);
        askedAnswer = holds(c, MediaStore.Video.Media.getContentUri(name))
                || holds(c, MediaStore.Images.Media.getContentUri(name));
        if (!same || was != askedAnswer) {
            Log.i("DepthFlix", "usb " + volume
                    + (askedAnswer ? ": indexed by Android" : ": we look through it"));
        }
        return askedAnswer;
    }

    /** 이 목록에 하나라도 들어 있는가. 없는 볼륨이면 조회가 예외를 낸다. */
    private static boolean holds(Context c, Uri list) {
        try (Cursor q = c.getContentResolver().query(list,
                new String[]{MediaStore.MediaColumns._ID}, null, null, null)) {
            return q != null && q.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean scanning() { return running != null && doneAt == 0; }

    /** 허락받은 드라이브를 이 목록이 맡고 있는가. */
    static boolean active() { return tree != null; }

    static Uri tree() { return tree; }

    // ------------------------------------------------------------- 폴더 이름

    static boolean isUsb(String folder) { return folder != null && folder.startsWith(PREFIX); }

    static String folderOf(String docId) { return PREFIX + docId; }

    static String docIdOf(String folder) { return folder.substring(PREFIX.length()); }

    /** "usb:2CB8-C259:Movies/3D" -> "USB/Movies/3D" */
    static String shortPath(Context c, String folder) {
        String id = docIdOf(folder);
        String path = id.substring(id.indexOf(':') + 1);
        String usb = c.getString(R.string.usb_root);
        return path.isEmpty() ? usb : usb + "/" + path;
    }

    // ------------------------------------------------------------- 찾은 것

    static List<MediaLibrary.Folder> folders(MediaLibrary.Kind kind, java.util.Set<String> pinned) {
        List<MediaLibrary.Folder> out = new ArrayList<>();
        for (Dir d : dirs) {
            int n = d.of(kind).size();
            String name = folderOf(d.docId);
            if (n > 0) out.add(new MediaLibrary.Folder(name, n, pinned.contains(name)));
        }
        return out;
    }

    static List<MediaLibrary.Item> items(MediaLibrary.Kind kind, String folder) {
        List<MediaLibrary.Item> out = new ArrayList<>();
        String id = docIdOf(folder);
        for (Dir d : dirs) {
            if (!d.docId.equals(id)) continue;
            for (UsbLibrary.Entry e : d.of(kind)) out.add(new MediaLibrary.Item(e.uri, e.name, folder));
        }
        return out;
    }

    /** 드라이브 전체의 이 종류 파일. */
    static List<MediaLibrary.Item> everything(MediaLibrary.Kind kind) {
        List<MediaLibrary.Item> out = new ArrayList<>();
        for (Dir d : dirs) {
            for (UsbLibrary.Entry e : d.of(kind)) {
                out.add(new MediaLibrary.Item(e.uri, e.name, folderOf(d.docId)));
            }
        }
        return out;
    }

    /** 이 폴더나 그 아래 어딘가에 볼 것이 있는가. 둘러볼 때 빈 폴더를 숨기는 데 쓴다. */
    static boolean hasMedia(String docId) {
        String under = docId.endsWith(":") ? docId : docId + "/";
        for (Dir d : dirs) {
            if (d.docId.equals(docId) || d.docId.startsWith(under)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------- 훑기

    private static final class Scan implements Runnable {
        private final Context c;
        private final Uri root;
        /** 전에 훑은 것이 있다: 다 끝난 뒤에 한 번에 바꾼다. */
        private final boolean quiet;
        volatile boolean cancelled;

        Scan(Context c, Uri root, boolean quiet) { this.c = c; this.root = root; this.quiet = quiet; }

        @Override public void run() {
            long began = SystemClock.elapsedRealtime(), told = began;
            final List<Dir> found = new ArrayList<>();
            int files = 0, visited = 0;
            ArrayDeque<String[]> next = new ArrayDeque<>();          // {문서 ID, 깊이}
            next.add(new String[]{UsbLibrary.rootDocId(root), "0"});
            while (!next.isEmpty() && !cancelled && files < MAX_FILES) {
                String[] at = next.poll();
                int depth = Integer.parseInt(at[1]);
                List<UsbLibrary.Entry> in = UsbLibrary.children(c, root, at[0]);
                visited++;
                if (hidden(at[0])) continue;
                Dir d = new Dir(at[0]);
                for (UsbLibrary.Entry e : in) {
                    if (e.dir) {
                        if (depth < MAX_DEPTH && !skip(e.name)) {
                            next.add(new String[]{e.docId, String.valueOf(depth + 1)});
                        }
                    } else {
                        (e.photo ? d.photos : d.videos).add(e);
                        files++;
                    }
                }
                if (d.videos.isEmpty() && d.photos.isEmpty()) continue;
                found.add(d);
                long now = SystemClock.elapsedRealtime();
                if (!quiet && now - told > TELL_MS) {
                    told = now;
                    publish(sorted(found), false);
                }
            }
            if (cancelled) return;
            Log.i("DepthFlix", "usb index: " + visited + " folders, " + found.size()
                    + " with media, " + files + " files, "
                    + (SystemClock.elapsedRealtime() - began) + " ms");
            publish(sorted(found), true);
        }

        /** .nomedia 는 "목록에 넣지 말라"는 표시다. 안드로이드의 색인과 똑같이 따른다. */
        private boolean hidden(String docId) {
            String id = docId.endsWith(":") ? docId + ".nomedia" : docId + "/.nomedia";
            Cursor q = null;
            try {
                q = c.getContentResolver().query(
                        DocumentsContract.buildDocumentUriUsingTree(root, id),
                        new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null);
                return q != null && q.moveToFirst();
            } catch (Exception e) {
                return false;       // 그런 파일이 없다
            } finally {
                if (q != null) q.close();
            }
        }

        private void publish(final List<Dir> list, final boolean last) {
            MAIN.post(() -> {
                if (cancelled || running != this) return;
                dirs = list;
                if (last) {
                    doneAt = SystemClock.elapsedRealtime();
                    running = null;
                }
                if (listener != null) listener.run();
            });
        }
    }

    /** 앱 데이터와 윈도우·안드로이드가 만드는 폴더. 여기의 그림은 사용자의 것이 아니다. */
    private static boolean skip(String name) {
        return name.startsWith("$") || name.startsWith("FOUND.") || name.equalsIgnoreCase("Android")
                || name.equalsIgnoreCase("LOST.DIR") || name.equalsIgnoreCase("System Volume Information");
    }

    private static List<Dir> sorted(List<Dir> found) {
        List<Dir> out = new ArrayList<>(found);
        Collections.sort(out, (a, b) -> a.docId.compareToIgnoreCase(b.docId));
        return out;
    }
}
