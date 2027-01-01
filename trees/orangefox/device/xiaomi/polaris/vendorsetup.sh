#
#	This file is part of the OrangeFox Recovery Project
# 	Copyright (C) 2018-2026 The OrangeFox Recovery Project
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
FDEVICE="polaris"

fetch_sdm845_common_repo() {
	local URL="https://gitlab.com/OrangeFox/device/sdm845-common.git"
	local common="device/xiaomi/sdm845-common"
	local branch="${FOX_MANIFEST_BRANCH:-fox_16.0}"

	if [ ! -d "$common" ]; then
		echo "Cloning $URL ($branch) ... to $common"
		git clone "$URL" -b "$branch" "$common"
	else
		echo "Device common repository: \"$common\" found ..."
	fi
}

fox_get_target_device() {
	if echo "${BASH_SOURCE[0]:-}" | grep -q "/$FDEVICE/"; then
		FOX_BUILD_DEVICE="$FDEVICE"
	elif set | grep BASH_ARGV | grep -qw "$FDEVICE"; then
		FOX_BUILD_DEVICE="$FDEVICE"
	elif echo "${0:-}" | grep -q "$FDEVICE"; then
		FOX_BUILD_DEVICE="$FDEVICE"
	fi
}

if [ -z "${1:-}" ] && [ -z "${FOX_BUILD_DEVICE:-}" ]; then
	fox_get_target_device
fi

if [ "${1:-}" = "$FDEVICE" ] || [ "${FOX_BUILD_DEVICE:-}" = "$FDEVICE" ]; then
	export FOX_KERNEL="${FOX_KERNEL:-4.19}"
	fetch_sdm845_common_repo

	# pull in the common vendorsetupcommon.sh
	source device/xiaomi/sdm845-common/vendorsetupcommon.sh

	# fox_16.0 orangefox.mk treats FOX_USE_NANO_EDITOR=1 as fatal (nano is built from source by default)
	unset FOX_USE_NANO_EDITOR

	# Guard upstream hardcoded ~/Magisk/Magisk-v30.7.zip if absent on runner
	if [ -n "${FOX_USE_SPECIFIC_MAGISK_ZIP:-}" ] && [ ! -f "${FOX_USE_SPECIFIC_MAGISK_ZIP}" ]; then
		echo "I: Unsetting missing FOX_USE_SPECIFIC_MAGISK_ZIP=${FOX_USE_SPECIFIC_MAGISK_ZIP}"
		unset FOX_USE_SPECIFIC_MAGISK_ZIP
	fi

	# polaris 4.19.325 kernel enables CONFIG_RD_LZMA=y / CONFIG_DECOMPRESS_LZMA=y
	export OF_USE_LZMA_COMPRESSION=1
	export FOX_MAINTAINER="${FOX_MAINTAINER:-polaris-pixelos}"
	export FOX_BUILD_TYPE="${FOX_BUILD_TYPE:-Unofficial}"
else
	if [ -z "${FOX_BUILD_DEVICE:-}" ] && [ -z "${BASH_SOURCE[0]:-}" ]; then
		echo "I: This script requires bash. Not processing the $FDEVICE $(basename "$0")"
	fi
fi
