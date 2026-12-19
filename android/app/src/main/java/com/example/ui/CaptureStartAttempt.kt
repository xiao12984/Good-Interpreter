package com.example.ui

/** Owned by the main thread. Each authorization callback and dispatch belongs to one attempt. */
internal class CaptureStartAttempt {
    private var next = 0L
    var current: Long? = null
        private set
    var dispatched = false
        private set

    fun begin(): Boolean {
        if (current != null) return false
        current = ++next
        dispatched = false
        return true
    }

    fun matches(id: Long?): Boolean = id != null && current == id

    fun dispatch(): Boolean {
        if (current == null || dispatched) return false
        dispatched = true
        return true
    }

    fun clear() {
        current = null
        dispatched = false
    }
}
