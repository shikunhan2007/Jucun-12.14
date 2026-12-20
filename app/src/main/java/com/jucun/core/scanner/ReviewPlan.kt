package com.jucun.core.scanner

import com.jucun.core.model.FileInfo

/** Only a previously verified, classified document can enter the move preview. */
internal data class ReviewPlan(
    val movable: List<FileInfo>,
    val pending: List<FileInfo>,
    val recheck: Int,
    val settled: Set<String>,
    val gallery: Boolean
) {
    val next get() = when {
        gallery -> NextAction.SCAN_FOLDER
        movable.isNotEmpty() -> NextAction.PICK_TARGET
        pending.isNotEmpty() -> NextAction.CHOOSE_LABEL
        settled.isNotEmpty() && recheck==0 -> NextAction.FINISHED
        else -> NextAction.RESCAN
    }
}
internal enum class NextAction { PICK_TARGET, CHOOSE_LABEL, SCAN_FOLDER, RESCAN, FINISHED }

internal fun reviewPlan(files: List<FileInfo>, categories: Set<String>, gallery: Boolean, completed: Set<String> = emptySet()): ReviewPlan {
    val movable=ArrayList<FileInfo>()
    val pending=ArrayList<FileInfo>()
    val settled=hashSetOf<String>()
    var blocked=0
    for(file in files) {
        when {
            file.classificationStatus in setOf("PENDING","FAILED") -> blocked++
            file.classificationStatus!="CLASSIFIED" || file.category=="未分类" || file.category !in categories -> pending.add(file)
            gallery -> Unit
            file.uri in completed -> settled.add(file.uri)
            file.parentUri.isNullOrBlank() || file.sha256.isNullOrBlank() -> blocked++
            else -> movable.add(file)
        }
    }
    return ReviewPlan(movable,pending,blocked,settled,gallery)
}

/** Resolve only the current preview. Stale selections must never become a request. */
internal fun selectedForMove(plan: ReviewPlan, paths: List<ArchivePreviewItem>, selected: Set<String>): List<FileInfo> {
    if (selected.isEmpty() || plan.gallery) return emptyList()
    val eligible=paths.filter { it.needsMove && it.source in selected }.associateBy { it.source }
    if(eligible.size!=selected.size) return emptyList()
    val result=plan.movable.filter { file ->
        val shown=eligible[file.uri]
        shown!=null && shown.fileName==file.name && shown.originalCategory==file.category &&
            shown.originalParentUri==file.parentUri
    }
    return if(result.size==selected.size && result.map { it.uri }.toSet()==selected) result else emptyList()
}

// Only count a confirmed move performed since this scan. New scans can reorganize the same files.
internal fun movedSinceScan(rows:List<FileInfo>,tickets:List<Ticket>,startedAt:Long): Set<String> {
    val valid=tickets.filter { !it.trash && !it.restoring && it.synced && it.moved.isNotBlank() &&
        it.time>=startedAt && !it.purging }.associateBy { it.moved }
    return rows.mapNotNull { f ->
        val t=valid[f.uri]
        f.uri.takeIf { t!=null && t.digest==f.sha256 && t.to==f.parentUri && t.targetName==f.name }
    }.toSet()
}
