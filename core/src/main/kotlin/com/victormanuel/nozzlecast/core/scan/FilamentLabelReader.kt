package com.victormanuel.nozzlecast.core.scan

import com.victormanuel.nozzlecast.core.model.MaterialFamily
import java.util.Locale

object FilamentLabelReader {
    data class Reading(
        val text: String,
        val barcodes: List<String> = emptyList(),
    )

    data class LabelColor(
        val name: String? = null,
        val isExplicit: Boolean = false,
        val partHexes: List<String> = emptyList(),
    )

    private val amazonStockRegex = Regex("""^X0[0-9A-Z]{8}$""", RegexOption.IGNORE_CASE)
    private val skuLabelRegex = Regex(
        """^(?:SKU|ARTICLE(?:\s*(?:NO|NUMBER))?|ART\.?\s*NO|ITEM(?:\s*(?:NO|NUMBER))?|MPN|MODEL)\b\.?\s*[:#]?\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val filamentCodeLabelRegex = Regex("""FILAMENT\s*CODE""", RegexOption.IGNORE_CASE)
    private val filamentCodeValueRegex = Regex("""(?<![\d.])\d{5}(?![\d.])""")
    private val filamentCodeLineRegex = Regex("""^\d{5}$""")
    private val measurementSuffixRegex = Regex("""^\d+(?:MM|G|KG|C|F)$""", RegexOption.IGNORE_CASE)
    private val colorLineRegex = Regex("""^(?:COLOU?R|COLOU?R NAME)\s*[:：]\s*""", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("""\s+""")
    private val nonAlnumRegex = Regex("""[^A-Z0-9]+""")

    private val colorShadeModifiers = setOf(
        "dark", "light", "bright", "deep", "pale", "pastel", "neon", "hot",
        "warm", "cool", "royal", "sky", "forest", "midnight", "space", "foggy",
        "baby", "ice",
    )

    val colorHex: Map<String, String> = mapOf(
        "Black" to "000000", "White" to "FFFFFF", "Gray" to "808080", "Grey" to "808080",
        "Silver" to "C0C0C0", "Red" to "FF0000", "Orange" to "FF7F00", "Yellow" to "FFFF00",
        "Green" to "00A000", "Blue" to "0050FF", "Navy" to "001F5C", "Cyan" to "00FFFF",
        "Teal" to "008080", "Purple" to "800080", "Violet" to "7F00FF", "Pink" to "FF69B4",
        "Magenta" to "FF00FF", "Brown" to "7B3F00", "Beige" to "F5F5DC", "Gold" to "D4AF37",
        "Bronze" to "CD7F32", "Copper" to "B87333", "Natural" to "EDE6D6", "Clear" to "EEEEEE",
        "Olive" to "808000", "Lime" to "BFFF00", "Maroon" to "800000", "Turquoise" to "40E0D0",
        "Ivory" to "FFFFF0", "Cream" to "FFFDD0", "Tan" to "D2B48C", "Khaki" to "C3B091",
    )

    fun isAmazonStockCode(code: String): Boolean = amazonStockRegex.matches(code.trim())

    fun codeCandidates(reading: Reading): List<String> {
        val out = mutableListOf<String>()
        fun add(code: String) {
            val trimmed = code.trim()
            if (trimmed.isEmpty() || out.any { it.equals(trimmed, ignoreCase = true) }) return
            out.add(trimmed)
        }

        val decoded = reading.barcodes.map { it.trim() }.filter { it.isNotEmpty() && !isAmazonStockCode(it) }
        for (code in decoded) {
            if (FilamentCode.classify(code).second == FilamentCodeKind.GTIN) add(code)
        }
        FilamentCode.extractBarcode(reading.text)?.let(::add)
        for (code in decoded) add(code)
        for (code in filamentCodes(reading.text)) add(code)
        for (sku in labelledSKUs(reading.text)) add(sku)
        for (token in skuShapedTokens(reading.text)) {
            if (!isAmazonStockCode(token)) add(token)
        }
        return out
    }

    fun split(productAndColor: String, color: String, material: String): Pair<String, String?>? {
        val trimmedColor = color.trim()
        if (trimmedColor.isEmpty() || productAndColor.length <= trimmedColor.length) return null
        if (!productAndColor.lowercase(Locale.ROOT).endsWith(trimmedColor.lowercase(Locale.ROOT))) return null
        var product = productAndColor.dropLast(trimmedColor.length)
        val lastBefore = product.lastOrNull() ?: return null
        if (lastBefore.isLetterOrDigit()) return null
        for (mark in listOf("™", "®", "©")) {
            product = product.replace(mark, "")
        }
        if (material.isNotEmpty()) {
            product = MaterialFamily.strippingMaterialToken(material, product)
        }
        product = whitespaceRegex.replace(product, " ").trim { it.isWhitespace() || it == '-' }
        if (product.lowercase(Locale.ROOT) in colorShadeModifiers) return null
        return trimmedColor to product.takeIf { it.isNotEmpty() }
    }

    /**
     * Bambu Lab boxes print an all-digit five-digit "Filament Code" that both lookup databases
     * index as an article number. Bare numbers are too ambiguous to try unlabelled, so they only
     * become candidates when the label itself is present. OCR often returns the label column and
     * the value column as separate blocks, so when the value is not on the label's own line any
     * line that is exactly five digits is accepted.
     */
    fun filamentCodes(text: String): List<String> {
        val lines = text.lines().map { it.trim() }
        val labelLines = lines.filter { filamentCodeLabelRegex.containsMatchIn(it) }
        if (labelLines.isEmpty()) return emptyList()

        val sameLine = labelLines.mapNotNull { line ->
            val label = filamentCodeLabelRegex.find(line) ?: return@mapNotNull null
            filamentCodeValueRegex.find(line, label.range.last + 1)?.value
        }
        if (sameLine.isNotEmpty()) return sameLine.distinct()
        return lines.filter { filamentCodeLineRegex.matches(it) }.distinct()
    }

    fun labelledSKUs(text: String): List<String> {
        val lines = text.lines().map { it.trim() }
        val out = mutableListOf<String>()
        for (i in lines.indices) {
            val line = lines[i]
            val match = skuLabelRegex.find(line) ?: continue
            val rest = line.substring(match.range.last + 1).trim()
            val value = if (rest.isEmpty() && i + 1 < lines.size) lines[i + 1] else rest
            val token = value.split(' ').firstOrNull()?.takeIf { it.isNotEmpty() } ?: continue
            if (isSkuShaped(token)) out.add(token.uppercase(Locale.ROOT))
        }
        return out
    }

    fun skuShapedTokens(text: String): List<String> {
        return text.split(' ', '\t', '\n', '\r', ',', ';', '(', ')')
            .map { it.trim { ch -> ch == '.' || ch == ':' || ch.isWhitespace() } }
            .filter(::isSkuShaped)
            .map { it.uppercase(Locale.ROOT) }
    }

    private fun isSkuShaped(token: String): Boolean {
        if (token.length !in 5..16) return false
        if (!token.all { it.isLetterOrDigit() || it == '-' }) return false
        if (token.count { it.isDigit() } < 3 || token.none { it.isLetter() }) return false
        return !measurementSuffixRegex.matches(token)
    }

    private val effectRules: List<Pair<List<String>, String>> = listOf(
        listOf("MULTICOLOR", "MULTICOLOUR", "MULTI COLOR", "MULTI COLOUR") to "multicolor",
        listOf("TRI COLOR", "TRI COLOUR", "TRICOLOR", "TRICOLOUR", "TRIPLE COLOR") to "tri-color",
        listOf("DUAL", "DUO", "BICOLOR", "BI COLOR", "TWO COLOR", "COEXTRUSION") to "dual-color",
        listOf("GRADIENT") to "gradient",
        listOf("RAINBOW") to "rainbow",
        listOf("GLOW", "LUMINOUS", "PHOSPHORESCENT") to "glow",
        listOf("GALAXY") to "galaxy",
        listOf("SPARKLE", "GLITTER", "STARRY", "SHIMMER") to "sparkle",
        listOf("SILK") to "silk",
        listOf("WOOD") to "wood",
        listOf("MARBLE") to "marble",
        listOf("METAL", "METALLIC") to "metal",
        listOf("TRANSLUCENT", "TRANSPARENT") to "translucent",
        listOf("MATTE", "MATT") to "matte",
    )

    fun effect(text: String): String? {
        val upper = " " + nonAlnumRegex.replace(text.uppercase(Locale.ROOT), " ") + " "
        for ((words, effect) in effectRules) {
            if (words.any { upper.contains(" $it ") }) return effect
        }
        return null
    }

    fun color(text: String): LabelColor {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            val match = colorLineRegex.find(line)
            if (match != null) {
                val value = line.substring(match.range.last + 1).trim()
                if (value.isNotEmpty() && value.length <= 40) {
                    val parts = colorParts(value)
                    val partHexes = if ((parts?.size ?: 0) >= 2) parts!!.map { it.second } else emptyList()
                    return LabelColor(name = titleCased(value), isExplicit = true, partHexes = partHexes)
                }
            }
        }
        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("(") && !line.startsWith("[")) continue
            val inner = line.trim { it == '(' || it == ')' || it == '[' || it == ']' || it.isWhitespace() }
            val parts = colorParts(inner)
            if (parts != null && parts.size >= 2) {
                val previous = if (i > 0) lines[i - 1] else ""
                val name = if (colorWordHex(previous) != null) {
                    titleCased(previous)
                } else {
                    parts.joinToString("-") { it.first }
                }
                return LabelColor(name = name, partHexes = parts.map { it.second })
            }
        }
        for (line in lines) {
            val parts = colorParts(line)
            if (parts != null && parts.size >= 2) {
                return LabelColor(name = parts.joinToString("-") { it.first }, partHexes = parts.map { it.second })
            }
        }
        return LabelColor()
    }

    private fun colorParts(text: String): List<Pair<String, String>>? {
        val parts = text.split('-', '/', '&', '+').map { it.trim() }
        if (parts.size !in 2..3) return null
        val out = mutableListOf<Pair<String, String>>()
        for (part in parts) {
            val cap = part.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            val hex = colorHex[cap] ?: return null
            out.add(cap to hex)
        }
        return out
    }

    private fun colorWordHex(text: String): String? {
        for (word in text.uppercase(Locale.ROOT).split(nonAlnumRegex).filter { it.isNotEmpty() }) {
            val cap = word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            colorHex[cap]?.let { return it }
        }
        return null
    }

    private fun titleCased(text: String): String {
        val sb = StringBuilder(text.length)
        var capitalizeNext = true
        for (ch in text.lowercase(Locale.ROOT)) {
            if (ch.isLetter()) {
                sb.append(if (capitalizeNext) ch.titlecaseChar() else ch)
                capitalizeNext = false
            } else {
                sb.append(ch)
                capitalizeNext = ch.isWhitespace() || ch == '-' || ch == '/' || ch == '(' || ch == '[' || ch == '&' || ch == '+'
            }
        }
        return sb.toString()
    }
}
