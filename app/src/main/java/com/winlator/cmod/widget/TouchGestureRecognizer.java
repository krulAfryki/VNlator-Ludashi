package com.winlator.cmod.widget;

import android.util.SparseArray;
import android.view.MotionEvent;

import com.winlator.cmod.inputcontrols.Binding;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.TouchGesture;

import java.util.List;

/**
 * Recognizes the profile's touch gestures on touches that no control took, and decides which of those touches still
 * reach the touchpad (mouse).
 *
 * Normal mode forwards everything. When one-finger gestures exist, a new touch is held back briefly ({@link #HOLD_MS}):
 * if the finger starts moving fast it becomes a gesture and the mouse never sees it (no click, no drag); otherwise the
 * held touch is replayed and the mouse works as usual. When fingers reach a count that has gestures, the touchpad is
 * cancelled and the rest of the stroke is captured. A captured stroke is matched when the last finger lifts.
 */
final class TouchGestureRecognizer {
    private static final int HOLD_MS = 120;
    /** Movement (fraction of the short screen side) that turns a held one-finger touch into a gesture. */
    private static final float HOLD_SWIPE_DISTANCE = 0.035f;
    private static final float SWIPE_MIN_DISTANCE = 0.08f;
    private static final float TAP_MAX_TRAVEL = 0.03f;
    private static final long SWIPE_MAX_MS = 1000;
    private static final long TAP_MAX_MS = 350;
    private static final int PRESS_MS = 60;

    private enum Mode { NORMAL, HOLD, CAPTURE }

    private static final class Track {
        final float startX, startY;
        float x, y;
        Track(float x, float y) { startX = this.x = x; startY = this.y = y; }
    }

    private final InputControlsView view;
    private final SparseArray<Track> active = new SparseArray<>();
    private final SparseArray<Track> stroke = new SparseArray<>();
    private Mode mode = Mode.NORMAL;
    private MotionEvent heldDown;
    private long strokeStart;
    private int maxFingers;
    private final Runnable flushHeld = this::flushHeldDown;

    TouchGestureRecognizer(InputControlsView view) {
        this.view = view;
    }

    private List<TouchGesture> gestures() {
        ControlsProfile profile = view.getProfile();
        if (profile == null) return null;
        if (!profile.isElementsLoaded() && view.getMaxWidth() > 0) profile.loadElements(view);
        return profile.getGestures();
    }

    /** Whether gesture handling is needed at all (otherwise touches go to the touchpad untouched). */
    boolean isActive() {
        List<TouchGesture> list = gestures();
        return (list != null && !list.isEmpty()) || mode != Mode.NORMAL || active.size() > 0;
    }

    private boolean hasGesturesFor(int fingers) {
        List<TouchGesture> list = gestures();
        if (list == null) return false;
        for (TouchGesture gesture : list) {
            if (gesture.getFingers() == fingers && gesture.getBinding() != Binding.NONE) return true;
        }
        return false;
    }

    private TouchpadView touchpad() {
        return view.getTouchpadView();
    }

    private float shortSide() {
        return Math.max(1, Math.min(view.getWidth(), view.getHeight()));
    }

    /** A touch that no control took went down. */
    void onDown(MotionEvent event, int pointerId, float x, float y) {
        if (active.size() == 0) {
            stroke.clear();
            strokeStart = event.getEventTime();
            maxFingers = 0;
            mode = Mode.NORMAL;
        }
        Track track = new Track(x, y);
        active.put(pointerId, track);
        stroke.put(pointerId, track);
        int fingers = active.size();
        maxFingers = Math.max(maxFingers, fingers);

        if (fingers == 1) {
            if (hasGesturesFor(1)) {
                mode = Mode.HOLD;
                heldDown = MotionEvent.obtain(event);
                view.postDelayed(flushHeld, HOLD_MS);
            }
            else forward(event);
            return;
        }

        if (mode == Mode.CAPTURE) return;
        if (hasGesturesFor(fingers)) {
            if (mode == Mode.HOLD) dropHeldDown();
            else cancelTouchpad(event);
            mode = Mode.CAPTURE;
        }
        else {
            if (mode == Mode.HOLD) flushHeldDown();
            forward(event);
        }
    }

    /** Pointer movement; [anyUnhandled] is true when some moving pointer belongs to no control. */
    void onMove(MotionEvent event, boolean anyUnhandled) {
        for (int i = 0; i < active.size(); i++) {
            int index = event.findPointerIndex(active.keyAt(i));
            if (index < 0) continue;
            Track track = active.valueAt(i);
            track.x = event.getX(index);
            track.y = event.getY(index);
        }
        if (mode == Mode.HOLD && active.size() == 1) {
            Track track = active.valueAt(0);
            if (Math.hypot(track.x - track.startX, track.y - track.startY) >= HOLD_SWIPE_DISTANCE * shortSide()) {
                dropHeldDown();
                mode = Mode.CAPTURE;
            }
        }
        if (mode == Mode.NORMAL && anyUnhandled) forward(event);
    }

    /** A pointer went up; [handledByControl] is true when a control released it. */
    void onUp(MotionEvent event, int pointerId, boolean handledByControl) {
        Track track = active.get(pointerId);
        if (track == null) {
            if (!handledByControl && mode == Mode.NORMAL) forward(event);
            return;
        }
        int index = event.getActionIndex();
        track.x = event.getX(index);
        track.y = event.getY(index);
        active.remove(pointerId);

        if (mode == Mode.HOLD) {
            // A quick tap: let the mouse have it after all.
            flushHeldDown();
            forward(event);
        }
        else if (mode == Mode.NORMAL) forward(event);

        if (active.size() == 0) {
            if (mode == Mode.CAPTURE) recognize(event.getEventTime() - strokeStart);
            mode = Mode.NORMAL;
        }
    }

    void onCancel(MotionEvent event) {
        dropHeldDown();
        active.clear();
        stroke.clear();
        mode = Mode.NORMAL;
        forward(event);
    }

    private void recognize(long duration) {
        if (stroke.size() == 0) return;
        float dx = 0, dy = 0, maxTravel = 0;
        for (int i = 0; i < stroke.size(); i++) {
            Track track = stroke.valueAt(i);
            float tx = track.x - track.startX, ty = track.y - track.startY;
            dx += tx;
            dy += ty;
            maxTravel = Math.max(maxTravel, (float)Math.hypot(tx, ty));
        }
        dx /= stroke.size();
        dy /= stroke.size();
        float side = shortSide();
        float ax = Math.abs(dx), ay = Math.abs(dy);

        TouchGesture.Action action = null;
        if (duration <= SWIPE_MAX_MS && Math.max(ax, ay) >= SWIPE_MIN_DISTANCE * side) {
            if (ay >= ax * 1.5f) action = dy < 0 ? TouchGesture.Action.SWIPE_UP : TouchGesture.Action.SWIPE_DOWN;
            else if (ax >= ay * 1.5f) action = dx < 0 ? TouchGesture.Action.SWIPE_LEFT : TouchGesture.Action.SWIPE_RIGHT;
        }
        else if (duration <= TAP_MAX_MS && maxTravel <= TAP_MAX_TRAVEL * side && maxFingers >= 2) {
            action = TouchGesture.Action.TAP;
        }
        if (action == null) return;

        List<TouchGesture> list = gestures();
        if (list == null) return;
        for (TouchGesture gesture : list) {
            if (gesture.getFingers() == maxFingers && gesture.getAction() == action && gesture.getBinding() != Binding.NONE) {
                fire(gesture.getBinding());
                return;
            }
        }
    }

    private void fire(Binding binding) {
        view.handleInputEvent(binding, true);
        view.postDelayed(() -> view.handleInputEvent(binding, false), PRESS_MS);
        view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void forward(MotionEvent event) {
        TouchpadView touchpad = touchpad();
        if (touchpad != null) touchpad.onTouchEvent(event);
    }

    private void cancelTouchpad(MotionEvent source) {
        MotionEvent cancel = MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        forward(cancel);
        cancel.recycle();
        TouchpadView touchpad = touchpad();
        if (touchpad != null) touchpad.releasePointerButtons();
    }

    private void flushHeldDown() {
        view.removeCallbacks(flushHeld);
        if (heldDown == null) return;
        MotionEvent down = heldDown;
        heldDown = null;
        if (mode == Mode.HOLD) mode = Mode.NORMAL;
        forward(down);
        down.recycle();
    }

    private void dropHeldDown() {
        view.removeCallbacks(flushHeld);
        if (heldDown != null) {
            heldDown.recycle();
            heldDown = null;
        }
    }
}
