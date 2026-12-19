package com.nauty.p3d;

import android.app.Activity;
import android.view.View;

/** 태블릿 판: 재생 화면은 평범한 액티비티이고 그림도 그 화면에 그린다. */
public abstract class PlayerBase extends Activity {
    boolean passOnToOwnWindow() { return false; }

    boolean showInOwnWindow(View root) { return false; }

    boolean inOwnWindow() { return false; }

    void goHome(String tab, String page) {
        android.content.Intent list = new android.content.Intent(this, MainActivity.class);
        if (tab != null) list.putExtra(MainActivity.EXTRA_HOME_TAB, tab);
        if (page != null) list.putExtra(MainActivity.EXTRA_HOME_PAGE, page);
        startActivity(list);
        finish();
    }

    void playInPlace(android.content.Intent intent) {
        startActivity(intent);
        finish();
    }
}
