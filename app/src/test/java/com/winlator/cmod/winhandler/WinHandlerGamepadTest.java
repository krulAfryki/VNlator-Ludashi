package com.winlator.cmod.winhandler;

import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.inputcontrols.ExternalController;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class WinHandlerGamepadTest {
    private static WinHandler handler() {
        // Not created: the state while the game screen is not built yet (portrait screens wait).
        return new WinHandler(Robolectric.buildActivity(XServerDisplayActivity.class).get());
    }

    @Test
    public void gamepadInputBeforeTheControlsExistDoesNotCrash() {
        WinHandler winHandler = handler();
        ExternalController controller = ReflectionHelpers.callConstructor(ExternalController.class);
        winHandler.sendGamepadState(controller);
        winHandler.sendGamepadState();
    }

    @Test
    public void rumbleWhileControllersComeAndGo() throws Exception {
        WinHandler winHandler = handler();
        AtomicBoolean done = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread rumble = new Thread(() -> {
            try {
                while (!done.get()) {
                    // Slot 3 has no device: the whole table is walked every time.
                    ReflectionHelpers.callInstanceMethod(winHandler, "triggerVibration",
                            ClassParameter.from(int.class, 1000), ClassParameter.from(int.class, 0),
                            ClassParameter.from(int.class, 100), ClassParameter.from(int.class, 3));
                }
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        rumble.start();
        long end = System.currentTimeMillis() + 3000;
        for (int id = 1; System.currentTimeMillis() < end && failure.get() == null; id++) {
            ReflectionHelpers.callInstanceMethod(winHandler, "assignSlot", ClassParameter.from(int.class, id));
            if (id > 2) ReflectionHelpers.callInstanceMethod(winHandler, "releaseSlot", ClassParameter.from(int.class, id - 2));
        }
        done.set(true);
        rumble.join(5000);
        assertNull(failure.get());
    }
}
