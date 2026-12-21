package com.mflegend.flamelauncher.storage

/**
 * A child returned by a SAF document provider. The document ID is scoped to
 * the selected tree; displayName is treated as one path segment, never as proof
 * that a file is reusable.
 */
data class SafTreeEntry(
    val documentId: String,
    val displayName: String,
    val isDirectory: Boolean
)

fun interface SafTreeChildren {
    /** Returns direct children only. Provider errors must be propagated. */
    fun children(parentDocumentId: String): List<SafTreeEntry>
}

data class SafTreeIndex(
    /** Relative path (using '/') to SAF document ID for regular files. */
    val filesByRelativePath: Map<String, String>,
    /** Paths omitted because their names were unsafe or collided. */
    val rejectedRelativePaths: Set<String>,
    /** Number of distinct provider entries inspected, including directories. */
    val visitedDocumentCount: Int
)

/**
 * Recursively indexes a SAF tree without relying on provider query ordering.
 *
 * Unsafe path segments and path collisions fail closed: those paths are not
 * returned. Repeated document IDs are visited once, preventing provider cycles.
 * The returned document IDs must still be converted to URIs and passed through
 * [SafArtifactReuseAdapter] for byte-level verification before reuse.
 */
fun indexSafDocumentTree(
    rootDocumentId: String,
    children: SafTreeChildren
): SafTreeIndex {
    require(rootDocumentId.isNotBlank()) { "Root document ID must not be blank" }

    val files = linkedMapOf<String, String>()
    val rejected = linkedSetOf<String>()
    val visitedIds = hashSetOf(rootDocumentId)
    val pending = ArrayDeque<Pair<String, String>>()
    pending.add(rootDocumentId to "")

    while (pending.isNotEmpty()) {
        val (parentId, parentPath) = pending.removeFirst()
        val entries = children.children(parentId)
            .sortedWith(compareBy<SafTreeEntry> { it.displayName }.thenBy { it.documentId })

        for (entry in entries) {
            val segment = entry.displayName
            val candidatePath = if (parentPath.isEmpty()) segment else "$parentPath/$segment"
            val safe = segment.isNotBlank() &&
                segment != "." && segment != ".." &&
                '/' !in segment && '\\' !in segment &&
                entry.documentId.isNotBlank()

            if (!safe) {
                rejected += candidatePath
                continue
            }
            if (!visitedIds.add(entry.documentId)) {
                rejected += candidatePath
                continue
            }

            if (entry.isDirectory) {
                pending.add(entry.documentId to candidatePath)
            } else if (candidatePath in files) {
                files.remove(candidatePath)
                rejected += candidatePath
            } else if (candidatePath !in rejected) {
                files[candidatePath] = entry.documentId
            }
        }
    }

    return SafTreeIndex(
        filesByRelativePath = files.toSortedMap(),
        rejectedRelativePaths = rejected,
        visitedDocumentCount = visitedIds.size
    )
}
