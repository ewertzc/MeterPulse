package com.meterpulse.app.domain.ocr

/**
 * App-private lifecycle manager for optional reading proof photos.
 *
 * Photos are first staged inside `cacheDir/ocr_pending/` while the user reviews an OCR result
 * and only committed into `filesDir/reading_photos/` when the reading is explicitly saved.
 */
interface ReadingPhotoStore {
    /**
     * Moves or copies a staged pending photo into permanent app-private storage (`filesDir/reading_photos/`).
     * Returns the stored file path (relative name or canonical private path) on success, or `null` on failure.
     */
    suspend fun commitPendingPhoto(pendingPhotoPath: String): String?

    /**
     * Deletes an uncommitted staged photo inside `cacheDir/ocr_pending/`.
     */
    suspend fun discardPendingPhoto(pendingPhotoPath: String)

    /**
     * Deletes a committed photo inside `filesDir/reading_photos/`.
     */
    suspend fun deleteCommittedPhoto(photoPath: String)

    /**
     * Cleans up orphaned files inside `cacheDir/ocr_pending/` older than [maxAgeMillis].
     */
    suspend fun pruneStalePendingPhotos(maxAgeMillis: Long = DEFAULT_PENDING_MAX_AGE_MILLIS)

    /**
     * Checks whether a committed proof photo at [photoPath] exists inside app-private storage
     * (`filesDir/reading_photos/`). Enforces directory confinement; returns `false` for invalid,
     * missing, or out-of-scope paths.
     */
    suspend fun committedPhotoExists(photoPath: String): Boolean = false

    companion object {
        const val DEFAULT_PENDING_MAX_AGE_MILLIS: Long = 24L * 60L * 60L * 1_000L
    }
}
