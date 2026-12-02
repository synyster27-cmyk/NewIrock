package com.memelab.editor

/** Bounded undo/redo history. Snapshots are supplied by the editor so this class
 * stays independent of Android Views and bitmap/layer implementation details.
 */
internal class EditorHistory<T>(private val maxStates: Int = 25) {
    private val undoStates = mutableListOf<T>()
    private val redoStates = mutableListOf<T>()

    fun pushUndo(state: T) {
        undoStates.add(state)
        if (undoStates.size > maxStates) undoStates.removeAt(0)
        redoStates.clear()
    }

    fun undo(currentState: T): T? {
        if (undoStates.isEmpty()) return null
        redoStates.add(currentState)
        return undoStates.removeAt(undoStates.lastIndex)
    }

    fun redo(currentState: T): T? {
        if (redoStates.isEmpty()) return null
        undoStates.add(currentState)
        if (undoStates.size > maxStates) undoStates.removeAt(0)
        return redoStates.removeAt(redoStates.lastIndex)
    }

    fun discardLatestUndo() {
        if (undoStates.isNotEmpty()) undoStates.removeAt(undoStates.lastIndex)
    }

    fun clear() {
        undoStates.clear()
        redoStates.clear()
    }
}
