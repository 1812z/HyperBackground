package com.ciallo.hyperbackground.appearance

import android.content.Context
import android.content.SharedPreferences
import com.ciallo.hyperbackground.background.config.ConfigManager

const val DEVICE_PROFILE_PREFERENCES = com.ciallo.hyperbackground.background.config.BackgroundContract.PREFS
private const val KEY_DEVICE_PROFILE_INITIALIZED = "profile_initialized"
private const val KEY_ENABLED = "profile_enabled"
private const val KEY_MODEL = "profile_model"
private const val KEY_PROCESSOR = "profile_processor"
private const val KEY_RAM = "profile_ram"
private const val KEY_BATTERY = "profile_battery"
private const val KEY_SCREEN_SIZE = "profile_screen_size"
private const val KEY_RESOLUTION = "profile_resolution"
private const val KEY_CAMERA = "profile_camera"
private const val KEY_CAMERA_FRONT = "profile_camera_front"
private const val KEY_CAMERA_REAR = "profile_camera_rear"
private const val KEY_OS_VERSION = "profile_os_version"
private const val KEY_ANDROID_VERSION = "profile_android_version"
private const val KEY_STORAGE = "profile_storage"
private const val KEY_KERNEL = "profile_kernel"
private const val KEY_BASEBAND = "profile_baseband"
private const val KEY_HARDWARE = "profile_hardware"

/** Values are presentation overrides for Settings, never changes to system properties. */
data class DeviceProfileSettings(
    val enabled: Boolean = false,
    val model: String = "",
    val processor: String = "",
    val ram: String = "",
    val battery: String = "",
    val screenSize: String = "",
    val resolution: String = "",
    val camera: String = "",
    val cameraFront: String = "",
    val cameraRear: String = "",
    val osVersion: String = "",
    val androidVersion: String = "",
    val storage: String = "",
    val kernel: String = "",
    val baseband: String = "",
    val hardware: String = "",
)

class DeviceProfileStore(context: Context) {
    private val local = ConfigManager.get(context)
    var settings: DeviceProfileSettings = local.toDeviceProfileSettings()
        private set

    fun reload() {
        settings = local.toDeviceProfileSettings()
    }

    fun update(transform: (DeviceProfileSettings) -> DeviceProfileSettings) {
        settings = transform(settings)
        local.writeDeviceProfileSettings(settings)
    }
}

internal fun SharedPreferences.toDeviceProfileSettings() = DeviceProfileSettings(
    enabled = getBoolean(KEY_ENABLED, false),
    model = getString(KEY_MODEL, "").orEmpty(),
    processor = getString(KEY_PROCESSOR, "").orEmpty(),
    ram = getString(KEY_RAM, "").orEmpty(),
    battery = getString(KEY_BATTERY, "").orEmpty(),
    screenSize = getString(KEY_SCREEN_SIZE, "").orEmpty(),
    resolution = getString(KEY_RESOLUTION, "").orEmpty(),
    camera = getString(KEY_CAMERA, "").orEmpty(),
    cameraFront = getString(KEY_CAMERA_FRONT, "").orEmpty(),
    cameraRear = getString(KEY_CAMERA_REAR, "").orEmpty(),
    osVersion = getString(KEY_OS_VERSION, "").orEmpty(),
    androidVersion = getString(KEY_ANDROID_VERSION, "").orEmpty(),
    storage = getString(KEY_STORAGE, "").orEmpty(),
    kernel = getString(KEY_KERNEL, "").orEmpty(),
    baseband = getString(KEY_BASEBAND, "").orEmpty(),
    hardware = getString(KEY_HARDWARE, "").orEmpty(),
)

private fun SharedPreferences.writeDeviceProfileSettings(value: DeviceProfileSettings) {
    edit()
        .putBoolean(KEY_DEVICE_PROFILE_INITIALIZED, true)
        .putBoolean(KEY_ENABLED, value.enabled)
        .putString(KEY_MODEL, value.model)
        .putString(KEY_PROCESSOR, value.processor)
        .putString(KEY_RAM, value.ram)
        .putString(KEY_BATTERY, value.battery)
        .putString(KEY_SCREEN_SIZE, value.screenSize)
        .putString(KEY_RESOLUTION, value.resolution)
        .putString(KEY_CAMERA, value.camera)
        .putString(KEY_CAMERA_FRONT, value.cameraFront)
        .putString(KEY_CAMERA_REAR, value.cameraRear)
        .putString(KEY_OS_VERSION, value.osVersion)
        .putString(KEY_ANDROID_VERSION, value.androidVersion)
        .putString(KEY_STORAGE, value.storage)
        .putString(KEY_KERNEL, value.kernel)
        .putString(KEY_BASEBAND, value.baseband)
        .putString(KEY_HARDWARE, value.hardware)
        .apply()
}
