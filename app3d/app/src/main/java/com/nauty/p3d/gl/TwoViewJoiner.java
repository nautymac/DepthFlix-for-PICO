package com.nauty.p3d.gl;

import android.annotation.TargetApi;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 공간 비디오(MV-HEVC)의 두 눈을 좌우로 나란히 붙여 원래의 영상 입력면에 그린다.
 *
 * 디코더와 Stereo3DView 사이에 낀다. 디코더는 두 그림을 버퍼 하나에 담아 내는데(two_views.c)
 * SurfaceTexture 로 받으면 첫째만 보인다. 여기서 받아 SBS 한 장으로 만들어 넘기면 그 뒤로는
 * 보통의 full SBS 영상과 같다.
 */
@TargetApi(29)
public final class TwoViewJoiner {

    private static final String VERT =
            "attribute vec2 aPos; uniform vec4 uCrop; varying vec2 vTex;\n"
            + "void main() { gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "  vTex = uCrop.xy + vec2(0.5 + 0.5 * aPos.x, 0.5 - 0.5 * aPos.y) * uCrop.zw; }\n";
    private static final String FRAG =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision highp float; varying vec2 vTex; uniform samplerExternalOES sTexture;\n"
            + "void main() { gl_FragColor = texture2D(sTexture, vTex); }\n";

    private static final int MAX_IMAGES = 3;
    private static final boolean AVAILABLE = Build.VERSION.SDK_INT >= 29 && load();

    private final Surface out;
    private final int width, height;
    private final boolean tenBit, upsideDown;
    private final HandlerThread thread = new HandlerThread("two-views");
    private final Handler handler;
    private final ImageReader reader;

    private EGLDisplay display;
    private EGLContext context;
    private EGLSurface window;
    private int program, aPos, uCrop;
    private final int[] tex = new int[2];
    private FloatBuffer quad;
    private int views = -1;

    /** 이 기기에서 두 그림을 꺼낼 수 있는가. */
    public static boolean isAvailable() { return AVAILABLE; }

    private static boolean load() {
        try {
            System.loadLibrary("twoviews");
            return nativeInit();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /**
     * @param out        두 눈을 붙인 그림을 받을 면
     * @param outTexture 그 면의 텍스처. 크기를 두 배 폭으로 정해 준다
     * @param width      한쪽 눈의 크기
     * @param tenBit     HDR 처럼 10비트로 넘겨야 하는가
     * @param rotation   화면에 띄울 때 돌릴 각도. 0 과 180 만 있다
     */
    public TwoViewJoiner(Surface out, SurfaceTexture outTexture, int width, int height,
            boolean tenBit, int rotation) {
        this.out = out;
        this.width = width;
        this.height = height;
        this.tenBit = tenBit;
        this.upsideDown = rotation == 180;
        outTexture.setDefaultBufferSize(width * 2, height);
        thread.start();
        handler = new Handler(thread.getLooper());
        final RuntimeException[] error = new RuntimeException[1];
        await(new Runnable() {
            @Override public void run() {
                try { start(); } catch (RuntimeException e) { error[0] = e; stop(); }
            }
        });
        if (error[0] != null) {
            thread.quitSafely();
            throw error[0];
        }
        reader = ImageReader.newInstance(width, height, ImageFormat.PRIVATE, MAX_IMAGES,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) { join(r); }
        }, handler);
    }

    /** 디코더에 줄 면. */
    public Surface getSurface() { return reader.getSurface(); }

    /** 디코더를 놓아준 뒤에 부른다. 돌아오면 원래의 면을 다른 것이 쓸 수 있다. */
    public void release() {
        await(new Runnable() {
            @Override public void run() {
                reader.close();
                stop();
            }
        });
        thread.quitSafely();
    }

    private void await(final Runnable r) {
        final CountDownLatch done = new CountDownLatch(1);
        handler.postAtFrontOfQueue(new Runnable() {
            @Override public void run() { try { r.run(); } finally { done.countDown(); } }
        });
        try {
            done.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // --------------------------------------------------------- two-views 스레드

    private void start() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] n = new int[2];
        EGL14.eglInitialize(display, n, 0, n, 1);
        int bits = tenBit ? 10 : 8;
        int[] want = {
                EGL14.EGL_RED_SIZE, bits, EGL14.EGL_GREEN_SIZE, bits, EGL14.EGL_BLUE_SIZE, bits,
                EGL14.EGL_ALPHA_SIZE, tenBit ? 2 : 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE};
        EGLConfig[] config = new EGLConfig[1];
        if (!EGL14.eglChooseConfig(display, want, 0, config, 0, 1, n, 0) || n[0] == 0) {
            throw new IllegalStateException("EGL 설정 없음");
        }
        context = EGL14.eglCreateContext(display, config[0], EGL14.EGL_NO_CONTEXT,
                new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        window = EGL14.eglCreateWindowSurface(display, config[0], out,
                new int[] {EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(display, window, window, context)) {
            throw new IllegalStateException("EGL 0x" + Integer.toHexString(EGL14.eglGetError()));
        }
        EGL14.eglSwapInterval(display, 0);   // 화면이 멈춰 있어도 여기서 기다리지 않는다
        program = GlUtil.program(VERT, FRAG);
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        uCrop = GLES20.glGetUniformLocation(program, "uCrop");
        quad = GlUtil.floats(new float[] {-1, -1, 1, -1, -1, 1, 1, 1});
        tex[0] = GlUtil.createOesTexture();
        tex[1] = GlUtil.createOesTexture();
    }

    private void stop() {
        if (display == null) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT);
        if (window != null) EGL14.eglDestroySurface(display, window);
        if (context != null) EGL14.eglDestroyContext(display, context);
        EGL14.eglReleaseThread();
        display = null;
    }

    private void join(ImageReader r) {
        Image image = display == null ? null : r.acquireNextImage();
        if (image == null) return;
        try {
            HardwareBuffer buffer = image.getHardwareBuffer();
            if (buffer == null) return;
            waitUntilDecoded(image);
            int found = nativeBind(buffer, tex[0], tex[1]);
            Rect crop = image.getCropRect();
            float w = buffer.getWidth(), h = buffer.getHeight();
            buffer.close();
            if (found != views) {
                views = found;
                Log.i(GlUtil.TAG, "공간 비디오: 그림 " + found + "개, 한쪽 " + width + "x" + height);
            }
            if (found == 0) return;

            GLES20.glUseProgram(program);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
            GLES20.glEnableVertexAttribArray(aPos);
            // 디코더는 16줄 단위로 넉넉히 잡는다. 덧댄 줄이 가장자리에 번지지 않게 반 칸 안쪽까지.
            float x = (crop.left + 0.5f) / w, y = (crop.top + 0.5f) / h;
            float dx = (crop.width() - 1f) / w, dy = (crop.height() - 1f) / h;
            if (upsideDown) GLES20.glUniform4f(uCrop, x + dx, y + dy, -dx, -dy);
            else            GLES20.glUniform4f(uCrop, x, y, dx, dy);
            half(0, tex[0]);
            half(width, tex[1]);
            EGLExt.eglPresentationTimeANDROID(display, window, image.getTimestamp());
            GLES20.glFinish();   // 다 읽고 나서 버퍼를 디코더에 돌려준다
            EGL14.eglSwapBuffers(display, window);
        } finally {
            image.close();
        }
    }

    private void half(int x, int texture) {
        GLES20.glViewport(x, 0, width, height);
        GLES20.glBindTexture(GlUtil.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void waitUntilDecoded(Image image) {
        if (Build.VERSION.SDK_INT < 33) return;
        try (android.hardware.SyncFence fence = image.getFence()) {
            if (fence.isValid()) fence.await(java.time.Duration.ofMillis(100));
        } catch (java.io.IOException e) {
            // 울타리가 없으면 이미 끝난 것이다
        }
    }

    private static native boolean nativeInit();

    private static native int nativeBind(HardwareBuffer buffer, int leftTexture, int rightTexture);
}
