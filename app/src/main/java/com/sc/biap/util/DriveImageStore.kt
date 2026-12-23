/**
 * @file DriveImageStore.kt
 * @description Design photos, stored beside the data they belong to.
 *
 * WHERE PHOTOS LIVE NOW:
 *   In the company's photo store (Firebase Storage), readable by company members only:
 *   media/<key> for the main company - karigar work photos and voice notes by Owner,
 *   Admin and Manager only - and companies/<shop>/media/<key> for a buyer shop's design
 *   photos. See storage.rules. They used to live encrypted in the Owner's private Google Drive,
 *   which nobody else in the company could reach.
 *
 *   A photo from before the company existed is fetched from that Drive on first use and
 *   copied across ([ensureLocal], [copyToCompany]), so nothing has to be re-taken.
 *
 * HOW IT WORKS:
 *   Keys are write-once (img_<designId>_<stamp>_<nonce>.enc, the old name kept so existing
 *   pointers stay valid). Replacing a photo writes a NEW key and repoints the design, so a
 *   failed upload can never destroy the photo a design still points at, and two people
 *   replacing the same photo cannot corrupt each other. Fetched files are cached on the
 *   phone so each is downloaded once.
 */
package com.sc.biap.util

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageReference
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.company.CompanyRoot
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object DriveImageStore {

    private const val TAG = "DriveImageStore"
    private const val PREFIX = "img_"
    private const val JOB_PHOTO_PREFIX = "img_job_"
    private const val VOICE_PREFIX = "vn_"
    private const val SUFFIX = ".enc"

    /** Superseded versions kept per design before the oldest are removed. */
    const val VERSIONS_RETAINED = 5

    /** Decrypted photos fetched from Drive, kept so each one is downloaded once per device. */
    private const val CACHE_DIR = "cloud_images"

    /** Decrypted voice notes fetched from Drive, kept so each one is downloaded once per device. */
    private const val VOICE_CACHE_DIR = "cloud_voice"

    /** How long to wait to learn which company the signed-in person belongs to. */
    private const val COMPANY_WAIT_MS = 15_000L

    /** The photo folder for a company [prefix]. The main company keeps media/ in both layouts. */
    internal fun mediaFolder(prefix: String): String = if (prefix.isEmpty() || prefix == CompanyRoot.MOVED_TO + "/") "media" else "${prefix}media"

    /**
     * The signed-in person's company photo folder, waiting a little for it to be known.
     * Null when signed out, when the account is not [uid], or when the company is still unknown.
     */
    suspend fun companyFolder(context: Context, uid: String? = null): String? {
        val now = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        if (uid != null && uid != now) return null
        // The repository is what follows the company; a background start may not have one yet.
        DefaultDataRepository.getInstance(context)
        return withTimeoutOrNull(COMPANY_WAIT_MS) {
            CompanyRoot.prefix.first { CompanyRoot.prefixOf(now) != null }
        }?.let(::mediaFolder)
    }

    /**
     * A fresh, never-reused name for a new version of a design's photo.
     * The time prefix orders versions; the random suffix removes any chance of collision
     * when two devices upload within the same millisecond.
     */
    fun newVersionKey(designId: String): String {
        val stamp = System.currentTimeMillis()
        val nonce = UUID.randomUUID().toString().take(8)
        return "$PREFIX${designId}_${stamp}_$nonce$SUFFIX"
    }

    /**
     * A fresh, never-reused name for a JobWork photo. Keeps the `img_` prefix so
     * [isDriveKey], [ensureLocal], and approved-sample promotion treat it identically to
     * design photos, without colliding with a design's own retention prefix.
     */
    fun newJobPhotoKey(jobId: String): String {
        val stamp = System.currentTimeMillis()
        val nonce = UUID.randomUUID().toString().take(8)
        return "$JOB_PHOTO_PREFIX${jobId}_${stamp}_$nonce$SUFFIX"
    }

    /** A fresh, never-reused name for a JobWork spoken note. */
    fun newVoiceKey(jobId: String): String {
        val stamp = System.currentTimeMillis()
        val nonce = UUID.randomUUID().toString().take(8)
        return "$VOICE_PREFIX${jobId}_${stamp}_$nonce$SUFFIX"
    }

    fun isVoiceKey(key: String): Boolean = key.startsWith(VOICE_PREFIX) && key.endsWith(SUFFIX)

    /**
     * True for keys this store owns. Photos uploaded by the previous Firebase Storage
     * implementation used paths like "designs/<id>/<file>.jpg"; those objects are not in
     * Drive, so they are recognised and reported rather than being fetched and failing oddly.
     */
    fun isDriveKey(key: String): Boolean = (key.startsWith(PREFIX) || key.startsWith(VOICE_PREFIX)) && key.endsWith(SUFFIX)

    /**
     * Upload [localFile] to the company's photo [folder] under [key]. Returns true on success.
     *
     * The caller must only repoint a design's imageRef AFTER this returns true - that
     * ordering is what guarantees a failed upload leaves the previous photo reachable.
     */
    suspend fun upload(localFile: File, folder: String, key: String): Boolean = withContext(Dispatchers.IO) {
        if (!localFile.exists()) {
            Log.w(TAG, "upload skipped, local file missing: ${localFile.name}")
            return@withContext false
        }
        return@withContext try {
            val type = if (isVoiceKey(key)) "audio/mp4" else "image/jpeg"
            company(folder, key).putFile(
                android.net.Uri.fromFile(localFile),
                com.google.firebase.storage.StorageMetadata.Builder().setContentType(type).build()
            ).await()
            Log.i(TAG, "uploaded $key (${localFile.length() / 1024} KB)")
            true
        } catch (e: Exception) {
            // Already there counts as done: keys are write-once, so it is this same file.
            if (existsInCompany(folder, key)) {
                true
            } else {
                Log.w(TAG, "upload failed for $key: ${e.message}")
                false
            }
        }
    }

    /**
     * The decrypted photo for [key] as a local file, downloading it once if needed.
     *
     * Returns null when it cannot be produced - no token, not found, or a decryption
     * failure - and the UI turns that into "photo unavailable, try again" rather than
     * pretending the design has no photograph.
     */
    suspend fun ensureLocal(context: Context, key: String): File? = withContext(Dispatchers.IO) {
        val cached = cachedFile(context, key)
        if (cached.exists() && cached.length() > 0) return@withContext cached

        if (!isDriveKey(key)) {
            Log.w(TAG, "$key was uploaded by an old backend. Re-attach the photo to move it across.")
            return@withContext null
        }

        // The company's photo store first - that is where every member's photos live.
        val folder = companyFolder(context)
        if (folder != null) {
            try {
                cached.parentFile?.mkdirs()
                val temp = File(cached.parentFile, "${cached.name}.part")
                company(folder, key).getFile(temp).await()
                if (!temp.renameTo(cached)) {
                    temp.copyTo(cached, overwrite = true)
                    temp.delete()
                }
                return@withContext cached
            } catch (e: Exception) {
                Log.i(TAG, "$key not in the company store yet: ${e.message}")
            }
        }

        // Not there yet: a photo from before the company existed, still in the Owner's own
        // Drive. Fetch it from there, then copy it across so everyone else can see it.
        val fromDrive = fetchFromDrive(context, key, cached)
        if (fromDrive != null && folder != null) upload(fromDrive, folder, key)
        fromDrive
    }

    /** The old home of photos: the Owner's private Drive, encrypted with the sync key. */
    private suspend fun fetchFromDrive(context: Context, key: String, cached: File): File? = withContext(Dispatchers.IO) {
        val token = accessToken(context) ?: run {
            Log.w(TAG, "cannot fetch $key: no Drive access token")
            return@withContext null
        }

        return@withContext try {
            val manager = driveManager(context)
            val fileId = manager.searchFile(token, key) ?: run {
                Log.w(TAG, "cannot fetch $key: not present in appDataFolder")
                return@withContext null
            }
            val encrypted = manager.downloadBinaryFile(token, fileId) ?: run {
                Log.w(TAG, "cannot fetch $key: download failed")
                return@withContext null
            }
            val syncKey = EncryptionUtils.getOrGenerateLocalSyncKey(context)
            val plain = EncryptionUtils.decryptBytes(encrypted, syncKey)

            // Write to a temporary name first, then rename. A download interrupted halfway
            // must not leave a truncated file that later looks like a valid cache hit.
            cached.parentFile?.mkdirs()
            val temp = File(cached.parentFile, "${cached.name}.part")
            temp.writeBytes(plain)
            if (!temp.renameTo(cached)) {
                temp.copyTo(cached, overwrite = true)
                temp.delete()
            }
            Log.i(TAG, "fetched $key from Drive (${plain.size / 1024} KB)")
            cached
        } catch (e: Exception) {
            Log.w(TAG, "cannot fetch $key: ${e.message}")
            null
        }
    }

    /**
     * Copy every photo in [keys] that the company store lacks, from this phone or the
     * Owner's Drive. Run once on the phone that set the company up. Returns how many moved.
     */
    suspend fun copyToCompany(context: Context, keys: Collection<String>): Int = withContext(Dispatchers.IO) {
        val folder = companyFolder(context) ?: return@withContext 0
        var moved = 0
        for (key in keys.filter(::isDriveKey).distinct()) {
            if (existsInCompany(folder, key)) continue
            val local = cachedFile(context, key).takeIf { it.exists() && it.length() > 0 }
                ?: fetchFromDrive(context, key, cachedFile(context, key))
            if (local != null && upload(local, folder, key)) moved++
        }
        moved
    }

    private suspend fun existsInCompany(folder: String, key: String): Boolean = runCatching {
        company(folder, key).metadata.await()
        true
    }.getOrDefault(false)

    private fun company(folder: String, key: String): StorageReference = FirebaseStorage.getInstance().reference.child("$folder/$key")

    /**
     * Prune a design's photo history to the newest [keep] superseded versions.
     *
     * [protectKeys] - every key the design currently points at - are NEVER deleted, however
     * old they are. Losing a live photo to a retention sweep would be far worse than keeping
     * extra files.
     *
     * THIS USED TO PROTECT ONE KEY, AND THAT BECAME A BUG THE MOMENT A DESIGN COULD HOLD
     * FIVE PHOTOGRAPHS. All versions of a design share the `img_<designId>_` prefix, so a
     * sweep sees every photo's history in one list, keeps the newest few by timestamp, and
     * deletes the rest. With one photo per design that is exactly right. With five, the
     * four the sweep was not told to protect are just old names in that list - and the first
     * upload after adding them would have deleted live photographs out of Drive, with only
     * the local copies left and nothing on screen to say what had happened.
     *
     * Best-effort and deliberately non-fatal: it runs after a successful upload and pointer
     * move, so a failure here leaves extra files behind but never breaks a design. Returns
     * the number of versions actually deleted.
     */
    suspend fun pruneToLatest(
        context: Context,
        designId: String,
        keep: Int = VERSIONS_RETAINED,
        protectKeys: Set<String> = emptySet()
    ): Int = withContext(Dispatchers.IO) {
        return@withContext try {
            val path = companyFolder(context) ?: return@withContext 0
            val folder = FirebaseStorage.getInstance().reference.child(path)
            val versions = folder.listAll().await().items.map { it.name }
                .filter { it.startsWith("$PREFIX${designId}_") }
            val doomed = versionsToPrune(names = versions, keep = keep, protectNames = protectKeys)

            var deleted = 0
            for (name in doomed) {
                // One stubborn file must not abort the sweep.
                if (runCatching { folder.child(name).delete().await() }.isSuccess) {
                    deleted++
                    Log.i(TAG, "pruned old version $name")
                }
            }
            deleted
        } catch (e: Exception) {
            Log.w(TAG, "prune failed for $designId: ${e.message}")
            0
        }
    }

    /**
     * Which version names should go: the newest [keep] are retained and every name in
     * [protectNames] is spared, wherever it falls in the ordering.
     *
     * Pure and separately unit-tested: retention deletes real photographs, so the decision of
     * what dies is kept free of any I/O and verified independently of Drive. Names embed a
     * millisecond stamp, so lexical order is chronological order.
     *
     * Protected names are removed from the list BEFORE the newest [keep] are counted. Left in,
     * a design's five live photos would fill the retention window on their own and every
     * genuinely superseded version would survive forever - retention that quietly stops
     * retaining. [keep] means "this many old versions besides the ones still in use".
     */
    fun versionsToPrune(names: List<String>, keep: Int, protectNames: Set<String>): List<String> {
        if (keep <= 0) return emptyList()
        return names.sorted()
            .filterNot { it in protectNames }
            .dropLast(keep)
    }

    /**
     * Resolves a photo from [localPath] when present on disk, or downloads and decrypts
     * [remoteRef] from Drive if available.
     */
    suspend fun ensurePhotoLocal(
        context: Context,
        localPath: String?,
        remoteRef: String?
    ): File? = withContext(Dispatchers.IO) {
        FileUtils.resolveExistingImageFile(context, localPath)?.let { return@withContext it }
        val key = remoteRef?.takeIf { it.isNotBlank() } ?: return@withContext null
        ensureLocal(context, key)
    }

    /** The photo if it is already on this phone. Never downloads. */
    fun localCopy(context: Context, localPath: String?, remoteRef: String?): File? = FileUtils.resolveExistingImageFile(context, localPath)
        ?: remoteRef?.takeIf { it.isNotBlank() }?.let { cachedFile(context, it) }?.takeIf { it.exists() && it.length() > 0 }

    /**
     * Resolves a voice note from [localPath] when present on disk, or downloads and decrypts
     * [remoteRef] from Drive if available.
     */
    suspend fun ensureVoiceLocal(
        context: Context,
        localPath: String?,
        remoteRef: String?
    ): File? = withContext(Dispatchers.IO) {
        VoiceNotes.resolve(context, localPath)?.let { return@withContext it }
        val key = remoteRef?.takeIf { it.isNotBlank() } ?: return@withContext null
        ensureLocal(context, key)
    }

    internal fun cacheLocation(key: String): Pair<String, String> = if (isVoiceKey(key)) {
        VOICE_CACHE_DIR to (key.removeSuffix(SUFFIX) + ".m4a")
    } else {
        CACHE_DIR to (key.removeSuffix(SUFFIX) + ".jpg")
    }

    /** Where a fetched photo or voice note is kept once decrypted. */
    fun cachedFile(context: Context, key: String): File {
        val (dir, name) = cacheLocation(key)
        return File(File(context.filesDir, dir), name)
    }

    private fun driveManager(context: Context): GoogleDriveSyncManager = DefaultDataRepository.getInstance(context).driveSyncManager

    private suspend fun accessToken(context: Context): String? = DefaultDataRepository.getInstance(context).authManager.getAccessToken()
}
