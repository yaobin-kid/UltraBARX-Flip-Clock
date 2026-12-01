package com.flip.screensaver;

import android.webkit.JavascriptInterface;

import wendu.dsbridge.CompletionHandler;

/**
 * 通过 DSBridge 暴露给网页的原生 API。
 * 同步方法签名为 xxx(Object args)，异步方法签名为 xxx(Object args, CompletionHandler handler)。
 */
public final class ScreensaverBridge {

    private final ScreensaverActivity host;

    ScreensaverBridge(ScreensaverActivity host) {
        this.host = host;
    }

    @JavascriptInterface
    public boolean isNative(Object args) {
        return true;
    }

    @JavascriptInterface
    public String getVersion(Object args) {
        return host.versionName();
    }

    /** 退出屏保，回到宿主。 */
    @JavascriptInterface
    public void close(Object args, CompletionHandler handler) {
        host.finishOnUiThread();
        if (handler != null) {
            handler.complete();
        }
    }

    @JavascriptInterface
    public void toast(Object args, CompletionHandler handler) {
        if (args != null) {
            host.toastOnUiThread(String.valueOf(args));
        }
        if (handler != null) {
            handler.complete();
        }
    }

    /** 读取原生保存的页面设置（JSON 字符串，未保存过则返回空串）。 */
    @JavascriptInterface
    public String loadSettings(Object args) {
        return host.loadSettingsJson();
    }

    /** 保存页面设置到原生 SharedPreferences。 */
    @JavascriptInterface
    public void saveSettings(Object args, CompletionHandler handler) {
        if (args != null) {
            host.saveSettingsJson(String.valueOf(args));
        }
        if (handler != null) {
            handler.complete();
        }
    }
}
