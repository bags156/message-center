package io.github.bags156.messagecenter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * "Translate offline" in any app's text-selection menu: the words chosen, translated on this phone with the
 * app's own translator (nothing goes online but a language pack the first time). Copy it, or, where the
 * text can be edited, put the translation in its place. The language it's translated into can be changed
 * (and is remembered).
 */
public class TranslateTextActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean gone = new AtomicBoolean();
    private AlertDialog dialog;
    private TextView translated, about;
    private String words = "", target = "", result = "";
    private boolean readOnly;
    /** The open dialog, for the on-device test. */
    static volatile AlertDialog shown;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Diagnostics.init(this);
        CharSequence chosen = getIntent().getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        readOnly = getIntent().getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
        words = chosen == null ? "" : chosen.toString().trim();
        if (words.isEmpty()) { finish(); return; }
        if (words.length() > 12000) words = words.substring(0, 12000);
        target = getSharedPreferences("paired", MODE_PRIVATE).getString("process_text_to", "");
        if (target.isEmpty() || !Translation.languages(this).contains(target)) target = Translation.defaultLanguage(this);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int pad = Math.round(22 * density); box.setPadding(pad, Math.round(6 * density), pad, 0);
        TextView original = new TextView(this); original.setText(words); original.setTextSize(13); original.setMaxLines(3); original.setEllipsize(TextUtils.TruncateAt.END);
        original.setTextColor(getColor(R.color.dialog_muted)); box.addView(original);
        translated = new TextView(this); translated.setTextSize(17); translated.setTextColor(getColor(R.color.dialog_text)); translated.setTextIsSelectable(true); translated.setTag("translate-result");
        translated.setPadding(0, Math.round(12 * density), 0, Math.round(8 * density)); box.addView(translated);
        about = new TextView(this); about.setTextSize(12); about.setTextColor(getColor(R.color.dialog_muted)); box.addView(about);
        TextView change = new TextView(this); change.setText("Translate into another language"); change.setTextSize(14); change.setTextColor(getColor(R.color.dialog_accent));
        change.setPadding(0, Math.round(12 * density), 0, Math.round(4 * density)); change.setOnClickListener(v -> chooseLanguage()); box.addView(change);
        AlertDialog.Builder b = new AlertDialog.Builder(this, R.style.AppDialog).setTitle("Translate").setView(box)
            .setPositiveButton("Copy", null).setNegativeButton("Close", (d, w) -> finish()).setOnCancelListener(d -> finish());
        if (!readOnly) b.setNeutralButton("Replace", null);
        dialog = b.create(); dialog.setOnDismissListener(d -> { if (!isChangingConfigurations()) finish(); });
        dialog.show(); shown = dialog;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> copy());
        if (!readOnly) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> replace());
        buttons(false);
        translate();
    }

    private void buttons(boolean ready) {
        Button copy = dialog.getButton(AlertDialog.BUTTON_POSITIVE); if (copy != null) copy.setEnabled(ready);
        Button swap = dialog.getButton(AlertDialog.BUTTON_NEUTRAL); if (swap != null) swap.setEnabled(ready);
    }

    private void translate() {
        result = ""; buttons(false);
        translated.setText("Translating on your phone…"); about.setText("Into " + Translation.label(target));
        String into = target;
        Translation.worker.urgent(() -> {
            Translation.Result r = null; String problem = null; Translation.NeedsData needs = null;
            try { r = Translation.translate(this, words, "", into, said -> ui.post(() -> { if (result.isEmpty() && !gone.get()) translated.setText(said); }), gone::get); }
            catch (CancellationException e) { return; }
            catch (Translation.NeedsData e) { needs = e; }
            catch (Translation.Problem e) { problem = e.getMessage(); }
            catch (Exception e) { problem = "Couldn't translate that on this phone."; }
            Translation.Result done = r; String p = problem; Translation.NeedsData ask = needs;
            ui.post(() -> {
                if (gone.get() || !into.equals(target)) return;
                if (ask != null) { translated.setText(ask.getMessage()); about.setText("Tap Copy to download it now over mobile data.");
                    Button go = dialog.getButton(AlertDialog.BUTTON_POSITIVE); go.setText("Download"); go.setEnabled(true);
                    go.setOnClickListener(v -> { Translation.allowOnce(ask.pairs); go.setText("Copy"); go.setOnClickListener(x -> copy()); translate(); }); return; }
                if (p != null) { translated.setText(p); about.setText(""); return; }
                if (done.same) { translated.setText(words); about.setText("This is already in " + Translation.label(into) + ". Choose another language below."); return; }
                result = done.text; translated.setText(result);
                about.setText(Translation.label(done.from) + " → " + Translation.label(done.to) + " · translated on this phone");
                buttons(true);
            });
        });
    }

    private void chooseLanguage() {
        List<String> codes = new ArrayList<>(Translation.languages(this));
        codes.sort((a, b) -> Translation.label(a).compareToIgnoreCase(Translation.label(b)));
        String[] names = new String[codes.size()]; int now = -1;
        for (int i = 0; i < codes.size(); i++) { names[i] = Translation.label(codes.get(i)); if (codes.get(i).equals(target)) now = i; }
        new AlertDialog.Builder(this, R.style.AppDialog).setTitle("Translate into").setSingleChoiceItems(names, now, (d, which) -> {
            d.dismiss(); target = codes.get(which);
            getSharedPreferences("paired", MODE_PRIVATE).edit().putString("process_text_to", target).apply();
            translate();
        }).setNegativeButton("Cancel", null).show();
    }

    private void copy() {
        if (result.isEmpty()) return;
        ClipboardManager clip = getSystemService(ClipboardManager.class);
        if (clip != null) clip.setPrimaryClip(ClipData.newPlainText("Translation", result));
        Toast.makeText(this, "Translation copied", Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Where the text can be edited: the translation takes the place of what was chosen. */
    private void replace() {
        if (result.isEmpty() || readOnly) return;
        setResult(RESULT_OK, new Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, result));
        finish();
    }

    @Override protected void onDestroy() { gone.set(true); ui.removeCallbacksAndMessages(null); if (shown == dialog) shown = null; if (dialog != null && dialog.isShowing()) dialog.dismiss(); super.onDestroy(); }
}
