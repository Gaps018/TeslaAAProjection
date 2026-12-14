package com.tesla.aaprojection

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothHeadset
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.automation.ProjectionPreferences
import com.tesla.aaprojection.automation.TeslaBluetoothReceiver
import com.tesla.aaprojection.domain.model.CertificateMetadata
import com.tesla.aaprojection.domain.model.ConnectionMode
import com.tesla.aaprojection.domain.model.NetworkEndpoint
import com.tesla.aaprojection.domain.model.ProjectionState
import com.tesla.aaprojection.domain.model.SyncHealth
import com.tesla.aaprojection.media.H264StreamHub
import com.tesla.aaprojection.media.PcmAudioStreamHub
import com.tesla.aaprojection.server.AcmeCertificateRenewer
import com.tesla.aaprojection.server.CloudflareDdnsClient
import com.tesla.aaprojection.server.DdnsSyncResult
import com.tesla.aaprojection.server.ManagedHubClient
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.server.RelayWireCodec
import com.tesla.aaprojection.server.TlsCertificateManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ManagedHubSyncOutcome(
    val success: Boolean,
    val domain: String? = null,
    val syncedIp: String? = null,
    val certUpdated: Boolean = false
)

/**
 * Application-scoped dependency container so [com.tesla.aaprojection.server.service.ProjectionForegroundService]
 * and [com.tesla.aaprojection.ui.ProjectionViewModel] observe the exact same live stream hub and state.
 */
class AppContainer(initialState: ProjectionState = ProjectionState()) {
    val streamHub: H264StreamHub = H264StreamHub()
    val audioStreamHub: PcmAudioStreamHub = PcmAudioStreamHub()

    private val certRenewMutex = Mutex()
    private val _projectionState = MutableStateFlow(initialState)
    val projectionState: StateFlow<ProjectionState> = _projectionState.asStateFlow()

    fun updateState(transform: (ProjectionState) -> ProjectionState) {
        _projectionState.update(transform)
    }

    suspend fun renewCertificateIfNeeded(
        context: Context,
        ddnsClient: CloudflareDdnsClient,
        renewer: AcmeCertificateRenewer,
        force: Boolean
    ): Result<CertificateMetadata>? = certRenewMutex.withLock {
        val state = _projectionState.value
        val cleanDomain = state.customDomain.trim().trimEnd('.').lowercase()
        val cleanToken = state.cloudflareApiToken.trim()
        val relayHost = RelayWireCodec.normalizeRelayPhoneUri(state.relayServerUrl)?.host?.lowercase()

        if (cleanToken.isEmpty()) {
            if (force) {
                val msg = "Falta el API Token de Cloudflare (Zone:DNS:Edit) para renovar el certificado"
                updateState { it.copy(certRenewalHealth = SyncHealth.WARNING, certRenewalStatus = msg) }
                return@withLock Result.failure(IllegalStateException(msg))
            }
            return@withLock null
        }

        if (CloudflareDdnsClient.normalizeDomain(cleanDomain) == null) {
            if (force) {
                val msg = "El dominio local «$cleanDomain» no es válido para certificado público"
                updateState { it.copy(certRenewalHealth = SyncHealth.WARNING, certRenewalStatus = msg) }
                return@withLock Result.failure(IllegalArgumentException(msg))
            }
            return@withLock null
        }

        if (state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST &&
            relayHost != null &&
            cleanDomain == relayHost
        ) {
            if (force) {
                val msg = "El subdominio local coincide con el del Relay ($relayHost)"
                updateState { it.copy(certRenewalHealth = SyncHealth.WARNING, certRenewalStatus = msg) }
                return@withLock Result.failure(IllegalStateException(msg))
            }
            return@withLock null
        }

        if (!force) {
            if (!state.certAutoRenewEnabled) return@withLock null
            if (!AcmeCertificateRenewer.needsRenewal(state.certificateInfo, cleanDomain)) {
                return@withLock null
            }
            val elapsedSinceLast = System.currentTimeMillis() - ProjectionPreferences.loadLastCertRenewAttemptMs(context)
            if (elapsedSinceLast in 0L until AcmeCertificateRenewer.FAILED_ATTEMPT_COOLDOWN_MS) {
                return@withLock null
            }
        }

        ProjectionPreferences.saveLastCertRenewAttemptMs(context, System.currentTimeMillis())
        updateState {
            it.copy(
                certRenewalHealth = SyncHealth.SYNCING,
                certRenewalStatus = "Renovando certificado Let's Encrypt para $cleanDomain..."
            )
        }

        val result = renewer.renewCertificate(
            context = context,
            domain = cleanDomain,
            cloudflareApiToken = cleanToken,
            configuredZoneId = state.cloudflareZoneId,
            onProgress = { stepMsg ->
                updateState {
                    it.copy(
                        certRenewalHealth = SyncHealth.SYNCING,
                        certRenewalStatus = stepMsg
                    )
                }
            }
        )

        result.onSuccess { meta ->
            ProjectionPreferences.saveLastCertRenewAttemptMs(context, 0L)
            updateState {
                it.copy(
                    certificateInfo = meta,
                    certRenewalHealth = SyncHealth.CONNECTED,
                    certRenewalStatus = "Certificado Let's Encrypt activo (${meta.daysRemaining} días)"
                )
            }
        }.onFailure { err ->
            updateState {
                it.copy(
                    certRenewalHealth = SyncHealth.ERROR,
                    certRenewalStatus = err.message ?: "Error al renovar certificado"
                )
            }
        }
        return@withLock result
    }

    suspend fun syncCarrierDnsRecord(
        context: Context,
        client: CloudflareDdnsClient,
        endpoints: List<NetworkEndpoint>
    ): DdnsSyncResult? {
        val state = _projectionState.value
        if (state.connectionMode == ConnectionMode.HYBRID_LOCAL_FIRST) {
            val relayHost = RelayWireCodec.normalizeRelayPhoneUri(state.relayServerUrl)?.host?.lowercase()
            if (relayHost != null && state.customDomain.trim().lowercase() == relayHost) {
                updateState {
                    it.copy(
                        ddnsHealth = SyncHealth.WARNING,
                        ddnsStatus = "Usa un subdominio distinto al Relay (ej. local.example.com) para no pisar el Worker"
                    )
                }
                return null
            }
        }
        if (state.cloudflareApiToken.isBlank()) {
            updateState {
                it.copy(
                    ddnsHealth = SyncHealth.WARNING,
                    ddnsStatus = "Falta el API Token de Cloudflare (Zone:DNS:Edit)"
                )
            }
            return null
        }

        val carrier = NetworkAddressResolver.findBestCarrierPublicEndpoint(endpoints)
        if (carrier == null) {
            updateState {
                it.copy(
                    ddnsHealth = SyncHealth.WARNING,
                    ddnsStatus = "Sin IP pública móvil: activa 4G/5G (o desactiva Wi-Fi casa)"
                )
            }
            return null
        }

        updateState {
            it.copy(
                ddnsHealth = SyncHealth.SYNCING,
                ddnsStatus = "Sincronizando ${state.customDomain} → ${carrier.ipAddress}..."
            )
        }

        val result = client.syncARecord(
            apiToken = state.cloudflareApiToken,
            domain = state.customDomain,
            targetIp = carrier.ipAddress,
            configuredZoneId = state.cloudflareZoneId
        )

        val discoveredZoneId = result.resolvedZoneId
        val shouldPersistZone = result.success &&
            state.cloudflareZoneId.isBlank() &&
            !discoveredZoneId.isNullOrBlank()
        if (shouldPersistZone) {
            ProjectionPreferences.saveCloudflareZoneId(context, discoveredZoneId!!)
        }

        updateState { current ->
            current.copy(
                cloudflareZoneId = if (shouldPersistZone && current.cloudflareZoneId.isBlank()) {
                    discoveredZoneId!!
                } else {
                    current.cloudflareZoneId
                },
                ddnsHealth = when {
                    !result.success -> SyncHealth.ERROR
                    result.hasConflictingAaaa -> SyncHealth.WARNING
                    else -> SyncHealth.CONNECTED
                },
                ddnsStatus = result.message,
                ddnsSyncedIp = result.syncedIp ?: current.ddnsSyncedIp
            )
        }
        return result
    }

    suspend fun syncManagedHubLocal(
        context: Context,
        hubClient: ManagedHubClient,
        endpoints: List<NetworkEndpoint>
    ): ManagedHubSyncOutcome? {
        val state = _projectionState.value
        val hubUrl = state.relayServerUrl.trim()
        val hubToken = state.relayAuthToken.trim()
        val roomId = state.relayRoomId.trim()
        val roomSecret = state.relayRoomSecret.trim()
        if (hubUrl.isEmpty() || hubToken.isEmpty() || roomId.isEmpty() || roomSecret.isEmpty()) {
            return null
        }

        val carrier = NetworkAddressResolver.findBestCarrierPublicEndpoint(endpoints)
        if (carrier == null) {
            updateState {
                it.copy(
                    ddnsHealth = SyncHealth.WARNING,
                    ddnsStatus = "Sin IP pública móvil: activa 4G/5G (o desactiva Wi-Fi casa)"
                )
            }
            return null
        }

        updateState {
            it.copy(
                ddnsHealth = SyncHealth.SYNCING,
                ddnsStatus = "Sincronizando subdominio local automático (${carrier.ipAddress})..."
            )
        }

        val dnsResult = hubClient.syncLocalDns(
            hubBaseUrl = hubUrl,
            authToken = hubToken,
            roomId = roomId,
            roomSecret = roomSecret,
            carrierIp = carrier.ipAddress
        )

        val assignedDomain = dnsResult.domain?.trim()?.takeIf { it.isNotEmpty() }
        if (!dnsResult.success || assignedDomain == null) {
            updateState {
                it.copy(
                    ddnsHealth = SyncHealth.WARNING,
                    ddnsStatus = dnsResult.message
                )
            }
            return ManagedHubSyncOutcome(success = false)
        }

        ProjectionPreferences.saveCustomDomain(context, assignedDomain)
        val syncedIp = dnsResult.syncedIp ?: carrier.ipAddress
        updateState {
            it.copy(
                customDomain = assignedDomain,
                ddnsHealth = SyncHealth.CONNECTED,
                ddnsSyncedIp = syncedIp,
                ddnsStatus = dnsResult.message
            )
        }

        var certUpdated = false
        val currentCert = _projectionState.value.certificateInfo
        val needsWildcardCert = dnsResult.certAvailable && (
            currentCert == null ||
                !currentCert.isTrustedPublicCert ||
                !currentCert.coversHost(assignedDomain) ||
                currentCert.daysRemaining < AcmeCertificateRenewer.AUTO_RENEW_THRESHOLD_DAYS
            )

        if (needsWildcardCert) {
            updateState {
                it.copy(
                    certRenewalHealth = SyncHealth.SYNCING,
                    certRenewalStatus = "Descargando certificado wildcard del Hub..."
                )
            }
            val certResult = hubClient.fetchWildcardCert(
                hubBaseUrl = hubUrl,
                authToken = hubToken,
                roomId = roomId,
                roomSecret = roomSecret
            )
            certResult.onSuccess { bundle ->
                TlsCertificateManager(context).installPemChainAndKeyPem(
                    fullchainPem = bundle.fullchainPem,
                    privkeyPem = bundle.privkeyPem
                ).onSuccess { meta ->
                    certUpdated = true
                    updateState {
                        it.copy(
                            certificateInfo = meta,
                            certRenewalHealth = SyncHealth.CONNECTED,
                            certRenewalStatus = "Certificado wildcard activo (${meta.daysRemaining} días)"
                        )
                    }
                }.onFailure { err ->
                    updateState {
                        it.copy(
                            certRenewalHealth = SyncHealth.ERROR,
                            certRenewalStatus = err.message ?: "Error al instalar certificado wildcard"
                        )
                    }
                }
            }.onFailure { err ->
                updateState {
                    it.copy(
                        certRenewalHealth = SyncHealth.WARNING,
                        certRenewalStatus = err.message ?: "Certificado wildcard en emisión..."
                    )
                }
            }
        }

        return ManagedHubSyncOutcome(
            success = true,
            domain = assignedDomain,
            syncedIp = syncedIp,
            certUpdated = certUpdated
        )
    }
}

class TeslaProjectionApp : Application() {

    lateinit var container: AppContainer
        private set

    private var bluetoothReceiver: TeslaBluetoothReceiver? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(ProjectionPreferences.loadInitialState(this))
        createProjectionNotificationChannel()
        registerBluetoothAutoStartReceiver()
    }

    private fun registerBluetoothAutoStartReceiver() {
        if (bluetoothReceiver != null) return
        val receiver = TeslaBluetoothReceiver()
        val filter = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        bluetoothReceiver = receiver
    }

    private fun createProjectionNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                PROJECTION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val pairingChannel = NotificationChannel(
                PAIRING_CHANNEL_ID,
                "Solicitudes de acceso de vehículos",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisos para aprobar o rechazar un nuevo navegador del coche"
                setShowBadge(true)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
            manager.createNotificationChannel(pairingChannel)
        }
    }

    companion object {
        const val PROJECTION_CHANNEL_ID = "tesla_projection_service"
        const val PAIRING_CHANNEL_ID = "tesla_pairing_requests"
    }
}
