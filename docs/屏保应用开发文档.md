# 屏保应用开发文档

开发一个屏保应用，只需要提供一个可被启动的全屏 Activity、一张预览图，并在收到 STOP 时退出。其余展示内容由应用自行决定。

> 协议版本：1
>
> 参考实现：本仓库 `screensaver` 模块（包名 `com.ultrabar.screensaver`）。

---

## 1. 快速开始

### 1.1 声明屏保元数据

在 `AndroidManifest.xml` 的 `<application>` 中声明：

```xml
<application
    android:label="StellarRing"
    android:icon="@mipmap/ic_launcher">

    <!-- 声明这是屏保应用 -->
    <meta-data
        android:name="ULTRABAR_APP_TYPE"
        android:value="screensaver" />

    <!-- 协议版本，当前固定填 1 -->
    <meta-data
        android:name="com.ultrabar.screensaver.protocol"
        android:value="1" />

    <!-- 屏保 Activity，支持全类名或 .XxxActivity -->
    <meta-data
        android:name="com.ultrabar.screensaver.activity"
        android:value=".VideoActivity" />

    <!-- 预览图，必须提供 -->
    <meta-data
        android:name="com.ultrabar.screensaver.preview"
        android:resource="@drawable/screensaver_preview" />

</application>
```

以上元数据均为必需项。缺少预览图或预览图资源无法读取时，应用不会出现在屏保列表中。

### 1.2 声明控制 Activity

```xml
<activity
    android:name=".VideoActivity"
    android:exported="true"
    android:launchMode="singleTask"
    android:screenOrientation="landscape"
    android:theme="@android:style/Theme.NoTitleBar.Fullscreen">

    <intent-filter>
        <action android:name="com.ultrabar.screensaver.action.STOP" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

### 1.3 处理 STOP

```java
public class VideoActivity extends Activity {

    private static final String ACTION_STOP = "com.ultrabar.screensaver.action.STOP";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 屏保可能已经退出，宿主补发的 STOP 此时直接结束，不要展示界面
        if (isStop(getIntent())) {
            finish();
            return;
        }

        // 正常展示屏保
        setContentView(R.layout.activity_screensaver);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (isStop(intent)) {
            finish();
        }
    }

    private boolean isStop(Intent intent) {
        return intent != null && ACTION_STOP.equals(intent.getAction());
    }
}
```

到这里屏保就可以被正常启动和关闭了。

---

## 2. 启动与停止

### 启动

宿主会用**显式 Component** 启动你在元数据里声明的 Activity：

```java
Intent intent = new Intent();
intent.setComponent(new ComponentName(pkg, activityClass));
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
context.startActivity(intent);
```

- 启动时**没有 Action，也没有 Extras**；
- 你的 Activity 按正常启动流程展示即可，不需要解析任何参数。

### 停止

宿主需要关闭屏保时，会向当前 Activity 发送：

| 项 | 值 |
|---|---|
| Action | `com.ultrabar.screensaver.action.STOP` |
| Extras | 无 |

你的应用收到 STOP 后调用 `finish()` 即可。

应用**不需要**：

- 处理触摸事件；
- 发送退出广播；
- 处理启动参数；
- 关心宿主如何调度屏保。

用户按返回键退出屏保也可以，使用系统默认行为即可，不需要额外代码。

---

## 3. 预览图（必须）

### 3.1 声明方式

推荐使用 `android:resource`：

```xml
<meta-data
    android:name="com.ultrabar.screensaver.preview"
    android:resource="@drawable/screensaver_preview" />
```

也支持 `android:value` 写资源名：

```xml
<meta-data
    android:name="com.ultrabar.screensaver.preview"
    android:value="screensaver_preview" />
```

说明：

- 预览图是必须的，未声明或资源无法读取时，应用不会出现在屏保列表中；
- 预览图必须是屏保应用自己的资源；
- `android:value` 只能写资源名，不能写路径或 URL；
- 不支持 `file://`、`content://`、网络 URL。

### 3.2 规格建议

| 项 | 建议 |
|---|---|
| 比例 | 约 2:1 |
| 尺寸 | 480 × 236 px 或 960 × 472 px |
| 大小 | < 1 MB |
| 格式 | PNG / WebP / VectorDrawable |
| 内容 | 静态画面，主体放在中间，底部不要放关键内容 |

---

## 4. 调试

```bash
# 安装屏保应用
adb install -r app-debug.apk

# 手动启动屏保
adb shell am start -n com.ultrabar.screensaver/.ScreensaverActivity

# 手动发送 STOP
adb shell am start -a com.ultrabar.screensaver.action.STOP \
  -n com.ultrabar.screensaver/.ScreensaverActivity

# 确认当前前台界面
adb shell dumpsys window | grep mCurrentFocus
```

---

## 5. 接入检查清单

- [ ] 声明 `ULTRABAR_APP_TYPE=screensaver`
- [ ] 声明 `com.ultrabar.screensaver.protocol=1`
- [ ] 声明 `com.ultrabar.screensaver.activity`，值与控制 Activity 一致
- [ ] Activity `exported=true`、`singleTask`
- [ ] 在 `onCreate` / `onNewIntent` 处理 STOP 并 `finish()`
- [ ] 声明预览图元数据，并确保资源可读取
