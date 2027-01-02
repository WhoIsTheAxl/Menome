package com.localapi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Facade for Blockman GO UI actions.
 *
 * <p>Starts with toast support (delegating to {@link BmToast}) and grows
 * one UI mechanism at a time, each proven before it is relied on.</p>
 */
final class BmUI {

    private BmUI() {}

    // ---------------------------------------------------------------- toasts

    static void toastPositive(Context context, String message) {
        BmToast.positive(context, message);
    }

    static void toastNegative(Context context, String message) {
        BmToast.negative(context, message);
    }

    static void toast(Context context, String message, boolean negative) {
        BmToast.show(context, message, negative);
    }

    // ---------------------------------------------------------------- dialogs

    /** Show a simple info dialog (best-effort; falls back to a toast). */
    static void dialog(Context context, String title, String message) {
        if (context == null) return;
        try {
            if (!(context instanceof Activity)) {
                // Try to obtain an activity from the application? Fall back to toast.
                toast(context, (title == null ? "" : title + ": ") + (message == null ? "" : message), false);
                return;
            }
            Activity a = (Activity) context;
            AlertDialog.Builder b = new AlertDialog.Builder(a);
            if (title != null) b.setTitle(title);
            b.setMessage(message == null ? "" : message);
            b.setPositiveButton("OK", null);
            b.show();
        } catch (Throwable t) {
            L.w("BmUI: dialog failed: " + t);
            toast(context, (title == null ? "" : title + ": ") + (message == null ? "" : message), false);
        }
    }

    /** Confirmation dialog; runs onYes on the main thread when the user confirms. */
    static void confirm(Context context, String title, String message,
                        final Runnable onYes) {
        if (context == null) return;
        try {
            if (!(context instanceof Activity)) {
                // No UI possible; do nothing rather than crash.
                L.w("BmUI: confirm needs an Activity context");
                return;
            }
            Activity a = (Activity) context;
            AlertDialog.Builder b = new AlertDialog.Builder(a);
            if (title != null) b.setTitle(title);
            b.setMessage(message == null ? "" : message);
            b.setPositiveButton("Yes", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    Helper.runOnMainThread(onYes);
                }
            });
            b.setNegativeButton("No", null);
            b.show();
        } catch (Throwable t) {
            L.w("BmUI: confirm failed: " + t);
        }
    }

    // ---------------------------------------------------------------- views

    /** Find a view by id from an activity. */
    static View findView(Activity a, int id) {
        return Helper.findView(a, id);
    }

    /** Dump a view subtree to a string. */
    static String viewTree(View root) {
        if (root == null) return "null";
        StringBuilder sb = new StringBuilder();
        appendView(sb, root, 0);
        return sb.toString();
    }

    private static void appendView(StringBuilder sb, View v, int depth) {
        if (v == null) return;
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(Helper.viewPath(v));
        CharSequence txt = null;
        try { if (v instanceof TextView) txt = ((TextView) v).getText(); } catch (Throwable ignored) {}
        if (txt != null && txt.length() > 0) sb.append(" text=\"").append(txt).append("\"");
        sb.append("\n");
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) appendView(sb, g.getChildAt(i), depth + 1);
        }
    }

    /** Inject a simple text row into a view group. Returns the row or null. */
    static View injectRow(ViewGroup parent, String text, View.OnClickListener onClick) {
        if (parent == null) return null;
        try {
            Context ctx = parent.getContext();
            TextView tv = new TextView(ctx);
            tv.setText(text == null ? "" : text);
            tv.setPadding(24, 16, 24, 16);
            tv.setOnClickListener(onClick);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            parent.addView(tv, lp);
            return tv;
        } catch (Throwable t) {
            L.w("BmUI: injectRow failed: " + t);
            return null;
        }
    }

    // ---------------------------------------------------------------- console

    /** Open the in-app developer console. */
    static void openDeveloperConsole(Activity activity) {
        DeveloperConsole.show(activity);
    }

    // ---------------------------------------------------------------- lists

    /** Collect all views of a given class name under root. */
    static List<View> findViewsByClass(View root, String className) {
        List<View> out = new ArrayList<View>();
        if (root == null || className == null) return out;
        for (View v : Helper.allViews(root)) {
            try {
                if (v.getClass().getName().equals(className)
                        || v.getClass().getSimpleName().equals(className)) {
                    out.add(v);
                }
            } catch (Throwable ignored) {}
        }
        return out;
    }
}
