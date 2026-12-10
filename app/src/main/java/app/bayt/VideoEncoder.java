package app.bayt;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** H.264 + AAC into an MP4, using the tablet's hardware encoder. Frames are uploaded through OpenGL. */
final class VideoEncoder {
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private final MediaCodec enc;
    private final Surface surface;
    private final MediaMuxer mux;
    private final AudioTools.Aac audio;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private int vTrack = -1, aTrack = -1, audioIdx = 0;
    private boolean started, firstUpload = true;
    final int width, height;

    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
    private EGLSurface es = EGL14.EGL_NO_SURFACE;
    private int prog, tex, aPos, aTex;
    private FloatBuffer verts;

    /** Tries 1080x1920 first, then 720x1280 if the hardware can't do full HD portrait. */
    /** Long videos (a whole surah) use a lower bitrate so the file stays a sensible size. */
    static volatile boolean longVideo = false;

    static VideoEncoder open(File out, AudioTools.Aac audio, boolean wide) throws Exception {
        Exception last = null;
        int[][] sizes = wide ? new int[][]{{2048, 1152}, {1920, 1080}, {1280, 720}} : new int[][]{{1152, 2048}, {1080, 1920}, {720, 1280}};
        for (int[] s : sizes) {
            if ((s[0] == 1152 || s[0] == 2048) && !supported(s[0], s[1])) continue;   // the 16-aligned size, when the encoder can do it
            try { return new VideoEncoder(out, s[0], s[1], audio); } catch (Exception e) { last = e; }
        }
        throw new Exception("This device's video encoder could not start: " + (last == null ? "" : last.getMessage()));
    }

    /**
     * Frame sizes are multiples of 16 first (1152x2048 is exactly 9:16): some hardware encoders pad a 1080-wide
     * frame to 1088 and leave a strip at the edge of the video. Only sizes the encoder says it supports are tried.
     */
    private static boolean supported(int w, int h) {
        try {
            for (MediaCodecInfo ci : new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!ci.isEncoder()) continue;
                for (String t : ci.getSupportedTypes()) {
                    if (!t.equalsIgnoreCase(MediaFormat.MIMETYPE_VIDEO_AVC)) continue;
                    MediaCodecInfo.VideoCapabilities vc = ci.getCapabilitiesForType(t).getVideoCapabilities();
                    if (vc != null && vc.isSizeSupported(w, h)) return true;
                }
            }
            return false;
        } catch (Exception e) {
            return true;   // can't tell: just try it
        }
    }

    private VideoEncoder(File out, int w, int h, AudioTools.Aac audio) throws Exception {
        this.width = w;
        this.height = h;
        this.audio = audio;
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, longVideo ? 3_500_000 : (w * h >= 1920 * 1080 ? 12_000_000 : 6_000_000));
        f.setInteger(MediaFormat.KEY_FRAME_RATE, Generator.FPS);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try {
            e.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        } catch (Exception ex) {
            e.release();
            throw ex;
        }
        enc = e;
        surface = enc.createInputSurface();
        enc.start();
        mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            eglSetup();
            glSetup();
        } catch (Exception ex) {
            release();
            throw ex;
        }
    }

    private void eglSetup() throws Exception {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) throw new Exception("EGL init failed");
        EGLConfig[] cfg = new EGLConfig[1];
        int[] n = new int[1];
        int[] attr = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
        if (!EGL14.eglChooseConfig(dpy, attr, 0, cfg, 0, 1, n, 0) || n[0] == 0) {
            int[] attr2 = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
            if (!EGL14.eglChooseConfig(dpy, attr2, 0, cfg, 0, 1, n, 0) || n[0] == 0) throw new Exception("No EGL config");
        }
        ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) throw new Exception("EGL context failed");
        es = EGL14.eglCreateWindowSurface(dpy, cfg[0], surface, new int[]{EGL14.EGL_NONE}, 0);
        if (es == null || es == EGL14.EGL_NO_SURFACE) throw new Exception("EGL surface failed");
        if (!EGL14.eglMakeCurrent(dpy, es, es, ctx)) throw new Exception("EGL make current failed");
    }

    private void glSetup() throws Exception {
        String vs = "attribute vec4 aPos; attribute vec2 aTex; varying vec2 vTex;"
                + "void main(){ gl_Position = aPos; vTex = aTex; }";
        String fs = "precision mediump float; varying vec2 vTex; uniform sampler2D uTex;"
                + "void main(){ gl_FragColor = texture2D(uTex, vTex); }";
        prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(prog, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(prog);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new Exception("GL link failed: " + GLES20.glGetProgramInfoLog(prog));
        aPos = GLES20.glGetAttribLocation(prog, "aPos");
        aTex = GLES20.glGetAttribLocation(prog, "aTex");
        float[] v = {   // x, y, u, v  (bitmap row 0 is the top)
                -1, -1, 0, 1,
                 1, -1, 1, 1,
                -1,  1, 0, 0,
                 1,  1, 1, 0};
        verts = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        verts.put(v).position(0);
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        tex = t[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glViewport(0, 0, width, height);
    }

    private static int shader(int type, String src) throws Exception {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new Exception("GL shader failed: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    void frame(Bitmap bmp, long ptsNs) {
        drain(false);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        if (firstUpload) { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0); firstUpload = false; }
        else GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glUseProgram(prog);
        verts.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, verts);
        GLES20.glEnableVertexAttribArray(aPos);
        verts.position(2);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, verts);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        EGLExt.eglPresentationTimeANDROID(dpy, es, ptsNs);
        EGL14.eglSwapBuffers(dpy, es);
    }

    private void drain(boolean eos) {
        if (eos) enc.signalEndOfInputStream();
        int waits = 0;
        while (true) {
            int i = enc.dequeueOutputBuffer(info, eos ? 10000 : 0);
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!eos || ++waits > 300) break;
            } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!started) {
                    vTrack = mux.addTrack(enc.getOutputFormat());
                    if (audio != null) aTrack = mux.addTrack(audio.format);
                    mux.start();
                    started = true;
                }
            } else if (i >= 0) {
                ByteBuffer b = enc.getOutputBuffer(i);
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                if (info.size > 0 && started && b != null) {
                    writeAudioUpTo(info.presentationTimeUs);
                    b.position(info.offset);
                    b.limit(info.offset + info.size);
                    mux.writeSampleData(vTrack, b, info);
                }
                enc.releaseOutputBuffer(i, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
        }
    }

    private void writeAudioUpTo(long us) {
        if (audio == null || aTrack < 0) return;
        MediaCodec.BufferInfo ai = new MediaCodec.BufferInfo();
        while (audioIdx < audio.data.size() && audio.pts.get(audioIdx) <= us) {
            byte[] d = audio.data.get(audioIdx);
            ai.set(0, d.length, audio.pts.get(audioIdx), MediaCodec.BUFFER_FLAG_KEY_FRAME);
            mux.writeSampleData(aTrack, ByteBuffer.wrap(d), ai);
            audioIdx++;
        }
    }

    void finish() {
        drain(true);
        writeAudioUpTo(Long.MAX_VALUE);
        if (started) mux.stop();
        release();
    }

    void release() {
        try { enc.stop(); } catch (Exception ignored) { }
        try { enc.release(); } catch (Exception ignored) { }
        if (dpy != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (es != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, es);
            if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(dpy);
            dpy = EGL14.EGL_NO_DISPLAY;
        }
        try { surface.release(); } catch (Exception ignored) { }
        try { mux.release(); } catch (Exception ignored) { }
    }
}
