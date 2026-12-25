# 真机验证记录

设备：`AGR-W09HN`，Android 10（API 29），屏幕 1280×800，已通过 ADB 连接。
WebView：`com.huawei.webview` 12.1.2.326，内核 Chromium 92.0.4515.105。

## 1. 安装与 Device Owner

```bash
adb install -r dist/ecological-footprint-classroom-v1.0.0.apk
adb shell dpm set-device-owner cn.classroom.ecofootprint/.admin.KioskDeviceAdminReceiver
```

结果：`Success: Device owner set ...`，应用包 `cn.classroom.ecofootprint`，versionCode 1，versionName 1.0.0。

## 2. 计算器渲染问题与历史修复（兼容层已移除）

首次打开计算器只显示页眉和页脚，主内容未挂载。临时在 `CalculatorActivity` 中打开 WebChromeClient 控制台日志，logcat 显示：

```text
Uncaught TypeError: Object.hasOwn is not a function @https://classroom.local/src/core/contributions.js:135
Uncaught TypeError: Object.hasOwn is not a function @https://classroom.local/src/pages/regional_page.js:32
```

原因：Huawei WebView 12 基于 Chromium 92，而 `Object.hasOwn` 在 Chromium 93 才提供。

修复：`LocalContentServer` 在返回 `index.html` 时注入等价 polyfill：

```js
if (!Object.hasOwn) {
  Object.hasOwn = function (o, p) {
    return Object.prototype.hasOwnProperty.call(o, p);
  };
}
```

验证：重装后计算器课堂页正常渲染，logcat 中 `CalculatorWeb` 无错误；可滚动并进入预测卡片。截图：`docs/screenshots/calculator.png`。

> 后续变更：按新要求，`LocalContentServer` 中的 polyfill 注入已从 APK 移除。上游当前最新 commit `0e03f8c` 仍使用 `Object.hasOwn`，尚未吸纳该修复；上述正常渲染记录对应移除前的版本，移除后的新 APK 需等上游提交修复并通过“同步上游更新”获取后才能在该平板上正常显示。

## 3. 上游 commit 更新

### 3.1 已是最新

在 bundled commit 为 `0e03f8c0fec2e73f2c55072350a82bc74d20b69d` 时点击“检查更新”，应用通过 `gh-proxy.com` 请求 GitHub API，返回“已是最新版本”，显示上游最新 commit `0e03f8c`。

### 3.2 真实下载与切换

为了覆盖实际下载路径，临时把内置 manifest 的 commit 改为上一提交 `1fbcdb40c18ed022cbafce38632285ab3ac4ca7f`，构建并安装测试包；首页显示 `1fbcdb4`。点击更新后：

- 从上游最新 commit 读取 tree；
- 下载并校验 58 个运行时文件；
- 全部通过 Git blob SHA-1 与大小校验后切换到 `0e03f8c`；
- 弹窗显示“已切换到上游 commit 0e03f8c … 已下载并通过 Git blob 校验 58 个文件”；
- 点击“打开计算器”后更新快照正常渲染，控制台无错误。

随后恢复内置 manifest 为上游最新 `0e03f8c` 并重新构建最终 APK。截图：`docs/screenshots/update-success.png`。

## 4. 防退出行为

守护开启时：

```bash
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_APP_SWITCH
adb shell input keyevent KEYCODE_BACK
adb shell am start -n com.android.settings/.Settings
```

结果：

- `mResumedActivity` 始终为 `cn.classroom.ecofootprint/.MainActivity`；
- `mLockTaskModeState=LOCKED`；
- 启动系统设置返回 `Error: Activity not started, unknown error code 101`（Lock Task 拦截）。

## 5. 守护开关

点击“关闭守护”，输入教师密码：

- `mLockTaskModeState=NONE`；
- 仍停留在 `MainActivity`，系统状态栏/导航栏恢复；
- 按 Home 后 `mResumedActivity` 为 `com.huawei.android.launcher/.unihome.UniHomeLauncher`；
- 最近任务列表中出现 `cn.classroom.ecofootprint` 任务；
- 在最近任务点击卡片可回到 `MainActivity`，守护保持关闭；
- 再点击“开启守护”恢复 `LOCKED`，Home 键再次被拦截。

截图：`docs/screenshots/guard-off.png`、`docs/screenshots/recents.png`。

## 6. 无障碍门禁

使用 ADB 清除无障碍服务登记后，点击“开启守护”：

- 弹出“无障碍守护未开启”，包含三个按钮：`重新检测`（neutral）、`忽略`（negative）、`去开启`（positive）；
- 此时 `mLockTaskModeState=NONE`，不会把用户困在锁定任务中；
- 点击“重新检测”：仍检测不到时保留弹窗并提示；
- 点击“忽略”：进入 `LOCKED`，状态栏显示“系统级守护中（无无障碍）”；
- 关闭守护后再次开启，重新触发门禁；
- 点击“去开启”：`mResumedActivity` 为 `com.android.settings/.Settings$AccessibilitySettingsActivity`，设置页正常显示“生态足迹课堂守护”；
- 在设置中开启该服务后，无障碍服务连接并自动把界面拉回 `MainActivity`，随后 `mLockTaskModeState=LOCKED`，状态栏显示“系统级守护已开启”，不再弹出门禁。

截图：`docs/screenshots/accessibility-gate.png`。

## 7. 密码与恢复

- 错误密码：弹窗显示“密码不正确，请重试”，`MainActivity` 保持锁定状态。
- 正确密码：关闭守护并停留在应用内（当前行为）；见第 5 节。
- ADB-only 恢复：`adb shell am start -n cn.classroom.ecofootprint/.TeacherResetActivity` 可清除密码、停止锁定并显示首次设置密码弹窗；普通应用因缺少 `android.permission.DUMP` 无法启动该 Activity。

## 8. 当前测试设备状态

- 设备所有者：`cn.classroom.ecofootprint/.admin.KioskDeviceAdminReceiver`；
- 教师测试密码：`246810`（正式使用前请用 ADB 重置并改为教师自己的密码）；
- 无障碍服务：已启用；
- 当前守护：已开启；
- 活动计算器 commit：`0e03f8c0fec2e73f2c55072350a82bc74d20b69d`。

## 9. 隐藏密码修改手势

守护关闭状态下进行以下 ADB 操作：

1. 未点击状态标签前直接长按守护开关：无弹窗。
2. 在 3 秒内连续点击状态标签“课堂守护已关闭”6 次（每次间隔不超过 3 秒），随后 30 秒内长按守护开关卡片：弹出“修改教师密码”界面，包含当前密码、新密码、确认新密码三个输入框。
3. 输入当前密码 `246810`，新密码 `135790`，确认 `135790` 后保存：提示“教师密码已修改”，守护保持关闭。
4. 点击“开启守护”进入 `LOCKED`；再点击“关闭守护”并输入旧密码 `246810`：提示“密码不正确，请重试”，`mLockTaskModeState` 保持 `LOCKED`。
5. 输入新密码 `135790`：成功关闭守护，`mLockTaskModeState=NONE`。
6. 再次通过相同手势把密码改回 `246810`，验证其可关闭守护，最后重新开启守护并保持 `LOCKED`。

截图：`docs/screenshots/password-change.png`。

