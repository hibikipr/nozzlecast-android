package com.victormanuel.nozzlecast.core.scan

import java.util.Locale
import kotlin.math.roundToInt

object FilamentTitleParser {
    data class ParsedFields(
        val brand: String? = null,
        val material: String? = null,
        val subtype: String? = null,
        val colorName: String? = null,
        val rgba: String? = null,
        val nozzleTempMin: Int? = null,
        val nozzleTempMax: Int? = null,
        val labelWeightGrams: Int? = null,
    )

    val knownBrands: List<String> = listOf(
        "Bambu Lab", "Polymaker", "Prusament", "Prusa", "Fillamentum", "MatterHackers",
        "Protopasta", "ColorFabb", "Overture", "Hatchbox", "Inland", "Creality",
        "Elegoo", "Anycubic", "Geeetech", "Eryone", "Amolen", "Duramic", "Sunlu",
        "eSUN", "Jayo", "Atomic", "Spectrum", "3DJake", "Comgrow", "Tinmorry",
        "Kingroon", "Flashforge", "Ziro", "Novamaker", "GST3D", "Iemai", "Panchroma",
    )

    private val baseMaterials: List<Pair<String, String>> = listOf(
        "PCTG" to "PCTG",
        "PETG" to "PETG",
        "PET-G" to "PETG",
        "PET G" to "PETG",
        "PLA+" to "PLA",
        "PLA PLUS" to "PLA",
        "PLA" to "PLA",
        "ABS+" to "ABS",
        "ABS" to "ABS",
        "ASA" to "ASA",
        "TPU" to "TPU",
        "TPE" to "TPE",
        "NYLON" to "PA",
        "PA12" to "PA",
        "PA6" to "PA",
        "PA" to "PA",
        "HIPS" to "HIPS",
        "PVA" to "PVA",
        "PC" to "PC",
    )

    private val subtypeHints: List<Pair<String, String>> = listOf(
        "CARBON FIBER" to "Carbon Fiber",
        "CARBON FIBRE" to "Carbon Fiber",
        "CARBON" to "Carbon Fiber",
        "GLOW IN THE DARK" to "Glow",
        "GLOW" to "Glow",
        "SILK" to "Silk",
        "MATTE" to "Matte",
        "MARBLE" to "Marble",
        "WOOD" to "Wood",
        "METAL" to "Metal",
        "RAINBOW" to "Rainbow",
        "GRADIENT" to "Gradient",
        "DUAL COLOR" to "Dual Color",
        "DUAL COLOUR" to "Dual Color",
        "DUAL" to "Dual Color",
        "TRI COLOR" to "Tri Color",
        "TRI COLOUR" to "Tri Color",
        "HIGH SPEED" to "High Speed",
        "HYPER" to "High Speed",
        "TOUGH" to "Tough",
        "GALAXY" to "Galaxy",
        "SPARKLE" to "Sparkle",
        "GLITTER" to "Glitter",
        "LUMINOUS" to "Luminous",
        "FLUORESCENT" to "Fluorescent",
        "TRANSLUCENT" to "Translucent",
        "TRANSPARENT" to "Transparent",
        "PLUS" to "Plus",
    )

    private val colorHex: Map<String, String> = mapOf(
        "Black" to "000000", "White" to "FFFFFF", "Gray" to "808080", "Grey" to "808080",
        "Silver" to "C0C0C0", "Red" to "FF0000", "Orange" to "FF7F00", "Yellow" to "FFFF00",
        "Green" to "00A000", "Blue" to "0050FF", "Navy" to "001F5C", "Cyan" to "00FFFF",
        "Teal" to "008080", "Purple" to "800080", "Violet" to "7F00FF", "Pink" to "FF69B4",
        "Magenta" to "FF00FF", "Brown" to "7B3F00", "Beige" to "F5F5DC", "Gold" to "D4AF37",
        "Bronze" to "CD7F32", "Copper" to "B87333", "Natural" to "EDE6D6", "Clear" to "EEEEEE",
        "Transparent" to "EEEEEE", "Skin" to "FFCDA0", "Olive" to "808000", "Lime" to "BFFF00",
        "Maroon" to "800000", "Turquoise" to "40E0D0", "Ivory" to "FFFFF0", "Cream" to "FFFDD0",
        "Tan" to "D2B48C", "Khaki" to "C3B091",
    )

    private val colorWords = colorHex.keys.sortedByDescending { it.length }
    private val clarityModifiers = setOf("Transparent", "Translucent", "Clear", "Natural")
    private val chromaticWords = colorWords.filterNot { it in clarityModifiers }
    private val clarityColorWords = colorWords.filter { it in clarityModifiers }

    private val knownBrandMap: Map<String, String> = buildMap {
        for (brand in knownBrands) {
            val trimmed = brand.trim()
            val key = trimmed.uppercase(Locale.ROOT)
            if (trimmed.isNotEmpty() && !containsKey(key)) put(key, trimmed)
        }
    }

    private fun buildBrandRegex(brands: List<String>): Regex? {
        val patterns = brands
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.length }
            .map { Regex.escape(it) }
        if (patterns.isEmpty()) return null
        return Regex("(?<![A-Za-z0-9])(?:" + patterns.joinToString("|") + ")(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
    }

    private val knownBrandRegex = buildBrandRegex(knownBrands)

    private val materialMatchers = baseMaterials.map { (token, canonical) ->
        Triple(
            Regex("(?<![A-Za-z0-9])${Regex.escape(token)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE),
            canonical,
            token.endsWith("+") || token.endsWith("PLUS"),
        )
    }

    private val subtypeMatchers = subtypeHints.map { (token, canonical) ->
        Regex("(?<![A-Za-z0-9])${Regex.escape(token)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE) to canonical
    }

    private val cfRegex = Regex("""(?<![A-Za-z0-9])CF(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    private val dualColorRegex = run {
        val escaped = colorWords.joinToString("|") { Regex.escape(it) }
        Regex("""\b($escaped)\s*[-/]\s*($escaped)\b""", RegexOption.IGNORE_CASE)
    }

    private val chromaticColorMatchers = chromaticWords.mapNotNull { word ->
        val hex = colorHex[word] ?: return@mapNotNull null
        Triple(word, Regex("""\b${Regex.escape(word)}\b""", RegexOption.IGNORE_CASE), hex)
    }

    private val clarityColorMatchers = clarityColorWords.mapNotNull { word ->
        val hex = colorHex[word] ?: return@mapNotNull null
        Triple(word, Regex("""\b${Regex.escape(word)}\b""", RegexOption.IGNORE_CASE), hex)
    }

    private val clarityPrefixRegex = Regex(
        """(?:^|[^A-Za-z0-9])(Transparent|Translucent|Clear|Natural)\s+$""",
        RegexOption.IGNORE_CASE,
    )
    private val hexRegex = Regex("""#([0-9A-Fa-f]{6})\b""")
    private val tempRangeWithCRegex = Regex("""(\d{2,3})\s*[-–~]\s*(\d{2,3})\s*°?\s*[cC]\b""")
    private val tempSingleWithCRegex = Regex("""(\d{2,3})\s*°?\s*[cC]\b""")
    private val tempBareRangeRegex = Regex("""(?<!\d)(\d{2,3})\s*[-–~]\s*(\d{2,3})(?!\d)""")
    private val weightKgRegex = Regex("""(\d+(?:\.\d+)?)\s*(kg|kgs|kilograms?)\b""", RegexOption.IGNORE_CASE)
    private val weightGRegex = Regex("""(\d{3,5})\s*(g|grams?)\b""", RegexOption.IGNORE_CASE)

    fun parse(title: String, extraBrands: List<String> = emptyList()): ParsedFields {
        val text = title.trim()
        if (text.isEmpty()) return ParsedFields()

        val brand = findBrand(text, extraBrands)
        var (material, plusSub) = findMaterial(text)
        val subtypes = findSubtypes(text).toMutableList()
        if (material in listOf("PLA", "PETG", "PA") &&
            ("Carbon Fiber" in subtypes || cfRegex.containsMatchIn(text))
        ) {
            material = "$material-CF"
        }
        if (plusSub != null && plusSub !in subtypes) {
            subtypes.add(0, plusSub)
        }
        val subtype = subtypes.takeIf { it.isNotEmpty() }?.joinToString(" ")

        val (colorName, colorRgba) = findColor(text)
        val finalRgba = findHex(text) ?: colorRgba
        val temps = findNozzleTemps(text)
        val weight = findWeightGrams(text)

        return ParsedFields(
            brand = brand,
            material = material,
            subtype = subtype,
            colorName = colorName,
            rgba = finalRgba,
            nozzleTempMin = temps?.first,
            nozzleTempMax = temps?.second,
            labelWeightGrams = weight,
        )
    }

    private fun findBrand(text: String, extraBrands: List<String>): String? {
        val brandMap: Map<String, String>
        val regex: Regex?
        if (extraBrands.isEmpty()) {
            brandMap = knownBrandMap
            regex = knownBrandRegex
        } else {
            val map = knownBrandMap.toMutableMap()
            val uniq = knownBrandMap.values.toMutableList()
            for (b in extraBrands) {
                val trimmed = b.trim()
                val key = trimmed.uppercase(Locale.ROOT)
                if (trimmed.isEmpty() || map.containsKey(key)) continue
                map[key] = trimmed
                uniq.add(trimmed)
            }
            brandMap = map
            regex = buildBrandRegex(uniq)
        }
        regex ?: return null

        var bestLong: String? = null
        var bestShort: String? = null
        for (match in regex.findAll(text)) {
            val canonical = brandMap[match.value.uppercase(Locale.ROOT)] ?: continue
            if (canonical.length >= 4) {
                if (bestLong == null || canonical.length > bestLong.length) bestLong = canonical
            } else {
                if (bestShort == null || canonical.length > bestShort.length) bestShort = canonical
            }
        }
        return bestLong ?: bestShort
    }

    private fun findMaterial(text: String): Pair<String?, String?> {
        for ((regex, canonical, isPlus) in materialMatchers) {
            if (regex.containsMatchIn(text)) {
                return canonical to (if (isPlus) "Plus" else null)
            }
        }
        return null to null
    }

    private fun findSubtypes(text: String): List<String> {
        val found = mutableListOf<String>()
        for ((regex, canonical) in subtypeMatchers) {
            if (regex.containsMatchIn(text) && canonical !in found) {
                found.add(canonical)
            }
        }
        return found
    }

    private fun findColor(text: String): Pair<String?, String?> {
        dualColorRegex.find(text)?.let { match ->
            val parts = match.value.split('-', '/').map { raw ->
                raw.trim().lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
            if (parts.size == 2) {
                val firstHex = colorHex[parts[0]]
                val secondHex = colorHex[parts[1]]
                if (firstHex != null && secondHex != null) {
                    val chosen = if (parts[0] in clarityModifiers) secondHex else firstHex
                    return "${parts[0]}-${parts[1]}" to "${chosen}FF"
                }
            }
        }

        for ((word, regex, hex) in chromaticColorMatchers) {
            val match = regex.find(text) ?: continue
            if (match.range.first > 0) {
                val prefix = text.substring(0, match.range.first)
                val modMatch = clarityPrefixRegex.find(prefix)
                if (modMatch != null) {
                    val modifier = modMatch.groupValues[1].lowercase(Locale.ROOT)
                        .replaceFirstChar { it.titlecase(Locale.ROOT) }
                    return "$modifier $word" to "${hex}FF"
                }
            }
            return word to "${hex}FF"
        }

        for ((word, regex, hex) in clarityColorMatchers) {
            if (regex.containsMatchIn(text)) return word to "${hex}FF"
        }
        return null to null
    }

    private fun findHex(text: String): String? =
        hexRegex.find(text)?.groupValues?.get(1)?.uppercase(Locale.ROOT)?.plus("FF")

    private fun findNozzleTemps(text: String): Pair<Int, Int>? {
        for (match in tempRangeWithCRegex.findAll(text)) {
            val lo = match.groupValues[1].toIntOrNull() ?: continue
            val hi = match.groupValues[2].toIntOrNull() ?: continue
            if (lo >= 140 && hi <= 360 && lo <= hi) return lo to hi
        }
        for (match in tempSingleWithCRegex.findAll(text)) {
            val temp = match.groupValues[1].toIntOrNull() ?: continue
            if (temp in 140..360) return temp to temp
        }
        for (match in tempBareRangeRegex.findAll(text)) {
            val lo = match.groupValues[1].toIntOrNull() ?: continue
            val hi = match.groupValues[2].toIntOrNull() ?: continue
            if (lo >= 150 && hi <= 320 && (hi - lo) in 5..120) return lo to hi
        }
        return null
    }

    private fun findWeightGrams(text: String): Int? {
        weightKgRegex.find(text)?.let { match ->
            match.groupValues[1].toDoubleOrNull()?.let { return (it * 1000.0).roundToInt() }
        }
        weightGRegex.find(text)?.let { match ->
            match.groupValues[1].toIntOrNull()?.let { return it }
        }
        return null
    }
}
