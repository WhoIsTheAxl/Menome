package com.localapi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/**
 * Blockman GO style toasts.
 *
 * Uses the game's own AppToastUtils (the check-mark / cross toast layout from
 * R.layout.toast_tip) when it is available, and falls back to a normal Android
 * toast when reflection fails (for example in host tests).
 */
final class BmToast {

    private BmToast() {}

    static void positive(Context context, String message) {
        show(context, message, false);
    }

    static void negative(Context context, String message) {
        show(context, message, true);
    }

    static void show(final Context context, final String message, final boolean negative) {
        if (context == null || message == null) return;
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() { showNow(app, message, negative); }
                });
            } else {
                showNow(app, message, negative);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void showNow(Context context, String message, boolean negative) {
        if (showBlockmanToast(context, message, negative)) return;
        try {
            android.widget.Toast.makeText(context, message,
                    android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static boolean showBlockmanToast(Context context, String message, boolean negative) {
        try {
            Class<?> c = Class.forName("com.sandboxol.common.utils.AppToastUtils");
            String[] names = negative
                    ? new String[]{"showLongNegativeTipToast", "showShortNegativeTipToast"}
                    : new String[]{"showLongPositiveTipToast", "showShortPositiveTipToast"};
            for (String name : names) {
                try {
                    c.getMethod(name, Context.class, String.class)
                            .invoke(null, context, message);
                    return true;
                } catch (NoSuchMethodException ignored) {
                }
            }
            try {
                // Real signature in the 1.24.4 APK: (Context, String, boolean, int).
                c.getMethod("showTipToast", Context.class, String.class,
                        boolean.class, int.class)
                        .invoke(null, context, message, !negative, 2500);
                return true;
            } catch (NoSuchMethodException ignored) {
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
