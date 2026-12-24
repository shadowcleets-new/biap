/**
 * @file DaoOperations.kt
 * @description Room-level operations shared by sync, uploads and tests: the whole-catalogue snapshot, applying uploaded media, and turning an approved sample into a design.
 */
package com.sc.biap.data
import com.sc.biap.data.room.DesignDao
import com.sc.biap.data.room.DesignEntity
import com.sc.biap.data.room.toDomain
import com.sc.biap.data.room.toEntity
import com.sc.biap.util.FileUtils
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Reads the complete dataset snapshot directly from Room for Drive sync. */
internal suspend fun buildSnapshotFromDao(dao: DesignDao): BusinessIntelligenceData {
    val designs = dao.getAllDesignsOnce()
    val globals = dao.getAllGlobalCustomFields()
    val deletedDesigns = dao.getAllDeletedDesignsOnce()
    val deletedFields = dao.getAllDeletedCustomFieldsOnce()
    val profile = dao.getProfileOnce()?.toDomain()
    val orders = dao.getAllOrdersOnce()
    val deletedOrders = dao.getAllDeletedOrdersOnce()
    val batches = dao.allBatchesOnce()
    val karigars = dao.karigarsOnce()
    val deletedKarigars = dao.deletedKarigarsOnce()
    val activities = dao.activitiesOnce()
    val deletedActivities = dao.deletedActivitiesOnce()
    val jobWork = dao.allJobWorkOnce()
    val deletedJobWork = dao.deletedJobWorkOnce()
    val history = dao.designHistoryOnce()
    val bin = dao.binEntriesOnce().map { it.toDomain() }
    val (live, binned) = Bin.split(designs.map { it.toDomain() }, bin)
    return BusinessIntelligenceData(
        binned = binned,
        bin = bin,
        designHistory = history.map { it.toDomain() },
        designs = live,
        jobWork = jobWork.map { it.toDomain() },
        deletedJobWork = deletedJobWork.associate { it.id to it.deletedAt },
        globalCustomFields = globals.map { it.field }.toSet(),
        globalCustomFieldsMetadata = globals.associate { it.field to it.updatedAt },
        deletedDesignIds = deletedDesigns.map { it.designId }.toSet(),
        deletedDesigns = deletedDesigns.associate { it.designId to it.deletedAt },
        deletedCustomFields = deletedFields.associate { it.field to it.deletedAt },
        orders = orders.map { it.toDomain() },
        deletedOrders = deletedOrders.associate { it.orderId to it.deletedAt },
        profile = profile,
        batches = batches.map { it.toDomain() },
        karigars = karigars.map { it.toDomain() },
        deletedKarigars = deletedKarigars.associate { it.karigarId to it.deletedAt },
        activities = activities.associate { it.name to it.updatedAt },
        deletedActivities = deletedActivities.associate { it.name to it.deletedAt }
    )
}

internal suspend fun applyUploadedImageToDao(
    dao: DesignDao,
    designId: String,
    localPath: String,
    key: String,
    uploadedBy: String?,
    now: Long = System.currentTimeMillis()
): Boolean {
    val design = dao.getDesignById(designId)?.toDomain() ?: return true
    when {
        FileUtils.sameStoredPath(design.imagePath, localPath) -> {
            dao.updateImagePointer(designId, key, now, uploadedBy)
        }

        design.extraImages.any { FileUtils.sameStoredPath(it.localPath, localPath) } -> {
            val moved = design.extraImages.map { photo ->
                if (FileUtils.sameStoredPath(photo.localPath, localPath)) {
                    photo.copy(ref = key, uploadedBy = uploadedBy)
                } else {
                    photo
                }
            }
            dao.updateExtraImages(designId, moved, now)
        }

        // Removed while it was still uploading: the bin's copy takes the key.
        else -> {
            val moved = dao.binEntriesOnce().map { it.toDomain() }.filter {
                it.type == BinType.PHOTO && it.parentId == designId &&
                    FileUtils.sameStoredPath(Bin.text(Bin.payloadOf(it), "localPath"), localPath)
            }.map { entry ->
                val added = buildMap {
                    put("ref", JsonPrimitive(key))
                    uploadedBy?.let { put("uploadedBy", JsonPrimitive(it)) }
                }
                entry.copy(payload = JsonObject(Bin.payloadOf(entry) + added).toString(), updatedAt = now)
            }
            dao.upsertBinEntries(moved.map { it.toEntity() })
        }
    }
    return true
}

internal suspend fun applyUploadedJobMediaToDao(
    dao: DesignDao,
    jobId: String,
    isVoice: Boolean,
    key: String
): Boolean {
    dao.jobWorkById(jobId) ?: return true
    if (isVoice) {
        dao.updateJobVoiceRef(jobId, key)
    } else {
        dao.updateJobPhotoRef(jobId, key)
    }
    return true
}

internal fun approvedDesignFromSample(
    job: JobWork,
    designId: String,
    now: Long,
    imageUpdatedBy: String?
): DesignEntity {
    val remoteRef = job.photoRef?.takeIf { it.isNotBlank() }
    return DesignEntity(
        id = designId,
        name = job.designName.ifBlank { "New design" },
        category = "Salwar Kameez",
        imagePath = job.photoPath,
        imageRef = remoteRef,
        imageUpdatedAt = if (remoteRef != null) now else 0L,
        imageUpdatedBy = if (remoteRef != null) imageUpdatedBy else null,
        customFields = emptyMap(),
        karigars = listOf(job.karigar),
        updatedAt = now
    )
}
