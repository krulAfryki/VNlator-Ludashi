package com.winlator.cmod.widget;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.MotionEvent;

import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.XServer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Quick taps (skipping text): every tap must reach the game as its own press and release. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = TouchpadTapTest.NoNativePictures.class)
public class TouchpadTapTest {
    /** The X server's drawables live in the app's native library. */
    @Implements(value = Drawable.class, isInAndroidSdk = false)
    public static class NoNativePictures {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected long allocate(int width, int height, int format) { return 1; }
    }

    private final List<String> events = new ArrayList<>();

    private static final class Screen extends XServerRendererView {
        Screen(Context context, XServer xServer) { super(context, xServer); }
        @Override public void onPause() {}
        @Override public void onResume() {}
        @Override public void onDestroy() {}
        @Override public void toggleFullscreen() {}
        @Override public boolean isFullscreen() { return false; }
        @Override public void setCursorVisible(boolean visible) {}
        @Override public void setScreenOffsetYRelativeToCursor(boolean relative) {}
        @Override public void setMagnifierZoom(float zoom) {}
        @Override public float getMagnifierZoom() { return 1f; }
        @Override public void setUnviewableWMClasses(String... classes) {}
        @Override public void addDirectContent(int id, Drawable drawable, GPUImage image) {}
        @Override public void nativeRemoveDirectContent(int window, int pixmap) {}
        @Override public void nativeSetCompositeRedirected(int window, boolean redirected) {}
        @Override public void nativeCompositeRedirect(int src, int dst, short x, short y) {}
        @Override public void onUpdateWindowContentDirect(Window window, Drawable drawable) {}
        @Override public void onUpdateWindowContentDirect(Window window, Drawable drawable, short x, short y) {}
        @Override public void onPointerMove(short x, short y) {}
        @Override public void requestRender() {}
        @Override public void queueEvent(Runnable action) {}
        @Override public void onSurfaceChanged(int width, int height) {}
        @Override public void forceCleanup() {}
        @Override public void setFpsWindowId(int id) {}
        @Override public void setPipMode(boolean pip) {}
        @Override public void setFrameRating(Object rating) {}
        @Override public void setFpsLimit(int fps) {}
        @Override public int getFpsLimit() { return 0; }
    }

    private TouchpadView view(boolean direct) {
        XServer xServer = new XServer(new ScreenInfo("1280x720"), "egl", null) {
            private boolean left;
            @Override public void injectPointerWarp(int x, int y) {}
            @Override public void injectPointerButtonPress(Pointer.Button button) {
                if (!left) events.add("press");
                left = true;
                pointer.setButton(button, true);
            }
            @Override public void injectPointerButtonRelease(Pointer.Button button) {
                if (left) events.add("release");
                left = false;
                pointer.setButton(button, false);
            }
        };
        xServer.setXServerView(new Screen(RuntimeEnvironment.getApplication(), xServer));
        TouchpadView view = new TouchpadView(RuntimeEnvironment.getApplication(), xServer, null, null);
        // Posted clicks only run in a view that is in a window.
        Robolectric.buildActivity(Activity.class).setup().get().setContentView(view);
        idle(10);
        view.layout(0, 0, 1280, 720);
        view.setSimTouchScreen(direct);
        events.clear();
        return view;
    }

    private static void touch(TouchpadView view, long down, int action) {
        MotionEvent event = MotionEvent.obtain(down, down, action, 600f, 300f, 0);
        view.onTouchEvent(event);
        event.recycle();
    }

    private static void idle(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private void twoTaps(boolean direct) {
        TouchpadView view = view(direct);
        for (int i = 0; i < 2; i++) {
            touch(view, i + 1, MotionEvent.ACTION_DOWN);
            idle(20);
            touch(view, i + 1, MotionEvent.ACTION_UP);
            idle(50);
        }
        idle(1000);
        assertEquals("[press, release, press, release]", events.toString());
    }

    @Test public void quickTapsInDirectTouch() {
        twoTaps(true);
    }

    @Test public void quickTapsOnTheTouchpad() {
        twoTaps(false);
    }
}
