package com.flip.screensaver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import com.ultrabar.plugin.PluginClient;
import com.ultrabar.plugin.callback.PluginListener;
import com.ultrabar.plugin.model.ActionsPayload;
import com.ultrabar.plugin.model.RegisterPayload;
import com.ultrabar.plugin.model.RegisterResultPayload;

import java.util.Collections;

/**
 * Ultrabar 插件服务：注册成功后拿到 configServer.port，在该端口启动 HTTP 服务器，
 * 把 index.html 暴露出去，供用户在其它设备的浏览器里上传背景图片。
 */
public class PluginService extends Service {

    private static final String TAG = "PluginService";
    private static final String CHANNEL_ID = "htmlflip_plugin";

    private PluginClient client;
    private WebUploadServer uploadServer;

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundSafely();
        startPluginClient();
    }

    private void startForegroundSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Flip Clock", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Flip Clock")
                .setContentText("Background upload service")
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(1001, notification);
        }
    }

    private void startPluginClient() {
        client = new PluginClient();

        RegisterPayload register = new RegisterPayload();
        register.name = "Flip Clock";
        register.packageName = getPackageName();
        register.configBtnName = "Upload background";
        client.setRegisterConfig(register);

        client.setActionsConfig(new ActionsPayload(Collections.emptyList()));

        client.setPluginListener(new PluginListener() {
            @Override
            public void onRegisterSuccess(RegisterResultPayload result) {
                if (result == null || result.configServer == null) return;
                int port = result.configServer.port;
                Log.d(TAG, "register success, web port=" + port);
                if (BuildConfig.DEBUG) Log.d(TAG, "sessionToken=" + result.sessionToken);
                startUploadServer(port, result.sessionToken);
            }

            @Override
            public void onRegisterFailed(Throwable t) {
                Log.e(TAG, "register failed", t);
            }
        });

        client.startAsync();
    }

    private synchronized void startUploadServer(int port, String sessionToken) {
        if (uploadServer != null) {
            uploadServer.stop();
            uploadServer = null;
        }
        uploadServer = new WebUploadServer(this, port, sessionToken,
                json -> ScreensaverActivity.pushSettings(json));
        uploadServer.start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (uploadServer != null) {
            uploadServer.stop();
            uploadServer = null;
        }
        if (client != null) {
            client.stop();
            client = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
