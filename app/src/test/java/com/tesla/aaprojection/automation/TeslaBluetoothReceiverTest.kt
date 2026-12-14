package com.tesla.aaprojection.automation

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import com.tesla.aaprojection.server.service.ProjectionForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeslaBluetoothReceiverTest {

    @Test
    fun classifyBluetoothEvent_ignoresAclBroadcasts() {
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothDevice.ACTION_ACL_CONNECTED,
                profileState = BluetoothProfile.STATE_CONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_CLASSIC
            )
        )
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothDevice.ACTION_ACL_DISCONNECTED,
                profileState = BluetoothProfile.STATE_DISCONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_LE
            )
        )
    }

    @Test
    fun classifyBluetoothEvent_ignoresBleDevicesEvenOnProfileActions() {
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_CONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_LE
            )
        )
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_DISCONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_LE
            )
        )
    }

    @Test
    fun classifyBluetoothEvent_mapsClassicAudioProfilesCorrectly() {
        assertEquals(
            BluetoothTriggerEvent.CONNECT,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_CONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_CLASSIC
            )
        )
        assertEquals(
            BluetoothTriggerEvent.CONNECT,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_CONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_DUAL
            )
        )
        assertEquals(
            BluetoothTriggerEvent.DISCONNECT,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_DISCONNECTED,
                deviceType = BluetoothDevice.DEVICE_TYPE_UNKNOWN
            )
        )
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_CONNECTING,
                deviceType = BluetoothDevice.DEVICE_TYPE_CLASSIC
            )
        )
        assertEquals(
            BluetoothTriggerEvent.IGNORE,
            TeslaBluetoothReceiver.classifyBluetoothEvent(
                action = BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                profileState = BluetoothProfile.STATE_DISCONNECTING,
                deviceType = BluetoothDevice.DEVICE_TYPE_CLASSIC
            )
        )
    }

    @Test
    fun bluetoothProfileTracker_tracksProfilesIndependentlyPerDevice() {
        val tracker = BluetoothProfileTracker()
        val teslaCar = "11:22:33:44:55:66"
        val otherDevice = "AA:BB:CC:DD:EE:FF"

        tracker.onProfileConnected(teslaCar, BluetoothProfile.A2DP)
        tracker.onProfileConnected(teslaCar, BluetoothProfile.HEADSET)
        tracker.onProfileConnected(otherDevice, BluetoothProfile.A2DP)

        assertTrue(tracker.hasActiveProfile(teslaCar))
        assertTrue(tracker.hasActiveProfile(otherDevice))

        // Only A2DP disconnected on Tesla -> HFP still active, do not treat car as disconnected
        assertFalse(tracker.onProfileDisconnected(teslaCar, BluetoothProfile.A2DP))
        assertTrue(tracker.hasActiveProfile(teslaCar))

        // Last active profile (HEADSET) disconnects -> car is fully disconnected
        assertTrue(tracker.onProfileDisconnected(teslaCar, BluetoothProfile.HEADSET))
        assertFalse(tracker.hasActiveProfile(teslaCar))

        // Other device remains unaffected
        assertTrue(tracker.hasActiveProfile(otherDevice))
        assertTrue(tracker.onProfileDisconnected(otherDevice, BluetoothProfile.A2DP))
        assertFalse(tracker.hasActiveProfile(otherDevice))
    }

    @Test
    fun shouldTriggerIdleAutoStop_requiresBluetoothStartRunningZeroClientsAndNeverConnected() {
        assertTrue(
            ProjectionForegroundService.shouldTriggerIdleAutoStop(
                startedByBluetooth = true,
                isRunning = true,
                activeBrowserClients = 0,
                hasEverHadBrowserClient = false
            )
        )
        assertFalse(
            ProjectionForegroundService.shouldTriggerIdleAutoStop(
                startedByBluetooth = false,
                isRunning = true,
                activeBrowserClients = 0,
                hasEverHadBrowserClient = false
            )
        )
        assertFalse(
            ProjectionForegroundService.shouldTriggerIdleAutoStop(
                startedByBluetooth = true,
                isRunning = false,
                activeBrowserClients = 0,
                hasEverHadBrowserClient = false
            )
        )
        assertFalse(
            ProjectionForegroundService.shouldTriggerIdleAutoStop(
                startedByBluetooth = true,
                isRunning = true,
                activeBrowserClients = 1,
                hasEverHadBrowserClient = false
            )
        )
        assertFalse(
            ProjectionForegroundService.shouldTriggerIdleAutoStop(
                startedByBluetooth = true,
                isRunning = true,
                activeBrowserClients = 0,
                hasEverHadBrowserClient = true
            )
        )
    }

    @Test
    fun isStrictCarAudioDeviceClass_acceptsOnlyCarAndHandsfreeClasses() {
        assertTrue(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO))
        assertTrue(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE))

        assertFalse(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES))
        assertFalse(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET))
        assertFalse(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER))
        assertFalse(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO))
        assertFalse(TeslaBluetoothReceiver.isStrictCarAudioDeviceClass(null))
    }

    @Test
    fun shouldTriggerForBluetoothDevice_ignoresEarbudsAndSpeakersInAutoMode() {
        assertFalse(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Pixel Buds Pro",
                deviceAddress = "11:22:33:44:55:66",
                isCarOrAudioClass = false,
                configuredFilter = ""
            )
        )
        assertFalse(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "JBL Flip 6",
                deviceAddress = "AA:BB:CC:DD:EE:FF",
                isCarOrAudioClass = false,
                configuredFilter = ""
            )
        )
        assertTrue(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Tesla Model Y",
                deviceAddress = "11:22:33:44:55:66",
                isCarOrAudioClass = false,
                configuredFilter = ""
            )
        )
        assertTrue(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Mi Coche BT",
                deviceAddress = "11:22:33:44:55:66",
                isCarOrAudioClass = true,
                configuredFilter = ""
            )
        )
        assertFalse(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Tesla Model 3",
                deviceAddress = "11:22:33:44:55:66",
                isCarOrAudioClass = true,
                configuredFilter = "Model Y"
            )
        )
        assertTrue(
            TeslaBluetoothReceiver.shouldTriggerForBluetoothDevice(
                deviceName = "Model Y",
                deviceAddress = "11:22:33:44:55:66",
                isCarOrAudioClass = true,
                configuredFilter = "Model Y"
            )
        )
    }
}
