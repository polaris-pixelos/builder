/*
 * Copyright (C) 2023-2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.media.audiofx.AudioEffect;

import org.lineageos.settings.dolby.DolbyConstants.DsParam;

/** Thin wrapper over Dolby DAP AudioEffect parameter protocol (UUID 9d4921da). */
public class DolbyAudioEffect extends AudioEffect {

    private static final int EFFECT_PARAM_ENABLE = 0;
    private static final int EFFECT_PARAM_CPDP_VALUES = 5;
    private static final int EFFECT_PARAM_SET_PROFILE_PARAMETER = 0x1000000;
    private static final int EFFECT_PARAM_GET_PROFILE_PARAMETER = 0x1000005;
    private static final int EFFECT_PARAM_PROFILE = 0xA000000;
    private static final int EFFECT_PARAM_RESET_PROFILE_SETTINGS = 0xC000000;

    public DolbyAudioEffect(int priority, int audioSession) {
        super(EFFECT_TYPE_NULL, DolbyConstants.EFFECT_UUID_DAP, priority, audioSession);
    }

    public boolean isDsOn() {
        return getIntParam(EFFECT_PARAM_ENABLE) == 1;
    }

    public void setDsOn(boolean value) {
        setIntParam(EFFECT_PARAM_ENABLE, value ? 1 : 0);
        setEnabled(value);
    }

    public int getProfile() {
        return getIntParam(EFFECT_PARAM_PROFILE);
    }

    public void setProfile(int profile) {
        setIntParam(EFFECT_PARAM_PROFILE, profile);
    }

    public void resetProfileSpecificSettings(int profile) {
        setIntParam(EFFECT_PARAM_RESET_PROFILE_SETTINGS, profile);
    }

    public void setDapParameter(DsParam param, int[] values, int profile) {
        int len = values.length;
        byte[] buf = new byte[(len + 4) * 4];
        int32ToByteArray(EFFECT_PARAM_SET_PROFILE_PARAMETER, buf, 0);
        int32ToByteArray(len + 1, buf, 4);
        int32ToByteArray(profile, buf, 8);
        int32ToByteArray(param.id, buf, 12);
        for (int i = 0; i < len; i++) {
            int32ToByteArray(values[i], buf, 16 + i * 4);
        }
        checkStatus(setParameter(EFFECT_PARAM_CPDP_VALUES, buf));
    }

    public void setDapParameter(DsParam param, boolean enable, int profile) {
        setDapParameter(param, new int[]{enable ? 1 : 0}, profile);
    }

    public void setDapParameter(DsParam param, int value, int profile) {
        setDapParameter(param, new int[]{value}, profile);
    }

    public int[] getDapParameter(DsParam param, int profile) {
        int length = param.length;
        byte[] buf = new byte[(length + 2) * 4];
        int query = (param.id << 16) + (profile << 8) + EFFECT_PARAM_GET_PROFILE_PARAMETER;
        checkStatus(getParameter(query, buf));
        int count = Math.min(length, buf.length >> 2);
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            out[i] = byteArrayToInt32(buf, i * 4);
        }
        return out;
    }

    public boolean getDapParameterBool(DsParam param, int profile) {
        int[] out = getDapParameter(param, profile);
        return out.length > 0 && out[0] == 1;
    }

    public int getDapParameterInt(DsParam param, int profile) {
        int[] out = getDapParameter(param, profile);
        return out.length > 0 ? out[0] : 0;
    }

    private void setIntParam(int param, int value) {
        byte[] buf = new byte[12];
        int32ToByteArray(param, buf, 0);
        int32ToByteArray(1, buf, 4);
        int32ToByteArray(value, buf, 8);
        checkStatus(setParameter(EFFECT_PARAM_CPDP_VALUES, buf));
    }

    private int getIntParam(int param) {
        byte[] buf = new byte[12];
        int32ToByteArray(param, buf, 0);
        checkStatus(getParameter(EFFECT_PARAM_CPDP_VALUES + param, buf));
        return byteArrayToInt32(buf, 0);
    }

    private static void int32ToByteArray(int value, byte[] dst, int index) {
        dst[index] = (byte) (value & 0xff);
        dst[index + 1] = (byte) ((value >>> 8) & 0xff);
        dst[index + 2] = (byte) ((value >>> 16) & 0xff);
        dst[index + 3] = (byte) ((value >>> 24) & 0xff);
    }

    private static int byteArrayToInt32(byte[] src, int index) {
        return ((src[index + 3] & 0xff) << 24)
                | ((src[index + 2] & 0xff) << 16)
                | ((src[index + 1] & 0xff) << 8)
                | (src[index] & 0xff);
    }
}
