/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

interface IDolbyService {
    boolean isAvailable();
    boolean isDsOn();
    void setDsOn(boolean enabled);
    int getProfile();
    void setProfile(int profile);
    void resetCurrentProfile();
    String getPreset(int profile);
    void setPreset(String value, int profile);
    int getIeqPreset(int profile);
    void setIeqPreset(int value, int profile);
    boolean getSpeakerVirtEnabled(int profile);
    void setSpeakerVirtEnabled(boolean enabled, int profile);
    boolean getHeadphoneVirtEnabled(int profile);
    void setHeadphoneVirtEnabled(boolean enabled, int profile);
    int getStereoWideningAmount(int profile);
    void setStereoWideningAmount(int value, int profile);
    int getDialogueEnhancerAmount(int profile);
    void setDialogueEnhancerAmount(int value, int profile);
    boolean getBassEnhancerEnabled(int profile);
    void setBassEnhancerEnabled(boolean enabled, int profile);
    boolean getVolumeLevelerEnabled(int profile);
    void setVolumeLevelerEnabled(boolean enabled, int profile);
}
