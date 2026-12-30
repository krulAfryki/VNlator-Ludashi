package com.winlator.cmod.container;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.winlator.cmod.R;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.ContainerSessionGate;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.MSLink;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.xenvironment.ImageFs;

import java.util.Arrays;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

public class ContainerManager {
    // Folders that are not (or no longer) whole containers. Their names do not start with "xuser-", so they are never listed.
    private static final String COPYING = ".copying-";
    private static final String REMOVING = ".removing-";
    /** Held while folders are created, copied or removed, so none of those is taken for a leftover. */
    private static final Object FILES = new Object();
    private final ArrayList<Container> containers = new ArrayList<>();
    private int maxContainerId = 0;
    private final File homeDir;
    private final Context context;

    private boolean isInitialized = false; // New flag to track initialization

    public ContainerManager(Context context) {
        this.context = context;
        File rootDir = ImageFs.find(context).getRootDir();
        homeDir = new File(rootDir, "home");
        loadContainers();
        isInitialized = true;
    }

    // Check if the ContainerManager is fully initialized
    public boolean isInitialized() {
        return isInitialized;
    }

    public ArrayList<Container> getContainers() {
        return containers;
    }

    // Load containers from the home directory
    private void loadContainers() {
        containers.clear();
        maxContainerId = 0;

        File[] files = homeDir.listFiles();
        if (files == null) return;
        String prefix = ImageFs.USER + "-";
        for (File file : files) {
            if (!file.isDirectory() || !file.getName().startsWith(prefix)) continue;
            // One unreadable container must not hide the others.
            try {
                Container container = new Container(Integer.parseInt(file.getName().substring(prefix.length())), this);
                container.setRootDir(file);
                File configFile = container.getConfigFile();
                if (!configFile.isFile() || configFile.length() == 0) continue;
                container.loadData(new JSONObject(FileUtils.readString(configFile)));
                containers.add(container);
                maxContainerId = Math.max(maxContainerId, container.id);
            }
            catch (JSONException | RuntimeException e) {
                Log.e("ContainerManager", "Skipping unreadable container " + file.getName(), e);
            }
        }
    }


    public Context getContext() {
        return context;
    }


    public void activateContainer(Container container) {
        container.setRootDir(new File(homeDir, ImageFs.USER+"-"+container.id));

        WineThemeManager.getUserWallpaperFile(context);

        File file = new File(homeDir, ImageFs.USER);
        if (file.exists() && !FileUtils.isSymlink(file) && file.isDirectory()) {
            Log.w("ContainerManager", "Repairing stale real xuser directory before activation");
            if (!FileUtils.delete(file)) {
                Log.e("ContainerManager", "Unable to remove stale xuser directory: " + file.getAbsolutePath());
            }
        }
        else if (file.exists() && !file.delete()) {
            Log.e("ContainerManager", "Unable to remove stale xuser alias: " + file.getAbsolutePath());
        }

        FileUtils.symlink("./"+ImageFs.USER+"-"+container.id, file.getPath());
        if (!FileUtils.isSymlink(file)) {
            Log.e("ContainerManager", "Unable to activate container: xuser alias was not created for container " + container.id);
        }
    }

    /** Deletes what a copy or removal left behind when the app was killed during it. */
    public void removeLeftoversAsync() {
        Executors.newSingleThreadExecutor().execute(this::removeLeftovers);
    }

    void removeLeftovers() {
        synchronized (FILES) {
            File[] files = homeDir.listFiles();
            if (files == null) return;
            for (File file : files) {
                String name = file.getName();
                if (name.startsWith(COPYING) || name.startsWith(REMOVING)) FileUtils.delete(file);
            }
        }
    }

    public void createContainerAsync(final JSONObject data, ContentsManager contentsManager, Callback<Container> callback) {
        final Handler handler = new Handler();
        Executors.newSingleThreadExecutor().execute(() -> {
            final Container container = createContainer(data, contentsManager);
            handler.post(() -> callback.call(container));
        });
    }

    public void duplicateContainerAsync(Container container, Callback<Boolean> callback) {
        final Handler handler = new Handler();
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean done = whileIdle(container, () -> duplicateContainer(container));
            handler.post(() -> callback.call(done));
        });
    }

    public void removeContainerAsync(Container container, Callback<Boolean> callback) {
        final Handler handler = new Handler();
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean done = whileIdle(container, () -> removeContainer(container));
            handler.post(() -> callback.call(done));
        });
    }

    /** Runs a change of the container's files only while no Wine session uses it. */
    private static boolean whileIdle(Container container, BooleanSupplier change) {
        if (!ContainerSessionGate.edit(container.id)) return false;
        try {
            return change.getAsBoolean();
        }
        finally {
            ContainerSessionGate.edited(container.id);
        }
    }

    private int findNextContainerId() {
        int id = Math.max(1, maxContainerId + 1);
        while (new File(homeDir, ImageFs.USER + "-" + id).exists()) id++;
        return id;
    }

    private Container createContainer(JSONObject data, ContentsManager contentsManager) {
        synchronized (FILES) {
            return createLocked(data, contentsManager);
        }
    }

    private Container createLocked(JSONObject data, ContentsManager contentsManager) {
        try {
            int id = findNextContainerId();
            data.put("id", id);

            File containerDir = new File(homeDir, ImageFs.USER+"-"+id);
            if (!containerDir.mkdirs()) {
                Log.e("ContainerManager", "Unable to create container directory: " + containerDir);
                return null;
            }

            Container container = new Container(id, this);
            container.setRootDir(containerDir);
            container.loadData(data);

            container.setWineVersion(data.getString("wineVersion"));

            if (!extractContainerPatternFile(container, container.getWineVersion(), contentsManager, containerDir, null)) {
                FileUtils.delete(containerDir);
                return null;
            }

//            // Extract the selected graphics driver files
//            String driverVersion = container.getGraphicsDriverVersion();
//            if (!extractGraphicsDriverFiles(driverVersion, containerDir, null)) {
//                FileUtils.delete(containerDir);
//                return null;
//            }

            container.saveData();
            com.winlator.cmod.core.VnProbeInstaller.install(context, container);
            maxContainerId = Math.max(maxContainerId, id);
            containers.add(container);
            return container;
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return null;
    }


    private boolean duplicateContainer(Container srcContainer) {
        synchronized (FILES) {
            removeLeftovers();
            return duplicateLocked(srcContainer);
        }
    }

    private boolean duplicateLocked(Container srcContainer) {
        int id = findNextContainerId();

        // The copy gets its container name only when it is whole: a copy killed half way has the source's
        // settings file and would otherwise be listed as a finished container.
        File target = new File(homeDir, ImageFs.USER + "-" + id);
        File dstDir = new File(homeDir, COPYING + id);
        if (!dstDir.mkdirs()) return false;

        // Use the refactored copy method that doesn't require a Context for File operations
        if (!FileUtils.copy(srcContainer.getRootDir(), dstDir, file -> FileUtils.chmod(file, 0771))) {
            FileUtils.delete(dstDir);
            return false;
        }

        // Start from the source's saved settings, so everything it was tuned with is kept.
        Container dstContainer = new Container(id, this);
        dstContainer.setRootDir(dstDir);
        try {
            JSONObject data = new JSONObject(FileUtils.readString(srcContainer.getConfigFile()));
            data.put("id", id);
            data.put("name", srcContainer.getName() + " (" + context.getString(R.string._copy) + ")");
            dstContainer.loadData(data);
        }
        catch (JSONException e) {
            Log.e("ContainerManager", "Unable to read the settings of container " + srcContainer.id, e);
            FileUtils.delete(dstDir);
            return false;
        }
        dstContainer.setWineVersion(srcContainer.getWineVersion());
        dstContainer.saveData();
        if (!dstContainer.getConfigFile().isFile() || !dstDir.renameTo(target)) {
            FileUtils.delete(dstDir);
            return false;
        }
        dstContainer.setRootDir(target);

        maxContainerId = Math.max(maxContainerId, id);
        containers.add(dstContainer);
        return true;
    }


    /** The caller must hold the container (ContainerSessionGate). */
    public boolean removeContainer(Container container) {
        synchronized (FILES) {
            removeLeftovers();
            // Renamed first: a half deleted container must not stay in the list.
            File rootDir = container.getRootDir();
            File doomed = new File(homeDir, REMOVING + rootDir.getName());
            if (rootDir.renameTo(doomed)) FileUtils.delete(doomed);
            else if (!FileUtils.delete(rootDir)) return false;
        }
        containers.remove(container);
        return true;
    }

    /** Cheap check for the start page: does not read the shortcuts or decode their pictures. */
    public boolean hasShortcuts() {
        for (Container container : containers) {
            adoptPublicLinks(container.getDesktopDir());
            String[] names = container.getDesktopDir().list();
            if (names == null) continue;
            for (String name : names) if (name.endsWith(".desktop") || name.endsWith(".lnk")) return true;
        }
        return false;
    }

    /**
     * Installers that install "for all users" (the prefix user is an administrator, so most do) put their
     * shortcut on C:\\users\\Public\\Desktop. It is moved to the user's desktop, where the library looks.
     */
    static void adoptPublicLinks(File desktopDir) {
        File users = desktopDir.getParentFile().getParentFile();
        File[] links = new File(users, "Public/Desktop").listFiles((dir, name) -> name.endsWith(".lnk"));
        if (links == null) return;
        for (File link : links) {
            String base = link.getName().substring(0, link.getName().length() - 4);
            File target = new File(desktopDir, link.getName());
            // A game of that name is in the library already: leave the link where the installer put it.
            if (target.exists() || new File(desktopDir, base + ".desktop").exists()) continue;
            if (desktopDir.isDirectory() || desktopDir.mkdirs()) link.renameTo(target);
        }
    }

    public ArrayList<Shortcut> loadShortcuts() {
        ArrayList<Shortcut> shortcuts = new ArrayList<>();
        for (Container container : containers) {
            File desktopDir = container.getDesktopDir();
            adoptPublicLinks(desktopDir);
            ArrayList<File> files = new ArrayList<>();
            File[] desktopFiles = desktopDir.listFiles();
            if (desktopFiles != null) files.addAll(Arrays.asList(desktopFiles));
            if (files != null) {
                for (File file : files) {
                    String fileName = file.getName();
                    if (fileName.endsWith(".lnk")) {
                        String filePath = file.getPath();
                        File desktopFile = new File(filePath.substring(0, filePath.lastIndexOf(".")) + ".desktop");
                        if (!desktopFile.exists()) {
                            MSLink.createDesktopFile(file, context);
                            shortcuts.add(new Shortcut(container, desktopFile));
                        }
                    }
                    else if (fileName.endsWith(".desktop")) shortcuts.add(new Shortcut(container, file));
                }
            }
        }

        shortcuts.sort(Comparator.comparing(a -> a.name));
        return shortcuts;
    }

    public int getNextContainerId() {
        return findNextContainerId();
    }

    public Container getContainerById(int id) {
        for (Container container : containers) if (container.id == id) return container;
        return null;
    }

    private void extractCommonDlls(WineInfo wineInfo, String srcName, String dstName, File containerDir, OnExtractFileListener onExtractFileListener) throws JSONException {
        File srcDir = new File(wineInfo.path + "/lib/wine/" + srcName);

        File staleIcuDll = new File(containerDir, ".wine/drive_c/windows/" + dstName + "/icu.dll");
        if (staleIcuDll.exists() && !FileUtils.delete(staleIcuDll))
            throw new JSONException("Could not remove incompatible " + dstName + "/icu.dll");

        File[] srcfiles = srcDir.listFiles(file -> file.isFile());
        if (srcfiles == null) throw new JSONException("Missing Wine files");

        for (File file : srcfiles) {
            String dllName = file.getName();
            if (dllName.equals("iexplore.exe") && wineInfo.isArm64EC() && srcName.equals("aarch64-windows"))
                file = new File(wineInfo.path + "/lib/wine/" + "i386-windows/iexplore.exe");
            if (dllName.equals("tabtip.exe") || dllName.equals("icu.dll"))
                continue;
            File dstFile = new File(containerDir, ".wine/drive_c/windows/" + dstName + "/" + dllName);
            if (dstFile.exists()) continue;
            if (onExtractFileListener != null ) {
                dstFile = onExtractFileListener.onExtractFile(dstFile, 0);
                if (dstFile == null) continue;
            }
            FileUtils.copy(file, dstFile);
        }
    }

    public boolean extractContainerPatternFile(Container container, String wineVersion, ContentsManager contentsManager, File containerDir, OnExtractFileListener onExtractFileListener) {
        WineInfo wineInfo = WineInfo.fromIdentifier(context, contentsManager, wineVersion);
        if (wineInfo.path == null || wineInfo.path.isEmpty()) return false;
        String containerPattern = wineVersion + "_container_pattern.tzst";
        boolean result = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, containerPattern, containerDir, onExtractFileListener);

        if (!result) {
            File containerPatternFile = new File(wineInfo.path + "/prefixPack.txz");
            result = TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, containerPatternFile, containerDir);
        }

        if (result) {
            try {
                if (wineInfo.isArm64EC())
                    extractCommonDlls(wineInfo, "aarch64-windows", "system32", containerDir, onExtractFileListener); // arm64ec only
                else
                    extractCommonDlls(wineInfo, "x86_64-windows", "system32", containerDir, onExtractFileListener);

                extractCommonDlls(wineInfo, "i386-windows", "syswow64", containerDir, onExtractFileListener);
            }
            catch (JSONException e) {
                return false;
            }
        }
   
        return result;
    }

    public Container getContainerForShortcut(Shortcut shortcut) {
        // Search for the container by its ID
        for (Container container : containers) {
            if (container.id == shortcut.getContainerId()) {
                return container;
            }
        }
        return null;  // Return null if no matching container is found
    }

    // Utility method to run on UI thread
    private void runOnUiThread(Runnable action) {
        new Handler(Looper.getMainLooper()).post(action);
    }



}
