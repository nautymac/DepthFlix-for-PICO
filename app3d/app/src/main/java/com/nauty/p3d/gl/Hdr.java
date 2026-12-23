package com.nauty.p3d.gl;

/**
 * HDR 영상을 내보내는 방식과 그에 쓰는 수.
 *
 * 소스(PQ·HLG)를 어떻게 내보낼지는 받는 쪽에 달렸다:
 *
 * <pre>
 * OUT_SDR     8비트 BT.709 로 눌러 담는다. HDR 을 못 받는 패널(ProMa, Lume Pad, RedMagic)
 * OUT_LINEAR  선형 scRGB(부동소수). 1.0 = 화면이 내는 가장 밝은 흰색. PICO 의 입체 화면
 * OUT_SIGNAL  소스의 신호(PQ·HLG) 그대로 10비트로. 받는 쪽이 HDR 을 아는 경우 — PICO 의 2D→3D 변환기
 * </pre>
 */
public final class Hdr {
    private Hdr() {}

    /** 소스의 전달함수 (p3d_src.frag 의 uHdr). */
    public static final int NONE = 0, PQ = 1, HLG = 2;

    public static final int OUT_SDR = 0, OUT_LINEAR = 1, OUT_SIGNAL = 2;

    /**
     * PICO Space Pro 의 화면이 내는 가장 밝은 흰색(nit). 시스템은 이보다 밝은 값을 그냥 잘라
     * 버리므로 밝은 쪽은 우리가 먼저 눌러 담아야 한다. 값은 같은 기종을 잰 공개 기록에서 왔다
     * (기기의 dolby_vision.cfg 도 Tmax=156). 우리가 직접 잰 것은 아니다.
     */
    public static final float SCREEN_NIT = 156f;

    /** 영상이 얼마나 밝은지 말해 주지 않을 때. 대부분 이 밝기에서 마스터링한다. */
    public static final float USUAL_PEAK_NIT = 1000f;

    /** 신호 그대로 내보낼 때 흰 자막의 값: 203 nit (BT.2408 의 기준 흰색). */
    public static float subtitleWhite(int source) { return source == HLG ? 0.75f : pq(203f); }

    /** ST.2084: 밝기(nit) → 신호 0..1. */
    public static float pq(float nit) {
        double y = Math.pow(Math.max(0f, nit) / 10000.0, 0.1593017578125);
        return (float) Math.pow((0.8359375 + 18.8515625 * y) / (1.0 + 18.6875 * y), 78.84375);
    }

    /**
     * 영상에 적힌 가장 밝은 곳(nit): 실제 최대 밝기(MaxCLL), 없으면 마스터링 모니터의 최대 밝기.
     *
     * @param info CTA-861.3 의 정적 메타데이터 (media3 의 ColorInfo.hdrStaticInfo). null 가능
     */
    public static float peakNit(byte[] info) {
        int brightest = u16(info, 21);
        if (brightest == 0) brightest = u16(info, 17);
        if (brightest == 0) return USUAL_PEAK_NIT;
        return Math.max(SCREEN_NIT, Math.min(10000f, brightest));
    }

    private static int u16(byte[] b, int at) {
        return b == null || b.length < at + 2 ? 0 : (b[at] & 0xff) | (b[at + 1] & 0xff) << 8;
    }
}
