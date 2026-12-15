package com.nauty.p3d;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.nauty.p3d.panel.PicoBackend;
import com.nauty.p3d.panel.PlayerRemote;
import com.nautymac.picostereo.PicoAssistant;
import com.nautymac.picostereo.PicoAssistant.Refusal;
import com.nautymac.picostereo.PicoScreen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 헤드셋의 비서(두오바오)가 말로 시킬 수 있는 일들. 목록과 설명은 src/pico/assistant.json 에 있고,
 * 여기서는 이름마다 하는 일을 붙인다. 전부 화면의 버튼으로도 할 수 있는 일이다 — 지우기는 일부러
 * 넣지 않았다.
 *
 * 답은 비서 회사의 서버로 간다. 무엇을 보는지(파일 이름)는 말하지 않는다.
 */
final class PicoActions {

    private static final List<String> SHAPES =
            Arrays.asList("auto", "zoom", "stretch", "16:9", "2.40:1", "1.85:1", "4:3");

    private PicoActions() {}

    static void register(final Context c) {
        PicoAssistant.register("play", a -> {
            PlayerRemote r = video();
            if (!r.isPlaying()) r.togglePlay();
            return "Playing.";
        });
        PicoAssistant.register("pause", a -> {
            PlayerRemote r = video();
            if (r.isPlaying()) r.togglePlay();
            return "Paused.";
        });
        PicoAssistant.register("seek_by", a -> {
            video().skip(Math.round(number(a, "seconds") * 1000));
            return "Done.";
        });
        PicoAssistant.register("seek_to", a -> {
            PlayerRemote r = video();
            long at = Math.round(number(a, "seconds") * 1000);
            if (at < 0 || (r.duration() > 0 && at >= r.duration())) {
                throw new Refusal("The video is " + r.duration() / 1000 + " seconds long.");
            }
            r.seekTo(at);
            return "Done.";
        });
        PicoAssistant.register("next_photo", a -> { photo().skip(30_000L); return "Done."; });
        PicoAssistant.register("previous_photo", a -> { photo().skip(-30_000L); return "Done."; });
        PicoAssistant.register("set_3d", a -> {
            boolean on = a.flag("on", true);
            remote().setThreeD(on);
            return on ? "3D is on." : "3D is off.";
        });
        PicoAssistant.register("set_screen_size", a -> {
            remote();
            PicoScreen s = PicoBackend.activeScreen();
            if (s == null || !s.changeSize(a.text("size"))) throw new Refusal("No such size.");
            return "Done.";
        });
        PicoAssistant.register("set_picture_shape", a -> {
            int at = SHAPES.indexOf(a.text("shape"));
            if (at < 0) throw new Refusal("Choose one of " + SHAPES);
            remote().setAspect(at);
            return "Done.";
        });
        PicoAssistant.register("back_to_list", a -> { remote().backToList(); return "Done."; });
        PicoAssistant.register("continue_watching", a -> {
            List<Recents.Entry> last = Recents.last(c, false);
            if (last.isEmpty()) throw new Refusal("No video was left unfinished.");
            open(c, Recents.playerIntent(c, last.get(0)));
            return "Opening it.";
        });
        PicoAssistant.register("show_list", a -> {
            MainActivity list = MainActivity.alive();
            if (list != null) {
                PlayerRemote r = PicoBackend.activeRemote();
                if (r != null) r.backToList();
                list.show(a.text("kind").equals("photos"));
                return "Done.";
            }
            Intent i = new Intent(c, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_SHOW, a.text("kind").equals("photos") ? "photos" : "videos");
            open(c, i);
            return "Done.";
        });
        PicoAssistant.register("open_by_name", a -> openByName(c, a.text("name"), a.text("kind")));
    }

    private static PlayerRemote remote() throws Refusal {
        PlayerRemote r = PicoBackend.activeRemote();
        if (r == null) throw new Refusal("Nothing is open in DepthFlix. Open a video or photo first.");
        return r;
    }

    private static PlayerRemote video() throws Refusal {
        PlayerRemote r = remote();
        if (r.isPhoto()) throw new Refusal("A photo is open, not a video.");
        return r;
    }

    private static PlayerRemote photo() throws Refusal {
        PlayerRemote r = remote();
        if (!r.isPhoto()) throw new Refusal("A video is open, not a photo.");
        return r;
    }

    private static double number(PicoAssistant.Args a, String name) throws Refusal {
        double v = a.numberOrNaN(name);
        if (Double.isNaN(v)) throw new Refusal("How many " + name + "?");
        return v;
    }

    private static void open(Context c, Intent i) throws Refusal {
        MainActivity list = MainActivity.alive();
        PicoAssistant.open(list != null ? list : c, i);
    }

    private static String openByName(Context c, String name, String only) throws Refusal {
        String[] words = name.toLowerCase(Locale.ROOT).trim().split("[\\s_.\\-]+");
        if (name.trim().isEmpty()) throw new Refusal("Which file?");
        UsbIndex.update(c);
        for (MediaLibrary.Kind k : MediaLibrary.Kind.values()) {
            if (only.equals("photos") && k == MediaLibrary.Kind.VIDEO) continue;
            if (only.equals("videos") && k == MediaLibrary.Kind.IMAGE) continue;
            List<MediaLibrary.Item> all = new ArrayList<>(UsbIndex.everything(k));
            all.addAll(MediaLibrary.list(c, k, null));
            MediaLibrary.Item best = null;
            int found = 0;
            for (MediaLibrary.Item it : all) {
                String n = it.name.toLowerCase(Locale.ROOT);
                boolean hit = true;
                for (String w : words) if (!n.contains(w)) { hit = false; break; }
                if (!hit) continue;
                found++;
                if (best == null || it.name.length() < best.name.length()) best = it;   // 군더더기가 적은 것
            }
            if (best == null) continue;
            open(c, intentFor(c, best, k == MediaLibrary.Kind.IMAGE));
            return found == 1 ? "Opening it." : "Opening the closest of " + found + " matches.";
        }
        throw new Refusal(UsbIndex.scanning()
                ? "Not found yet; the USB drive is still being looked through. Try again in a moment."
                : "No file with that name was found.");
    }

    private static Intent intentFor(Context c, MediaLibrary.Item it, boolean photo) {
        Intent i = new Intent(c, PlayerActivity.class);
        i.setData(it.uri);
        i.putExtra(PlayerActivity.EXTRA_TITLE, it.name);
        if (photo) i.putExtra(PlayerActivity.EXTRA_PHOTO, true);
        Uri usb = UsbIndex.tree();
        if (UsbIndex.isUsb(it.folder) && usb != null) {
            i.putExtra(PlayerActivity.EXTRA_USB_TREE, usb.toString());
            i.putExtra(PlayerActivity.EXTRA_USB_DOC, UsbIndex.docIdOf(it.folder));
        } else if (photo) {
            i.putExtra(PlayerActivity.EXTRA_FOLDER, it.folder);
        }
        return i;
    }
}
