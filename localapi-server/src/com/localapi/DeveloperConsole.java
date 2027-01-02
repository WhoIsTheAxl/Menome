package com.localapi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.text.InputType;

/**
 * In-app developer console for taking control of the Blockman GO UI at runtime.
 *
 * <p>Shows a dialog with the recent log tail and buttons to refresh, clear,
 * dump the current activity's view tree, and close. Best-effort: every failure
 * is swallowed and logged so the game keeps running.
 */
public final class DeveloperConsole {

    private DeveloperConsole() {}

    /** Show the console on the UI thread. Safe to call from any thread. */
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
            L.w("devconsole: dispatch failed: " + t);
        }
    }

    private static void showNow(final Activity activity) {
        try {
            AlertDialog.Builder builder = new AlertDialog.Builder(activity);
            builder.setTitle("Developer console");

            final LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);

            final TextView logView = new TextView(activity);
            logView.setText(L.dumpRecent(200));
            logView.setTextSize(9f);
            logView.setTypeface(Typeface.MONOSPACE);
            logView.setPadding(8, 8, 8, 8);

            final ScrollView scroll = new ScrollView(activity);
            scroll.addView(logView, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            final LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);

            Button refresh = new Button(activity);
            refresh.setText("Refresh");
            refresh.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try { logView.setText(L.dumpRecent(200)); } catch (Throwable ignored) {}
                }
            });
            btnRow.addView(refresh, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button clear = new Button(activity);
            clear.setText("Clear");
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try { L.clearRing(); logView.setText(""); } catch (Throwable ignored) {}
                }
            });
            btnRow.addView(clear, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button dump = new Button(activity);
            dump.setText("Dump views");
            dump.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dumpViewTree(activity);
                }
            });
            btnRow.addView(dump, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            root.addView(btnRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            // Command input row.
            final LinearLayout cmdRow = new LinearLayout(activity);
            cmdRow.setOrientation(LinearLayout.HORIZONTAL);
            final EditText cmdInput = new EditText(activity);
            cmdInput.setHint("command (help)");
            cmdInput.setInputType(InputType.TYPE_CLASS_TEXT);
            cmdRow.addView(cmdInput, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView cmdResult = new TextView(activity);
            cmdResult.setTextSize(9f);
            cmdResult.setTypeface(Typeface.MONOSPACE);
            cmdResult.setPadding(8, 4, 8, 4);
            Button runBtn = new Button(activity);
            runBtn.setText("Run");
            runBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        String r = UiControl.run(activity, cmdInput.getText().toString());
                        cmdResult.setText(r);
                        logView.setText(L.dumpRecent(200));
                    } catch (Throwable t) {
                        cmdResult.setText("error: " + t);
                    }
                }
            });
            cmdRow.addView(runBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(cmdRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            root.addView(cmdResult, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            builder.setView(root);
            builder.setNegativeButton("Close", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    try { dialog.dismiss(); } catch (Throwable ignored) {}
                }
            });
            AlertDialog dialog = builder.create();
            dialog.show();
            L.i("devconsole: shown");
        } catch (Throwable t) {
            L.w("devconsole: show failed: " + t);
        }
    }

    /** Dump the current activity's view tree into the log. */
    public static void dumpViewTree(Activity activity) {
        if (activity == null) return;
        try {
            View root = activity.getWindow().getDecorView();
            StringBuilder sb = new StringBuilder();
            dumpView(root, "", sb);
            L.i("devconsole: view tree:\n" + sb.toString());
            BmUI.toast(activity, "View tree logged", false);
        } catch (Throwable t) {
            L.w("devconsole: dump view tree failed: " + t);
        }
    }

    private static void dumpView(View v, String indent, StringBuilder sb) {
        if (v == null) return;
        try {
            String cls = v.getClass().getName();
            int id = v.getId();
            String idStr = (id == View.NO_ID) ? "no-id" : ("0x" + Integer.toHexString(id));
            sb.append(indent).append(cls).append(" id=").append(idStr);
            if (v instanceof TextView) {
                try {
                    CharSequence t = ((TextView) v).getText();
                    if (t != null) sb.append(" text=\"").append(t).append("\"");
                } catch (Throwable ignored) {}
            }
            sb.append("\n");
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    dumpView(g.getChildAt(i), indent + "  ", sb);
                }
            }
        } catch (Throwable ignored) {}
    }

    /** Run a runnable on the main thread. */
    private static void runOnMain(Runnable r) {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                r.run();
            } else {
                new Handler(Looper.getMainLooper()).post(r);
            }
        } catch (Throwable ignored) {}
    }
}