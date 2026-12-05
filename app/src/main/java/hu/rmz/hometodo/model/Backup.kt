package hu.rmz.hometodo.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Olvasható (nem titkosított) biztonsági mentés (R23).
 *
 * Célja, hogy az adatok egy új alkalmazásverzióba vagy újratelepítés után is átvihetők legyenek,
 * akkor is, ha a háztartás kulcsa elveszett. Visszafelé kompatibilis:
 * - minden későbbi verzió beolvassa a korábbiak mentését (az új mezőknek alapértékük van);
 * - az ismeretlen mezőket és felsorolásértékeket a régebbi verzió is átugorja, így egy újabb mentés is betölthető;
 * - a nyers adatfájl (home.json, illetve az automatikus *.bak.json mentések) is importálható.
 *
 * Az importálás összefésül (CRDT), tehát egy régi mentés sosem írja felül az azóta történt módosításokat.
 */
@Serializable
data class BackupFile(
    val format: String = Backup.FORMAT,
    val version: Int = Backup.VERSION,
    val app: String = "",
    val exportedAt: Long = 0,
    val data: HomeData,
)

object Backup {
    const val FORMAT = "rmz-home-todo-backup"

    /** A mentés formátumának verziója. Csak akkor nő, ha a régi olvasó már nem értené. */
    const val VERSION = 1

    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        prettyPrint = true
        explicitNulls = false
    }

    fun encode(data: HomeData, app: String, now: Long): String =
        json.encodeToString(BackupFile.serializer(), BackupFile(app = app, exportedAt = now, data = data))

    data class Loaded(val data: HomeData, val version: Int, val newer: Boolean)

    /** @throws IllegalArgumentException ha nem mentésfájl. */
    fun decode(text: String): Loaded {
        val root = runCatching { json.parseToJsonElement(text.trimStart('﻿')).jsonObject }.getOrNull()
            ?: throw IllegalArgumentException("A fájl nem olvasható mentés (nem JSON).")
        return when {
            "format" in root -> {
                if (root["format"].toString().trim('"') != FORMAT) throw IllegalArgumentException("Ez nem az Otthoni teendők mentése.")
                val f = runCatching { json.decodeFromJsonElement(BackupFile.serializer(), root) }
                    .getOrElse { throw IllegalArgumentException("A mentés sérült: ${it.message}") }
                Loaded(f.data, f.version, f.version > VERSION)
            }
            looksLikeData(root) -> Loaded(
                runCatching { json.decodeFromJsonElement(HomeData.serializer(), root) }
                    .getOrElse { throw IllegalArgumentException("Az adatfájl sérült: ${it.message}") },
                0, false,
            )
            else -> throw IllegalArgumentException("Ez nem az Otthoni teendők mentése.")
        }
    }

    private fun looksLikeData(o: JsonObject) = listOf("members", "tasks", "shopping", "completions").any { it in o }
}
