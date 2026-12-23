/**
 * @file ScanEngine.kt
 * @description The on-device half of the visual scan: the fingerprint model, the store of
 *   reference fingerprints, and reading a photo into the garments it shows.
 *
 *   Reference fingerprints come from every photo of every design, archived designs included,
 *   plus each scan a person confirmed ("learned"). Photo fingerprints are cached by photo key,
 *   so only new or changed photos are fingerprinted again. Everything runs off the main thread
 *   and offline; nothing here touches the network except fetching a design photo this phone
 *   has never downloaded, the same way the catalogue does. The duplicate check asks for no
 *   fetching at all, so it never touches the network and no photo leaves the phone for it.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. ENGINE
 * 3. STORE
 * 4. BITMAPS
 */
package com.sc.biap.scan

// #region 1. Imports
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import com.sc.biap.data.Design
import com.sc.biap.data.DuplicateCheck
import com.sc.biap.util.DriveImageStore
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
// #endregion

// #region 2. Engine
class ScanEngine private constructor(private val context: Context) : PhotoSearch {

    private val lock = Mutex()
    private val embedLock = Any()
    private val embedder: ImageEmbedder by lazy {
        ImageEmbedder.createFromOptions(
            context,
            ImageEmbedder.ImageEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
                .setL2Normalize(true)
                .setRunningMode(RunningMode.IMAGE)
                .build()
        )
    }
    private var prints: MutableList<Print>? = null

    /**
     * Brings the reference fingerprints up to date with [designs]. Returns how many designs
     * have no usable photo and so cannot be found. [progress] gets (done, total) photos.
     * With [fetch] off, a photo not already on this phone is skipped. Always pass every design:
     * fingerprints of designs left out are dropped.
     */
    suspend fun index(designs: List<Design>, fetch: Boolean = true, progress: (Int, Int) -> Unit = { _, _ -> }): Int = withContext(Dispatchers.Default) {
        lock.withLock {
            val all = loaded()
            val ids = designs.map { it.id }.toSet()
            val wanted = designs.flatMap { d -> d.photos.map { d.id to it } }
            val keys = wanted.map { (_, p) -> photoKey(p.ref, p.localPath) }.toSet()
            // A replaced photo or a deleted design takes its fingerprints with it.
            var changed = all.removeAll { if (it.learned) it.designId !in ids else it.key !in keys }
            var done = 0
            for ((designId, photo) in wanted) {
                val key = photoKey(photo.ref, photo.localPath)
                if (all.none { it.key == key }) {
                    val file = if (fetch) {
                        DriveImageStore.ensurePhotoLocal(context, photo.localPath, photo.ref)
                    } else {
                        DriveImageStore.localCopy(context, photo.localPath, photo.ref)
                    }
                    val bitmap = file?.let { decode(it) }
                    if (bitmap != null) {
                        all += Print(key, designId, embed(bitmap))
                        changed = true
                    }
                }
                progress(++done, wanted.size)
            }
            if (changed) save(all)
            designs.count { d -> all.none { it.designId == d.id } }
        }
    }

    /** Every garment found in [uri], best first. */
    suspend fun read(uri: Uri): Pair<Bitmap, List<Found>>? = withContext(Dispatchers.Default) {
        val photo = decode(uri) ?: return@withContext null
        val refs = lock.withLock { loaded().toList() }
        val windows = Matching.windows(photo.width, photo.height).map { b ->
            val v = embed(Bitmap.createBitmap(photo, b.left, b.top, b.width, b.height))
            Triple(b, Matching.rank(v, refs), v)
        }
        photo to Matching.pick(windows)
    }

    /** A person said this garment is [designId]: keep its fingerprint as a reference. */
    suspend fun learn(designId: String, vector: FloatArray) = withContext(Dispatchers.Default) {
        lock.withLock {
            val all = loaded()
            all += Print("learned:" + UUID.randomUUID(), designId, vector, learned = true)
            save(all)
        }
    }

    // The model is not safe to run from two threads at once.
    private fun embed(bitmap: Bitmap): FloatArray = synchronized(embedLock) {
        embedder.embed(BitmapImageBuilder(bitmap).build()).embeddingResult().embeddings()[0].floatEmbedding()
    }

    // #endregion

    // #region Duplicate check
    // Only whole-design photos count here, never learned scans, and nothing is learned.

    override suspend fun similar(paths: List<String>, designs: List<Design>): PhotoScores = withContext(Dispatchers.Default) {
        val refs = cataloguePrints(designs)
        val queries = paths.flatMap { path -> DriveImageStore.localCopy(context, path, null)?.let { decode(it) }?.let(::queries).orEmpty() }
        val covered = refs.map { it.designId }.toSet()
        PhotoScores(DuplicateScores.best(queries, refs), designs.count { it.id !in covered })
    }

    /** The closest photo score of every two designs, keyed by [DuplicateCheck.pairKey]. */
    suspend fun pairScores(designs: List<Design>): PhotoScores = withContext(Dispatchers.Default) {
        val refs = cataloguePrints(designs)
        val covered = refs.map { it.designId }.toSet()
        PhotoScores(DuplicateScores.pairs(refs), designs.count { it.id !in covered })
    }

    /**
     * For each design, how close the nearest different design comes to its cover photo, measured
     * the way a new photo is. Designs with the same name are left out: they may well be one.
     */
    suspend fun nearestOthers(designs: List<Design>, progress: (Int, Int) -> Unit): List<Float> = withContext(Dispatchers.Default) {
        val refs = cataloguePrints(designs)
        designs.mapIndexedNotNull { i, design ->
            ensureActive()
            val cover = design.photos.firstOrNull()?.let { DriveImageStore.localCopy(context, it.localPath, it.ref) }?.let { decode(it) }
            val same = DuplicateCheck.lookalikes(design.name, designs).prompt.map { it.id }.toSet() + design.id
            val nearest = cover?.let { DuplicateScores.best(queries(it), refs.filterNot { p -> p.designId in same }).values.maxOrNull() }
            progress(i + 1, designs.size)
            nearest
        }
    }

    /** A design photographed again: its own score and the best other one. Nothing is kept. */
    suspend fun reshot(uri: Uri, designId: String, designs: List<Design>): Reshot? = withContext(Dispatchers.Default) {
        val refs = cataloguePrints(designs)
        val photo = decode(uri) ?: return@withContext null
        val scores = DuplicateScores.best(queries(photo), refs)
        val own = scores[designId] ?: return@withContext null
        Reshot(own, scores.filterKeys { it != designId }.values.maxOrNull())
    }

    private suspend fun cataloguePrints(designs: List<Design>): List<Print> {
        index(designs, fetch = false)
        return lock.withLock { loaded().filterNot { it.learned } }
    }

    private fun queries(photo: Bitmap): List<FloatArray> {
        val c = Matching.centre(photo.width, photo.height)
        return listOf(embed(photo), embed(Bitmap.createBitmap(photo, c.left, c.top, c.width, c.height)))
    }

    // #endregion

    // #region 3. Store
    private fun loaded(): MutableList<Print> = prints ?: load().also { prints = it }

    private fun file() = File(context.filesDir, "scan/prints-$MODEL_VERSION.bin")

    private fun load(): MutableList<Print> = runCatching {
        DataInputStream(file().inputStream().buffered()).use { input ->
            MutableList(input.readInt()) {
                val key = input.readUTF()
                val design = input.readUTF()
                val learned = input.readBoolean()
                Print(key, design, FloatArray(input.readInt()) { input.readFloat() }, learned)
            }
        }
    }.getOrElse { mutableListOf() }

    private fun save(all: List<Print>) {
        val target = file().apply { parentFile?.mkdirs() }
        val temp = File(target.path + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(all.size)
            for (p in all) {
                out.writeUTF(p.key)
                out.writeUTF(p.designId)
                out.writeBoolean(p.learned)
                out.writeInt(p.vector.size)
                p.vector.forEach(out::writeFloat)
            }
        }
        temp.renameTo(target)
    }
    // #endregion

    // #region 4. Bitmaps
    private fun decode(file: File): Bitmap? = decode(Uri.fromFile(file))

    /** Decoded upright, longest side at most [MAX_SIDE]. Null when it is not an image. */
    private fun decode(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val scale = MAX_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            val turn = context.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            if (turn == 0f) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(turn) }, true)
        }
    }.getOrNull()
    // #endregion

    companion object {
        private const val MODEL = "scan/mobilenet_v3_large.tflite"

        /** Bump with the model: fingerprints from another model cannot be compared. */
        private const val MODEL_VERSION = 1
        private const val MAX_SIDE = 1024

        @Volatile private var instance: ScanEngine? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: ScanEngine(context.applicationContext).also { instance = it }
        }

        fun photoKey(ref: String?, localPath: String?) = ref?.takeIf { it.isNotBlank() } ?: "local:$localPath"
    }
}
