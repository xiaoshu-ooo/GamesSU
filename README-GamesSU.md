# GamesSU 管理器 · 功能说明

> 包名 `mark.shu` · 基于 KernelSU 衍生（MILKSU 改名）· Miuix + 液态玻璃 UI

---

## 目录

- [一、界面](#一界面)
- [二、设置页入口](#二设置页入口)
- [三、文件管理器](#三文件管理器)
- [四、模块 / Root / 隐藏应用](#四模块--root--隐藏应用)
- [五、保护（三层）](#五保护三层)
- [六、文件检测](#六文件检测)
- [七、恢复码与密码](#七恢复码与密码)
- [八、生效条件](#八生效条件)
- [九、目录结构](#九目录结构)

---

## 一、界面

| 功能 | 说明 |
|---|---|
| 全局液态玻璃 | 卡片/底栏用 `drawBackdrop` 采样真实壁纸再模糊，玻璃下透出的是当前壁纸 |
| 壁纸系统 | 默认壁纸、工作壁纸、模块壁纸三套独立 |
| 自定义壁纸 | 设置 → 自定义壁纸 / 工作壁纸 / 模块壁纸，可单独替换 |
| 界面风格 | Miuix（默认）/ Material 两套 |
| 深色模式 | 跟随系统 / 强制深色 / 强制浅色 |

壁纸默认值：

| 类型 | 内容 |
|---|---|
| 默认壁纸 | 海滩（全景） |
| 工作壁纸 | dreamy（图1），用于状态卡背景 |
| 模块壁纸 | 白发女孩（图7），用于已安装模块卡片 |

---

## 二、设置页入口

设置页里的每个入口都打开**各自独立**的 WebUI 页面（外观同一套，功能不同）：

| 设置项 | 打开页面 | 功能 |
|---|---|---|
| 内置文件管理器 | `file_manager.html` | 文件管理 |
| 伪装 / 注入 | `disguise.html` | 文件 + 模块 + 隐藏 + root |
| 隐藏应用 | `hide_apps.html` | 只管理隐藏应用 |
| 一键执行 sh | `sh_exec.html` | 多条命令保存 + 执行 + 查看输出 |
| 保护中心 | `guard.html` | 防格机 + 临时Root保护 + 文件检测 |

> 所有 WebUI 都通过 `ManagerWebUIActivity` 加载，按 Intent extra `page` 决定加载哪个 HTML。

---

## 三、文件管理器

MT 管理器风格，功能：

- 列目录、进/出文件夹、路径栏跳转
- 查看 / 编辑 / 保存文件
- 执行 sh 脚本（支持输入 `1/2/3` 等交互）
- 重命名、删除、复制路径
- 新建文件夹 / 新建文件
- 快捷跳转：`/sdcard`、`/data/adb/modules`、`/`
- 无 root 时优先用 `java.io.File` 列可读目录（`/sdcard` 等），失败才回退 root shell

---

## 四、模块 / Root / 隐藏应用

### 模块
- 读取 `/data/adb/modules` 列出模块
- 显示启用/停用状态，一键切换

### Root 权限
- 列出所有应用及其 root 授权状态
- 授权 / 撤销（走 `Natives.getAppProfile` / `setAppProfile`，`allowSu` 字段）

### 隐藏应用
- 通过内置 `youxiyc` 模块隐藏应用
- 勾选应用 → 保存 → 写入隐藏列表
- 支持「关闭隐藏 / 开启有隐藏的应用」

---

## 五、保护（三层）

### 第一层：App 内命令拦截（`FormatGuard`）
- 所有 WebUI 的 `ksu.exec`（1 参与 3 参）在执行前检查
- 拦截：`rm -rf /`、`rm -rf /data|/system|/vendor…`、`dd of=/dev/block…`、`dd of=/dev/sdX|mmcblk|nvme`、`mkfs*`、`mke2fs`、`wipefs`、`sgdisk`、`flash /dev/block`、`> /dev/block`、`write /dev/block`
- 放行：`rm -rf /sdcard/子路径`（正常删文件）、`ls`/`cat`/`cp` 等
- **不需要 root 即生效**

### 第二层：`/system/bin` HOOK（`GuardModule`）
- 写一个 ksu 模块 `youxiyc_guard`，把 `rm`/`dd`/`mkfs.*`/`wipefs`/`sgdisk`/`flash` 包装成拦截脚本挂到 `/system/bin`
- 拦下**别的 App**（scene、爱玩机、终端）走 PATH 的命令
- 需 **root + 重启** 生效

### 第三层：内核 LSM hook（`block_guard`）
- `inode_permission`：拦非白名单进程对块设备（`S_ISBLK`）的写
- `file_open`：拦写打开 `/dev/block`、`/system`、`/vendor`、`/product`、`/system_ext`、`/odm`、`/dev/zero`
- 白名单：`init`、`ueventd`、`vold`、`update_engine`、`system_server`、`recovery`
- **能拦 ELF 直写分区**（格机样本那种 6.8MB ELF 也拦得住）
- 需 **内核编译 + feature 开关**（`KSU_FEATURE_BLOCK_GUARD = 10004`）

开关链路：

```
保护中心 → 临时Root保护开关
  → ksu_manager.setGuard("root", v)
  → GuardModule.apply(v) + Natives.setBlockGuardEnabled(v)
  → ioctl SET_FEATURE(KSU_FEATURE_BLOCK_GUARD)
  → 内核 ksu_block_guard_set_enabled(v)
```

---

## 六、文件检测

保护中心 → 🔍 文件检测，两种方式：

### ① 完整检测 `/sdcard/`
一次扫整个内置存储，找出：
- ELF 伪装成 `.sh`（魔数 `7f454c46`）
- `.sh` 但体积 > 500K（疑似打包/自解压）
- 自解压脚本（`tail … gzip -cd` 释放压缩载荷）
- 含毁机指令的脚本（`rm -rf /`、`of=/dev/block`、`mkfs`、`wipefs`、`sgdisk`）

### ② 单文件检测
输入文件路径 → 检测该文件是否：
- ELF 可执行
- 体积异常大
- 自解压
- 含毁机指令

### 已知原理
格机样本 `格机_v版本.sh` 是「自解压壳 + gzip 载荷（里面是一个 6.8MB ELF）」，正文里搜不到 `dd`/`rm`，但**体积 + 自解压 + `su -c sh`** 三个特征可以判定为高危。

---

## 七、恢复码与密码

| 项目 | 值 |
|---|---|
| 伪装/隐藏恢复码 | `*#*#78#*#*` |
| WebUI 默认密码 | `917813` |
| 修改密码 | WebUI 设置里可改 |

---

## 八、生效条件

| 功能 | 是否需要 root | 是否需要内核 |
|---|---|---|
| 界面 / 壁纸 / 液态玻璃 | 否 | 否 |
| 文件管理器（`/sdcard`） | 否 | 否 |
| 模块列表 / 启停 | 是（读 `/data/adb`） | 是 |
| Root 权限管理 | 是 | 是 |
| 一键执行 sh | 否（能跑普通命令） | 否 |
| 防格机（App 层） | 否 | 否 |
| 防格机（`/system/bin` HOOK） | 是 | 是 |
| 防格机（内核 `block_guard`） | 是 | 是（需重编内核） |
| 文件检测（`/sdcard`） | 否 | 否 |

---

## 九、目录结构

管理 WebUI（`manager/app/src/main/assets/webui/`）：

```
webui/
├── bg.jpg            # 图1 背景
├── manager.html      # 全功能（旧）
├── file_manager.html # 只文件
├── disguise.html     # 文件+模块+隐藏+root
├── hide_apps.html    # 只隐藏
├── sh_exec.html      # 一键执行 sh
└── guard.html        # 保护中心
```

保护相关 Kotlin：

```
ui/util/FormatGuard.kt  # App 层命令拦截
ui/util/GuardModule.kt  # /system/bin 模块 HOOK
ui/webui/manager/ManagerWebUIActivity.kt
ui/webui/manager/ManagerWebUIInterface.kt
```

内核：

```
kernel/feature/block_guard.c   # LSM inode_permission + file_open
kernel/feature/block_guard.h
uapi/feature.h                 # KSU_FEATURE_BLOCK_GUARD = 10004
```

---

## 附：安全边界

- `/system/bin` HOOK 只拦「走 PATH 的 rm/dd」，拦不住 `toybox dd`、busybox、编译好的 ELF 直写分区。
- 内核 `block_guard` 才是真正「谁执行都拦」的一层，但需要重编内核并打开 feature 开关。
- 文件检测只扫 `.sh`，普通文件内容不扫（C++/加密无解）。
