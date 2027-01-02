package com.localapi;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Helper functions shared across the Blockman GO codebase.
 *
 * <p>Everything here is best-effort: failures are logged and never thrown, so
 * callers can use these helpers on the hot path without risk.</p>
 */
public final class Helper {

    private static volatile Context sContext;

    private Helper() {}

    /** Store the application context for context-free helpers. */
    public static void init(Context context) {
        if (context == null) return;
        try { sContext = context.getApplicationContext(); }
        catch (Throwable t) { sContext = context; }
    }

    /** Best-effort application context (may be null). */
    public static Context appContext() {
        if (sContext != null) return sContext;
        try {
            Class<?> c = Class.forName("com.sandboxol.center.config.AppContext");
            Method m = c.getMethod("get");
            Object r = m.invoke(null);
            if (r instanceof Context) { sContext = (Context) r; return sContext; }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean isMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    /** Run a runnable on the main thread (posts if needed). */
    public static void runOnMainThread(Runnable r) {
        if (r == null) return;
        if (isMainThread()) { try { r.run(); } catch (Throwable t) { L.w("helper: " + t); } return; }
        try { new Handler(Looper.getMainLooper()).post(r); }
        catch (Throwable t) { L.w("helper: post failed: " + t); }
    }

    /** Run a runnable, swallowing any throwable and logging it. */
    public static void safe(Runnable r) {
        if (r == null) return;
        try { r.run(); }
        catch (Throwable t) { L.w("helper: safe run failed: " + t); }
    }

    // --------------------------------------------------------------- reflection

    /** Invoke a static method by class name. Returns null on failure. */
    public static Object invokeStatic(String className, String methodName,
                                    Object... args) {
        try {
            Class<?> c = Class.forName(className);
            return invoke(c, null, methodName, args);
        } catch (Throwable t) { L.d("helper: invokeStatic " + className + "." + methodName + ": " + t); }
        return null;
    }

    /** Invoke an instance method. Returns null on failure. */
    public static Object invoke(Object target, String methodName, Object... args) {
        if (target == null || methodName == null) return null;
        try {
            Class<?> c = target instanceof Class ? (Class<?>) target : target.getClass();
            Method m = findMethod(c, methodName, args);
            if (m == null) return null;
            m.setAccessible(true);
            return m.invoke(target instanceof Class ? null : target, args);
        } catch (Throwable t) { L.d("helper: invoke " + methodName + ": " + t); }
        return null;
    }

    private static Method findMethod(Class<?> c, String name, Object[] args) {
        int n = (args == null) ? 0 : args.length;
        // exact arg-count first
        for (Method m : c.getMethods()) {
            if (!m.getName().equals(name)) continue;
            if (m.getParameterTypes().length != n) continue;
            return m;
        }
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(name)) continue;
            if (m.getParameterTypes().length != n) continue;
            return m;
        }
        return null;
    }

    /** Read a (possibly private) field. Returns null on failure. */
    public static Object getField(Object target, String name) {
        if (target == null || name == null) return null;
        try {
            Class<?> c = target instanceof Class ? (Class<?>) target : target.getClass();
            Field f = null;
            try { f = c.getField(name); }
            catch (NoSuchFieldException e) {
                try { f = c.getDeclaredField(name); }
                catch (NoSuchFieldException ignored) {}
            }
            if (f == null) return null;
            f.setAccessible(true);
            return f.get(target instanceof Class ? null : target);
        } catch (Throwable t) { L.d("helper: getField " + name + ": " + t); }
        return null;
    }

    /** Write a (possibly private) field. Returns true on success. */
    public static boolean setField(Object target, String name, Object value) {
        if (target == null || name == null) return false;
        try {
            Class<?> c = target instanceof Class ? (Class<?>) target : target.getClass();
            Field f = null;
            try { f = c.getField(name); }
            catch (NoSuchFieldException e) {
                try { f = c.getDeclaredField(name); }
                catch (NoSuchFieldException ignored) {}
            }
            if (f == null) return false;
            f.setAccessible(true);
            f.set(target instanceof Class ? null : target, value);
            return true;
        } catch (Throwable t) { L.d("helper: setField " + name + ": " + t); }
        return false;
    }

    // --------------------------------------------------------------- prefs

    public static SharedPreferences prefs(Context context, String name) {
        if (context == null) context = appContext();
        if (context == null) return null;
        try { return context.getApplicationContext().getSharedPreferences(
                (name == null || name.isEmpty()) ? "data" : name, 0); }
        catch (Throwable t) { L.w("helper: prefs: " + t); return null; }
    }

    public static String getString(Context context, String key, String def) {
        SharedPreferences sp = prefs(context, "data");
        try { return sp == null ? def : sp.getString(key, def); }
        catch (Throwable t) { return def; }
    }

    public static int getInt(Context context, String key, int def) {
        SharedPreferences sp = prefs(context, "data");
        try { return sp == null ? def : sp.getInt(key, def); }
        catch (Throwable t) { return def; }
    }

    public static boolean getBool(Context context, String key, boolean def) {
        SharedPreferences sp = prefs(context, "data");
        try { return sp == null ? def : sp.getBoolean(key, def); }
        catch (Throwable t) { return def; }
    }

    public static long getLong(Context context, String key, long def) {
        SharedPreferences sp = prefs(context, "data");
        try { return sp == null ? def : sp.getLong(key, def); }
        catch (Throwable t) { return def; }
    }

    public static void putString(Context context, String key, String value) {
        SharedPreferences sp = prefs(context, "data");
        if (sp == null) return;
        try { sp.edit().putString(key, value).apply(); }
        catch (Throwable t) { L.w("helper: putString: " + t); }
    }

    public static void putInt(Context context, String key, int value) {
        SharedPreferences sp = prefs(context, "data");
        if (sp == null) return;
        try { sp.edit().putInt(key, value).apply(); }
        catch (Throwable t) { L.w("helper: putInt: " + t); }
    }

    public static void putBool(Context context, String key, boolean value) {
        SharedPreferences sp = prefs(context, "data");
        if (sp == null) return;
        try { sp.edit().putBoolean(key, value).apply(); }
        catch (Throwable t) { L.w("helper: putBool: " + t); }
    }

    // --------------------------------------------------------------- engine prefs (EchoesHelper)

    private static final String ECHOES = "com.sandboxol.clothes.EchoesHelper";

    public static boolean echoesGetBool(String key, boolean def) {
        Object r = invokeStatic(ECHOES, "getBoolForKey", key, def);
        return (r instanceof Boolean) ? (Boolean) r : def;
    }

    public static int echoesGetInt(String key, int def) {
        Object r = invokeStatic(ECHOES, "getIntegerForKey", key, def);
        return (r instanceof Integer) ? (Integer) r : def;
    }

    public static float echoesGetFloat(String key, float def) {
        Object r = invokeStatic(ECHOES, "getFloatForKey", key, def);
        return (r instanceof Float) ? (Float) r : def;
    }

    public static double echoesGetDouble(String key, double def) {
        Object r = invokeStatic(ECHOES, "getDoubleForKey", key, def);
        return (r instanceof Double) ? (Double) r : def;
    }

    public static String echoesGetString(String key, String def) {
        Object r = invokeStatic(ECHOES, "getStringForKey", key, def);
        return (r instanceof String) ? (String) r : def;
    }

    public static void echoesSetBool(String key, boolean value) {
        invokeStatic(ECHOES, "setBoolForKey", key, value);
    }

    public static void echoesSetInt(String key, int value) {
        invokeStatic(ECHOES, "setIntegerForKey", key, value);
    }

    public static void echoesSetFloat(String key, float value) {
        invokeStatic(ECHOES, "setFloatForKey", key, value);
    }

    public static void echoesSetDouble(String key, double value) {
        invokeStatic(ECHOES, "setDoubleForKey", key, value);
    }

    public static void echoesSetString(String key, String value) {
        invokeStatic(ECHOES, "setStringForKey", key, value);
    }

    // --------------------------------------------------------------- views

    public static View findView(Activity a, int id) {
        if (a == null) return null;
        try { return a.findViewById(id); }
        catch (Throwable t) { return null; }
    }

    public static View findView(View root, int id) {
        if (root == null) return null;
        try { return root.findViewById(id); }
        catch (Throwable t) { return null; }
    }

    public static String viewPath(View v) {
        if (v == null) return "null";
        try {
            String cls = v.getClass().getName();
            int idx = cls.lastIndexOf('.');
            if (idx >= 0) cls = cls.substring(idx + 1);
            String idName = "";
            try {
                if (v.getId() != View.NO_ID) idName = " id=0x" + Integer.toHexString(v.getId());
            } catch (Throwable ignored) {}
            String vis = "";
            try {
                int vv = v.getVisibility();
                vis = vv == View.VISIBLE ? " VISIBLE"
                        : vv == View.INVISIBLE ? " INVISIBLE" : " GONE";
            } catch (Throwable ignored) {}
            return cls + idName + vis;
        } catch (Throwable t) { return "?" + t; }
    }

    public static List<View> allViews(View root) {
        List<View> out = new ArrayList<View>();
        collectViews(root, out);
        return out;
    }

    private static void collectViews(View v, List<View> out) {
        if (v == null) return;
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectViews(g.getChildAt(i), out);
        }
    }

    // --------------------------------------------------------------- files

    public static File filesDir(Context context) {
        if (context == null) context = appContext();
        if (context == null) return null;
        try { return context.getFilesDir(); }
        catch (Throwable t) { return null; }
    }

    public static File externalFilesDir(Context context) {
        if (context == null) context = appContext();
        if (context == null) return null;
        try { return context.getExternalFilesDir(null); }
        catch (Throwable t) { return null; }
    }
}
