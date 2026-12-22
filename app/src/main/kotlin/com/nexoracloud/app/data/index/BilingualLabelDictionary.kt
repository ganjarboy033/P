package com.nexoracloud.app.data.index

import java.util.Locale

object BilingualLabelDictionary {
    private val map: Map<String, Pair<String, List<String>>> = mapOf(
        "cake" to ("Kue" to listOf("kue", "tart", "bolu", "dessert", "cake")),
        "baked goods" to ("Roti & Kue" to listOf("roti", "kue", "pastry", "bakery")),
        "food" to ("Makanan" to listOf("makanan", "kuliner", "hidangan", "food")),
        "dish" to ("Makanan" to listOf("makanan", "masakan", "kuliner", "dish")),
        "cuisine" to ("Kuliner" to listOf("kuliner", "makanan", "cuisine")),
        "fast food" to ("Cepat Saji" to listOf("makanan", "cepat saji", "burger", "kentang")),
        "drink" to ("Minuman" to listOf("minuman", "kopi", "teh", "drink", "beverage")),
        "coffee" to ("Kopi" to listOf("kopi", "kafe", "minuman", "coffee")),
        "fruit" to ("Buah" to listOf("buah", "segar", "fruit")),
        "beach" to ("Pantai" to listOf("pantai", "laut", "pasir", "ombak", "beach", "shore")),
        "sea" to ("Laut" to listOf("laut", "pantai", "samudra", "sea", "ocean")),
        "ocean" to ("Laut" to listOf("laut", "pantai", "ocean", "sea")),
        "mountain" to ("Gunung" to listOf("gunung", "bukit", "puncak", "mountain", "hill")),
        "sky" to ("Langit" to listOf("langit", "awan", "sky", "cloud")),
        "sunset" to ("Senja" to listOf("senja", "matahari terbenam", "sunset", "sunrise")),
        "nature" to ("Alam" to listOf("alam", "pemandangan", "hutan", "nature")),
        "flower" to ("Bunga" to listOf("bunga", "tanaman", "taman", "flower")),
        "plant" to ("Tanaman" to listOf("tanaman", "pohon", "daun", "plant")),
        "tree" to ("Pohon" to listOf("pohon", "hutan", "alam", "tree")),
        "cat" to ("Kucing" to listOf("kucing", "anabul", "hewan", "cat", "kitten")),
        "dog" to ("Anjing" to listOf("anjing", "hewan", "peliharaan", "dog", "puppy")),
        "bird" to ("Burung" to listOf("burung", "unggas", "bird")),
        "animal" to ("Hewan" to listOf("hewan", "satwa", "animal")),
        "motorcycle" to ("Motor" to listOf("motor", "sepeda motor", "kendaraan", "motorcycle", "scooter")),
        "scooter" to ("Motor" to listOf("motor", "skuter", "scooter")),
        "car" to ("Mobil" to listOf("mobil", "kendaraan", "otomotif", "car", "vehicle")),
        "vehicle" to ("Kendaraan" to listOf("kendaraan", "mobil", "motor", "vehicle")),
        "bicycle" to ("Sepeda" to listOf("sepeda", "gowes", "bicycle")),
        "paper" to ("Dokumen & Struk" to listOf("struk", "nota", "kertas", "dokumen", "receipt", "paper")),
        "receipt" to ("Struk" to listOf("struk", "nota", "belanja", "kwitansi", "receipt")),
        "document" to ("Dokumen" to listOf("dokumen", "berkas", "catatan", "document", "text")),
        "text" to ("Teks & Catatan" to listOf("teks", "tulisan", "dokumen", "struk", "text")),
        "screenshot" to ("Tangkapan Layar" to listOf("tangkapan layar", "screenshot", "layar")),
        "computer" to ("Komputer & Laptop" to listOf("komputer", "laptop", "layar", "pc", "computer")),
        "phone" to ("Ponsel" to listOf("hp", "ponsel", "smartphone", "phone")),
        "building" to ("Bangunan" to listOf("bangunan", "gedung", "rumah", "arsitektur", "building")),
        "architecture" to ("Arsitektur" to listOf("bangunan", "arsitektur", "gedung", "architecture")),
        "room" to ("Ruangan" to listOf("ruangan", "kamar", "interior", "room")),
        "night" to ("Malam" to listOf("malam", "lampu", "night")),
        "selfie" to ("Selfie" to listOf("selfie", "wajah", "potret", "orang")),
        "person" to ("Orang" to listOf("orang", "wajah", "manusia", "person")),
        "smile" to ("Senyum" to listOf("senyum", "orang", "wajah", "smile")),
        "crowd" to ("Keramaian" to listOf("keramaian", "acara", "banyak orang", "crowd")),
        "shoe" to ("Sepatu" to listOf("sepatu", "sandal", "alas kaki", "shoe")),
        "clothing" to ("Pakaian" to listOf("baju", "pakaian", "busana", "clothing")),
        "bag" to ("Tas" to listOf("tas", "ransel", "bag")),
        "sport" to ("Olahraga" to listOf("olahraga", "lari", "bola", "sport")),
    )

    /** Menghasilkan Triple(englishKey, localizedCsvTerms, primaryDisplayName). */
    fun translate(rawLabel: String): Triple<String, String, String> {
        val key = rawLabel.trim().lowercase(Locale.ROOT)
        val entry = map[key]
        return if (entry != null) {
            val allTerms = (listOf(entry.first, key) + entry.second).distinct()
            Triple(key, allTerms.joinToString(", "), entry.first)
        } else {
            val titled = key.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
            Triple(key, "$titled, $key", titled)
        }
    }
}
