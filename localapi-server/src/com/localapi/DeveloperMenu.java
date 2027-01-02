package com.localapi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * In-app "Developer" menu. Shown from the injected settings row.
 *
 * <p>Uses a simple choice list (many choices) instead of a single command
 * panel. Each choice opens a focused action. Best-effort.</p>
 */
public final class DeveloperMenu {

    private DeveloperMenu() {}

    public static void show(final Activity activity) {
        if (activity == null) return;
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                showNow(activity);
            } else {
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        showNow(activity);
                    }
                });
            }
        } catch (Throwable t) {
            L.w("devmenu: dispatch failed: " + t);
        }
    }

    private static void showNow(final Activity activity) {
        try {
            final String[] items = new String[] {
                    "Console (logs)",
                    "Dump view tree",
                    "Run command...",
                    "Show diagnostics path",
                    "Close"
            };
            AlertDialog.Builder b = new AlertDialog.Builder(activity);
            b.setTitle("Developer");
            b.setItems(items, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    try {
                        if (which == 0) {
                            DeveloperConsole.show(activity);
                        } else if (which == 1) {
                            DeveloperConsole.dumpViewTree(activity);
                        } else if (which == 2) {
                            promptCommand(activity);
                        } else if (which == 3) {
                            BmUI.dialog(activity, "Diagnostics",
                                    "127.0.0.1:18080/localapi/diagnostics");
                        } else {
                            dialog.dismiss();
                        }
                    } catch (Throwable t) {
                        L.w("devmenu: choice failed: " + t);
                    }
                }
            });
            b.setNegativeButton("Close", null);
            b.show();
            L.i("devmenu: shown");
        } catch (Throwable t) {
            L.w("devmenu: show failed: " + t);
        }
    }

    private static void promptCommand(final Activity activity) {
        try {
            final EditText input = new EditText(activity);
            input.setHint("command (help)");
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(input, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            final TextView result = new TextView(activity);
            result.setTextSize(9f);
            root.addView(result, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            AlertDialog.Builder b = new AlertDialog.Builder(activity);
            b.setTitle("Run command");
            b.setView(root);
            b.setPositiveButton("Run", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    try {
                        String r = UiControl.run(activity, input.getText().toString());
                        result.setText(r);
                        BmUI.toast(activity, r, false);
                    } catch (Throwable t) {
                        result.setText("error: " + t);
                    }
                }
            });
            b.setNegativeButton("Close", null);
            b.show();
        } catch (Throwable t) {
            L.w("devmenu: prompt failed: " + t);
        }
    }
}
