// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.TellApart
import java.text.Normalizer
import java.util.Locale

// ---- The add-plant name search (docs/DECISIONS.md D38, D67, D84, D118) -----------------------
// Plain Kotlin with no Android types, so the matching can be tested on the JVM against the shipped care asset.

/**
 * A name search hit: a species, a name-table row, or an archetype by its own name. [label] is the name that matched.
 * Only a species hit has a [slug]; the others give the plant just an archetype. [tellApart] is the row's hint by
 * language, shown when one of [names] is shared with another hit. [names] is every name of the row that matched,
 * [label] first.
 */
internal data class CareMatch(
    val slug: String?,
    val archetype: String,
    val label: String,
    val detail: String?,
    val tellApart: Map<String, TellApart> = emptyMap(),
    val names: List<String> = listOf(label),
    /** [names] as [fold] gives them, in the same order, so grouping by shared name folds nothing per typed letter. */
    val keys: List<String> = names.map(::fold),
)

/** Results shown before the list is cut, unless a shared name needs more (every plant that shares it shows). */
private const val MAX_MATCHES = 8

/** Typed names shorter than this find nothing: one letter matches too much. */
private const val MIN_QUERY = 2

/** Typed names shorter than this are matched only as written, with no letter allowed to differ. */
private const val ONE_EDIT_FROM = 4

/** Typed names this long or longer may differ from a name by two letters; shorter ones by one. */
private const val TWO_EDITS_FROM = 8

/** Serbian Cyrillic in Serbian Latin without diacritics, so a name is found from either script. */
private val SERBIAN_CYRILLIC = mapOf(
    'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'ђ' to "dj", 'е' to "e", 'ж' to "z", 'з' to "z",
    'и' to "i", 'ј' to "j", 'к' to "k", 'л' to "l", 'љ' to "lj", 'м' to "m", 'н' to "n", 'њ' to "nj", 'о' to "o",
    'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ћ' to "c", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c",
    'ч' to "c", 'џ' to "dz", 'ш' to "s",
)

/** Latin letters that Unicode does not split into a base letter and a mark. Đ is written "dj" without diacritics. */
private val LATIN_LETTERS = mapOf('đ' to "dj", 'ł' to "l", 'ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ß' to "ss", 'ı' to "i")

private val MARKS = Regex("\\p{M}+")
private val APOSTROPHES = Regex("['’ʼ`]")
private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

/**
 * A name as the search compares it: lower case, Serbian Cyrillic as Latin, diacritics dropped, apostrophes dropped
 * and every other run of punctuation or spaces as one space. "Muškatla", "Мушкатла" and "muskatla" read the same.
 */
internal fun fold(name: String): String {
    val letters = buildString {
        for (ch in name.lowercase(Locale.ROOT)) append(SERBIAN_CYRILLIC[ch] ?: LATIN_LETTERS[ch] ?: ch.toString())
    }
    val bare = MARKS.replace(Normalizer.normalize(letters, Normalizer.Form.NFD), "")
    return SEPARATORS.replace(APOSTROPHES.replace(bare, ""), " ").trim()
}

/**
 * One folded word as typed and in each singular it could be the plural of, by the English rules for plant names:
 * lilies -> lily, bushes -> bush and bushe, tomatoes -> tomato, roses -> rose, ferns -> fern, cacti -> cactus. Words
 * ending in -ss, -us or -is, and words under [ONE_EDIT_FROM] letters, are only as typed. Only the typed name goes
 * through this: stored names are compared as [fold] gives them, so a name that only looks plural (Abies, pothos) is
 * still found letter by letter.
 */
internal fun singularForms(word: String): List<String> {
    if (word.length < ONE_EDIT_FROM) return listOf(word)
    val stem = word.dropLast(2)
    return listOf(word) + when {
        word == "cacti" -> listOf("cactus")
        word.length > ONE_EDIT_FROM && word.endsWith("ies") -> listOf(word.dropLast(3) + "y")
        word.endsWith("es") && ES_STEMS.any(stem::endsWith) -> listOf(word.dropLast(1), stem)
        word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us") && !word.endsWith("is") -> listOf(word.dropLast(1))
        else -> emptyList()
    }
}

/** Endings after which a plural adds -es rather than -s. */
private val ES_STEMS = listOf("x", "z", "ch", "sh", "ss", "o", "is", "us")

/**
 * The typed name folded, then with every word in its first singular, then its second: the forms a name is matched
 * against. "glimmer lilies" is tried as itself and as "glimmer lily".
 */
internal fun queryForms(typed: String): List<String> {
    val words = fold(typed).split(' ').map(::singularForms)
    val most = words.maxOf { it.size }
    return (0 until most).map { k -> words.joinToString(" ") { it.getOrElse(k) { _ -> it.first() } } }.distinct()
}

/** Two names are the same name when they fold the same: case, script and diacritics aside. */
internal fun sameName(a: String, b: String): Boolean = fold(a) == fold(b)

/** Letters a typed name of [length] letters may get wrong and still match. */
internal fun allowedEdits(length: Int): Int = when {
    length < ONE_EDIT_FROM -> 0
    length < TWO_EDITS_FROM -> 1
    else -> 2
}

/**
 * Edits (a letter added, dropped or changed, or two neighbours swapped) between [a] and [b]: the optimal string
 * alignment distance. Anything above [max] is returned as [max] + 1.
 */
internal fun editDistance(a: String, b: String, max: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > max) return max + 1
    val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var best = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) best = minOf(best, d[i - 2][j - 2] + 1)
            d[i][j] = best
        }
    }
    return minOf(d[a.length][b.length], max + 1)
}

/**
 * The fewest edits between the typed [query] and the start of any word of [name] (both folded),
 * so a name half typed with a slip still finds its plant. Above [max] is [max] + 1.
 */
internal fun typoDistance(query: String, name: String, max: Int): Int {
    val n = query.length
    var best = max + 1
    var start = 0
    while (start < name.length) {
        val rest = name.substring(start)
        for (len in maxOf(1, n - max)..minOf(rest.length, n + max)) best = minOf(best, editDistance(query, rest.take(len), max))
        val space = name.indexOf(' ', start)
        start = if (space < 0) name.length else space + 1
    }
    return best
}

/** One searchable row of the care asset, before it is matched. */
private class Row(
    val kind: Int,
    val slug: String?,
    val archetype: String,
    val accepted: String?,
    val names: List<String>,
    val tellApart: Map<String, TellApart>,
) {
    /** [names] as [fold] gives them, worked out once per care asset rather than once per typed letter. */
    val keys = names.map(::fold)
}

/** The rows of the last care asset searched: the shipped one, so this is worked out once per process. */
@Volatile
private var rowCache: Pair<CareDb, List<Row>>? = null

private fun rows(db: CareDb): List<Row> {
    rowCache?.let { (cached, rows) -> if (cached === db) return rows }
    fun names(commonNames: Map<String, List<CommonName>>, accepted: String) = (commonNames.values.flatten().map { it.name } + accepted).distinct()
    val rows = db.species.map { (slug, s) -> Row(0, slug, s.archetype, s.taxon.acceptedName, names(s.commonNames, s.taxon.acceptedName), s.tellApart) } +
        db.names.values.map { n -> Row(1, null, n.archetype, n.taxon.acceptedName, names(n.commonNames, n.taxon.acceptedName), n.tellApart) } +
        db.archetypes.map { (id, a) -> Row(2, null, id, null, listOf(a.name), emptyMap()) }
    rowCache = db to rows
    return rows
}

private fun isCyrillic(s: String) = s.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.CYRILLIC }

/**
 * Hits for [score], which gives each name key of a row ([Row.keys]) a rank (lower is better) or null when it does not
 * match. Species
 * come before name rows, then archetypes, within a rank. A name row for a taxon whose species already matched is left
 * out: the species row has the care data.
 */
private fun matches(rows: List<Row>, typed: String, score: (String) -> Int?): List<Pair<Int, CareMatch>> {
    val cyrillic = isCyrillic(typed)
    val speciesTaxa = HashSet<String>()
    return rows.mapNotNull { r ->
        if (r.kind == 1 && r.accepted in speciesTaxa) return@mapNotNull null
        val scored = r.names.indices.mapNotNull { i -> score(r.keys[i])?.let { Triple(r.names[i], r.keys[i], it) } }
        if (scored.isEmpty()) return@mapNotNull null
        if (r.kind == 0) speciesTaxa += r.accepted!!
        // A name in the script the person typed labels the row, even when one in the other script matches better.
        val sorted = scored.sortedWith(compareBy({ isCyrillic(it.first) != cyrillic }, { it.third }))
        val label = sorted.first().first
        val match = CareMatch(r.slug, r.archetype, label, r.accepted?.takeIf { it != label }, r.tellApart, sorted.map { it.first }, sorted.map { it.second })
        scored.minOf { it.third } to match
    }.sortedBy { it.first }
}

/**
 * Species, then name-table rows, both by common names and accepted name, then archetypes by name. A name matches when
 * it holds the typed name, ignoring case, script, diacritics and plural endings ([queryForms]): a name that is the
 * typed name first, then one holding it as a whole word, then one with a word starting with it, then one holding it
 * inside a word ("rose" in "Petroselinum"). Only when
 * nothing matches that way are names allowed to differ from the typed name by a letter or two ([allowedEdits]), the
 * closest first.
 * At most [MAX_MATCHES], except that every plant sharing a matched name with a shown one is shown too, so a
 * [sharedNames] group is never cut.
 */
internal fun searchCare(db: CareDb?, query: String): List<CareMatch> {
    val typed = query.trim()
    if (db == null || typed.length < MIN_QUERY) return emptyList()
    val forms = queryForms(typed)
    if (forms.first().length < MIN_QUERY) return emptyList()
    val all = rows(db)
    var hits = matches(all, typed) { key -> forms.mapNotNull { q -> rank(key, q) }.minOrNull() }
    if (hits.isEmpty()) {
        val max = allowedEdits(forms.first().length)
        if (max > 0) hits = matches(all, typed) { key -> forms.minOf { q -> typoDistance(q, key, max) }.takeIf { it <= max } }
    }
    val found = hits.map { it.second }
    // Every hit sharing a matched name with a shown one shows too, and so on from those, so the cap never cuts a
    // shared-name group however [sharedNames] later groups the shown list (D162).
    val shown = found.take(MAX_MATCHES).toMutableSet()
    val keys = shown.flatMapTo(HashSet()) { it.keys }
    while (true) {
        val more = found.filter { it !in shown && it.keys.any(keys::contains) }
        if (more.isEmpty()) break
        shown += more
        more.flatMapTo(keys) { it.keys }
    }
    return found.filter { it in shown }
}

/** How well folded [key] holds folded [q]: 0 the whole name, 1 a whole word, 2 a word's start, 3 inside a word. */
private fun rank(key: String, q: String): Int? {
    if (key == q) return 0
    var best: Int? = null
    var at = key.indexOf(q)
    while (at >= 0) {
        val wordStart = at == 0 || key[at - 1] == ' '
        val wordEnd = at + q.length == key.length || key[at + q.length] == ' '
        val r = if (!wordStart) 3 else if (wordEnd) 1 else 2
        if (best == null || r < best) best = r
        if (r == 1) break
        at = key.indexOf(q, at + 1)
    }
    return best
}

/**
 * Hits that share a matched name, the same by [sameName]: one common name for different plants (D84), each with
 * that name. The shown label is only a row's first matching name, so "tree" can label one money tree "friendship tree";
 * the group is on any name the rows share. The typed name is tried first, then longer names before shorter, and each
 * hit is in one group at most.
 */
internal fun sharedNames(matches: List<CareMatch>, query: String): List<Pair<String, List<CareMatch>>> {
    val q = fold(query)
    val byName = LinkedHashMap<String, MutableList<CareMatch>>()
    for (m in matches) for (k in m.keys.distinct()) byName.getOrPut(k) { mutableListOf() } += m
    val left = matches.toMutableSet()
    return byName.entries.filter { it.value.size > 1 }.sortedWith(compareBy({ it.key != q }, { -it.key.length }))
        .mapNotNull { (name, members) ->
            val group = members.filter { it in left }
            if (group.size < 2) return@mapNotNull null
            left.removeAll(group.toSet())
            group.first().let { it.names[it.keys.indexOf(name)] } to group
        }
}

// ---- Plants the care model cannot predict (docs/DECISIONS.md D153) --------------------------------

/**
 * A plant whose watering does not follow the soil-in-a-pot model, found by name. [names] are whole names, [words] the
 * one word that tells the plant apart ("bamboo"), so typing it still gets the line. It lives here, not in the data
 * repo, whose name rows need an archetype.
 */
internal enum class Unsupported(val names: List<String>, val words: List<String>, val genus: String? = null) {
    AirPlant(listOf("air plant", "tillandsia"), emptyList(), genus = "tillandsia"),
    LuckyBamboo(listOf("lucky bamboo", "dracaena sanderiana", "dracaena braunii", "ribbon dracaena"), listOf("bamboo")),
    Flytrap(listOf("venus flytrap", "dionaea muscipula", "Венерина мухоловка"), listOf("flytrap", "dionaea"), genus = "dionaea"),
}

/** Typed names shorter than this match an unsupported name only whole, so "air" alone says nothing. */
private const val UNSUPPORTED_PREFIX_FROM = 4

/**
 * The unsupported plants [query] names, by the same folding, plural endings and letter slips as [searchCare]. A name
 * matches when it is the typed name, starts with it (once it is [UNSUPPORTED_PREFIX_FROM] letters long, and only a whole
 * word or a typed phrase, so "dracaena" alone is not lucky bamboo) or is a
 * slip or two away from it ("venus fly trap").
 */
internal fun unsupportedFor(query: String): List<Unsupported> {
    val typed = query.trim()
    if (typed.length < MIN_QUERY) return emptyList()
    val forms = queryForms(typed)
    if (forms.first().length < MIN_QUERY) return emptyList()
    return Unsupported.entries.filter { u ->
        // Any species or cultivar of the genus, named by its first word. Dracaena has no genus here: most are supported.
        (u.genus != null && forms.any { it.substringBefore(' ') == u.genus }) ||
            (u.names + u.words).map(::fold).any { key ->
            forms.any { q ->
                key == q || (q.length >= UNSUPPORTED_PREFIX_FROM && key.startsWith(q) && (' ' in q || ' ' !in key)) ||
                    (allowedEdits(q.length).let { max -> max > 0 && editDistance(q, key, max) <= max })
            }
        }
    }
}
