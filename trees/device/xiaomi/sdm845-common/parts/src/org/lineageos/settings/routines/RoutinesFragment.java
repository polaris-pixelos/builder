/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.routines;

import android.content.ContentResolver;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class RoutinesFragment extends PartsBasePreferenceFragment
        implements CompoundButton.OnCheckedChangeListener {

    private static final String KEY_ROUTINES_ENABLED = "ax_routines_enabled";
    private static final String KEY_ROUTINES_DATA = "ax_routines_data";

    private static final String PREF_MASTER = "routines_master_switch";
    private static final String PREF_ADD = "routines_add";
    private static final String PREF_TEMPLATES = "routines_templates";
    private static final String PREF_LIST_CATEGORY = "routines_list_category";

    private static final String[] TRIGGER_KEYS = {
        "time_of_day",
        "charging_on",
        "charging_off",
        "battery_below",
        "battery_above",
        "wifi_connected",
        "wifi_disconnected",
        "bt_connected",
        "bt_disconnected",
        "headphones_connected",
        "screen_off",
    };

    private static final String[] ACTION_KEYS = {
        "feature_zen_on",
        "feature_zen_off",
        "feature_dark_on",
        "feature_dark_off",
        "feature_wifi_on",
        "feature_wifi_off",
        "feature_bt_on",
        "feature_bt_off",
        "feature_saver_on",
        "feature_saver_off",
        "feature_rotation_on",
        "feature_rotation_off",
        "feature_sync_on",
        "feature_sync_off",
        "feature_nfc_on",
        "feature_nfc_off",
        "ringer_silent",
        "ringer_vibrate",
        "ringer_normal",
        "volume_media",
        "brightness",
    };

    private MainSwitchPreference mMasterSwitch;
    private PreferenceCategory mListCategory;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.routines_settings, rootKey);

        mMasterSwitch = (MainSwitchPreference) findPreference(PREF_MASTER);
        mListCategory = findPreference(PREF_LIST_CATEGORY);

        if (mMasterSwitch != null) {
            mMasterSwitch.addOnSwitchChangeListener(this);
            mMasterSwitch.setChecked(isMasterEnabled());
        }

        Preference addPref = findPreference(PREF_ADD);
        if (addPref != null) {
            addPref.setOnPreferenceClickListener(p -> {
                showCreateRoutineDialog();
                return true;
            });
        }

        Preference templatesPref = findPreference(PREF_TEMPLATES);
        if (templatesPref != null) {
            templatesPref.setOnPreferenceClickListener(p -> {
                showTemplatesDialog();
                return true;
            });
        }

        refreshRoutinesList();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mMasterSwitch != null) {
            mMasterSwitch.setChecked(isMasterEnabled());
        }
        refreshRoutinesList();
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        Settings.Secure.putIntForUser(
                requireContext().getContentResolver(),
                KEY_ROUTINES_ENABLED,
                isChecked ? 1 : 0,
                UserHandle.USER_CURRENT);
    }

    private boolean isMasterEnabled() {
        return Settings.Secure.getIntForUser(
                requireContext().getContentResolver(),
                KEY_ROUTINES_ENABLED,
                0,
                UserHandle.USER_CURRENT) != 0;
    }

    private List<JSONObject> loadRoutines() {
        List<JSONObject> list = new ArrayList<>();
        ContentResolver cr = requireContext().getContentResolver();
        String raw = Settings.Secure.getStringForUser(
                cr, KEY_ROUTINES_DATA, UserHandle.USER_CURRENT);
        if (raw == null || raw.trim().isEmpty()) {
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    list.add(obj);
                }
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    private void saveRoutines(List<JSONObject> routines) {
        JSONArray arr = new JSONArray();
        for (JSONObject r : routines) {
            arr.put(r);
        }
        Settings.Secure.putStringForUser(
                requireContext().getContentResolver(),
                KEY_ROUTINES_DATA,
                arr.toString(),
                UserHandle.USER_CURRENT);
    }

    private void refreshRoutinesList() {
        if (mListCategory == null) return;
        mListCategory.removeAll();
        List<JSONObject> routines = loadRoutines();
        if (routines.isEmpty()) {
            Preference empty = new Preference(requireContext());
            empty.setTitle(R.string.routines_empty_title);
            empty.setSummary(R.string.routines_empty_summary);
            empty.setSelectable(false);
            mListCategory.addPreference(empty);
            applyGroupSpacing();
            return;
        }

        for (int i = 0; i < routines.size(); i++) {
            final int index = i;
            final JSONObject routine = routines.get(i);
            final String id = routine.optString("id", UUID.randomUUID().toString());
            final String name = routine.optString("name", getString(R.string.routines_untitled));
            final boolean enabled = routine.optBoolean("enabled", true);

            SwitchPreferenceCompat pref = new SwitchPreferenceCompat(requireContext());
            pref.setKey("routine_" + id);
            pref.setTitle(name);
            pref.setSummary(buildRoutineSummary(routine));
            pref.setChecked(enabled);
            pref.setOnPreferenceChangeListener((p, val) -> {
                try {
                    List<JSONObject> current = loadRoutines();
                    if (index < current.size()) {
                        current.get(index).put("enabled", (Boolean) val);
                        saveRoutines(current);
                    }
                } catch (JSONException ignored) {
                }
                return true;
            });
            pref.setOnPreferenceClickListener(p -> {
                showRoutineOptionsDialog(index, name);
                return true;
            });
            mListCategory.addPreference(pref);
        }
        applyGroupSpacing();
    }

    private String buildRoutineSummary(JSONObject routine) {
        int triggerCount = routine.optJSONArray("triggers") != null
                ? routine.optJSONArray("triggers").length() : 0;
        int actionCount = routine.optJSONArray("actions") != null
                ? routine.optJSONArray("actions").length() : 0;
        return getString(R.string.routines_item_summary, triggerCount, actionCount);
    }

    private void showRoutineOptionsDialog(int index, String name) {
        new AlertDialog.Builder(requireContext())
                .setTitle(name)
                .setMessage(R.string.routines_delete_confirm)
                .setPositiveButton(R.string.routines_delete, (d, w) -> {
                    List<JSONObject> current = loadRoutines();
                    if (index >= 0 && index < current.size()) {
                        current.remove(index);
                        saveRoutines(current);
                        refreshRoutinesList();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showTemplatesDialog() {
        String[] titles = {
            getString(R.string.routines_tpl_night_mode),
            getString(R.string.routines_tpl_low_battery),
            getString(R.string.routines_tpl_charging_sync),
            getString(R.string.routines_tpl_bt_volume),
        };
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.routines_templates_title)
                .setItems(titles, (d, which) -> {
                    try {
                        JSONObject r = buildTemplate(which);
                        List<JSONObject> current = loadRoutines();
                        current.add(r);
                        saveRoutines(current);
                        if (!isMasterEnabled()) {
                            Settings.Secure.putIntForUser(
                                    requireContext().getContentResolver(),
                                    KEY_ROUTINES_ENABLED, 1, UserHandle.USER_CURRENT);
                            if (mMasterSwitch != null) mMasterSwitch.setChecked(true);
                        }
                        refreshRoutinesList();
                        Toast.makeText(requireContext(),
                                R.string.routines_added_toast, Toast.LENGTH_SHORT).show();
                    } catch (JSONException ignored) {
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private JSONObject buildTemplate(int which) throws JSONException {
        JSONArray triggers = new JSONArray();
        JSONArray actions = new JSONArray();
        String name;

        switch (which) {
            case 0:
                name = getString(R.string.routines_tpl_night_mode);
                triggers.put(makeTimeTrigger(23, 0));
                actions.put(makeSetFeature("zen", true));
                actions.put(makeSetFeature("dark_mode", true));
                break;
            case 1:
                name = getString(R.string.routines_tpl_low_battery);
                triggers.put(makeBatteryTrigger(20, "BELOW"));
                actions.put(makeSetFeature("battery_saver", true));
                break;
            case 2:
                name = getString(R.string.routines_tpl_charging_sync);
                triggers.put(new JSONObject().put("type", "charging_state").put("charging", true));
                actions.put(makeSetFeature("auto_sync", true));
                break;
            default:
                name = getString(R.string.routines_tpl_bt_volume);
                triggers.put(new JSONObject().put("type", "bluetooth_state").put("connected", true));
                actions.put(new JSONObject()
                        .put("type", "set_volume")
                        .put("stream_type", AudioManager.STREAM_MUSIC)
                        .put("level", 60));
                break;
        }
        return wrapRoutine(name, triggers, actions);
    }

    private void showCreateRoutineDialog() {
        final float density = getResources().getDisplayMetrics().density;
        final int pad = (int) (20 * density);
        final int space = (int) (10 * density);

        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        EditText nameInput = new EditText(requireContext());
        nameInput.setHint(R.string.routines_name_hint);
        root.addView(nameInput);

        TextView trigLabel = new TextView(requireContext());
        trigLabel.setText(R.string.routines_trigger_label);
        trigLabel.setPadding(0, space, 0, 4);
        root.addView(trigLabel);

        Spinner trigSpinner = new Spinner(requireContext());
        String[] trigLabels = getResources().getStringArray(R.array.routines_trigger_labels);
        trigSpinner.setAdapter(new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_dropdown_item, trigLabels));
        root.addView(trigSpinner);

        EditText trigParam = new EditText(requireContext());
        trigParam.setHint(R.string.routines_param_time_hint);
        trigParam.setText("23:00");
        root.addView(trigParam);

        trigSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                String key = TRIGGER_KEYS[pos];
                if ("time_of_day".equals(key)) {
                    trigParam.setVisibility(View.VISIBLE);
                    trigParam.setInputType(InputType.TYPE_CLASS_TEXT);
                    trigParam.setHint(R.string.routines_param_time_hint);
                    trigParam.setText("23:00");
                } else if ("battery_below".equals(key) || "battery_above".equals(key)) {
                    trigParam.setVisibility(View.VISIBLE);
                    trigParam.setInputType(InputType.TYPE_CLASS_NUMBER);
                    trigParam.setHint(R.string.routines_param_percent_hint);
                    trigParam.setText("20");
                } else {
                    trigParam.setVisibility(View.GONE);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        TextView actLabel = new TextView(requireContext());
        actLabel.setText(R.string.routines_action_label);
        actLabel.setPadding(0, space, 0, 4);
        root.addView(actLabel);

        Spinner actSpinner = new Spinner(requireContext());
        String[] actLabels = getResources().getStringArray(R.array.routines_action_labels);
        actSpinner.setAdapter(new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_spinner_dropdown_item, actLabels));
        root.addView(actSpinner);

        EditText actParam = new EditText(requireContext());
        actParam.setInputType(InputType.TYPE_CLASS_NUMBER);
        actParam.setHint(R.string.routines_param_percent_hint);
        actParam.setText("50");
        actParam.setVisibility(View.GONE);
        root.addView(actParam);

        actSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                String key = ACTION_KEYS[pos];
                if ("volume_media".equals(key) || "brightness".equals(key)) {
                    actParam.setVisibility(View.VISIBLE);
                } else {
                    actParam.setVisibility(View.GONE);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        ScrollView scroll = new ScrollView(requireContext());
        scroll.addView(root);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.routines_add_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try {
                        int tPos = trigSpinner.getSelectedItemPosition();
                        int aPos = actSpinner.getSelectedItemPosition();
                        String rName = nameInput.getText().toString().trim();
                        if (rName.isEmpty()) {
                            rName = trigLabels[tPos] + " -> " + actLabels[aPos];
                        }
                        JSONObject trigger = buildTrigger(TRIGGER_KEYS[tPos],
                                trigParam.getText().toString().trim());
                        JSONObject action = buildAction(ACTION_KEYS[aPos],
                                actParam.getText().toString().trim());

                        JSONArray triggers = new JSONArray().put(trigger);
                        JSONArray actions = new JSONArray().put(action);
                        List<JSONObject> current = loadRoutines();
                        current.add(wrapRoutine(rName, triggers, actions));
                        saveRoutines(current);
                        if (!isMasterEnabled()) {
                            Settings.Secure.putIntForUser(
                                    requireContext().getContentResolver(),
                                    KEY_ROUTINES_ENABLED, 1, UserHandle.USER_CURRENT);
                            if (mMasterSwitch != null) mMasterSwitch.setChecked(true);
                        }
                        refreshRoutinesList();
                        Toast.makeText(requireContext(),
                                R.string.routines_added_toast, Toast.LENGTH_SHORT).show();
                    } catch (JSONException ignored) {
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private JSONObject buildTrigger(String key, String param) throws JSONException {
        switch (key) {
            case "time_of_day": {
                int hour = 23;
                int min = 0;
                String[] parts = param.split(":");
                if (parts.length == 2) {
                    try {
                        hour = Math.max(0, Math.min(23, Integer.parseInt(parts[0].trim())));
                        min = Math.max(0, Math.min(59, Integer.parseInt(parts[1].trim())));
                    } catch (NumberFormatException ignored) {
                    }
                }
                return makeTimeTrigger(hour, min);
            }
            case "charging_on":
                return new JSONObject().put("type", "charging_state").put("charging", true);
            case "charging_off":
                return new JSONObject().put("type", "charging_state").put("charging", false);
            case "battery_below":
                return makeBatteryTrigger(parsePercent(param, 20), "BELOW");
            case "battery_above":
                return makeBatteryTrigger(parsePercent(param, 80), "ABOVE");
            case "wifi_connected":
                return new JSONObject().put("type", "wifi_state").put("connected", true);
            case "wifi_disconnected":
                return new JSONObject().put("type", "wifi_state").put("connected", false);
            case "bt_connected":
                return new JSONObject().put("type", "bluetooth_state").put("connected", true);
            case "bt_disconnected":
                return new JSONObject().put("type", "bluetooth_state").put("connected", false);
            case "headphones_connected":
                return new JSONObject().put("type", "headphones_state").put("connected", true);
            case "screen_off":
            default:
                return new JSONObject().put("type", "screen_state").put("on", false);
        }
    }

    private JSONObject buildAction(String key, String param) throws JSONException {
        switch (key) {
            case "feature_zen_on": return makeSetFeature("zen", true);
            case "feature_zen_off": return makeSetFeature("zen", false);
            case "feature_dark_on": return makeSetFeature("dark_mode", true);
            case "feature_dark_off": return makeSetFeature("dark_mode", false);
            case "feature_wifi_on": return makeSetFeature("wifi", true);
            case "feature_wifi_off": return makeSetFeature("wifi", false);
            case "feature_bt_on": return makeSetFeature("bluetooth", true);
            case "feature_bt_off": return makeSetFeature("bluetooth", false);
            case "feature_saver_on": return makeSetFeature("battery_saver", true);
            case "feature_saver_off": return makeSetFeature("battery_saver", false);
            case "feature_rotation_on": return makeSetFeature("rotation", true);
            case "feature_rotation_off": return makeSetFeature("rotation", false);
            case "feature_sync_on": return makeSetFeature("auto_sync", true);
            case "feature_sync_off": return makeSetFeature("auto_sync", false);
            case "feature_nfc_on": return makeSetFeature("nfc", true);
            case "feature_nfc_off": return makeSetFeature("nfc", false);
            case "ringer_silent":
                return new JSONObject().put("type", "set_ringer_mode")
                        .put("mode", AudioManager.RINGER_MODE_SILENT);
            case "ringer_vibrate":
                return new JSONObject().put("type", "set_ringer_mode")
                        .put("mode", AudioManager.RINGER_MODE_VIBRATE);
            case "ringer_normal":
                return new JSONObject().put("type", "set_ringer_mode")
                        .put("mode", AudioManager.RINGER_MODE_NORMAL);
            case "volume_media":
                return new JSONObject().put("type", "set_volume")
                        .put("stream_type", AudioManager.STREAM_MUSIC)
                        .put("level", parsePercent(param, 50));
            case "brightness":
            default:
                return new JSONObject().put("type", "set_brightness")
                        .put("level", parsePercent(param, 50));
        }
    }

    private static int parsePercent(String raw, int fallback) {
        try {
            return Math.max(0, Math.min(100, Integer.parseInt(raw)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static JSONObject makeTimeTrigger(int hour, int minute) throws JSONException {
        JSONArray days = new JSONArray();
        for (int d = 1; d <= 7; d++) days.put(d);
        return new JSONObject()
                .put("type", "time_of_day")
                .put("hour", hour)
                .put("minute", minute)
                .put("days_of_week", days);
    }

    private static JSONObject makeBatteryTrigger(int threshold, String direction) throws JSONException {
        return new JSONObject()
                .put("type", "battery_level")
                .put("threshold", threshold)
                .put("direction", direction.toUpperCase(Locale.ROOT));
    }

    private static JSONObject makeSetFeature(String feature, boolean enabled) throws JSONException {
        return new JSONObject()
                .put("type", "set_feature")
                .put("feature", feature)
                .put("enabled", enabled);
    }

    private static JSONObject wrapRoutine(String name, JSONArray triggers, JSONArray actions)
            throws JSONException {
        return new JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("name", name)
                .put("enabled", true)
                .put("triggers", triggers)
                .put("conditions", new JSONArray())
                .put("actions", actions)
                .put("created_at", System.currentTimeMillis());
    }
}
