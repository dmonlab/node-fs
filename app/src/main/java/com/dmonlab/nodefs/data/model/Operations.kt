package com.dmonlab.nodefs.data.model

/** Kinds of deferred actions that can live in the persistent pending-operations queue. */
enum class OperationType(val label: String) {
    COPY("Copy"),
    DUPLICATE("Duplicate"),
    CUT("Cut"),
    MOVE("Move"),
    RENAME("Rename"),
    DELETE("Delete"),
    COMPRESS("Compress"),
    EXTRACT("Extract"),
}

enum class OperationStatus(val label: String) {
    PENDING("Staged"),
    RUNNING("Running"),
    CONFLICT("Needs a decision"),
    FAILED("Failed"),
    DONE("Done"),
    SKIPPED("Skipped"),
}

enum class ConflictPolicy(val label: String) {
    OVERWRITE("Overwrite"),
    KEEP_BOTH("Keep both"),
    SKIP("Skip"),
}

data class PendingOperation(
    val id: Long,
    val type: OperationType,
    val status: OperationStatus,
    val sources: List<String>,
    val destinationPath: String?,
    val newName: String?,
    val archiveFormat: String?,
    /** Plaintext only in memory while an operation runs; persisted rows hold the encrypted form. */
    val archivePassword: String = "",
    val conflictPolicy: ConflictPolicy?,
    val message: String?,
    val resultPath: String?,
    val attempts: Int,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val isActive: Boolean
        get() = status == OperationStatus.PENDING ||
            status == OperationStatus.RUNNING ||
            status == OperationStatus.CONFLICT ||
            status == OperationStatus.FAILED
}
