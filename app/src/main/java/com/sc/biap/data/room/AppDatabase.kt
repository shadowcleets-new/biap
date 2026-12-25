/**
 * @file AppDatabase.kt
 * @description The encrypted Room database and every schema migration from v3 to the current version.
 */
package com.sc.biap.data.room

import android.content.Context
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteTableLockedException
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.sc.biap.security.DatabaseKey
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver

@Database(
    entities = [
        DesignEntity::class,
        SizeInventoryEntity::class,
        GlobalCustomFieldEntity::class,
        DeletedDesignEntity::class,
        DeletedCustomFieldEntity::class,
        UserProfileEntity::class,
        OrderEntity::class,
        DeletedOrderEntity::class,
        BatchEntity::class,
        KarigarEntity::class,
        DeletedKarigarEntity::class,
        ActivityEntity::class,
        DeletedActivityEntity::class,
        JobWorkEntity::class,
        DeletedJobWorkEntity::class,
        DesignChangeEntity::class,
        BinEntryEntity::class
    ],
    version = 13,
    exportSchema = true
)
@ColumnTypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun designDao(): DesignDao

    companion object {
        /**
         * The one way to open a database file, so none is ever opened without its key.
         *
         * Encrypted at rest with SQLCipher. Previously this was plain SQLite, so a copy of the
         * file handed over every design, cost price and margin in the business to anyone who
         * could read app storage. The passphrase is random per install and sealed in the Android
         * Keystore, so a copied database is useless without the phone it came from.
         *
         * NO fallbackToDestructiveMigration: a missing migration used to wipe the catalogue
         * silently and call it success. Now the first use throws and the file stays intact.
         */
        fun open(context: Context, name: String): AppDatabase = Room.databaseBuilder<AppDatabase>(context, name)
            // Write-ahead logging in both places. Left alone, Room picks another mode on low-memory
            // phones, and changing the mode fails while another copy of the file is open.
            .setDriver(SQLCipherDriver(DatabaseKey.getOrCreate(context), null, null, true))
            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
            .addMigrations(*ALL_MIGRATIONS)
            .build()

        /**
         * v3 -> v4: image pointer columns.
         *
         * `imageRef` is the Storage key of the current image version. Replacing a photo
         * writes a NEW key and repoints this column, so a blob is never overwritten in
         * place - a failed upload cannot destroy the existing image, and the URL changing
         * is what keeps on-device image caches from serving a stale photo forever.
         *
         * `imageUpdatedAt` exists so the image pointer merges INDEPENDENTLY of the rest of
         * the design. Without it, someone editing a price would carry their older photo
         * reference along with the record and clobber a newer photo.
         *
         * Purely additive: three nullable/defaulted columns, no data rewritten, no rows
         * touched. Existing designs keep their local `imagePath` and simply have no remote
         * version yet.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE designs ADD COLUMN imageRef TEXT")
                connection.execSQL("ALTER TABLE designs ADD COLUMN imageUpdatedAt INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE designs ADD COLUMN imageUpdatedBy TEXT")
            }
        }

        /**
         * v4 -> v5: the signed-in person's own profile.
         *
         * A new table only - nothing existing is read, rewritten or dropped, so a failure
         * here cannot cost a design. One row, keyed by a constant, because the database is
         * already per-identity and therefore already describes exactly one person.
         *
         * No access-level column, deliberately: a role stored in the user's own database is
         * a role the user can edit. That lives in Firestore where only an admin may write it.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS user_profile (
                        id INTEGER NOT NULL PRIMARY KEY,
                        firstName TEXT NOT NULL DEFAULT '',
                        lastName TEXT NOT NULL DEFAULT '',
                        age TEXT NOT NULL DEFAULT '',
                        designation TEXT NOT NULL DEFAULT '',
                        photoRef TEXT,
                        updatedAt INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v5 -> v6: archiving, which replaced deletion as the way to retire a design.
         *
         * Two columns rather than one. `archivedAt` is the state (0 = active);
         * `archiveUpdatedAt` records when that state last changed, so sync can resolve the
         * flag on its own clock. Without the second column, a device editing a price while
         * holding a stale archive state would drag it along and silently un-archive the
         * design - the same trap the image pointer already avoids.
         *
         * Purely additive, defaulted to 0, so every existing design reads as active.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE designs ADD COLUMN archivedAt INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE designs ADD COLUMN archiveUpdatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v6 -> v7: orders, and the tombstones for cancelled ones.
         *
         * Two new tables only. Nothing existing is read, rewritten or dropped, so a failure
         * here cannot cost a design - the same shape as the profile migration.
         *
         * `lines` is a JSON text column rather than a child table: a line is only ever read
         * as part of its order, never queried on its own, so a foreign key and a cascade
         * rule would be structure with no query behind it.
         *
         * `deleted_orders` exists for the same reason `deleted_designs` does. Cancelling an
         * order without recording that it was cancelled means the next sync finds it still
         * present in the backup and puts it straight back - and, because cancelling returns
         * its pieces to stock, that would double-count the stock too.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS orders (
                        id TEXT NOT NULL PRIMARY KEY,
                        createdAt INTEGER NOT NULL,
                        lines TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deleted_orders (
                        orderId TEXT NOT NULL PRIMARY KEY,
                        deletedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v7 -> v8: photographs beyond the cover.
         *
         * Two columns, both defaulted, nothing existing read or rewritten. Every design keeps
         * its cover exactly where it was in `imagePath`/`imageRef` and simply gains an empty
         * list of extras - which is also why a build predating this still shows the main
         * photo of every design rather than nothing at all.
         *
         * `extraImagesUpdatedAt` is the second column for the same reason the image and
         * archive pointers each have one: adding a photo and editing a price are separate
         * facts, and whole-record last-write-wins would let one silently undo the other.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE designs ADD COLUMN extraImages TEXT NOT NULL DEFAULT '[]'")
                connection.execSQL("ALTER TABLE designs ADD COLUMN extraImagesUpdatedAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v8 -> v9: batches, and the workshop's people.
         *
         * Five new tables and not one existing column touched, so a failure here cannot cost
         * a design, a price or a piece of stock - the same shape as the orders and profile
         * migrations before it.
         *
         * WHAT IS NOT HERE, DELIBERATELY: no backfill. Designs that already hold stock get no
         * batch rows, so their sizes read as "stock, but no batch history" rather than being
         * handed an invented batch 1 dated today that nobody ever made. The first real refill
         * starts the history honestly. DataRepository treats an empty ledger for a size as
         * "unbatched" and leaves the stock column alone, which is why the catalogue and the
         * order path keep working untouched for every design that existed before today.
         *
         * `batches` cascades from designs and has no tombstone table: nothing deletes a batch
         * on its own, because emptying a size sets `remaining` to 0 and keeps the row.
         */
        /**
         * v10: goods out with karigars.
         *
         * No backfill, deliberately. Nothing in the old data records that pieces left the
         * building, and inventing consignments to explain stock that moved for other reasons
         * would put fiction in a ledger whose whole value is being believed.
         */

/**
         * v11: job work grows from one kind to four.
         *
         * Added as columns with defaults rather than as a new table, because every existing
         * row IS one of the four - a consignment of finished stock sent out for work - and
         * splitting them would have meant two places to look for the same question.
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE job_work ADD COLUMN kind TEXT NOT NULL DEFAULT 'OUTWORK'")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN lotId TEXT NOT NULL DEFAULT ''")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN designName TEXT NOT NULL DEFAULT ''")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN batchNumber INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN outcome TEXT NOT NULL DEFAULT 'PENDING'")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN photoPath TEXT")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN photoRef TEXT")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN voicePath TEXT")
                connection.execSQL("ALTER TABLE job_work ADD COLUMN voiceRef TEXT")
                // An existing row is its own lot of one; toDomain falls back to the id, and
                // this makes the stored data agree with that rather than relying on it.
                connection.execSQL("UPDATE job_work SET lotId = id WHERE lotId = ''")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS job_work (
                        id TEXT NOT NULL PRIMARY KEY,
                        designId TEXT NOT NULL,
                        size TEXT NOT NULL,
                        karigar TEXT NOT NULL,
                        activity TEXT NOT NULL,
                        sentQuantity INTEGER NOT NULL,
                        receivedQuantity INTEGER NOT NULL,
                        sentAt INTEGER NOT NULL,
                        lastReceivedAt INTEGER NOT NULL,
                        closedAt INTEGER NOT NULL,
                        note TEXT NOT NULL DEFAULT '',
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_job_work_designId ON job_work(designId)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_job_work_karigar ON job_work(karigar)")
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deleted_job_work (
                        id TEXT NOT NULL PRIMARY KEY,
                        deletedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS batches (
                        id TEXT NOT NULL PRIMARY KEY,
                        designId TEXT NOT NULL,
                        size TEXT NOT NULL,
                        number INTEGER NOT NULL,
                        quantity INTEGER NOT NULL,
                        remaining INTEGER NOT NULL,
                        price INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        note TEXT NOT NULL DEFAULT '',
                        FOREIGN KEY(designId) REFERENCES designs(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_batches_designId_size ON batches (designId, size)")
                connection.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_batches_designId_size_number " +
                        "ON batches (designId, size, number)"
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS karigars (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        activities TEXT NOT NULL DEFAULT '[]',
                        updatedAt INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deleted_karigars (
                        karigarId TEXT NOT NULL PRIMARY KEY,
                        deletedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS activities (
                        name TEXT NOT NULL PRIMARY KEY,
                        updatedAt INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS deleted_activities (
                        name TEXT NOT NULL PRIMARY KEY,
                        deletedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v11 -> v12: design change history. Purely additive - one new table, no existing row
         * touched. SQL copied from the exported 12.json so Room's schema check matches exactly.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `design_history` (`id` TEXT NOT NULL, " +
                        "`designId` TEXT NOT NULL, `at` INTEGER NOT NULL, `byName` TEXT, " +
                        "`summary` TEXT NOT NULL, PRIMARY KEY(`id`))"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_design_history_designId` ON `design_history` (`designId`)"
                )
            }
        }

        /**
         * v12 -> v13: the bin. One new table, no existing row touched, so nothing already
         * deleted or kept can change on upgrade. SQL copied from the exported 13.json.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bin_entries` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                        "`itemId` TEXT NOT NULL, `parentId` TEXT NOT NULL, `payload` TEXT NOT NULL, " +
                        "`binnedAt` INTEGER NOT NULL, `lastBinnedAt` INTEGER NOT NULL, `restoredAt` INTEGER NOT NULL, " +
                        "`purgedAt` INTEGER NOT NULL, `serverAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        /** Every migration the app knows about. */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13
        )
    }
}

/** The file is fine but another connection holds it. Never a reason to replace or delete it. */
internal fun Throwable.isDatabaseBusy(): Boolean = generateSequence(this) { it.cause }
    .any { it is SQLiteDatabaseLockedException || it is SQLiteTableLockedException }
