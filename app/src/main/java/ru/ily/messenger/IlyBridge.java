package ru.ily.messenger;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import org.json.JSONObject;

public class IlyBridge {

    private final MainActivity act;

    public IlyBridge(MainActivity a) {
        this.act = a;
    }

    @JavascriptInterface
    public String getDeviceToken() {
        return IlyApi.getDt(act);
    }

    @JavascriptInterface
    public void setDeviceToken(String v) {
        IlyApi.setDt(act, v);
    }

    @JavascriptInterface
    public String getToken() {
        return IlyApi.getTok(act);
    }

    @JavascriptInterface
    public void setToken(String v) {
        IlyApi.setTok(act, v);
        if (v != null && v.length() > 0) act.syncPush();
    }

    @JavascriptInterface
    public String getPushToken() {
        return IlyApi.getPush(act);
    }

    @JavascriptInterface
    public String getAppInfo() {
        JSONObject o = new JSONObject();
        try {
            o.put("native", true);
            o.put("platform", "android");
            o.put("package", act.getPackageName());
            o.put("version", BuildConfig.VERSION_NAME);
            o.put("version_code", BuildConfig.VERSION_CODE);
            o.put("api_base", BuildConfig.API_BASE);
            o.put("push_token", IlyApi.getPush(act));
        } catch (Throwable ignored) {
        }
        return o.toString();
    }

    @JavascriptInterface
    public void vibrate(int ms) {
        try {
            Vibrator v = (Vibrator) act.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            int t = ms <= 0 ? 20 : Math.min(ms, 800);
            v.vibrate(VibrationEffect.createOneShot(t, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {
        }
    }

    @JavascriptInterface
    public void toast(final String text) {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(act, text, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @JavascriptInterface
    public void copy(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ILY", text));
        } catch (Throwable ignored) {
        }
    }

    @JavascriptInterface
    public void share(final String text) {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    act.startActivity(Intent.createChooser(i, "Поделиться"));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    @JavascriptInterface
    public void openExternal(final String url) {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    @JavascriptInterface
    public void checkUpdate() {
        act.checkUpdate(true);
    }

    @JavascriptInterface
    public void reload() {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                act.reloadApp();
            }
        });
    }

    @JavascriptInterface
    public void exitApp() {
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                act.moveTaskToBack(true);
            }
        });
    }
}
