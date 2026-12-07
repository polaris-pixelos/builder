/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.android.internal.lineage.health.HealthInterface;

import org.lineageos.settings.R;

public class BypassChargingTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!ChargingControlUtils.isHalAvailable() || !ChargingControlUtils.supportsBypass()) {
            updateTile();
            return;
        }

        if (isBypassActive()) {
            ChargingControlUtils.setChargingEnabledHal(true);
        } else {
            disableNativeChargingControl();
            ChargingControlUtils.setChargingEnabledHal(false);
        }
        updateTile();
    }

    private boolean isNativeChargingControlEnabled() {
        try {
            HealthInterface hi = HealthInterface.getInstance(this);
            return hi != null && hi.getEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private void disableNativeChargingControl() {
        try {
            HealthInterface hi = HealthInterface.getInstance(this);
            if (hi != null && hi.getEnabled()) {
                hi.setEnabled(false);
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean isBypassActive() {
        return !isNativeChargingControlEnabled()
                && Boolean.FALSE.equals(ChargingControlUtils.isChargingEnabledHal());
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }

        tile.setLabel(getString(R.string.bypass_charging_tile_label));
        if (!ChargingControlUtils.isHalAvailable() || !ChargingControlUtils.supportsBypass()) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.setSubtitle(getString(R.string.charging_control_status_unavailable));
        } else if (isBypassActive()) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(R.string.bypass_charging_tile_on));
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle(getString(R.string.bypass_charging_tile_off));
        }
        tile.updateTile();
    }
}
