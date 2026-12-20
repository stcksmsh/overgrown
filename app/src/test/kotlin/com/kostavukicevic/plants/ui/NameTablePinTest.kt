// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.hintFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The compiled asset of the pinned overgrown-data: the reviewed name rows are what add-plant search can find. */
class NameTablePinTest {

    // The asset `:app:compileCareAsset` generates from the submodule; Gradle runs unit tests from the module directory.
    private val db = CareDb.parse(File("build/generated/caredb/caredb.json").readText())

    @Test
    fun exactlyTheTwoHundredEightySevenReviewedNameRowsShip() {
        assertEquals(
            setOf(
                "abelmoschus-esculentus",
                "abies-concolor",
                "abies-koreana",
                "abies-nordmanniana",
                "agapanthus",
                "ageratum-houstonianum",
                "aglaonema",
                "allium-fistulosum",
                "allium-schoenoprasum",
                "allium-tuberosum",
                "alocasia",
                "aloe-vera",
                "amaranthus-caudatus",
                "anethum-graveolens",
                "angelonia",
                "anthriscus-cerefolium",
                "anthurium-andraeanum",
                "antirrhinum-majus",
                "argyranthemum-frutescens",
                "artemisia-absinthium",
                "artemisia-dracunculus",
                "asparagus-setaceus",
                "aspidistra-elatior",
                "asplenium-nidus",
                "aucuba-japonica",
                "beaucarnea-recurvata",
                "berberis",
                "borago-officinalis",
                "bougainvillea",
                "brugmansia",
                "buddleja-davidii",
                "calathea",
                "calendula-officinalis",
                "calibrachoa",
                "callisia-repens",
                "calluna-vulgaris",
                "camellia-japonica",
                "canna",
                "capsicum",
                "capsicum-annuum",
                "capsicum-chinense",
                "caryopteris",
                "caryota-mitis",
                "catharanthus-roseus",
                "cattleya",
                "cattleya-labiata",
                "celosia-argentea",
                "chaenomeles",
                "chaenostoma-cordatum",
                "chamaecyparis-obtusa",
                "chamaecyparis-pisifera",
                "chamaedorea-elegans",
                "chlorophytum-comosum",
                "chrysalidocarpus-lutescens",
                "citrullus-lanatus",
                "citrus-medica",
                "citrus-reticulata",
                "cobaea-scandens",
                "codiaeum-variegatum",
                "coffea-arabica",
                "convolvulus-tricolor",
                "coriandrum-sativum",
                "cornus-alba",
                "cornus-sanguinea",
                "cornus-sericea",
                "cosmos-bipinnatus",
                "cosmos-sulphureus",
                "cotinus-coggygria",
                "cotoneaster",
                "crassula-arborescens",
                "crassula-ovata",
                "cryptomeria-japonica",
                "ctenanthe",
                "cucumis-melo",
                "cucumis-sativus",
                "cucurbita-pepo",
                "cuphea",
                "cyclamen-persicum",
                "dahlia",
                "dasiphora-fruticosa",
                "dendrobium",
                "dendrobium-nobile",
                "deutzia",
                "diascia",
                "dieffenbachia",
                "dracaena",
                "echeveria",
                "epipremnum-aureum",
                "epipremnum-pinnatum",
                "erica-carnea",
                "eriobotrya-japonica",
                "euonymus-fortunei",
                "euphorbia-milii",
                "euphorbia-tirucalli",
                "euphorbia-trigona",
                "felicia-amelloides",
                "ficus-benghalensis",
                "ficus-benjamina",
                "ficus-carica",
                "ficus-elastica",
                "ficus-lyrata",
                "ficus-microcarpa",
                "ficus-religiosa",
                "fittonia",
                "foeniculum-vulgare",
                "forsythia",
                "fuchsia",
                "gasteria",
                "gazania",
                "goeppertia",
                "gomphrena-globosa",
                "graptopetalum",
                "gymnocalycium",
                "hamamelis",
                "haworthia",
                "helianthus-annuus",
                "helichrysum-italicum",
                "helichrysum-petiolare",
                "heliotropium",
                "hibiscus-rosa-sinensis",
                "hibiscus-syriacus",
                "howea-forsteriana",
                "hoya",
                "hydrangea",
                "hydrangea-arborescens",
                "hydrangea-paniculata",
                "hydrangea-quercifolia",
                "hypericum-androsaemum",
                "hypericum-calycinum",
                "hypoestes",
                "hyssopus-officinalis",
                "ilex-aquifolium",
                "ilex-crenata",
                "impatiens-hawkeri",
                "ipomoea-purpurea",
                "ipomoea-tricolor",
                "jasminum-nudiflorum",
                "juniperus",
                "juniperus-chinensis",
                "juniperus-communis",
                "juniperus-horizontalis",
                "juniperus-sabina",
                "juniperus-scopulorum",
                "juniperus-squamata",
                "kalanchoe-blossfeldiana",
                "kalanchoe-daigremontiana",
                "kalanchoe-pinnata",
                "kalanchoe-pumila",
                "kalmia-latifolia",
                "kerria-japonica",
                "lantana-camara",
                "laurus-nobilis",
                "lavandula",
                "levisticum-officinale",
                "lithops",
                "livistona-chinensis",
                "lobelia-erinus",
                "lobularia-maritima",
                "lycianthes-rantonnetii",
                "magnolia-stellata",
                "mammillaria",
                "mandevilla",
                "maranta",
                "melissa-officinalis",
                "mentha",
                "mentha-pulegium",
                "mentha-spicata",
                "mentha-suaveolens",
                "microbiota-decussata",
                "mirabilis-jalapa",
                "monstera-deliciosa",
                "murraya-paniculata",
                "myrtus-communis",
                "nandina-domestica",
                "nemesia",
                "nepeta-cataria",
                "nephrolepis-exaltata",
                "nerium-oleander",
                "olea-europaea",
                "oncidium",
                "opuntia",
                "origanum-majorana",
                "origanum-onites",
                "origanum-vulgare",
                "osteospermum",
                "pachira-aquatica",
                "pachyphytum",
                "pachypodium-lamerei",
                "pandanus",
                "passiflora-caerulea",
                "pelargonium",
                "peperomia",
                "petroselinum-crispum",
                "petunia",
                "phalaenopsis",
                "phalaenopsis-amabilis",
                "phaseolus-coccineus",
                "phaseolus-vulgaris",
                "philadelphus",
                "philodendron",
                "phlebodium-aureum",
                "phlox-drummondii",
                "phoenix-roebelenii",
                "photinia",
                "physalis-peruviana",
                "physalis-philadelphica",
                "physalis-pruinosa",
                "picea-abies",
                "picea-glauca",
                "picea-omorika",
                "picea-orientalis",
                "picea-pungens",
                "pieris",
                "pilea-cadierei",
                "pilea-peperomioides",
                "pinus-heldreichii",
                "pinus-mugo",
                "pinus-parviflora",
                "pittosporum-tobira",
                "platycerium",
                "platycladus-orientalis",
                "plumbago-auriculata",
                "prunus-laurocerasus",
                "pyracantha",
                "radermachera-sinica",
                "ravenea-rivularis",
                "rebutia",
                "rhapis-excelsa",
                "rhododendron",
                "ribes",
                "ribes-sanguineum",
                "rosa",
                "rosa-rugosa",
                "rumex-acetosa",
                "rumex-scutatus",
                "ruta-graveolens",
                "salvia-coccinea",
                "salvia-elegans",
                "salvia-farinacea",
                "salvia-greggii",
                "salvia-leucantha",
                "salvia-officinalis",
                "salvia-rosmarinus",
                "sanguisorba-minor",
                "santolina-chamaecyparissus",
                "sanvitalia-procumbens",
                "satureja",
                "scaevola-aemula",
                "schlumbergera",
                "sedum-morganianum",
                "skimmia",
                "solanum-lycopersicum",
                "solanum-melongena",
                "soleirolia-soleirolii",
                "spathiphyllum",
                "spiraea",
                "spiraea-japonica",
                "spiraea-nipponica",
                "streptocarpus",
                "streptocarpus-ionanthus",
                "stromanthe",
                "syngonium",
                "syringa",
                "tagetes",
                "tagetes-erecta",
                "tagetes-tenuifolia",
                "taxus-baccata",
                "taxus-cuspidata",
                "teucrium-chamaedrys",
                "thuja",
                "thuja-occidentalis",
                "thunbergia",
                "thymus-citriodorus",
                "thymus-serpyllum",
                "thymus-vulgaris",
                "tithonia-rotundifolia",
                "torenia",
                "trachelospermum-jasminoides",
                "tropaeolum-majus",
                "tsuga-canadensis",
                "vaccinium-corymbosum",
                "vanda",
                "verbena",
                "viburnum-opulus",
                "weigela",
                "zamioculcas-zamiifolia",
                "zinnia",
            ),
            db.names.keys,
        )
    }

    @Test
    fun searchingTheShippedAssetForMintFindsTheMenthaSpecies() {
        val hits = searchCare(db, "mint")
        assertTrue(hits.any { it.slug == "mentha" && it.detail == "Mentha" })
    }

    @Test
    fun searchingTheShippedAssetForPeaceLilyFindsTheSpathiphyllumSpecies() {
        val hits = searchCare(db, "peace lily")
        assertTrue(hits.any { it.slug == "spathiphyllum" && it.archetype == "indoor-moisture-loving" && it.label == "peace lily" && it.detail == "Spathiphyllum" })
        // The name row for the same taxon is left out: the species row has the care data.
        assertTrue(hits.none { it.slug == null && it.detail == "Spathiphyllum" })
    }

    @Test
    fun searchingTheShippedAssetForAfricanVioletFindsTheStreptocarpusNameRow() {
        val hits = searchCare(db, "African violet")
        assertTrue(hits.any { it.slug == null && it.archetype == "indoor-moisture-loving" && it.detail == "Streptocarpus ionanthus" })
    }

    @Test
    fun searchingTheShippedAssetForDragonTreeFindsTheDracaenaNameRow() {
        val hits = searchCare(db, "dragon tree")
        assertTrue(hits.any { it.slug == null && it.archetype == "indoor-tropical-foliage" && it.label == "dragon tree" && it.detail == "Dracaena" })
    }

    @Test
    fun searchingTheShippedAssetForLilacFindsTheSyringaNameRow() {
        val hits = searchCare(db, "lilac")
        assertTrue(hits.any { it.slug == null && it.archetype == "outdoor-hardy-flowering-shrub" && it.detail == "Syringa" })
    }

    @Test
    fun searchingTheShippedAssetForGoethePlantFindsTheKalanchoePinnataNameRow() {
        val hits = searchCare(db, "Goethe plant")
        assertTrue(hits.any { it.slug == null && it.archetype == "indoor-succulent" && it.detail == "Kalanchoe pinnata" })
    }

    @Test
    fun searchingTheShippedAssetForMoneyTreeFindsExactlyPachiraAndCrassulaEachWithAHint() {
        val hits = searchCare(db, "money tree")
        assertEquals(2, hits.size)
        assertTrue(hits.all { it.slug == null && it.label.equals("money tree", ignoreCase = true) && it.tellApart.hintFor("en") != null })
        // Name rows carry no slug; the accepted names map back to the shipped row ids.
        val ids = db.names.filterValues { row -> hits.any { it.detail == row.taxon.acceptedName } }.keys
        assertEquals(setOf("pachira-aquatica", "crassula-ovata"), ids)
        assertEquals(listOf("money tree" to hits), sharedNames(hits, "money tree"))
    }

    @Test
    fun searchingTheShippedAssetForTreeGroupsOnlyTheTwoMoneyTrees() {
        val hits = searchCare(db, "tree")
        // Other trees are found too, but share no name with another hit.
        assertTrue(hits.size > 2)
        val groups = sharedNames(hits, "tree")
        assertEquals(listOf("money tree"), groups.map { it.first.lowercase() })
        assertEquals(setOf("Pachira aquatica", "Crassula ovata"), groups.single().second.map { it.detail }.toSet())
    }

    @Test
    fun searchingTheShippedAssetForTheEnglishNamesAddedByData30FindsTheirRows() {
        for ((query, id) in listOf("ponytail palm" to "beaucarnea-recurvata", "sweet alyssum" to "lobularia-maritima", "smokebush" to "cotinus-coggygria")) {
            val hits = searchCare(db, query)
            assertTrue(query, hits.any { it.detail == db.names.getValue(id).taxon.acceptedName })
        }
    }

    @Test
    fun searchingTheShippedAssetForAsparagusFernFindsTheAsparagusSetaceusNameRowAlone() {
        val hits = searchCare(db, "asparagus fern")
        assertEquals(listOf("Asparagus setaceus"), hits.map { it.detail })
        assertEquals(setOf("asparagus-setaceus"), db.names.filterValues { it.taxon.acceptedName == "Asparagus setaceus" }.keys)
        assertEquals(emptyList<Pair<String, List<CareMatch>>>(), sharedNames(hits, "asparagus fern"))
    }

    @Test
    fun searchingTheShippedAssetForWildThymeFindsTheThymusSerpyllumNameRow() {
        val hits = searchCare(db, "wild thyme")
        assertTrue(hits.any { it.slug == null && it.archetype == "outdoor-mediterranean-shrub" && it.label == "wild thyme" && it.detail == "Thymus serpyllum" })
    }
    @Test
    fun aPluralATypoAndEitherSerbianScriptFindTheShippedRows() {
        // D118: "lilies" is "lily", one swapped letter is allowed, and Latin finds the Cyrillic Serbian name.
        assertTrue(searchCare(db, "peace lilies").any { it.detail == "Spathiphyllum" })
        assertEquals("monstera-deliciosa", searchCare(db, "monstrea").first().slug)
        for (query in listOf("muskatla", "muškatla", "мушкатла")) assertEquals(query, "pelargonium", searchCare(db, query).first().slug)
    }

    @Test
    fun theRoseItselfComesBeforeNamesThatOnlyHoldTheLetters() {
        val labels = searchCare(db, "rose").map { it.label }
        assertEquals("rose", labels.first())
        // "Petroselinum" holds "rose" inside a word, so parsley comes last.
        assertEquals("Petroselinum crispum", labels.last())
    }
}
