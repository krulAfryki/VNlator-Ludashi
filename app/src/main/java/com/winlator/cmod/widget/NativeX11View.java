package com.winlator.cmod.widget;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.widget.FrameLayout;
import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Keyboard;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.XServer;
import java.io.File;
import androidx.preference.PreferenceManager;
import com.winlator.cmod.lsfg.LosslessScaling;

/** Android surface and input adapter. X11 clients, resources, DRI3 and Present live in C++. */
public final class NativeX11View extends XServerRendererView implements SurfaceHolder.Callback,
        Pointer.OnPointerMotionListener, Keyboard.OnKeyboardListener, VulkanRendererControls {
    private long handle;
    private final int backend;
    private boolean fullscreen, cursorVisible, destroyed;
    private int fpsLimit;
    private volatile float zoom = 1f;
    private int filterMode, postFXMode, stretchMode;
    private float sharpness = .5f;
    private boolean frameGenRequested, frameGenEnabled, paused;
    private String frameGenCache;
    private String frameGenEngine = "lsfg";
    private int frameGenMultiplier = 2, frameGenTargetRate = -1, frameGenFlowScale = 70;
    private float frameGenRefresh = 60f;
    private long visualRevision, generatedFrames;
    private Runnable frameGenListener;
    private final Runnable frameGenCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || paused || handle == 0) return;
                long[] state = nativeVisualState(handle);
                boolean pending = state == null || state[0] < visualRevision || (state[1] & 1) == 0;
                if (!pending) {
                    boolean enabled = (state[1] & 4) != 0;
                    generatedFrames = state[2];
                    boolean rejected = frameGenRequested && !enabled;
                    if (rejected) {
                        frameGenRequested = false;
                        applyVisualOptions();
                        notifyPacing();
                        pending = true;
                    }
                    if (frameGenEnabled != enabled || rejected) {
                        frameGenEnabled = enabled;
                        notifyFrameGenerationStateChanged();
                        updateBufferSize();
                    }
                }
                // No status timer when FG is off. Enabled sessions also detect
                // an engine fallback without a Java callback on every frame.
                if (pending || frameGenRequested || frameGenEnabled) postDelayed(this, 100L);
            }
        }
    };
    private Runnable readyCallback;
    private boolean ready;
    private boolean started;
    private final android.content.SharedPreferences preferences;
    private final DisplayManager displayManager;
    private boolean displayListenerRegistered, diagnosticsEnabled;
    private Surface votedSurface;
    private float votedRate, reportedRefresh = -1f, reportedRequest = -1f;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            synchronized (NativeX11View.this) {
                Display display = getDisplay();
                if (!destroyed && display != null && display.getDisplayId() == id) updateOptions();
            }
        }
    };
    private FrameRating classicHud;
    private WinlatorHUD modernHud;
    private int hudMode;
    private long hudWindow;
    private String hudRenderer = "", hudGpu = "";
    private final Runnable hudCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || handle == 0 || hudMode == 0) return;
                try {
                    updateHud();
                } catch (Throwable e) {
                    WinlatorHUD.report("update", e);
                    if (modernHud != null) modernHud.disableByUser(false);
                    if (classicHud != null) classicHud.disableByUser(false);
                    setHudMode(0);
                    return;
                }
            }
            postDelayed(this, 500L);
        }
    };
    private void updateHud() {
        String[] sample = nativeHudSnapshot(handle);
        if (sample != null && sample.length == 4) {
            long window = Long.parseLong(sample[0]);
            boolean changed = window != hudWindow;
            if (window != 0) {
                if (changed || !hudRenderer.equals(sample[2]) || !hudGpu.equals(sample[3])) {
                    if (hudMode == 2 && modernHud != null) {
                        modernHud.onRendererDetected(sample[2].isEmpty() ? ((com.winlator.cmod.XServerDisplayActivity)getContext()).getHudGraphicsFallback() : sample[2]);
                        if (!sample[3].isEmpty()) modernHud.setGpuName(sample[3]);
                    }
                    if (hudMode == 1 && classicHud != null) {
                        classicHud.setVisibility(VISIBLE);
                        classicHud.setRenderer(sample[2].isEmpty() ? ((com.winlator.cmod.XServerDisplayActivity)getContext()).getHudGraphicsFallback() : sample[2]);
                        if (!sample[3].isEmpty()) classicHud.setGpuName(sample[3]);
                    }
                }
            } else if (hudWindow != 0) {
                if (modernHud != null) modernHud.onRendererGone();
                if (classicHud != null) { classicHud.setVisibility(GONE); classicHud.reset(); }
            }
            hudWindow = window;
            hudRenderer = sample[2]; hudGpu = sample[3];
        }
        String[] frames = nativeFrameSources(handle);
        if (hudMode == 2 && modernHud != null) modernHud.onFrameSources(frames);
        if (hudMode == 1 && classicHud != null)
            classicHud.setNativeFps(com.winlator.cmod.widget.hud.FrameSource.fps(com.winlator.cmod.widget.hud.FrameSource.parse(frames)));
    }
    private final Runnable startupCheck = new Runnable() {
        @Override public void run() {
            synchronized (NativeX11View.this) {
                if (destroyed || handle == 0 || ready) return;
                String error = nativeError(handle);
                if (!error.isEmpty()) {
                    android.util.Log.e("LudashiX11", error);
                    android.widget.Toast.makeText(getContext(), "Native X11: " + error,
                            android.widget.Toast.LENGTH_LONG).show();
                    ready = true;
                    if (readyCallback != null) readyCallback.run();
                    return;
                }
                if (started && nativeStartupContent(handle)) {
                    ready = true;
                    if (readyCallback != null) readyCallback.run();
                    return;
                }
            }
            postDelayed(this, 100L);
        }
    };
    static { System.loadLibrary("ludashix11"); }
    public NativeX11View(Context context, XServer inputProxy) {
        this(context, inputProxy, false);
    }
    public NativeX11View(Context context, XServer inputProxy, boolean validationEnabled) {
        this(context, inputProxy, validationEnabled, "", "", "", 2, false, 0, 6);
    }
    public NativeX11View(Context context, XServer inputProxy, boolean validationEnabled,
                         String driverPath, String libraryName, String nativeLibDir, int presentMode, boolean swapRB, int backend, int displayXFlags) {
        super(context, inputProxy);
        this.backend = backend == 1 || backend == 2 ? backend : 0;
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        handle = nativeCreate(inputProxy.screenInfo.width, inputProxy.screenInfo.height, validationEnabled,
                driverPath, libraryName, nativeLibDir, presentMode, swapRB, this.backend, displayXFlags);
        setRawInputEnabled(!inputProxy.isRelativeMouseMovement());
        nativeWindowListener(handle, this);
        inputProxy.setXServerView(this);
        inputProxy.cursorLocker.setEnabled(false);
        inputProxy.pointer.addOnPointerMotionListener(this);
        inputProxy.keyboard.addOnKeyboardListener(this);
        setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        getHolder().addCallback(this);
        updateOptions();
    }
    private Object displayTimeline;
    @androidx.annotation.Keep
    private void onNativeWindowMapped(int pid, String className, boolean wow64) {
        post(() -> {
            if (!destroyed && getContext() instanceof com.winlator.cmod.XServerDisplayActivity)
                ((com.winlator.cmod.XServerDisplayActivity)getContext()).assignNativeTaskAffinity(pid, className, wow64);
        });
    }
    private static native void nativeWindowListener(long handle, NativeX11View view);
    private void startDisplayTimeline() {
        if (backend == 2 && !paused && !destroyed && displayTimeline == null && Build.VERSION.SDK_INT >= 33)
            displayTimeline = new DisplayTimeline33(this);
    }
    private void stopDisplayTimeline() {
        if (displayTimeline != null && Build.VERSION.SDK_INT >= 33) {
            ((DisplayTimeline33) displayTimeline).stop();
            displayTimeline = null;
        }
        if (handle != 0) nativeFrameTimeline(handle, -1);
    }
    @androidx.annotation.RequiresApi(33)
    private static final class DisplayTimeline33 implements android.view.Choreographer.VsyncCallback {
        final NativeX11View view;
        final android.view.Choreographer choreographer = android.view.Choreographer.getInstance();
        boolean running = true;
        DisplayTimeline33(NativeX11View view) { this.view = view; choreographer.postVsyncCallback(this); }
        public void onVsync(android.view.Choreographer.FrameData frame) {
            synchronized (view) {
                if (!running || view.destroyed || view.paused || view.handle == 0) return;
                nativeFrameTimeline(view.handle, frame.getPreferredFrameTimeline().getVsyncId());
                choreographer.postVsyncCallback(this);
            }
        }
        void stop() { running = false; choreographer.removeVsyncCallback(this); }
    }

    public boolean isVulkanBackend() { return backend == 0; }
    public String getBackendName() { return backend == 2 ? "DisplayX" : backend == 1 ? "EGL" : "Vulkan"; }
    public synchronized void setReadyCallback(Runnable callback) { readyCallback = callback; if (ready) callback.run(); }
    public synchronized void setDiagnosticsEnabled(boolean enabled) {
        setDiagnosticsEnabled(enabled, true);
    }
    public synchronized void setDiagnosticsEnabled(boolean enabled, boolean commandCacheEnabled) {
        diagnosticsEnabled = enabled;
        if (enabled) reportedRefresh = reportedRequest = -1f;
        if (handle != 0) nativeDiagnostics(handle, enabled, commandCacheEnabled);
    }
    private synchronized void startDisplayListener() {
        if (!destroyed && !displayListenerRegistered && displayManager != null && isAttachedToWindow()) {
            displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
            displayListenerRegistered = true;
        }
    }
    private synchronized void stopDisplayListener() {
        if (displayListenerRegistered && displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
            displayListenerRegistered = false;
        }
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startDisplayListener();
        updateOptions();
    }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        removeCallbacks(hudCheck);
        if (visibility == VISIBLE && hudMode != 0) post(hudCheck);
    }
    @Override protected void onDetachedFromWindow() {
        stopDisplayListener();
        super.onDetachedFromWindow();
    }
    public synchronized void start(String socket, String shm) {
        if (handle == 0 || destroyed) throw new IllegalStateException("Native X11 session was closed");
        File parent = new File(socket).getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs())
            throw new IllegalStateException("Cannot create native X11 socket directory");
        nativeStart(handle, socket, shm);
        started = true;
        post(startupCheck);
    }
    /** The user picked another refresh rate. */
    public void refreshPanelRate() { updateOptions(); }
    private synchronized void updateOptions() {
        if (handle == 0) return;
        Display display = getDisplay();
        float refresh = display != null ? display.getRefreshRate() : 60f;
        float requested = 0f;
        java.util.TreeSet<Integer> rates = new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        if (display != null) {
            for (Display.Mode mode : display.getSupportedModes()) rates.add(Math.round(mode.getRefreshRate()));
            int chosen = com.winlator.cmod.core.PanelRefresh.chosen(preferences, com.winlator.cmod.core.PanelRefresh.rates(display));
            Display.Mode mode = com.winlator.cmod.core.PanelRefresh.pickMode(display, chosen);
            if (mode != null) requested = mode.getRefreshRate();
        }
        // Vote for the rate the user picked. With "automatic" the Surface has no vote (0 takes
        // an earlier one back); virtual RandR rates stay independent.
        Surface surface = getHolder().getSurface();
        if ((requested > 0f || votedRate > 0f) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                surface != null && surface.isValid() && (surface != votedSurface || requested != votedRate)) {
            try {
                surface.setFrameRate(requested, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                votedSurface = surface; votedRate = requested;
            } catch (IllegalArgumentException | IllegalStateException error) {
                android.util.Log.w("LudashiX11", "Surface refresh-rate vote failed", error);
            }
        }
        if (diagnosticsEnabled && (refresh != reportedRefresh || requested != reportedRequest)) {
            android.util.Log.i("LudashiX11", "X11Refresh active=" + refresh + " requested=" + requested
                    + " chosen=" + (requested > 0f));
            reportedRefresh = refresh; reportedRequest = requested;
        }
        if (rates.isEmpty()) rates.add(Math.round(refresh));
        int[] supported = new int[rates.size()];
        int index = 0;
        for (int hz : rates) supported[index++] = hz;
        nativeRefreshRates(handle, supported);
        nativeOptions(handle, fullscreen, cursorVisible, fpsLimit, refresh);
        nativeFitWindow(handle, fitMode);
        if (frameGenRefresh != refresh) {
            frameGenRefresh = refresh;
            if (frameGenRequested) applyVisualOptions();
        }
    }
    @Override public synchronized void surfaceCreated(SurfaceHolder holder) { updateOptions(); startDisplayTimeline(); }
    @Override public synchronized void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        // w/h are the buffer size, which differs from the view with a fixed buffer size.
        viewTransformation.update(getWidth() > 0 ? getWidth() : w, getHeight() > 0 ? getHeight() : h,
                xServer.screenInfo.width, xServer.screenInfo.height, isIntegerScaling());
        if (handle != 0) nativeSurface(handle, holder.getSurface());
        updateOptions();
    }
    @Override public synchronized void surfaceDestroyed(SurfaceHolder holder) {
        stopDisplayTimeline();
        votedSurface = null; votedRate = 0f;
        if (handle != 0) nativeSurface(handle, null);
    }
    @Override public synchronized void onPause() {
        paused = true;
        stopDisplayTimeline();
        stopDisplayListener();
        removeCallbacks(hudCheck);
        removeCallbacks(frameGenCheck);
        if (handle != 0) nativeHudEnabled(handle, false);
    }
    @Override public synchronized void onResume() {
        paused = false;
        startDisplayTimeline();
        startDisplayListener(); updateOptions(); setHudMode(hudMode);
        if (frameGenRequested || frameGenEnabled) { removeCallbacks(frameGenCheck); post(frameGenCheck); }
    }
    @Override public void onDestroy() { close(); }
    public synchronized void close() {
        if (destroyed) return;
        destroyed = true;
        stopDisplayTimeline();
        stopDisplayListener();
        removeCallbacks(startupCheck);
        removeCallbacks(hudCheck);
        removeCallbacks(frameGenCheck);
        frameGenListener = null;
        frameGenEnabled = false;
        xServer.pointer.removeOnPointerMotionListener(this);
        xServer.keyboard.removeOnKeyboardListener(this);
        long old = handle; handle = 0;
        if (old != 0) nativeDestroy(old);
    }
    @Override public void forceCleanup() { close(); }
    @Override public synchronized void onPointerMove(short x, short y) {
        if (handle != 0) nativeInput(handle, 0, x, y);
    }
    public synchronized void moveRelative(int dx, int dy) {
        if (handle != 0) nativeInput(handle, 3, dx, dy);
    }
    public synchronized void warpPointer(int x, int y) {
        if (handle != 0) nativeInput(handle, 4, x, y);
    }
    /** Where the X server has the pointer (screen pixels), also after the game moved it; null without a server. */
    public synchronized int[] getPointerPosition() {
        int[] out = new int[2];
        return !destroyed && handle != 0 && nativePointer(handle, out) ? out : null;
    }
    public synchronized void setRawInputEnabled(boolean enabled) {
        if (handle != 0) nativeInput(handle, 5, enabled ? 1 : 0, 0);
    }
    public synchronized long getFocusedWindowHandle() { return handle != 0 ? nativeFocusHandle(handle) : 0; }
    public synchronized boolean hasWindowHandle(long hwnd) { return handle != 0 && nativeHasWindow(handle, hwnd); }
    @Override public synchronized void onPointerButtonPress(Pointer.Button button) { if (handle != 0) nativeInput(handle, 1, button.code(), 1); }
    @Override public synchronized void onPointerButtonRelease(Pointer.Button button) { if (handle != 0) nativeInput(handle, 1, button.code(), 0); }
    @Override public synchronized void onKeyPress(byte code, int keysym) {
        if (handle == 0) return;
        // A character outside the server's US layout (accents from a hardware keyboard or IME).
        if (keysym > 0x7e) {
            int symbol = com.winlator.cmod.core.TextInput.keysym(keysym);
            nativeInput(handle, 6, symbol, 1);
            nativeInput(handle, 6, symbol, 0);
        }
        else nativeInput(handle, 2, code & 255, 1);
    }
    /** Text input by X keysym. */
    public synchronized void injectKeysym(int keysym, boolean down) { if (handle != 0) nativeInput(handle, 6, keysym, down ? 1 : 0); }
    @Override public synchronized void onKeyRelease(byte code) { if (handle != 0) nativeInput(handle, 2, code & 255, 0); }
    @Override public void toggleFullscreen() { fullscreen = !fullscreen; updateOptions(); }
    @Override public boolean isFullscreen() { return fullscreen; }
    @Override public void setCursorVisible(boolean value) { cursorVisible = value; updateOptions(); }
    @Override public void setFpsLimit(int value) { fpsLimit = Math.max(0, value); updateOptions(); notifyPacing(); }
    /** Lets the activity pick the panel refresh rate for this FPS limit (see PanelRefresh). */
    private synchronized void notifyPacing() {
        if (!destroyed && getContext() instanceof com.winlator.cmod.XServerDisplayActivity)
            ((com.winlator.cmod.XServerDisplayActivity) getContext()).onRendererPacingChanged(fpsLimit, frameGenRequested);
    }
    @Override public int getFpsLimit() { return fpsLimit; }
    @Override public synchronized void setMagnifierZoom(float value) {
        zoom = Float.isFinite(value) ? Math.max(1f, Math.min(3f, value)) : 1f;
        if (handle != 0) nativeMagnifierZoom(handle, zoom);
        updateBufferSize();
    }
    @Override public float getMagnifierZoom() { return zoom; }
    @Override public void setScreenOffsetYRelativeToCursor(boolean value) {}
    @Override public synchronized void setUnviewableWMClasses(String... values) {
        if (handle != 0) nativeUnviewableWMClasses(handle, values);
    }
    @Override public void addDirectContent(int w, Drawable d, GPUImage i) {}
    @Override public void nativeRemoveDirectContent(int w, int p) {}
    @Override public void nativeSetCompositeRedirected(int w, boolean r) {}
    @Override public void nativeCompositeRedirect(int s, int d, short x, short y) {}
    @Override public void onUpdateWindowContentDirect(Window w, Drawable d) {}
    @Override public void onUpdateWindowContentDirect(Window w, Drawable d, short x, short y) {}
    @Override public void requestRender() {}
    @Override public void queueEvent(Runnable action) { post(action); }
    @Override public void onSurfaceChanged(int w, int h) { viewTransformation.update(w, h, xServer.screenInfo.width, xServer.screenInfo.height, isIntegerScaling()); }
    @Override public void setFpsWindowId(int id) {}
    @Override public void setPipMode(boolean pip) {}
    @Override public void setFrameRating(Object rating) {
        if (rating instanceof FrameRating) {
            classicHud = (FrameRating) rating;
            classicHud.setFrameGenerationSource(this);
            classicHud.enableByUser();
            setHudMode(1);
        } else if (rating instanceof WinlatorHUD) {
            modernHud = (WinlatorHUD) rating;
            modernHud.setFrameGenerationSource(this);
            setHudMode(2);
        }
    }
    public synchronized void setHudMode(int mode) {
        removeCallbacks(hudCheck);
        hudMode = mode; hudWindow = 0;
        hudRenderer = ""; hudGpu = "";
        if (classicHud != null) classicHud.reset();
        if (handle == 0 || destroyed) return;
        nativeHudEnabled(handle, mode != 0);
        if (mode != 0) post(hudCheck);
    }
    private void applyVisualOptions() {
        if (handle == 0 || destroyed) return;
        visualRevision = nativeVisualOptions(handle, filterMode, postFXMode, stretchMode, sharpness,
                frameGenRequested, frameGenCache, frameGenMultiplier, frameGenTargetRate,
                frameGenFlowScale, frameGenRefresh, "wfg".equals(frameGenEngine) ? 1 : 0);
        if (frameGenRequested || frameGenEnabled) {
            removeCallbacks(frameGenCheck);
            post(frameGenCheck);
        }
        updateBufferSize();
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateBufferSize();
    }
    private int fixedBufferWidth, fixedBufferHeight;
    /**
     * Composite at the game's resolution and let the display hardware scale it to the view.
     *
     * The X screen (VNs: usually 1280x720) is scaled to fit the view anyway. Rendering the Vulkan
     * swapchain at view size made the compositor write, and SurfaceFlinger/the display read, a
     * full-panel buffer every frame (2.6-4.5 MP on 1080p-1440p phones, ~0.6-1 GB/s each way at
     * 60 fps). With a buffer at the view's aspect ratio and the game's scale (1600x720 for
     * 1280x720 on a 20:9 panel) the game is copied 1:1 and the display's scaler does the
     * upscale, which costs no GPU time or DRAM traffic. The transform is normalized, so letterbox,
     * stretch, cursor and magnifier are unchanged. Only for plain linear scaling: nearest,
     * FSR/SGSR, post effects, integer scaling and frame generation need a full-size buffer.
     */
    private void updateBufferSize() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) { post(this::updateBufferSize); return; }
        synchronized (this) {
            if (destroyed) return;
            int viewW = getWidth(), viewH = getHeight();
            int screenW = xServer.screenInfo.width, screenH = xServer.screenInfo.height;
            int bufferW = 0, bufferH = 0;
            if (isVulkanBackend() && viewW > 0 && viewH > 0 && screenW > 0 && screenH > 0
                    && filterMode == 0 && postFXMode == 0 && stretchMode != 2
                    && !frameGenRequested && !frameGenEnabled
                    // Both show a part of the screen enlarged: scale it once, straight to the panel.
                    && fitMode != FIT_WINDOW && zoom <= 1f) {
                float scale = Math.min((float) viewW / screenW, (float) viewH / screenH);
                if (scale >= 1.1f) {
                    bufferW = Math.max(1, Math.round(viewW / scale));
                    bufferH = Math.max(1, Math.round(viewH / scale));
                }
            }
            if (bufferW == fixedBufferWidth && bufferH == fixedBufferHeight) return;
            fixedBufferWidth = bufferW; fixedBufferHeight = bufferH;
            if (bufferW > 0) getHolder().setFixedSize(bufferW, bufferH);
            else getHolder().setSizeFromLayout();
            if (diagnosticsEnabled)
                android.util.Log.i("LudashiX11", "X11Buffer view=" + viewW + "x" + viewH + " buffer="
                        + (bufferW > 0 ? bufferW + "x" + bufferH : "view"));
        }
    }
    /** Swapchain size in use: the fixed buffer size, or 0x0 when it follows the view. */
    public synchronized int[] getBufferSize() { return new int[]{fixedBufferWidth, fixedBufferHeight}; }
    @Override public synchronized void setFilterMode(int mode) {
        filterMode = backend == 2 ? 0 : backend == 1 ? (mode == 1 ? 1 : 0) : Math.max(0, Math.min(5, mode)); applyVisualOptions();
    }
    @Override public synchronized void setPostFXMode(int mode) {
        postFXMode = isVulkanBackend() ? Math.max(0, Math.min(20, mode)) : 0; applyVisualOptions();
    }
    @Override public boolean isIntegerScaling() { return stretchMode == 2; }
    private volatile int fitMode;
    private final int[] fitRectBuffer = new int[4];
    @Override public boolean supportsFitWindow() { return true; }
    @Override public synchronized void setFitWindow(int mode) {
        fitMode = mode;
        if (handle != 0) nativeFitWindow(handle, mode);
        updateBufferSize();
    }
    @Override public synchronized int[] getFitRect() {
        if (fitMode == FIT_OFF || handle == 0 || !nativeFitRect(handle, fitRectBuffer)) return null;
        return fitRectBuffer.clone();
    }
    @Override public synchronized void setStretchMode(int mode) {
        stretchMode = isVulkanBackend() ? Math.max(0, Math.min(2, mode)) : 0;
        viewTransformation.update(getWidth(), getHeight(), xServer.screenInfo.width,
                xServer.screenInfo.height, isIntegerScaling());
        applyVisualOptions();
    }
    @Override public synchronized void setSharpness(float value) {
        sharpness = Float.isNaN(value) ? .5f : Math.max(0f, Math.min(1f, value)); applyVisualOptions();
    }
    @Override public synchronized void setFrameGenerationEngine(String engine) {
        if (!frameGenRequested && !frameGenEnabled)
            frameGenEngine = "wfg".equals(engine) ? "wfg" : "lsfg";
    }
    @Override public synchronized String getFrameGenerationEngine() { return frameGenEngine; }

    // Called only during an explicit sidebar engine switch. A requested disable
    // is not complete until the present worker has applied its visual revision.
    public synchronized boolean isFrameGenerationTransitionPending() {
        if (destroyed || paused || handle == 0) return true;
        long[] state = nativeVisualState(handle);
        if (state == null || state.length < 3 || state[0] < visualRevision ||
                (state[1] & 1) == 0) return true;
        frameGenEnabled = (state[1] & 4) != 0;
        return false;
    }
    @Override public synchronized void setFrameGenerationConfig(boolean enabled, String cachePath,
            int multiplier, int targetRate, int flowScalePercent, float refreshRate) {
        frameGenCache = cachePath;
        frameGenRequested = isVulkanBackend() && enabled && ("wfg".equals(frameGenEngine) ||
            (cachePath != null && !cachePath.isEmpty()));
        frameGenRefresh = refreshRate >= 1f ? refreshRate : 60f;
        setFrameGenerationSettings(multiplier, targetRate, flowScalePercent);
        notifyPacing();
    }
    @Override public synchronized boolean setFrameGenerationEnabled(boolean enabled) {
        if (destroyed || handle == 0 || enabled && !isVulkanBackend()) return false;
        if (enabled && !"wfg".equals(frameGenEngine) && (frameGenCache == null || !new File(frameGenCache).isFile())) {
            File cache = LosslessScaling.resolveCacheFile(getContext(), true);
            if (cache == null) return false;
            frameGenCache = cache.getAbsolutePath();
        }
        frameGenRequested = enabled;
        applyVisualOptions();
        notifyPacing();
        return true;
    }
    @Override public synchronized void setFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent) {
        frameGenMultiplier = Math.max(2, Math.min(4, multiplier));
        frameGenTargetRate = Math.max(-1, Math.min(1000, targetRate));
        frameGenFlowScale = Math.max(25, Math.min(100, flowScalePercent));
        applyVisualOptions();
    }
    @Override public synchronized int getFrameGenerationMultiplier() { return frameGenMultiplier; }
    @Override public synchronized int getFrameGenerationTargetRate() { return frameGenTargetRate; }
    @Override public synchronized int getFrameGenerationFlowScale() { return frameGenFlowScale; }
    @Override public synchronized boolean isFrameGenerationEnabled() { return frameGenEnabled; }
    @Override public synchronized boolean isFrameGenerationRequested() { return frameGenRequested; }
    @Override public synchronized long getGeneratedFrameCount() { return generatedFrames; }
    @Override public synchronized void setOnFrameGenerationStateChangedListener(Runnable listener) {
        frameGenListener = listener;
        notifyFrameGenerationStateChanged();
    }
    private void notifyFrameGenerationStateChanged() {
        if (frameGenListener != null) post(frameGenListener);
    }
    private static native long nativeVisualOptions(long handle, int filter, int postFX, int stretch,
            float sharpness, boolean frameGen, String cachePath, int multiplier, int targetRate,
            int flowScale, float refreshRate, int engine);
    private static native long[] nativeVisualState(long handle);
    private static native boolean nativeStartupContent(long handle);
    private static native void nativeHudEnabled(long handle, boolean enabled);
    private static native String[] nativeHudSnapshot(long handle);
    private static native String[] nativeFrameSources(long handle);
    private static native long nativeCreate(int width, int height, boolean validationEnabled,
            String driverPath, String libraryName, String nativeLibDir, int presentMode, boolean swapRB, int backend, int displayXFlags);
    private static native void nativeStart(long handle, String socket, String shm);
    private static native void nativeDestroy(long handle);
    private static native void nativeSurface(long handle, Surface surface);
    private static native void nativeInput(long handle, int kind, int a, int b);
    private static native void nativeFrameTimeline(long handle, long id);
    private static native void nativeOptions(long handle, boolean fullscreen, boolean cursor, int fps, float refresh);
    private static native void nativeMagnifierZoom(long handle, float zoom);
    private static native boolean nativePointer(long handle, int[] out);
    private static native void nativeFitWindow(long handle, int mode);
    private static native boolean nativeFitRect(long handle, int[] out);
    private static native void nativeRefreshRates(long handle, int[] rates);
    private static native void nativeDiagnostics(long handle, boolean enabled, boolean commandCacheEnabled);
    private static native void nativeUnviewableWMClasses(long handle, String[] values);
    private static native String nativeError(long handle);
    private static native boolean nativeHasContent(long handle);
    private static native long nativeFocusHandle(long handle);
    private static native boolean nativeHasWindow(long handle, long hwnd);
    private static native long[] nativeCopyMetrics(long handle);
    private static native void nativeCaptureDiagnostics(boolean enabled);
    private static native String[] nativeTakeDiagnostics();

    /** Pictures shown on the panel so far, then a line per window that draws; see {@link com.winlator.cmod.widget.hud.FrameSource}. */
    public synchronized String[] getFrameSources() {
        return destroyed || handle == 0 ? null : nativeFrameSources(handle);
    }

    /** Window-copy counters for the performance log: alias, cpu copies, cpu bytes, materialized, image reads. */
    public synchronized long[] getCopyMetrics() {
        return destroyed || handle == 0 ? null : nativeCopyMetrics(handle);
    }

    /** Keeps the X server's diagnostics lines (X11Metrics etc.) for {@link #takeDiagnostics()}. */
    public static void setDiagnosticsCapture(boolean enabled) {
        nativeCaptureDiagnostics(enabled);
    }

    public static String[] takeDiagnostics() {
        return nativeTakeDiagnostics();
    }
}
