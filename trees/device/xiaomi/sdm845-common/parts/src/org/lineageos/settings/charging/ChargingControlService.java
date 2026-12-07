/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.IBinder;

public class ChargingControlService extends Service {

    private int mLastLevel = -1;
    private boolean mPlugged;
    private boolean mLimitPaused;

    private final BroadcastReceiver mBatteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                readBatteryIntent(intent);
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                mPlugged = true;
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                mPlugged = false;
                mLimitPaused = false;
            }
            updateChargingState();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        Intent sticky = registerReceiver(mBatteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        if (sticky != null) {
            readBatteryIntent(sticky);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!ChargingControlUtils.isEnabled(this)) {
            updateChargingState();
            return START_NOT_STICKY;
        }
        if (mLastLevel < 0) {
            Intent sticky = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    Context.RECEIVER_NOT_EXPORTED);
            if (sticky != null) {
                readBatteryIntent(sticky);
            }
        }
        updateChargingState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(mBatteryReceiver);
        // Fail-safe: never leave charging disabled if service tears down.
        if (ChargingControlUtils.isHalAvailable()) {
            ChargingControlUtils.setChargingEnabledHal(true);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void readBatteryIntent(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level >= 0 && scale > 0) {
            mLastLevel = (level * 100) / scale;
        }
        mPlugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private void updateChargingState() {
        if (!ChargingControlUtils.isEnabled(this)) {
            mLimitPaused = false;
            if (ChargingControlUtils.isHalAvailable()) {
                ChargingControlUtils.setChargingEnabledHal(true);
            }
            stopSelf();
            return;
        }

        if (!ChargingControlUtils.isHalAvailable()) {
            return;
        }

        if (ChargingControlUtils.isBypassEnabled(this)) {
            ChargingControlUtils.setChargingEnabledHal(false);
            return;
        }

        if (!mPlugged) {
            mLimitPaused = false;
            ChargingControlUtils.setChargingEnabledHal(true);
            return;
        }

        if (mLastLevel < 0) {
            return;
        }

        int limit = ChargingControlUtils.getLimit(this);
        int resumeLevel = ChargingControlUtils.getResumeLevel(limit);

        if (mLastLevel >= limit) {
            mLimitPaused = true;
            ChargingControlUtils.setChargingEnabledHal(false);
        } else if (mLimitPaused && mLastLevel > resumeLevel) {
            ChargingControlUtils.setChargingEnabledHal(false);
        } else {
            mLimitPaused = false;
            ChargingControlUtils.setChargingEnabledHal(true);
        }
    }
}
