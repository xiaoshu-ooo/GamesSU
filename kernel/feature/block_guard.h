#ifndef __KSU_H_BLOCK_GUARD
#define __KSU_H_BLOCK_GUARD

#include <linux/types.h>
#include <linux/init.h>

/*
 * 防格机内核层：非白名单进程写块设备或关键系统路径一律 -EPERM。
 * 一旦启用，运行期不允许关闭（ioctl SET_FEATURE 0 返回 -EPERM）。
 */
int __init ksu_block_guard_init(void);
int ksu_block_guard_exit(void);
void ksu_block_guard_set_enabled(bool enabled);
bool ksu_block_guard_enabled_get(void);

#endif
