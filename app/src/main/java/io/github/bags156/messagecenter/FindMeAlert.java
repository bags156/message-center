package io.github.bags156.messagecenter;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;

/**
 * The /findme screen: over the lock screen (and it wakes the screen), "Here I am!", who's looking
 * when notifications may show it, and a big Found it. A volume key stops it too. It closes itself
 * when the ringing ends. When the phone's unlocked and in use, Android shows the alert as a popup
 * instead. No settings or chats behind it: nothing here needs the phone unlocked.
 */
public final class FindMeAlert extends Activity {
    private static WeakReference<FindMeAlert> showing = new WeakReference<>(null);
    static final String WHO = "who";

    /** Closes the screen if it's up (the ringing ended). */
    static void close() { FindMeAlert a = showing.get(); if (a != null && !a.isFinishing()) a.finish(); }
    static boolean up() { FindMeAlert a = showing.get(); return a != null && !a.isFinishing(); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!FindMyPhone.ringing()) { finish(); return; }
        showing = new WeakReference<>(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xff111014);
        int pad = dp(32);
        root.setPadding(pad, pad, pad, pad);
        TextView bell = text("\uD83D\uDD14", 88, Color.WHITE, false);
        TextView title = text("Here I am!", 40, Color.WHITE, true);
        String who = getIntent().getStringExtra(WHO);
        TextView line = text(who == null || who.isEmpty() ? "Someone's looking for this phone." : who + " is looking for this phone.", 18, 0xffb9b3c2, false);
        line.setPadding(0, dp(10), 0, dp(40));
        TextView found = text("Found it", 22, 0xff111014, true);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0xffffffff);
        pill.setCornerRadius(dp(40));
        found.setBackground(pill);
        found.setPadding(dp(48), dp(18), dp(48), dp(18));
        found.setContentDescription("Found it. Stops the ringing.");
        found.setOnClickListener(v -> { FindMyPhone.stop(this); finish(); });
        TextView hint = text("Or press a volume key.", 14, 0xff8d8696, false);
        hint.setPadding(0, dp(18), 0, 0);
        for (View v : new View[] { bell, title, line, found, hint }) root.addView(v);
        setContentView(root);
    }
    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) { FindMyPhone.stop(this); finish(); return true; }
        return super.onKeyDown(code, e);
    }
    @Override protected void onDestroy() { if (showing.get() == this) showing = new WeakReference<>(null); super.onDestroy(); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
