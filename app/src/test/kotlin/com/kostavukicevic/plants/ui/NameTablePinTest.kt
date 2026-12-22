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
    fun exactlyTheThreeHundredTwoReviewedNameRowsShip() {
        assertEquals(
            setOf(
                "abelmoschus-esculentus",
                "abies-concolor",
                "abies-koreana",
                "abies-nordmanniana",
                "acer-palmatum",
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
                "bellis-perennis",
                "berberis",
                "borago-officinalis",
                "bougainvillea",
                "brassica-rapa-subsp-chinensis",
                "brugmansia",
                "buddleja-davidii",
                "calathea",
                "calendula-officinalis",
                "calibrachoa",
                "callisia-repens",
                "calluna-vulgaris",
                "camellia-japonica",
                "campanula",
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
                "citrus-japonica",
                "citrus-medica",
                "citrus-reticulata",
                "clematis",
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
                "hedera-helix",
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
                "paeonia",
                "pandanus",
                "passiflora-caerulea",
                "pelargonium",
                "peperomia",
                "persea-americana",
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
                "plumeria",
                "primula",
                "prunus-laurocerasus",
                "punica-granatum",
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
                "viola",
                "weigela",
                "wisteria",
                "yucca",
                "zamioculcas-zamiifolia",
                "zinnia",
            ),
            db.names.keys,
        )
    }

    /**
     * The expected older hits are what searchCare returned on the asset of the data pinned before the 15 name rows of
     * #264: they are all still offered, in the same order, after the new row that has the typed name itself.
     */
    @Test
    fun daisyAndIvyStillOfferThePlantsTheyOfferedBeforeTheFifteenNewNameRows() {
        fun offered(query: String) = searchCare(db, query).map { it.label to it.detail }
        assertEquals(
            listOf("daisy" to "Bellis perennis", "Marguerite daisy" to "Argyranthemum frutescens", "blue daisy bush" to "Felicia amelloides"),
            offered("daisy"),
        )
        assertEquals(listOf("Ivy" to "Hedera helix", "Devil's ivy" to "Epipremnum aureum"), offered("ivy"))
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
    fun searchingTheShippedAssetForTheNamesAddedByData41FindsTheirRows() {
        // English for each of the fifteen plants, then one German and one Serbian name in both scripts.
        for ((query, accepted, archetype) in listOf(
            Triple("avocado", "Persea americana", "outdoor-tender-evergreen"),
            Triple("daisy", "Bellis perennis", "outdoor-annual-bedding"),
            Triple("English ivy", "Hedera helix", "indoor-tropical-foliage"),
            Triple("Japanese maple", "Acer palmatum", "outdoor-hardy-flowering-shrub"),
            Triple("wisteria", "Wisteria", "outdoor-hardy-flowering-shrub"),
            Triple("viola", "Viola", "outdoor-annual-bedding"),
            Triple("peony", "Paeonia", "outdoor-hardy-herbaceous-perennial"),
            Triple("primrose", "Primula", "indoor-moisture-loving"),
            Triple("plumeria", "Plumeria", "outdoor-tender-evergreen"),
            Triple("pomegranate", "Punica granatum", "outdoor-tender-evergreen"),
            Triple("yucca", "Yucca", "indoor-succulent"),
            Triple("kumquat", "Citrus japonica", "outdoor-tender-evergreen"),
            Triple("pak choi", "Brassica rapa subsp. chinensis", "outdoor-leafy-herb"),
            Triple("clematis", "Clematis", "outdoor-hardy-flowering-shrub"),
            Triple("campanula", "Campanula", "outdoor-tender-perennial"),
            Triple("Gänseblümchen", "Bellis perennis", "outdoor-annual-bedding"),
            Triple("божур", "Paeonia", "outdoor-hardy-herbaceous-perennial"),
            Triple("božur", "Paeonia", "outdoor-hardy-herbaceous-perennial"),
        )) {
            // A match has no detail when its label is already the accepted name.
            assertTrue(query, searchCare(db, query).any { it.slug == null && it.archetype == archetype && (it.detail ?: it.label) == accepted })
        }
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
