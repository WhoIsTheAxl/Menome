package com.localapi;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/**
 * Experimental hook for a developer section in the Blockman GO settings.
 *
 * Detects the settings screen (a TemplateActivity whose Intent title is
 * "Setting"), shows a one-time hint, and injects a "Developer tools" row
 * into the settings fragment. Best-effort: every failure is swallowed and
 * logged so the game keeps booting.
 */
public final class DevSettings {

    private static final Object LOCK = new Object();
    private static volatile boolean sRegistered = false;
    private static volatile boolean sHintShown = false;

    private static final int CONTAINER_ID = 0x7f0901c1; // flTemplateContainer
    private static final int BOTTOM_LL_ID = 0x7f09033e;  // bottom LinearLayout (ll)
    private static final String ITEM_VIEW_CLASS =
            "com.sandboxol.blockymods.view.widget.ItemView";
    private static final String TITLE_EXTRA = "template.title";
    private static final String SETTINGS_TITLE = "Setting";

    private DevSettings() {}

    /** Best-effort registration. Safe to call multiple times. */
    public static void register(android.content.Context context) {
        synchronized (LOCK) {
            if (sRegistered) return;
            if (context == null) {
                L.w("devsettings: register called with null context");
                return;
            }
            try {
                android.content.Context app = context.getApplicationContext();
                if (app == null) {
                    L.w("devsettings: application context is null");
                    return;
                }
                if (!(app instanceof Application)) {
                    L.w("devsettings: application context is not an Application: "
                            + app.getClass().getName());
                    return;
                }
                ((Application) app).registerActivityLifecycleCallbacks(
                        new Application.ActivityLifecycleCallbacks() {
                    @Override public void onActivityCreated(Activity a, Bundle b) {}
                    @Override public void onActivityStarted(Activity a) {}
                    @Override public void onActivityResumed(Activity a) {
                        try {
                            // Log every activity resume for navigation mapping.
                            logActivityResume(a);
                            String name = (a == null) ? null : a.getClass().getName();
                            L.i("devsettings: activity resumed: " + name);
                            if (isSettingsActivity(a)) {
                                L.i("devsettings: settings activity resumed: " + name);
                                if (!sHintShown) {
                                    sHintShown = true;
                                    if (a != null) {
                                        BmUI.toast(a,
                                                "Developer: 127.0.0.1:18080/localapi/diagnostics",
                                                false);
                                    }
                                }
                                tryInject(a, 0);
                            } else if (isDeveloperScreen(a)) {
                                L.i("devsettings: developer screen resumed: " + name);
                                DeveloperMenu.populate(a);
                            }
                        } catch (Throwable t) {
                            L.w("devsettings: activity resumed handling failed: " + t);
                        }
                    }
                    @Override public void onActivityPaused(Activity a) {}
                    @Override public void onActivityStopped(Activity a) {}
                    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
                    @Override public void onActivityDestroyed(Activity a) {}
                });
                sRegistered = true;
                L.i("devsettings: registered");
            } catch (Throwable t) {
                L.w("devsettings: register failed: " + t);
            }
        }
    }

    private static boolean isSettingsActivity(Activity a) {
        if (a == null) return false;
        try {
            String name = a.getClass().getName();
            if (name == null || !name.contains("TemplateActivity")) return false;
            Intent i = a.getIntent();
            if (i == null) return false;
            String title = i.getStringExtra(TITLE_EXTRA);
            return SETTINGS_TITLE.equals(title);
        } catch (Throwable t) {
            L.w("devsettings: settings detection failed: " + t);
            return false;
        }
    }

    private static final String DEVELOPER_TITLE = "Developer";

    private static boolean isDeveloperScreen(Activity a) {
        if (a == null) return false;
        try {
            String name = a.getClass().getName();
            if (name == null || !name.contains("TemplateActivity")) return false;
            Intent i = a.getIntent();
            if (i == null) return false;
            String title = i.getStringExtra(TITLE_EXTRA);
            return DEVELOPER_TITLE.equals(title);
        } catch (Throwable t) {
            L.w("devsettings: developer screen detection failed: " + t);
            return false;
        }
    }

    private static void tryInject(final Activity a, final int attempt) {
        if (a == null) return;
        if (attempt > 15) {
            L.w("devsettings: injection gave up after " + attempt + " attempts");
            return;
        }
        try {
            View container = a.findViewById(CONTAINER_ID);
            if (container == null || !(container instanceof ViewGroup)) {
                postDelayed(a, attempt);
                return;
            }
            ViewGroup vg = (ViewGroup) container;
            if (vg.getChildCount() == 0) {
                postDelayed(a, attempt);
                return;
            }
            View root = vg.getChildAt(0);
            if (!(root instanceof ViewGroup)) {
                postDelayed(a, attempt);
                return;
            }
            ViewGroup rootGroup = (ViewGroup) root;

            // Already injected? (tag on the row)
            for (int i = 0; i < rootGroup.getChildCount(); i++) {
                View c = rootGroup.getChildAt(i);
                if (c != null && "devtools_row".equals(c.getTag())) return;
            }

            Class<?> itemViewCls;
            try {
                itemViewCls = Class.forName(ITEM_VIEW_CLASS);
            } catch (Throwable t) {
                L.w("devsettings: ItemView class not found: " + t);
                postDelayed(a, attempt);
                return;
            }
            Object row;
            try {
                row = itemViewCls.getConstructor(Context.class).newInstance(a);
            } catch (Throwable t) {
                L.w("devsettings: ItemView constructor failed: " + t);
                postDelayed(a, attempt);
                return;
            }
            if (!(row instanceof View)) {
                L.w("devsettings: ItemView is not a View");
                postDelayed(a, attempt);
                return;
            }
            View rowView = (View) row;

            try {
                itemViewCls.getMethod("setLeftText", CharSequence.class)
                        .invoke(row, "Developer");
            } catch (Throwable ignored) {
                // Optional label; row still usable without it.
            }

            rowView.setTag("devtools_row");
            try {
                rowView.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            } catch (Throwable t) {
                L.w("devsettings: setting row layout params failed: " + t);
            }
            rowView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    L.i("devsettings: developer row tapped");
                    try {
                        // SettingFragment is only used as the host view; the
                        // Developer screen replaces its content on resume.
                        Class<?> host = Class.forName(
                                "com.sandboxol.blockymods.e.b.ia.k");
                        BmUI.openTemplate(a, host, "Developer");
                    } catch (Throwable t) {
                        L.w("devsettings: open developer screen failed: " + t);
                        BmUI.dialog(a, "Developer",
                                "Could not open developer screen: " + t);
                    }
                }
            });

            // Insert before the bottom button container when present.
            int idx = rootGroup.getChildCount();
            for (int i = 0; i < rootGroup.getChildCount(); i++) {
                if (rootGroup.getChildAt(i).getId() == BOTTOM_LL_ID) {
                    idx = i;
                    break;
                }
            }
            try {
                rootGroup.addView(rowView, idx);
                L.i("devsettings: injected developer tools row");
            } catch (Throwable t) {
                L.w("devsettings: addView failed: " + t);
                postDelayed(a, attempt);
            }
        } catch (Throwable t) {
            L.w("devsettings: inject failed: " + t);
            postDelayed(a, attempt);
        }
    }

    private static void logActivityResume(Activity a) {
        if (a == null) return;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(a.getClass().getName());
            Intent i = a.getIntent();
            if (i != null && i.getExtras() != null) {
                sb.append(" extras={");
                boolean first = true;
                for (String k : i.getExtras().keySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    Object v = i.getExtras().get(k);
                    sb.append(k).append("=").append(v);
                }
                sb.append("}");
            }
            L.i("activity: resumed " + sb.toString());
        } catch (Throwable t) {
            L.w("devsettings: activity resume logging failed: " + t);
        }
    }

    private static void postDelayed(final Activity a, final int attempt) {
        if (a == null) return;
        try {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    tryInject(a, attempt + 1);
                }
            }, 120);
        } catch (Throwable t) {
            L.w("devsettings: postDelayed failed: " + t);
        }
    }
}