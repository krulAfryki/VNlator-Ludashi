package com.winlator.cmod.reading

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Tells reading gestures apart from ordinary touches. No Android code: the view feeds it the fingers in view
 * pixels with their times, calls [longPressDue] after [longPressMs], and leaves the pointer alone while
 * [claimed] is true. A short tap with one finger is never claimed.
 */
class ReadingGestures(
    private val slop: Float,
    /** Vertical travel of one swipe step (one wheel notch). */
    private val step: Float,
    /** Width of the strips at the left and right screen edges. */
    private val edge: Float,
    private val listener: Listener,
    val longPressMs: Long = 450,
    private val tapMs: Long = 300,
    private val flickMs: Long = 350,
) {
    interface Listener {
        /** False: the slot has no action, the touch stays an ordinary one. */
        fun hasAction(slot: ReadingSlot): Boolean
        fun gesture(slot: ReadingSlot)
        /** The long press began; [release] follows when the finger lifts. */
        fun hold(slot: ReadingSlot)
        fun release(slot: ReadingSlot)
    }

    private class Finger(val startX: Float, val startY: Float, val startTime: Long) {
        var x = startX
        var y = startY
        var travel = 0f
    }

    /** True: a vertical swipe scrolls while the finger moves (direct touch); false: only a quick flick counts. */
    var continuous = false
    var width = 0f

    var claimed = false
        private set
    private val fingers = HashMap<Int, Finger>()
    private var maxFingers = 0
    var moved = false
        private set
    private var held = false
    private var swiped = false
    private var steps = 0
    private var startTime = 0L

    fun down(id: Int, x: Float, y: Float, time: Long) {
        if (fingers.isEmpty()) {
            reset()
            startTime = time
        }
        fingers[id] = Finger(x, y, time)
        maxFingers = maxOf(maxFingers, fingers.size)
        when {
            // Three or more fingers belong to the app (four open the sidebar).
            maxFingers > 2 -> { endHold(); claimed = false }
            fingers.size == 2 && !held -> claimed = TWO_FINGER_SLOTS.any(listener::hasAction)
        }
    }

    fun move(id: Int, x: Float, y: Float, time: Long) {
        val finger = fingers[id] ?: return
        finger.x = x
        finger.y = y
        finger.travel = maxOf(finger.travel, hypot(x - finger.startX, y - finger.startY))
        if (finger.travel > slop) moved = true
        if (held || maxFingers > 2) return
        if (maxFingers == 2) twoFingerSwipe() else if (continuous || isEdge(finger)) oneFingerSwipe(finger)
    }

    fun up(id: Int, x: Float, y: Float, time: Long) {
        move(id, x, y, time)
        val finger = fingers[id] ?: return
        if (maxFingers == 1) {
            if (held) endHold()
            else if (!continuous && !isEdge(finger) && time - finger.startTime <= flickMs) oneFingerSwipe(finger, once = true)
        }
        fingers.remove(id)
        if (fingers.isEmpty()) {
            if (maxFingers == 2 && claimed && !moved && !swiped && time - startTime <= tapMs &&
                listener.hasAction(ReadingSlot.TWO_TAP)) listener.gesture(ReadingSlot.TWO_TAP)
            endHold()
        }
    }

    /** True when the long press starts now. */
    fun longPressDue(time: Long): Boolean {
        val finger = fingers.values.singleOrNull() ?: return false
        if (held || claimed || moved || maxFingers != 1 || time - finger.startTime < longPressMs ||
            !listener.hasAction(ReadingSlot.LONG_PRESS)) return false
        held = true
        claimed = true
        listener.hold(ReadingSlot.LONG_PRESS)
        return true
    }

    /** The system took the touch: nothing fires, a held key is let go. */
    fun cancel() {
        endHold()
        fingers.clear()
        reset()
    }

    private fun reset() {
        maxFingers = 0
        claimed = false
        moved = false
        swiped = false
        steps = 0
    }

    private fun endHold() {
        if (!held) return
        held = false
        listener.release(ReadingSlot.LONG_PRESS)
    }

    private fun isEdge(f: Finger): Boolean = (f.startX <= edge || width > 0 && f.startX >= width - edge) &&
        (listener.hasAction(ReadingSlot.EDGE_UP) || listener.hasAction(ReadingSlot.EDGE_DOWN))

    private fun vertical(f: Finger) = abs(f.y - f.startY) > abs(f.x - f.startX) * 1.5f

    private fun oneFingerSwipe(finger: Finger, once: Boolean = false) {
        if (!vertical(finger) && steps == 0) return
        val dy = finger.y - finger.startY
        val target = (abs(dy) / step).toInt()
        if (target <= steps) return
        val down = dy > 0
        val slot = if (isEdge(finger)) { if (down) ReadingSlot.EDGE_DOWN else ReadingSlot.EDGE_UP }
        else if (down) ReadingSlot.SWIPE_DOWN else ReadingSlot.SWIPE_UP
        if (!listener.hasAction(slot)) return
        claimed = true
        if (once) listener.gesture(slot)
        else repeat(target - steps) { listener.gesture(slot) }
        steps = target
    }

    private fun twoFingerSwipe() {
        if (swiped || !claimed || fingers.size != 2) return
        val (a, b) = fingers.values.toList()
        val da = a.y - a.startY
        val db = b.y - b.startY
        if (abs(da) < step || abs(db) < step || da > 0 != db > 0 || !vertical(a) || !vertical(b)) return
        swiped = true
        val slot = if (da > 0) ReadingSlot.TWO_SWIPE_DOWN else ReadingSlot.TWO_SWIPE_UP
        if (listener.hasAction(slot)) listener.gesture(slot)
    }

    private companion object {
        val TWO_FINGER_SLOTS = listOf(ReadingSlot.TWO_TAP, ReadingSlot.TWO_SWIPE_DOWN, ReadingSlot.TWO_SWIPE_UP)
    }
}
