package com.tesla.aaprojection.automation

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.TeslaProjectionApp
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.VideoSourceMode
import com.tesla.aaprojection.server.service.ProjectionForegroundService
import com.tesla.aaprojection.vpn.TeslaDnsVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class BluetoothTriggerEvent {
    CONNECT,
    DISCONNECT,
    IGNORE
}

/**
 * Tracks active classic Bluetooth audio profiles (`A2DP`, `HEADSET`) per vehicle address
 * so brief profile handovers or partial disconnects don't prematurely tear down projection.
 */
class BluetoothProfileTracker {
    private val lock = Any()
    private val connectedProfiles = HashMap<String, MutableSet<Int>>()

    fun onProfileConnected(deviceKey: String, profileId: Int) {
        synchronized(lock) {
            connectedProfiles.getOrPut(deviceKey) { HashSet(2) }.add(profileId)
        }
    }

    /**
     * Removes [profileId] for [deviceKey].
     * @return `true` when no tracked audio profiles remain connected for [deviceKey].
     */
    fun onProfileDisconnected(deviceKey: String, profileId: Int): Boolean {
        synchronized(lock) {
            val profiles = connectedProfiles[deviceKey] ?: return true
            profiles.remove(profileId)
            if (profiles.isEmpty()) {
                connectedProfiles.remove(deviceKey)
                return true
            }
            return false
        }
    }

    fun hasActiveProfile(deviceKey: String): Boolean {
        synchronized(lock) {
            return connectedProfiles[deviceKey]?.isNotEmpty() == true
        }
    }

    fun clear() {
        synchronized(lock) {
            connectedProfiles.clear()
        }
    }
}

/**
 * Monitors Classic Bluetooth audio profile events (`A2DP`, `HFP`) — explicitly ignoring BLE
 * Phone Key / `ACL_CONNECTED` broadcasts — and waits 2.5 seconds to confirm the phone remains
 * actively connected to the car before starting projection.
 */
class TeslaBluetoothReceiver : BroadcastReceiver() {

    private data class InspectedBluetoothDevice(
        val name: String?,
        val address: String?,
        val isCarAudioClass: Boolean,
        val deviceType: Int
    )

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return

        if (action == Intent.ACTION_BOOT_COMPLETED) {
            // App process initialized; ProjectionPreferences already loaded by Application.
            return
        }

        val profileId = when (action) {
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> BluetoothProfile.A2DP
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> BluetoothProfile.HEADSET
            else -> return
        }

        val stateConfig = ProjectionPreferences.loadInitialState(context)
        if (!stateConfig.autoStartOnBluetooth && !stateConfig.autoStopOnBluetoothDisconnect) {
            return
        }

        val device: BluetoothDevice? = extractBluetoothDevice(intent)
        val inspected = inspectDeviceSafely(context, device)
        val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)

        val triggerEvent = classifyBluetoothEvent(
            action = action,
            profileState = profileState,
            deviceType = inspected.deviceType
        )
        if (triggerEvent == BluetoothTriggerEvent.IGNORE) return

        val matches = shouldTriggerForBluetoothDevice(
            deviceName = inspected.name,
            deviceAddress = inspected.address,
            isCarOrAudioClass = inspected.isCarAudioClass,
            configuredFilter = stateConfig.targetBluetoothFilter
        )
        if (!matches) return

        val appContext = context.applicationContext
        val app = appContext as? TeslaProjectionApp
        val deviceKey = (inspected.address ?: inspected.name ?: "tesla").uppercase()

        if (triggerEvent == BluetoothTriggerEvent.CONNECT) {
            profileTracker.onProfileConnected(deviceKey, profileId)
            if (!stateConfig.autoStartOnBluetooth) return

            val currentState = app?.container?.projectionState?.value ?: stateConfig
            if (currentState.isRunning || currentState.isStarting) return

            scheduleConfirmedAutoStart(
                appContext = appContext,
                app = app,
                deviceKey = deviceKey,
                deviceName = inspected.name,
                pendingResult = goAsync()
            )
        } else {
            cancelPendingConnect(deviceKey)
            val allProfilesDisconnected = profileTracker.onProfileDisconnected(deviceKey, profileId)
            if (!allProfilesDisconnected || !stateConfig.autoStopOnBluetoothDisconnect) return

            val currentState = app?.container?.projectionState?.value
            if (currentState?.isRunning == true || currentState?.isStarting == true) {
                runCatching { ProjectionForegroundService.stop(appContext) }
            } else if ((stateConfig.autoManageAaHeadUnit || stateConfig.autoManageHotspot) &&
                HeadUnitAccessibilityService.isServiceEnabled(appContext)
            ) {
                runCatching {
                    HeadUnitAccessibilityService.requestDisconnectSequence(
                        context = appContext,
                        stopAaHeadUnit = stateConfig.autoManageAaHeadUnit,
                        disableHotspot = stateConfig.autoManageHotspot
                    )
                }
            }
            if (currentState?.isVpnActive == true) {
                runCatching { TeslaDnsVpnService.stop(appContext) }
            }
        }
    }

    private fun scheduleConfirmedAutoStart(
        appContext: Context,
        app: TeslaProjectionApp?,
        deviceKey: String,
        deviceName: String?,
        pendingResult: PendingResult
    ) {
        val finished = AtomicBoolean(false)
        fun finishSafely() {
            if (finished.compareAndSet(false, true)) {
                runCatching { pendingResult.finish() }
            }
        }

        val job = synchronized(pendingLock) {
            pendingConnectJob?.cancel()
            pendingConnectFinish?.invoke()
            pendingConnectDeviceKey = deviceKey
            pendingConnectFinish = ::finishSafely

            receiverScope.launch {
                try {
                    app?.container?.updateState {
                        it.copy(
                            aapConnectionStatus = "Confirmando audio Bluetooth (${deviceName ?: "Tesla"})..."
                        )
                    }
                    delay(BT_CONNECT_CONFIRM_DELAY_MS)

                    val stillTracked = profileTracker.hasActiveProfile(deviceKey)
                    val stillSystemConnected = isAnyAudioProfileSystemConnected(appContext)
                    val latestPrefs = ProjectionPreferences.loadInitialState(appContext)
                    val latestState = app?.container?.projectionState?.value ?: latestPrefs

                    if (!stillTracked || !stillSystemConnected) {
                        logInfo("Skipping auto-start for $deviceKey: BT audio profile dropped during confirmation window")
                        return@launch
                    }
                    if (!latestPrefs.autoStartOnBluetooth || latestState.isRunning || latestState.isStarting) {
                        return@launch
                    }

                    app?.container?.updateState {
                        it.copy(
                            videoSourceMode = VideoSourceMode.ANDROID_AUTO_AAP,
                            aapConnectionStatus = "Auto-inicio por Audio Bluetooth (${deviceName ?: "Tesla"})..."
                        )
                    }
                    ProjectionPreferences.saveVideoSourceMode(appContext, VideoSourceMode.ANDROID_AUTO_AAP)

                    runCatching {
                        ProjectionForegroundService.start(
                            context = appContext,
                            fromUi = false,
                            launchedByBluetooth = true
                        )
                    }.onFailure { err ->
                        app?.container?.updateState {
                            it.copy(lastError = "Auto-inicio Bluetooth falló: ${err.message}")
                        }
                    }

                    if (latestPrefs.connectionMode == ConnectionMode.LEGACY_VPN_TUNNEL &&
                        latestPrefs.autoStartVpnWithProjection &&
                        VpnService.prepare(appContext) == null
                    ) {
                        runCatching {
                            TeslaDnsVpnService.start(
                                context = appContext,
                                virtualIp = latestPrefs.virtualTunnelIp
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } finally {
                    synchronized(pendingLock) {
                        if (pendingConnectFinish === ::finishSafely) {
                            pendingConnectDeviceKey = null
                            pendingConnectFinish = null
                            pendingConnectJob = null
                        }
                    }
                    finishSafely()
                }
            }
        }
        synchronized(pendingLock) {
            if (pendingConnectFinish === ::finishSafely) {
                pendingConnectJob = job
            }
        }
    }

    private fun cancelPendingConnect(deviceKey: String) {
        synchronized(pendingLock) {
            if (pendingConnectDeviceKey == null || pendingConnectDeviceKey == deviceKey) {
                pendingConnectJob?.cancel()
                pendingConnectJob = null
                pendingConnectDeviceKey = null
                pendingConnectFinish?.invoke()
                pendingConnectFinish = null
            }
        }
    }

    private fun isAnyAudioProfileSystemConnected(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return runCatching {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return@runCatching true
            adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
                adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
        }.getOrDefault(true)
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    private fun inspectDeviceSafely(
        context: Context,
        device: BluetoothDevice?
    ): InspectedBluetoothDevice {
        if (device == null) {
            return InspectedBluetoothDevice(
                name = null,
                address = null,
                isCarAudioClass = false,
                deviceType = BluetoothDevice.DEVICE_TYPE_UNKNOWN
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return InspectedBluetoothDevice(
                name = null,
                address = null,
                isCarAudioClass = false,
                deviceType = BluetoothDevice.DEVICE_TYPE_UNKNOWN
            )
        }
        val name = runCatching { device.name }.getOrNull()
        val address = runCatching { device.address }.getOrNull()
        val deviceClass = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
        // Only treat dedicated car/handsfree Bluetooth classes as vehicle audio in Auto mode.
        val isCarAudio = isStrictCarAudioDeviceClass(deviceClass)
        val deviceType = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
        return InspectedBluetoothDevice(
            name = name,
            address = address,
            isCarAudioClass = isCarAudio,
            deviceType = deviceType
        )
    }

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    companion object {
        private const val TAG = "TeslaBluetoothReceiver"
        const val BT_CONNECT_CONFIRM_DELAY_MS = 2_500L

        private val teslaNameKeywords = listOf(
            "tesla",
            "model 3",
            "model y",
            "model s",
            "model x",
            "cybertruck"
        )

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val profileTracker = BluetoothProfileTracker()
        private val pendingLock = Any()
        private var pendingConnectJob: Job? = null
        private var pendingConnectDeviceKey: String? = null
        private var pendingConnectFinish: (() -> Unit)? = null

        fun isStrictCarAudioDeviceClass(deviceClass: Int?): Boolean =
            deviceClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                deviceClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE

        fun isTeslaDeviceName(deviceName: String?): Boolean {
            if (deviceName.isNullOrBlank()) return false
            return teslaNameKeywords.any { keyword -> deviceName.contains(keyword, ignoreCase = true) }
        }

        fun classifyBluetoothEvent(
            action: String?,
            profileState: Int,
            deviceType: Int
        ): BluetoothTriggerEvent {
            if (deviceType == BluetoothDevice.DEVICE_TYPE_LE) {
                return BluetoothTriggerEvent.IGNORE
            }
            val isAudioProfileAction = action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED ||
                action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED
            if (!isAudioProfileAction) {
                return BluetoothTriggerEvent.IGNORE
            }
            return when (profileState) {
                BluetoothProfile.STATE_CONNECTED -> BluetoothTriggerEvent.CONNECT
                BluetoothProfile.STATE_DISCONNECTED -> BluetoothTriggerEvent.DISCONNECT
                else -> BluetoothTriggerEvent.IGNORE
            }
        }

        fun shouldTriggerForBluetoothDevice(
            deviceName: String?,
            deviceAddress: String?,
            isCarOrAudioClass: Boolean,
            configuredFilter: String
        ): Boolean {
            val trimmedFilter = configuredFilter.trim()
            if (trimmedFilter.isNotEmpty()) {
                val nameMatch = deviceName?.contains(trimmedFilter, ignoreCase = true) == true
                val addrMatch = deviceAddress?.contains(trimmedFilter, ignoreCase = true) == true
                return nameMatch || addrMatch
            }
            return isTeslaDeviceName(deviceName) || isCarOrAudioClass
        }
    }
}
