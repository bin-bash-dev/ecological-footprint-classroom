# 参考项目与设计依据

本项目的课堂守护壳为原创实现，未复制下列项目的源代码。开始实现前检查了这些成熟项目的机制与取舍，用于确定本应用的分层方案。

## 1. KioskKnight（MIT）

- 仓库：<https://github.com/kiosknight/kiosknight-android>
- 参考内容：README、`DevicePolicyController.kt`、`KioskActivity.kt`。
- 采用的做法：
  - 用 Device Owner + `setLockTaskPackages` + `startLockTask` 做单应用锁定；
  - 通过 `addPersistentPreferredActivity` 让 Home 回到课堂应用，退出时清理偏好；
  - PIN 哈希后保存，退出前验证；
  - ADB 一次性设置 Device Owner。
- 本项目没有照搬其 Kotlin/Compose 实现，而是用原生 Java + 平台 API 实现；并额外加入按上游 commit 更新计算器和无障碍全屏兜底。

## 2. WebView Kiosk（AGPL-3.0）

- 仓库：<https://github.com/nktnet1/webview-kiosk>
- 参考内容：README 的功能清单和文档目录（仅作为功能/产品参考，未复制代码）。
- 启发：WebView 型 kiosk 需要默认 Launcher、Lock Task、退出控制和本地文件能力；本项目将本地内容限制在 `https://classroom.local` 虚拟源下，避免 WebView 直接访问任意 `file://`。

## 3. FreeKiosk（MIT）

- 仓库：<https://github.com/RushB-fr/freekiosk>
- 参考内容：README 与 ADB 配置文档。
- 启发：Device Owner 是外部应用锁定和权限管理的主路径，PIN 保护管理入口；无障碍/悬浮窗只应作为补充层，而不能替代系统级锁定。

## 4. mrugacz95/kiosk（MIT）

- 仓库：<https://github.com/mrugacz95/kiosk>
- 参考内容：README 与源码布局。
- 启发：`DevicePolicyManager.setLockTaskPackages(admin, arrayOf(packageName))` 后调用 `startLockTask()`；未加入 allowlist 时只会进入可被手势退出的屏幕固定，因此本项目在未设置 Device Owner 时不会调用 `startLockTask()`，避免把学生留在“固定屏幕”确认框。

## 5. Android 官方企业文档

- Lock Task Mode：<https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode>
- DevicePolicyManager：<https://developer.android.com/reference/android/app/admin/DevicePolicyManager>
- 关键结论：
  - `setLockTaskFeatures(NONE)` 可关闭 Lock Task 中的 Home、Overview、通知和全局电源菜单；
  - `setStatusBarDisabled`、`setKeyguardDisabled`、`setUninstallBlocked` 配合 Device Owner 使用；
  - Android 10 的 `setSecureSetting` 白名单不包含无障碍开关，因此应用不能静默开启无障碍，只能引导教师在系统设置中开启；
  - 应用被设为一个 `HOME` Activity 并设置 persistent preferred 后，按 Home 和重启会回到课堂应用。

## 6. 上游生态足迹计算器（MIT）

- 仓库：<https://github.com/bin-bash-dev/ecological-footprint>
- 固定 commit：`0e03f8c0fec2e73f2c55072350a82bc74d20b69d`。
- 参考内容：README、ARCHITECTURE.md、calculator 源码与数据。
- 启发：
  - 上游是零构建、无 CDN、无运行时 fetch 的传统脚本站点，适合整体内置到 APK；
  - 采用其 `calculator/src/**`、`calculator/assets/**`、`index.html`、`styles.css` 作为运行时快照；
  - 曾加入本地 WebView 兼容层注入 `Object.hasOwn` polyfill，不修改上游快照文件本身；该兼容层已按要求从 APK 移除，后续由上游仓库吸纳修复。

## 设计取舍

| 需求 | 选用方案 | 原因 |
| --- | --- | --- |
| 防止学生退出/切换 | Device Owner + Lock Task 为主 | 系统级、无 root、重启仍生效；不依赖可被设置关闭的悬浮窗 |
| 作为兜底的全屏覆盖 | AccessibilityService + `TYPE_ACCESSIBILITY_OVERLAY` | 可在检测到外部窗口时遮挡并拉回；但可被教师关闭，所以不能单独作为主防线 |
| 退出方式 | 守护开关（密码关闭） | 关闭后不杀应用，系统栏和最近任务恢复，便于教师正常使用和返回；再次开启前执行无障碍门禁 |
| 内容更新 | 上游 GitHub commit + `gh-proxy.com` | 当前私有仓库只保存课堂壳，更新不依赖私有仓库；以 commit 为唯一版本标准 |
| 更新安全 | GitHub tree 的 blob SHA-1、文件大小、脚本引用校验、暂存后原子切换 | 代理只负责传输，内容完整性由 GitHub 提供的哈希校验；不会执行 HTML 错误页或半截快照 |
| 密码 | PBKDF2WithHmacSHA256，随机盐 16 字节，120000 次，256 位 | 不存明文，错误密码无反馈泄漏；忘记密码使用 ADB-only 恢复入口 |
