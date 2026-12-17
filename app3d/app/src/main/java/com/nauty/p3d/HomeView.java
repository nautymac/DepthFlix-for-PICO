package com.nauty.p3d;

import android.net.Uri;

import java.util.List;

/**
 * 헤드셋의 첫 화면. 무엇을 보여줄지는 {@link MainActivity} 가 정하고, 어떻게 보이는지는 그 기기의
 * 것({@link HomeBase#homeView})이 맡는다. 태블릿에는 없다 — 거기서는 MainActivity 가 직접 그린다.
 */
interface HomeView {

    /** 창 위의 탭. */
    enum Tab { VIDEOS, PHOTOS, ONLINE, STORAGE }

    /** 폴더나 파일 하나. */
    final class Row {
        /** 다른 것과, 그리고 다음에 다시 읽었을 때의 자기 자신을 알아보는 이름. */
        String key;
        String title;
        String detail = "";
        boolean folder;
        boolean photo;
        /** 고정 별. null 이면 없다. */
        Boolean pinned;
        /** 미리보기를 뜰 파일. 폴더는 null 이고 {@link #coverOf} 를 쓴다. */
        Uri image;
        /** 폴더의 경로: 그 안의 첫 파일로 표지를 만든다. */
        String coverOf;
        /** 두 눈 그림이 한 장에 든 파일은 한쪽 눈만 잘라 보여준다. */
        SourceFormat format;
    }

    /** 이어보기 하나. */
    final class Recent {
        Recents.Entry entry;
        Row row;
        /** 0~1, 없으면 음수. */
        float progress = -1f;
        /** 지금 열 수 있는가 (USB 가 꽂혀 있는가). */
        boolean ready;
    }

    /** 채워 넣는 칸 하나. */
    final class Field {
        final String hint, value;
        final boolean secret, address;

        Field(String hint, String value, boolean secret, boolean address) {
            this.hint = hint;
            this.value = value == null ? "" : value;
            this.secret = secret;
            this.address = address;
        }
    }

    interface Choice { void onChosen(int index); }

    interface Answer { void onAnswered(String[] values, boolean checked); }

    /** 사용자가 고른 것. 전부 메인 스레드. */
    interface Listener {
        void onTab(Tab tab);
        void onOpen(int index);
        void onPin(int index);
        void onHomeBack();
        void onRecent(int index);
        void onForgetRecent(int index);
        void onPlayLink();
        void onShares();
        void onMediaServers();
        void onDrive();
        void onEjectDrive();
    }

    void showTab(Tab tab);

    /** 지금 있는 곳. insideDrive 면 저장소 탭이 USB 의 폴더를 보여준다. */
    void showPlace(String title, String detail, boolean canGoBack, boolean insideDrive);

    /** samePlace 면 보던 자리를 지킨다. */
    void showRows(List<Row> rows, String emptyText, boolean samePlace);

    /** 이 줄이 화면에 없으면 보이는 곳으로 옮긴다. */
    void bringIntoView(int row);

    void showRecents(List<Recent> recents);

    void showDrive(boolean attached);

    /** 온라인 탭의 브라우저로 연다. */
    void openPage(String address);

    void say(String text);

    void choose(String title, String[] items, Choice c);

    /** 칸을 채우거나(fields), 스위치를 정하거나(label), 그냥 그러라고 하거나. */
    void ask(String title, String message, Field[] fields, String label, boolean on, String ok, Answer a);

    /** 뒤로 가기를 화면이 처리했으면 true (웹 페이지, 열린 물음). */
    boolean handleBack();
}
