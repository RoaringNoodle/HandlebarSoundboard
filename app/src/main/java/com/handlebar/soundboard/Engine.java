package com.handlebar.soundboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Plays the board. One audio thread mixes everything that's sounding, so taps overlap
 * naturally; looping sounds keep going until tapped again. Voice lines are spoken by the
 * phone's text-to-speech in time with each loop.
 */
final class Engine implements TextToSpeech.OnInitListener {
    private static Engine instance;

    static synchronized Engine get(Context c) {
        if (instance == null) instance = new Engine(c.getApplicationContext());
        return instance;
    }

    interface Listener { void loopsChanged(boolean anyLooping); }

    private static final int N = Sounds.ALL.length;
    private final Context ctx;
    private final SharedPreferences prefs;
    private final AudioManager audio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float[][] bufs = new float[N][];
    private final AtomicIntegerArray sounding = new AtomicIntegerArray(N);
    private final boolean[] loopOn = new boolean[N];
    private final Object[] tokens = new Object[N];
    private final ConcurrentLinkedQueue<int[]> cmds = new ConcurrentLinkedQueue<>();
    private final Object wake = new Object();
    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private int savedVolume = -1;
    volatile int loaded;
    Listener listener;

    private static final int PLAY = 0, STOP = 1, STOP_ALL = 2;

    private Engine(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("hs", Context.MODE_PRIVATE);
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        for (int i = 0; i < N; i++) tokens[i] = new Object();
        Thread load = new Thread(this::loadAll, "load");
        load.start();
        Thread mix = new Thread(this::mixLoop, "mixer");
        mix.start();
        tts = new TextToSpeech(c, this);
    }

    @Override public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        int r = tts.setLanguage(Locale.UK);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault());
        tts.setAudioAttributes(attrs());
        ttsReady = true;
    }

    static AudioAttributes attrs() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    }

    // ---------------- loading (rendered once, then cached on disk) ----------------

    private void loadAll() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        for (int i = 0; i < N; i++) {
            Sounds.Def d = Sounds.ALL[i];
            File f = new File(ctx.getCacheDir(), "snd" + Sounds.VERSION + "_" + d.id + ".pcm");
            float[] b = read(f);
            if (b == null) { b = d.render(); write(f, b); }
            bufs[i] = b;
            loaded = i + 1;
        }
    }

    private static float[] read(File f) {
        if (!f.exists()) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            int n = in.readInt();
            float[] b = new float[n];
            for (int i = 0; i < n; i++) b[i] = in.readShort() / 32767f;
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private static void write(File f, float[] b) {
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(b.length);
            for (float v : b) o.writeShort(Math.round(Math.max(-1, Math.min(1, v)) * 32767));
        } catch (Exception ignored) { }
    }

    boolean ready(int i) { return bufs[i] != null; }

    // ---------------- what the screen calls ----------------

    boolean isSounding(int i) { return sounding.get(i) > 0 || loopOn[i]; }
    boolean isLooping(int i) { return loopOn[i]; }

    boolean anyLooping() {
        for (boolean b : loopOn) if (b) return true;
        return false;
    }

    boolean anySounding() {
        for (int i = 0; i < N; i++) if (isSounding(i)) return true;
        return false;
    }

    /** Tap: one-shots play (and can overlap); loops toggle on/off. Call on the main thread. */
    void tap(int i) {
        if (bufs[i] == null) return;
        Sounds.Def d = Sounds.ALL[i];
        if (d.loop) {
            if (loopOn[i]) stop(i);
            else startLoop(i);
            return;
        }
        send(PLAY, i);
        if (d.speaks()) scheduleVoice(i, false);
    }

    private void startLoop(int i) {
        Sounds.Def d = Sounds.ALL[i];
        boolean wasAny = anyLooping();
        loopOn[i] = true;
        if (d.alarm) boostVolume();
        send(PLAY, i);
        if (d.speaks()) scheduleVoice(i, true);
        if (!wasAny && listener != null) listener.loopsChanged(true);
    }

    void stop(int i) {
        boolean was = loopOn[i];
        loopOn[i] = false;
        main.removeCallbacksAndMessages(tokens[i]);
        if (Sounds.ALL[i].speaks() && tts != null) tts.stop();
        send(STOP, i);
        if (Sounds.ALL[i].alarm) restoreVolumeIfDone();
        if (was && !anyLooping() && listener != null) listener.loopsChanged(false);
    }

    void stopAll() {
        boolean was = anyLooping();
        for (int i = 0; i < N; i++) { loopOn[i] = false; main.removeCallbacksAndMessages(tokens[i]); }
        if (tts != null) tts.stop();
        send(STOP_ALL, 0);
        restoreVolumeIfDone();
        if (was && listener != null) listener.loopsChanged(false);
    }

    private void scheduleVoice(int i, boolean repeat) {
        Sounds.Def d = Sounds.ALL[i];
        long period = Math.round(bufs[i].length * 1000.0 / Sounds.SR);
        Runnable cycle = new Runnable() {
            @Override public void run() {
                for (int k = 0; k < d.voice.length; k++) {
                    String text = d.voice[k];
                    main.postDelayed(() -> say(d, text), tokens[i], Math.round(d.voiceAt[k] * 1000) + 60);
                }
                if (repeat) main.postDelayed(this, tokens[i], period);
            }
        };
        cycle.run();
    }

    private void say(Sounds.Def d, String text) {
        if (!ttsReady) return;
        tts.setPitch(d.pitch);
        tts.setSpeechRate(d.rate);
        Bundle p = new Bundle();
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f);
        tts.speak(text, TextToSpeech.QUEUE_ADD, p, d.id);
    }

    /** Alarms go out at full volume; the old volume comes back when the last alarm stops. */
    private void boostVolume() {
        if (!prefs.getBoolean("boost", true) || savedVolume >= 0) return;
        try {
            savedVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
        } catch (SecurityException e) {
            savedVolume = -1;
        }
    }

    private void restoreVolumeIfDone() {
        if (savedVolume < 0) return;
        for (int i = 0; i < N; i++) if (loopOn[i] && Sounds.ALL[i].alarm) return;
        try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, savedVolume, 0); } catch (SecurityException ignored) { }
        savedVolume = -1;
    }

    private void send(int op, int i) {
        cmds.add(new int[]{op, i});
        synchronized (wake) { wake.notifyAll(); }
    }

    // ---------------- the mixer ----------------

    private static final class Voice { int idx, pos; boolean loop; }

    private void mixLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        int frames = 256;
        int min = AudioTrack.getMinBufferSize(Sounds.SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(attrs())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(Sounds.SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(Math.max(min, frames * 2 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build();
        ArrayList<Voice> voices = new ArrayList<>();
        short[] out = new short[frames];
        boolean playing = false;
        int quiet = 0;
        while (true) {
            int[] c;
            while ((c = cmds.poll()) != null) {
                if (c[0] == PLAY) {
                    Voice v = new Voice();
                    v.idx = c[1];
                    v.loop = Sounds.ALL[c[1]].loop;
                    if (v.loop) for (Voice o : voices) if (o.idx == v.idx) { v = null; break; }
                    if (v != null && voices.size() < 24) { voices.add(v); sounding.incrementAndGet(v.idx); }
                } else {
                    for (int k = voices.size() - 1; k >= 0; k--) {
                        Voice o = voices.get(k);
                        if (c[0] == STOP_ALL || o.idx == c[1]) { voices.remove(k); sounding.decrementAndGet(o.idx); }
                    }
                }
            }
            if (voices.isEmpty()) {
                // let the tail drain, then pause and sleep until the next tap
                if (playing && ++quiet > 40) { track.pause(); track.flush(); playing = false; }
                if (!playing) {
                    synchronized (wake) {
                        if (cmds.isEmpty()) {
                            try { wake.wait(); } catch (InterruptedException e) { return; }
                        }
                    }
                    continue;
                }
            } else quiet = 0;
            if (!playing) { track.play(); playing = true; }
            for (int f = 0; f < frames; f++) {
                float s = 0;
                for (int k = voices.size() - 1; k >= 0; k--) {
                    Voice v = voices.get(k);
                    float[] b = bufs[v.idx];
                    s += b[v.pos++];
                    if (v.pos >= b.length) {
                        if (v.loop) v.pos = 0;
                        else { voices.remove(k); sounding.decrementAndGet(v.idx); }
                    }
                }
                float a = Math.abs(s);
                if (a > .95f) s = Math.signum(s) * (.95f + .05f * (float) Math.tanh((a - .95f) / .05f));
                out[f] = (short) (s * 32767);
            }
            track.write(out, 0, frames);
        }
    }
}
