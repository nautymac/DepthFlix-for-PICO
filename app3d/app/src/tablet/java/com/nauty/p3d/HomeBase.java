package com.nauty.p3d;

import android.app.Activity;

/** 태블릿 판: 첫 화면은 평범한 액티비티이고 {@link MainActivity} 가 직접 그린다. */
public abstract class HomeBase extends Activity {

    HomeView homeView(HomeView.Listener listener) { return null; }
}
