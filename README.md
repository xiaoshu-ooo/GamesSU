<img align="right" src="docs/SukiSU-mini.svg" width="220px" alt="GamesSU logo">

# GamesSU

GamesSU 是基于 [SukiSU Nova](https://github.com/ShirkNeko/SukiSU) 的 Android 内核 Root 管理方案，面向游戏与高级文件管理场景重构。

## 特性

- 基于 SukiSU Nova / KernelSU 的 root 管理
- Miuix / Material 3 双界面
- 全局液态玻璃主题开关
- GamesSU 原生双列表文件管理器（内置管理器，支持 root 文件操作）
- 独立功能 WebUI：文件、一键执行 sh、保护中心、终端、伪装/注入、隐藏应用
- 防格机完整模块：App 拦截 + PATH HOOK + 内核 `block_guard`
- 防格机模块包含独立 `webroot` WebUI 和功能开关
- 单模块自定义背景
- 版本：3.1.0 (352767)
- 包名：mark.shu.galgame

## 构建

GitHub Actions 使用 `.github/workflows/ci.yml` 在 GitHub 托管 runner 上构建：

- 编译 `libksud.so`
- Gradle 构建 `GamesSU-manager` APK
- 上传 artifact：`GamesSU-manager`

## 防格机

GamesSU 内置防格机实现：App 命令拦截、PATH HOOK 模块资产和可选内核 `block_guard`。

- 模块资产随 APK 内置，由 GamesSU 安装到 `/data/adb/modules/youxiyc_guard`
- 模块 WebUI 位于内置资产 `guard_module/webroot/index.html`
- 配置保存在模块目录 `guard.conf`

## 上游

- SukiSU Nova: https://github.com/ShirkNeko/SukiSU
- KernelSU: https://github.com/tiann/KernelSU

## 许可证

- kernel 目录：GPL-2.0-only
- 其他部分：GPL-3.0-or-later
