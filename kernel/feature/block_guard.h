#ifndef __KSU_BLOCK_GUARD_H
#define __KSU_BLOCK_GUARD_H

#include <linux/types.h>
#include <linux/init.h>

void __init ksu_block_guard_init(void);
void ksu_block_guard_exit(void);
void ksu_block_guard_set_enabled(bool enabled);
bool ksu_block_guard_enabled_get(void);

#endif /* __KSU_BLOCK_GUARD_H */
