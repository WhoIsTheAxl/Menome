package com.localapi;

import android.app.Activity;
import android.content.Context;

/**
 * Local purchase bridge for devices without Google Play (e.g. Huawei).
 *
 * The client payment screen calls GooglePlayPayService.startPay, which first
 * checks for Google Play services and otherwise shows "Please download Google
 * Store first". The build patches that method to call LocalPay.start instead.
 * It asks the embedded server to credit the selected product for free, then
 * refreshes the wallet.
 */
public final class LocalPay {

    private LocalPay() {}

    public static void start(final Activity activity, final String sku) {
        if (activity == null || sku == null || sku.isEmpty()) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                try {
                    long userId = currentUserId();
                    if (userId > 0) {
                        String url = "http://127.0.0.1:18080/localapi/local_purchase?userId="
                                + userId + "&sku="
                                + java.net.URLEncoder.encode(sku, "UTF-8");
                        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                                new java.net.URL(url).openConnection();
                        c.setConnectTimeout(5000);
                        c.setReadTimeout(5000);
                        int code = c.getResponseCode();
                        java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                        String body = readAll(in);
                        c.disconnect();
                        ok = code == 200 && body != null && body.contains("\"code\":1");
                        L.i("localpay: sku=" + sku + " userId=" + userId + " ok=" + ok);
                    } else {
                        L.e("localpay: no logged-in userId");
                    }
                } catch (Throwable e) {
                    L.e("localpay failed: " + e);
                }
                final boolean success = ok;
                try {
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            hideLoading();
                            if (success) {
                                refreshMoney(activity);
                                toast(activity, "base_recharge_success", "Purchase complete");
                            } else {
                                toast(activity, "", "Purchase failed");
                            }
                        }
                    });
                } catch (Throwable e) {
                    L.e("localpay ui failed: " + e);
                }
            }
        }, "LocalPay");
        t.setDaemon(true);
        t.start();
    }

    private static long currentUserId() {
        try {
            Class<?> ac = Class.forName("com.sandboxol.center.entity.AccountCenter");
            Object inst = ac.getMethod("newInstance").invoke(null);
            Object field = ac.getField("userId").get(inst);
            Object value = field.getClass().getMethod("get").invoke(field);
            return value instanceof Number ? ((Number) value).longValue() : 0L;
        } catch (Throwable e) {
            return 0L;
        }
    }

    private static void hideLoading() {
        try {
            Class<?> du = Class.forName("com.sandboxol.center.utils.DialogUtilsWrap");
            Object inst = du.getMethod("newsInstant").invoke(null);
            inst.getClass().getMethod("hideLoadingDialog").invoke(inst);
        } catch (Throwable ignored) {
        }
    }

    private static void refreshMoney(Context context) {
        try {
            Class<?> bm = Class.forName("com.sandboxol.center.router.manager.BillingManager");
            Object inst = bm.getMethod("getInstance").invoke(null);
            bm.getMethod("updateUserMoney", Context.class).invoke(inst, context);
        } catch (Throwable e) {
            L.e("localpay refresh failed: " + e);
        }
    }

    private static void toast(Context context, String resName, String fallback) {
        try {
            String msg = fallback;
            int id = context.getResources().getIdentifier(resName, "string",
                    context.getPackageName());
            if (id > 0) msg = context.getString(id);
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static String readAll(java.io.InputStream in) throws java.io.IOException {
        if (in == null) return "";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }
}
