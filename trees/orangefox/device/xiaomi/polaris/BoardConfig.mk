#
# Copyright (C) 2022-2026 The OrangeFox Recovery Project
#
#	OrangeFox is free software: you can redistribute it and/or modify
#	it under the terms of the GNU General Public License as published by
#	the Free Software Foundation, either version 3 of the License, or
#	any later version.
#
#	OrangeFox is distributed in the hope that it will be useful,
#	but WITHOUT ANY WARRANTY; without even the implied warranty of
#	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
#	GNU General Public License for more details.
#
# 	This software is released under GPL version 3 or any later version.
#	See <http://www.gnu.org/licenses/>.
#
# 	Please maintain this if you use this script or any part of it
#

# Use polaris-specific fstab/twrp.flags instead of sdm845-common defaults
FOX_OVERRIDE_DEFAULT_FSTAB := true

# Inherit from common sdm845 BoardConfig
include device/xiaomi/sdm845-common/BoardConfigCommon.mk

# Match polaris PixelOS 17 dynamic partition group name
BOARD_SUPER_PARTITION_GROUPS := qti_dynamic_partitions
BOARD_QTI_DYNAMIC_PARTITIONS_PARTITION_LIST := odm product system system_ext vendor
BOARD_QTI_DYNAMIC_PARTITIONS_SIZE := 5163188224

# Use polaris-specific 4.19 fstab (supports both erofs and ext4 logical partitions, no /metadata)
# Kept under recovery/polaris_fstab/ to avoid duplicate PRODUCT_COPY_FILES rules with sdm845-common.
TARGET_RECOVERY_FSTAB := $(DEVICE_PATH)/recovery/polaris_fstab/recovery-dynamic.fstab
PRODUCT_COPY_FILES += $(DEVICE_PATH)/recovery/polaris_fstab/twrp-dynamic.flags:$(TARGET_COPY_OUT_RECOVERY)/root/system/etc/twrp.flags
