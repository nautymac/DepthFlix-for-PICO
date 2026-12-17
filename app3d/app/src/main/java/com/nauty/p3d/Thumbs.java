package com.nauty.p3d;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.util.Size;

/** 목록의 미리보기. 배경 스레드에서 부른다. */
final class Thumbs {

    private static final int THUMB_W = 480, THUMB_H = 270;

    private Thumbs() {}

    /** 파일의 미리보기나 폴더의 첫 파일 것. 못 뜨면 null. */
    static Bitmap load(Context c, HomeView.Row row) {
        if (Build.VERSION.SDK_INT < 29) return null;
        Uri uri = row.image;
        SourceFormat format = row.format;
        if (uri == null) {
            if (row.coverOf == null) return null;
            MediaLibrary.Item first = MediaLibrary.firstIn(c,
                    row.photo ? MediaLibrary.Kind.IMAGE : MediaLibrary.Kind.VIDEO, row.coverOf);
            if (first == null) return null;
            uri = first.uri;
            format = SourceFormat.fromName(first.name);
        }
        try {
            return oneEye(c.getContentResolver().loadThumbnail(uri, new Size(THUMB_W, THUMB_H), null), format);
        } catch (Exception e) {
            return null;
        }
    }

    /** 좌우·상하 3D 파일의 미리보기는 두 그림이 나란하다. 왼쪽 눈 것만 남기고 눌린 것을 편다. */
    private static Bitmap oneEye(Bitmap b, SourceFormat f) {
        if (f == null) f = SourceFormat.fromAspect(b.getWidth(), b.getHeight());
        if (f == null || f == SourceFormat.MONO_2D) return b;
        int w = f.isSbs() ? b.getWidth() / 2 : b.getWidth();
        int h = f.isTb() ? b.getHeight() / 2 : b.getHeight();
        if (w < 2 || h < 2) return b;
        Bitmap eye = Bitmap.createBitmap(b, 0, 0, w, h);
        if (f == SourceFormat.SBS_HALF) return Bitmap.createScaledBitmap(eye, w * 2, h, true);
        if (f == SourceFormat.TB_HALF) return Bitmap.createScaledBitmap(eye, w, h * 2, true);
        return eye;
    }
}
