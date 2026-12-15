package com.nauty.p3d.net;

import android.content.Context;

import java.io.IOException;

/**
 * 화면에 이유를 보여 줄 네트워크 오류. 문구를 글이 아니라 문자열 자원으로 들고 있어서,
 * 보여 주는 쪽이 앱 언어에 맞춰 꺼낸다.
 */
public class NetException extends IOException {

    private final int text;
    private final Object[] args;

    public NetException(int text, Throwable cause, Object... args) {
        super("NetException", cause);
        this.text = text;
        this.args = args;
    }

    /** 어떤 오류든 사람에게 보일 이유 한 줄. */
    public static String reason(Context context, Throwable e) {
        if (e instanceof NetException) {
            NetException net = (NetException) e;
            return context.getString(net.text, net.args);
        }
        return String.valueOf(e.getMessage());
    }
}
