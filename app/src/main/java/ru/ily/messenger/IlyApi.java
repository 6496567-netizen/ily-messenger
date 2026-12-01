package ru.ily.messenger;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

public class IlyApi {

    public static final String CHANNEL = "ily_messages";

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("ily_native", Context.MODE_PRIVATE);
    }

    public static String getDt(Context c) {
        return prefs(c).getString("device_token", "");
    }

    public static void setDt(Context c, String v) {
        prefs(c).edit().putString("device_token", v == null ? "" : v).apply();
    }

    public static String getTok(Context c) {
        return prefs(c).getString("club_token", "");
    }

    public static void setTok(Context c, String v) {
        prefs(c).edit().putString("club_token", v == null ? "" : v).apply();
    }

    public static String getPush(Context c) {
        return prefs(c).getString("push_token", "");
    }

    public static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        if (ch != null) return;
        ch = new NotificationChannel(CHANNEL, "Сообщения клуба", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Чаты, кружки, Сердца, Круг Дара, Перекрёстки");
        ch.enableVibration(true);
        ch.setShowBadge(true);
        nm.createNotificationChannel(ch);
    }

    public static JSONObject post(Context c, String action, Map<String, String> fields) {
        HttpURLConnection conn = null;
        try {
            Map<String, String> all = new LinkedHashMap<>();
            all.put("action", action);
            all.put("contract", "messenger-app-v1");
            String dt = getDt(c);
            String tok = getTok(c);
            if (dt.length() > 0) all.put("device_token", dt);
            if (tok.length() > 0) all.put("token", tok);
            if (fields != null) all.putAll(fields);

            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : all.entrySet()) {
                if (sb.length() > 0) sb.append('&');
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8"));
                sb.append('=');
                sb.append(URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), "UTF-8"));
            }

            URL u = new URL(BuildConfig.API_BASE + "/api-messenger-app.php");
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("X-ILY-Contract", "messenger-app-v1");
            if (dt.length() > 0) conn.setRequestProperty("X-ILY-Device", dt);

            OutputStream os = conn.getOutputStream();
            os.write(sb.toString().getBytes("UTF-8"));
            os.flush();
            os.close();

            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) out.append(line);
            br.close();
            return new JSONObject(out.toString());
        } catch (Throwable e) {
            JSONObject err = new JSONObject();
            try {
                err.put("success", false);
                err.put("message", String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {
            }
            return err;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static void registerPush(final Context c, final String token) {
        if (token == null || token.length() == 0) return;
        prefs(c).edit().putString("push_token", token).apply();
        if (getDt(c).length() == 0 && getTok(c).length() == 0) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Map<String, String> f = new LinkedHashMap<>();
                f.put("platform", "android");
                f.put("token", token);
                f.put("app_version", BuildConfig.VERSION_NAME);
                f.put("device", Build.MODEL == null ? "Android" : Build.MODEL);
                post(c, "app_register_device", f);
            }
        }).start();
    }
}
