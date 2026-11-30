package com.handlebar.soundboard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int N = Sounds.ALL.length;
    private static final int ALARM = indexOf("alarm");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Engine engine;
    private SharedPreferences prefs;
    private final LinearLayout[] tiles = new LinearLayout[N];
    private final TextView[] hints = new TextView[N];
    private final int[] shown = new int[N]; // 0 idle, 1 sounding, 2 not loaded
    private Button alarmBtn, stopBar;
    private TextView handlebarText, loading;
    private boolean alarmShown, stopShown;
    private int blink;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 100);
        }
    };

    static int indexOf(String id) {
        for (int i = 0; i < Sounds.ALL.length; i++) if (Sounds.ALL[i].id.equals(id)) return i;
        return 0;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("hs", MODE_PRIVATE);
        engine = Engine.get(this);
        android.content.Context app = getApplicationContext();
        engine.listener = any -> {
            Intent i = new Intent(app, SoundService.class);
            try {
                if (any) app.startForegroundService(i.setAction(SoundService.ACT_HOLD));
                else app.startService(i.setAction(SoundService.ACT_RELEASE));
            } catch (Exception ignored) { } // the sound still plays; it just may stop if the phone sleeps
        };
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        setContentView(build());
        applyScreenOn();
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotif", false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("askedNotif", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }

    // ---------------- layout ----------------

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = Ui.col(this);
        int pad = Ui.dp(this, 16);
        page.setPadding(pad, pad, pad, Ui.dp(this, 96));
        scroll.addView(page);
        root.addView(scroll);

        stopBar = Ui.button(this, "Stop all sounds", Ui.STOP, 0xFF111111, 0);
        stopBar.setTextSize(18);
        stopBar.setVisibility(View.GONE);
        stopBar.setOnClickListener(v -> engine.stopAll());
        FrameLayout.LayoutParams sb = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 60), Gravity.BOTTOM);
        sb.leftMargin = sb.rightMargin = sb.bottomMargin = pad;
        root.addView(stopBar, sb);

        root.setOnApplyWindowInsetsListener((v, in) -> {
            page.setPadding(pad, pad + in.getSystemWindowInsetTop(), pad, Ui.dp(this, 96) + in.getSystemWindowInsetBottom());
            sb.bottomMargin = pad + in.getSystemWindowInsetBottom();
            stopBar.setLayoutParams(sb);
            return in;
        });

        TextView title = Ui.title(this, "Handlebar Soundboard", 28);
        page.addView(title);
        page.addView(Ui.text(this, "Tap to play. Sounds marked ∞ keep going until you tap them again.", 14, Ui.MUTE), Ui.lp(Ui.dp(this, 2)));
        loading = Ui.text(this, "Making sounds…", 13, Ui.ACCENT);
        page.addView(loading, Ui.lp(Ui.dp(this, 4)));

        // the big one
        alarmBtn = Ui.button(this, "", Ui.STOP, 0xFFFFFFFF, 0);
        alarmBtn.setTextSize(22);
        alarmBtn.setMinHeight(Ui.dp(this, 92));
        alarmBtn.setOnClickListener(v -> engine.tap(ALARM));
        page.addView(alarmBtn, Ui.lp(Ui.dp(this, 16)));
        styleAlarm(false);

        for (int g = 0; g < Sounds.GROUPS.length; g++) {
            TextView h = Ui.title(this, Sounds.GROUPS[g], 20);
            h.setTextColor(Sounds.GROUP_COLOURS[g]);
            page.addView(h, Ui.lp(Ui.dp(this, 24)));
            LinearLayout row = null;
            int col = 0;
            for (int i = 0; i < N; i++) {
                if (Sounds.ALL[i].group != g) continue;
                if (col % 2 == 0) {
                    row = Ui.row(this);
                    row.setGravity(Gravity.TOP);
                    page.addView(row, Ui.lp(Ui.dp(this, 10)));
                }
                row.addView(tile(i), Ui.weight(col % 2 == 1 ? Ui.dp(this, 10) : 0));
                col++;
            }
            if (col % 2 == 1 && row != null) row.addView(new View(this), Ui.weight(Ui.dp(this, 10)));
        }

        page.addView(settings(), Ui.lp(Ui.dp(this, 28)));
        page.addView(Ui.text(this, "All sounds are made by this app: they're imitations, not real recordings. "
                + "Spoken lines use your phone's text-to-speech voice. "
                + "The alarm is loud: keep the phone away from ears.", 13, Ui.MUTE), Ui.lp(Ui.dp(this, 16)));
        return root;
    }

    private View tile(int i) {
        Sounds.Def d = Sounds.ALL[i];
        LinearLayout t = Ui.col(this);
        t.setMinimumHeight(Ui.dp(this, 76));
        t.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 12);
        t.setPadding(p, p, p, p);
        TextView name = Ui.text(this, d.name + (d.loop ? "  ∞" : ""), 16, Ui.INK);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        t.addView(name);
        TextView hint = Ui.text(this, hint(d), 12, Ui.MUTE);
        t.addView(hint);
        hints[i] = hint;
        tiles[i] = t;
        t.setClickable(true);
        t.setOnClickListener(v -> engine.tap(i));
        t.setOnLongClickListener(v -> { askHandlebar(i); return true; });
        shown[i] = -1;
        return t;
    }

    private static String hint(Sounds.Def d) {
        if (d.loop && d.speaks()) return "Loops · speaks";
        if (d.loop) return "Loops";
        if (d.speaks()) return "Speaks";
        return "Tap";
    }

    private View settings() {
        LinearLayout c = Ui.col(this);
        c.setBackground(Ui.box(this, Ui.PANEL, Ui.LINE, 16));
        int p = Ui.dp(this, 16);
        c.setPadding(p, p, p, p);
        c.addView(Ui.title(this, "Settings", 20));
        c.addView(toggle("Handlebar button", "handlebar", false, on -> refreshHandlebarText()), Ui.lp(Ui.dp(this, 8)));
        handlebarText = Ui.text(this, "", 13, Ui.MUTE);
        c.addView(handlebarText);
        refreshHandlebarText();
        c.addView(toggle("Turn volume right up for alarms", "boost", true, on -> { }), Ui.lp(Ui.dp(this, 12)));
        c.addView(Ui.text(this, "Personal alarm, SOS voice and SOS Morse play at full volume, then put it back when stopped.", 13, Ui.MUTE));
        c.addView(toggle("Keep the screen on", "screenOn", false, on -> applyScreenOn()), Ui.lp(Ui.dp(this, 12)));
        c.addView(Ui.text(this, "Handy with the handlebar button, or with the phone in a bar mount.", 13, Ui.MUTE));
        return c;
    }

    interface OnToggle { void on(boolean v); }

    private View toggle(String label, String key, boolean def, OnToggle after) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(Ui.INK);
        s.setTextSize(16);
        s.setMinHeight(Ui.dp(this, 48));
        s.setChecked(prefs.getBoolean(key, def));
        int[][] states = {new int[]{android.R.attr.state_checked}, new int[]{}};
        s.setThumbTintList(new ColorStateList(states, new int[]{Ui.ACCENT, 0xFFBBBBBB}));
        s.setTrackTintList(new ColorStateList(states, new int[]{0x88FFB347, 0xFF555555}));
        s.setOnCheckedChangeListener((b, on) -> { prefs.edit().putBoolean(key, on).apply(); after.on(on); });
        return s;
    }

    private int handlebarSound() { return indexOf(prefs.getString("handlebarSound", "bell")); }

    private void refreshHandlebarText() {
        String name = Sounds.ALL[handlebarSound()].name;
        handlebarText.setText(prefs.getBoolean("handlebar", false)
                ? "Volume-up plays “" + name + "” while this app is open. A cheap Bluetooth camera-shutter remote on your handlebars does the same. Long-press any sound to choose a different one."
                : "Turn on to play “" + name + "” with the volume-up button, or a Bluetooth camera-shutter remote mounted on your handlebars.");
    }

    private void askHandlebar(int i) {
        new AlertDialog.Builder(this)
                .setTitle(Sounds.ALL[i].name)
                .setMessage("Play this sound with the handlebar button (volume-up)?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use it", (d, w) -> {
                    prefs.edit().putString("handlebarSound", Sounds.ALL[i].id).putBoolean("handlebar", true).apply();
                    recreate();
                })
                .show();
    }

    private void applyScreenOn() {
        if (prefs.getBoolean("screenOn", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    // ---------------- handlebar button ----------------

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP && prefs.getBoolean("handlebar", false)) {
            if (e.getRepeatCount() == 0) engine.tap(handlebarSound());
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP && prefs.getBoolean("handlebar", false)) return true;
        return super.onKeyUp(code, e);
    }

    // ---------------- live state ----------------

    private void styleAlarm(boolean on) {
        alarmBtn.setText(on ? "ALARM ON · tap to stop" : "PERSONAL ALARM");
        alarmBtn.setBackground(Ui.box(this, on ? (blink % 6 < 3 ? 0xFFFF453A : 0xFFB0201A) : 0xFF8E1B16, on ? 0xFFFFFFFF : 0xFFFF453A, 18));
    }

    private void refresh() {
        int ready = engine.loaded;
        loading.setVisibility(ready >= N ? View.GONE : View.VISIBLE);
        if (ready < N) loading.setText("Making sounds… " + ready + " of " + N + " (only the first time)");
        for (int i = 0; i < N; i++) {
            int state = !engine.ready(i) ? 2 : engine.isSounding(i) ? 1 : 0;
            if (state == shown[i]) continue;
            shown[i] = state;
            int col = Sounds.GROUP_COLOURS[Sounds.ALL[i].group];
            tiles[i].setBackground(state == 1 ? Ui.box(this, col, 0, 14) : Ui.box(this, Ui.PANEL, Ui.LINE, 14));
            tiles[i].setAlpha(state == 2 ? .45f : 1f);
            ((TextView) tiles[i].getChildAt(0)).setTextColor(state == 1 ? 0xFF111111 : Ui.INK);
            hints[i].setTextColor(state == 1 ? 0xAA111111 : Ui.MUTE);
            Sounds.Def d = Sounds.ALL[i];
            hints[i].setText(state == 1 && d.loop ? "Playing · tap to stop" : hint(d));
        }
        boolean alarm = engine.isLooping(ALARM);
        blink++;
        if (alarm || alarm != alarmShown) { styleAlarm(alarm); alarmShown = alarm; }
        boolean any = engine.anySounding();
        if (any != stopShown) { stopBar.setVisibility(any ? View.VISIBLE : View.GONE); stopShown = any; }
    }
}
