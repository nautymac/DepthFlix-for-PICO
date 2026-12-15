package com.nauty.p3d.panel;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.SystemClock;

/**
 * 안드로이드의 미디어 세션: 재생·일시정지·이동을 앱 밖에서 시킬 수 있게 한다.
 *
 * PICO 의 비서(두오바오)가 다른 앱을 재생·일시정지시키는 길이 이것이다. 비서 설정의 "조작할 수
 * 있는 앱" 목록은 PICO 가 정한 것만 들어가지만, 이 길은 세션을 내놓은 앱이면 된다. 블루투스
 * 이어폰의 버튼도 이리로 온다.
 *
 * 제목에는 앱 이름만 적는다. 세션의 정보는 다른 앱(비서 포함)이 읽을 수 있다.
 */
final class PicoMediaSession {

    private final MediaSession session;
    private final PlayerRemote remote;
    private boolean playing;
    private long duration = -1, at, when;

    PicoMediaSession(Context c, PlayerRemote r) {
        remote = r;
        session = new MediaSession(c, "DepthFlix");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay()  { if (!remote.isPlaying()) remote.togglePlay(); }
            @Override public void onPause() { if (remote.isPlaying()) remote.togglePlay(); }
            @Override public void onStop()  { onPause(); }
            @Override public void onSeekTo(long ms)  { remote.seekTo(ms); }
            @Override public void onFastForward()    { remote.skip(30_000L); }
            @Override public void onRewind()         { remote.skip(-30_000L); }
        });
        session.setActive(true);
    }

    /** 재생 중 계속 불린다. 안드로이드가 스스로 셈할 수 있는 만큼은 알리지 않는다. */
    void update(long position, long length) {
        boolean now = remote.isPlaying();
        long t = SystemClock.elapsedRealtime();
        long expected = playing ? at + (t - when) : at;
        if (length != duration) {
            duration = length;
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "DepthFlix")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, length).build());
        } else if (now == playing && when != 0 && Math.abs(position - expected) < 1500) {
            return;
        }
        playing = now;
        at = position;
        when = t;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_FAST_FORWARD
                        | PlaybackState.ACTION_REWIND)
                .setState(now ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position, now ? 1f : 0f).build());
    }

    void release() { session.release(); }
}
