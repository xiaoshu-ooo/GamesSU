#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#include <linux/sched.h>
#include <linux/stat.h>
#include <linux/string.h>
#include <linux/types.h>
#include <linux/compiler.h>
#include <linux/init.h>
#include <linux/limits.h>
#include <linux/err.h>
#include <linux/cred.h>
#include <linux/slab.h>
#include <linux/path.h>
#include <linux/security.h>

#include "feature/block_guard.h"
#include "hook/lsm_hook.h"
#include "policy/feature.h"
#include "objsec.h"
#include "klog.h" // IWYU pragma: keep

/*
 * 拦截最终落点：
 *  - inode_permission：任何对块设备的写（MAY_WRITE）都经过这里，ELF 直写也拦得住。
 *  - file_open：写打开 /system、/vendor、/dev/block 等关键路径。
 *
 * 豁免只给系统关键守护进程（按 SELinux 域判定，进程名可伪造，域不可），
 * 运行期任何进程（包括 root shell）都不能通过 ioctl 关闭本保护。
 */

static bool ksu_block_guard_enabled;

static int my_inode_permission(struct inode *inode, int mask);
struct ksu_lsm_hook block_guard_hook =
    KSU_LSM_HOOK_INIT(inode_permission, "selinux_inode_permission", my_inode_permission, 0);

static u32 trusted_sids[8];
static int trusted_count;

static const char *const trusted_ctx[] = {
    "u:r:init:s0",
    "u:r:vold:s0",
    "u:r:update_engine:s0",
    "u:r:recovery:s0",
    "u:r:system_server:s0",
    "u:r:ueventd:s0",
};

static void block_guard_resolve_sids(void)
{
    int i;
    trusted_count = 0;
    for (i = 0; i < ARRAY_SIZE(trusted_ctx) && trusted_count < ARRAY_SIZE(trusted_sids); i++) {
        u32 sid = 0;
        if (security_secctx_to_secid(trusted_ctx[i], strlen(trusted_ctx[i]), &sid) == 0 && sid)
            trusted_sids[trusted_count++] = sid;
    }
    pr_info("block_guard: resolved %d trusted sids\n", trusted_count);
}

static const char *const block_guard_whitelist[] = {
    "init",
    "ueventd",
    "vold",
    "update_engine",
    "system_server",
    "recovery",
};

static bool block_guard_should_deny(void)
{
    u32 sid = current_sid();
    const char *comm = current->comm;
    int i;

    /* Exemption: system daemons that legitimately update partitions / system images. */
    for (i = 0; i < trusted_count; i++) {
        if (sid == trusted_sids[i])
            return false;
    }
    if (trusted_count == 0) {
        for (i = 0; i < ARRAY_SIZE(block_guard_whitelist); i++) {
            if (!strncmp(comm, block_guard_whitelist[i], strlen(block_guard_whitelist[i])))
                return false;
        }
    }
    return true;
}

static int __nocfi my_inode_permission(struct inode *inode, int mask)
{
    if (unlikely(ksu_block_guard_enabled) && inode && (mask & MAY_WRITE) && S_ISBLK(inode->i_mode)) {
        if (block_guard_should_deny()) {
            pr_warn("block_guard: blocked write to block dev by %s (uid=%d)\n",
                    current->comm, current_uid().val);
            return -EPERM;
        }
    }

    if (block_guard_hook.original)
        return ((int (*)(struct inode *, int))block_guard_hook.original)(inode, mask);
    return 0;
}

/* ---- 路径级：写打开 / 删除 / 重命名关键路径 ---- */

static const char *const block_guard_path_blacklist[] = {
    "/dev/block",
    "/system",
    "/vendor",
    "/product",
    "/system_ext",
    "/odm",
    "/dev/zero",
    "/dev/mem",
    "/dev/kmem",
    "/dev/port",
    "/proc/sysrq-trigger",
    "/sys/firmware",
    "/sys/kernel/debug",
};

static bool block_guard_path_is_critical(const char *str)
{
    int i;
    if (!str || IS_ERR(str))
        return false;
    for (i = 0; i < ARRAY_SIZE(block_guard_path_blacklist); i++) {
        const char *p = block_guard_path_blacklist[i];
        size_t len = strlen(p);
        if (!strncmp(str, p, len) && (str[len] == '\0' || str[len] == '/'))
            return true;
    }
    return false;
}

static bool block_guard_is_critical(struct file *file)
{
    struct inode *inode = file_inode(file);
    struct path p;
    char *buf;
    char *str;
    bool critical;

    if (S_ISBLK(inode->i_mode))
        return true;

    buf = kmalloc(PATH_MAX, GFP_KERNEL);
    if (!buf)
        return false;
    p = file->f_path;
    str = d_path(&p, buf, PATH_MAX);
    critical = block_guard_path_is_critical(str);
    kfree(buf);
    return critical;
}

static int my_file_open(struct file *file);
struct ksu_lsm_hook block_guard_open_hook =
    KSU_LSM_HOOK_INIT(file_open, "selinux_file_open", my_file_open, 0);

static int __nocfi my_file_open(struct file *file)
{
    if (unlikely(ksu_block_guard_enabled) && file &&
        (file->f_flags & (O_WRONLY | O_RDWR | O_CREAT | O_TRUNC)) &&
        block_guard_should_deny() && block_guard_is_critical(file)) {
        pr_warn("block_guard: blocked open-for-write by %s (uid=%d)\n",
                current->comm, current_uid().val);
        return -EPERM;
    }
    if (block_guard_open_hook.original)
        return ((int (*)(struct file *))block_guard_open_hook.original)(file);
    return 0;
}

static int block_guard_feature_get(u64 *value)
{
    *value = ksu_block_guard_enabled ? 1 : 0;
    return 0;
}

static int block_guard_feature_set(u64 value)
{
    /* 防绕过：一旦开启，运行期任何 ioctl 都不能关闭（包括格机样本的 SET_FEATURE=0）。 */
    if (!value) {
        pr_warn("block_guard: refuse runtime disable\n");
        return -EPERM;
    }
    ksu_block_guard_set_enabled(true);
    pr_info("block_guard: enabled\n");
    return 0;
}

static const struct ksu_feature_handler block_guard_handler = {
    .feature_id = KSU_FEATURE_BLOCK_GUARD,
    .name = "block_guard",
    .get_handler = block_guard_feature_get,
    .set_handler = block_guard_feature_set,
};

int __init ksu_block_guard_init(void)
{
    int ret, ret2;

    block_guard_resolve_sids();
    ksu_register_feature_handler(&block_guard_handler);

    ret = ksu_lsm_hook(&block_guard_hook);
    if (ret)
        pr_err("block_guard: hook inode_permission err %d\n", ret);
    ret2 = ksu_lsm_hook(&block_guard_open_hook);
    if (ret2)
        pr_err("block_guard: hook file_open err %d\n", ret2);

    pr_info("block_guard: hooks permission=%d open=%d\n", ret, ret2);
    return ret ?: ret2;
}

int ksu_block_guard_exit(void)
{
    ksu_block_guard_enabled = false;
    ksu_unregister_feature_handler(KSU_FEATURE_BLOCK_GUARD);
    ksu_lsm_unhook(&block_guard_open_hook);
    ksu_lsm_unhook(&block_guard_hook);
    return 0;
}

void ksu_block_guard_set_enabled(bool enabled)
{
    ksu_block_guard_enabled = enabled;
    pr_info("block_guard: enabled=%d\n", enabled);
}

bool ksu_block_guard_enabled_get(void)
{
    return ksu_block_guard_enabled;
}
