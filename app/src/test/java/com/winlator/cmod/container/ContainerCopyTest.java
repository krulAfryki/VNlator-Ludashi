package com.winlator.cmod.container;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.xenvironment.ImageFs;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class, shadows = ContainerCopyTest.GpuShadow.class)
public class ContainerCopyTest {
    @Implements(value = GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static String getRenderer(String driver, Context context) { return "Test GPU"; }
    }

    private final Context context = RuntimeEnvironment.getApplication();

    private File home() {
        return new File(ImageFs.find(context).getRootDir(), "home");
    }

    private File container(int id) {
        File dir = new File(home(), ImageFs.USER + "-" + id);
        assertTrue(dir.mkdirs());
        FileUtils.writeString(new File(dir, ".container"), "{\"id\":" + id + ",\"name\":\"VN\",\"wineVersion\":\"wine-11.9-arm64ec\"}");
        return dir;
    }

    /** What a process killed at this moment would leave behind: the next start must not see a second container. */
    @Test(timeout = 60000) public void aCopyIsNotAContainerUntilItIsWhole() throws Exception {
        File source = container(1);
        // Reading a pipe waits for a writer, so the copy stops here.
        File pipe = new File(source, "pipe");
        assertEquals(0, new ProcessBuilder("mkfifo", pipe.getPath()).start().waitFor());
        ContainerManager manager = new ContainerManager(context);
        AtomicReference<Boolean> done = new AtomicReference<>();
        manager.duplicateContainerAsync(manager.getContainerById(1), done::set);
        Thread.sleep(500);
        assertEquals(1, new ContainerManager(context).getContainers().size());
        assertFalse(new File(home(), ImageFs.USER + "-2").exists());

        try (FileOutputStream out = new FileOutputStream(pipe)) {
            out.flush();
        }
        for (int i = 0; i < 200 && done.get() == null; i++) {
            Thread.sleep(50);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(Boolean.TRUE, done.get());
        ContainerManager after = new ContainerManager(context);
        assertEquals(2, after.getContainers().size());
        assertTrue(after.getContainerById(2).getRootDir().isDirectory());
        assertEquals(2, home().list().length);
    }

    @Test public void leftoversOfAKilledCopyOrRemovalAreDeleted() {
        container(1);
        File copying = new File(home(), ".copying-2"), removing = new File(home(), ".removing-" + ImageFs.USER + "-3");
        assertTrue(new File(copying, ".wine").mkdirs());
        assertTrue(new File(removing, ".wine").mkdirs());
        ContainerManager manager = new ContainerManager(context);
        assertEquals(1, manager.getContainers().size());
        manager.removeLeftovers();
        assertEquals(1, home().list().length);
        assertTrue(manager.removeContainer(manager.getContainerById(1)));
        assertEquals(0, home().list().length);
    }
}
