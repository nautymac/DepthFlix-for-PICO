package com.nauty.p3d.engine;

import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecList;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.ForwardingExtractorInput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.mp4.Mp4Extractor;

import com.nauty.p3d.gl.TwoViewJoiner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 공간 비디오(MV-HEVC). 아이폰·비전 프로가 찍는 입체 영상으로, HEVC 한 줄기에 두 눈이 층으로
 * 들어 있다. 이 버전의 라이브러리는 둘째 층을 몰라 한쪽 눈만 2D 로 나온다.
 *
 * mp4 를 읽을 때 옆에서 둘째 층의 설정(lhvC)을 찾아, 두 층을 다 푸는 디코더의 이름과 설정으로
 * 트랙을 바꿔 준다. 그런 디코더가 없는 기기에서는 아무것도 하지 않는다.
 */
@OptIn(markerClass = UnstableApi.class)
final class SpatialVideo {

    /** 퀄컴 디코더의 이름. PICO OS 의 파일 분석기도 이 이름을 쓴다. */
    static final String MIME = "video/x-mvhevc";

    private static final byte[] START_CODE = {0, 0, 0, 1};

    private SpatialVideo() {}

    private static List<MediaCodecInfo> decoders;

    /**
     * 두 층을 다 푸는 디코더들. 안드로이드가 「특수 코덱」으로 따로 두는 것이라 라이브러리가
     * 보는 보통 목록에는 없다.
     */
    private static synchronized List<MediaCodecInfo> decoders() {
        if (decoders != null) return decoders;
        decoders = new ArrayList<>();
        if (!TwoViewJoiner.isAvailable()) return decoders;
        for (android.media.MediaCodecInfo c
                : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
            if (c.isEncoder() || !Arrays.asList(c.getSupportedTypes()).contains(MIME)) continue;
            CodecCapabilities can = c.getCapabilitiesForType(MIME);
            if (can.isFeatureRequired(CodecCapabilities.FEATURE_SecurePlayback)) continue;
            decoders.add(MediaCodecInfo.newInstance(c.getName(), MIME, MIME, can,
                    /* hardwareAccelerated= */ true, /* softwareOnly= */ false, /* vendor= */ true,
                    /* forceDisableAdaptive= */ false, /* forceSecure= */ false));
        }
        return decoders;
    }

    static MediaCodecSelector selector() {
        return (mime, secure, tunneling) -> MIME.equals(mime)
                ? decoders() : MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling);
    }

    static ExtractorsFactory extractors() {
        final DefaultExtractorsFactory usual = new DefaultExtractorsFactory();
        if (decoders().isEmpty()) return usual;
        return new ExtractorsFactory() {
            @Override public Extractor[] createExtractors() {
                Extractor[] all = usual.createExtractors();
                for (int i = 0; i < all.length; i++) {
                    if (all[i] instanceof Mp4Extractor) all[i] = new LayeredMp4(all[i]);
                }
                return all;
            }
        };
    }

    /** 트랙의 형식을 두 층짜리로 바꾼다. */
    static Format layered(Format f, byte[] secondLayer) {
        ByteArrayOutputStream csd = new ByteArrayOutputStream();
        for (byte[] b : f.initializationData) csd.write(b, 0, b.length);
        csd.write(secondLayer, 0, secondLayer.length);
        return f.buildUpon()
                .setSampleMimeType(MIME)
                .setInitializationData(Collections.singletonList(csd.toByteArray()))
                .build();
    }

    // --------------------------------------------------------- mp4 상자 읽기

    /** stsd 상자에서 둘째 층의 설정을 찾는다. 두 층짜리가 아니거나 상자가 망가졌으면 null. */
    static byte[] parse(byte[] stsd, int length) {
        try {
            return find(stsd, length);
        } catch (RuntimeException e) {
            return null;   // 망가진 상자. 보통의 영상으로 튼다
        }
    }

    private static byte[] find(byte[] stsd, int length) {
        ParsableByteArray b = new ParsableByteArray(stsd, length);
        b.setPosition(16);   // 머리 8, 버전 4, 개수 4
        while (b.bytesLeft() >= 8) {
            int start = b.getPosition(), size = b.readInt(), type = b.readInt();
            if (size < 8 || start + size > length) return null;
            if (type == fourCc("hvc1") || type == fourCc("hev1")) {
                byte[] nals = secondLayer(b, start + 8 + 78, start + size);
                if (nals != null) return nals;
            }
            b.setPosition(start + size);
        }
        return null;
    }

    /** 영상 항목 안의 lhvC 에 든 NAL 들. 디코더가 읽는 꼴(시작 코드)로 잇는다. */
    private static byte[] secondLayer(ParsableByteArray b, int from, int end) {
        for (int at = from; at + 8 <= end; ) {
            b.setPosition(at);
            int size = b.readInt(), type = b.readInt();
            if (size < 8 || at + size > end) return null;
            if (type == fourCc("lhvC")) {
                b.skipBytes(5);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int arrays = b.readUnsignedByte();
                for (int i = 0; i < arrays; i++) {
                    b.skipBytes(1);   // 종류. NAL 의 머리에도 있다
                    int count = b.readUnsignedShort();
                    for (int j = 0; j < count; j++) {
                        int length = b.readUnsignedShort();
                        if (b.getPosition() + length > at + size) return null;
                        out.write(START_CODE, 0, START_CODE.length);
                        out.write(b.getData(), b.getPosition(), length);
                        b.skipBytes(length);
                    }
                }
                return out.size() == 0 ? null : out.toByteArray();
            }
            at += size;
        }
        return null;
    }

    private static int fourCc(String s) {
        return s.charAt(0) << 24 | s.charAt(1) << 16 | s.charAt(2) << 8 | s.charAt(3);
    }

    // --------------------------------------------------------- 읽는 도중에 바꿔 끼우기

    /** Mp4Extractor 가 stsd 를 읽는 것을 옆에서 보고, 내보내는 HEVC 트랙의 형식을 바꾼다. */
    private static final class LayeredMp4 implements Extractor {
        private final Extractor mp4;
        private byte[] secondLayer;

        LayeredMp4(Extractor mp4) { this.mp4 = mp4; }

        @Override public boolean sniff(ExtractorInput in) throws IOException { return mp4.sniff(in); }

        @Override public int read(ExtractorInput in, PositionHolder seek) throws IOException {
            return mp4.read(secondLayer != null ? in : new ForwardingExtractorInput(in) {
                @Override public void readFully(byte[] to, int offset, int length) throws IOException {
                    super.readFully(to, offset, length);
                    // 상자 하나를 통째로 읽을 때 머리 8바이트는 이미 앞에 들어 있다.
                    if (offset == 8 && length > 16 && to[4] == 's' && to[5] == 't' && to[6] == 's'
                            && to[7] == 'd') {
                        byte[] found = parse(to, offset + length);
                        if (found != null) secondLayer = found;
                    }
                }
            }, seek);
        }

        @Override public void init(final ExtractorOutput out) {
            mp4.init(new ExtractorOutput() {
                @Override public TrackOutput track(int id, int type) {
                    TrackOutput t = out.track(id, type);
                    return type == C.TRACK_TYPE_VIDEO ? new LayeredTrack(t) : t;
                }
                @Override public void endTracks() { out.endTracks(); }
                @Override public void seekMap(SeekMap map) { out.seekMap(map); }
            });
        }

        @Override public void seek(long position, long timeUs) { mp4.seek(position, timeUs); }
        @Override public void release() { mp4.release(); }
        @Override public Extractor getUnderlyingImplementation() { return mp4; }

        private final class LayeredTrack implements TrackOutput {
            private final TrackOutput out;

            LayeredTrack(TrackOutput out) { this.out = out; }

            @Override public void format(Format f) {
                boolean hevc = MimeTypes.VIDEO_H265.equals(f.sampleMimeType);
                out.format(hevc && secondLayer != null ? layered(f, secondLayer) : f);
            }
            @Override public int sampleData(DataReader in, int length, boolean endOk, int part)
                    throws IOException {
                return out.sampleData(in, length, endOk, part);
            }
            @Override public void sampleData(ParsableByteArray data, int length, int part) {
                out.sampleData(data, length, part);
            }
            @Override public void sampleMetadata(long timeUs, int flags, int size, int offset,
                    CryptoData crypto) {
                out.sampleMetadata(timeUs, flags, size, offset, crypto);
            }
        }
    }
}
