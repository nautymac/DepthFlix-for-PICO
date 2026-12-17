package com.nauty.p3d;

import android.graphics.Bitmap;

import com.nauty.p3d.home.HomeActivity;
import com.nauty.p3d.home.HomeField;
import com.nauty.p3d.home.HomeItem;
import com.nauty.p3d.home.HomeRecent;
import com.nauty.p3d.home.HomeTab;
import com.nauty.p3d.home.HomeUi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** PICO 판: 첫 화면은 PICO 의 부품으로 그린 창이다 (:picohome 모듈). */
public abstract class HomeBase extends HomeActivity {

    HomeView homeView(HomeView.Listener listener) { return new PicoHomeView(this, getHome(), listener); }

    private static final class PicoHomeView implements HomeView, HomeUi.Host {
        private final HomeBase activity;
        private final HomeUi ui;
        private final Listener listener;

        PicoHomeView(HomeBase activity, HomeUi ui, Listener listener) {
            this.activity = activity;
            this.ui = ui;
            this.listener = listener;
            ui.setHost(this);
        }

        private HomeItem item(Row r) {
            boolean stereo = r.format != null && r.format != SourceFormat.MONO_2D;
            return new HomeItem(r.key == null ? r.title : r.key, r.title, r.detail, r.folder, r.photo,
                    r.pinned, stereo ? "3D" : "", r);
        }

        @Override public void showTab(Tab tab) { ui.showTab(HomeTab.valueOf(tab.name())); }

        @Override public void showPlace(String title, String detail, boolean canGoBack, boolean insideDrive) {
            ui.showPlace(title, detail, canGoBack, insideDrive);
        }

        @Override public void showRows(List<Row> rows, String emptyText, boolean samePlace) {
            List<HomeItem> items = new ArrayList<>(rows.size());
            for (Row r : rows) items.add(item(r));
            ui.showItems(items, emptyText, samePlace);
        }

        @Override public void bringIntoView(int row) { ui.showRow(row); }

        @Override public void showRecents(List<Recent> recents) {
            List<HomeRecent> all = new ArrayList<>();
            for (Recent r : recents) all.add(new HomeRecent(item(r.row), r.progress, r.ready));
            ui.showRecents(all);
        }

        @Override public void showDrive(boolean attached) { ui.showDrive(attached); }

        @Override public void openPage(String address) { ui.openPage(address); }

        @Override public void say(String text) { ui.say(text); }

        @Override public void choose(String title, String[] items, Choice c) {
            ui.choose(title, Arrays.asList(items), c::onChosen);
        }

        @Override public void ask(String title, String message, Field[] fields, String label, boolean on,
                                  String ok, Answer a) {
            List<HomeField> all = new ArrayList<>();
            for (Field f : fields) all.add(new HomeField(f.hint, f.value, f.secret, f.address));
            ui.ask(title, message, all, label, on, ok, a::onAnswered);
        }

        @Override public boolean handleBack() { return ui.webBack(); }

        // --- HomeUi.Host ---

        @Override public void onTab(HomeTab tab)          { listener.onTab(Tab.valueOf(tab.name())); }
        @Override public void onOpen(int index)           { listener.onOpen(index); }
        @Override public void onPin(int index)            { listener.onPin(index); }
        @Override public void onBack()                    { listener.onHomeBack(); }
        @Override public void onRecent(int index)         { listener.onRecent(index); }
        @Override public void onForgetRecent(int index)   { listener.onForgetRecent(index); }
        @Override public void onPlayLink()                { listener.onPlayLink(); }
        @Override public void onShares()                  { listener.onShares(); }
        @Override public void onMediaServers()            { listener.onMediaServers(); }
        @Override public void onDrive()                   { listener.onDrive(); }
        @Override public void onEjectDrive()              { listener.onEjectDrive(); }
        @Override public Bitmap picture(Object source)    { return Thumbs.load(activity, (Row) source); }
    }
}
