# 生态足迹课堂（Android 课堂守护壳）

面向高中生态足迹公开课的 Android 平板专用应用：内置 [bin-bash-dev/ecological-footprint](https://github.com/bin-bash-dev/ecological-footprint) 的离线计算器，通过 Device Owner + Lock Task 和无障碍全屏守护防止学生脱离课堂，首页仅保留计算器、检查更新、守护开关三个入口。

仓库已公开：[bin-bash-dev/ecological-footprint-classroom](https://github.com/bin-bash-dev/ecological-footprint-classroom)。

![守护开启首页](docs/screenshots/home-guard-on.png)

## 首页三个入口

1. **生态足迹计算器**：打开内置计算器（离线可用），顶部有“返回首页”。
2. **同步上游更新**：一次检查并更新计算器内容和守护程序本身。计算器内容来自上游 `main`；守护程序从本仓库最新 GitHub Release 获取，校验通过后由设备所有者静默安装并自动恢复课堂。
3. **守护开关**：开启状态下输入教师密码可关闭守护；关闭后仍停留在本应用，系统栏恢复，可按 Home 正常使用平板，任务保留在最近任务中。再次点击卡片会先执行防退出保护检查，再重新开启守护。

界面除诊断日志外只展示功能说明，不直接显示 Device Owner、Lock Task、commit、Git blob、代理地址或无障碍等实现术语。

![计算器](docs/screenshots/calculator.png)

## 防退出保护门禁

点击“开启守护”时立即检测无障碍守护服务：

- 已启用：直接进入系统级锁定并启用页面守护。
- 未启用：弹出三选一对话框：
  - **忽略**：不启用防退出保护，仅使用 Device Owner 的课堂锁定；状态显示“基础模式”。
  - **重新检测**：再次检查当前状态。
  - **去开启**：打开系统设置页，并临时解除锁定任务，保证设置页可以正常打开；在系统里打开“生态足迹课堂守护”后，服务会自动返回课堂并进入锁定。

选择“忽略”只对本次守护生效；关闭守护后会清除忽略标记，下次开启仍会重新检查。

## 防截图与录屏

- 守护开启时，Device Owner 调用 `setScreenCaptureDisabled(true)`，同时 `MainActivity` 与 `CalculatorActivity` 设置 `FLAG_SECURE`，阻止系统截图、录屏和最近任务缩略图泄露内容。
- 关闭守护时恢复截图能力，教师可正常截屏。
- 自检中包含“防截图保护”检查项。
- 该能力无法阻止使用外部相机直接拍摄屏幕。

## 守护自检

每次点击“开启守护”都会自动执行一次自检，并在进入锁定后弹出逐项结果：

- 教师密码、课堂管理权限、防退出保护、课堂锁定、防截图保护
- 页面守护连接、边缘手势拦截、开机自动恢复、更新网络

全部关键项通过才保持守护开启；部分功能未开启时显示“守护自检通过（基础模式）”并列出提示；关键项失败会自动关闭守护并恢复系统栏，提供“重新自检”。实现细节与原始诊断只写入 logcat。

![守护自检](docs/screenshots/self-check.png)

## 防脱控分层

1. **Device Owner + Lock Task**：通过 ADB 将应用设为设备所有者；开启守护时调用 `setLockTaskPackages`、`setLockTaskFeatures(NONE)`、`startLockTask()`，禁用状态栏、锁屏、通知、最近任务和电源菜单；设置卸载阻止与持久 HOME，重启后仍回到课堂。
2. **无障碍全屏守护**：`KioskAccessibilityService` 监听窗口切换并绘制 `TYPE_ACCESSIBILITY_OVERLAY` 全屏遮挡层，拦截 Home/Back/最近任务等按键；检测到其他应用或系统界面时立即覆盖并拉回 `MainActivity`。守护开启时还会在屏幕底部 32dp 区域放置透明手势拦截层，阻止从底部上滑露出系统导航栏或卡到桌面。
3. **密码保护**：教师密码使用 PBKDF2WithHmacSHA256（随机盐，120000 次迭代）保存，不保存明文；错误密码拒绝关闭守护。空密码或非数字输入会直接提示“请输入教师密码”，不进入 PBKDF2，避免旧系统因 `InvalidKeySpecException: password empty` 闪退。
4. **恢复入口**：`TeacherResetActivity` 受 `android.permission.DUMP` 保护，只有 ADB shell 可启动，普通应用无法调用。

![关闭守护](docs/screenshots/guard-off.png)

![最近任务保留应用](docs/screenshots/recents.png)

## 更新机制

### 计算器内容

- 上游仓库：`bin-bash-dev/ecological-footprint`，分支 `main`。
- 版本标准：上游最新 commit 的完整 40 位 SHA。
- 检查接口（经代理）：`https://gh-proxy.com/https://api.github.com/repos/bin-bash-dev/ecological-footprint/commits?sha=main&per_page=1`。
- 文件来源：同一 commit 的 `raw.githubusercontent.com` 路径，同样经 `gh-proxy.com`。
- 拉取范围：`calculator/index.html`、`calculator/styles.css`、`calculator/src/**`、`calculator/assets/**` 及 calculator 根目录的静态资源；不拉取报告、截图、测试和 `calculator/data/**`。
- 完整性：逐个文件按 GitHub tree 的 Git blob SHA-1 和大小校验；校验 `index.html` 引用脚本存在且无外链；全部通过后才把 `filesDir/calculator_versions/<sha>` 设为活动快照。
- 防缓存：GitHub API 查询带时间戳参数，连接禁用 HTTP 缓存并发送 `Cache-Control: no-cache` / `Pragma: no-cache`。
- WebView 通过 `https://classroom.local` 的本地拦截服务读取活动快照，外部 URL 一律阻止；学生的 `localStorage` 进度在更新后保留。
- 目标平板为 Huawei WebView（Chromium 92）时，内置快照已包含上游的旧内核兼容修复。

### 守护程序（APK 自更新）

- 仓库：`bin-bash-dev/ecological-footprint-classroom` 的最新公开 Release，资产固定为 `ecological-footprint-classroom.apk`。
- 检查接口（经代理）：`https://gh-proxy.com/https://api.github.com/repos/bin-bash-dev/ecological-footprint-classroom/releases/latest`。
- 当前版本以 `versionName` 与 Release tag 比较；相同则不再下载。
- 下载到应用缓存，按 Release 声明的文件大小和可选 SHA-256 摘要校验。
- 安装前使用 `PackageManager.getPackageArchiveInfo` 校验：包名必须为 `cn.classroom.ecofootprint`，`versionCode` 必须大于已安装版本，APK 签名证书 SHA-256 必须与已安装应用一致。
- 仅在 Device Owner 模式下使用 `PackageInstaller` 会话静默安装；安装状态由 `UpdateInstallReceiver` 接收，成功后自动重启并恢复课堂守护，失败时显示通俗提示并在 logcat 记录详情。
- 未完成设备管理的设备不会自动安装，只提示连接电脑更新。
- 升级必须继续使用仓库外保留的同一发布签名；签名不一致的 APK 会被拒绝。
- 检查更新会依次处理计算器和守护程序；其中一项失败不会阻止另一项继续，结果分别显示。

## 构建

环境要求：JDK 17+、Android SDK Platform 37、Build-Tools 37.0.0。项目使用 Gradle Wrapper 9.5.0、Android Gradle Plugin 9.3.3，无第三方 Android 依赖。

```bash
# 首次构建前生成发布签名（不要提交 keystore）
cp keystore.properties.example keystore.properties
# 按示例文件填写 storePassword/keyPassword，并生成 keystore/classroom-release.jks

./gradlew.bat assembleRelease --no-daemon
# Windows 输出：app/build/outputs/apk/release/app-release.apk
```

`keystore/`、`keystore.properties`、`local.properties`、`build/`、`dist/` 已在 `.gitignore` 中忽略。发布签名必须长期保留，后续 APK 升级必须使用同一签名。

## 发布 Release

1. 更新 `app/build.gradle` 的 `versionCode` 和 `versionName`，确保签名与之前版本一致。
2. 构建 Release APK，复制为固定资产名：`ecological-footprint-classroom.apk`。
3. 推送代码与 tag（例如 `v1.1.0`），然后发布 GitHub Release 并上传该资产：

```bash
gh release create v1.1.0 \
  "dist/ecological-footprint-classroom-v1.1.0.apk#ecological-footprint-classroom.apk" \
  --repo bin-bash-dev/ecological-footprint-classroom \
  --title "v1.1.0" --notes-file RELEASE_NOTES.md
```

（资产路径后的 `#` 指定 GitHub Release 下载文件名，必须是 `ecological-footprint-classroom.apk`。）

## 安装与 Device Owner

```bash
adb install -r dist/ecological-footprint-classroom-v1.1.0.apk
adb shell dpm set-device-owner cn.classroom.ecofootprint/.admin.KioskDeviceAdminReceiver
```

`dpm set-device-owner` 要求设备没有已登录账号；本测试平板已成功设置。若设备已有账号，需要先在系统设置中移除账号或恢复出厂设置后重新部署。

## 首次使用

1. 打开“生态足迹课堂”，设置 6–12 位数字教师密码并保存。
2. 回到首页点击“开启守护”。
3. 若“防退出保护”未开启，按门禁弹窗选择“去开启”，在系统设置中打开“生态足迹课堂守护”；或选择“忽略”仅使用课堂锁定。
4. 需要暂时正常使用平板时，点击“守护开关”并输入教师密码关闭守护；用最近任务或桌面图标可回到应用，再点击“开启守护”恢复。

## 强制重启与恢复说明

- Android / Device Owner 不能拦截电源键在硬件或内核层触发的超长按强制复位；恢复模式、按键组合复位和物理断电也不能由普通应用阻止。
- 守护开启时已启用 Device Owner、Lock Task 持久策略、`MainActivity` 持久 HOME 以及 `BootReceiver`。重启、快速重启、解锁完成或应用更新后会尝试自动拉起课堂应用，并在 `onResume` 重新进入 Lock Task、恢复无障碍守护和底部手势拦截。
- 无障碍服务在开启守护时会尝试消费 `KEYCODE_POWER` 事件，以减少框架层电源键行为；该拦截不能保证阻止硬件级强制复位。
- 课堂管理上建议配合使用能遮住电源键的保护壳、由教师保管设备，并不要在课堂平板上保留学生可用的 ADB 或开发者选项。

## 修改教师密码（隐藏手势）

守护关闭时，连续点击右上角状态标签“守护已关闭”6 次（相邻两次间隔不超过 3 秒），再在 30 秒内长按“守护开关”卡片，即可进入“修改教师密码”界面。修改时必须验证当前教师密码，并输入两次新的 6–12 位数字密码；新密码不能与当前密码相同。修改成功后守护保持关闭，点击“开启守护”恢复锁定。

- 守护开启时点击状态标签不会计数，长按卡片没有额外动作。
- 切到后台再回到页面，或超过手势时间窗口，计数和待长按状态会自动重置。
- 必须验证当前教师密码，不能仅凭手势绕过密码。

![修改教师密码](docs/screenshots/password-change.png)

## 忘记密码 / 测试重置

```bash
adb shell am start -n cn.classroom.ecofootprint/.TeacherResetActivity
```

该命令会清除教师密码、关闭守护并恢复系统栏。重新打开应用即可设置新密码。它受 `android.permission.DUMP` 保护，普通第三方应用没有该权限。

本测试平板当前保留的测试密码为 `666666`；正式上课前请用上面的 ADB 重置命令清空，并设置教师自己的密码。

## 已验证项目

详见 [docs/TESTING.md](docs/TESTING.md)。核心结果：

- 设备：`AGR-W09HN`，Android 10（API 29），Huawei WebView。
- 上游计算器更新真实下载并校验文件，更新后的快照可正常打开。
- 守护开启时 `KEYCODE_HOME`、`KEYCODE_APP_SWITCH`、`KEYCODE_BACK` 与外部 `am start` 均不能离开应用（`mLockTaskModeState=LOCKED`）。
- 关闭守护后 `mLockTaskModeState=NONE`，按 Home 到桌面，应用出现在最近任务中，可点击卡片返回。
- 防退出保护门禁三个选项均验证：未启用时“重新检测”保留弹窗；“忽略”以基础模式进入课堂锁定；“去开启”打开系统设置，启用服务后自动返回并恢复锁定。
- 守护自检的完整通过和基础模式路径已验证，关键项失败会自动关闭守护。
- 错误密码被拒绝；ADB 重置入口可用；隐藏手势修改密码已验证。
- v1.1.0 通过公开仓库的最新 Release 完成一次真实的自更新：下载、大小/摘要、包名/版本/签名校验、`PackageInstaller` 安装及自动恢复链路见测试记录。

## 已知边界

- 需要把“无障碍检查”作为开启守护的门禁时，用户可选择“忽略”仅用课堂锁定；此时没有全屏覆盖层，安全性依赖 Device Owner。
- 学生如果获得 ADB、恢复模式或物理接触电源/恢复按键，仍可能通过系统级手段绕过；公开课前请勿把 USB 调试或开发者选项交给学生。
- 首次启用无障碍必须由教师在系统设置里手动打开；Android 10 的 Device Owner API 不允许应用静默写入无障碍开关。
- 计算器更新依赖 `gh-proxy.com` 与 GitHub 的网络可达性；守护程序自更新同样依赖公开 Release 与该网络路径。
- 自动更新守护程序要求设备已完成 Device Owner 设置；未完成设置时应用只提示连接电脑安装。
- 公开仓库的 Release 资产必须保持固定文件名和同一签名，缺失或校验失败时不会安装。

## 目录

- `app/src/main/java/cn/classroom/ecofootprint/`：守护、密码、更新、WebView 壳。
- `app/src/main/assets/calculator/`：内置上游计算器快照（`upstream.json` 记录 commit 和文件校验值）。
- `tools/vendor_calculator.mjs`：按上游 commit 重新同步内置快照的维护脚本。
- `docs/REFERENCES.md`：成熟项目与设计依据。
- `docs/TESTING.md`：ADB 验证记录。
