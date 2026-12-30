package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.model.MaterialFamily
import com.victormanuel.nozzlecast.core.network.BambuddyApiClient
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.network.ThreeDFPLookupIssue
import com.victormanuel.nozzlecast.core.network.ThreeDFPMapper
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

interface LookupCacheStorage {
    fun read(key: String): String?
    fun write(key: String, content: String)
}

class InMemoryLookupCacheStorage : LookupCacheStorage {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun read(key: String): String? = map[key]
    override fun write(key: String, content: String) {
        map[key] = content
    }
}

class OfdClient(
    private val httpClient: HttpClient = defaultHttpClient(),
    private val cacheStorage: LookupCacheStorage = InMemoryLookupCacheStorage(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class RawBrand(val id: String, val name: String? = null)

    @Serializable
    private data class RawFilament(
        val id: String,
        val name: String? = null,
        @SerialName("brand_id") val brandId: String? = null,
        val material: String? = null,
        @SerialName("min_print_temperature") val minPrintTemperature: Int? = null,
        @SerialName("max_print_temperature") val maxPrintTemperature: Int? = null,
    )

    @Serializable
    private data class RawVariant(
        val id: String,
        val name: String? = null,
        @SerialName("color_hex") val colorHex: String? = null,
        @SerialName("filament_id") val filamentId: String? = null,
    )

    @Serializable
    private data class RawSize(
        val gtin: String? = null,
        @SerialName("article_number") val articleNumber: String? = null,
        @SerialName("variant_id") val variantId: String? = null,
        @SerialName("filament_weight") val filamentWeight: Double? = null,
    )

    @Serializable
    private data class AllJson(
        val brands: List<RawBrand> = emptyList(),
        val filaments: List<RawFilament> = emptyList(),
        val variants: List<RawVariant> = emptyList(),
        val sizes: List<RawSize> = emptyList(),
    )

    @Serializable
    private data class Cache(
        val version: Int = CACHE_VERSION,
        val builtAtMs: Long,
        val gtinIndex: Map<String, FilamentDbFields> = emptyMap(),
        val articleIndex: Map<String, FilamentDbFields> = emptyMap(),
        val brands: List<String> = emptyList(),
    )

    private val mutex = Mutex()
    private var memoryCache: Cache? = null

    suspend fun brands(): List<String> = runCatching { ensureLoaded().brands }.getOrDefault(emptyList())

    suspend fun lookup(gtin: String): FilamentDbFields? {
        val loaded = ensureLoaded()
        return loaded.gtinIndex[FilamentCode.canon(gtin)]
    }

    suspend fun lookupArticle(code: String): FilamentDbFields? {
        val loaded = ensureLoaded()
        return loaded.articleIndex[code.trim().uppercase(Locale.ROOT)]
    }

    private suspend fun ensureLoaded(): Cache = mutex.withLock {
        val now = nowMs()
        memoryCache?.takeIf { now - it.builtAtMs < TTL_MS }?.let { return it }

        val disk = readDiskCache()
        if (disk != null && now - disk.builtAtMs < TTL_MS) {
            memoryCache = disk
            return disk
        }

        return try {
            val fresh = refresh(now)
            writeDiskCache(fresh)
            memoryCache = fresh
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (disk != null) {
                memoryCache = disk
                disk
            } else {
                throw e
            }
        }
    }

    private suspend fun refresh(now: Long): Cache {
        val response = httpClient.get(ALL_URL)
        val status = response.status.value
        val body = response.bodyAsText()
        if (status !in 200..299) error("OFD returned HTTP $status")

        val all = NozzleCastJson.decodeFromString<AllJson>(body)
        val brandsById = all.brands.associateBy { it.id }
        val filamentsById = all.filaments.associateBy { it.id }
        val variantsById = all.variants.associateBy { it.id }

        val gtinIndex = mutableMapOf<String, FilamentDbFields>()
        val articleIndex = mutableMapOf<String, FilamentDbFields>()

        for (size in all.sizes) {
            if (size.gtin == null && size.articleNumber == null) continue
            val variant = size.variantId?.let { variantsById[it] } ?: continue
            val filament = variant.filamentId?.let { filamentsById[it] } ?: continue

            val material = filament.material.orEmpty()
            val brandName = filament.brandId?.let { brandsById[it]?.name }
            val subtype = subtype(filament.name.orEmpty(), material)
            val rgba = hexToRgba(variant.colorHex)

            val fields = FilamentDbFields(
                material = material.takeIf { it.isNotEmpty() },
                brand = brandName,
                subtype = subtype,
                colorName = variant.name,
                rgba = rgba,
                labelWeight = size.filamentWeight?.roundToInt(),
                nozzleTempMin = filament.minPrintTemperature,
                nozzleTempMax = filament.maxPrintTemperature,
                title = listOfNotNull(brandName, filament.name, variant.name).joinToString(" "),
            )

            size.gtin?.let { gtinIndex[FilamentCode.canon(it)] = fields }
            size.articleNumber?.let { articleIndex[it.trim().uppercase(Locale.ROOT)] = fields }
        }

        val brandNames = all.brands.mapNotNull { it.name }.distinct().sorted()
        return Cache(
            version = CACHE_VERSION,
            builtAtMs = now,
            gtinIndex = gtinIndex,
            articleIndex = articleIndex,
            brands = brandNames,
        )
    }

    private fun readDiskCache(): Cache? {
        val raw = cacheStorage.read(CACHE_KEY) ?: return null
        return runCatching {
            NozzleCastJson.decodeFromString<Cache>(raw).takeIf { it.version == CACHE_VERSION }
        }.getOrNull()
    }

    private fun writeDiskCache(cache: Cache) {
        runCatching { cacheStorage.write(CACHE_KEY, NozzleCastJson.encodeToString(cache)) }
    }

    companion object {
        const val ALL_URL = "https://api.openfilamentdatabase.org/json/all.json"
        private const val CACHE_KEY = "ofd_index_v2.json"
        private const val CACHE_VERSION = 2
        private const val TTL_MS = 24L * 3600_000L

        fun subtype(filamentName: String, material: String): String? {
            val stripped = MaterialFamily.strippingMaterialToken(material, filamentName)
            val cleaned = stripped.replace(Regex("""\s+"""), " ")
                .trim { it.isWhitespace() || it == '-' || it == '+' }
            return cleaned.takeIf { it.isNotEmpty() }
        }

        private fun hexToRgba(hex: String?): String? {
            val clean = hex?.removePrefix("#") ?: return null
            if (clean.length != 6 || !clean.all { it.isHexDigit() }) return null
            return clean.uppercase(Locale.ROOT) + "FF"
        }

        fun defaultHttpClient(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 20_000
            }
        }
    }
}

class SpoolmanDbCommunityClient(
    private val httpClient: HttpClient = OfdClient.defaultHttpClient(),
    private val cacheStorage: LookupCacheStorage = InMemoryLookupCacheStorage(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class RawEntry(
        val manufacturer: String? = null,
        val name: String? = null,
        val material: String? = null,
        val weight: Double? = null,
        @SerialName("color_hex") val colorHex: String? = null,
        @SerialName("extruder_temp") val extruderTemp: Int? = null,
        @SerialName("extruder_temp_range") val extruderTempRange: List<Int>? = null,
        val codes: List<String>? = null,
        val eans: List<String>? = null,
        @SerialName("eans_refill") val eansRefill: List<String>? = null,
        val diameter: Double? = null,
        @SerialName("color_hexes") val colorHexes: List<String>? = null,
        val finish: String? = null,
        val pattern: String? = null,
        @SerialName("multi_color_direction") val multiColorDirection: String? = null,
        val glow: Boolean? = null,
        val translucent: Boolean? = null,
    )

    @Serializable
    private data class Cache(
        val version: Int = CACHE_VERSION,
        val builtAtMs: Long,
        val gtinIndex: Map<String, FilamentDbFields> = emptyMap(),
        val skuIndex: Map<String, FilamentDbFields> = emptyMap(),
        val brands: List<String> = emptyList(),
    )

    private val mutex = Mutex()
    private var memoryCache: Cache? = null

    suspend fun brands(): List<String> = runCatching { ensureLoaded().brands }.getOrDefault(emptyList())

    suspend fun lookup(gtin: String): FilamentDbFields? =
        ensureLoaded().gtinIndex[FilamentCode.canon(gtin)]

    suspend fun lookupSku(code: String): FilamentDbFields? =
        ensureLoaded().skuIndex[code.trim().uppercase(Locale.ROOT)]

    private suspend fun ensureLoaded(): Cache = mutex.withLock {
        val now = nowMs()
        memoryCache?.takeIf { now - it.builtAtMs < TTL_MS }?.let { return it }

        val disk = readDiskCache()
        if (disk != null && now - disk.builtAtMs < TTL_MS) {
            memoryCache = disk
            return disk
        }

        return try {
            val fresh = refresh(now)
            writeDiskCache(fresh)
            memoryCache = fresh
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (disk != null) {
                memoryCache = disk
                disk
            } else {
                throw e
            }
        }
    }

    private suspend fun refresh(now: Long): Cache {
        val response = httpClient.get(COMPILED_URL)
        val status = response.status.value
        val body = response.bodyAsText()
        if (status !in 200..299) error("SpoolmanDB-Community returned HTTP $status")

        val entries = NozzleCastJson.decodeFromString<List<RawEntry>>(body)
        val gtinIndex = mutableMapOf<String, FilamentDbFields>()
        val gtinRanks = mutableMapOf<String, Int>()
        val skuIndex = mutableMapOf<String, FilamentDbFields>()
        val skuRanks = mutableMapOf<String, Int>()
        val brandSet = sortedSetOf<String>()

        for (entry in entries) {
            val manufacturer = entry.manufacturer ?: continue
            brandSet.add(manufacturer)

            val gtins = buildList {
                entry.eans.orEmpty().forEach { ean ->
                    if (ean.isNotBlank()) add(FilamentCode.canon(ean))
                }
                entry.eansRefill.orEmpty().forEach { ean ->
                    if (ean.isNotBlank()) add(FilamentCode.canon(ean))
                }
            }
            val skus = entry.codes.orEmpty().mapNotNull { code ->
                code.trim().uppercase(Locale.ROOT).takeIf { it.isNotEmpty() }
            }
            if (gtins.isEmpty() && skus.isEmpty()) continue

            val material = entry.material.orEmpty()
            val colorName = colorName(entry.name.orEmpty(), material)
            var nozzleMin: Int? = null
            var nozzleMax: Int? = null
            val range = entry.extruderTempRange
            if (range != null && range.size == 2) {
                nozzleMin = range[0]
                nozzleMax = range[1]
            } else if (entry.extruderTemp != null) {
                nozzleMin = entry.extruderTemp
                nozzleMax = entry.extruderTemp
            }

            val hexes = entry.colorHexes.orEmpty().mapNotNull(::hex6)
            val fields = FilamentDbFields(
                material = material.takeIf { it.isNotEmpty() },
                brand = manufacturer,
                colorName = colorName,
                rgba = hexToRgba(entry.colorHex),
                labelWeight = entry.weight?.roundToInt(),
                nozzleTempMin = nozzleMin,
                nozzleTempMax = nozzleMax,
                title = listOfNotNull(manufacturer, entry.name).joinToString(" "),
                extraColorHexes = hexes.takeIf { it.size >= 2 },
                effectType = effect(
                    finish = entry.finish,
                    pattern = entry.pattern,
                    multiColorDirection = entry.multiColorDirection,
                    colorCount = hexes.size,
                    glow = entry.glow ?: false,
                    translucent = entry.translucent ?: false,
                ),
            )

            val rank = sizeRank(entry.diameter, entry.weight)
            for (gtin in gtins) {
                if ((gtinRanks[gtin] ?: -1) < rank) {
                    gtinRanks[gtin] = rank
                    gtinIndex[gtin] = fields
                }
            }
            for (sku in skus) {
                if ((skuRanks[sku] ?: -1) < rank) {
                    skuRanks[sku] = rank
                    skuIndex[sku] = fields
                }
            }
        }

        return Cache(
            version = CACHE_VERSION,
            builtAtMs = now,
            gtinIndex = gtinIndex,
            skuIndex = skuIndex,
            brands = brandSet.toList(),
        )
    }

    private fun readDiskCache(): Cache? {
        val raw = cacheStorage.read(CACHE_KEY) ?: return null
        return runCatching {
            NozzleCastJson.decodeFromString<Cache>(raw).takeIf { it.version == CACHE_VERSION }
        }.getOrNull()
    }

    private fun writeDiskCache(cache: Cache) {
        runCatching { cacheStorage.write(CACHE_KEY, NozzleCastJson.encodeToString(cache)) }
    }

    companion object {
        const val COMPILED_URL = "https://icezaza2543.github.io/SpoolmanDB-Community/filaments.json"
        private const val CACHE_KEY = "smdb_community_index_v4.json"
        private const val CACHE_VERSION = 4
        private const val TTL_MS = 24L * 3600_000L

        fun colorName(name: String, material: String): String? {
            val stripped = MaterialFamily.strippingMaterialToken(material, name)
            val cleaned = stripped.replace(Regex("""\s+"""), " ")
                .trim { it.isWhitespace() || it == '-' || it == '+' }
            return cleaned.takeIf { it.isNotEmpty() }
        }

        fun sizeRank(diameter: Double?, weight: Double?): Int {
            val dRank = if (diameter != null && abs(diameter - 1.75) < 0.01) 2 else 0
            val wRank = if (weight != null && abs(weight - 1000.0) < 1.0) 1 else 0
            return dRank + wRank
        }

        fun effect(
            finish: String?,
            pattern: String?,
            multiColorDirection: String?,
            colorCount: Int,
            glow: Boolean,
            translucent: Boolean,
        ): String? {
            when (multiColorDirection?.lowercase(Locale.ROOT)) {
                "coaxial" -> return when (colorCount) {
                    2 -> "dual-color"
                    3 -> "tri-color"
                    else -> "multicolor"
                }

                "longitudinal" -> return "gradient"
            }
            if (glow) return "glow"
            when (pattern?.lowercase(Locale.ROOT)) {
                "sparkle" -> return "sparkle"
                "marble" -> return "marble"
                "wood" -> return "wood"
            }
            if (translucent) return "translucent"
            return when (finish?.lowercase(Locale.ROOT)) {
                "matte" -> "matte"
                "silk" -> "silk"
                else -> null
            }
        }

        private fun hex6(raw: String): String? {
            val clean = raw.removePrefix("#")
            if (clean.length < 6 || !clean.take(6).all { it.isHexDigit() }) return null
            return clean.take(6).uppercase(Locale.ROOT)
        }

        private fun hexToRgba(hex: String?): String? = hex6(hex ?: "")?.plus("FF")
    }
}

class FilamentLookupService(
    private val ofdClient: OfdClient = OfdClient(),
    private val spoolmanDbClient: SpoolmanDbCommunityClient = SpoolmanDbCommunityClient(),
) {
    data class Outcome(
        val found: Boolean,
        val source: String,
        val result: ScannedResult,
        val lookupError: String? = null,
    )

    private suspend fun attempt(block: suspend () -> FilamentDbFields?): Pair<FilamentDbFields?, Boolean> {
        return try {
            block() to false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null to true
        }
    }

    /**
     * [threeDFP]: the user's Bambuddy, asked last for a barcode neither open database knows (Bambuddy 1.4.0+
     * with a connected 3D Filament Profiles account); null skips it.
     */
    suspend fun lookup(barcode: String, threeDFP: BambuddyApiClient? = null): Outcome = coroutineScope {
        val (code, kind) = FilamentCode.classify(barcode)
        val ofdDeferred = async {
            attempt {
                if (kind == FilamentCodeKind.GTIN) ofdClient.lookup(code) else ofdClient.lookupArticle(code)
            }
        }
        val smdbDeferred = async {
            attempt {
                if (kind == FilamentCodeKind.GTIN) spoolmanDbClient.lookup(code) else spoolmanDbClient.lookupSku(code)
            }
        }

        val (ofd, ofdFailed) = ofdDeferred.await()
        val (smdb, smdbFailed) = smdbDeferred.await()

        if (ofdFailed && smdbFailed) {
            return@coroutineScope Outcome(
                found = false,
                source = "error",
                result = blankResult(barcode = code),
                lookupError = "Couldn't reach the Open Filament Database or SpoolmanDB-Community. Check your connection and try again.",
            )
        }
        if (ofd == null && smdb == null) {
            if (ofdFailed) {
                return@coroutineScope Outcome(
                    found = false,
                    source = "partial-error",
                    result = blankResult(barcode = code),
                    lookupError = "No match in SpoolmanDB-Community, and couldn't reach the Open Filament Database.",
                )
            }
            if (smdbFailed) {
                return@coroutineScope Outcome(
                    found = false,
                    source = "partial-error",
                    result = blankResult(barcode = code),
                    lookupError = "No match in the Open Filament Database, and couldn't reach SpoolmanDB-Community.",
                )
            }
            if (kind == FilamentCodeKind.GTIN && threeDFP != null) {
                return@coroutineScope threeDFPOutcome(code, threeDFP)
            }
            return@coroutineScope Outcome(
                found = false,
                source = "none",
                result = blankResult(barcode = code),
            )
        }

        var mergedMaterial: String? = null
        var mergedBrand: String? = null
        var mergedSubtype: String? = null
        var mergedEffect: String? = null
        var mergedExtraColors: List<String>? = null
        var mergedColorName: String? = null
        var mergedRgba: String? = null
        var mergedWeight: Int? = null
        var mergedTempMin: Int? = null
        var mergedTempMax: Int? = null
        var source = ""
        var otherTitle: String? = null

        fun merge(fields: FilamentDbFields, src: String) {
            if (mergedMaterial == null) mergedMaterial = fields.material
            if (mergedBrand == null) mergedBrand = fields.brand
            if (mergedSubtype == null) mergedSubtype = fields.subtype
            if (mergedEffect == null) mergedEffect = fields.effectType
            if (mergedExtraColors == null) mergedExtraColors = fields.extraColorHexes
            if (mergedColorName == null) mergedColorName = fields.colorName
            if (mergedRgba == null) mergedRgba = fields.rgba
            if (mergedWeight == null) mergedWeight = fields.labelWeight
            if (mergedTempMin == null) mergedTempMin = fields.nozzleTempMin
            if (mergedTempMax == null) mergedTempMax = fields.nozzleTempMax
            if (source.isEmpty()) {
                source = src
            } else if (!fields.title.isNullOrBlank()) {
                otherTitle = fields.title
            }
        }

        if (ofd != null) merge(ofd, "ofd")
        if (smdb != null) merge(smdb, "spoolmandb-community")

        val colorHex = mergedRgba?.take(6)?.let { "#$it" } ?: "#808080"
        val effect = mergedEffect ?: FilamentLabelReader.effect(
            listOfNotNull(mergedSubtype, mergedColorName).joinToString(" "),
        )
        val result = ScannedResult(
            material = BambuddyMaterials.canonical(mergedMaterial ?: "PLA"),
            colorName = mergedColorName.orEmpty(),
            colorHex = colorHex,
            brand = mergedBrand.orEmpty(),
            netWeightGrams = mergedWeight ?: 1000,
            barcode = if (kind == FilamentCodeKind.GTIN) code else null,
            alsoMatches = otherTitle?.takeIf { it.isNotEmpty() },
            subtype = mergedSubtype,
            effectType = effect,
            extraColorHexes = mergedExtraColors.orEmpty(),
            nozzleTempMin = mergedTempMin,
            nozzleTempMax = mergedTempMax,
            matchedCode = code,
            matchedCodeIsSku = kind == FilamentCodeKind.SKU,
        )
        Outcome(found = true, source = source, result = result)
    }

    /** The last resort for a GTIN: 3D Filament Profiles through Bambuddy. Costs up to two of the account's monthly requests. */
    private suspend fun threeDFPOutcome(barcode: String, client: BambuddyApiClient): Outcome {
        val notFound = Outcome(found = false, source = "none", result = blankResult(barcode = barcode))
        return try {
            val matches = client.threeDFPLookup(barcode)
            val pick = ThreeDFPMapper.preferred(matches) ?: return notFound
            // The summary has no weight or temperatures; a failed second call keeps the summary.
            val full = try {
                client.threeDFPFilament(pick.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                pick
            }
            val fields = ThreeDFPMapper.fields(full)
            val result = ScannedResult(
                material = BambuddyMaterials.canonical(fields.material ?: "PLA"),
                colorName = fields.colorName.orEmpty(),
                colorHex = fields.rgba?.let { "#$it" } ?: "#808080",
                brand = fields.brand.orEmpty(),
                netWeightGrams = fields.labelWeight ?: 1000,
                barcode = barcode,
                alsoMatches = if (matches.size > 1) "${matches.size - 1} other filaments share this barcode on 3D Filament Profiles" else null,
                subtype = fields.subtype,
                effectType = FilamentLabelReader.effect(listOfNotNull(fields.subtype, fields.colorName).joinToString(" ")),
                nozzleTempMin = fields.nozzleTempMin,
                nozzleTempMax = fields.nozzleTempMax,
                matchedCode = barcode,
            )
            Outcome(found = true, source = "3dfp", result = result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val issue = ThreeDFPLookupIssue.from(e) ?: return notFound
            notFound.copy(lookupError = issue.message)
        }
    }

    suspend fun parse(text: String): Outcome = analyze(FilamentLabelReader.Reading(text = text))

    suspend fun analyze(reading: FilamentLabelReader.Reading, threeDFP: BambuddyApiClient? = null): Outcome = coroutineScope {
        val text = reading.text
        val ofdBrands = async { ofdClient.brands() }
        val smdbBrands = async { spoolmanDbClient.brands() }
        val extraBrands = (ofdBrands.await() + smdbBrands.await()).distinct()

        val parsed = FilamentTitleParser.parse(text, extraBrands)
        val labelColor = FilamentLabelReader.color(text)
        val labelEffect = FilamentLabelReader.effect(text)

        var result = ScannedResult(
            material = BambuddyMaterials.canonical(parsed.material ?: "PLA"),
            colorName = labelColor.name ?: parsed.colorName.orEmpty(),
            colorHex = labelColor.partHexes.firstOrNull()?.let { "#$it" }
                ?: parsed.rgba?.take(6)?.let { "#$it" }
                ?: "#808080",
            brand = parsed.brand.orEmpty(),
            netWeightGrams = parsed.labelWeightGrams ?: 1000,
            subtype = parsed.subtype,
            nozzleTempMin = parsed.nozzleTempMin,
            nozzleTempMax = parsed.nozzleTempMax,
        )
        var found = parsed.material != null || parsed.brand != null || result.colorName.isNotEmpty()
        var source = "parsed"
        var lookupError: String? = null

        for (code in FilamentLabelReader.codeCandidates(reading)) {
            val outcome = lookup(code, threeDFP)
            if (outcome.found) {
                val hit = outcome.result
                var colorName = hit.colorName.ifEmpty { result.colorName }
                var subtype = hit.subtype ?: result.subtype
                if (labelColor.isExplicit && labelColor.name != null) {
                    val split = FilamentLabelReader.split(hit.colorName, labelColor.name, hit.material)
                    if (split != null) {
                        colorName = split.first
                        if (subtype == null) subtype = split.second
                    }
                }
                result = result.copy(
                    material = hit.material,
                    brand = hit.brand.ifEmpty { result.brand },
                    colorName = colorName,
                    colorHex = if (hit.colorHex != "#808080" || labelColor.partHexes.isEmpty()) hit.colorHex else result.colorHex,
                    netWeightGrams = parsed.labelWeightGrams ?: hit.netWeightGrams,
                    subtype = subtype,
                    nozzleTempMin = hit.nozzleTempMin ?: result.nozzleTempMin,
                    nozzleTempMax = hit.nozzleTempMax ?: result.nozzleTempMax,
                    alsoMatches = hit.alsoMatches,
                    barcode = hit.barcode,
                    matchedCode = hit.matchedCode,
                    matchedCodeIsSku = hit.matchedCodeIsSku,
                    effectType = hit.effectType,
                    extraColorHexes = hit.extraColorHexes,
                )
                source = outcome.source
                found = true
                lookupError = null
                break
            }
            if (outcome.lookupError != null) {
                lookupError = lookupError ?: outcome.lookupError
                if (outcome.source == "error") break
            }
            if (result.barcode == null) {
                val (classifiedCode, kind) = FilamentCode.classify(code)
                if (kind == FilamentCodeKind.GTIN) result = result.copy(barcode = classifiedCode)
            }
        }

        val finalEffect = result.effectType ?: labelEffect
        val finalExtraColors = if (result.extraColorHexes.isEmpty() &&
            finalEffect in listOf("dual-color", "tri-color", "multicolor", "gradient", "rainbow") &&
            labelColor.partHexes.size >= 2
        ) {
            labelColor.partHexes
        } else {
            result.extraColorHexes
        }

        Outcome(
            found = found,
            source = source,
            result = result.copy(effectType = finalEffect, extraColorHexes = finalExtraColors),
            lookupError = lookupError,
        )
    }

    private fun blankResult(barcode: String? = null): ScannedResult = ScannedResult(
        material = "PLA",
        colorName = "",
        colorHex = "#808080",
        brand = "",
        netWeightGrams = 1000,
        barcode = barcode,
    )
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
