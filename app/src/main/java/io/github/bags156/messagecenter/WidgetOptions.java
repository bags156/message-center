package io.github.bags156.messagecenter;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;

/**
 * The widget's options, from holding it on the home screen (Settings or the pencil, depending on the
 * launcher): which chats come first, and whether it shows their messages. The same two settings as
 * Settings › Appearance; they apply to every Message Center widget.
 */
public final class WidgetOptions extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        // The widget stays whatever's chosen (or not): adding one never needs this screen.
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        // Built with the dialog's theme, not this see-through activity's (whose text is white, even on a light dialog).
        AlertDialog.Builder dialog = new AlertDialog.Builder(this, R.style.AppDialog);
        Context ui = dialog.getContext();
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        RadioGroup order = new RadioGroup(ui);
        String now = MessagesWidget.order(this);
        RadioButton[] buttons = new RadioButton[MessagesWidget.ORDERS.length];
        boolean any = false;
        for (int i = 0; i < MessagesWidget.ORDERS.length; i++) {
            RadioButton b = new RadioButton(ui);
            b.setId(View.generateViewId());
            buttons[i] = b;
            b.setText(MessagesWidget.ORDER_LABELS[i]);
            b.setTextSize(16);
            order.addView(b);
            if (MessagesWidget.ORDERS[i].equals(now)) { b.setChecked(true); any = true; }
        }
        if (!any) buttons[0].setChecked(true);
        box.addView(order);
        Switch previews = new Switch(ui);
        previews.setText("Show each chat's newest message");
        previews.setTextSize(16);
        previews.setChecked(MessagesWidget.previews(this));
        previews.setPadding(0, pad / 2, 0, 0);
        box.addView(previews);
        dialog
            .setTitle("Widget")
            .setView(box)
            .setPositiveButton("Done", (d, w) -> {
                for (int i = 0; i < buttons.length; i++) if (buttons[i].isChecked()) MessagesWidget.setOrder(this, MessagesWidget.ORDERS[i]);
                MessagesWidget.setPreviews(this, previews.isChecked());
            })
            .setNegativeButton("Cancel", null)
            .setOnDismissListener(d -> finish())
            .show();
    }
}
