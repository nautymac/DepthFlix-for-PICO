package com.nauty.p3d.gl;

import android.opengl.GLES20;
import android.opengl.GLES30;

/** 좌/우 뷰를 나란히(SBS) 담는 오프스크린 타깃. */
public class Fbo {
    private int fbo, tex, rbo;
    public int width, height;

    /** 채널마다 16비트 부동소수: HDR 은 1.0 을 넘고, 어두운 쪽이 8비트로는 계단진다. */
    public final boolean floats;

    public Fbo(int w, int h) { this(w, h, false); }

    /** @param floats GLES 3 컨텍스트에서만. 이 기기가 못 그리면 예외 */
    public Fbo(int w, int h, boolean floats) {
        width = w; height = h;
        this.floats = floats;
        int[] a = new int[1];

        GLES20.glGenTextures(1, a, 0);  tex = a[0];
        GLES20.glGenFramebuffers(1, a, 0); fbo = a[0];
        GLES20.glGenRenderbuffers(1, a, 0); rbo = a[0];

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        // 8비트/채널. 원래 RGB565 였는데 그러면 8비트 원본이 여기서 65,536색으로 깎여
        // 그라데이션 밴딩과 미묘한 색 차이가 났다. 메모리는 2배지만 이 기기들엔 문제없다.
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, floats ? GLES30.GL_RGBA16F : GLES20.GL_RGBA, w, h, 0,
                GLES20.GL_RGBA, floats ? GLES30.GL_HALF_FLOAT : GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameterf(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, rbo);
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h);
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0);

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, tex, 0);
        GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT,
                GLES20.GL_RENDERBUFFER, rbo);

        int st = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        if (st != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            release();
            throw new RuntimeException("FBO 불완전: 0x" + Integer.toHexString(st));
        }
    }

    public void bind()   { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo); }
    public void unbind() { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); }
    public int  texture(){ return tex; }

    public void release() {
        GLES20.glDeleteFramebuffers(1, new int[]{fbo}, 0);
        GLES20.glDeleteRenderbuffers(1, new int[]{rbo}, 0);
        GLES20.glDeleteTextures(1, new int[]{tex}, 0);
        fbo = tex = rbo = 0;
    }
}
