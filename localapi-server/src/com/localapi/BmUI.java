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
        if (!Helper.isMainThread()) {
            L.w("BmUI: injectRow called off main thread");
            return null;
        }
        try {
            Context ctx = parent.getContext();
            TextView tv = new TextView(ctx);
            tv.setText(text == null ? "" : text);
            tv.setPadding(24, 16, 24, 16);
            tv.setOnClickListener(onClick);
            ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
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

    // ---------------------------------------------------------------- screens

    /** Best-effort name for the current screen/activity. */
    static String screenName(Activity a) {
        if (a == null) return "";
        try {
            String name = a.getClass().getName();
            try {
                android.content.Intent i = a.getIntent();
                if (i != null) {
                    String title = i.getStringExtra("template.title");
                    if (title != null && title.length() > 0) {
                        name = name + " (" + title + ")";
                    }
                }
            } catch (Throwable ignored) {}
            return name;
        } catch (Throwable t) {
            L.w("BmUI: screenName failed: " + t);
            return "";
        }
    }

    /** Find a reasonable container for UI injection in an activity. */
    static ViewGroup findContainer(Activity a) {
        if (a == null) return null;
        try {
            // TemplateActivity: flTemplateContainer first child.
            View container = a.findViewById(0x7f0901c1);
            if (container instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) container;
                if (vg.getChildCount() > 0 && vg.getChildAt(0) instanceof ViewGroup) {
                    return (ViewGroup) vg.getChildAt(0);
                }
                return vg;
            }
            // Fallback: content view.
            View content = a.findViewById(android.R.id.content);
            if (content instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) content;
                if (vg.getChildCount() > 0 && vg.getChildAt(0) instanceof ViewGroup) {
                    return (ViewGroup) vg.getChildAt(0);
                }
                return vg;
            }
            // Last resort: decor view first child.
            View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (decor instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) decor;
                if (vg.getChildCount() > 0 && vg.getChildAt(0) instanceof ViewGroup) {
                    return (ViewGroup) vg.getChildAt(0);
                }
                return vg;
            }
        } catch (Throwable t) {
            L.w("BmUI: findContainer failed: " + t);
        }
        return null;
    }

    /** Create a Blockman-style ItemView row via reflection. */
    static View createItemView(Context context, CharSequence label) {
        if (context == null) return null;
        try {
            Class<?> cls = Class.forName("com.sandboxol.blockymods.view.widget.ItemView");
            Object row = cls.getConstructor(Context.class).newInstance(context);
            if (!(row instanceof View)) return null;
            try {
                cls.getMethod("setLeftText", CharSequence.class).invoke(row, label);
            } catch (Throwable ignored) {}
            return (View) row;
        } catch (Throwable t) {
            L.w("BmUI: createItemView failed: " + t);
            return null;
        }
    }

    /** Inject a Blockman-style ItemView row into an activity. */
    static View injectItemView(Activity a, String tag, String label,
                              View.OnClickListener onClick) {
        if (a == null) return null;
        if (!Helper.isMainThread()) {
            L.w("BmUI: injectItemView called off main thread");
            return null;
        }
        ViewGroup container = findContainer(a);
        if (container == null) return null;
        try {
            for (int i = 0; i < container.getChildCount(); i++) {
                View c = container.getChildAt(i);
                if (c != null && tag != null && tag.equals(c.getTag())) return c;
            }
            View row = createItemView(container.getContext(), label == null ? "" : label);
            if (row == null) {
                row = new TextView(container.getContext());
                ((TextView) row).setText(label == null ? "" : label);
            }
            row.setTag(tag);
            if (onClick != null) row.setOnClickListener(onClick);
            ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            container.addView(row, lp);
            L.i("BmUI: injected item view on " + screenName(a));
            return row;
        } catch (Throwable t) {
            L.w("BmUI: injectItemView failed: " + t);
            return null;
        }
    }

    /** Add a small floating button to any activity (multi-screen support). */
    static View injectFloating(Activity a, String tag, String label,
                               View.OnClickListener onClick) {
        if (a == null) return null;
        if (!Helper.isMainThread()) {
            L.w("BmUI: injectFloating called off main thread");
            return null;
        }
        try {
            View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (!(decor instanceof android.widget.FrameLayout)) return null;
            android.widget.FrameLayout root = (android.widget.FrameLayout) decor;
            for (int i = 0; i < root.getChildCount(); i++) {
                View c = root.getChildAt(i);
                if (c != null && tag != null && tag.equals(c.getTag())) return c;
            }
            android.widget.Button btn = new android.widget.Button(a);
            btn.setText(label == null ? "" : label);
            btn.setTag(tag);
            if (onClick != null) btn.setOnClickListener(onClick);
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
            lp.topMargin = 120;
            lp.rightMargin = 24;
            root.addView(btn, lp);
            L.i("BmUI: injected floating button on " + screenName(a));
            return btn;
        } catch (Throwable t) {
            L.w("BmUI: injectFloating failed: " + t);
            return null;
        }
    }

    /** Open a Blockman TemplateActivity screen via reflection. */
    static void openTemplate(final Activity a, final Class fragmentClass,
                             final String title) {
        if (a == null || fragmentClass == null) {
            L.w("BmUI: openTemplate needs an activity and fragment class");
            return;
        }
        if (!Helper.isMainThread()) {
            Helper.runOnMainThread(new Runnable() {
                @Override
                public void run() {
                    openTemplate(a, fragmentClass, title);
                }
            });
            return;
        }
        try {
            Class<?> tu = Class.forName(
                    "com.sandboxol.center.utils.TemplateUtils");
            java.lang.reflect.Method m = tu.getMethod("startTemplate",
                    Context.class, Class.class, String.class);
            m.invoke(null, a, fragmentClass, title == null ? "" : title);
            L.i("BmUI: opened template " + fragmentClass.getName()
                    + " title=" + title);
        } catch (Throwable t) {
            L.w("BmUI: openTemplate failed: " + t);
        }
    }
}
