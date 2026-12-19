package com.speakerflip

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Switches media audio between a connected Bluetooth (A2DP) / wired device
 * and the built-in phone speaker.
 *
 * How it works:
 *  - "Speaker only": disconnects the A2DP profile of every connected
 *    Bluetooth audio device (hidden BluetoothA2dp.disconnect, needs only
 *    BLUETOOTH_CONNECT). Android then automatically routes media to the
 *    phone speaker. Bluetooth stays ON (mouse/keyboard/watch keep working).
 *    Toggling back reconnects A2DP.
 *  - Wired headsets: best-effort reflection into the hidden
 *    AudioManager.setWiredDeviceConnectionState (requires the signature-level
 *    MODIFY_AUDIO_ROUTING permission, so on normal installs this part simply
 *    reports it is not supported without root/Shizuku).
 *
 * No background services, no polling, no wake locks -> power efficient.
 */
object AudioRouter {

    private const val PREFS = "speakerflip"
    private const val KEY_FORCED = "speaker_forced"

    // BluetoothDevice device-class constants (public since API 31, inlined here
    // so the code compiles against any SDK and runs fine on older versions).
    private const val DEVICE_CLASS_UNKNOWN = 0x0000
    private const val DEVICE_CLASS_AUDIO_VIDEO = 0x0004
    private const val DEVICE_CLASS_HEADPHONES = 0x0104
    private const val DEVICE_CLASS_LOUDSPEAKER = 0x0408
    private const val DEVICE_CLASS_TV = 0x0204
    private const val DEVICE_CLASS_WEARABLE = 0x0C04
    private const val DEVICE_CLASS_AUDIO_PLAYER = 0x0804

    // AudioDeviceInfo.TYPE_LE_AUDIO (public since API 33).
    private const val TYPE_LE_AUDIO = 27

    /** BluetoothProfile.A2DP = 2 */
    private const val PROFILE_A2DP = 2

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isSpeakerForced(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FORCED, false)

    /**
     * Applies the desired routing state and returns a human readable result.
     */
    fun apply(context: Context, speakerOnly: Boolean): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // 1) Bluetooth: disconnect / reconnect the A2DP profile.
        val btResult = setBluetoothA2dp(context, speakerOnly)

        // 2) Wired headset: best-effort hidden API (usually needs system perms).
        if (speakerOnly) {
            unplugWiredBestEffort(am)
        }

        prefs(context).edit().putBoolean(KEY_FORCED, speakerOnly).apply()

        return when {
            speakerOnly && btResult -> "Switched to phone speaker"
            speakerOnly -> "Speaker mode set (wired part may need root/Shizuku)"
            btResult -> "Bluetooth audio restored"
            else -> "Nothing to restore"
        }
    }

    /** Returns true if at least one A2DP device was disconnected/reconnected. */
    private fun setBluetoothA2dp(context: Context, disconnect: Boolean): Boolean {
        return try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = manager?.adapter ?: return false
            if (!adapter.isEnabled) return false

            // Hidden @UnsupportedAppUsage class android.bluetooth.BluetoothA2dp.
            // The interface itself is not in the public SDK, so everything on it
            // goes through reflection. getProfileProxy/closeProfileProxy are public.
            val a2dpClass = Class.forName("android.bluetooth.BluetoothA2dp")
            val serviceListenerClass =
                Class.forName("android.bluetooth.BluetoothProfile\$ServiceListener")
            val latch = CountDownLatch(1)
            val result = arrayOfNulls<Any>(1)
            val listener = Proxy.newProxyInstance(
                serviceListenerClass.classLoader,
                arrayOf<Class<*>>(serviceListenerClass)
            ) { _, method, args ->
                if (method.name == "onServiceConnected" && args != null && args.size == 2) {
                    result[0] = args[1]
                }
                latch.countDown()
                null
            }
            // getProfileProxy(Context, ServiceListener, int) is hidden for apps,
            // so it is looked up reflectively - no typed reference to the hidden
            // ServiceListener interface anywhere in this file.
            val getProfileProxy = BluetoothAdapter::class.java.getMethod(
                "getProfileProxy",
                Context::class.java,
                serviceListenerClass,
                Int::class.javaPrimitiveType
            )
            getProfileProxy.invoke(adapter, context, listener, PROFILE_A2DP)
            if (!latch.await(3, TimeUnit.SECONDS)) return false
            val proxy = result[0] ?: return false

            val devices = proxy.javaClass.getMethod("getConnectedDevices")
                .invoke(proxy) as? List<*> ?: emptyList<Any>()

            val method = a2dpClass.getMethod(
                if (disconnect) "disconnect" else "connect",
                BluetoothDevice::class.java
            )

            var any = false
            for (d in devices) {
                val dev = d as? BluetoothDevice ?: continue
                // Only touch audio devices (headsets/speakers); leave input
                // devices (keyboards, mice, gamepads) connected.
                if (!isAudioDevice(dev)) continue
                val ok = method.invoke(proxy, dev) as? Boolean ?: false
                if (ok) any = true
            }

            // Release the proxy reference we acquired (best effort).
            runCatching {
                BluetoothAdapter::class.java
                    .getMethod("closeProfileProxy", Int::class.javaPrimitiveType, a2dpClass)
                    .invoke(adapter, PROFILE_A2DP, proxy)
            }
            any
        } catch (_: Throwable) {
            false
        }
    }

    private fun isAudioDevice(dev: BluetoothDevice): Boolean {
        return try {
            val uuids = dev.uuids
            if (uuids != null && uuids.isNotEmpty()) {
                // Prefer the advertised service UUIDs - works on every Android version.
                uuids.any { u ->
                    val s = u.uuid.toString().uppercase()
                    s.startsWith("0000110A") || // A2DP Sink
                    s.startsWith("0000110B") || // A2DP Source
                    s.startsWith("00001131") || // Headset
                    s.startsWith("00001132")    // Headset (Audio/Video)
                }
            } else {
                // No UUIDs: fall back to the device class.
                val type = dev.type
                type == DEVICE_CLASS_UNKNOWN ||
                    type == DEVICE_CLASS_AUDIO_VIDEO ||
                    type == DEVICE_CLASS_HEADPHONES ||
                    type == DEVICE_CLASS_LOUDSPEAKER ||
                    type == DEVICE_CLASS_TV ||
                    type == DEVICE_CLASS_WEARABLE ||
                    type == DEVICE_CLASS_AUDIO_PLAYER
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** Best effort wired-headset "unplug". Silently no-ops without permissions. */
    private fun unplugWiredBestEffort(am: AudioManager) {
        try {
            // Hidden: setWiredDeviceConnectionState(int device, int state, String addr, String name)
            // Requires signature-level MODIFY_AUDIO_ROUTING, so this only works
            // via Shizuku/root; everywhere else the SecurityException is swallowed.
            val m = AudioManager::class.java.getMethod(
                "setWiredDeviceConnectionState",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java
            )
            val wiredHeadset = 0x40000000 // AudioSystem.DEVICE_OUT_WIRED_HEADSET (API 31+)
            val unplugged = 0x2           // AUDIO_DEVICE_STATE_UNPLUGGED
            m.invoke(am, wiredHeadset, unplugged, "", "speakerflip")
        } catch (_: Throwable) {
            // Expected on non-system apps.
        }
    }

    /** Friendly name of the current primary output device. */
    fun currentOutputLabel(context: Context): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val order = intArrayOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            if (Build.VERSION.SDK_INT >= 33) TYPE_LE_AUDIO else -999,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_DOCK,
            AudioDeviceInfo.TYPE_HDMI
        )
        for (t in order) {
            outputs.firstOrNull { it.type == t }?.let { return describe(it) }
        }
        outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?.let { return "Phone speaker" }
        return outputs.firstOrNull()?.let { describe(it) } ?: "Unknown"
    }

    private fun describe(d: AudioDeviceInfo): String = when (d.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth (A2DP)"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE audio"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headset"
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB audio"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
        else -> "Audio output #${d.id}"
    }
}
