package com.pure.weiqi;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;

/**
 * 音效：实时合成的木质碰撞声（非谐性模态 + 噪声瞬态 + 低频共鸣），运行时不依赖任何资源文件。
 * 落子为棋子磕木盘的“嗒”声；提子更重；选中为轻点声。
 */
public final class Snd {

    private static SoundPool pool;
    private static Handler ui;
    private static int sMove = -1, sCapture = -1, sTap = -1;
    private static boolean enabled = true;

    public static void init(Context ctx) {
        if (pool != null) return;
        if (ui == null) ui = new Handler(Looper.getMainLooper());
        pool = new SoundPool.Builder()
                .setMaxStreams(5)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .build();
        sMove = load(woodKnock(360, 0.17f, 0.95f));
        sCapture = load(woodKnock(300, 0.22f, 1.0f));
        sTap = load(woodKnock(680, 0.05f, 0.35f));
    }

    private static int load(short[] pcm) {
        try {
            PcmLoader loader = new PcmLoader(pcm);
            byte[] bytes = new byte[loader.available()];
            loader.read(bytes, 0, bytes.length);
            java.io.File tmp = java.io.File.createTempFile("snd", ".wav");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
            fo.write(bytes);
            fo.close();
            int id = pool.load(tmp.getAbsolutePath(), 1);
            tmp.deleteOnExit();
            return id;
        } catch (Throwable t) {
            return -1;
        }
    }

    public static void setEnabled(Context c, boolean e) { enabled = e; }

    private static void play(int id, float vol) {
        if (!enabled || pool == null || id < 0) return;
        try {
            pool.play(id, vol, vol, 1, 0, 1.0f);
        } catch (Throwable ignored) {
        }
    }

    /** 落子声 */
    public static void move(Context c) { play(sMove, 0.85f); }

    /** 提子声（更重） */
    public static void capture(Context c) { play(sCapture, 1.0f); }

    /** 选中轻点 */
    public static void tap(Context c) { play(sTap, 0.5f); }

    private static short[] woodKnock(double base, float durSec, float amp) {
        int sr = 44100;
        int n = (int) (sr * durSec);
        double[] out = new double[n];
        double[] mul = {1.0, 2.31, 3.87, 5.62};
        double[] dec = {48, 72, 105, 150};
        double[] gain = {1.0, 0.55, 0.30, 0.16};
        double max = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / sr;
            double v = 0;
            for (int k = 0; k < mul.length; k++) {
                v += Math.sin(2 * Math.PI * base * mul[k] * t) * Math.exp(-dec[k] * t) * gain[k];
            }
            v += Math.sin(2 * Math.PI * base * 0.42 * t) * Math.exp(-26 * t) * 0.45;
            if (t < 0.006) v += (Math.random() * 2 - 1) * (1 - t / 0.006) * 0.55;
            out[i] = v;
            double a = Math.abs(v);
            if (a > max) max = a;
        }
        short[] pcm = new short[n];
        if (max <= 0) return pcm;
        double scale = amp * 30000 / max;
        for (int i = 0; i < n; i++) {
            pcm[i] = (short) Math.max(-32767, Math.min(32767, out[i] * scale));
        }
        return pcm;
    }

    /** 把 PCM 短数组包装成可被 SoundPool.load 读取的 WAV 输入流 */
    static class PcmLoader extends java.io.InputStream {
        private final byte[] data;
        private int pos = 0;

        PcmLoader(short[] pcm) {
            int dataLen = pcm.length * 2;
            data = new byte[44 + dataLen];
            writeHeader(data, pcm.length);
            for (int i = 0; i < pcm.length; i++) {
                data[44 + i * 2] = (byte) (pcm[i] & 0xFF);
                data[44 + i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xFF);
            }
        }

        private static void writeHeader(byte[] h, int samples) {
            int sr = 44100, ch = 1, bits = 16;
            int byteRate = sr * ch * bits / 8;
            int dataLen = samples * 2;
            put(h, 0, "RIFF");
            putInt(h, 4, 36 + dataLen);
            put(h, 8, "WAVE");
            put(h, 12, "fmt ");
            putInt(h, 16, 16);
            h[20] = 1; h[21] = 0;
            h[22] = (byte) ch; h[23] = 0;
            putInt(h, 24, sr);
            putInt(h, 28, byteRate);
            h[32] = (byte) (ch * bits / 8); h[33] = 0;
            h[34] = (byte) bits; h[35] = 0;
            put(h, 36, "data");
            putInt(h, 40, dataLen);
        }

        private static void put(byte[] h, int off, String s) {
            for (int i = 0; i < s.length(); i++) h[off + i] = (byte) s.charAt(i);
        }

        private static void putInt(byte[] h, int off, int v) {
            h[off] = (byte) (v & 0xFF);
            h[off + 1] = (byte) ((v >> 8) & 0xFF);
            h[off + 2] = (byte) ((v >> 16) & 0xFF);
            h[off + 3] = (byte) ((v >> 24) & 0xFF);
        }

        @Override
        public int read() {
            if (pos >= data.length) return -1;
            return data[pos++] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (pos >= data.length) return -1;
            int n = Math.min(len, data.length - pos);
            System.arraycopy(data, pos, b, off, n);
            pos += n;
            return n;
        }

        @Override
        public int available() {
            return data.length - pos;
        }
    }
}
