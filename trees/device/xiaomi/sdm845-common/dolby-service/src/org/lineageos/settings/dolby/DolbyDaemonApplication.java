/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.app.Application;

/**
 * Persistent zero-UI application entry point for XiaomiDolbyService.
 * Started automatically by AMS after user unlock when Dolby is enabled, and
 * excluded from startPersistentApps() when hidden by XiaomiParts.
 */
public class DolbyDaemonApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        DolbyController.getInstance(this).initialize();
    }
}
