package com.handlebar.soundboard;

import java.util.Random;

/**
 * Every sound on the board, made from scratch in code (no recordings).
 * Each one is rendered once into a buffer of samples; looping sounds are built
 * so the end runs seamlessly back into the start. Spoken words are added on the
 * phone by its text-to-speech voice, at the times listed in {@link Def#voiceAt}.
 */
public final class Sounds {
    public static final int SR = 44100;
    /** Bump when any sound changes, so phones re-make their cached copies. */
    public static final int VERSION = 1;

    public static final String[] GROUPS = {"Bells & horns", "Alerts", "Personal safety", "Cockpit", "Fighter jet"};
    public static final int[] GROUP_COLOURS = {0xFFF5B700, 0xFF2EC4B6, 0xFFFF453A, 0xFF4EA8DE, 0xFF9BE564};

    interface Gen { float[] make(); }

    public static final class Def {
        public final String id, name;
        public final int group;
        public final boolean loop, alarm;
        public final String[] voice;
        public final double[] voiceAt;
        public final float pitch, rate;
        final Gen gen;

        Def(String id, String name, int group, boolean loop, boolean alarm, Gen gen, float pitch, float rate, Object... voice) {
            this.id = id; this.name = name; this.group = group; this.loop = loop; this.alarm = alarm; this.gen = gen;
            this.pitch = pitch; this.rate = rate;
            this.voice = new String[voice.length / 2];
            this.voiceAt = new double[voice.length / 2];
            for (int i = 0; i < voice.length / 2; i++) { voiceAt[i] = ((Number) voice[i * 2]).doubleValue(); this.voice[i] = (String) voice[i * 2 + 1]; }
        }

        public float[] render() { return gen.make(); }
        public boolean speaks() { return voice.length > 0; }
    }

    static Def d(String id, String name, int group, boolean loop, Gen g, Object... voice) { return new Def(id, name, group, loop, false, g, 1f, 1f, voice); }

    public static final Def[] ALL = {
        // ---- bells & horns
        d("bell", "Bike bell", 0, false, Sounds::bikeBell),
        d("rotary", "Brrring bell", 0, false, Sounds::rotaryBell),
        d("gong", "Tram gong", 0, false, Sounds::tramGong),
        d("trambell", "Electric tram bell", 0, false, Sounds::electricBell),
        d("honk", "Squeeze horn", 0, false, Sounds::honk),
        d("airhorn", "Air horn", 0, false, Sounds::airHorn),
        // ---- alerts
        d("cyclist", "Cyclist coming through", 1, false, Sounds::cyclist, .7, "Excuse me! Cyclist coming through."),
        d("chime", "Attention chime", 1, false, Sounds::attention),
        d("reverse", "Reversing beeper", 1, true, Sounds::reversing),
        d("klaxon", "Dive klaxon", 1, false, Sounds::klaxon),
        d("ping", "Ping", 1, false, Sounds::ping),
        // ---- personal safety
        new Def("alarm", "Personal alarm", 2, true, true, Sounds::personalAlarm, 1f, 1f),
        new Def("sosvoice", "SOS voice alarm", 2, true, true, Sounds::sosVoice, 1f, .95f, .4, "Help! Please call nine nine nine!", 3.6, "Help! I need help!"),
        new Def("morse", "SOS in Morse", 2, true, true, Sounds::sosMorse, 1f, 1f),
        d("whistle", "Whistle", 2, false, Sounds::whistle),
        // ---- cockpit
        d("master", "Master warning", 3, true, Sounds::masterWarning),
        d("caution", "Master caution", 3, false, Sounds::masterCaution),
        d("apdisc", "Autopilot disconnect", 3, false, Sounds::autopilotOff),
        d("altitude", "Altitude alert", 3, false, Sounds::altitude),
        d("seatbelt", "Seatbelt chime", 3, false, Sounds::seatbelt),
        new Def("pullup", "Whoop whoop, pull up", 3, true, false, Sounds::pullUp, .85f, 1.05f, .9, "Pull up!"),
        new Def("stall", "Stall warning", 3, true, false, Sounds::stall, .85f, 1.1f, .1, "Stall! Stall!"),
        d("overspeed", "Overspeed clacker", 3, true, Sounds::overspeed),
        new Def("landing", "Landing callouts", 3, false, false, () -> silence(6.2), .9f, 1.05f,
                0.0, "One hundred.", 1.6, "Fifty.", 2.5, "Forty.", 3.3, "Thirty.", 4.1, "Twenty.", 4.9, "Ten."),
        // ---- fighter jet
        d("growl", "Seeker growl", 4, true, Sounds::growl),
        d("lock", "Missile lock", 4, true, Sounds::missileLock),
        d("launch", "Missile warning", 4, true, Sounds::missileWarning),
        d("flyby", "Jet flyby", 4, false, Sounds::flyby),
    };

    public static Def byId(String id) {
        for (Def x : ALL) if (x.id.equals(id)) return x;
        return null;
    }

    // ================= building blocks =================

    interface F { double at(double t); }

    static final int SINE = 0, TRI = 1, SQUARE = 2, SAW = 3, SOFTSQ = 4;

    static float[] buf(double s) { return new float[(int) Math.round(s * SR)]; }

    static float[] silence(double s) { return buf(s); }

    static double wave(int w, double ph) {
        double a = 2 * Math.PI * ph;
        switch (w) {
            case TRI: return 1 - 4 * Math.abs(ph - .5);
            case SQUARE: return .8 * (Math.sin(a) + Math.sin(3 * a) / 3 + Math.sin(5 * a) / 5 + Math.sin(7 * a) / 7 + Math.sin(9 * a) / 9);
            case SAW: { double s = 0; for (int k = 1; k <= 8; k++) s += Math.sin(k * a) / k; return .55 * s; }
            case SOFTSQ: return Math.tanh(2.4 * Math.sin(a)) / Math.tanh(2.4);
            default: return Math.sin(a);
        }
    }

    /** A tone with a changing frequency, a wave shape and a simple fade in/out. */
    static void tone(float[] b, double t0, double dur, F freq, int w, double amp, double att, double rel) {
        int s0 = (int) Math.round(t0 * SR), n = (int) Math.round(dur * SR);
        double ph = 0;
        for (int i = 0; i < n && s0 + i < b.length; i++) {
            double t = i / (double) SR;
            ph += freq.at(t) / SR;
            ph -= Math.floor(ph);
            double env = Math.min(1, Math.min(att > 0 ? t / att : 1, rel > 0 ? (dur - t) / rel : 1));
            b[s0 + i] += (float) (amp * Math.max(0, env) * wave(w, ph));
        }
    }

    static void tone(float[] b, double t0, double dur, double f, int w, double amp, double att, double rel) {
        tone(b, t0, dur, t -> f, w, amp, att, rel);
    }

    /** A sine that starts at full volume and dies away (time constant decay seconds). */
    static void ring(float[] b, double t0, double f, double amp, double decay) {
        int s0 = (int) Math.round(t0 * SR);
        for (int i = 0; s0 + i < b.length; i++) {
            double t = i / (double) SR, e = Math.exp(-t / decay);
            if (e < 1e-4) break;
            double a = i < 40 ? i / 40.0 : 1; // tiny fade-in so it doesn't click
            b[s0 + i] += (float) (amp * a * e * Math.sin(2 * Math.PI * f * t));
        }
    }

    /** A struck metal bell: several out-of-tune partials, plus the click of the hammer. */
    static void bell(float[] b, double t0, double f0, double[][] modes, double amp, Random r) {
        for (double[] m : modes) ring(b, t0, f0 * m[0], amp * m[1], m[2]);
        noise(b, t0, .006, amp * .25, r);
    }

    static void noise(float[] b, double t0, double dur, double amp, Random r) {
        int s0 = (int) Math.round(t0 * SR), n = (int) Math.round(dur * SR);
        for (int i = 0; i < n && s0 + i < b.length; i++) b[s0 + i] += (float) (amp * (1 - i / (double) n) * (r.nextDouble() * 2 - 1));
    }

    /** Low-pass then high-pass filter over the whole buffer. */
    static void filter(float[] b, double lowpass, double highpass) {
        double a = lowpass > 0 ? 1 - Math.exp(-2 * Math.PI * lowpass / SR) : 1, y = 0;
        double hb = highpass > 0 ? Math.exp(-2 * Math.PI * highpass / SR) : 0, hx = 0, hy = 0;
        for (int i = 0; i < b.length; i++) {
            y += a * (b[i] - y);
            double out = y;
            if (highpass > 0) { double v = hb * (hy + out - hx); hx = out; hy = v; out = v; }
            b[i] = (float) out;
        }
    }

    static float[] normalize(float[] b, double peak) {
        double m = 1e-9;
        for (float v : b) m = Math.max(m, Math.abs(v));
        for (int i = 0; i < b.length; i++) b[i] = (float) (b[i] * peak / m);
        return b;
    }

    /** For rhythmic loops: anything that rings past the end wraps round onto the start. */
    static float[] wrap(float[] raw, double period) {
        int n = (int) Math.round(period * SR);
        float[] out = new float[n];
        for (int i = 0; i < raw.length; i++) out[i % n] += raw[i];
        return out;
    }

    /** For continuous loops: blend the overrun into the start so there's no click at the join. */
    static float[] crossfade(float[] raw, double period, double fade) {
        int n = (int) Math.round(period * SR), x = (int) Math.round(fade * SR);
        float[] out = new float[n];
        System.arraycopy(raw, 0, out, 0, n);
        for (int i = 0; i < x && n + i < raw.length; i++) {
            double a = i / (double) x;
            out[i] = (float) (raw[i] * a + raw[n + i] * (1 - a));
        }
        return out;
    }

    // ================= bells & horns =================

    static final double[][] SMALL_BELL = {{1, 1, 1.1}, {1.0042, .7, 1.1}, {2.31, .45, .55}, {3.86, .25, .3}, {5.42, .12, .18}};

    static float[] bikeBell() {
        Random r = new Random(1);
        float[] b = buf(1.7);
        bell(b, 0, 2350, SMALL_BELL, .5, r);
        bell(b, .2, 2350, SMALL_BELL, .45, r);
        return normalize(b, .9);
    }

    static float[] rotaryBell() {
        Random r = new Random(2);
        float[] b = buf(1.9);
        for (double t = 0; t < .85; t += 1 / 22.0) bell(b, t, 2350, SMALL_BELL, .3 + r.nextDouble() * .12, r);
        return normalize(b, .9);
    }

    static float[] tramGong() {
        Random r = new Random(3);
        double[][] modes = {{1, 1, 2.2}, {1.008, .6, 2.2}, {1.98, .35, 1.2}, {2.73, .4, .9}, {3.95, .22, .5}, {5.3, .12, .3}};
        float[] b = buf(3.3);
        for (double t : new double[]{0, .42}) {
            bell(b, t, 620, modes, .45, r);
            ring(b, t, 155, .35, .15); // the weight of the clapper
        }
        return normalize(b, .92);
    }

    static float[] electricBell() {
        Random r = new Random(4);
        double[][] modes = {{1, 1, .6}, {1.006, .6, .6}, {2.4, .35, .3}, {4.1, .15, .15}};
        float[] b = buf(2.4);
        for (double t = 0; t < 1.6; t += 1 / 19.0) bell(b, t, 1180, modes, .25 + r.nextDouble() * .05, r);
        return normalize(b, .9);
    }

    static float[] honk() {
        float[] b = buf(.85);
        tone(b, 0, .28, t -> 330 + 50 * Math.min(1, t / .05), SAW, .5, .015, .04);
        tone(b, .38, .36, t -> 335 + 55 * Math.min(1, t / .05) - 30 * Math.max(0, t - .25) / .11, SAW, .5, .015, .05);
        float[] dry = b.clone();
        filter(b, 1400, 500);
        for (int i = 0; i < b.length; i++) b[i] = (float) Math.tanh(2 * b[i] + .25 * dry[i]);
        return normalize(b, .9);
    }

    static float[] airHorn() {
        float[] b = buf(1.25);
        for (double f : new double[]{330, 415, 494}) tone(b, 0, 1.15, t -> f * (1 - .03 * Math.max(0, t - .95) / .2), SAW, .3, .02, .08);
        for (int i = 0; i < b.length; i++) b[i] = (float) Math.tanh(1.8 * b[i]);
        filter(b, 5000, 120);
        return normalize(b, .95);
    }

    // ================= alerts =================

    static void vibe(float[] b, double t0, double f, double amp, double decay) {
        ring(b, t0, f, amp, decay);
        ring(b, t0, f * 4, amp * .22, decay * .25);
    }

    static float[] cyclist() {
        float[] b = buf(1.5);
        vibe(b, 0, 1175, .5, .7);
        vibe(b, .3, 932, .5, .8);
        return normalize(b, .8);
    }

    static float[] attention() {
        float[] b = buf(2.3);
        vibe(b, 0, 784, .45, .9);
        vibe(b, .28, 988, .45, .9);
        vibe(b, .56, 1175, .45, 1.1);
        return normalize(b, .85);
    }

    static float[] reversing() {
        float[] b = buf(1.0);
        tone(b, 0, .5, 1050, SQUARE, .6, .005, .01);
        return normalize(b, .85);
    }

    static float[] klaxon() {
        float[] b = buf(2.6);
        for (double t0 : new double[]{0, 1.3}) {
            float[] k = buf(1.05);
            tone(k, 0, 1.0, t -> { double x = Math.min(1, t / .45); return 190 + 250 * x * x * (3 - 2 * x); }, SAW, .5, .02, .12);
            for (int i = 0; i < k.length; i++) {
                double t = i / (double) SR;
                k[i] = (float) Math.tanh(2.5 * k[i] * (.75 + .25 * Math.sin(2 * Math.PI * 70 * t)));
            }
            int s0 = (int) (t0 * SR);
            for (int i = 0; i < k.length && s0 + i < b.length; i++) b[s0 + i] += k[i];
        }
        filter(b, 3500, 100);
        return normalize(b, .92);
    }

    static float[] ping() {
        float[] b = buf(1.0);
        ring(b, 0, 1760, .6, .45);
        ring(b, 0, 3520, .2, .18);
        return normalize(b, .75);
    }

    // ================= personal safety =================

    /** Piercing fast warble like a pocket attack alarm. */
    static float[] personalAlarm() {
        float[] raw = buf(2.06);
        tone(raw, 0, 2.06, t -> { double x = 9 * t; return 3400 + 800 * (1 - 4 * Math.abs(x - Math.floor(x) - .5)); }, SOFTSQ, .9, 0, 0);
        return normalize(crossfade(raw, 2.0, .05), 1.0);
    }

    static float[] sosVoice() {
        float[] raw = buf(6.45);
        tone(raw, 0, 6.45, t -> 1200 + 450 * Math.sin(2 * Math.PI * t / 1.6), SQUARE, .5, 0, 0);
        return normalize(crossfade(raw, 6.4, .05), .55); // quieter, so the voice is heard over it
    }

    static float[] sosMorse() {
        double u = .1, t = 0;
        float[] raw = buf(3.4);
        String code = "...---...";
        for (int i = 0; i < code.length(); i++) {
            double len = code.charAt(i) == '.' ? u : 3 * u;
            tone(raw, t, len, 880, SOFTSQ, .8, .004, .008);
            t += len + u;
            if (i == 2 || i == 5) t += 2 * u; // gap between letters
        }
        return normalize(wrap(raw, 3.4), .95);
    }

    static float[] whistle() {
        Random r = new Random(5);
        float[] b = buf(1.4);
        double[][] blasts = {{0, .18}, {.28, .18}, {.56, .7}};
        for (double[] bl : blasts) {
            tone(b, bl[0], bl[1], t -> 2900 + 140 * Math.sin(2 * Math.PI * 32 * t), SINE, .7, .01, .03);
            tone(b, bl[0], bl[1], t -> 5800 + 280 * Math.sin(2 * Math.PI * 32 * t), SINE, .12, .01, .03);
            float[] n = buf(bl[1]);
            noise(n, 0, bl[1], .2, r);
            filter(n, 0, 3000);
            int s0 = (int) (bl[0] * SR);
            for (int i = 0; i < n.length; i++) b[s0 + i] += n[i] * (float) Math.min(1, (n.length - i) / (.03 * SR));
        }
        return normalize(b, .9);
    }

    // ================= cockpit =================

    static void chime(float[] b, double t0, double f, double amp, double decay) {
        ring(b, t0, f, amp * .7, decay);
        ring(b, t0, f * 2, amp * .25, decay * .6);
        ring(b, t0, f * 3.01, amp * .1, decay * .4);
    }

    static float[] masterWarning() {
        float[] raw = buf(2.5);
        for (int i = 0; i < 4; i++) chime(raw, i * .22, 1320, .6, .3);
        return normalize(wrap(raw, .88), .85);
    }

    static float[] masterCaution() {
        float[] b = buf(2.2);
        chime(b, 0, 990, .7, .7);
        return normalize(b, .8);
    }

    static float[] autopilotOff() {
        float[] b = buf(1.6);
        F f = t -> 765 + 115 * Math.tanh(6 * Math.sin(2 * Math.PI * 8 * t));
        tone(b, 0, 1.5, f, TRI, .6, .02, .1);
        tone(b, 0, 1.5, t -> 2 * f.at(t), SINE, .18, .02, .1);
        return normalize(b, .85);
    }

    static float[] altitude() {
        float[] b = buf(1.7);
        for (double f : new double[]{523.25, 659.25, 783.99}) {
            tone(b, 0, 1.5, f, SINE, .3, .02, .3);
            tone(b, 0, 1.5, f * 2, SINE, .06, .02, .3);
        }
        return normalize(b, .8);
    }

    static float[] seatbelt() {
        float[] b = buf(2.0);
        vibe(b, 0, 1175, .5, .8);
        vibe(b, .45, 880, .5, .9);
        return normalize(b, .8);
    }

    static float[] pullUp() {
        float[] raw = buf(2.4);
        for (double t0 : new double[]{0, .42}) tone(raw, t0, .32, t -> 360 * Math.pow(980 / 360.0, t / .32), SAW, .45, .02, .06);
        filter(raw, 4000, 150);
        return normalize(wrap(raw, 2.4), .7);
    }

    static float[] stall() {
        float[] raw = buf(2.2);
        for (double t = 0; t < 2.0 - 1e-9; t += 1 / 24.0) {
            ring(raw, t, 95, .5, .025);
            ring(raw, t, 190, .2, .015);
        }
        return normalize(wrap(raw, 2.0), .6);
    }

    static float[] overspeed() {
        Random r = new Random(6);
        float[] raw = buf(1.1);
        for (int i = 0; i < 10; i++) {
            noise(raw, i * .1, .006, .6, r);
            ring(raw, i * .1, 1800, .3, .01);
        }
        return normalize(wrap(raw, 1.0), .85);
    }

    // ================= fighter jet =================

    static float[] growl() {
        Random r = new Random(7);
        float[] raw = buf(2.1);
        tone(raw, 0, 2.1, 420, TRI, .5, 0, 0);
        tone(raw, 0, 2.1, 840, SINE, .15, 0, 0);
        for (int i = 0; i < raw.length; i++) {
            double t = i / (double) SR;
            raw[i] = (float) (raw[i] * (.6 + .4 * Math.sin(2 * Math.PI * 23 * t + 2 * Math.sin(2 * Math.PI * 3 * t))) + .04 * (r.nextDouble() * 2 - 1));
        }
        return normalize(crossfade(raw, 2.0, .1), .85);
    }

    static float[] missileLock() {
        float[] raw = buf(3.7);
        double t = 0;
        while (t < 2.2) {
            tone(raw, t, .045, 1150, SOFTSQ, .7, .003, .006);
            t += .25 - .18 * (t / 2.2);
        }
        tone(raw, 2.25, 1.3, 1150, SOFTSQ, .7, .005, .01);
        return normalize(wrap(raw, 3.6), .9);
    }

    static float[] missileWarning() {
        float[] raw = buf(1.25);
        tone(raw, 0, 1.25, t -> (Math.floor(t / .06) % 2 == 0) ? 950 : 1350, SOFTSQ, .7, 0, 0);
        return normalize(crossfade(raw, 1.2, .05), .9);
    }

    static float[] flyby() {
        Random r = new Random(8);
        float[] b = buf(3.6);
        double y = 0;
        for (int i = 0; i < b.length; i++) {
            double t = i / (double) SR, near = Math.exp(-Math.pow((t - 1.6) / .7, 2));
            double cut = 350 + 3800 * near;
            double a = 1 - Math.exp(-2 * Math.PI * cut / SR);
            y += a * ((r.nextDouble() * 2 - 1) - y);
            b[i] = (float) (y * near * 1.6);
        }
        tone(b, 0, 3.5, t -> 2200 - 600 / (1 + Math.exp(-(t - 1.6) * 6)), SINE, .05, .8, .8); // turbine whine dropping as it passes
        return normalize(b, .95);
    }

    private Sounds() { }
}
