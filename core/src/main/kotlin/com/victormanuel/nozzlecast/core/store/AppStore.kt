package com.victormanuel.nozzlecast.core.store

import com.victormanuel.nozzlecast.core.model.BambuddyMapper
import com.victormanuel.nozzlecast.core.model.MockData
import com.victormanuel.nozzlecast.core.model.Printer
import com.victormanuel.nozzlecast.core.model.PrinterExtras
import com.victormanuel.nozzlecast.core.model.SmartPlugPair
import com.victormanuel.nozzlecast.core.model.Spool
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.BambuddyAssignmentDto
import com.victormanuel.nozzlecast.core.network.BambuddyMaintenanceSummaryDto
import com.victormanuel.nozzlecast.core.network.BambuddyObicoStatusDto
import com.victormanuel.nozzlecast.core.network.BambuddyStatusDto
import com.victormanuel.nozzlecast.core.network.InventoryBackend
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.network.RelayCoverClient
import com.victormanuel.nozzlecast.core.storage.BambuddyConfigStore
import com.victormanuel.nozzlecast.core.storage.RelayConfig
import com.victormanuel.nozzlecast.core.storage.RelayConfigStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

sealed interface ConnectionStatus {
    data object NotConfigured : ConnectionStatus
    data object Connecting : ConnectionStatus
    data class Connected(
        val username: String,
        val permissions: Set<String> = emptySet(),
    ) : ConnectionStatus

    data class Error(val message: String) : ConnectionStatus
}

data class AppState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.NotConfigured,
    val printers: List<Printer> = emptyList(),
    val spools: List<Spool> = emptyList(),
    val archivedSpools: List<Spool> = emptyList(),
    val isShowingDemoData: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastRefreshedAt: Instant? = null,
    val inventoryBackend: InventoryBackend = InventoryBackend.BUILT_IN,
    val relayConfigured: Boolean = false,
    val relayAlertsDelivery: RelayAlertClient.Delivery? = null,
    val coverImages: Map<String, ByteArray> = emptyMap(),
    val actionError: String? = null,
)

class AppStore(
    val bambuddyConfigStore: BambuddyConfigStore,
    val relayConfigStore: RelayConfigStore,
    private val bambuddyClientFactory: (baseUrl: String, apiKey: String, backend: InventoryBackend) -> BambuddyApiClient =
        { baseUrl, apiKey, backend ->
            BambuddyApiClient(baseUrl = baseUrl, apiKey = apiKey, inventory = backend)
        },
    private val relayCoverClient: RelayCoverClient = RelayCoverClient(),
    private val relayAlertClient: RelayAlertClient = RelayAlertClient(),
) {
    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val refreshMutex = Mutex()
    private val cacheMutex = Mutex()

    private var serverCacheKey: String? = null
    private var colorCatalog: Map<String, String> = emptyMap()
    private var locationNames: Map<Int, String> = emptyMap()
    private var lowStockThreshold: Double = 20.0
    private var coverJobKeys: Map<String, String> = emptyMap()

    suspend fun initialize() {
        val bambuddy = bambuddyConfigStore.load()
        val relay = relayConfigStore.load()
        _state.update { it.copy(relayConfigured = relay.isConfigured) }

        if (bambuddy.isConfigured) {
            _state.update { it.copy(connectionStatus = ConnectionStatus.Connecting) }
            refresh()
        } else if (!bambuddy.storageWasUnavailable) {
            loadMockData()
        }
    }

    suspend fun onForeground() {
        val wasBambuddyUnavailable = bambuddyConfigStore.state.value.storageWasUnavailable
        val wasRelayUnavailable = relayConfigStore.state.value.storageWasUnavailable
        val bambuddy = bambuddyConfigStore.reloadIfStorageWasUnavailable()
        val relay = relayConfigStore.reloadIfStorageWasUnavailable()

        _state.update { it.copy(relayConfigured = relay.isConfigured) }

        if (wasBambuddyUnavailable && bambuddy.isConfigured) {
            refresh()
        } else if (wasRelayUnavailable && relay.isConfigured && bambuddy.isConfigured) {
            refreshRelayStatus(relay.config)
        }
    }

    fun loadMockData() {
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.NotConfigured,
                printers = MockData.makePrinters(),
                spools = MockData.makeSpools(),
                archivedSpools = emptyList(),
                isShowingDemoData = true,
                isRefreshing = false,
                coverImages = emptyMap(),
                actionError = null,
            )
        }
        coverJobKeys = emptyMap()
    }

    fun clearActionError() {
        _state.update { it.copy(actionError = null) }
    }

    suspend fun testAndSaveBambuddy(serverUrl: String, apiKey: String): Result<String> {
        val normalized = BambuddyConfigStore.normalizedServerUrl(serverUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid http:// or https:// server URL."))
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter an API key."))
        }

        return try {
            val probe = bambuddyClientFactory(normalized, trimmedKey, InventoryBackend.BUILT_IN)
            val me = probe.me()
            if (!bambuddyConfigStore.save(serverUrl.trim(), trimmedKey)) {
                return Result.failure(IllegalStateException("Couldn't save server credentials to encrypted storage."))
            }
            _state.update {
                it.copy(
                    connectionStatus = ConnectionStatus.Connected(
                        username = me.username,
                        permissions = me.permissions.toSet(),
                    ),
                    isShowingDemoData = false,
                )
            }
            refresh()
            Result.success(me.username)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun disconnectBambuddy() {
        bambuddyConfigStore.clear()
        resetServerCaches()
        loadMockData()
    }

    suspend fun saveRelay(urlString: String, authSecret: String): Result<RelayConfig> {
        return try {
            val saved = relayConfigStore.save(urlString, authSecret)
            _state.update { it.copy(relayConfigured = true) }
            refreshRelayStatus(saved)
            if (bambuddyConfigStore.state.value.isConfigured) {
                refresh()
            }
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun disconnectRelay() {
        relayConfigStore.clear()
        _state.update {
            it.copy(
                relayConfigured = false,
                relayAlertsDelivery = null,
            )
        }
    }

    suspend fun refresh() = refreshMutex.withLock {
        val cfg = bambuddyConfigStore.state.value
        val baseUrl = cfg.normalizedServerUrl
        val apiKey = cfg.apiKey.trim()
        if (baseUrl == null || apiKey.isEmpty()) {
            loadMockData()
            return
        }

        val serverKey = "$baseUrl|$apiKey"
        cacheMutex.withLock {
            if (serverCacheKey != serverKey) {
                serverCacheKey = serverKey
                colorCatalog = emptyMap()
                locationNames = emptyMap()
                lowStockThreshold = 20.0
                coverJobKeys = emptyMap()
            }
        }

        val relayConfig = relayConfigStore.state.value.config
        _state.update {
            it.copy(
                isRefreshing = true,
                relayConfigured = relayConfig != null,
            )
        }

        try {
            val probeClient = bambuddyClientFactory(baseUrl, apiKey, _state.value.inventoryBackend)

            val (me, printerDtos, checkedBackend, obico, relayDelivery) = coroutineScope {
                val meDeferred = async { probeClient.me() }
                val printersDeferred = async { probeClient.printers() }
                val backendDeferred = async { probeClient.inventoryBackend() }
                val obicoDeferred = async { runCatching { probeClient.obicoStatus() }.getOrNull() }
                val relayDeliveryDeferred = async {
                    if (relayConfig != null) relayAlertClient.delivery(relayConfig) else null
                }
                Quintuple(
                    meDeferred.await(),
                    printersDeferred.await(),
                    backendDeferred.await(),
                    obicoDeferred.await(),
                    relayDeliveryDeferred.await(),
                )
            }

            val backend = checkedBackend ?: _state.value.inventoryBackend
            val client = bambuddyClientFactory(baseUrl, apiKey, backend)

            val (spoolDtos, assignmentDtos, fetchedLocations, fetchedCatalog, fetchedThreshold) = coroutineScope {
                val spoolsDeferred = async { runCatching { client.spools(includeArchived = true) }.getOrNull() }
                val assignmentsDeferred = async { runCatching { client.assignments() }.getOrNull() }
                val locationsDeferred = async { runCatching { client.locations() }.getOrNull() }
                val catalogDeferred = async {
                    if (colorCatalog.isEmpty()) runCatching { client.colorCatalogMap() }.getOrNull() else null
                }
                val thresholdDeferred = async { runCatching { client.lowStockThreshold() }.getOrNull() }
                Quintuple(
                    spoolsDeferred.await(),
                    assignmentsDeferred.await(),
                    locationsDeferred.await(),
                    catalogDeferred.await(),
                    thresholdDeferred.await(),
                )
            }

            cacheMutex.withLock {
                if (fetchedLocations != null) {
                    locationNames = fetchedLocations.associate { it.id to it.name }
                }
                if (fetchedCatalog != null) {
                    colorCatalog = fetchedCatalog
                }
                if (fetchedThreshold != null) {
                    lowStockThreshold = fetchedThreshold
                }
            }

            val extrasByPrinterId = coroutineScope {
                printerDtos.map { dto ->
                    async {
                        val statusDeferred = async { runCatching { client.status(dto.id) }.getOrNull() }
                        val maintDeferred = async { runCatching { client.maintenanceSummary(dto.id) }.getOrNull() }
                        val plugDeferred = async {
                            runCatching {
                                val summary = client.smartPlug(dto.id) ?: return@runCatching null
                                val plugStatus = client.smartPlugStatus(summary.id)
                                SmartPlugPair(summary, plugStatus)
                            }.getOrNull()
                        }
                        dto.id to PrinterExtras(
                            status = statusDeferred.await(),
                            maintenance = maintDeferred.await(),
                            smartPlug = plugDeferred.await(),
                        )
                    }
                }.awaitAll().toMap()
            }

            val assignmentsList = assignmentDtos.orEmpty()
            val assignmentsByPrinterSlot = assignmentsList.associateBy {
                "${it.printerId}-${it.amsId}-${it.trayId}"
            }
            val assignmentsBySpoolId = assignmentsList.associateBy { it.spoolId }

            val printers = printerDtos.map { dto ->
                BambuddyMapper.mapPrinter(
                    dto = dto,
                    extras = extrasByPrinterId[dto.id] ?: PrinterExtras(),
                    obico = obico,
                    assignmentsByPrinterSlot = assignmentsByPrinterSlot,
                )
            }

            val allSpools = spoolDtos.orEmpty().map { dto ->
                BambuddyMapper.mapSpool(
                    dto = dto,
                    assignment = assignmentsBySpoolId[dto.id],
                    locationNames = locationNames,
                    colorCatalog = colorCatalog,
                    lowStockThreshold = lowStockThreshold,
                    backend = backend,
                )
            }
            val activeSpools = allSpools.filter { !it.isArchived }
            val archived = allSpools.filter { it.isArchived }

            val updatedCovers = fetchPrinterCovers(
                printers = printers,
                client = client,
                relayConfig = relayConfig,
            )

            _state.update {
                it.copy(
                    connectionStatus = ConnectionStatus.Connected(
                        username = me.username,
                        permissions = me.permissions.toSet(),
                    ),
                    printers = printers,
                    spools = activeSpools,
                    archivedSpools = archived,
                    isShowingDemoData = false,
                    isRefreshing = false,
                    lastRefreshedAt = Instant.now(),
                    inventoryBackend = backend,
                    relayAlertsDelivery = relayDelivery ?: it.relayAlertsDelivery,
                    coverImages = updatedCovers,
                    actionError = null,
                )
            }
        } catch (e: CancellationException) {
            _state.update { it.copy(isRefreshing = false) }
            throw e
        } catch (e: Throwable) {
            _state.update {
                it.copy(
                    connectionStatus = ConnectionStatus.Error(e.message ?: "Connection failed"),
                    isRefreshing = false,
                )
            }
        }
    }

    private suspend fun fetchPrinterCovers(
        printers: List<Printer>,
        client: BambuddyApiClient,
        relayConfig: RelayConfig?,
    ): Map<String, ByteArray> {
        val currentCovers = _state.value.coverImages.toMutableMap()
        val nextJobKeys = coverJobKeys.toMutableMap()

        val fetched = coroutineScope {
            printers.map { printer ->
                async {
                    val jobName = printer.jobFileName
                    if (jobName == null) {
                        return@async printer.id to Pair<String?, ByteArray?>(null, null)
                    }
                    val cacheKey = "${printer.id}|$jobName|${relayConfig?.url.orEmpty()}"
                    if (nextJobKeys[printer.id] == cacheKey && currentCovers.containsKey(printer.id)) {
                        return@async printer.id to Pair(cacheKey, currentCovers[printer.id])
                    }
                    val bytes = fetchCoverBytes(printer, client, relayConfig)
                    printer.id to Pair(if (bytes != null) cacheKey else null, bytes)
                }
            }.awaitAll()
        }

        for ((printerId, result) in fetched) {
            val (key, bytes) = result
            if (bytes != null && key != null) {
                currentCovers[printerId] = bytes
                nextJobKeys[printerId] = key
            } else if (key == null) {
                currentCovers.remove(printerId)
                nextJobKeys.remove(printerId)
            }
        }
        coverJobKeys = nextJobKeys
        return currentCovers
    }

    private suspend fun fetchCoverBytes(
        printer: Printer,
        client: BambuddyApiClient,
        relayConfig: RelayConfig?,
    ): ByteArray? {
        if (relayConfig != null) {
            when (val display = relayCoverClient.displayCoverImageData(relayConfig, printer.name, 480, 480)) {
                is RelayCoverClient.DisplayCover.Image -> return display.bytes
                RelayCoverClient.DisplayCover.Unsupported -> {
                    relayCoverClient.coverImageData(relayConfig, printer.name, 480)?.let { return it }
                }

                RelayCoverClient.DisplayCover.Unavailable -> Unit
            }
        }
        val bbId = bambuddyPrinterId(printer.id) ?: return null
        return runCatching { client.coverImageData(bbId) }.getOrNull()
    }

    private suspend fun refreshRelayStatus(config: RelayConfig?) {
        val delivery = if (config != null) relayAlertClient.delivery(config) else null
        _state.update { it.copy(relayAlertsDelivery = delivery) }
    }

    suspend fun liveStreamUrl(printerId: String): String? {
        val cfg = bambuddyConfigStore.state.value
        val baseUrl = cfg.normalizedServerUrl ?: return null
        val apiKey = cfg.apiKey.trim().takeIf { it.isNotEmpty() } ?: return null
        val bbId = bambuddyPrinterId(printerId) ?: return null

        val client = bambuddyClientFactory(baseUrl, apiKey, _state.value.inventoryBackend)
        return try {
            val token = client.cameraStreamToken()
            client.cameraStreamUrl(bbId, token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun stopLiveStream(printerId: String) {
        val cfg = bambuddyConfigStore.state.value
        val baseUrl = cfg.normalizedServerUrl ?: return
        val apiKey = cfg.apiKey.trim().takeIf { it.isNotEmpty() } ?: return
        val bbId = bambuddyPrinterId(printerId) ?: return

        val client = bambuddyClientFactory(baseUrl, apiKey, _state.value.inventoryBackend)
        runCatching { client.stopCameraStream(bbId) }
    }

    fun printerById(printerId: String): Printer? =
        _state.value.printers.firstOrNull { it.id == printerId }

    fun spoolById(spoolId: String?): Spool? {
        if (spoolId == null) return null
        return _state.value.spools.firstOrNull { it.id == spoolId }
            ?: _state.value.archivedSpools.firstOrNull { it.id == spoolId }
    }

    private suspend fun resetServerCaches() = cacheMutex.withLock {
        serverCacheKey = null
        colorCatalog = emptyMap()
        locationNames = emptyMap()
        lowStockThreshold = 20.0
        coverJobKeys = emptyMap()
    }

    private fun bambuddyPrinterId(printerId: String): Int? =
        printerId.removePrefix("bb-").toIntOrNull()

    private data class Quintuple<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E,
    )
}
