/**
 * @file OrphanImageCleanupWorker.kt
 * @description Background job that removes local photo files no design or job still points at.
 */
package com.sc.biap.util

import android.content.Context
import androidx.room.Room
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.sc.biap.data.room.AppDatabase
import com.sc.biap.data.room.toDomain
import com.sc.biap.security.DatabaseKey
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

class OrphanImageCleanupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val context = applicationContext
            val dbFolder = context.getDatabasePath("bi_database.db").parentFile ?: return@withContext Result.failure()

            // 1. Find all user database files
            val dbFiles = dbFolder.listFiles { file ->
                file.name.startsWith("bi_database") && file.name.endsWith(".db")
            } ?: emptyArray()

            val activeImagePaths = mutableSetOf<String>()
            // FAIL CLOSED. This used to skip a database it could not open and carry on
            // deleting - so every photo that database referred to looked orphaned and was
            // removed. On the owner's phone that took every local original, and two designs
            // whose upload had not finished lost their only copy. Now one unreadable database
            // means nothing is deleted this run.
            var unreadable = 0

            // 2. Open each database and extract referenced imagePath values
            for (dbFile in dbFiles) {
                try {
                    // A background cleanup worker must never be able to destroy data.
                    // With fallbackToDestructiveMigration this loop could silently wipe a
                    // signed-out user's entire catalogue while merely looking for orphaned
                    // files. Without it, a mismatched database throws, is skipped by the
                    // catch below, and stays intact.
                    val db = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
                        .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                        // Same passphrase as the app: these databases are encrypted now, and
                        // without this the worker simply cannot open them.
                        .openHelperFactory(SupportOpenHelperFactory(DatabaseKey.getOrCreate(context)))
                        .build()
                    // Cover photos, extra photos, JobWork fault/sample photos, and local
                    // profile avatars. Missing any of those would sweep live images off disk.
                    val dao = db.designDao()
                    val converters = com.sc.biap.data.room.Converters()
                    val paths = dao.getAllImagePaths() +
                        dao.getAllExtraImagesRaw()
                            .flatMap { converters.toDesignPhotos(it) }
                            .mapNotNull { it.localPath } +
                        dao.getAllJobWorkImagePaths() +
                        // Photos waiting in the bin. This sweep ages a file from when it was
                        // taken, so an old photo just removed would go on the next run.
                        com.sc.biap.data.Bin.photoPaths(dao.binEntriesOnce().map { it.toDomain() }) +
                        listOfNotNull(
                            dao.getProfileOnce()?.photoRef?.takeIf { !it.startsWith("http") }
                        )
                    activeImagePaths.addAll(collectActiveImageRefs(paths))
                    db.close()
                } catch (e: Exception) {
                    unreadable++
                    android.util.Log.w("OrphanImageCleanup", "Cannot read ${dbFile.name}; deleting nothing", e)
                }
            }
            if (unreadable > 0 || dbFiles.isEmpty()) return@withContext Result.success()

            // 3. Scan local filesDir for orphaned "img_*.jpg" files and delete them
            var deletedCount = 0
            for (imageFile in findOrphanedImageFiles(context.filesDir, activeImagePaths, System.currentTimeMillis())) {
                if (imageFile.delete()) {
                    deletedCount++
                }
            }

            Result.success()
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure()
        }
    }
}

internal fun collectActiveImageRefs(paths: Iterable<String>): Set<String> {
    val active = mutableSetOf<String>()
    for (path in paths) {
        if (path.isBlank()) continue
        active.add(path)
        active.add(File(path).name)
    }
    return active
}

/**
 * Photos no design refers to and that are at least [minAgeMs] old. The age floor protects a
 * photo just taken in an edit that has not been saved yet - nothing refers to it until Save.
 */
internal fun findOrphanedImageFiles(
    filesDir: File,
    activeImagePaths: Set<String>,
    now: Long,
    minAgeMs: Long = ORPHAN_MIN_AGE_MS
): List<File> {
    val images = filesDir.listFiles { file ->
        file.name.startsWith("img_") && file.name.endsWith(".jpg")
    } ?: return emptyList()
    return images.filter { imageFile ->
        imageFile.name !in activeImagePaths &&
            imageFile.absolutePath !in activeImagePaths &&
            now - imageFile.lastModified() >= minAgeMs
    }
}

internal const val ORPHAN_MIN_AGE_MS = 7L * 24 * 60 * 60 * 1000
