package com.nauty.p3d;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.ComponentActivity;

import com.nautymac.picostereo.PicoHost;

/**
 * PICO 판: 재생 화면은 PICO 의 창(WindowContainer) 안에 뜨고, 입체 그림도 그 창 안에 나온다
 * ({@link PicoHost}). 전에는 재생 화면이 평범한 창이라 입체 화면 창을 따로 띄우고 재생 창은
 * 뒤로 숨겼는데, PICO OS 는 작업 목록을 연 뒤 숨긴 창을 마지막 그림 그대로 다시 내놓았다.
 *
 * 보는 동안 창은 이것 하나다: 목록 창은 닫고, 재생 화면이 끝나면 목록 창을 다시 연다. 목록은
 * 보던 폴더를 기억해 두었다가 그 자리에서 열린다 (MainActivity.restorePlace). 웹 영상이 목록
 * 창 안에서 재생되는 것, Lumelight 의 스트림과 같은 모양이다.
 */
public abstract class PlayerBase extends ComponentActivity {

    /**
     * onCreate 맨 앞, super.onCreate 보다 먼저. true 면 이 인스턴스는 PICO 의 창으로 다시 열어
     * 달라고만 하고 끝나야 한다.
     *
     * 다른 앱이 읽기 권한을 붙여 넘겨준 파일은 넘기지 않는다: 그 권한은 이 인스턴스에 붙어 있어서
     * 다시 연 쪽은 파일을 못 읽는다. 그때는 전처럼 창을 따로 쓴다.
     */
    boolean passOnToOwnWindow() {
        Intent intent = getIntent();
        if (intent != null && (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0) {
            return false;
        }
        // 재생 창이 이미 떠 있으면 그 창에 새 영상을 넘긴다. PICO OS 에 창을 다시 청하면 OS 가
        // 떠 있던 화면을 바꿔 끼운 뒤 창을 닫아 버렸다 (에뮬레이터에서 확인).
        ComponentActivity open = PicoHost.current();
        if (open instanceof PlayerBase && open != this) {
            open.setIntent(PicoHost.asHosted(intent));
            open.recreate();
            try {
                getSystemService(android.app.ActivityManager.class).moveTaskToFront(open.getTaskId(), 0);
            } catch (RuntimeException ignored) {
                // 앞으로 못 가져와도 그 창은 이미 보이는 자리에 있다.
            }
            return true;
        }
        return PicoHost.passOn(this);
    }

    /** setContentView 대신. false 면 평범한 창이니 setContentView 를 쓴다. */
    boolean showInOwnWindow(View root) {
        if (!PicoHost.setContent(this, root)) return false;
        // 목록 창은 비켜난다. 재생 화면이 끝나면 다시 열린다 (onDestroy).
        MainActivity list = MainActivity.alive();
        if (list != null) list.finish();
        return true;
    }

    /** 목록 창을 다시 열 때 함께 넘길 것 (goHome). */
    private Bundle homeExtras;

    /** 재생을 끝내고 목록 창으로: 그 창의 탭(HomeView.Tab 이름)과 바로 열 웹 주소. */
    void goHome(String tab, String page) {
        homeExtras = new Bundle();
        if (tab != null) homeExtras.putString(MainActivity.EXTRA_HOME_TAB, tab);
        if (page != null) homeExtras.putString(MainActivity.EXTRA_HOME_PAGE, page);
        finish();
    }

    /** 다른 영상을 이 화면에서 연다: 창은 그대로, 화면만 새로 만든다. */
    void playInPlace(Intent intent) {
        if (inOwnWindow()) {
            setIntent(PicoHost.asHosted(intent));
            recreate();
            return;
        }
        startActivity(intent);
        finish();
    }

    /** 이 화면이 PICO 의 창 안에 떠 있다. */
    boolean inOwnWindow() {
        return PicoHost.isHosted(this);
    }

    /**
     * 이미 떠 있는 재생 창에 다른 영상이 들어왔다. PICO OS 는 그 창을 새로 만들지 않고 이
     * 인스턴스에 넘기므로, 새 영상으로 화면을 처음부터 다시 만든다.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!inOwnWindow()) return;
        setIntent(PicoHost.unwrap(intent));
        recreate();
    }

    @Override
    protected void onDestroy() {
        // 다른 영상으로 바뀌며 다시 만들어지는 것이 아니라 정말 끝나는 것이면 목록으로 돌아간다.
        // 뒤로·"목록"·재생 창을 닫기·열 수 없는 파일 모두 여기로 온다.
        boolean backToList = inOwnWindow() && isFinishing() && !isChangingConfigurations()
                && MainActivity.alive() == null;
        PicoHost.release(this);
        super.onDestroy();
        if (backToList) {
            Intent list = new Intent(getApplicationContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (homeExtras != null) list.putExtras(homeExtras);
            getApplicationContext().startActivity(list);
        }
    }
}
