package app.ridefilter

object VehicleMatcher {
    private val separators = Regex("""[\s\p{Z}·•‐‑–—-]+""")
    fun normalize(value: String) = value.uppercase().replace(separators, "")
    fun valid(word: String) = word.any(Char::isLetter) && !(word.length == 1 && word[0] in 'A'..'Z')
    fun hit(lines: List<String>, words: Set<String>): String? {
        val text = lines.joinToString("\n", transform = ::normalize)
        return words.firstOrNull { normalize(it).let { key -> valid(key) && key in text } }
    }
}

object BlacklistParser {
    private val bullet = Regex("""^(?:\d+[.、]|[-•])\s*""")
    private val code = Regex("""[A-Z]{2,}\d+[A-Z0-9]*$""")
    private val power = Regex("(EV|DMI)$")
    private val series = Regex("""(.+?)(\d+(?:·\d+)+)""")
    private val group = Regex("""([^()]+)\(([^()]*)\)""")

    fun parse(notes: String): Set<String> = buildSet {
        fun addWord(value: String) {
            val clean = VehicleMatcher.normalize(value)
            val word = clean.replace(power, "").takeIf { it.length >= 3 } ?: clean
            if (VehicleMatcher.valid(word)) add(word)
        }
        fun entry(raw: String) {
            val item = raw.trim()
            val normalized = VehicleMatcher.normalize(item)
            if (platePattern.matches(normalized)) {
                add(normalized)
                return
            }
            val parts = group.matchEntire(item)
            if (parts != null) {
                val brand = parts.groupValues[1].trim()
                if (brand.endsWith("汽车")) addWord(brand.removeSuffix("汽车"))
                else parts.groupValues[2].split('/', '、').map(String::trim).filter(String::isNotEmpty)
                    .forEach { addWord(brand + it.removePrefix(brand)) }
                return
            }
            series.matchEntire(item)?.let { match ->
                match.groupValues[2].split('·').forEach { addWord(match.groupValues[1] + it) }
                return
            }
            val word = normalized.removePrefix("东风").takeIf { normalized.startsWith("东风风神") } ?: normalized
            when {
                word.startsWith("广汽埃安") -> {
                    addWord("埃安")
                    addWord(word.removePrefix("广汽埃安"))
                }
                else -> addWord(code.find(word)?.value ?: word)
            }
        }
        notes.lineSequence().forEach { raw ->
            val line = raw.substringBefore("—").substringBefore("--").trim().replace(bullet, "")
                .replace('（','(').replace('）',')')
            if (line.endsWith(':') || line.endsWith('：')) return@forEach
            var depth = 0
            var start = 0
            line.forEachIndexed { i, c ->
                when (c) {
                    '(' -> depth++
                    ')' -> depth--
                    '/', '、' -> if (depth == 0) {
                        entry(line.substring(start,i))
                        start = i + 1
                    }
                }
            }
            entry(line.substring(start))
        }
    }
}
