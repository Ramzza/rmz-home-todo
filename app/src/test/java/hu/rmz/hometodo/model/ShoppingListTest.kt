package hu.rmz.hometodo.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private fun store(dev: String, t0: Long = 1_000): HomeStore {
    var t = t0
    return HomeStore(HomeData(), dev, persist = {}, now = { t++ }).also { it.seedDefaults() }
}

private const val LIDL = "store-2"

/** R34: állandó bevásárlólista. */
class PermanentListTest {
    private fun HomeStore.only() = data.value.liveShopping.single()

    @Test
    fun addingATickedItemNeedsItAgainInsteadOfDuplicating() {
        val s = store("A")
        s.edit { addShop("Bio tej", 1.0, "l", LIDL, "anna", "Tejtermékek") }
        val id = s.only().id
        s.edit { setBought(id, true, "anna") }
        assertTrue(s.data.value.openShopItems(LIDL).isEmpty())
        s.edit { addShop(" bio  TEJ", 3.0, "l", LIDL, "bela") }
        val i = s.only()
        assertEquals(listOf(id, "Bio tej", 3.0, false, 0L, "bela", "Tejtermék"), listOf(i.id, i.name, i.amount, i.bought, i.boughtAt, i.addedBy, i.section))
        // más üzletben külön tétel
        s.edit { addShop("bio tej", 1.0, "l", null) }
        assertEquals(2, s.data.value.liveShopping.size)
    }

    @Test
    fun needShopKeepsTheRememberedQuantity() {
        val s = store("A")
        s.edit { addShop("liszt", 2.0, "kg", LIDL); setBought(data.liveShopping.single().id, true, "a") }
        s.edit {
            assertFalse(needShop("liszt", null, "b"))
            assertFalse(needShop("cukor", LIDL, "b"))
            assertTrue(needShop("Liszt", LIDL, "b"))
        }
        assertEquals(listOf("2 kg", false, "b"), listOf(s.only().qtyText, s.only().bought, s.only().addedBy))
    }

    /** A korábbi verziók több megvett példányt is hagyhattak ugyanabból a tételből. */
    @Test
    fun oldDuplicatesShowOnceAndAreDeletedTogether() {
        val s = store("A")
        s.edit {
            put(ShopItem("1", "tej", bought = true, storeId = LIDL))
            put(ShopItem("2", "Tej", bought = true, storeId = LIDL))
            put(ShopItem("3", "tej", bought = true))
        }
        assertEquals(setOf("2", "3"), s.data.value.shopList.map { it.id }.toSet())
        s.edit { setBought("1", false, null) }
        assertEquals(setOf("1", "3"), s.data.value.shopList.map { it.id }.toSet())
        s.edit { deleteShop("1") }
        assertEquals(listOf("3"), s.data.value.liveShopping.map { it.id })
    }

    @Test
    fun editKeepsMissingQuantityButCannotClearANumber() {
        val s = store("A")
        s.edit { put(ShopItem("k", "krumpli", qty = "kis adag")); addShop("liszt", 1.0, "kg") }
        s.edit { updateShop("k", "burgonya", null, "db", LIDL, "Zöldségek") }
        val k = s.data.value.shopping["k"]!!
        assertEquals(listOf("burgonya", "kis adag", LIDL, "Zöldség"), listOf(k.name, k.qtyText, k.storeId, k.section))
        val liszt = s.data.value.liveShopping.single { it.name == "liszt" }
        s.edit { updateShop(liszt.id, "liszt", null, "kg", null) }
        assertEquals(liszt, s.data.value.shopping[liszt.id])
        s.edit { updateShop("k", "burgonya", 2.0, "kg", LIDL) }
        assertEquals("2 kg" to "Zöldség", s.data.value.shopping["k"]!!.let { it.qtyText to it.section })
    }

    /** R36: a kért alap kategóriák, majd a sajátok; ugyanaz a név más írásmóddal nem lesz külön kategória. */
    @Test
    fun categoriesAreBuiltInPlusOwn() {
        val s = store("A")
        for (c in listOf("Zöldség", "Gyümölcs", "Felvágott", "Fagyasztó", "Kamra", "Háztartás/tisztálkodás", "Édesség")) assertTrue(c, c in s.data.value.shopCategories)
        s.edit {
            addShop("táp", 1.0, category = "Kisállat")
            addShop("alom", 1.0, category = " kisállat ")
            addShop("sonka", 1.0, category = "FELVÁGOTT")
        }
        assertEquals(ShopCategories + "Kisállat", s.data.value.shopCategories)
        assertEquals(listOf("Kisállat", "Kisállat", "Felvágott"), listOf("táp", "alom", "sonka").map { n -> s.data.value.liveShopping.single { it.name == n }.category })
        // a kategória le is vehető
        val ham = s.data.value.liveShopping.single { it.name == "sonka" }
        s.edit { updateShop(ham.id, "sonka", 1.0, "db", null, "") }
        assertEquals("", s.data.value.shopping[ham.id]!!.category)
    }

    /** Az 1.5.0-ban már betöltött tételek részlege az új kategórianéven látszik. */
    @Test
    fun oldSectionNamesShowAsTheNewCategories() {
        val old = listOf("Zöldségek", "Tejtermékek", "Fagyasztott", "Tartós élelmiszer", "Háztartás", "Üveges")
        assertEquals(
            listOf("Zöldség", "Tejtermék", "Fagyasztó", "Kamra", "Háztartás/tisztálkodás", "Üveges"),
            old.map { ShopItem("x", "x", section = it).category },
        )
    }
}

/** R35: betöltés táblázatból. */
class ShopCsvTest {
    @Test
    fun parsesSheetExport() {
        val p = ShopCsv.parse(
            "﻿pipa,mennyiség ,mértékegység ,Tétel,kategória,üzlet\r\n" +
                "TRUE,1 köt.,,petrezselyem zöld ,ZÖLDSÉGEK,Lidl\r\n" +
                "FALSE,2,cs,\"liszt, \"\"00\"\"-ás\",,Lidl\r\n" +
                ",kis adag,,tejföl,Kisállat,\r\n" +
                "IGAZ,,db,nyúlhús,,\r\n" +
                "TRUE,\"0,75\",L,szappan,,\r\n" +
                "TRUE,1 üveg ,L,víz\r\n" +
                "TRUE,20,,tojás,,\r\n" +
                "TRUE,3,,,,\r\n" +
                ",,,,,\r\n",
        )
        assertEquals(1, p.skipped)
        assertEquals(
            listOf(
                ShopCsv.Row("petrezselyem zöld", "Lidl", "Zöldség", false, 1.0, "kötés", "1 kötés"),
                ShopCsv.Row("liszt, \"00\"-ás", "Lidl", "", true, 2.0, "csomag", "2 csomag"),
                ShopCsv.Row("tejföl", "", "Kisállat", true, null, "", "kis adag"),
                ShopCsv.Row("nyúlhús", needed = false),
                ShopCsv.Row("szappan", needed = false, amount = 0.75, unit = "l", qty = "0,75 l"),
                ShopCsv.Row("víz", needed = false, amount = 1.0, unit = "üveg", qty = "1 üveg"),
                ShopCsv.Row("tojás", needed = false, amount = 20.0, unit = "db", qty = "20 db"),
            ),
            p.rows,
        )
    }

    @Test
    fun acceptsSemicolonsAndAnyColumnOrder() {
        val r = ShopCsv.parse("üzlet;tétel;pipa\nPiac;alma, piros;x").rows.single()
        assertEquals(ShopCsv.Row("alma, piros", "Piac", needed = false), r)
    }

    @Test
    fun rejectsOtherFiles() {
        assertThrows(IllegalArgumentException::class.java) { ShopCsv.parse("") }
        assertThrows(IllegalArgumentException::class.java) { ShopCsv.parse("{\"format\":\"x\"}") }
        assertThrows(IllegalArgumentException::class.java) { ShopCsv.parse("pipa,mennyiség\nTRUE,1") }
        // nem UTF-8 (a hibás bájtok helyén U+FFFD áll)
        assertThrows(IllegalArgumentException::class.java) { ShopCsv.parse("tétel\nkörte".toByteArray(Charsets.ISO_8859_1).decodeToString()) }
    }

    private val rows = ShopCsv.parse(
        "pipa,mennyiség,tétel,részleg,üzlet\nTRUE,1 l,tej,Tejtermékek,lidl\n,,kenyér,,Pékség\nTRUE,1,só,,Általános\nTRUE,1,Tej,,Lidl\n",
    ).rows

    @Test
    fun importUsesExistingStoresAndLeavesKnownItemsAlone() {
        val s = store("A")
        s.edit { addShop("Só", 5.0, "kg") }
        val salt = s.data.value.liveShopping.single()
        var r: ShopImport? = null
        s.edit { r = importShop(rows) }
        assertEquals(ShopImport(added = 2, known = 2, needed = 1), r)
        val d = s.data.value
        assertEquals(salt, d.shopping[salt.id])
        assertEquals(LIDL, d.liveShopping.single { it.name == "tej" }.storeId)
        assertEquals(listOf("kenyér"), d.openShopItems(d.liveStores.single { it.name == "Pékség" }.id).map { it.name })
        assertEquals(DefaultStores.size + 1, d.liveStores.size)
        // újra betöltve semmi sem változik, az átnevezett tétel sem jön létre újra
        val milk = d.liveShopping.single { it.name == "tej" }
        s.edit { updateShop(milk.id, "bio tej", 1.0, "l", LIDL) }
        val before = s.data.value
        s.edit { r = importShop(rows) }
        assertEquals(0, r!!.added)
        assertEquals(before, s.data.value)
    }

    @Test
    fun importRestoresDeletedItems() {
        val s = store("A")
        s.edit { importShop(rows) }
        s.edit { data.liveShopping.forEach { deleteShop(it.id) }; deleteStore(data.liveStores.last().id) }
        s.edit { importShop(rows) }
        assertEquals(setOf("tej", "kenyér", "só"), s.data.value.liveShopping.map { it.name }.toSet())
        assertEquals("Pékség", s.data.value.liveStores.last().name)
    }

    /** Mindkét telefonon betöltve, szinkron után sincs minden kétszer, és nincs ütközés. */
    @Test
    fun importOnBothPhonesMergesWithoutDuplicatesOrConflicts() {
        val a = store("A"); val b = store("B", t0 = 9_000)
        a.edit { importShop(rows) }
        b.edit { importShop(rows) }
        a.mergeRemote(b.data.value); b.mergeRemote(a.data.value)
        assertEquals(a.data.value, b.data.value)
        assertEquals(3, a.data.value.liveShopping.size)
        assertEquals(1, a.data.value.liveStores.count { it.name == "Pékség" })
        assertTrue(a.data.value.conflicts().isEmpty())
    }

    /** R23: a régi adatban nincs kategória. */
    @Test
    fun oldDataHasNoCategory() {
        val d = Backup.decode("""{"shopping":{"s":{"id":"s","name":"alma","qty":"2 kg","stamp":{"t":8,"d":"X"}}}}""").data
        assertEquals("", d.shopping["s"]!!.category)
        assertNull(d.shopping["s"]!!.storeId)
    }
}
