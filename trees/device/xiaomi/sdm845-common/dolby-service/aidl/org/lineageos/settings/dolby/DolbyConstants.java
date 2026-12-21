/*
 * Copyright (C) 2023-2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import java.util.UUID;

public final class DolbyConstants {

    public static final String TAG = "XiaomiDolby";

    public static final String PKG_DOLBY_SERVICE = "org.lineageos.settings.dolby";
    public static final String CLS_DOLBY_SERVICE =
            "org.lineageos.settings.dolby.DolbyDaemonService";

    public static final UUID EFFECT_UUID_DAP =
            UUID.fromString("9d4921da-8225-4f29-aefa-39537a04bcaa");

    public static final String PREF_ENABLE = "dolby_enable";
    public static final String PREF_PROFILE = "dolby_profile";
    public static final String PREF_PRESET = "dolby_preset";
    public static final String PREF_IEQ = "dolby_ieq";
    public static final String PREF_HP_VIRTUALIZER = "dolby_virtualizer";
    public static final String PREF_SPK_VIRTUALIZER = "dolby_spk_virtualizer";
    public static final String PREF_STEREO = "dolby_stereo";
    public static final String PREF_DIALOGUE = "dolby_dialogue";
    public static final String PREF_BASS = "dolby_bass";
    public static final String PREF_VOLUME = "dolby_volume";
    public static final String PREF_RESET = "dolby_reset";

    public static final String DEFAULT_PROFILE = "0";
    public static final int PROFILE_COUNT = 4;

    public enum DsParam {
        HEADPHONE_VIRTUALIZER(101, 1),
        SPEAKER_VIRTUALIZER(102, 1),
        VOLUME_LEVELER_ENABLE(103, 1),
        IEQ_PRESET(104, 1),
        DIALOGUE_ENHANCER_ENABLE(105, 1),
        DIALOGUE_ENHANCER_AMOUNT(108, 1),
        GEQ_BAND_GAINS(110, 20),
        BASS_ENHANCER_ENABLE(111, 1),
        STEREO_WIDENING_AMOUNT(113, 1);

        public final int id;
        public final int length;

        DsParam(int id, int length) {
            this.id = id;
            this.length = length;
        }
    }

    private DolbyConstants() {
    }
}
