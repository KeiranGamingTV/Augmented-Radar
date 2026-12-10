package com.keiranhaas.threedradarcamera.settings

import android.content.Context

class AppPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("augmented_radar", Context.MODE_PRIVATE)

    var modeChosen: Boolean
        get() = prefs.getBoolean("mode_chosen", false)
        set(value) {
            prefs.edit().putBoolean("mode_chosen", value).apply()
        }

    var arDisclosureAccepted: Boolean
        get() = prefs.getBoolean("ar_disclosure_accepted", false)
        set(value) {
            prefs.edit().putBoolean("ar_disclosure_accepted", value).apply()
        }

    var arEnabled: Boolean
        get() = prefs.getBoolean("ar_enabled", true)
        set(value) {
            prefs.edit().putBoolean("ar_enabled", value).apply()
        }

    var headingOffsetDegrees: Float
        get() = prefs.getFloat("heading_offset_degrees", 0f)
        set(value) {
            prefs.edit().putFloat("heading_offset_degrees", value).apply()
        }
}