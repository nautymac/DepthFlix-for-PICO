package com.nauty.p3d;

import android.app.Application;

import com.nauty.p3d.home.PicoHome;

/** PICO 판: 프로세스가 시작될 때 헤드셋의 창들(첫 화면, 입체 화면)을 PICO OS 에 등록한다. */
public class PicoApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        PicoHome.install(this);
        PicoActions.register(this);
    }
}
