package com.boss.hunt

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.util.Locale

object HuntActionExecutor {
    private val safeLaunchPackages = setOf(
        "com.whatsapp",
        "com.android.settings",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.messaging",
        "com.google.android.apps.messaging",
        "com.android.contacts",
        "com.google.android.contacts",
        "com.android.calculator2",
        "com.google.android.calculator",
        "com.android.camera",
        "com.android.camera2",
        "com.google.android.GoogleCamera",
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.android.documentsui",
        "com.google.android.apps.nbu.files",
        "com.google.android.apps.photos",
        "com.android.gallery3d",
        "com.google.android.apps.maps"
    )

    fun execute(
        context: Context,
        action: JSONObject,
        report: (String, Boolean) -> Unit
    ) {
        try {
            when (val type = action.optString("type", "").trim().lowercase(Locale.ROOT)) {
                "open_app" -> openApp(context, action.optString("app", "").trim(), report)
                "dial" -> dial(context, action.optString("number", "").trim(), report)
                "torch" -> torch(context, action.optBoolean("on", false), report)
                "battery" -> battery(context, report)
                "volume" -> volume(context, action.optString("dir", "").trim().lowercase(Locale.ROOT), report)
                "home" -> home(context, report)
                "back" -> withAccessibility(context, report) { it.goBack() to "Back action failed." }
                "recents" -> withAccessibility(context, report) { it.showRecents() to "Could not open recents." }
                "notifications" -> withAccessibility(context, report) { it.showNotifications() to "Could not open notifications." }
                "tap" -> withAccessibility(context, report) {
                    val target = action.optString("text", "").trim()
                    if (target.isBlank()) false to "Cannot see an empty target on screen."
                    else it.tapText(target) to "Cannot see $target on screen."
                }
                "type" -> withAccessibility(context, report) {
                    val value = action.optString("text", "")
                    it.typeText(value) to "No text box here, Boss."
                }
                "scroll" -> withAccessibility(context, report) {
                    val direction = action.optString("dir", "").trim()
                    it.scroll(direction) to "Cannot scroll $direction on this screen."
                }
                "read_screen" -> withAccessibility(context, report) {
                    val text = it.readScreen()
                    if (text.isBlank()) report("Nothing readable on this screen, Boss.", true)
                    else report(text, true)
                    true to ""
                }
                else -> report("Unknown action: $type", false)
            }
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            report("Action failed: $detail", false)
        }
    }

    private fun withAccessibility(
        context: Context,
        report: (String, Boolean) -> Unit,
        operation: (HuntAccessibilityService) -> Pair<Boolean, String>
    ) {
        try {
            val service = HuntAccessibilityService.instance
            if (service == null) {
                report("Autopilot off. Enable Hunt in Settings, Accessibility.", false)
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Exception) {
                }
                return
            }
            val (success, failureMessage) = operation(service)
            if (!success && failureMessage.isNotBlank()) report(failureMessage, false)
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            report("Autopilot action failed: $detail", false)
        }
    }

    private fun openApp(context: Context, requested: String, report: (String, Boolean) -> Unit) {
        try {
            if (requested.isBlank()) {
                report("No app name was provided.", false)
                return
            }
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val matches = context.packageManager.queryIntentActivities(launcher, 0)
            val app = matches.mapNotNull { info ->
                val label = info.loadLabel(context.packageManager)?.toString().orEmpty()
                if (label.isBlank()) null else Triple(label, info.activityInfo.packageName, info.activityInfo.name)
            }.let { apps ->
                apps.firstOrNull { it.first.equals(requested, ignoreCase = true) }
                    ?: apps.firstOrNull { it.first.contains(requested, ignoreCase = true) }
            }
            if (app == null) {
                report("No app called $requested on this phone.", false)
                return
            }
            if (app.second !in safeLaunchPackages) {
                report("Hunt can't open that app.", false)
                return
            }
            val launch = context.packageManager.getLaunchIntentForPackage(app.second)
                ?: Intent(Intent.ACTION_MAIN).apply {
                    component = ComponentName(app.second, app.third)
                }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            report("Could not open $requested: $detail", false)
        }
    }

    private fun dial(context: Context, number: String, report: (String, Boolean) -> Unit) {
        try {
            if (number.isBlank()) {
                report("No phone number was provided.", false)
                return
            }
            context.startActivity(
                Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (error: Exception) {
            report("Could not open the dialer: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun torch(context: Context, enabled: Boolean, report: (String, Boolean) -> Unit) {
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId == null) {
                report("No camera flash is available on this phone.", false)
                return
            }
            manager.setTorchMode(cameraId, enabled)
            report(if (enabled) "Torch on." else "Torch off.", false)
        } catch (error: Exception) {
            report("Could not change the torch: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun battery(context: Context, report: (String, Boolean) -> Unit) {
        try {
            val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val intent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            report("Battery $level percent, ${if (charging) "charging" else "not charging"}.", true)
        } catch (error: Exception) {
            report("Could not read battery status: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun volume(context: Context, direction: String, report: (String, Boolean) -> Unit) {
        try {
            val adjustment = when (direction) {
                "up" -> AudioManager.ADJUST_RAISE
                "down" -> AudioManager.ADJUST_LOWER
                "mute" -> AudioManager.ADJUST_MUTE
                else -> {
                    report("Unknown volume direction: $direction", false)
                    return
                }
            }
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, adjustment, AudioManager.FLAG_SHOW_UI)
        } catch (error: Exception) {
            report("Could not change volume: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }

    private fun home(context: Context, report: (String, Boolean) -> Unit) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (error: Exception) {
            report("Could not open the home screen: ${error.message ?: error.javaClass.simpleName}", false)
        }
    }
}
