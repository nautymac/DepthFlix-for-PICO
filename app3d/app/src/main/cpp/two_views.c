// 공간 비디오(MV-HEVC) 디코더가 낸 버퍼 하나에서 두 눈의 그림을 꺼내 텍스처 두 개에 물린다.
//
// 퀄컴 디코더는 두 그림을 버퍼 하나로 낸다. 그대로 쓰면 첫째만 보이므로 눈마다 버퍼를 따로
// 꺼낸다. 첫째가 어느 눈인지는 영상마다 다른데, 기기가 영상에 적힌 것을 읽어 맞춰 준다. 그 함수는 퀄컴이 libnativewindow.so 에 더한 것이라 NDK 헤더에 없다.
// 없는 기기에서는 nativeInit 이 false 를 돌려주고, 그러면 앱은 공간 비디오를 건드리지 않는다.
#include <jni.h>
#include <dlfcn.h>
#include <android/hardware_buffer.h>
#define EGL_EGLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>
#define GL_GLEXT_PROTOTYPES
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>

enum { LEFT = 0, RIGHT = 1 };

static AHardwareBuffer *(*fromJava)(JNIEnv *, jobject);
static void (*releaseBuffer)(AHardwareBuffer *);
static EGLClientBuffer (*clientBuffer)(const AHardwareBuffer *);
/** 한쪽 눈의 버퍼. 돌려받은 것은 releaseBuffer 로 놓아준다. 없으면 NULL. */
static AHardwareBuffer *(*eyeBuffer)(AHardwareBuffer *, uint32_t eye);

JNIEXPORT jboolean JNICALL
Java_com_nauty_p3d_gl_TwoViewJoiner_nativeInit(JNIEnv *env, jclass c) {
    void *lib = dlopen("libnativewindow.so", RTLD_NOW);
    void *android = dlopen("libandroid.so", RTLD_NOW);
    if (!lib || !android) return JNI_FALSE;
    fromJava = dlsym(android, "AHardwareBuffer_fromHardwareBuffer");
    releaseBuffer = dlsym(lib, "AHardwareBuffer_release");
    eyeBuffer = dlsym(lib, "_ZN7android34AHardwareBuffer_getAuxiliaryBufferEP15AHardwareBufferj");
    clientBuffer = (void *) eglGetProcAddress("eglGetNativeClientBufferANDROID");
    return fromJava && releaseBuffer && eyeBuffer && clientBuffer;
}

static int bind(const AHardwareBuffer *buffer, GLuint texture) {
    const EGLint keep[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};
    EGLDisplay display = eglGetCurrentDisplay();
    EGLImageKHR image = eglCreateImageKHR(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID,
                                          clientBuffer(buffer), keep);
    if (image == EGL_NO_IMAGE_KHR) return 0;
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture);
    glEGLImageTargetTexture2DOES(GL_TEXTURE_EXTERNAL_OES, image);
    eglDestroyImageKHR(display, image);   // 텍스처가 계속 붙들고 있다
    return glGetError() == GL_NO_ERROR;
}

static int bindEye(AHardwareBuffer *buffer, uint32_t eye, GLuint texture) {
    AHardwareBuffer *one = eyeBuffer(buffer, eye);
    if (!one) return 0;
    int ok = bind(one, texture);
    releaseBuffer(one);
    return ok;
}

/** @return 물린 그림의 수. 2 = 두 눈, 1 = 두 텍스처에 같은 그림, 0 = 실패 */
JNIEXPORT jint JNICALL
Java_com_nauty_p3d_gl_TwoViewJoiner_nativeBind(JNIEnv *env, jclass c, jobject hardwareBuffer,
                                               jint left, jint right) {
    AHardwareBuffer *buffer = fromJava(env, hardwareBuffer);
    if (bindEye(buffer, LEFT, left) && bindEye(buffer, RIGHT, right)) return 2;
    return bind(buffer, left) && bind(buffer, right);
}
