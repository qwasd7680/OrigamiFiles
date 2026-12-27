package com.origami.files.data

import java.util.PriorityQueue

/** Keep only the newest entries. Equal timestamps retain traversal order. */
internal class RecentFiles(private val limit: Int) {
    private data class Entry(val item: FileItem, val order: Long)
    private val oldestFirst = compareBy<Entry> { it.item.lastModifiedMs }.thenByDescending { it.order }
    private val heap = PriorityQueue(oldestFirst)
    private var sequence = 0L

    fun offer(modified: Long, create: () -> FileItem) {
        if (limit <= 0) return
        if (heap.size == limit) {
            val oldest = heap.peek()
            if (oldest != null && modified <= oldest.item.lastModifiedMs) return
            heap.poll()
        }
        heap.add(Entry(create(), sequence++))
    }

    fun newestFirst(): List<FileItem> = heap.sortedWith(oldestFirst.reversed()).map { it.item }
}
