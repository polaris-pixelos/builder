/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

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

        boolean currentlyActive = ChargingControlUtils.isEnabled(this)
                && ChargingControlUtils.isBypassEnabled(this);

        if (currentlyActive) {
            ChargingControlUtils.setBypassEnabled(this, false);
        } else {
            ChargingControlUtils.setEnabled(this, true);
            ChargingControlUtils.setBypassEnabled(this, true);
        }

        ChargingControlUtils.notifyService(this);
        updateTile();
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
        } else if (ChargingControlUtils.isEnabled(this)
                && ChargingControlUtils.isBypassEnabled(this)) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(R.string.bypass_charging_tile_on));
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setSubtitle(getString(R.string.bypass_charging_tile_off));
        }
        tile.updateTile();
    }
}
