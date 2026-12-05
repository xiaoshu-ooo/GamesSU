#ifndef __KSU_H_BLOCK_GUARD
#define __KSU_H_BLOCK_GUARD

#include <linux/types.h>
#include <linux/init.h>

/* 块设备写保护：非白名单进程写 dev/block 下的分区一律 -EPERM */
int __init ksu_block_guard_init(void);
int ksu_block_guard_exit(void);
void ksu_block_guard_set_enabled(bool enabled);
bool ksu_block_guard_enabled_get(void);

#endif
