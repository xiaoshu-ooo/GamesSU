/* SPDX-License-Identifier: GPL-2.0 */
#include <linux/errno.h>
#include <linux/fs.h>
#include <linux/kernel.h>
#include <linux/sched.h>
#include <linux/string.h>
#include <linux/cred.h>
#include <linux/stat.h>
#include <linux/security.h>
#include <linux/blkdev.h>
#include <linux/init.h>
#include <linux/types.h>

#include "feature/block_guard.h"
#include "hook/lsm_hook.h"
#include "policy/feature.h"
#include "klog.h"

/* 防御性保护：只阻止对块设备的写/擦除访问，允许普通文件管理。 */
static bool ksu_block_guard_enabled;
static bool ksu_block_guard_ready;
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
        if (!security_secctx_to_secid(trusted_ctx[i], strlen(trusted_ctx[i]), &sid) && sid)
            trusted_sids[trusted_count++] = sid;
    }
    pr_info("block_guard: resolved %d trusted sids\n", trusted_count);
}

static bool block_guard_allowed(void)
{
    u32 sid = 0;
    int i;
    security_cred_getsecid(current_cred(), &sid);
    for (i = 0; i < trusted_count; i++) {
        if (sid == trusted_sids[i])
            return true;
    }
    return false;
}

static bool block_guard_should_deny(void)
{
    return ksu_block_guard_enabled && !block_guard_allowed();
}

static bool is_block_device(struct inode *inode)
{
    return inode && S_ISBLK(inode->i_mode);
}

static int guard_inode_permission(struct inode *inode, int mask);
static int guard_file_open(struct file *file);
static int guard_file_permission(struct file *file, int mask);
static int guard_file_ioctl(struct file *file, unsigned int cmd, unsigned long arg);

static struct ksu_lsm_hook guard_inode_hook =
    KSU_LSM_HOOK_INIT(inode_permission, "selinux_inode_permission", guard_inode_permission, 0);
static struct ksu_lsm_hook guard_open_hook =
    KSU_LSM_HOOK_INIT(file_open, "selinux_file_open", guard_file_open, 0);
static struct ksu_lsm_hook guard_perm_hook =
    KSU_LSM_HOOK_INIT(file_permission, "selinux_file_permission", guard_file_permission, 0);
static struct ksu_lsm_hook guard_ioctl_hook =
    KSU_LSM_HOOK_INIT(file_ioctl, "selinux_file_ioctl", guard_file_ioctl, 0);

static int __nocfi guard_inode_permission(struct inode *inode, int mask)
{
    if (unlikely(block_guard_should_deny()) && is_block_device(inode) && (mask & MAY_WRITE)) {
        pr_warn("block_guard: denied inode write on block device by %s uid=%d\n",
                current->comm, current_uid().val);
        return -EPERM;
    }
    if (guard_inode_hook.original)
        return ((int (*)(struct inode *, int))guard_inode_hook.original)(inode, mask);
    return 0;
}

static int __nocfi guard_file_open(struct file *file)
{
    if (unlikely(block_guard_should_deny()) && file && is_block_device(file_inode(file))) {
        if (file->f_flags & (O_WRONLY | O_RDWR | O_CREAT | O_TRUNC)) {
            pr_warn("block_guard: denied block device open by %s uid=%d\n",
                    current->comm, current_uid().val);
            return -EPERM;
        }
    }
    if (guard_open_hook.original)
        return ((int (*)(struct file *))guard_open_hook.original)(file);
    return 0;
}

static int __nocfi guard_file_permission(struct file *file, int mask)
{
    if (unlikely(block_guard_should_deny()) && file && is_block_device(file_inode(file)) && (mask & MAY_WRITE)) {
        pr_warn("block_guard: denied block device write by %s uid=%d\n",
                current->comm, current_uid().val);
        return -EPERM;
    }
    if (guard_perm_hook.original)
        return ((int (*)(struct file *, int))guard_perm_hook.original)(file, mask);
    return 0;
}

static int __nocfi guard_file_ioctl(struct file *file, unsigned int cmd, unsigned long arg)
{
    /* 对块设备的 ioctl 一律拒绝（BLKZEROOUT/BLKDISCARD/BLKRRPART 等），避免绕过 write 检查。 */
    if (unlikely(block_guard_should_deny()) && file && is_block_device(file_inode(file))) {
        pr_warn("block_guard: denied block device ioctl 0x%x by %s uid=%d\n",
                cmd, current->comm, current_uid().val);
        return -EPERM;
    }
    if (guard_ioctl_hook.original)
        return ((int (*)(struct file *, unsigned int, unsigned long))guard_ioctl_hook.original)(file, cmd, arg);
    return 0;
}

static int block_guard_feature_get(u64 *value)
{
    *value = ksu_block_guard_enabled ? 1 : 0;
    return 0;
}

static int block_guard_feature_set(u64 value)
{
    if (!value) {
        pr_warn("block_guard: runtime disable refused\n");
        return -EPERM;
    }
    if (!ksu_block_guard_ready) {
        pr_err("block_guard: hooks unavailable, refusing enable\n");
        return -ENOSYS;
    }
    ksu_block_guard_set_enabled(true);
    return 0;
}

static const struct ksu_feature_handler block_guard_handler = {
    .feature_id = KSU_FEATURE_BLOCK_GUARD,
    .name = "block_guard",
    .get_handler = block_guard_feature_get,
    .set_handler = block_guard_feature_set,
};

void __init ksu_block_guard_init(void)
{
    int ret1, ret2, ret3, ret4;
    block_guard_resolve_sids();
    ksu_register_feature_handler(&block_guard_handler);
    ret1 = ksu_lsm_hook(&guard_inode_hook);
    ret2 = ksu_lsm_hook(&guard_open_hook);
    ret3 = ksu_lsm_hook(&guard_perm_hook);
    ret4 = ksu_lsm_hook(&guard_ioctl_hook);
    ksu_block_guard_ready = (ret1 == 0 && ret2 == 0 && ret3 == 0);
    pr_info("block_guard: hooks inode=%d open=%d perm=%d ioctl=%d ready=%d\n",
            ret1, ret2, ret3, ret4, ksu_block_guard_ready);
}

void ksu_block_guard_exit(void)
{
    ksu_block_guard_enabled = false;
    ksu_unregister_feature_handler(KSU_FEATURE_BLOCK_GUARD);
    ksu_lsm_unhook(&guard_ioctl_hook);
    ksu_lsm_unhook(&guard_perm_hook);
    ksu_lsm_unhook(&guard_open_hook);
    ksu_lsm_unhook(&guard_inode_hook);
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
