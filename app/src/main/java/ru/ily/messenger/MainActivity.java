package ru.ily.messenger;

import android.Manifest;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Parcelable;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_FILE = 101;
    private static final int REQ_PERM = 102;
    private static final int REQ_NOTIF = 103;

    private WebView web;
    private ProgressBar bar;
    private ValueCallback<Uri[]> fileCb;
    private Uri cameraUri;
    private PermissionRequest webPerm;
    private boolean fellBack = false;
    private long backAt = 0;
    private static WeakReference<MainActivity> live;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        live = new WeakReference<>(this);
        IlyApi.channel(this);

        bar = findViewById(R.id.bar);
        web = findViewById(R.id.web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " ILYApp/" + BuildConfig.VERSION_NAME + " Android");
        web.setBackgroundColor(0xFF07040F);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new IlyBridge(this), "ILYNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return handleUrl(r.getUrl().toString());
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap favicon) {
                bar.setVisibility(View.VISIBLE);
                inject();
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                bar.setVisibility(View.GONE);
                inject();
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r != null && r.isForMainFrame() && !fellBack) {
                    fellBack = true;
                    v.loadUrl(BuildConfig.API_FALLBACK + BuildConfig.APP_PATH);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                bar.setProgress(p);
                bar.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                askWebPermission(request);
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                return openChooser(cb, params);
            }
        });

        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url != null && url.toLowerCase().endsWith(".apk")) {
                downloadApk(url);
            } else {
                openExternal(url);
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (web.canGoBack()) {
                    web.goBack();
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - backAt < 2200) {
                    moveTaskToBack(true);
                    return;
                }
                backAt = now;
                web.evaluateJavascript("try{if(window.goHome){window.goHome();}}catch(e){}", null);
                Toast.makeText(MainActivity.this, "Нажмите ещё раз, чтобы свернуть", Toast.LENGTH_SHORT).show();
            }
        });

        askNotifications();
        syncPush();
        checkUpdate(false);

        String target = pickUrl(getIntent());
        web.loadUrl(target);
    }

    private String pickUrl(Intent i) {
        String extra = i == null ? null : i.getStringExtra("url");
        if (extra != null && extra.length() > 0) {
            if (extra.startsWith("http")) return extra;
            if (extra.startsWith("/")) return BuildConfig.API_BASE + extra;
            return BuildConfig.API_BASE + BuildConfig.APP_PATH + (extra.startsWith("#") ? extra : "#" + extra);
        }
        if (i != null && i.getData() != null) return i.getData().toString();
        return BuildConfig.API_BASE + BuildConfig.APP_PATH;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String url = pickUrl(intent);
        String cur = web.getUrl();
        if (cur != null && url.contains("#")) {
            String a = cur.split("#")[0];
            String b = url.split("#")[0];
            if (a.equals(b)) {
                String hash = url.substring(url.indexOf('#') + 1);
                web.evaluateJavascript("try{if(window.routeHash){window.routeHash('" + safeArg(hash) + "');}}catch(e){}", null);
                return;
            }
        }
        web.loadUrl(url);
    }

    private boolean handleUrl(String url) {
        if (url == null) return true;
        Uri u = Uri.parse(url);
        String host = u.getHost() == null ? "" : u.getHost();
        String scheme = u.getScheme() == null ? "" : u.getScheme();
        if (host.endsWith("ily-magic.ru") && (scheme.equals("http") || scheme.equals("https"))) {
            return false;
        }
        if (scheme.equals("http") || scheme.equals("https")) {
            openExternal(url);
            return true;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
        return true;
    }

    private void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private static String safe(String v) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length() && i < 200; i++) {
            char c = v.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (ok) b.append(c);
        }
        return b.toString();
    }

    private static String safeArg(String v) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length() && i < 120; i++) {
            char c = v.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '=' || c == ':';
            if (ok) b.append(c);
        }
        return b.toString();
    }

    private void inject() {
        String dt = safe(IlyApi.getDt(this));
        String tk = safe(IlyApi.getTok(this));
        String js = "(function(){try{"
                + "window.ILY_APP=true;"
                + "window.ILY_APP_VERSION='" + BuildConfig.VERSION_NAME + "';"
                + "window.ILY_APP_CODE=" + BuildConfig.VERSION_CODE + ";"
                + "if('" + dt + "'.length>0)localStorage.setItem('ily_device_token','" + dt + "');"
                + "if('" + tk + "'.length>0)localStorage.setItem('ily_token','" + tk + "');"
                + "localStorage.setItem('ily_app_installed','1');"
                + "var st=document.getElementById('ilyNativeStyle');"
                + "if(!st&&document.head){st=document.createElement('style');st.id='ilyNativeStyle';"
                + "st.textContent='#installBtn,#instBar,#welInstall{display:none!important}';document.head.appendChild(st);}"
                + "if(!window.__ilySync){window.__ilySync=setInterval(function(){try{"
                + "var d=localStorage.getItem('ily_device_token')||'';"
                + "var t=localStorage.getItem('ily_token')||'';"
                + "if(d!==ILYNative.getDeviceToken())ILYNative.setDeviceToken(d);"
                + "if(t!==ILYNative.getToken())ILYNative.setToken(t);"
                + "}catch(e){}},2000);}"
                + "if(window.deviceToken&&window.deviceToken()&&window.restoreSession&&window.api){"
                + "var g=document.getElementById('gate');"
                + "if(g&&!g.classList.contains('hidden')){"
                + "window.restoreSession().then(function(ok){if(!ok)return;"
                + "window.api('messenger_config',{}).then(function(c){"
                + "if(c&&c.success&&c.data&&c.data.me){window.cfg=c.data;window.me=c.data.me;"
                + "window.clubMe={id:c.data.me.club_id};g.classList.add('hidden');window.enterApp();}});});}}"
                + "try{window.dispatchEvent(new Event('ily-native-ready'));}catch(e){}"
                + "}catch(e){}})();";
        web.evaluateJavascript(js, null);
    }

    private void askWebPermission(PermissionRequest request) {
        String[] res = request.getResources();
        List<String> need = new ArrayList<>();
        for (String r : res) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.CAMERA);
            }
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.RECORD_AUDIO);
            }
        }
        if (need.isEmpty()) {
            request.grant(res);
            return;
        }
        webPerm = request;
        ActivityCompat.requestPermissions(this, need.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_NOTIF) return;
        if (code != REQ_PERM || webPerm == null) return;
        List<String> granted = new ArrayList<>();
        boolean cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        boolean mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        for (String r : webPerm.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r) && cam) granted.add(r);
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r) && mic) granted.add(r);
        }
        if (granted.isEmpty()) webPerm.deny();
        else webPerm.grant(granted.toArray(new String[0]));
        webPerm = null;
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
    }

    private boolean openChooser(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        if (fileCb != null) fileCb.onReceiveValue(null);
        fileCb = cb;
        try {
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            String[] accept = params.getAcceptTypes();
            if (accept != null && accept.length > 0 && accept[0] != null && accept[0].length() > 0) {
                pick.setType(accept[0]);
            }
            if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }

            File shot = new File(getCacheDir(), "ily_shot_" + System.currentTimeMillis() + ".jpg");
            cameraUri = FileProvider.getUriForFile(this, getPackageName() + ".files", shot);
            Intent photo = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            photo.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            photo.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent video = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);

            Intent chooser = Intent.createChooser(pick, "Выберите файл");
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Parcelable[]{photo, video});
            startActivityForResult(chooser, REQ_FILE);
            return true;
        } catch (Throwable e) {
            fileCb = null;
            return false;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_FILE || fileCb == null) return;
        Uri[] out = null;
        if (result == RESULT_OK) {
            if (data != null && data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                out = new Uri[n];
                for (int i = 0; i < n; i++) out[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data != null && data.getData() != null) {
                out = new Uri[]{data.getData()};
            } else if (cameraUri != null) {
                out = new Uri[]{cameraUri};
            }
        }
        fileCb.onReceiveValue(out);
        fileCb = null;
        cameraUri = null;
    }

    public void syncPush() {
        try {
            FirebaseApp.initializeApp(this);
            if (FirebaseApp.getApps(this).isEmpty()) return;
            FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
                if (task.isSuccessful() && task.getResult() != null) {
                    IlyApi.registerPush(this, task.getResult());
                }
            });
        } catch (Throwable ignored) {
        }
    }

    public void reloadApp() {
        fellBack = false;
        web.loadUrl(BuildConfig.API_BASE + BuildConfig.APP_PATH);
    }

    public void checkUpdate(final boolean manual) {
        new Thread(() -> {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("version_code", String.valueOf(BuildConfig.VERSION_CODE));
            f.put("version_name", BuildConfig.VERSION_NAME);
            JSONObject r = IlyApi.post(MainActivity.this, "app_update_check", f);
            boolean ok = r.optBoolean("success", false);
            JSONObject d = r.optJSONObject("data");
            if (d == null) d = r;
            final boolean avail = ok && d.optBoolean("update_available", false);
            final String url = d.optString("apk_url", BuildConfig.API_BASE + "/app/ILY-Messenger.apk");
            final String ver = d.optString("version", "");
            final String log = d.optString("changelog", "");
            final boolean force = d.optBoolean("force", false);
            runOnUiThread(() -> {
                if (!avail) {
                    if (manual) Toast.makeText(this, "У вас актуальная версия", Toast.LENGTH_SHORT).show();
                    return;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(this);
                b.setTitle("Доступно обновление " + ver);
                b.setMessage(log.length() > 0 ? log : "Вышла новая версия приложения клуба. Скачать и установить поверх текущей? Вход и переписка сохранятся.");
                b.setPositiveButton("Скачать", (di, w) -> downloadApk(url));
                if (!force) b.setNegativeButton("Позже", null);
                b.setCancelable(!force);
                b.show();
            });
        }).start();
    }

    private void downloadApk(String url) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("Разрешите установку")
                    .setMessage("Android просит разрешить установку приложений из этого источника. Включите переключатель и вернитесь назад — затем нажмите «Скачать» снова.")
                    .setPositiveButton("Открыть настройки", (d, w) -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                            i.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable ignored) {
                        }
                    })
                    .setNegativeButton("Позже", null)
                    .show();
            return;
        }
        try {
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) return;
            DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));
            rq.setTitle("Мессенджер Клуба ILY");
            rq.setDescription("Загрузка обновления");
            rq.setMimeType("application/vnd.android.package-archive");
            rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            rq.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "ILY-Messenger.apk");
            final long id = dm.enqueue(rq);
            Toast.makeText(this, "Загрузка началась — смотрите шторку", Toast.LENGTH_LONG).show();
            BroadcastReceiver rec = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    long got = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (got != id) return;
                    try {
                        unregisterReceiver(this);
                    } catch (Throwable ignored) {
                    }
                    Uri uri = dm.getUriForDownloadedFile(id);
                    if (uri == null) return;
                    Intent inst = new Intent(Intent.ACTION_VIEW);
                    inst.setDataAndType(uri, "application/vnd.android.package-archive");
                    inst.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(inst);
                    } catch (Throwable ignored) {
                    }
                }
            };
            ContextCompat.registerReceiver(this, rec, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED);
        } catch (Throwable e) {
            openExternal(url);
        }
    }

    public static void forwardPush(String title, String body, String url) {
        MainActivity a = live == null ? null : live.get();
        if (a == null) return;
        String hash = "";
        if (url != null && url.contains("#")) hash = safeArg(url.substring(url.indexOf('#') + 1));
        final String h = hash;
        a.runOnUiThread(() -> {
            try {
                a.web.evaluateJavascript("try{if(window.pollBadges){window.pollBadges();}"
                        + "if('" + h + "'.length>0&&window.routeHash){window.routeHash('" + h + "');}}catch(e){}", null);
            } catch (Throwable ignored) {
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }
}
