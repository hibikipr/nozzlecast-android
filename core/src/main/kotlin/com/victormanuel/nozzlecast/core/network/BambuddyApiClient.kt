package com.victormanuel.nozzlecast.core.network

import com.victormanuel.nozzlecast.core.model.PrintVerdict
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class BambuddyApiClient(
    baseUrl: String,
    private val apiKey: String,
    val inventory: InventoryBackend = InventoryBackend.BUILT_IN,
    private val httpClient: HttpClient = defaultHttpClient(),
    private val freshHttpClientFactory: (() -> HttpClient)? = null,
) {
    private val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    val baseUrl: String
        get() = normalizedBaseUrl

    private fun buildUrl(path: String, query: List<Pair<String, String>> = emptyList()): String {
        val builder = try {
            URLBuilder(normalizedBaseUrl)
        } catch (_: Throwable) {
            throw BambuddyApiException.NotConfigured()
        }
        val cleanSegments = path.trim('/').split('/').filter { it.isNotEmpty() }
        if (cleanSegments.isNotEmpty()) {
            val segments = if (path.endsWith("/")) cleanSegments + "" else cleanSegments
            builder.appendPathSegments(segments)
        }
        for ((name, value) in query) {
            builder.parameters.append(name, value)
        }
        return builder.buildString()
    }

    private suspend fun send(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        query: List<Pair<String, String>> = emptyList(),
        jsonBody: String? = null,
        /** Large downloads (timelapses) need far longer than the 15 s used for JSON calls. */
        longTransferMs: Long? = null,
    ): ByteArray {
        val url = buildUrl(path, query)
        suspend fun execute(client: HttpClient): Pair<Int, ByteArray> {
            val response = client.request(url) {
                this.method = method
                if (longTransferMs != null) {
                    timeout {
                        requestTimeoutMillis = longTransferMs
                        socketTimeoutMillis = 60_000
                    }
                }
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                if (jsonBody != null) {
                    contentType(ContentType.Application.Json)
                    setBody(jsonBody)
                }
            }
            return response.status.value to response.bodyAsBytes()
        }

        val (status, bytes) = execute(httpClient)
        if (status == 421) {
            // HTTP/2 connection coalescing: reverse proxies may reject a reused connection.
            val fresh = freshHttpClientFactory?.invoke() ?: defaultHttpClient()
            try {
                val (retryStatus, retryBytes) = execute(fresh)
                if (retryStatus !in 200..299) {
                    throw BambuddyApiException.Http(retryStatus, retryBytes.decodeToString())
                }
                return retryBytes
            } finally {
                if (fresh !== httpClient) {
                    fresh.close()
                }
            }
        }
        if (status !in 200..299) {
            throw BambuddyApiException.Http(status, bytes.decodeToString())
        }
        return bytes
    }

    private suspend inline fun <reified T> get(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
    ): T {
        val bytes = send(path, HttpMethod.Get, query)
        return decode(bytes.decodeToString())
    }

    private suspend inline fun <reified Body, reified T> sendJson(
        path: String,
        method: HttpMethod,
        body: Body,
        query: List<Pair<String, String>> = emptyList(),
    ): T {
        val encoded = NozzleCastJson.encodeToString(body)
        val bytes = send(path, method, query, jsonBody = encoded)
        return decode(bytes.decodeToString())
    }

    private suspend inline fun <reified Body> sendJsonUnit(
        path: String,
        method: HttpMethod,
        body: Body,
        query: List<Pair<String, String>> = emptyList(),
    ) {
        val encoded = NozzleCastJson.encodeToString(body)
        send(path, method, query, jsonBody = encoded)
    }

    private inline fun <reified T> decode(text: String): T {
        return try {
            NozzleCastJson.decodeFromString<T>(text)
        } catch (e: SerializationException) {
            throw BambuddyApiException.Decoding(e)
        } catch (e: IllegalArgumentException) {
            throw BambuddyApiException.Decoding(e)
        }
    }

    // MARK: Reads

    suspend fun me(): BambuddyAuthMeDto = get("/api/v1/auth/me")

    /** Totals over a date range (Bambuddy's Statistics page). Needs the `stats:read` permission. */
    suspend fun archiveStats(range: StatsRange): BambuddyArchiveStatsDto = get("/api/v1/archives/stats", range.query())

    /** Per-print records for the activity chart and heatmap. */
    suspend fun archivesSlim(range: StatsRange): List<BambuddyArchiveSlimDto> = get("/api/v1/archives/slim", range.query())

    suspend fun failureAnalysis(range: StatsRange): BambuddyFailureAnalysisDto {
        // Without a range the server looks back 30 days, so "All time" asks for a century.
        val query = if (range == StatsRange.ALL) listOf("days" to "36500") else range.query()
        return get("/api/v1/archives/analysis/failures", query)
    }

    /**
     * Mints the short-lived WebSocket token `/api/v1/ws` takes as `?token=`. Returns null on 404
     * for older servers whose WebSocket endpoint accepts unauthenticated local connections.
     */
    suspend fun webSocketToken(): String? {
        val bytes = try {
            send("/api/v1/auth/ws-token", HttpMethod.Post)
        } catch (e: BambuddyApiException.Http) {
            if (e.statusCode == 404) return null
            throw e
        }
        return decode<BambuddyWebSocketTokenDto>(bytes.decodeToString()).token
    }

    suspend fun printers(): List<BambuddyPrinterDto> = get("/api/v1/printers/")

    suspend fun status(printerId: Int): BambuddyStatusDto =
        get("/api/v1/printers/$printerId/status")

    suspend fun maintenanceSummary(printerId: Int): BambuddyMaintenanceSummaryDto =
        get("/api/v1/maintenance/printers/$printerId")

    suspend fun performMaintenance(itemId: Int) {
        send("/api/v1/maintenance/items/$itemId/perform", HttpMethod.Post, jsonBody = "{}")
    }

    suspend fun obicoStatus(): BambuddyObicoStatusDto = get("/api/v1/obico/printer-status")

    suspend fun smartPlug(printerId: Int): BambuddySmartPlugSummaryDto? =
        get("/api/v1/smart-plugs/by-printer/$printerId")

    suspend fun smartPlugStatus(plugId: Int): BambuddySmartPlugStatusDto =
        get("/api/v1/smart-plugs/$plugId/status")

    suspend fun spools(includeArchived: Boolean = true): List<BambuddySpoolDto> {
        val query = if (includeArchived) listOf("include_archived" to "true") else emptyList()
        return get("${inventory.basePath}/spools", query)
    }

    /**
     * Resolves whether Bambuddy is using built-in inventory or Spoolman.
     * Returns null when the server couldn't be reached (timeout, network error, 5xx) so callers
     * preserve their current backend instead of switching on a transient outage.
     */
    suspend fun inventoryBackend(): InventoryBackend? {
        return try {
            val status: BambuddySpoolmanStatusDto = get("/api/v1/spoolman/status")
            if (status.enabled) InventoryBackend.SPOOLMAN else InventoryBackend.BUILT_IN
        } catch (e: BambuddyApiException.Http) {
            if (e.statusCode == 401 || e.statusCode == 403) {
                try {
                    send("/api/v1/spoolman/inventory/spools")
                    InventoryBackend.SPOOLMAN
                } catch (inner: Throwable) {
                    if (inner is CancellationException) throw inner
                    if (serverAnswered(inner)) InventoryBackend.BUILT_IN else null
                }
            } else {
                if (serverAnswered(e)) InventoryBackend.BUILT_IN else null
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            if (serverAnswered(e)) InventoryBackend.BUILT_IN else null
        }
    }

    suspend fun assignments(): List<BambuddyAssignmentDto> = when (inventory) {
        InventoryBackend.BUILT_IN -> get("/api/v1/inventory/assignments")
        InventoryBackend.SPOOLMAN -> {
            val rows: List<SpoolmanSlotAssignmentDto> =
                get("/api/v1/spoolman/inventory/slot-assignments/all")
            rows.map {
                BambuddyAssignmentDto(
                    id = 0,
                    spoolId = it.spoolmanSpoolId,
                    printerId = it.printerId,
                    printerName = it.printerName,
                    amsId = it.amsId,
                    trayId = it.trayId,
                    spool = null,
                )
            }
        }
    }

    suspend fun lowStockThreshold(): Double? {
        val response: LowStockThresholdResponse = get("/api/v1/settings/")
        return response.lowStockThreshold
    }

    /** The currency code behind the server's cost figures, or null when it doesn't say. */
    suspend fun costCurrency(): String? {
        val response: LowStockThresholdResponse = get("/api/v1/settings/")
        return response.currency
    }

    suspend fun spoolUsage(spoolId: Int, limit: Int): List<BambuddySpoolUsageDto> =
        get("/api/v1/inventory/spools/$spoolId/usage", listOf("limit" to limit.toString()))

    suspend fun shoppingList(): List<BambuddyShoppingListItemDto> =
        get("/api/v1/inventory/shopping-list")

    suspend fun addToShoppingList(item: ShoppingListItemCreateBody) {
        sendJsonUnit("/api/v1/inventory/shopping-list", HttpMethod.Post, item)
    }

    suspend fun setShoppingListStatus(itemId: Int, status: String) {
        sendJsonUnit(
            "/api/v1/inventory/shopping-list/$itemId/status",
            HttpMethod.Patch,
            ShoppingListStatusBody(status),
        )
    }

    suspend fun removeFromShoppingList(itemId: Int) {
        send("/api/v1/inventory/shopping-list/$itemId", HttpMethod.Delete)
    }

    suspend fun locations(): List<BambuddyLocationDto> = get("/api/v1/inventory/locations")

    suspend fun colorCatalogMap(): Map<String, String> {
        val response: ColorCatalogResponse = get("/api/v1/inventory/colors/map")
        return response.colors
    }

    /**
     * Catalog name for a colour within a material ("PLA Matte" black is "Charcoal", "PLA Basic"
     * black is "Black"), or null when the catalog has no entry.
     */
    suspend fun colorNameByMaterial(hex: String, material: String?): String? {
        val query = buildList {
            add("hex" to hex)
            material?.takeIf { it.isNotBlank() }?.let { add("material" to it) }
        }
        val response: ColorNameResponse = get("/api/v1/inventory/colors/by-material", query)
        return response.colorName?.takeIf { it.isNotBlank() }
    }

    suspend fun notificationProviders(): List<BambuddyNotificationProviderDto> =
        get("/api/v1/notifications/")

    // MARK: Controls

    suspend fun pause(printerId: Int) {
        send("/api/v1/printers/$printerId/print/pause", HttpMethod.Post)
    }

    suspend fun resume(printerId: Int) {
        send("/api/v1/printers/$printerId/print/resume", HttpMethod.Post)
    }

    suspend fun stop(printerId: Int) {
        send("/api/v1/printers/$printerId/print/stop", HttpMethod.Post)
    }

    suspend fun setChamberLight(printerId: Int, on: Boolean) {
        send(
            "/api/v1/printers/$printerId/chamber-light",
            HttpMethod.Post,
            query = listOf("on" to if (on) "true" else "false"),
        )
    }

    suspend fun homeAxes(printerId: Int) {
        send("/api/v1/printers/$printerId/home-axes", HttpMethod.Post)
    }

    /** [mode]: 1 Silent, 2 Standard, 3 Sport, 4 Ludicrous. Needs Developer LAN mode. */
    suspend fun setPrintSpeed(printerId: Int, mode: Int) {
        withServerDetail {
            send("/api/v1/printers/$printerId/print-speed", HttpMethod.Post, listOf("mode" to mode.toString()))
        }
    }

    suspend fun printableObjects(printerId: Int, reload: Boolean = false): BambuddyPrintableObjectsResponseDto =
        withServerDetail {
            get("/api/v1/printers/$printerId/print/objects", if (reload) listOf("reload" to "true") else emptyList())
        }

    suspend fun skipObjects(printerId: Int, objectIds: List<Int>): BambuddySkipObjectsResponseDto =
        withServerDetail { sendJson("/api/v1/printers/$printerId/print/skip-objects", HttpMethod.Post, objectIds) }

    suspend fun clearPlate(printerId: Int) {
        send("/api/v1/printers/$printerId/clear-plate", HttpMethod.Post)
    }

    suspend fun rereadRfid(printerId: Int, amsId: Int, trayId: Int) {
        send("/api/v1/printers/$printerId/ams/$amsId/slot/$trayId/refresh", HttpMethod.Post)
    }

    // MARK: AMS drying (Bambuddy 1.4)

    /**
     * What Bambuddy would dry this AMS unit at (`GET /printers/{id}/ams/{ams}/drying-plan`). HTTP 400 means
     * the unit isn't a dryer, 404 that it isn't reported. Every field is optional.
     */
    suspend fun dryingPlan(printerId: Int, amsId: Int): BambuddyDryingPlanDto =
        withServerDetail { get("/api/v1/printers/$printerId/ams/$amsId/drying-plan") }

    /**
     * Starts a drying cycle. Bambuddy answers 400 for a model or firmware that can't dry from the app and
     * 409 with the reason when the AMS is busy, short of power or has filament at its outlet.
     */
    suspend fun startDrying(printerId: Int, amsId: Int, temp: Int, hours: Int, filament: String) {
        withServerDetail {
            send(
                "/api/v1/printers/$printerId/drying/start",
                HttpMethod.Post,
                query = listOf(
                    "ams_id" to amsId.toString(),
                    "temp" to temp.toString(),
                    "duration" to hours.toString(),
                    "filament" to filament,
                ),
            )
        }
    }

    suspend fun stopDrying(printerId: Int, amsId: Int) {
        withServerDetail {
            send("/api/v1/printers/$printerId/drying/stop", HttpMethod.Post, query = listOf("ams_id" to amsId.toString()))
        }
    }

    /** FastAPI errors arrive as `{"detail":"..."}`; the drying routes' details are written for people. */
    private suspend fun <T> withServerDetail(operation: suspend () -> T): T = try {
        operation()
    } catch (e: BambuddyApiException.Http) {
        val detail = serverDetail(e.body)
        throw if (detail != null) BambuddyApiException.Http(e.statusCode, detail) else e
    }

    suspend fun setSmartPlug(plugId: Int, on: Boolean) {
        sendJsonUnit(
            "/api/v1/smart-plugs/$plugId/control",
            HttpMethod.Post,
            mapOf("action" to if (on) "on" else "off"),
        )
    }

    // MARK: Camera & Covers

    suspend fun cameraStreamToken(): String {
        val bytes = send("/api/v1/printers/camera/stream-token", HttpMethod.Post)
        return decode<StreamTokenResponse>(bytes.decodeToString()).token
    }

    fun cameraStreamUrl(printerId: Int, token: String, fps: Int = 15): String =
        buildUrl(
            "/api/v1/printers/$printerId/camera/stream",
            listOf("fps" to fps.toString(), "token" to token),
        )

    suspend fun stopCameraStream(printerId: Int) {
        send("/api/v1/printers/$printerId/camera/stop", HttpMethod.Post)
    }

    suspend fun cameraSnapshotData(printerId: Int, token: String): ByteArray =
        send("/api/v1/printers/$printerId/camera/snapshot", query = listOf("token" to token))

    /** [view] is "top" for the top-down build plate render the skip-objects map sits on; null is the angled cover. */
    suspend fun coverImageData(printerId: Int, view: String? = null): ByteArray =
        send("/api/v1/printers/$printerId/cover", query = if (view == null) emptyList() else listOf("view" to view))

    // MARK: Notification log

    suspend fun notificationLog(limit: Int, days: Int = 7): List<BambuddyNotificationLogDto> =
        get(
            "/api/v1/notifications/logs",
            listOf("limit" to limit.toString(), "days" to days.toString()),
        )

    // MARK: Print queue & history

    suspend fun queue(): List<BambuddyQueueItemDto> = get("/api/v1/queue/")

    /** What the waiting queue needs a person for, grouped by printer (Bambuddy 1.4+; older servers 404). */
    suspend fun queueTodo(): BambuddyQueueTodoResponseDto = get("/api/v1/queue/todo")

    /** One job of any status, finished ones included. 404 when it was deleted from the queue or the caller may not see it. */
    suspend fun queueItem(id: Int): BambuddyQueueItemDto = get("/api/v1/queue/$id")

    suspend fun printLog(limit: Int, offset: Int): BambuddyPrintLogPageDto =
        get(
            "/api/v1/print-log/",
            listOf("limit" to limit.toString(), "offset" to offset.toString()),
        )

    /**
     * One print run's archived timelapse. Tries the per-run route first and falls back to the archive's latest
     * timelapse when the run has none of its own (404).
     */
    suspend fun downloadTimelapse(archiveId: Int, runId: Int?): TimelapseDownload {
        if (runId != null) {
            try {
                return TimelapseDownload.of(send("/api/v1/archives/$archiveId/runs/$runId/timelapse", longTransferMs = TIMELAPSE_TIMEOUT_MS))
            } catch (e: BambuddyApiException.Http) {
                if (e.statusCode != 404) throw e
            }
        }
        return TimelapseDownload.of(send("/api/v1/archives/$archiveId/timelapse", longTransferMs = TIMELAPSE_TIMEOUT_MS))
    }

    suspend fun uiFlags(): BambuddyUiFlagsDto = get("/api/v1/settings/ui-flags")

    suspend fun printServerSpoolLabels(spoolIds: List<Int>, tape: String, lengthMm: Double): BambuddyLabelPrintJobDto {
        val path = when (inventory) {
            InventoryBackend.BUILT_IN -> "/api/v1/inventory/labels/print"
            InventoryBackend.SPOOLMAN -> "/api/v1/spoolman/labels/print"
        }
        return withServerDetail {
            sendJson(
                path,
                HttpMethod.Post,
                BambuddyLabelPrintRequest(spoolIds, template = "roll", roll = BambuddyLabelRollSpec(tape, lengthMm), monochrome = true),
            )
        }
    }

    suspend fun labelPrintJob(jobId: String): BambuddyLabelPrintJobDto = get("/api/v1/labels/print-jobs/$jobId")

    suspend fun testServerLabelPrinter() {
        withServerDetail { send("/api/v1/settings/label-printer/test", HttpMethod.Post) }
    }

    suspend fun libraryFolders(): List<BambuddyLibraryFolderDto> = get("/api/v1/library/folders")

    /** Files in one folder, or a project's linked files, or (neither) the root plus everything unfiled. */
    suspend fun libraryFiles(folderId: Int? = null, projectId: Int? = null): List<BambuddyLibraryFileDto> {
        val query = when {
            folderId != null -> listOf("folder_id" to folderId.toString())
            projectId != null -> listOf("project_id" to projectId.toString(), "include_root" to "false")
            else -> listOf("include_root" to "true")
        }
        return get("/api/v1/library/files", query)
    }

    suspend fun projects(): List<BambuddyProjectDto> = get("/api/v1/projects/")

    /** Filament slots an archived 3MF uses, optionally for one plate. */
    suspend fun archiveFilamentRequirements(archiveId: Int, plateId: Int? = null): BambuddyFilamentRequirementsDto =
        withServerDetail {
            get("/api/v1/archives/$archiveId/filament-requirements", plateId?.let { listOf("plate_id" to it.toString()) } ?: emptyList())
        }

    suspend fun libraryFileFilamentRequirements(fileId: Int, plateId: Int? = null): BambuddyFilamentRequirementsDto =
        withServerDetail {
            get("/api/v1/library/files/$fileId/filament-requirements", plateId?.let { listOf("plate_id" to it.toString()) } ?: emptyList())
        }

    /** Adds an archived print or a library file to Bambuddy's print queue (replaces the removed `/reprint`). */
    suspend fun createQueueItem(body: BambuddyQueueCreateBody) {
        withServerDetail { sendJsonUnit("/api/v1/queue/", HttpMethod.Post, body) }
    }

    suspend fun printLogThumbnailData(entryId: Int): ByteArray =
        send("/api/v1/print-log/$entryId/thumbnail")

    /** The printer's newest archived prints; PrintBuddy keeps a Klipper/Prusa print's slicer thumbnail on its archive. */
    suspend fun recentArchives(printerId: Int, limit: Int = 10): List<BambuddyArchiveSummaryDto> =
        get(
            "/api/v1/archives/",
            listOf("printer_id" to printerId.toString(), "limit" to limit.toString()),
        )

    suspend fun archiveThumbnailData(archiveId: Int): ByteArray =
        send("/api/v1/archives/$archiveId/thumbnail")

    suspend fun libraryFileThumbnailData(fileId: Int): ByteArray =
        send("/api/v1/library/files/$fileId/thumbnail")

    suspend fun setVerdict(archiveId: Int, runId: Int? = null, verdict: PrintVerdict?) {
        val payload = buildJsonObject {
            if (verdict != null) {
                put("user_verdict", verdict.rawValue)
                put("user_verdict_source", "dialog")
            } else {
                put("user_verdict", JsonNull)
            }
            if (runId != null) {
                put("run_id", runId)
            }
        }
        send(
            "/api/v1/archives/$archiveId",
            HttpMethod.Patch,
            jsonBody = NozzleCastJson.encodeToString(payload),
        )
    }

    suspend fun startQueueItem(itemId: Int, skipFilamentCheck: Boolean = false) {
        val query = if (skipFilamentCheck) listOf("skip_filament_check" to "true") else emptyList()
        try {
            send("/api/v1/queue/$itemId/start", HttpMethod.Post, query)
        } catch (e: BambuddyApiException.Http) {
            if (e.statusCode == 409) {
                QueueStartFilamentHoldException.parse(e.body)?.let { throw it }
            }
            throw e
        }
    }

    suspend fun removeQueueItem(itemId: Int) {
        send("/api/v1/queue/$itemId", HttpMethod.Delete)
    }

    suspend fun reorderQueue(positions: List<Pair<Int, Int>>) {
        val body = QueueReorderBody(
            items = positions.map { (id, pos) -> QueueReorderBody.Item(id = id, position = pos) },
        )
        sendJsonUnit("/api/v1/queue/reorder", HttpMethod.Post, body)
    }

    // MARK: Inventory mutations

    suspend fun assignSpool(spoolId: Int, printerId: Int, amsId: Int, trayId: Int) {
        when (inventory) {
            InventoryBackend.BUILT_IN -> sendJsonUnit(
                "/api/v1/inventory/assignments",
                HttpMethod.Post,
                AssignmentCreateBody(
                    spoolId = spoolId,
                    printerId = printerId,
                    amsId = amsId,
                    trayId = trayId,
                ),
            )

            InventoryBackend.SPOOLMAN -> sendJsonUnit(
                "/api/v1/spoolman/inventory/slot-assignments",
                HttpMethod.Post,
                SpoolmanSlotAssignBody(
                    spoolmanSpoolId = spoolId,
                    printerId = printerId,
                    amsId = amsId,
                    trayId = trayId,
                ),
            )
        }
    }

    suspend fun unassign(printerId: Int, amsId: Int, trayId: Int, spoolId: Int?) {
        when (inventory) {
            InventoryBackend.BUILT_IN ->
                send("/api/v1/inventory/assignments/$printerId/$amsId/$trayId", HttpMethod.Delete)

            InventoryBackend.SPOOLMAN -> {
                if (spoolId == null) throw UnassignNeedsSpoolException()
                send("/api/v1/spoolman/inventory/slot-assignments/$spoolId", HttpMethod.Delete)
            }
        }
    }

    suspend fun createSpool(
        material: String,
        colorName: String,
        rgba: String,
        brand: String,
        labelWeight: Int,
        extras: SpoolCreateExtras = SpoolCreateExtras(),
    ): BambuddySpoolDto {
        val spoolman = inventory == InventoryBackend.SPOOLMAN
        val payload = SpoolCreateBody(
            material = material,
            colorName = colorName.ifEmpty { null },
            rgba = rgba,
            brand = brand,
            labelWeight = labelWeight,
            weightUsed = if (spoolman) null else extras.weightUsed,
            subtype = extras.subtype,
            extraColors = extras.extraColors,
            effectType = extras.effectType,
            coreWeight = if (spoolman) null else extras.coreWeight,
            coreWeightCatalogId = if (spoolman) null else extras.coreWeightCatalogId,
            slicerFilament = extras.slicerFilament,
            slicerFilamentName = extras.slicerFilamentName,
            nozzleTempMin = extras.nozzleTempMin,
            nozzleTempMax = extras.nozzleTempMax,
        )
        return sendJson("${inventory.basePath}/spools", HttpMethod.Post, payload)
    }

    suspend fun archiveSpool(spoolId: Int) {
        send("${inventory.basePath}/spools/$spoolId/archive", HttpMethod.Post)
    }

    suspend fun restoreSpool(spoolId: Int) {
        send("${inventory.basePath}/spools/$spoolId/restore", HttpMethod.Post)
    }

    suspend fun spoolKProfiles(spoolId: Int): List<BambuddySpoolKProfileDto> =
        get("${inventory.basePath}/spools/$spoolId/k-profiles")

    suspend fun spoolFilamentPresets(spoolId: Int): List<BambuddySpoolPresetDto> =
        get("${inventory.basePath}/spools/$spoolId/filament-presets")

    /** Replaces the spool's whole per-model preset set; callers send every row they want kept. */
    suspend fun setSpoolFilamentPresets(spoolId: Int, rows: List<BambuddySpoolPresetWriteDto>) {
        sendJsonUnit("${inventory.basePath}/spools/$spoolId/filament-presets", HttpMethod.Put, rows)
    }

    suspend fun cloudFilamentPresets(): BambuddyCloudSettingsDto = get("/api/v1/cloud/settings")

    suspend fun localFilamentPresets(): BambuddyLocalPresetsDto = get("/api/v1/local-presets/")

    suspend fun builtinFilaments(): List<BambuddyBuiltinFilamentDto> = get("/api/v1/cloud/builtin-filaments")

    /** Filament summaries for a barcode (8 to 14 digits). Empty when 3DFP doesn't know it. */
    suspend fun threeDFPLookup(barcode: String): List<ThreeDFPFilamentDto> =
        get<ThreeDFPLookupResponse>("/api/v1/threedfp/lookup", listOf("q" to barcode)).results

    /** One filament with its weights and temperatures (a barcode lookup returns summaries only). */
    suspend fun threeDFPFilament(id: Int): ThreeDFPFilamentDto = get("/api/v1/threedfp/filaments/$id")

    suspend fun deleteSpool(spoolId: Int) {
        send("${inventory.basePath}/spools/$spoolId", HttpMethod.Delete)
    }

    suspend fun updateSpool(spoolId: Int, update: BambuddySpoolUpdateBody): BambuddySpoolDto =
        sendJson("${inventory.basePath}/spools/$spoolId", HttpMethod.Patch, update)

    suspend fun linkTag(
        spoolId: Int,
        tagUid: String,
        trayUuid: String?,
        origin: TagLinkOrigin,
    ) {
        val cleanTrayUuid = trayUuid?.takeIf { it.isNotEmpty() }
        val path: String
        val body: SpoolTagLinkBody
        when (inventory) {
            InventoryBackend.BUILT_IN -> {
                path = "${inventory.basePath}/spools/$spoolId/link-tag"
                body = SpoolTagLinkBody(
                    tagUid = tagUid,
                    trayUuid = cleanTrayUuid,
                    tagType = if (cleanTrayUuid != null) "bambulab" else "generic",
                    dataOrigin = origin.rawValue,
                )
            }

            InventoryBackend.SPOOLMAN -> {
                path = "${inventory.basePath}/spools/$spoolId/tag"
                body = SpoolTagLinkBody(
                    tagUid = tagUid,
                    trayUuid = cleanTrayUuid,
                )
            }
        }
        sendJsonUnit(path, HttpMethod.Patch, body)
    }

    companion object {
        private const val TIMELAPSE_TIMEOUT_MS = 180_000L

        /** The `detail` string of a FastAPI error body, or null when the body isn't that shape. */
        fun serverDetail(body: String): String? = try {
            (NozzleCastJson.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject)
                ?.get("detail")
                ?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                ?.takeIf { it.isString }
                ?.content
                ?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 15_000
            }
        }

        /**
         * Whether a failed request still told us something about the server: a 4xx status or
         * unreadable body. Timeouts, dropped connections, and 5xx say nothing about setup.
         */
        fun serverAnswered(error: Throwable): Boolean = when (error) {
            is BambuddyApiException.Http -> error.statusCode in 400..499
            is BambuddyApiException.Decoding -> true
            else -> false
        }
    }
}
