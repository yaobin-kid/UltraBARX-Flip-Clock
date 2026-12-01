package com.flip.screensaver;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.lang.ref.WeakReference;

import wendu.dsbridge.DWebView;

/**
 * 屏保入口：全屏 WebView 加载内置的 index.html。
 * 按《屏保应用开发文档》实现协议 1：显式启动、收到 STOP 后 finish。
 */
public final class ScreensaverActivity extends Activity {

    private static final String ACTION_STOP = "com.ultrabar.screensaver.action.STOP";
    private static final String PAGE_URL = "file:///android_asset/index.html";
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final String PREFS_NAME = "flipclock";
    private static final String PREFS_KEY_SETTINGS = "settings.v2";

    private DWebView webView;
    private PowerManager.WakeLock wakeLock;
    private ValueCallback<Uri[]> fileChooserCallback;

    /** 供插件 HTTP 服务推送设置时定位当前正在显示的屏保 */
    private static WeakReference<ScreensaverActivity> current;

    /** 浏览器端保存设置后由 PluginService 调用，屏保实时应用最新配置 */
    static void pushSettings(String settingsJson) {
        ScreensaverActivity activity = current == null ? null : current.get();
        if (activity == null) return;
        activity.runOnUiThread(() -> activity.applySettingsJson(settingsJson));
    }

    private void applySettingsJson(String settingsJson) {
        if (webView == null || settingsJson == null) return;
        String js = "window.applySettingsFromNative && window.applySettingsFromNative("
                + JSONObject.quote(settingsJson) + ")";
        webView.evaluateJavascript(js, null);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 屏保可能已经退出，宿主补发的 STOP 此时直接结束，不要展示界面
        if (isStop(getIntent())) {
            finish();
            return;
        }

        // 屏保需要覆盖锁屏/控制面板，并在宿主启动时点亮屏幕
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);

        // 宿主直接拉起屏保时可能仍处于熄屏状态，主动点亮屏幕
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "HtmlFlip:Screensaver");
            wakeLock.acquire();
        }

        setContentView(R.layout.activity_screensaver);
        current = new WeakReference<>(this);

        webView = findViewById(R.id.webview);
        configureWebView();

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            DWebView.setWebContentsDebuggingEnabled(true);
        }

        webView.loadUrl(PAGE_URL);
        enterFullscreen();

        // 启动插件服务：注册成功后即可对外提供上传页面
        try {
            Intent serviceIntent = new Intent(this, PluginService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception e) {
            Log.w("HtmlFlip", "plugin service start failed", e);
        }
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(false);
        settings.setLoadWithOverviewMode(false);
        settings.setTextZoom(100);

        webView.setBackgroundColor(Color.BLACK);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLongClickable(false);
        webView.setHapticFeedbackEnabled(false);

        // JSBridge：DSBridge，页面通过 window.dsBridge 调用
        webView.addJavascriptObject(new ScreensaverBridge(this), null);

        // 屏保只展示内置页面，不跟随任何外部跳转
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
        });

        // 网页里的“选择背景图片”需要原生文件选择器
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileChooserCallback != null) {
                    fileChooserCallback.onReceiveValue(null);
                }
                fileChooserCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Exception e) {
                    fileChooserCallback = null;
                    return false;
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (fileChooserCallback != null) {
                fileChooserCallback.onReceiveValue(collectUris(resultCode, data));
                fileChooserCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private Uri[] collectUris(int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) {
            return null;
        }
        if (data.getClipData() != null) {
            int count = data.getClipData().getItemCount();
            Uri[] uris = new Uri[count];
            for (int i = 0; i < count; i++) {
                uris[i] = data.getClipData().getItemAt(i).getUri();
            }
            return uris;
        }
        Uri uri = data.getData();
        return uri == null ? null : new Uri[]{uri};
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isStop(intent)) {
            finish();
        }
    }

    private boolean isStop(Intent intent) {
        return intent != null && ACTION_STOP.equals(intent.getAction());
    }

    @SuppressWarnings("deprecation")
    private void enterFullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterFullscreen();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        enterFullscreen();
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (current != null && current.get() == this) current = null;
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
        if (webView != null) {
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /* ---------- JSBridge 调用入口 ---------- */

    String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "1.0";
        }
    }

    void finishOnUiThread() {
        runOnUiThread(this::finish);
    }

    void toastOnUiThread(final String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    /** 页面设置存放在原生 SharedPreferences，避免只依赖 WebView 的 localStorage。 */
    String loadSettingsJson() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(PREFS_KEY_SETTINGS, "");
    }

    void saveSettingsJson(String json) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(PREFS_KEY_SETTINGS, json)
                .apply();
    }
}
