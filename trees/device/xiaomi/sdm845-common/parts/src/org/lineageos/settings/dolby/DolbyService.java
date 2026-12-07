/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Log;

import androidx.preference.PreferenceManager;

/** On-demand service keeping Dolby playback/device profile restore active only while enabled. */
public class DolbyService extends Service {

    private static final String TAG = "DolbyService";

    public static void syncState(Context context) {
        boolean enabled = PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(DolbyConstants.PREF_ENABLE, true);
        Intent intent = new Intent(context, DolbyService.class);
        if (enabled) {
            context.startServiceAsUser(intent, UserHandle.CURRENT);
        } else {
            context.stopServiceAsUser(intent, UserHandle.CURRENT);
            DolbyController.getInstance(context).release();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            DolbyController.getInstance(this).applySavedSettings();
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to apply Dolby settings", e);
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        DolbyController.getInstance(this).release();
        super.onDestroy();
    }
}
