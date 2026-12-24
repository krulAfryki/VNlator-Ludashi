package com.winlator.cmod.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.winlator.cmod.R;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.reading.ReadingAction;
import com.winlator.cmod.reading.ReadingGestures;
import com.winlator.cmod.reading.ReadingInput;
import com.winlator.cmod.reading.ReadingSlot;
import com.winlator.cmod.renderer.ViewTransformation;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.XServer;

import java.util.Arrays;

public class TouchpadView extends View {
    private static final byte MAX_FINGERS = 4;
    private static final short MAX_TWO_FINGERS_SCROLL_DISTANCE = 350;
    public static final byte MAX_TAP_TRAVEL_DISTANCE = 10;
    public static final short MAX_TAP_MILLISECONDS = 200;
    /** A finger tap that takes longer is a hold, not a click. */
    private static final short TAP_TIMEOUT = 300;
    public static final float CURSOR_ACCELERATION = 1.25f;
    public static final byte CURSOR_ACCELERATION_THRESHOLD = 6;
    private final Finger[] fingers = new Finger[MAX_FINGERS];
    private byte numFingers = 0;
    private float sensitivity = 1.0f;
    private boolean pointerButtonLeftEnabled = true;
    private boolean pointerButtonRightEnabled = true;
    private Finger fingerPointerButtonLeft;
    private Finger fingerPointerButtonRight;
    private float scrollAccumY = 0;
    private boolean scrolling = false;
    private final XServer xServer;
    private Runnable fourFingersTapCallback;
    private final float[] xform = XForm.getInstance();
    private boolean simTouchScreen = false;
    private boolean continueClick = true;
    private int lastTouchedPosX;
    private int lastTouchedPosY;
    // Direct touch: the click follows the finger a little later, so a second finger can cancel it.
    private final Runnable directPress = () -> {
        if (!continueClick) return;
        getXServer().injectPointerWarp(lastTouchedPosX, lastTouchedPosY);
        getXServer().injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
    };
    /** The pointer arrives before the click, one pixel off, for engines that only click what the mouse has moved onto. */
    private void beginDirectPress() {
        int x = lastTouchedPosX > 0 ? lastTouchedPosX - 1 : 1;
        getXServer().injectPointerWarp(x, lastTouchedPosY);
        postDelayed(directPress, CLICK_DELAYED_TIME);
    }

    private final Runnable directRelease = () -> {
        if (continueClick) getXServer().injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
    };
    private final int touchSlop;
    private static final Byte CLICK_DELAYED_TIME = 50;
    private static final int DIRECT_CLICK_HOLD_TIME = CLICK_DELAYED_TIME + 90;
    private static final Byte EFFECTIVE_TOUCH_DISTANCE = 20;
    private float resolutionScale;
    private static final int UPDATE_FORM_DELAYED_TIME = 50;
    private boolean mouseEnabled = true;

    private Handler timeoutHandler; // Reference to the activity's timeout handler
    private Runnable hideControlsRunnable; // Runnable to hide the controls

    @SuppressLint("ResourceType")
    public TouchpadView(Context context, XServer xServer, Handler timeoutHandler, Runnable hideControlsRunnable) {
        super(context);
        this.xServer = xServer;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        this.timeoutHandler = timeoutHandler; // Store the reference to timeout handler
        this.hideControlsRunnable = hideControlsRunnable; // Store the reference to the hide controls runnable

        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackground(createTransparentBg());
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setPointerIcon(PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow));
        updateXform(AppUtils.getScreenWidth(), AppUtils.getScreenHeight(), xServer.screenInfo.width, xServer.screenInfo.height);

        this.timeoutHandler = timeoutHandler; // Store the reference to timeout handler
        this.hideControlsRunnable = hideControlsRunnable; // Store the reference to the hide controls runnable

        // Set up the generic motion listener for hover events
        setOnGenericMotionListener(new OnGenericMotionListener() {
            @Override
            public boolean onGenericMotion(View v, MotionEvent event) {
                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                    return handleStylusHoverEvent(event);
                }
                return false;
            }
        });
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateXform(w, h, xServer.screenInfo.width, xServer.screenInfo.height);
        resolutionScale = 1000.0f / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
    }

    // "Fit game window" crop (x, y, w, h in screen pixels) the renderer shows; null: whole screen.
    private int[] fitRect;

    /** Re-reads the renderer's fit crop; cheap, called before mapping touches. */
    private void syncFitRect() {
        int[] rect = xServer.getXServerView().getFitRect();
        if (Arrays.equals(rect, fitRect)) return;
        fitRect = rect;
        updateXform(getWidth(), getHeight(), xServer.screenInfo.width, xServer.screenInfo.height);
    }

    private float[] mapPoint(float x, float y) {
        syncFitRect();
        return XForm.transformPoint(xform, x, y);
    }

    private void updateXform(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        int[] crop = fitRect;
        if (crop != null) {
            innerWidth = crop[2];
            innerHeight = crop[3];
        }
        ViewTransformation viewTransformation = new ViewTransformation();
        viewTransformation.update(outerWidth, outerHeight, innerWidth, innerHeight,
                xServer.getXServerView().isIntegerScaling());

        float invAspect = 1.0f / viewTransformation.aspect;
        if (!xServer.getXServerView().isFullscreen()) {
            XForm.makeTranslation(xform, -viewTransformation.viewOffsetX, -viewTransformation.viewOffsetY);
            XForm.scale(xform, invAspect, invAspect);
        } else
            XForm.makeScale(xform, (float) innerWidth / outerWidth, (float) innerHeight / outerHeight);
        if (crop != null) XForm.translate(xform, crop[0], crop[1]);
    }

    // Reading gestures (off unless the game or the app asks for them).
    private ReadingGestures reading;
    private ReadingInput readingInput;
    /** Direct touch with gestures: the button goes down only once it is clear the touch is not a gesture. */
    private boolean pressDeferred;
    private float deferredViewX;
    private float deferredViewY;
    private long deferredDownTime;
    private final Runnable longPressCheck = () -> {
        if (reading == null) return;
        if (reading.longPressDue(android.os.SystemClock.uptimeMillis())) {
            cancelDeferredPress();
            releasePointerButtons();
        }
        // No long press action: holding still is the start of a drag, as without gestures.
        else if (pressDeferred && !reading.getClaimed() && !reading.getMoved()) pressDeferredNow();
    };

    /** Null input turns the gestures off. */
    public void setReadingGestures(ReadingInput input) {
        readingInput = input;
        cancelDeferredPress();
        removeCallbacks(longPressCheck);
        if (reading != null) reading.cancel();
        if (input == null || !input.getConfig().getGestures()) {
            reading = null;
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        reading = new ReadingGestures(touchSlop, 48 * density, 32 * density, new ReadingGestures.Listener() {
            @Override public boolean hasAction(ReadingSlot slot) { return action(slot) != ReadingAction.NONE; }
            @Override public void gesture(ReadingSlot slot) { if (mouseEnabled) readingInput.perform(action(slot)); }
            @Override public void hold(ReadingSlot slot) {
                if (!mouseEnabled) return;
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                readingInput.start(slot, action(slot));
            }
            @Override public void release(ReadingSlot slot) { readingInput.stop(slot); }
            private ReadingAction action(ReadingSlot slot) { return readingInput.getConfig().action(slot); }
        }, ViewConfiguration.getLongPressTimeout() > 450 ? ViewConfiguration.getLongPressTimeout() : 450, 300, 350);
    }

    /** Feeds the gesture recogniser; returns whether a gesture owns the touch. */
    private boolean handleReadingGestures(MotionEvent event) {
        int actionIndex = event.getActionIndex();
        int actionMasked = event.getActionMasked();
        boolean wasClaimed = reading.getClaimed();
        long time = event.getEventTime();
        reading.setContinuous(simTouchScreen);
        reading.setWidth(getWidth());
        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                reading.down(event.getPointerId(actionIndex), event.getX(actionIndex), event.getY(actionIndex), time);
                removeCallbacks(longPressCheck);
                if (actionMasked == MotionEvent.ACTION_DOWN) postDelayed(longPressCheck, reading.getLongPressMs());
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++)
                    reading.move(event.getPointerId(i), event.getX(i), event.getY(i), time);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                removeCallbacks(longPressCheck);
                reading.up(event.getPointerId(actionIndex), event.getX(actionIndex), event.getY(actionIndex), time);
                break;
        }
        boolean claimed = reading.getClaimed();
        if (claimed && !wasClaimed) {
            cancelDeferredPress();
            releasePointerButtons();
        }
        return claimed;
    }

    private void cancelDeferredPress() {
        pressDeferred = false;
    }

    private void pressDeferredNow() {
        pressDeferred = false;
        long early = deferredDownTime + CLICK_DELAYED_TIME - android.os.SystemClock.uptimeMillis();
        postDelayed(directPress, Math.max(0, early));
    }

    /** True when a touch may turn into a gesture that must not click first. */
    private boolean mustDeferPress() {
        if (reading == null) return false;
        ReadingSlot[] slots = {ReadingSlot.SWIPE_UP, ReadingSlot.SWIPE_DOWN, ReadingSlot.EDGE_UP, ReadingSlot.EDGE_DOWN,
                ReadingSlot.LONG_PRESS};
        for (ReadingSlot slot : slots)
            if (readingInput.getConfig().action(slot) != ReadingAction.NONE) return true;
        return false;
    }

    // The delayed clicks are created before the constructor sets the field.
    private XServer getXServer() {
        return xServer;
    }

    private class Finger {
        private int x;
        private int y;
        private final int startX;
        private final int startY;
        private int lastX;
        private int lastY;
        private final long touchTime;
        // Travel in view pixels: a tap is judged by the finger, not by the game's resolution.
        private final float viewStartX;
        private final float viewStartY;
        private float viewTravel;

        public Finger(float x, float y) {
            viewStartX = x;
            viewStartY = y;
            float[] transformedPoint = mapPoint(x, y);
            this.x = this.startX = this.lastX = (int)transformedPoint[0];
            this.y = this.startY = this.lastY = (int)transformedPoint[1];
            touchTime = System.currentTimeMillis();
        }

        public void update(float x, float y) {
            viewTravel = Math.max(viewTravel, (float)Math.hypot(x - viewStartX, y - viewStartY));
            lastX = this.x;
            lastY = this.y;
            float[] transformedPoint = mapPoint(x, y);
            this.x = (int)transformedPoint[0];
            this.y = (int)transformedPoint[1];
        }

        private int deltaX() {
            float dx = (x - lastX) * sensitivity;
            if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) dx *= CURSOR_ACCELERATION;
            return Mathf.roundPoint(dx);
        }

        private int deltaY() {
            float dy = (y - lastY) * sensitivity;
            if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) dy *= CURSOR_ACCELERATION;
            return Mathf.roundPoint(dy);
        }

        private boolean isTap() {
            return (System.currentTimeMillis() - touchTime) < TAP_TIMEOUT && viewTravel < touchSlop;
        }

        private float travelDistance() {
            return (float)Math.hypot(x - startX, y - startY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // If mouse is disabled, ignore all input
        if (!mouseEnabled) return true;
        requestFocus();

        // Reset the timeout timer to keep controls visible
        resetTouchscreenTimeout();  // <-- Ensure the controls stay visible

        // Continue handling touch events as usual
        int toolType = event.getToolType(0);

        if (toolType == MotionEvent.TOOL_TYPE_STYLUS) {
            return handleStylusEvent(event);
        } else {
            return handleTouchpadEvent(event);
        }
    }

    private void resetTouchscreenTimeout() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            // Cancel any pending hide requests
            timeoutHandler.removeCallbacks(hideControlsRunnable);
            // Post a new request to hide the controls after 5 seconds
            timeoutHandler.postDelayed(hideControlsRunnable, 5000); // Adjust timeout as necessary
        }
    }
    private boolean handleStylusHoverEvent(MotionEvent event) {
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_HOVER_ENTER:
                break;
            case MotionEvent.ACTION_HOVER_MOVE:
                float[] transformedPoint = mapPoint(event.getX(), event.getY());
                xServer.injectPointerMove((int) transformedPoint[0], (int) transformedPoint[1]);
                break;
            case MotionEvent.ACTION_HOVER_EXIT:
                break;
            default:
                return false;
        }
        return true;
    }

    private boolean handleStylusEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int buttonState = event.getButtonState();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if ((buttonState & MotionEvent.BUTTON_SECONDARY) != 0) {
                    handleStylusRightClick(event);
                } else {
                    handleStylusLeftClick(event);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                handleStylusMove(event);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handleStylusUp(event);
                break;
        }

        return true;
    }

    private void handleStylusLeftClick(MotionEvent event) {
        float[] transformedPoint = mapPoint(event.getX(), event.getY());
        xServer.injectPointerWarp((int) transformedPoint[0], (int) transformedPoint[1]);
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
    }

    private void handleStylusRightClick(MotionEvent event) {
        float[] transformedPoint = mapPoint(event.getX(), event.getY());
        xServer.injectPointerWarp((int) transformedPoint[0], (int) transformedPoint[1]);
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
    }

    private void handleStylusMove(MotionEvent event) {
        float[] transformedPoint = mapPoint(event.getX(), event.getY());
        xServer.injectPointerMove((int) transformedPoint[0], (int) transformedPoint[1]);
    }

    private void handleStylusUp(MotionEvent event) {
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
    }



    /** Ends any click or drag in progress (used when a gesture takes over the touch). */
    public void releasePointerButtons() {
        cancelDeferredPress();
        continueClick = false;
        removeCallbacks(directPress);
        removeCallbacks(directRelease);
        if (xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT))
            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
        if (xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT))
            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
    }

    private boolean handleTouchpadEvent(MotionEvent event) {
        int actionIndex = event.getActionIndex();
        int pointerId = event.getPointerId(actionIndex);
        int actionMasked = event.getActionMasked();
        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            // The system took the touch over (edge swipe, app switch): nothing may stay pressed.
            Arrays.fill(fingers, null);
            numFingers = 0;
            scrolling = false;
            removeCallbacks(longPressCheck);
            if (reading != null) reading.cancel();
            releasePointerButtons();
            return true;
        }
        if (pointerId >= MAX_FINGERS) return true;
        boolean gesture = reading != null && !event.isFromSource(InputDevice.SOURCE_MOUSE) && handleReadingGestures(event);

        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return true;
                scrollAccumY = 0;
                scrolling = false;
                fingers[pointerId] = new Finger(event.getX(actionIndex), event.getY(actionIndex));
                numFingers++;
                if (simTouchScreen) {
                    if (pointerId == 0) {
                        continueClick = true;
                        if (Math.hypot(fingers[0].x - lastTouchedPosX, fingers[0].y - lastTouchedPosY) * resolutionScale > EFFECTIVE_TOUCH_DISTANCE) {
                            lastTouchedPosX = fingers[0].x;
                            lastTouchedPosY = fingers[0].y;
                        }
                        if (mustDeferPress()) deferDirectPress(actionIndex, event);
                        else beginDirectPress();
                    } else if (pointerId == 1) {
                        // When put a finger on InputControl, such as a button.
                        // The pointerId that TouchPadView got won't increase from 1, so map 1 as 0 here.
                        if (numFingers < 2) {
                            continueClick = true;
                            if (Math.hypot(fingers[1].x - lastTouchedPosX, fingers[1].y - lastTouchedPosY) * resolutionScale > EFFECTIVE_TOUCH_DISTANCE) {
                                lastTouchedPosX = fingers[1].x;
                                lastTouchedPosY = fingers[1].y;
                            }
                            if (mustDeferPress()) deferDirectPress(actionIndex, event);
                            else beginDirectPress();
                        } else
                            continueClick = System.currentTimeMillis() - fingers[0].touchTime > CLICK_DELAYED_TIME;
                    }
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    float[] transformedPoint = mapPoint(event.getX(), event.getY());
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, (int)transformedPoint[0], (int)transformedPoint[1], 0);
                    else
                        xServer.injectPointerMove((int)transformedPoint[0], (int)transformedPoint[1]);
                } else {
                    for (byte i = 0; i < MAX_FINGERS; i++) {
                        if (fingers[i] != null) {
                            int pointerIndex = event.findPointerIndex(i);
                            if (pointerIndex >= 0) {
                                fingers[i].update(event.getX(pointerIndex), event.getY(pointerIndex));
                                if (gesture) continue;
                                if (pressDeferred && !startDeferredDrag(event.getX(pointerIndex), event.getY(pointerIndex))) continue;
                                handleFingerMove(fingers[i]);
                            } else {
                                handleFingerUp(fingers[i]);
                                fingers[i] = null;
                                numFingers--;
                            }
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (fingers[pointerId] != null) {
                    fingers[pointerId].update(event.getX(actionIndex), event.getY(actionIndex));
                    if (!gesture) {
                        if (pressDeferred && numFingers == 1) {
                            // A swipe that was too short or slow for a gesture does not click.
                            if (fingers[pointerId].viewTravel < touchSlop) pressDeferredNow();
                            else cancelDeferredPress();
                        }
                        handleFingerUp(fingers[pointerId]);
                    }
                    fingers[pointerId] = null;
                    numFingers--;
                }
                break;
        }

        return true;
    }

    /** As [beginDirectPress], but the button waits for [pressDeferredNow]. */
    private void deferDirectPress(int actionIndex, MotionEvent event) {
        getXServer().injectPointerWarp(lastTouchedPosX > 0 ? lastTouchedPosX - 1 : 1, lastTouchedPosY);
        pressDeferred = true;
        deferredViewX = event.getX(actionIndex);
        deferredViewY = event.getY(actionIndex);
        deferredDownTime = event.getEventTime();
    }

    /** A sideways drag (a slider) presses as before; up and down is left to the swipe gestures. */
    private boolean startDeferredDrag(float x, float y) {
        float dx = Math.abs(x - deferredViewX);
        float dy = Math.abs(y - deferredViewY);
        if (dx < touchSlop || dx <= dy) return false;
        pressDeferredNow();
        return true;
    }

    private void handleFingerUp(Finger finger1) {
        switch (numFingers) {
            case 1:
                if (simTouchScreen) {
                    // Held long enough for engines that read the button once per frame.
                    long early = reading == null ? 0 : Math.max(0, deferredDownTime + CLICK_DELAYED_TIME - android.os.SystemClock.uptimeMillis());
                    postDelayed(directRelease, mustDeferPress() ? early + DIRECT_CLICK_HOLD_TIME - CLICK_DELAYED_TIME : DIRECT_CLICK_HOLD_TIME);
                }
                else if (finger1.isTap()) pressPointerButtonLeft(finger1);
                break;
            case 2:
                Finger finger2 = findSecondFinger(finger1);
                if (finger2 != null && finger1.isTap()) pressPointerButtonRight(finger1);
                break;
            case 4:
                if (fourFingersTapCallback != null) {
                    for (byte i = 0; i < 4; i++) {
                        if (fingers[i] != null && !fingers[i].isTap()) return;
                    }
                    fourFingersTapCallback.run();
                }
                break;
        }

        releasePointerButtonLeft(finger1);
        releasePointerButtonRight(finger1);
    }

    private void handleFingerMove(Finger finger1) {
        boolean skipPointerMove = false;

        Finger finger2 = numFingers == 2 ? findSecondFinger(finger1) : null;
        if (finger2 != null) {
            final float resolutionScale = 1000.0f / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
            float currDistance = (float)Math.hypot(finger1.x - finger2.x, finger1.y - finger2.y) * resolutionScale;

            if (currDistance < MAX_TWO_FINGERS_SCROLL_DISTANCE) {
                scrollAccumY += ((finger1.y + finger2.y) * 0.5f) - (finger1.lastY + finger2.lastY) * 0.5f;

                if (scrollAccumY < -100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    scrollAccumY = 0;
                }
                else if (scrollAccumY > 100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    scrollAccumY = 0;
                }
                scrolling = true;
            }
            else if (currDistance >= MAX_TWO_FINGERS_SCROLL_DISTANCE && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) &&
                     finger2.travelDistance() < MAX_TAP_TRAVEL_DISTANCE) {
                pressPointerButtonLeft(finger1);
                skipPointerMove = true;
            }
        }

        if (!scrolling && numFingers <= 2 && !skipPointerMove) {
            int dx = finger1.deltaX();
            int dy = finger1.deltaY();

            if (simTouchScreen) {
                if (System.currentTimeMillis() - finger1.touchTime > CLICK_DELAYED_TIME)
                    xServer.injectPointerMove(finger1.x, finger1.y);
            }
            else if (xServer.isRelativeMouseMovement()) {
                WinHandler winHandler = xServer.getWinHandler();
                winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
            }
            else xServer.injectPointerMoveDelta(dx, dy);
        }
    }

    private Finger findSecondFinger(Finger finger) {
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] != null && fingers[i] != finger) return fingers[i];
        }
        return null;
    }

    private void pressPointerButtonLeft(Finger finger) {
        if (pointerButtonLeftEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
            fingerPointerButtonLeft = finger;
        }
    }

    private void pressPointerButtonRight(Finger finger) {
        if (pointerButtonRightEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            fingerPointerButtonRight = finger;
        }
    }

    private void releasePointerButtonLeft(final Finger finger) {
        if (pointerButtonLeftEnabled && finger == fingerPointerButtonLeft && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                fingerPointerButtonLeft = null;
            }, 90);
        }
    }

    private void releasePointerButtonRight(final Finger finger) {
        if (pointerButtonRightEnabled && finger == fingerPointerButtonRight && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                fingerPointerButtonRight = null;
            }, 90);
        }
    }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    private int lastMouseMoveX;
    private int lastMouseMoveY;

    public void mouseMove(float x, float y, int action) {
        float[] transformedPoint = mapPoint(x, y);
        int tx = (int)transformedPoint[0];
        int ty = (int)transformedPoint[1];

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                lastMouseMoveX = tx;
                lastMouseMoveY = ty;
                break;
            case MotionEvent.ACTION_MOVE: {
                float dxF = (tx - lastMouseMoveX) * sensitivity;
                if (Math.abs(dxF) > CURSOR_ACCELERATION_THRESHOLD) dxF *= CURSOR_ACCELERATION;
                float dyF = (ty - lastMouseMoveY) * sensitivity;
                if (Math.abs(dyF) > CURSOR_ACCELERATION_THRESHOLD) dyF *= CURSOR_ACCELERATION;
                int dx = Mathf.roundPoint(dxF);
                int dy = Mathf.roundPoint(dyF);
                lastMouseMoveX = tx;
                lastMouseMoveY = ty;

                if (dx != 0 || dy != 0) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                    else
                        xServer.injectPointerMoveDelta(dx, dy);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
            default:
                break;
        }
    }

    public boolean isPointerButtonLeftEnabled() {
        return pointerButtonLeftEnabled;
    }

    public void setPointerButtonLeftEnabled(boolean pointerButtonLeftEnabled) {
        this.pointerButtonLeftEnabled = pointerButtonLeftEnabled;
    }

    public boolean isPointerButtonRightEnabled() {
        return pointerButtonRightEnabled;
    }

    public void setPointerButtonRightEnabled(boolean pointerButtonRightEnabled) {
        this.pointerButtonRightEnabled = pointerButtonRightEnabled;
    }

    public void setFourFingersTapCallback(Runnable fourFingersTapCallback) {
        this.fourFingersTapCallback = fourFingersTapCallback;
    }

    public boolean onExternalMouseEvent(MotionEvent event) {
        boolean handled = false;
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            int actionButton = event.getActionButton();
            switch (event.getAction()) {
                case MotionEvent.ACTION_BUTTON_PRESS:
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                        else
                            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                    } else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.RIGHTDOWN, 0, 0, 0);
                        else
                            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                    } else if (actionButton == MotionEvent.BUTTON_TERTIARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.MIDDLEDOWN, 0, 0, 0);
                        else
                            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_MIDDLE);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_BUTTON_RELEASE:
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                        else
                            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                    } else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.RIGHTUP, 0, 0, 0);
                        else
                            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                    } else if (actionButton == MotionEvent.BUTTON_TERTIARY) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.MIDDLEUP, 0, 0, 0);
                        else
                            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_MIDDLE);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_HOVER_MOVE:
                    float[] transformedPoint = mapPoint(event.getX(), event.getY());
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, (int)transformedPoint[0], (int)transformedPoint[1], 0);
                    else
                        xServer.injectPointerMove((int)transformedPoint[0], (int)transformedPoint[1]);
                    handled = true;
                    break;
                case MotionEvent.ACTION_SCROLL:
                    float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    if (scrollY <= -1.0f) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int)scrollY);
                        else {
                            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                        }
                    } else if (scrollY >= 1.0f) {
                        if (xServer.isRelativeMouseMovement())
                            xServer.getWinHandler().mouseEvent(MouseEventFlags.WHEEL, 0, 0,(int)scrollY);
                        else {
                            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                            xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                        }
                    }
                    handled = true;
                    break;
            }
        }
        return handled;
    }


    public float[] computeDeltaPoint(float lastX, float lastY, float x, float y) {
        final float[] result = {0, 0};

        XForm.transformPoint(xform, lastX, lastY, result);
        lastX = result[0];
        lastY = result[1];

        XForm.transformPoint(xform, x, y, result);
        x = result[0];
        y = result[1];

        result[0] = x - lastX;
        result[1] = y - lastY;
        return result;
    }

    private StateListDrawable createTransparentBg() {
        StateListDrawable stateListDrawable = new StateListDrawable();

        ColorDrawable focusedDrawable = new ColorDrawable(Color.TRANSPARENT);
        ColorDrawable defaultDrawable = new ColorDrawable(Color.TRANSPARENT);

        stateListDrawable.addState(new int[]{android.R.attr.state_focused}, focusedDrawable);
        stateListDrawable.addState(new int[]{}, defaultDrawable);

        return stateListDrawable;
    }

    public void setSimTouchScreen(boolean simTouchScreen) {
        if (this.simTouchScreen != simTouchScreen) releasePointerButtons();
        this.simTouchScreen = simTouchScreen;
        xServer.setSimulateTouchScreen(this.simTouchScreen);
    }

    public boolean isSimTouchScreen() {
        return simTouchScreen;
    }

    public void toggleFullscreen() {
        new Handler().postDelayed(() -> updateXform(getWidth(), getHeight(), xServer.screenInfo.width, xServer.screenInfo.height),
                UPDATE_FORM_DELAYED_TIME);
    }
    
    public void setMouseEnabled(boolean enabled) {
        this.mouseEnabled = enabled;
    }
}
