package app.bayt;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;

/** Audio helpers: resample, trim, find the pause between hemistichs, generate ambience, encode AAC. */
final class AudioTools {
    static final int SR = 44100;

    private AudioTools() {}

    static float[] toFloat(Tts.Pcm p) {
        short[] in = p.s;
        if (p.rate == SR) {
            float[] o = new float[in.length];
            for (int i = 0; i < in.length; i++) o[i] = in[i] / 32768f;
            return o;
        }
        int n = (int) ((long) in.length * SR / p.rate);
        float[] o = new float[n];
        double step = (double) p.rate / SR;
        for (int i = 0; i < n; i++) {
            double x = i * step;
            int k = (int) x;
            double fr = x - k;
            float a = k < in.length ? in[k] : 0, b = k + 1 < in.length ? in[k + 1] : a;
            o[i] = (float) ((a + (b - a) * fr) / 32768.0);
        }
        return o;
    }

    private static float[] windowRms(float[] x, int win) {
        int n = x.length / win;
        float[] r = new float[Math.max(1, n)];
        for (int w = 0; w < n; w++) {
            double s = 0;
            for (int i = w * win; i < (w + 1) * win; i++) s += x[i] * x[i];
            r[w] = (float) Math.sqrt(s / win);
        }
        return r;
    }

    private static float percentile(float[] v, double p) {
        float[] c = v.clone();
        Arrays.sort(c);
        return c[Math.min(c.length - 1, (int) (p * c.length))];
    }

    /** Cuts silence at both ends (keeps a short natural margin). */
    static float[] trim(float[] x) {
        int win = SR / 100;   // 10 ms
        float[] r = windowRms(x, win);
        float thr = Math.max(0.004f, percentile(r, 0.9) * 0.06f);
        int a = 0, b = r.length - 1;
        while (a < r.length && r[a] < thr) a++;
        while (b > a && r[b] < thr) b--;
        int start = Math.max(0, (a - 4) * win);
        int end = Math.min(x.length, (b + 9) * win);
        if (end - start < SR / 5) return x;
        return Arrays.copyOfRange(x, start, end);
    }

    /**
     * Changes speed without changing the voice's pitch (WSOLA time-stretch).
     * @param speed 1.0 = unchanged, 1.15 = 15% faster
     */
    static float[] stretch(float[] in, float speed) {
        if (Math.abs(speed - 1f) < 0.01f || in.length < SR / 2) return in;
        final int N = 1764, HS = N / 2, DELTA = 441;   // 40 ms frames, 20 ms hop, ±10 ms search
        float[] win = new float[N];
        for (int i = 0; i < N; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
        int outLen = (int) (in.length / speed);
        float[] out = new float[outLen + N];
        float[] norm = new float[outLen + N];
        int prev = 0;
        for (int k = 0; ; k++) {
            int os = k * HS;
            if (os >= outLen) break;
            int nominal = (int) Math.round(k * HS * (double) speed);
            if (nominal + N >= in.length) break;
            int chosen = nominal;
            if (k > 0) {
                int nat = prev + HS;   // where the previous frame would naturally continue
                if (nat + N < in.length) {
                    double best = -Double.MAX_VALUE;
                    int lo = Math.max(0, nominal - DELTA), hi = Math.min(in.length - N - 1, nominal + DELTA);
                    for (int d = lo; d <= hi; d += 2) {
                        double cc = 0;
                        for (int i = 0; i < N; i += 4) cc += in[d + i] * in[nat + i];
                        if (cc > best) { best = cc; chosen = d; }
                    }
                }
            }
            for (int i = 0; i < N && os + i < out.length; i++) {
                out[os + i] += in[chosen + i] * win[i];
                norm[os + i] += win[i];
            }
            prev = chosen;
        }
        float[] res = new float[outLen];
        for (int i = 0; i < outLen; i++) res[i] = norm[i] > 1e-3f ? out[i] / norm[i] : 0f;
        return res;
    }

    /** Same loudness for every clip, so the intro, verses and meaning sound like one recording. */
    static void normalize(float[] x) {
        double s = 0;
        int n = 0;
        float peak = 0;
        for (float v : x) {
            float a = Math.abs(v);
            if (a > 0.01f) { s += v * v; n++; }
            if (a > peak) peak = a;
        }
        if (n == 0 || peak == 0) return;
        float rms = (float) Math.sqrt(s / n);
        float g = Math.min(0.12f / rms, 0.95f / peak);
        for (int i = 0; i < x.length; i++) x[i] *= g;
    }

    /**
     * Where the second hemistich starts: the longest quiet stretch near the expected point.
     * @param ratio expected position (0..1) from the hemistichs' letter counts
     */
    static int splitPoint(float[] x, double ratio) {
        int win = SR / 50;   // 20 ms
        float[] r = windowRms(x, win);
        int n = r.length;
        float thr = Math.max(0.003f, percentile(r, 0.85) * 0.12f);
        int best = -1;
        double bestScore = -1;
        int i = 0;
        while (i < n) {
            if (r[i] < thr) {
                int j = i;
                while (j < n && r[j] < thr) j++;
                int len = j - i;
                double center = (i + j) / 2.0 / n;
                if (len >= 5 && center > 0.2 && center < 0.85) {
                    double score = len * (1.0 - Math.min(0.9, Math.abs(center - ratio) * 2.2));
                    if (score > bestScore) { bestScore = score; best = (i + j) / 2; }
                }
                i = j;
            } else i++;
        }
        if (best < 0) return (int) (x.length * ratio);
        return best * win;
    }

    /** Centre of the longest quiet stretch between lo and hi (the pause between two verses); falls back to target. */
    static int longestPause(float[] x, int lo, int hi, int target) {
        int win = SR / 50;
        lo = Math.max(0, lo);
        hi = Math.min(x.length - win, hi);
        if (hi <= lo) return target;
        int n = (hi - lo) / win;
        float[] r = new float[n];
        float mx = 0;
        for (int w = 0; w < n; w++) {
            double s = 0;
            for (int i = lo + w * win; i < lo + (w + 1) * win; i++) s += x[i] * x[i];
            r[w] = (float) Math.sqrt(s / win);
            mx = Math.max(mx, r[w]);
        }
        float thr = Math.max(0.003f, mx * 0.08f);
        int best = -1, bestLen = 0;
        int i = 0;
        while (i < n) {
            if (r[i] < thr) {
                int j = i;
                while (j < n && r[j] < thr) j++;
                if (j - i > bestLen) { bestLen = j - i; best = (i + j) / 2; }
                i = j;
            } else i++;
        }
        if (best < 0 || bestLen < 4) return nearestPause(x, lo, hi, target);
        return lo + best * win;
    }

    /** The quietest moment (a reciter's breath) near `target`, searched between lo and hi (sample indexes). */
    static int nearestPause(float[] x, int lo, int hi, int target) {
        int win = SR / 50;
        lo = Math.max(0, lo);
        hi = Math.min(x.length - win, hi);
        if (hi <= lo) return target;
        int best = target;
        double bestScore = Double.MAX_VALUE;
        for (int p = lo; p <= hi; p += win / 2) {
            double s = 0;
            for (int i = p; i < p + win * 3 && i < x.length; i++) s += x[i] * x[i];
            double score = s * (1.0 + 2.0 * Math.abs(p - target) / (double) Math.max(1, hi - lo));
            if (score < bestScore) { bestScore = score; best = p + win; }
        }
        return best;
    }

    /** Original background sound, generated fresh for every video (no copyrighted music, ever). */
    static float[] ambience(String type, int n, long seed) {
        float[] o = new float[n];
        if (type.equals("none")) return o;
        Random r = new Random(seed);
        if (type.equals("wind")) {
            double lp = 0, lp2 = 0;
            double ph1 = r.nextDouble() * 6.28, ph2 = r.nextDouble() * 6.28;
            double f1 = 0.05 + r.nextDouble() * 0.06, f2 = 0.11 + r.nextDouble() * 0.08;
            for (int i = 0; i < n; i++) {
                double t = (double) i / SR;
                double mod = 0.5 + 0.3 * Math.sin(2 * Math.PI * f1 * t + ph1) + 0.2 * Math.sin(2 * Math.PI * f2 * t + ph2);
                double cut = 0.004 + 0.012 * mod;
                lp += cut * ((r.nextDouble() * 2 - 1) - lp);
                lp2 += cut * (lp - lp2);
                o[i] = (float) (lp2 * 1.6 * (0.4 + 0.6 * mod));
            }
        } else {   // warm drone in a random key
            double[] roots = {98.0, 103.83, 110.0, 116.54, 123.47, 130.81, 146.83};
            double root = roots[r.nextInt(roots.length)];
            double[] ratios = {1.0, 1.5, 2.0, r.nextBoolean() ? 1.2 : 1.25, 3.0};
            double[] amps = {0.5, 0.32, 0.22, 0.12, 0.06};
            int k = ratios.length;
            double[] ph = new double[k], lfoF = new double[k], lfoP = new double[k], det = new double[k];
            for (int j = 0; j < k; j++) {
                ph[j] = r.nextDouble() * 6.28;
                lfoF[j] = 0.03 + r.nextDouble() * 0.1;
                lfoP[j] = r.nextDouble() * 6.28;
                det[j] = 1 + (r.nextDouble() - 0.5) * 0.004;
            }
            double lp = 0;
            for (int i = 0; i < n; i++) {
                double t = (double) i / SR;
                double s = 0;
                for (int j = 0; j < k; j++) {
                    double env = 0.55 + 0.45 * Math.sin(2 * Math.PI * lfoF[j] * t + lfoP[j]);
                    s += amps[j] * env * (Math.sin(2 * Math.PI * root * ratios[j] * t + ph[j])
                                        + 0.5 * Math.sin(2 * Math.PI * root * ratios[j] * det[j] * t));
                }
                lp += 0.08 * (s - lp);
                o[i] = (float) (lp * 0.55);
            }
        }
        // normalise ambience to a fixed, quiet level
        float peak = 0;
        for (float v : o) peak = Math.max(peak, Math.abs(v));
        if (peak > 0) for (int i = 0; i < n; i++) o[i] /= peak;
        return o;
    }

    static final class Aac {
        MediaFormat format;
        final ArrayList<byte[]> data = new ArrayList<>();
        final ArrayList<Long> pts = new ArrayList<>();
    }

    static Aac encodeAac(short[] pcm) throws Exception {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SR, 1);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 160000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        Aac out = new Aac();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int pos = 0;
        boolean inDone = false;
        int idle = 0;
        try {
            while (true) {
                if (!inDone) {
                    int ii = enc.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = enc.getInputBuffer(ii);
                        b.clear();
                        b.order(ByteOrder.LITTLE_ENDIAN);
                        int n = Math.min(Math.min(b.remaining() / 2, 2048), pcm.length - pos);
                        long t = (long) pos * 1000000L / SR;
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, t, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            b.asShortBuffer().put(pcm, pos, n);
                            enc.queueInputBuffer(ii, 0, n * 2, t, 0);
                            pos += n;
                        }
                    }
                }
                int oi = enc.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    out.format = enc.getOutputFormat();
                } else if (oi >= 0) {
                    idle = 0;
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer ob = enc.getOutputBuffer(oi);
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        byte[] d = new byte[info.size];
                        ob.get(d);
                        out.data.add(d);
                        out.pts.add(info.presentationTimeUs);
                    }
                    enc.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (inDone && ++idle > 500) {
                    break;
                }
            }
        } finally {
            enc.stop();
            enc.release();
        }
        if (out.format == null) throw new Exception("The audio encoder failed.");
        return out;
    }
}
