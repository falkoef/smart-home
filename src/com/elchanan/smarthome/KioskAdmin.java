package com.elchanan.smarthome;

import android.app.admin.DeviceAdminReceiver;

/**
 * Only a marker for "device owner" mode. When the tablet is set up with
 * {@code adb shell dpm set-device-owner com.elchanan.smarthome/.KioskAdmin} the app can lock itself
 * to the screen (lock task) with no system gesture to leave. Without it the app falls back to screen pinning.
 */
public class KioskAdmin extends DeviceAdminReceiver {
}
