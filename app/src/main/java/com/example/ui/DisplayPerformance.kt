package com.example.ui

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.WindowManager

/**
 * Selects the highest refresh-rate display mode matching the current physical
 * resolution (90Hz / 120Hz / 144Hz) so OEM devices do not throttle Compose
 * animations or scrolling down to 60Hz.
 */
fun Activity.enableHighestRefreshRate() {
    runCatching {
        val currentDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager?.defaultDisplay
        }
        val activeDisplay = currentDisplay ?: return
        val currentMode = activeDisplay.mode
        val supported = activeDisplay.supportedModes
        val bestMode = supported
            .filter {
                it.physicalWidth == currentMode.physicalWidth &&
                    it.physicalHeight == currentMode.physicalHeight
            }
            .maxByOrNull { it.refreshRate }
            ?: supported.maxByOrNull { it.refreshRate }
            ?: return

        val attrs = window.attributes
        var changed = false
        if (attrs.preferredDisplayModeId != bestMode.modeId) {
            attrs.preferredDisplayModeId = bestMode.modeId
            changed = true
        }
        if (attrs.preferredRefreshRate != bestMode.refreshRate) {
            attrs.preferredRefreshRate = bestMode.refreshRate
            changed = true
        }
        if (changed) {
            window.attributes = attrs
        }
    }
}
