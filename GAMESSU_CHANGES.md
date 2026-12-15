# GamesSU 管理器 — 移植与重构说明

本目录是基于 **SukiSU（第一个 zip）** 修改出的 GamesSU 源码。应用包名改为
`mark.shu.galgame`（Java 源码包名仍为 `com.sukisu.nova`），显示名称为 `GamesSU`。

## 1. 界面与入口

- 应用名称：`GamesSU`（`app/build.gradle.kts` 的 `defaultManagerName` + `resValue("string", "app_name")`）
- 启动图标：`app/src/main/res/drawable/ic_gamessu.jpg`（图 2）
- 管理 WebUI 背景：`app/src/main/assets/webui/bg.jpg`（图 3）
- 设置页新增 Root 工具卡片，全部入口都打开独立 WebUI 页面：
  - 内置文件管理器 → `assets/webui/file_manager.html`
  - 一键执行 sh → `assets/webui/sh_exec.html`
  - 保护中心 → `assets/webui/guard.html`
  - 终端 → `assets/webui/terminal.html`
  - 伪装 / 注入 → 开关隐藏桌面图标；打开管理 WebUI → `assets/webui/disguise.html`（密码保护，默认 `917813`）
  - 隐藏应用 → `assets/webui/hide_apps.html`
- 恢复入口：拨号 `*#*#78#*#*`（`ui/SecretCodeReceiver.kt`）。
- 全局液态玻璃：主题设置页新增开关（`SettingsViewModel.setLiquidGlass`），同时作用于
  Material / Miuix 两种主题的卡片、底栏与面板。

## 2. 文件管理器与一键 sh 重构

两块已从旧的简单 WebUI 重构为新的 App 内管理器：

- 文件管理器按 MT 管理器的双窗口 / 面包屑 / 长按菜单风格实现（采用 `-MT-UI1` 的布局思路）：
  - 列表图标区分文件/文件夹/图片/视频/音频/压缩包/APK/代码/PDF/ELF
  - 双窗口、窗口交换、跨窗口复制/剪切/粘贴、面包屑、路径跳转
  - 复制、剪切、粘贴、删除、重命名、新建文件/文件夹、属性、chmod
  - ZIP 压缩/解压（根目录文件通过 root 暂存，支持 /data 等不可读目录）
  - 异步递归搜索（不会卡住 WebView）、名称/大小/时间/类型排序、隐藏文件开关、后缀名开关
  - 长按底部菜单、多选模式、分享、系统应用打开（找不到提示“无法打开”）
  - 拖拽模式：文件/文件夹拖到文件夹移动；拖到文件上自动合并生成文件夹
  - 文本编辑器：行号区、等宽编辑、shell 基础高亮；ELF / 二进制 / 超 300KB 文件自动跳过
    sh 语法匹配，直接给出执行入口（对应 `shell.mtsx` 的 ELF 快速通道规则）
- 一键执行 sh：
  - 保存多条命令或脚本绝对路径，持久化到本机 WebView localStorage
  - 单项运行 / 全部顺序运行 / 导入导出
  - 执行前只检测 ELF 魔数，不做 sh 语法解析；ELF 直接运行，shell 脚本交给 bash/sh
  - 支持交互输入、Root/普通执行、输出复制
- 修复的旧问题：新建文件夹/文件后跳到上级目录、加号与底部栏同时出现、拖拽文件夹消失、
  后缀名开关无效、Snackbar 与底部工具栏重叠、文件夹拖拽报错、搜索卡死、ELF 脚本按 sh
  解析导致很慢/执行失败。

## 3. 保护中心与防格机

- App 命令层：`ui/util/FormatGuard.kt`
  - 归一化引号、反斜杠、`${IFS}` 等混淆后匹配
  - 拦截 `rm -rf /`、关键分区删除、`dd of=/dev/block`、`mkfs*`、`wipefs`、`sgdisk`、
    `flash`、`blkdiscard`、`flash_erase`、`fastboot flash`、写 `/dev/block` 等
  - 禁止关闭防格机（`setGuard("anti", false)` 直接返回 false）
  - “检测豁免”只作用于文件检测，不会关闭命令拦截或内核保护
- `/system/bin` 模块层：`ui/util/GuardModule.kt`
  - 生成 `youxiyc_guard` 模块，包装 `rm/dd/mkfs*/wipefs/sgdisk/flash*/parted/fdisk/...`
  - `service.sh` 开机重新 chmod 并记录保护状态
- 内核层：`kernel/feature/block_guard.c` + `kernel/feature/block_guard.h`
  - LSM `inode_permission` / `file_open` 拦截非白名单进程写块设备与关键路径
    （`/dev/block`、`/system`、`/vendor`、`/product`、`/system_ext`、`/odm`、`/dev/mem`、
    `/proc/sysrq-trigger` 等）
  - 仅豁免 init / vold / update_engine / system_server / ueventd / recovery 等系统域
  - 一旦启用，运行期 `SET_FEATURE 0` 返回 `-EPERM`，格机样本无法用 ioctl 关闭
- 内核/ksud 接线：
  - `uapi/feature.h` 新增 `KSU_FEATURE_BLOCK_GUARD = 10004`
  - `kernel/Kbuild` 增加 `feature/block_guard.o`
  - `kernel/core/init.c` 初始化与退出
  - `userspace/ksud/src/feature_id.rs` 增加 `BlockGuard` 映射
  - `manager/app/src/main/cpp/jni.cc` / `ksu.cc` / `ksu.h` 增加 JNI 入口
  - Kotlin 侧 `ui/util/BlockGuard.kt` 同时支持 JNI 与 `ksud feature` 回退
- 文件检测：ELF 伪装 `.sh`、>500K 的 `.sh`、`tail + gzip -cd` 自解压、毁机指令特征；
  支持单文件和整个目录异步扫描。

## 4. 隐藏应用 / 伪装注入

- `data/system/HideAppModule.kt`：写入 `youxiyc` 模块配置（不直接 stop 应用）。
- `data/disguise/DisguiseManager.kt`：隐藏所有 launcher alias、记录目标应用并推桌面快捷方式、
  管理 WebUI 密码（默认 `917813`）。
- `ui/util/BuiltinAppIcons.kt`：隐藏/恢复 launcher alias，恢复时按当前选择的图标恢复。

## 5. 构建

GitHub / 桌面环境：

```bash
./gradlew :app:assembleRelease
```

需要：JDK 21、Android SDK Platform 37.0、Build-Tools 37.0.0、NDK 29.0.14206865
（与原始 SukiSU manifest 一致）。首次构建会下载 KPM 工具。

本机（Android/aarch64）验证时使用了 Termux 工具链、预编译 `libksud.so`/`libkptools.so`
和重新编译的 `libkernelsu.so`（含 block_guard JNI），已完成：
- `:app:assembleDebug` 成功（36 MB，`GamesSU_dev_30996-debug.apk`）
- Kotlin / Java / protobuf / aidl / resource / dex / package 全部通过
- 所有新增 HTML 内嵌 JS 通过 `node --check`

> 内核层 `block_guard` 需要重新编译内核与 ksud 后刷入才会生效；仅安装管理器 APK 时，
> 用户态防格机、文件检测、文件管理、一键 sh、终端等功能正常，内核保护会显示“未启用”。

## 6. 主要新增/改动文件

```
manager/app/src/main/java/com/sukisu/nova/
  ui/webui/manager/ManagerWebUIActivity.kt
  ui/webui/manager/ManagerWebUIInterface.kt
  ui/webui/manager/TerminalSession.kt
  ui/screen/filemanager/FileManagerUtils.kt
  ui/util/FormatGuard.kt
  ui/util/GuardModule.kt
  ui/util/GuardBootReceiver.kt
  ui/util/BlockGuard.kt
  ui/SecretCodeReceiver.kt
  data/disguise/DisguiseManager.kt
  data/system/HideAppModule.kt
  ui/screen/settings/SettingsScreen.kt / SettingsMiuix.kt / SettingsMaterial.kt
  ui/screen/colorpalette/ColorPaletteScreen*.kt
  ui/viewmodel/SettingsViewModel.kt
  ui/theme/Theme.kt / MaterialTheme.kt / MiuixTheme.kt
  ui/MainActivity.kt
manager/app/src/main/assets/webui/*
manager/app/src/main/assets/webui/bg.jpg
manager/app/src/main/res/drawable/ic_gamessu.jpg
manager/app/src/main/res/values/gamessu.xml
manager/app/src/main/res/values-zh-rCN/gamessu.xml

kernel/feature/block_guard.c
kernel/feature/block_guard.h
kernel/core/init.c
kernel/Kbuild
uapi/feature.h
userspace/ksud/src/feature_id.rs
manager/app/src/main/cpp/jni.cc
manager/app/src/main/cpp/ksu.cc
manager/app/src/main/cpp/ksu.h
```

## 7. 后续调整（2026-12-15）

- 包名改为 `mark.shu.galgame`：
  - `manager/app/build.gradle.kts` 的 `defaultManagerPackageName`
  - `kernel/Kbuild` 的 `KSU_PACKAGE_NAME` 默认值（`mark.shu.galgame` / PR 为 `mark.shu.galgame.pr`）
  - `userspace/ksud/build.rs` 的 `KSU_PACKAGE_NAME` 默认值
- 开屏动画去除：
  - 移除 `androidx.core.splashscreen` 的 `installSplashScreen()` 与 `Theme.KernelSU.Starting` 的 SplashScreen 属性
  - `ui/component/splash/SplashScreen.kt` 改为静态页面（无缩放/淡入/淡出/退出动画）
  - 静态开屏图标改为应用图标 `R.drawable.ic_gamessu`
- 全部语言的 `strings.xml` 中独立的 `SukiSU` 改为 `SukiSU Nova`；
  首页「支持开发」「了解」两张卡片改为「上游 SukiSU Nova」的表述。
- 主题商店保持启用：设置页仍保留「主题商店」入口，`Route.ThemeStore` /
  `ThemeStoreScreen` 与主题源配置完整保留。

## 8. GitHub 编译方式

- `manager.yml` 是原版 SukiSU 的自托管 Android runner 流程（`runs-on: android`），
  依赖 `/ci/tools` 与预构建的 ksud artifacts；GitHub 默认托管 runner 跑不了它。
- 已新增 `.github/workflows/manager-github.yml`：使用 `ubuntu-latest`，
  自动安装 JDK 21、Android SDK 37.0 / Build-Tools 37.0.0 / NDK 29、CMake，
  先编译 ksud（arm64-v8a / armeabi-v7a / x86_64），再执行
  `./gradlew :app:assembleDebug`，最后上传
  `GamesSU-manager-debug` artifact。
- 使用方法：把源码推到 GitHub 后，打开
  Actions → **Build GamesSU Manager APK (GitHub hosted)** → Run workflow。
