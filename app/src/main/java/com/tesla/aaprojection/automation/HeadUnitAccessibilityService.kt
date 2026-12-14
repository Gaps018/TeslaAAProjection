package com.tesla.aaprojection.automation

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.tesla.aaprojection.TeslaProjectionApp
import com.tesla.aaprojection.server.NetworkAddressResolver
import com.tesla.aaprojection.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Least-privilege AccessibilityService scoped strictly to `com.google.android.projection.gearhead`
 * and `com.android.settings`. Runs a deduplicated sequential queue to start/stop Android Auto's
 * Head Unit Server and toggle the phone's Wi-Fi Hotspot on Tesla connect/disconnect, deferring
 * cleanly until screen unlock (`ACTION_USER_PRESENT`) if locked.
 */
class HeadUnitAccessibilityService : AccessibilityService() {

    private data class QueuedTask(
        val type: AutomationTaskType,
        val returnToApp: Boolean,
        val expiresAtMs: Long
    )

    private data class ActiveExecution(
        val task: QueuedTask,
        var openedSubmenuOrSubscreen: Boolean = false,
        var actedOnTarget: Boolean = false
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val taskQueue = ArrayDeque<QueuedTask>()

    @Volatile
    private var activeExecution: ActiveExecution? = null
    private var stepJob: Job? = null
    private var watchdogJob: Job? = null
    private var fallbackCheckJob: Job? = null
    private var verifyJob: Job? = null
    private var userPresentReceiver: BroadcastReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
        updateAppState(enabled = true)
        registerUnlockReceiver()
        val initial = synchronized(bootstrapLock) {
            val copy = pendingBootstrapQueue.toList()
            pendingBootstrapQueue.clear()
            copy
        }
        if (initial.isNotEmpty()) {
            enqueueBatch(initial)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearAllPendingWork()
        unregisterUnlockReceiver()
        if (activeInstance === this) {
            activeInstance = null
        }
        updateAppState(enabled = false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearAllPendingWork()
        unregisterUnlockReceiver()
        if (activeInstance === this) {
            activeInstance = null
        }
        updateAppState(enabled = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {
        clearAllPendingWork()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val exec = activeExecution ?: return
        if (exec.actedOnTarget) return

        when (exec.task.type) {
            AutomationTaskType.START_AA_HEAD_UNIT ->
                handleAaAccessibilityEvent(exec, HeadUnitAction.START)
            AutomationTaskType.STOP_AA_HEAD_UNIT ->
                handleAaAccessibilityEvent(exec, HeadUnitAction.STOP)
            AutomationTaskType.ENABLE_HOTSPOT ->
                handleHotspotAccessibilityEvent(exec, desiredOn = true)
            AutomationTaskType.DISABLE_HOTSPOT ->
                handleHotspotAccessibilityEvent(exec, desiredOn = false)
        }
    }

    private fun handleAaAccessibilityEvent(exec: ActiveExecution, action: HeadUnitAction) {
        val roots = collectPackageRoots(AA_PACKAGE)
        if (roots.isEmpty()) return

        val nodes = collectTreeNodes(roots)
        val labels = nodes.mapNotNull { n ->
            listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
                .joinToString(" ")
                .trim()
                .takeIf { it.isNotEmpty() }
        }

        when (HeadUnitAutomationMatcher.classifyVisibleMenuLabels(labels, action)) {
            MenuMatchResult.TARGET_FOUND -> {
                val targetNode = nodes.firstOrNull { n ->
                    val combined = listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
                        .joinToString(" ")
                    if (action == HeadUnitAction.START) {
                        HeadUnitAutomationMatcher.isStartHeadUnitLabel(combined)
                    } else {
                        HeadUnitAutomationMatcher.isStopHeadUnitLabel(combined)
                    }
                }
                if (targetNode != null && clickNodeOrAncestor(targetNode)) {
                    exec.actedOnTarget = true
                    fallbackCheckJob?.cancel()
                    scheduleAaVerifyAndFinish(exec, action)
                }
                return
            }

            MenuMatchResult.ALREADY_IN_TARGET_STATE -> {
                exec.actedOnTarget = true
                fallbackCheckJob?.cancel()
                scheduleAlreadyDoneFinish(
                    exec = exec,
                    pkgToLeave = AA_PACKAGE,
                    backSteps = 1,
                    statusText = if (action == HeadUnitAction.START) {
                        "Head Unit AA ya estaba activo"
                    } else {
                        "Head Unit AA ya estaba detenido"
                    }
                )
                return
            }

            MenuMatchResult.NOT_FOUND -> Unit
        }

        if (!exec.openedSubmenuOrSubscreen) {
            val overflowNode = nodes.firstOrNull { n ->
                HeadUnitAutomationMatcher.isOverflowMenuNode(
                    contentDescription = n.contentDescription?.toString(),
                    text = n.text?.toString(),
                    viewId = n.viewIdResourceName
                )
            }
            if (overflowNode != null && clickNodeOrAncestor(overflowNode)) {
                exec.openedSubmenuOrSubscreen = true
                fallbackCheckJob?.cancel()
                fallbackCheckJob = serviceScope.launch {
                    delay(2_400L)
                    if (activeExecution === exec && !exec.actedOnTarget) {
                        finishExecution(
                            exec = exec,
                            pkgToLeave = AA_PACKAGE,
                            backSteps = 1,
                            statusText = "Activa «Ajustes de desarrollador» en Android Auto (pulsa 10 veces Versión)"
                        )
                    }
                }
            }
        }
    }

    private fun handleHotspotAccessibilityEvent(exec: ActiveExecution, desiredOn: Boolean) {
        val roots = collectPackageRoots(SETTINGS_PACKAGE)
        if (roots.isEmpty()) return

        val nodes = collectTreeNodes(roots)
        val switchNode = findHotspotMainSwitchNode(nodes)
        if (switchNode != null) {
            if (switchNode.isChecked == desiredOn) {
                exec.actedOnTarget = true
                fallbackCheckJob?.cancel()
                scheduleAlreadyDoneFinish(
                    exec = exec,
                    pkgToLeave = SETTINGS_PACKAGE,
                    backSteps = if (exec.openedSubmenuOrSubscreen) 2 else 1,
                    statusText = if (desiredOn) {
                        "Hotspot Wi-Fi ya estaba activo"
                    } else {
                        "Hotspot Wi-Fi ya estaba apagado"
                    }
                )
                return
            }

            if (clickNodeOrAncestor(switchNode)) {
                exec.actedOnTarget = true
                fallbackCheckJob?.cancel()
                scheduleHotspotVerifyAndFinish(exec, desiredOn)
            }
            return
        }

        if (!exec.openedSubmenuOrSubscreen) {
            val entryNode = nodes.firstOrNull { node ->
                val combined = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                    .joinToString(" ")
                HeadUnitAutomationMatcher.isHotspotEntryRowLabel(combined)
            }
            if (entryNode != null && clickNodeOrAncestor(entryNode)) {
                exec.openedSubmenuOrSubscreen = true
            }
        }
    }

    private fun findHotspotMainSwitchNode(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        for (node in nodes) {
            if (!node.isCheckable) continue
            val candidateLabels = collectNearbyLabels(node)
            val combinedLabel = candidateLabels.joinToString(" ")
            val combinedIds = listOfNotNull(
                node.viewIdResourceName,
                node.parent?.viewIdResourceName,
                node.parent?.parent?.viewIdResourceName
            ).joinToString(" ")
            if (HeadUnitAutomationMatcher.isHotspotMainToggleNode(combinedLabel, combinedIds)) {
                return node
            }
        }
        return null
    }

    private fun collectNearbyLabels(switchNode: AccessibilityNodeInfo): List<String> {
        val labels = ArrayList<String>(6)
        switchNode.text?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
        switchNode.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }

        val p1 = switchNode.parent
        val p2 = p1?.parent
        listOfNotNull(p1, p2).forEach { container ->
            container.text?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
            container.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
            if (container.childCount in 1..6) {
                for (i in 0 until container.childCount) {
                    val child = container.getChild(i) ?: continue
                    if (child == switchNode) continue
                    child.text?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
                    if (child.childCount in 1..4) {
                        for (j in 0 until child.childCount) {
                            child.getChild(j)?.text?.toString()?.takeIf { it.isNotBlank() }?.let { labels.add(it) }
                        }
                    }
                }
            }
        }
        return labels
    }

    private fun enqueueBatch(requests: List<Pair<AutomationTaskType, Boolean>>) {
        val now = System.currentTimeMillis()
        for ((type, returnToApp) in requests) {
            val opposite = oppositeOf(type)
            taskQueue.removeAll { it.type == opposite || it.type == type }
            if (activeExecution?.task?.type == type) continue
            taskQueue.addLast(
                QueuedTask(
                    type = type,
                    returnToApp = returnToApp,
                    expiresAtMs = now + UNLOCK_TTL_MS
                )
            )
        }
        runNextTask()
    }

    private fun runNextTask() {
        if (activeExecution != null) return
        stepJob?.cancel()
        stepJob = serviceScope.launch {
            while (taskQueue.isNotEmpty()) {
                val now = System.currentTimeMillis()
                val next = taskQueue.firstOrNull() ?: return@launch
                if (now > next.expiresAtMs) {
                    taskQueue.removeFirst()
                    continue
                }

                val alreadyInState = when (next.type) {
                    AutomationTaskType.ENABLE_HOTSPOT -> isWifiHotspotActive(applicationContext)
                    AutomationTaskType.DISABLE_HOTSPOT -> !isWifiHotspotActive(applicationContext)
                    AutomationTaskType.START_AA_HEAD_UNIT -> isAapSessionActiveProvider()
                    AutomationTaskType.STOP_AA_HEAD_UNIT -> false
                }
                if (alreadyInState) {
                    taskQueue.removeFirst()
                    if (next.type == AutomationTaskType.START_AA_HEAD_UNIT) {
                        _isStartingAaHeadUnit.value = false
                        _aaHeadUnitReadySeq.value = _aaHeadUnitReadySeq.value + 1L
                    }
                    updateStatus(
                        when (next.type) {
                            AutomationTaskType.ENABLE_HOTSPOT -> "Hotspot Wi-Fi ya estaba activo"
                            AutomationTaskType.DISABLE_HOTSPOT -> "Hotspot Wi-Fi apagado"
                            AutomationTaskType.START_AA_HEAD_UNIT -> "Head Unit AA ya estaba activo"
                            AutomationTaskType.STOP_AA_HEAD_UNIT -> "Head Unit AA detenido"
                        }
                    )
                    if (taskQueue.isEmpty()) {
                        if (resolveForegroundPackage() in AUTOMATION_PACKAGES) {
                            dismissAutomationWindows(AUTOMATION_PACKAGES)
                        }
                        if (next.returnToApp && resolveForegroundPackage() != packageName) {
                            bringHostAppToFront()
                        }
                    }
                    continue
                }

                if (isDeviceLockedOrScreenOff()) {
                    _isStartingAaHeadUnit.value = false
                    val label = when (next.type) {
                        AutomationTaskType.ENABLE_HOTSPOT -> "encender Hotspot"
                        AutomationTaskType.DISABLE_HOTSPOT -> "apagar Hotspot"
                        AutomationTaskType.START_AA_HEAD_UNIT -> "iniciar Head Unit AA"
                        AutomationTaskType.STOP_AA_HEAD_UNIT -> "detener Head Unit AA"
                    }
                    updateStatus("Móvil bloqueado: pendiente al desbloquear ($label)")
                    return@launch
                }

                taskQueue.removeFirst()
                beginTaskExecution(next)
                return@launch
            }
        }
    }

    private fun beginTaskExecution(task: QueuedTask) {
        watchdogJob?.cancel()
        fallbackCheckJob?.cancel()
        verifyJob?.cancel()

        val exec = ActiveExecution(task = task)
        activeExecution = exec
        if (task.type == AutomationTaskType.START_AA_HEAD_UNIT) {
            _isStartingAaHeadUnit.value = true
        }
        updateStatus(
            when (task.type) {
                AutomationTaskType.ENABLE_HOTSPOT -> "Encendiendo Hotspot Wi-Fi..."
                AutomationTaskType.DISABLE_HOTSPOT -> "Apagando Hotspot Wi-Fi..."
                AutomationTaskType.START_AA_HEAD_UNIT -> "Iniciando servidor Head Unit AA..."
                AutomationTaskType.STOP_AA_HEAD_UNIT -> "Deteniendo servidor Head Unit AA..."
            }
        )

        watchdogJob = serviceScope.launch {
            delay(AUTOMATION_TIMEOUT_MS)
            if (activeExecution === exec) {
                val targetPkg = if (isAaTask(task.type)) AA_PACKAGE else SETTINGS_PACKAGE
                val failMsg = when (task.type) {
                    AutomationTaskType.ENABLE_HOTSPOT -> "No se pudo encender el Hotspot automáticamente"
                    AutomationTaskType.DISABLE_HOTSPOT -> "No se pudo apagar el Hotspot automáticamente"
                    AutomationTaskType.START_AA_HEAD_UNIT -> "No se pudo auto-iniciar Head Unit AA (abre Ajustes de desarrollador)"
                    AutomationTaskType.STOP_AA_HEAD_UNIT -> "No se pudo auto-detener Head Unit AA"
                }
                finishExecution(
                    exec = exec,
                    pkgToLeave = targetPkg,
                    backSteps = if (exec.openedSubmenuOrSubscreen) 2 else 1,
                    statusText = failMsg
                )
            }
        }

        val launched = when (task.type) {
            AutomationTaskType.START_AA_HEAD_UNIT,
            AutomationTaskType.STOP_AA_HEAD_UNIT -> launchAaSettings()

            AutomationTaskType.ENABLE_HOTSPOT,
            AutomationTaskType.DISABLE_HOTSPOT -> launchHotspotSettings()
        }

        if (!launched) {
            watchdogJob?.cancel()
            activeExecution = null
            if (task.type == AutomationTaskType.START_AA_HEAD_UNIT) {
                _isStartingAaHeadUnit.value = false
                _aaHeadUnitReadySeq.value = _aaHeadUnitReadySeq.value + 1L
            }
            updateStatus(
                if (isAaTask(task.type)) {
                    "Android Auto no está instalado o no responde"
                } else {
                    "No se pudo abrir Ajustes de Hotspot Wi-Fi"
                }
            )
            runNextTask()
        }
    }

    private fun launchAaSettings(): Boolean {
        val settingsIntent = Intent(AA_SETTINGS_ACTION).apply {
            setPackage(AA_PACKAGE)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
        }
        return runCatching {
            startActivity(settingsIntent)
            true
        }.getOrElse {
            val fallback = packageManager.getLaunchIntentForPackage(AA_PACKAGE)?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            } ?: return false
            runCatching {
                startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    private fun launchHotspotSettings(): Boolean {
        val directIntent = Intent(ACTION_WIFI_TETHER_SETTINGS).apply {
            setPackage(SETTINGS_PACKAGE)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
        }
        return runCatching {
            startActivity(directIntent)
            true
        }.getOrElse {
            val tetherFallback = Intent(ACTION_TETHER_SETTINGS).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            runCatching {
                startActivity(tetherFallback)
                true
            }.getOrDefault(false)
        }
    }

    private fun scheduleAlreadyDoneFinish(
        exec: ActiveExecution,
        pkgToLeave: String,
        backSteps: Int,
        statusText: String
    ) {
        verifyJob?.cancel()
        if (exec.task.type == AutomationTaskType.START_AA_HEAD_UNIT) {
            _isStartingAaHeadUnit.value = false
            _aaHeadUnitReadySeq.value = _aaHeadUnitReadySeq.value + 1L
        }
        verifyJob = serviceScope.launch {
            finishExecution(exec, pkgToLeave, backSteps, statusText)
        }
    }

    private fun scheduleAaVerifyAndFinish(exec: ActiveExecution, action: HeadUnitAction) {
        verifyJob?.cancel()
        verifyJob = serviceScope.launch {
            if (action == HeadUnitAction.START) {
                repeat(6) {
                    delay(150L)
                    if (isAapSessionActiveProvider()) return@repeat
                }
                _isStartingAaHeadUnit.value = false
                _aaHeadUnitReadySeq.value = _aaHeadUnitReadySeq.value + 1L
                logInfo("AA Head Unit server started; signaling ready")
                finishExecution(
                    exec = exec,
                    pkgToLeave = AA_PACKAGE,
                    backSteps = 1,
                    statusText = "Head Unit AA iniciado automáticamente"
                )
            } else {
                delay(AA_STOP_SETTLE_MS)
                logInfo("AA Head Unit server stopped")
                finishExecution(
                    exec = exec,
                    pkgToLeave = AA_PACKAGE,
                    backSteps = 1,
                    statusText = "Head Unit AA detenido automáticamente"
                )
            }
        }
    }

    private fun scheduleHotspotVerifyAndFinish(exec: ActiveExecution, desiredOn: Boolean) {
        verifyJob?.cancel()
        verifyJob = serviceScope.launch {
            var targetReached = false
            repeat(5) {
                delay(450L)
                val active = isWifiHotspotActive(applicationContext)
                targetReached = active == desiredOn
                if (targetReached) return@repeat
            }
            val msg = when {
                desiredOn && targetReached -> "Hotspot Wi-Fi encendido automáticamente"
                !desiredOn && targetReached -> "Hotspot Wi-Fi apagado automáticamente"
                desiredOn -> "Activado interruptor de Hotspot Wi-Fi"
                else -> "Desactivado interruptor de Hotspot Wi-Fi"
            }
            finishExecution(
                exec = exec,
                pkgToLeave = SETTINGS_PACKAGE,
                backSteps = if (exec.openedSubmenuOrSubscreen) 2 else 1,
                statusText = msg
            )
        }
    }

    private suspend fun finishExecution(
        exec: ActiveExecution,
        pkgToLeave: String,
        backSteps: Int,
        statusText: String
    ) {
        if (activeExecution !== exec) return
        watchdogJob?.cancel()
        fallbackCheckJob?.cancel()
        activeExecution = null
        if (exec.task.type == AutomationTaskType.START_AA_HEAD_UNIT && _isStartingAaHeadUnit.value) {
            _isStartingAaHeadUnit.value = false
            _aaHeadUnitReadySeq.value = _aaHeadUnitReadySeq.value + 1L
        }
        updateStatus(statusText)

        if (taskQueue.isEmpty()) {
            dismissAutomationWindows(
                packagesToDismiss = AUTOMATION_PACKAGES,
                maxSteps = MAX_DISMISS_BACK_STEPS.coerceAtLeast(backSteps)
            )
            if (exec.task.returnToApp) {
                if (resolveForegroundPackage() != packageName) {
                    bringHostAppToFront()
                }
            } else if (resolveForegroundPackage() in AUTOMATION_PACKAGES) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        } else {
            dismissAutomationWindows(
                packagesToDismiss = setOf(pkgToLeave),
                maxSteps = MAX_DISMISS_BACK_STEPS.coerceAtLeast(backSteps)
            )
            delay(120L)
            runNextTask()
        }
    }

    private fun resolveForegroundPackage(): String? {
        val activePkg = rootInActiveWindow?.packageName?.toString()?.takeIf { it.isNotBlank() }
        if (activePkg != null && activePkg != SYSTEM_UI_PACKAGE) {
            return activePkg
        }
        return runCatching {
            windows
                ?.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.sortedByDescending { it.layer }
                ?.firstNotNullOfOrNull { win ->
                    win.root?.packageName?.toString()
                        ?.takeIf { it.isNotBlank() && it != SYSTEM_UI_PACKAGE }
                }
        }.getOrNull() ?: activePkg
    }

    private suspend fun dismissAutomationWindows(
        packagesToDismiss: Set<String>,
        maxSteps: Int = MAX_DISMISS_BACK_STEPS
    ) {
        delay(DISMISS_INITIAL_SETTLE_MS)
        repeat(maxSteps.coerceAtLeast(1)) {
            var fg = resolveForegroundPackage()
            if (fg == null) {
                delay(150L)
                fg = resolveForegroundPackage()
            }
            if (fg == null || fg !in packagesToDismiss) {
                return
            }
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(DISMISS_BACK_STEP_DELAY_MS)
        }
    }

    private fun bringHostAppToFront() {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                }
            )
        }
    }

    private fun collectPackageRoots(pkg: String): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(4)
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() == pkg) {
            out.add(active)
        }
        runCatching {
            windows
                ?.sortedByDescending { it.layer }
                ?.forEach { win ->
                    val root = win.root
                    if (root != null &&
                        root.packageName?.toString() == pkg &&
                        out.none { it == root }
                    ) {
                        out.add(root)
                    }
                }
        }
        return out
    }

    private fun collectTreeNodes(roots: List<AccessibilityNodeInfo>): List<AccessibilityNodeInfo> {
        val queue = ArrayDeque<AccessibilityNodeInfo>(roots)
        val result = ArrayList<AccessibilityNodeInfo>(96)
        while (queue.isNotEmpty() && result.size < MAX_TRAVERSED_NODES) {
            val node = queue.removeFirst()
            result.add(node)
            val count = node.childCount
            for (i in 0 until count) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return result
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        repeat(4) {
            val target = cur ?: return false
            if (target.isClickable && target.isEnabled) {
                return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = target.parent
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun isDeviceLockedOrScreenOff(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return km?.isKeyguardLocked == true || pm?.isInteractive == false
    }

    private fun registerUnlockReceiver() {
        if (userPresentReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_USER_PRESENT) {
                    runNextTask()
                }
            }
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_EXPORTED
        )
        userPresentReceiver = receiver
    }

    private fun unregisterUnlockReceiver() {
        val receiver = userPresentReceiver ?: return
        userPresentReceiver = null
        runCatching { unregisterReceiver(receiver) }
    }

    private fun clearAllPendingWork() {
        stepJob?.cancel()
        watchdogJob?.cancel()
        fallbackCheckJob?.cancel()
        verifyJob?.cancel()
        activeExecution = null
        _isStartingAaHeadUnit.value = false
        taskQueue.clear()
    }

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun updateAppState(enabled: Boolean) {
        val app = application as? TeslaProjectionApp ?: return
        app.container.updateState { it.copy(isAccessibilityServiceEnabled = enabled) }
    }

    private fun updateStatus(statusText: String) {
        val app = application as? TeslaProjectionApp ?: return
        app.container.updateState { it.copy(headUnitAutomationStatus = statusText) }
    }

    companion object {
        const val AA_PACKAGE = "com.google.android.projection.gearhead"
        const val AA_SETTINGS_ACTION = "com.google.android.projection.gearhead.SETTINGS"
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val ACTION_WIFI_TETHER_SETTINGS = "com.android.settings.WIFI_TETHER_SETTINGS"
        const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"

        private const val TAG = "HeadUnitAccessibility"
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private val AUTOMATION_PACKAGES = setOf(AA_PACKAGE, SETTINGS_PACKAGE)
        private const val AUTOMATION_TIMEOUT_MS = 12_000L
        private const val AA_START_SETTLE_MS = 900L
        private const val AA_STOP_SETTLE_MS = 600L
        private const val DISMISS_INITIAL_SETTLE_MS = 180L
        private const val DISMISS_BACK_STEP_DELAY_MS = 280L
        private const val MAX_DISMISS_BACK_STEPS = 4
        private const val UNLOCK_TTL_MS = 15L * 60L * 1000L
        private const val MAX_TRAVERSED_NODES = 600

        private val bootstrapLock = Any()
        @Volatile
        private var activeInstance: HeadUnitAccessibilityService? = null
        private val pendingBootstrapQueue = ArrayList<Pair<AutomationTaskType, Boolean>>(4)

        private val _isStartingAaHeadUnit = MutableStateFlow(false)
        val isStartingAaHeadUnit: StateFlow<Boolean> = _isStartingAaHeadUnit.asStateFlow()

        private val _aaHeadUnitReadySeq = MutableStateFlow(0L)
        val aaHeadUnitReadySeq: StateFlow<Long> = _aaHeadUnitReadySeq.asStateFlow()

        @Volatile
        var isAapSessionActiveProvider: () -> Boolean = { false }

        fun isStartingAaHeadUnitNow(): Boolean = _isStartingAaHeadUnit.value

        fun isServiceEnabled(context: Context): Boolean {
            if (activeInstance != null) return true
            val enabledServices = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            }.getOrNull().orEmpty()
            if (enabledServices.isBlank()) return false
            val component = ComponentName(context, HeadUnitAccessibilityService::class.java)
            val full = component.flattenToString()
            val shortName = component.flattenToShortString()
            return enabledServices.split(':').any { entry ->
                entry.equals(full, ignoreCase = true) || entry.equals(shortName, ignoreCase = true)
            }
        }

        suspend fun isWifiHotspotActive(context: Context): Boolean = withContext(Dispatchers.IO) {
            val reflected = runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val method = wm?.javaClass?.getMethod("isWifiApEnabled")
                method?.invoke(wm) as? Boolean
            }.getOrNull()
            if (reflected == true) return@withContext true
            val ifaceActive = NetworkAddressResolver.isWifiHotspotInterfaceActive()
            if (reflected == false) {
                ifaceActive
            } else {
                ifaceActive
            }
        }

        fun requestStart(context: Context, returnToApp: Boolean = false) {
            enqueueOrBootstrap(context, listOf(AutomationTaskType.START_AA_HEAD_UNIT to returnToApp))
        }

        fun requestStop(context: Context, returnToApp: Boolean = false) {
            enqueueOrBootstrap(context, listOf(AutomationTaskType.STOP_AA_HEAD_UNIT to returnToApp))
        }

        fun requestEnableHotspot(context: Context, returnToApp: Boolean = false) {
            enqueueOrBootstrap(context, listOf(AutomationTaskType.ENABLE_HOTSPOT to returnToApp))
        }

        fun requestDisableHotspot(context: Context, returnToApp: Boolean = false) {
            enqueueOrBootstrap(context, listOf(AutomationTaskType.DISABLE_HOTSPOT to returnToApp))
        }

        fun requestConnectSequence(
            context: Context,
            enableHotspot: Boolean,
            startAaHeadUnit: Boolean,
            returnToApp: Boolean = false
        ) {
            val seq = ArrayList<Pair<AutomationTaskType, Boolean>>(2)
            if (enableHotspot) {
                seq.add(AutomationTaskType.ENABLE_HOTSPOT to (returnToApp && !startAaHeadUnit))
            }
            if (startAaHeadUnit) {
                seq.add(AutomationTaskType.START_AA_HEAD_UNIT to returnToApp)
            }
            if (seq.isNotEmpty()) {
                enqueueOrBootstrap(context, seq)
            }
        }

        fun requestDisconnectSequence(
            context: Context,
            stopAaHeadUnit: Boolean,
            disableHotspot: Boolean,
            returnToApp: Boolean = false
        ) {
            val seq = ArrayList<Pair<AutomationTaskType, Boolean>>(2)
            if (stopAaHeadUnit) {
                seq.add(AutomationTaskType.STOP_AA_HEAD_UNIT to (returnToApp && !disableHotspot))
            }
            if (disableHotspot) {
                seq.add(AutomationTaskType.DISABLE_HOTSPOT to returnToApp)
            }
            if (seq.isNotEmpty()) {
                enqueueOrBootstrap(context, seq)
            }
        }

        private fun enqueueOrBootstrap(
            context: Context,
            requests: List<Pair<AutomationTaskType, Boolean>>
        ) {
            val instance = activeInstance
            if (instance != null) {
                instance.enqueueBatch(requests)
            } else if (isServiceEnabled(context)) {
                synchronized(bootstrapLock) {
                    for ((type, returnToApp) in requests) {
                        val opposite = oppositeOf(type)
                        pendingBootstrapQueue.removeAll { it.first == opposite || it.first == type }
                        pendingBootstrapQueue.add(type to returnToApp)
                    }
                }
            }
        }

        private fun isAaTask(type: AutomationTaskType): Boolean =
            type == AutomationTaskType.START_AA_HEAD_UNIT || type == AutomationTaskType.STOP_AA_HEAD_UNIT

        private fun oppositeOf(type: AutomationTaskType): AutomationTaskType = when (type) {
            AutomationTaskType.ENABLE_HOTSPOT -> AutomationTaskType.DISABLE_HOTSPOT
            AutomationTaskType.DISABLE_HOTSPOT -> AutomationTaskType.ENABLE_HOTSPOT
            AutomationTaskType.START_AA_HEAD_UNIT -> AutomationTaskType.STOP_AA_HEAD_UNIT
            AutomationTaskType.STOP_AA_HEAD_UNIT -> AutomationTaskType.START_AA_HEAD_UNIT
        }
    }
}
