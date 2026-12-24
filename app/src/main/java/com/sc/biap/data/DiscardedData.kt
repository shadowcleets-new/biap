/**
 * @file DiscardedData.kt
 * @description Old offline data someone chose to discard: the whole guest database, set aside on
 * this phone for 30 days. The name carries when and how many designs, so listing opens nothing,
 * and starting "bi_database" keeps its photos from the orphan sweep. Never synced.
 */
package com.sc.biap.data

import java.io.File

object DiscardedData {
    const val GUEST = "bi_database.db"

    data class Item(val file: String, val at: Long, val designs: Int)

    private val NAME = Regex("""bi_database_discarded_(\d+)_(\d+)\.db""")

    fun fileName(at: Long, designs: Int) = "bi_database_discarded_${at}_$designs.db"

    /** Where a restored file goes: out of the bin, still on the phone. */
    fun restoredName(file: String) = file.replace("_discarded_", "_restored_")

    fun parse(file: String): Item? = NAME.matchEntire(file)?.let { Item(file, it.groupValues[1].toLong(), it.groupValues[2].toInt()) }

    fun list(dir: File): List<Item> = dir.list().orEmpty().mapNotNull(::parse).sortedByDescending { it.at }

    /** The database and its journal files together, or none of them. Never writes over one. */
    fun move(dir: File, from: String, to: String): Boolean {
        if (!File(dir, from).exists() || File(dir, to).exists()) return false
        val moved = mutableListOf<String>()
        for (suffix in listOf("-wal", "-shm", "")) {
            val source = File(dir, from + suffix)
            if (!source.exists()) continue
            val target = File(dir, to + suffix)
            // A journal left behind by a database that is gone would corrupt this one.
            target.delete()
            if (source.renameTo(target)) {
                moved += suffix
            } else {
                moved.forEach { File(dir, to + it).renameTo(File(dir, from + it)) }
                return false
            }
        }
        return true
    }

    /** Only ever a discarded file. */
    fun delete(dir: File, file: String): Boolean {
        if (parse(file) == null) return false
        listOf("-wal", "-shm").forEach { File(dir, file + it).delete() }
        return File(dir, file).delete()
    }
}
