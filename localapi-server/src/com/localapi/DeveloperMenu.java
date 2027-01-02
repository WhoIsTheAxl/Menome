package com.localapi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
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

    public static void populate(final Activity activity) {
        populate(activity, 0);
    }

    private static void populate(final Activity activity, final int attempt) {
        if (activity == null) return;
        if (attempt > 15) {
            L.w("devmenu: no container for developer screen after retries");
            return;
        }
        try {
            if (!Helper.isMainThread()) {
                Helper.runOnMainThread(new Runnable() {
                    @Override
                    public void run() {
                        populate(activity, attempt);
                    }
                });
                return;
            }
            final ViewGroup container = BmUI.findContainer(activity);
            if (container == null) {
                new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        populate(activity, attempt + 1);
                    }
                }, 120);
                return;
            }
            if (container.findViewWithTag("devmenu_root") != null) return;
            // Remove the host fragment rows so Developer is its own screen.
            container.removeAllViews();
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setTag("devmenu_root");
            TextView title = new TextView(activity);
            title.setText("Developer");
            title.setTextSize(18f);
            title.setPadding(24, 24, 24, 24);
            root.addView(title, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            addRow(root, activity, "Console (logs)", new Runnable() {
                @Override
                public void run() {
                    DeveloperConsole.show(activity);
                }
            });
            addRow(root, activity, "Dump view tree", new Runnable() {
                @Override
                public void run() {
                    DeveloperConsole.dumpViewTree(activity);
                }
            });
            addRow(root, activity, "Run command...", new Runnable() {
                @Override
                public void run() {
                    promptCommand(activity);
                }
            });
            addRow(root, activity, "Show diagnostics path", new Runnable() {
                @Override
                public void run() {
                    BmUI.dialog(activity, "Diagnostics",
                            "127.0.0.1:18080/localapi/diagnostics");
                }
            });
            addRow(root, activity, "Close", new Runnable() {
                @Override
                public void run() {
                    activity.finish();
                }
            });
            container.addView(root, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            L.i("devmenu: populated developer screen");
        } catch (Throwable t) {
            L.w("devmenu: populate failed: " + t);
        }
    }

    private static void addRow(LinearLayout root, final Activity activity,
                               String label, final Runnable action) {
        View row = BmUI.createItemView(activity, label);
        if (row == null) {
            Button b = new Button(activity);
            b.setText(label);
            row = b;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Helper.safe(action);
            }
        });
        root.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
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
