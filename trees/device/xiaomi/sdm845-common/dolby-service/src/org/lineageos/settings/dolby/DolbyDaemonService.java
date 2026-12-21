/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Exposes IDolbyService Binder IPC to XiaomiParts and keeps runtime toggles alive. */
public class DolbyDaemonService extends Service {

    private final IDolbyService.Stub mBinder = new IDolbyService.Stub() {
        @Override
        public boolean isAvailable() {
            return DolbyController.getInstance(DolbyDaemonService.this).isAvailable();
        }

        @Override
        public boolean isDsOn() {
            return DolbyController.getInstance(DolbyDaemonService.this).getDsOn();
        }

        @Override
        public void setDsOn(boolean enabled) {
            DolbyController.getInstance(DolbyDaemonService.this).setDsOn(enabled);
        }

        @Override
        public int getProfile() {
            return DolbyController.getInstance(DolbyDaemonService.this).getProfile();
        }

        @Override
        public void setProfile(int profile) {
            DolbyController.getInstance(DolbyDaemonService.this).setProfile(profile);
        }

        @Override
        public void resetCurrentProfile() {
            DolbyController.getInstance(DolbyDaemonService.this).resetCurrentProfile();
        }

        @Override
        public String getPreset(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this).getPreset(profile);
        }

        @Override
        public void setPreset(String value, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this).setPreset(value, profile);
        }

        @Override
        public int getIeqPreset(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this).getIeqPreset(profile);
        }

        @Override
        public void setIeqPreset(int value, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this).setIeqPreset(value, profile);
        }

        @Override
        public boolean getSpeakerVirtEnabled(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getSpeakerVirtEnabled(profile);
        }

        @Override
        public void setSpeakerVirtEnabled(boolean enabled, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setSpeakerVirtEnabled(enabled, profile);
        }

        @Override
        public boolean getHeadphoneVirtEnabled(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getHeadphoneVirtEnabled(profile);
        }

        @Override
        public void setHeadphoneVirtEnabled(boolean enabled, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setHeadphoneVirtEnabled(enabled, profile);
        }

        @Override
        public int getStereoWideningAmount(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getStereoWideningAmount(profile);
        }

        @Override
        public void setStereoWideningAmount(int value, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setStereoWideningAmount(value, profile);
        }

        @Override
        public int getDialogueEnhancerAmount(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getDialogueEnhancerAmount(profile);
        }

        @Override
        public void setDialogueEnhancerAmount(int value, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setDialogueEnhancerAmount(value, profile);
        }

        @Override
        public boolean getBassEnhancerEnabled(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getBassEnhancerEnabled(profile);
        }

        @Override
        public void setBassEnhancerEnabled(boolean enabled, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setBassEnhancerEnabled(enabled, profile);
        }

        @Override
        public boolean getVolumeLevelerEnabled(int profile) {
            return DolbyController.getInstance(DolbyDaemonService.this)
                    .getVolumeLevelerEnabled(profile);
        }

        @Override
        public void setVolumeLevelerEnabled(boolean enabled, int profile) {
            DolbyController.getInstance(DolbyDaemonService.this)
                    .setVolumeLevelerEnabled(enabled, profile);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        DolbyController.getInstance(this).initialize();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }
}
