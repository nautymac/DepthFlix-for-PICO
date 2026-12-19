package com.nauty.p3d;

import android.app.Application;

import com.nauty.p3d.home.PicoHome;

/** PICO 판: 프로세스가 시작될 때 헤드셋의 창들(첫 화면, 입체 화면)을 PICO OS 에 등록한다. */
public class PicoApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // 웹 엔진(Gecko)은 페이지마다 프로세스를 따로 띄운다. 거기서는 창을 등록할 일이 없다.
        if (!getPackageName().equals(getProcessName())) return;
        // 재생 화면은 PICO 의 창 안에 뜨고 입체 그림도 그 안에 나온다 (PlayerBase).
        PicoHome.install(this, PlayerActivity.class);
        PicoActions.register(this);
    }
}
