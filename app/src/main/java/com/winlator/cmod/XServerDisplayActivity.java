package com.winlator.cmod;

import static com.winlator.cmod.core.AppUtils.showToast;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Rational;
import android.util.TypedValue;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.DebugDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.AudioOutputSettings;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GameSaveManager;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineRequestHandler;
import com.winlator.cmod.core.WineStartMenuCreator;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.core.WinlatorLogcatLogger;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.lsfg.LosslessScaling;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.midi.MidiHandler;
import com.winlator.cmod.midi.MidiManager;
import com.winlator.cmod.widget.FrameRating;
import com.winlator.cmod.widget.SeekBar;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.LogView;
import com.winlator.cmod.widget.MagnifierView;
import com.winlator.cmod.widget.TouchpadView;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.widget.XServerView;
import com.winlator.cmod.widget.VulkanXServerView;
import com.winlator.cmod.widget.VulkanRendererControls;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.TaskManagerSidebar;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.XEnvironment;
import com.winlator.cmod.xenvironment.components.ALSAComponent;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;
import com.winlator.cmod.xenvironment.components.PulseAudioComponent;
import com.winlator.cmod.xenvironment.components.SysVSharedMemoryComponent;
import com.winlator.cmod.xenvironment.components.XServerComponent;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;
import com.winlator.cmod.xserver.extensions.RandrExtension;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;

public class XServerDisplayActivity extends AppCompatActivity {

    private static final boolean DISABLE_TOUCHSCREEN_AUTO_HIDE = true;
    private static final HashMap<String, Boolean> WINE_XRANDR_SUPPORT_CACHE = new HashMap<>();
    private final AtomicBoolean exiting = new AtomicBoolean(false);
    private final Object startupLock = new Object();
    private boolean launchCancelled;

    public static String NOTIFICATION_CHANNEL_ID = "Winlator";
    public static int NOTIFICATION_ID = -1;
    private XServerRendererView xServerView;
    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private XEnvironment environment;
    private DrawerLayout drawerLayout;
    private ContainerManager containerManager;
    protected Container container;
    private XServer xServer;
    private InputControlsManager inputControlsManager;
    private ImageFs imageFs;
    private FrameRating classicHud = null;
    private WinlatorHUD modernHud = null;
    private boolean graphicsControlsReady;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    private HashMap<String, String> graphicsDriverConfig;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String emulator = Container.DEFAULT_EMULATOR;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    private String startupSelection;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    private SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    private WinHandler winHandler;
    private TaskManagerSidebar taskManagerSidebar;
    private com.winlator.cmod.ui.ModernSidebarController modernSidebar;
    private WineRequestHandler wineRequestHandler;
    private float globalCursorSpeed = 1.0f;
    private float refreshRate = 60.0f;
    private MagnifierView magnifierView;
    private boolean softStretchEnabled = false;
    private volatile com.winlator.cmod.core.RuntimeBackendProbe.FexMode runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
    private volatile boolean runtimeStatusProbeRunning;
    private volatile boolean runtimeStatusProbeStopped;
    private Thread runtimeStatusProbeThread;
    private DebugDialog debugDialog;
    private WinlatorLogcatLogger winlatorLogcatLogger;
    private String rendererLogPath;
    private KeyValueSet displayxConfig;
    public boolean performanceMode;
    public boolean presentRR;
    public boolean precisePresentation;
    public int textureFilter;
    private int taskAffinityMask = 0;
    private int taskAffinityMaskWoW64 = 0;
    private String wineCpuTopologyValue = "";
    private int frameRatingWindowId = -1;

    private int activeRendererWindowId = -1;
    private String lastRendererName = null;
    private boolean cursorLock;
    private final float[] xform = XForm.getInstance();
    private ContentsManager contentsManager;
    private boolean navigationFocused = false;
    /** Set when this game is one start of a compatibility test run; null for every normal start. */
    private com.winlator.cmod.suite.GameSession testSession;
    private MidiHandler midiHandler;
    private String midiSoundFont = "";
    private String lc_all = "";
    private String vkbasaltConfig = "";
    PreloaderDialog preloaderDialog = null;
    private Runnable configChangedCallback = null;
    private android.os.LocaleList sidebarLocales;
    private boolean isPaused = false;
    private boolean isRelativeMouseMovement = false;
    private boolean isMouseDisabled = false;
    private boolean isCursorHidden = false;
    private boolean simulateTouchScreen = false;

    private SensorManager sensorManager;

    private final com.winlator.cmod.core.PlayClock playClock = new com.winlator.cmod.core.PlayClock();
    /** When the game was launched (the play clock restarts on every resume). */
    private final long sessionStartMillis = System.currentTimeMillis();
    private SharedPreferences playtimePrefs;
    private String shortcutName;
    private Handler handler;
    private Runnable savePlaytimeRunnable;
    private static final long SAVE_INTERVAL_MS = 60000;

    private Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable hideControlsRunnable;

    private boolean isDarkMode;

    private String screenEffectProfile;

    private GuestProgramLauncherComponent guestProgramLauncherComponent;
    private EnvVars overrideEnvVars;

    private void createNotifcationChannel() {
        String name = "VNlator";
        String description = com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.ui_winlator_xserver_messages);
        int importance = NotificationManager.IMPORTANCE_HIGH;
        NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
        channel.setDescription(description);
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(channel);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (sidebarLocales != null && !sidebarLocales.equals(newConfig.getLocales())) {
            sidebarLocales = newConfig.getLocales();
            com.winlator.cmod.ui.UiStrings.invalidate();
            com.winlator.cmod.ui.SidebarLocalization.refresh(findViewById(R.id.IngameSidebarRoot));
            if (modernSidebar != null) modernSidebar.onLocaleChanged();
        }
        if (configChangedCallback != null) {
            configChangedCallback.run();
            configChangedCallback = null;
        }
    }

    private void advertisePanelRefreshRates() {
        RandrExtension randr = xServer.getExtension(RandrExtension.MAJOR_OPCODE);
        if (randr == null) return;

        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();
        if (modes == null || modes.length == 0) return;

        java.util.TreeSet<Short> distinct =
                new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        for (android.view.Display.Mode mode : modes) {
            short hz = (short)Math.round(mode.getRefreshRate());
            if (hz > 0) distinct.add(hz);
        }
        if (distinct.isEmpty()) return;

        short[] rates = new short[distinct.size()];
        int index = 0;
        for (short hz : distinct) rates[index++] = hz;

        // A requested panel mode may not be active yet; advertise the rate it switches to.
        short activeRate = (short)Math.round(panelModeId > 0 ? refreshRate : display.getRefreshRate());
        randr.setRefreshRates(rates, activeRate);
        Log.d("XServerDisplayActivity", "RandR advertising refresh rates "
                + java.util.Arrays.toString(rates) + ", active=" + activeRate);
    }

    private float pickHighestRefreshRate() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();

        float maxRefresh = 0f;

        for (android.view.Display.Mode mode : modes) {
            if (mode.getRefreshRate() > maxRefresh)
                maxRefresh = mode.getRefreshRate();
        }

        Log.d("XServerDisplayActivity", "Picking refresh rate " + maxRefresh);

        return maxRefresh;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);

        setContentView(R.layout.xserver_display_activity);
        sidebarLocales = getResources().getConfiguration().getLocales();

        preloaderDialog = new PreloaderDialog(this);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);

        refreshRate = getWindowManager().getDefaultDisplay().getRefreshRate();
        // The user's rate, or 60 Hz for a VN; the renderer views update this when the FPS limit changes.
        applyPanelRefresh(0, false);

        cursorLock = preferences.getBoolean("cursor_lock", true);

        isDarkMode = preferences.getBoolean("dark_mode", false);

        boolean isOpenWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean isShareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);

        boolean xinputDisabledFromShortcut = false;

        playClock.start(System.currentTimeMillis());

        handler = new Handler(Looper.getMainLooper());
        savePlaytimeRunnable = new Runnable() {
            @Override
            public void run() {
                savePlaytimeData();
                handler.postDelayed(this, SAVE_INTERVAL_MS);
            }
        };
        // onResume owns the single playtime schedule.

        hideControlsRunnable = () -> {
            if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
                return;
            }

            if (preferences.getBoolean("touchscreen_timeout_enabled", false)
                    && inputControlsView != null
                    && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.GONE);
                Log.d("XServerDisplayActivity", "Touchscreen controls hidden after timeout.");
            }
        };

        contentsManager = new ContentsManager(this);
        contentsManager.syncContents();

        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener(
                (view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(View drawerView) {
                // Ctrl must not stay down behind the sidebar.
                if (readingInput != null) readingInput.releaseAll();
                // A captured mouse cannot reach the sidebar's buttons.
                if (touchpadView != null) touchpadView.releasePointerCapture();
                if (modernSidebar != null) modernSidebar.onOpened(isPaused);
                else openSidebarPanel(activeSidebarItemId, activeSidebarPanelId);
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                if (modernSidebar != null) modernSidebar.onClosed();
                hideAllSidebarPanels();
                captureMouse();
            }
        });

        boolean enableLogs = preferences.getBoolean("enable_wine_debug", false)
                || preferences.getBoolean("enable_box64_logs", false)
                || com.winlator.cmod.core.VnMediaDebug.isEnabled(preferences)
                || com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences)
                || com.winlator.cmod.core.VnPerfLog.isEnabled(preferences);
        boolean enableWinlatorLogs = preferences.getBoolean("enable_winlator_logs", false);

        wireSidebarListeners(enableLogs);
        modernSidebar = com.winlator.cmod.ui.ModernSidebarHost.attach(this);

        imageFs = ImageFs.find(this);

        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            for (int i = 0; i < 4; i++) {
                File eventFile = new File(devInputDir, "event" + i);
                if (eventFile.exists())
                    eventFile.delete();
            }
        }

        winHandler = new WinHandler(this);
        wineRequestHandler = new WineRequestHandler(this, new WineRequestHandler.Opener() {
            @Override
            public boolean openFile(String windowsPath) {
                if (testSession != null) { testSession.problem("the game opened a file: " + windowsPath); return true; }
                return container != null && com.winlator.cmod.core.GuestFileViewer.INSTANCE.open(
                        XServerDisplayActivity.this, new File(container.getRootDir(), ".wine"), windowsPath);
            }

            @Override
            public void openWeb(String url) {
                // A browser in front would stop the test.
                if (testSession != null) { testSession.problem("the game opened a web page"); return; }
                com.winlator.cmod.core.GuestFileViewer.INSTANCE.openWeb(XServerDisplayActivity.this, url);
            }
        });
        winHandler.setFakeInputPath(devInputDir.getAbsolutePath());

        String screenSize = Container.DEFAULT_SCREEN_SIZE;
        containerManager = new ContainerManager(this);
        container = containerManager.getContainerById(getIntent().getIntExtra("container_id", 0));

        String shortcutPath = getIntent().getStringExtra("shortcut_path");
        Log.d("XServerDisplayActivity", "Shortcut Path: " + shortcutPath);

        int containerId = getIntent().getIntExtra("container_id", 0);
        Log.d("XServerDisplayActivity", "Container ID from Intent: " + containerId);
        if (containerId == 0) {
            Log.d("XServerDisplayActivity", "Container ID is 0, attempting to parse from .desktop file");

        }

        if (containerId == 0 && shortcutPath != null && !shortcutPath.isEmpty()) {
            File shortcutFile = new File(shortcutPath);
            containerId = parseContainerIdFromDesktopFile(shortcutFile);
            Log.d("XServerDisplayActivity", "Parsed Container ID from .desktop file: " + containerId);
        }

        playtimePrefs = getSharedPreferences("playtime_stats", MODE_PRIVATE);
        testSession = com.winlator.cmod.suite.GameSession.attach(this, getIntent());
        shortcutName = getIntent().getStringExtra("shortcut_name");

        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            if (shortcutName == null || shortcutName.isEmpty()) {
                shortcutName = parseShortcutNameFromDesktopFile(new File(shortcutPath));
                Log.d("XServerDisplayActivity", "Parsed Shortcut Name from .desktop file: " + shortcutName);
            }
        } else {
            Log.d("XServerDisplayActivity", "No shortcut path provided, skipping shortcut parsing.");
        }

        incrementPlayCount();

        Log.d("XServerDisplayActivity", "Final Container ID: " + containerId);

        container = containerManager.getContainerById(containerId);

        if (container == null) {
            Log.e("XServerDisplayActivity", "Failed to retrieve container with ID: " + containerId);
            if (testSession != null) testSession.abort("the container of the shortcut is gone");
            finish();
            return;
        }

        if (!com.winlator.cmod.core.ContainerSessionGate.start(container.id)) {
            android.widget.Toast.makeText(this, "This container is busy applying components.", android.widget.Toast.LENGTH_LONG).show();
            if (testSession != null) testSession.abort("the container is busy applying components");
            finish(); return;
        }
        ownsPrefixLease = true;
        containerManager.activateContainer(container);

        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            shortcut = new Shortcut(container, new File(shortcutPath));
            if (testSession != null) testSession.bind(shortcut);
            final Shortcut launchedShortcut = shortcut;
            final android.content.Context appContext = getApplicationContext();
            if (testSession == null && !isHelperRun()) new Thread(() -> com.winlator.cmod.vndb.VndbStoreKt.markPlaying(com.winlator.cmod.vndb.VndbLinks.INSTANCE, appContext, launchedShortcut), "vndb-playing").start();
        }

        taskAffinityMask = ProcessHelper.getAffinityMask(container.getCPUList(true));
        taskAffinityMaskWoW64 = ProcessHelper.getAffinityMask(container.getCPUListWoW64(true));

        String affinityCpuList = container.getCPUList(true);

        // The container's affinity applies to all its shortcuts unless one has its own.
        if (com.winlator.cmod.container.Container.hasOwnCpuList(shortcut)) {
            affinityCpuList = shortcut.getExtra("cpuList");
            taskAffinityMask = ProcessHelper.getAffinityMask(affinityCpuList);
            taskAffinityMaskWoW64 = taskAffinityMask;
        }

        boolean syncCpuTopology = shortcut != null
                ? shortcut.getExtra("syncCpuTopology", container.isSyncCpuTopology() ? "1" : "").equals("1")
                : container.isSyncCpuTopology();

        wineCpuTopologyValue = "";
        if (syncCpuTopology && affinityCpuList != null && !affinityCpuList.isEmpty()) {
            int coreCount = affinityCpuList.split(",").length;
            wineCpuTopologyValue = coreCount + ":" + affinityCpuList;
        }

        String wmClass = shortcut != null ? shortcut.getExtra("wmClass", "") : "";
        Log.d("XServerDisplayActivity", "Startup wmClass: " + wmClass);

        firstTimeBoot = container.getExtra("imgVersion").isEmpty();

        String wineVersion = container.getWineVersion();
        wineInfo = WineInfo.fromIdentifier(this, contentsManager, wineVersion);

        imageFs.setWinePath(wineInfo.path);
        com.winlator.cmod.core.VnProbeInstaller.install(this, container);
        com.winlator.cmod.core.GuestFiles.INSTANCE.register(new File(container.getRootDir(), ".wine"));

        ProcessHelper.removeAllDebugCallbacks();
        // Games that need a Microsoft runtime Wine lacks (mfc140u.dll, ...) do not start; offer it.
        if (!isHelperRun()) startDDrawWatch();
        if (testSession != null) testSession.start();
        else if (shortcut != null && !isHelperRun()) {
            lastStart = new com.winlator.cmod.core.LastStart.Recorder(shortcut, android.os.SystemClock::elapsedRealtime);
            ProcessHelper.addDebugCallback(lastStart.getLines());
        }
        ProcessHelper.addDebugCallback(new com.winlator.cmod.core.MissingRuntime.Detector(suggestion -> {
            runOnUiThread(() -> showMissingRuntime(suggestion));
            return kotlin.Unit.INSTANCE;
        }));
        // Fonts the game asked for that no installed font provides (gdi32 VN patch prints them once each).
        ProcessHelper.addDebugCallback(crashWatch);
        ProcessHelper.addDebugCallback(gameMessage);
        ProcessHelper.addDebugCallback(new com.winlator.cmod.core.MissingFonts.Detector(names -> {
            runOnUiThread(() -> showMissingFonts(names));
            return kotlin.Unit.INSTANCE;
        }));
        ProcessHelper.addDebugCallback(new com.winlator.cmod.core.ScreenAdvisor.Detector((screen, kind) -> {
            handler.postDelayed(() -> suggestScreen(screen, kind), 3000);
            return kotlin.Unit.INSTANCE;
        }));
        if (enableLogs || enableWinlatorLogs) {
            LogView.setFilename(getExecutable());
            LogView.setGameName(shortcutName != null && !shortcutName.isEmpty() ? shortcutName : null);
        }
        if (enableLogs) {
            ProcessHelper.addDebugCallback(debugDialog = new DebugDialog(this));
        }
        if (enableWinlatorLogs) {
            winlatorLogcatLogger = new WinlatorLogcatLogger(LogView.getWinlatorLogFile(this));
            winlatorLogcatLogger.start();
            ProcessHelper.addDebugCallback(winlatorLogcatLogger);
        }

        graphicsDriver = container.getGraphicsDriver();
        String graphicsDriverConfig = container.getGraphicsDriverConfig();
        audioDriver = Container.normalizeAudioDriver(container.getAudioDriver());
        emulator = container.getEmulator();
        midiSoundFont = shortcut != null ? shortcut.getExtra("midiSoundFont", container.getMIDISoundFont())
                : container.getMIDISoundFont();
        if (MidiManager.NONE.equals(midiSoundFont)) midiSoundFont = "";
        dxwrapper = container.getDXWrapper();
        String dxwrapperConfig = container.getDXWrapperConfig();
        screenSize = container.getScreenSize();
        winHandler.setInputType((byte) container.getInputType());
        lc_all = container.getLC_ALL();

        Intent intent = getIntent();
        Log.d("XServerDisplayActivity", "Intent Extras: " + intent.getExtras());

        if (shortcut != null) {
            shortcut.putExtra("lastRunAt", String.valueOf(System.currentTimeMillis()));
            shortcut.saveData();

            graphicsDriver = shortcut.getExtra("graphicsDriver", container.getGraphicsDriver());
            graphicsDriverConfig = shortcut.getExtra("graphicsDriverConfig", container.getGraphicsDriverConfig());
            audioDriver = shortcut.getAudioDriver();
            emulator = shortcut.getExtra("emulator", container.getEmulator());
            dxwrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper());
            dxwrapperConfig = com.winlator.cmod.core.Direct3D12.forLaunch(container, shortcut,
                    shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig()));
            screenSize = shortcut.getExtra("screenSize", container.getScreenSize());
            lc_all = shortcut.getExtra("lc_all", container.getLC_ALL());
            String inputType = shortcut.getExtra("inputType");
            if (!inputType.isEmpty())
                winHandler.setInputType(Byte.parseByte(inputType));
            String xinputDisabledString = shortcut.getExtra("disableXinput", "false");
            xinputDisabledFromShortcut = parseBoolean(xinputDisabledString);

            winHandler.setXInputDisabled(xinputDisabledFromShortcut);
            String sharpnessEffect = shortcut.getExtra("sharpnessEffect", "None");
            if (!sharpnessEffect.equals("None")) {
                double sharpnessLevel = Double.parseDouble(shortcut.getExtra("sharpnessLevel", "100"));
                double sharpnessDenoise = Double.parseDouble(shortcut.getExtra("sharpnessDenoise", "100"));
                vkbasaltConfig = "effects=" + sharpnessEffect.toLowerCase() + ";" + "casSharpness="
                        + sharpnessLevel / 100 + ";" + "dlsSharpness=" + sharpnessLevel / 100 + ";" + "dlsDenoise="
                        + sharpnessDenoise / 100 + ";" + "enableOnLaunch=True";
            }
            Log.d("XServerDisplayActivity", "XInput Disabled from Shortcut: " + xinputDisabledFromShortcut);

            simulateTouchScreen = shortcut.getExtra("simTouchScreen").equals("1");
            isCursorHidden = shortcut.getExtra("hideCursor").equals("1");
            isRelativeMouseMovement = shortcut.getExtra("enableRelativeMouse").equals("1");
            isMouseDisabled = shortcut.getExtra("disableMouse").equals("1");
        }

        this.graphicsDriverConfig = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(graphicsDriverConfig);
        this.dxwrapperConfig = DXVKConfigDialog.parseConfig(dxwrapperConfig);

        if (!wineInfo.isWin64()) {
            onExtractFileListener = (file, size) -> {
                String path = file.getPath();
                if (path.contains("system32/"))
                    return null;
                return new File(path.replace("syswow64/", "system32/"));
            };
        }

        boolean removeLoadingBarWhenBootingGames = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        preloaderDialog.setLaunchCancel(() -> {
            if (exiting.get()) return;
            launchCancelled = true;
            preloaderDialog.close();
            exit();
        });
        if (!removeLoadingBarWhenBootingGames) preloaderDialog.show(R.string.starting_up);

        inputControlsManager = new InputControlsManager(this);
        boolean useDisplayX = isDisplayXEnabled();
        performanceMode = shortcut != null
                ? shortcut.getDisplayXPerformanceMode() : container.getDisplayXPerformanceMode();
        presentRR = shortcut != null
                ? shortcut.getDisplayXPresentAtRefreshRate() : container.getDisplayXPresentAtRefreshRate();
        precisePresentation = false; // Choreographer frame timelines are selected automatically.
        textureFilter = shortcut != null
                ? shortcut.getRendererFilterMode() : container.getRendererFilterMode();
        if (textureFilter != 1) textureFilter = 0;
        displayxConfig = new KeyValueSet();
        displayxConfig.put("backend", (shortcut != null
                ? shortcut.getTrueDisplayX() : container.getTrueDisplayX()) ? "displayx" : "x11");
        displayxConfig.put("dynamicRange", shortcut != null ? shortcut.getDisplayXDynamicRange() : container.getDisplayXDynamicRange());
        displayxConfig.put("performanceMode", performanceMode ? "1" : "0");
        displayxConfig.put("surfaceFormat", getSelectedSurfaceFormat());
        displayxConfig.put("presentRR", presentRR ? "1" : "0");
        displayxConfig.put("presentMode", shortcut != null
                ? shortcut.getDisplayXPresentMode() : container.getDisplayXPresentMode());
        displayxConfig.put("precisePresentation", precisePresentation ? "1" : "0");
        xServer = isNativeX11Enabled()
                ? new com.winlator.cmod.widget.NativeX11InputProxy(new ScreenInfo(screenSize), displayxConfig)
                : new XServer(new ScreenInfo(screenSize), useDisplayX ? "displayx" : "egl", displayxConfig);
        if (isNativeX11Enabled() && useDisplayX) xServer.setDisplayDriver("displayx");
        xServer.setWinHandler(winHandler);
        xServer.setRelativeMouseMovement(isRelativeMouseMovement);
        advertisePanelRefreshRates();

        boolean[] winStarted = { false };

        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            @Override
            public void onUpdateWindowContent(Window window) {
                if (!winStarted[0] && window.isApplicationWindow()) {
                    applyCursorVisibility();
                    preloaderDialog.closeOnUiThread();
                    winStarted[0] = true;
                }

                if (frameRatingWindowId == window.id) {
                    if (classicHud != null) classicHud.update();
                    if (modernHud != null) modernHud.onFrame();
                } else if (frameRatingWindowId == -1 && lastRendererName != null
                        && window.isApplicationWindow()
                        && ((modernHud != null && modernHud.isUserEnabled())
                         || (classicHud != null && classicHud.getVisibility() == View.VISIBLE))) {

                    frameRatingWindowId = window.id;
                    activeRendererWindowId = window.id;
                    if (xServerView != null) xServerView.setFpsWindowId(window.id);
                    if (classicHud != null) classicHud.update();
                    if (modernHud != null) modernHud.onFrame();
                }
            }

            @Override
            public void onMapWindow(Window window) {
                assignTaskAffinity(window);
            }

            @Override
            public void onModifyWindowProperty(Window window, Property property) {
                changeFrameRatingVisibility(window, property);
            }

            @Override
            public void onDestroyWindow(Window window) {
                changeFrameRatingVisibility(window, null);
            }
        });

        if (!midiSoundFont.equals("")) {
            try {
                final InputStream in;
                if (midiSoundFont.equals(MidiManager.DEFAULT_SF2_FILE)) {
                    in = getAssets().open(MidiManager.SF2_ASSETS_DIR + "/" + midiSoundFont);
                } else {
                    in = null;
                }
                MidiManager.OnMidiLoadedCallback callback = new MidiManager.OnMidiLoadedCallback() {
                    @Override
                    public void onSuccess(SF2Soundbank soundbank) {
                        midiHandler = new MidiHandler();
                        midiHandler.setSoundBank(soundbank);
                        midiHandler.start();
                    }

                    @Override
                    public void onFailed(Exception e) {
                        if (in != null) {
                            try {
                                in.close();
                            } catch (Exception e2) {
                            }
                        }
                    }
                };
                if (midiSoundFont.equals(MidiManager.DEFAULT_SF2_FILE)) {
                    MidiManager.load(in, callback);
                } else {
                    MidiManager.load(new File(MidiManager.getSoundFontDir(this), midiSoundFont), callback);
                }
            } catch (Exception e) {
            }
        }

        String controlsProfile = shortcut != null ? shortcut.getExtra("controlsProfile", "") : "";

        createNotifcationChannel();

        Intent notificationIntent = new Intent(this, XServerDisplayActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_ab_gear_0011)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.vn_notification_game,
                        shortcutName != null && !shortcutName.isEmpty() ? shortcutName : container.getName()))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(false)
                .setOngoing(true)
                .addAction(R.drawable.icon_exit, getString(R.string.ui_exit), com.winlator.cmod.services.NotificationService.exitPendingIntent(this));

        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, builder.build());

        Runnable runnable = () -> {
            if (exiting.get()) return;
            setupUI();
            setupSidebarInputControls();
            if (controlsProfile.isEmpty()) {

                simulateConfirmInputControlsDialog();
            }
            Executors.newSingleThreadExecutor().execute(() -> {
                synchronized (startupLock) {
                    if (exiting.get()) return;
                    // Copies tens of MB after an update: not on the UI thread. Before anything reads the runtime's DLLs.
                    EnvVars overlayEnv = new EnvVars(container.getEnvVars());
                    if (shortcut != null) overlayEnv.putAll(shortcut.getExtra("envVars"));
                    com.winlator.cmod.core.WinePatchOverlay.apply(this, wineInfo, "1".equals(overlayEnv.get("VN_UNIX_LIBS")));
                    String patchStatus = com.winlator.cmod.core.WinePatchOverlay.status();
                    if (patchStatus != null) ProcessHelper.emitDebugLine(patchStatus);
                    setupWineSystemFiles();
                    try {
                        extractGraphicsDriverFiles();
                    } catch (IllegalStateException error) {
                        Log.e("OpenGLDriver", "Driver startup failed", error);
                        runOnUiThread(() -> {
                            android.widget.Toast.makeText(this, error.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                            if (testSession != null) testSession.startFailed("graphics driver: " + error.getMessage());
                            exit();
                        });
                        return;
                    }
                    changeWineAudioDriver();
                    applyGameRefreshRateUnlock();
                    com.winlator.cmod.core.WineFontManager.apply(this, imageFs.getRootDir().getPath() + ImageFs.WINEPREFIX,
                            shortcut != null ? com.winlator.cmod.ui.library.GameStatsLoader.gameFolder(shortcut) : null);
                    try {
                        setupXEnvironment();
                    } catch (PackageManager.NameNotFoundException e) {
                        throw new RuntimeException(e);
                    } catch (IllegalStateException e) {
                        Log.e("LudashiX11", "Display startup failed", e);
                        runOnUiThread(() -> {
                            android.widget.Toast.makeText(this, e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                            if (testSession != null) testSession.startFailed("display: " + e.getMessage());
                            exit();
                        });
                    }
                }
            });
        };

        if (xServer.screenInfo.height > xServer.screenInfo.width) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            configChangedCallback = runnable;
        } else
            runnable.run();
    }

    private int parseContainerIdFromDesktopFile(File desktopFile) {
        int containerId = 0;
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("container_id:")) {
                        containerId = Integer.parseInt(line.substring("container_id:".length()).trim());
                        break;
                    }
                }
            } catch (IOException | NumberFormatException e) {
                Log.e("XServerDisplayActivity", "Error parsing container_id from .desktop file", e);
            }
        }
        return containerId;
    }

    private boolean parseBoolean(String value) {

        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) {
            return true;
        }

        return false;
    }

    private void handleCapturedPointer(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_BUTTON_PRESS: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_BUTTON_RELEASE: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_HOVER_MOVE: {
                float[] p = XForm.transformPoint(xform, event.getX(), event.getY());
                int dx = (int) p[0];
                int dy = (int) p[1];
                if (xServer.isRelativeMouseMovement())
                    winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                else
                    xServer.injectPointerMoveDelta(dx, dy);
                break;
            }
            case MotionEvent.ACTION_SCROLL: {
                float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (scrollY <= -1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                } else if (scrollY >= 1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                }
                break;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }

    /** The guest is stopped because the app is not visible (not because the user paused it). */
    private boolean guestSuspended = false;

    private void suspendGuest() {
        if (guestSuspended) return;
        guestSuspended = true;
        if (midiHandler != null) midiHandler.pause();
        if (environment != null) environment.onPause();
        ProcessHelper.pauseAllWineProcesses();
    }

    /** A game the user paused in the sidebar stays paused until they press Resume. */
    static boolean resumesWithActivity(boolean pausedByUser) {
        return !pausedByUser;
    }

    private void resumeGuest() {
        if (!guestSuspended) return;
        guestSuspended = false;
        if (!resumesWithActivity(isPaused)) return;
        ProcessHelper.resumeAllWineProcesses();
        if (environment != null) environment.onResume();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Picture-in-picture comes back from a screen lock without onResume.
        if (isInPictureInPictureMode()) {
            resumeGuest();
            playClock.start(System.currentTimeMillis());
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        resumeGuest();
        if (!isInPictureInPictureMode() && xServerView != null) xServerView.onResume();
        playClock.start(System.currentTimeMillis());
        handler.removeCallbacks(savePlaytimeRunnable);
        handler.postDelayed(savePlaytimeRunnable, SAVE_INTERVAL_MS);
    }

    @Override
    public void onPause() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        super.onPause();

        if (!isInPictureInPictureMode()) {
            if (environment != null && xServerView != null) xServerView.onPause();
            suspendGuest();
        }

        // In picture-in-picture the game goes on and so does its play time.
        savePlaytimeData(isInPictureInPictureMode());
        handler.removeCallbacks(savePlaytimeRunnable);
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        int w = xServer.screenInfo.width;
        int h = xServer.screenInfo.height;
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(w, h));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && xServerView != null) {
            int[] loc = new int[2];
            xServerView.getLocationOnScreen(loc);
            Rect hint = new Rect(loc[0], loc[1],
                    loc[0] + xServerView.getWidth(), loc[1] + xServerView.getHeight());
            builder.setSourceRectHint(hint);
        }
        enterPictureInPictureMode(builder.build());
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
            Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (xServerView == null) return;
        xServerView.setPipMode(isInPictureInPictureMode);
        if (quickBar != null) quickBar.setVisible(!isInPictureInPictureMode);
        if (!isInPictureInPictureMode) {
            xServerView.post(() -> {
                if (xServerView == null) return;
                int w = xServerView.getWidth();
                int h = xServerView.getHeight();
                if (w > 0 && h > 0) xServerView.onSurfaceChanged(w, h);
            });
        }
    }

    private void savePlaytimeData() {
        savePlaytimeData(true);
    }

    private void savePlaytimeData(boolean keepCounting) {
        if (testSession != null) return;
        long playtime = playClock.take(System.currentTimeMillis(), keepCounting);
        if (playtime == 0) return;

        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playtimeKey = shortcutName + "_playtime";

        long totalPlaytime = playtimePrefs.getLong(playtimeKey, 0) + playtime;
        editor.putLong(playtimeKey, totalPlaytime);
        editor.apply();
        com.winlator.cmod.reading.ReadingStats.addTime(getApplicationContext(), shortcutName, playtime);
    }

    private void incrementPlayCount() {
        if (testSession != null) return;
        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playCountKey = shortcutName + "_play_count";
        int playCount = playtimePrefs.getInt(playCountKey, 0) + 1;
        editor.putInt(playCountKey, playCount);
        editor.apply();
    }

    private void showMissingFonts(java.util.List<String> names) {
        if (exiting.get() || names.isEmpty()) return;
        if (testSession != null) testSession.problem("missing fonts: " + String.join(", ", names));
        android.widget.Toast.makeText(this, getString(R.string.vn_missing_fonts, String.join(", ", names)),
                android.widget.Toast.LENGTH_LONG).show();
    }

    private volatile com.winlator.cmod.core.DDrawWatch ddrawWatch;
    private volatile com.winlator.cmod.core.SpinWatch spinWatch;
    /** Last touch, click or key press, for DDrawWatch. */
    private volatile long lastInputAt = -1;
    /** The game's exe mentions DirectDraw (it may still draw with something else). */
    private volatile boolean ddrawNamed;
    private boolean ddrawFailed;

    /** Watches a DirectDraw game for an empty picture, a hang or an error; works without any log switched on. */
    private void startDDrawWatch() {
        if (shortcut == null) return;
        final java.io.File exe = com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut);
        com.winlator.cmod.core.GuestScheduler.setGameExe(exe == null ? null : exe.getName());
        new Thread(() -> ddrawNamed = com.winlator.cmod.core.DDrawAdvisor.usesDirectDraw(exe), "DDrawScan").start();
        com.winlator.cmod.core.DDrawWatch.Host host = new com.winlator.cmod.core.DDrawWatch.Host() {
            @Override public boolean isWatchable() {
                return gameWindowSeen && !isPaused && !guestSuspended && !exiting.get() && !isInPictureInPictureMode()
                        && !com.winlator.cmod.ui.ThemedAlertHost.isShowing()
                        && (drawerLayout == null || !drawerLayout.isDrawerVisible(GravityCompat.START));
            }
            @Override public com.winlator.cmod.widget.XServerRendererView rendererView() { return xServerView; }
            @Override public boolean isLetterboxed() { return isGameLetterboxed(); }
            @Override public long lastInputTime() { return testSession != null ? testSession.getLastInputAt() : lastInputAt; }
            @Override public void onFailure(com.winlator.cmod.core.DDrawWatch.Reason reason) {
                runOnUiThread(() -> {
                    ddrawFailed = true;
                    if (lastStart != null) {
                        if (reason == com.winlator.cmod.core.DDrawWatch.Reason.HANG) lastStart.hung();
                        else if (reason == com.winlator.cmod.core.DDrawWatch.Reason.BLACK
                                || reason == com.winlator.cmod.core.DDrawWatch.Reason.WHITE) lastStart.emptyPicture();
                    }
                    if (testSession != null) testSession.ddrawFailure(getString(ddrawReason(reason), gameName()));
                    else suggestDDrawWrapper(getString(ddrawReason(reason), gameName()));
                });
            }
        };
        ddrawWatch = new com.winlator.cmod.core.DDrawWatch(host, !com.winlator.cmod.core.DDrawAdvisor.NONE.equals(com.winlator.cmod.core.DDrawAdvisor.currentWrapper(shortcut)));
        ProcessHelper.addDebugCallback(ddrawWatch::onLine);
        ddrawWatch.start();
        if (testSession == null) {
            spinWatch = new com.winlator.cmod.core.SpinWatch(host, () -> runOnUiThread(() -> {
                if (lastStart != null) lastStart.hung();
                gameHangs();
            }));
            spinWatch.start();
        }
    }

    private static int ddrawReason(com.winlator.cmod.core.DDrawWatch.Reason reason) {
        switch (reason) {
            case BLACK: return R.string.vn_ddraw_black;
            case WHITE: return R.string.vn_ddraw_white;
            case ERRORS: return R.string.vn_ddraw_errors;
            case MESSAGE: return R.string.vn_ddraw_message;
            default: return R.string.vn_ddraw_hang;
        }
    }

    private String gameName() {
        return shortcutName != null && !shortcutName.isEmpty() ? shortcutName : getString(R.string.vn_the_game);
    }

    /** Lets the user pick a DirectDraw wrapper, once per wrapper the game was run with. False when there is nothing to ask. */
    private boolean suggestDDrawWrapper(String reason) {
        if (isFinishing() || isDestroyed() || exiting.get() || !com.winlator.cmod.core.DDrawAdvisor.shouldAsk(shortcut)) return false;
        if (com.winlator.cmod.ui.ThemedAlertHost.isShowing()) {
            handler.postDelayed(() -> suggestDDrawWrapper(reason), 3000);
            return true;
        }
        com.winlator.cmod.core.DDrawAdvisor.offer(this, shortcut, reason, getString(R.string.vn_ddraw_use_close), () -> {
            android.widget.Toast.makeText(this, R.string.vn_start_again, android.widget.Toast.LENGTH_LONG).show();
            exit();
        });
        return true;
    }

    private String currentScreen() {
        return xServer.screenInfo.width + "x" + xServer.screenInfo.height;
    }

    /** One-time offer for a game whose window or full-screen mode does not fit: "Fit game window" (at once) or a larger screen. */
    private void suggestScreen(String screen, com.winlator.cmod.core.ScreenAdvisor.Kind kind) {
        if (shortcut == null || isFinishing() || isDestroyed() || exiting.get()) return;
        if (screen.equals(currentScreen()) || !com.winlator.cmod.core.ScreenAdvisor.shouldAsk(shortcut, screen)) return;
        if (testSession != null) { testSession.screenTooSmall(screen, kind.name()); return; }
        boolean framed = kind == com.winlator.cmod.core.ScreenAdvisor.Kind.FRAMED;
        boolean fits = fitWindowMode() == com.winlator.cmod.widget.XServerRendererView.FIT_WINDOW;
        if (framed && fits && isSidebarFitWindowSupported()) return; // already shown without its frame
        com.winlator.cmod.core.ScreenAdvisor.markAsked(shortcut, screen);
        com.winlator.cmod.ui.ThemedAlertHost.Choice larger = new com.winlator.cmod.ui.ThemedAlertHost.Choice(
                getString(R.string.vn_screen_larger, screen), getString(R.string.vn_screen_larger_about));
        com.winlator.cmod.ui.ThemedAlertHost.Choice fit = new com.winlator.cmod.ui.ThemedAlertHost.Choice(
                getString(R.string.vn_screen_fit), getString(framed ? R.string.vn_screen_fit_about : R.string.vn_screen_fit_about_cut));
        java.util.List<com.winlator.cmod.ui.ThemedAlertHost.Choice> choices = new java.util.ArrayList<>();
        choices.add(larger);
        // Scaling is enough when only the title bar is in the way; otherwise the larger screen is the better answer.
        if (!fits && isSidebarFitWindowSupported()) choices.add(framed ? 0 : 1, fit);
        com.winlator.cmod.ui.ThemedAlertHost.pick(this, getString(R.string.vn_screen_title),
                getString(kind == com.winlator.cmod.core.ScreenAdvisor.Kind.MODE ? R.string.vn_screen_message : R.string.vn_screen_message_window,
                        shortcutName, currentScreen()),
                choices, 0, getString(R.string.vn_screen_apply), getString(R.string.vn_screen_keep), index -> {
                    if (choices.get(index) == fit) {
                        shortcut.putExtra(com.winlator.cmod.core.ScreenAdvisor.FIT_WINDOW, "1");
                        setSidebarFitWindow(true);
                        return;
                    }
                    com.winlator.cmod.core.ScreenAdvisor.apply(shortcut, screen, kind);
                    android.widget.Toast.makeText(this, R.string.vn_start_again, android.widget.Toast.LENGTH_LONG).show();
                    exit();
                });
    }

    private void showMissingRuntime(com.winlator.cmod.core.MissingRuntime.Suggestion s) {
        if (isFinishing() || isDestroyed() || container == null || exiting.get()) return;
        if (testSession != null) testSession.problem("missing runtime: " + s.getLabel() + " (" + s.getDll() + ") needed by " + s.getNeededBy());
        if (com.winlator.cmod.core.MissingRuntime.alreadyInstalled(this, container, s.getComponent())) {
            // Installing it again would not help; say so instead of leaving a game that just does not start.
            android.widget.Toast.makeText(this, getString(R.string.vn_runtime_still_missing, s.getNeededBy(), s.getDll(), s.getLabel()),
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        com.winlator.cmod.core.MissingRuntime.record(this, container, s);
        if (lastStart != null) lastStart.missing(s);
        missingRuntimeLabel = s.getLabel() + " (" + s.getDll() + ")";
        // Looking through the game folder can take a moment on Android's storage.
        new Thread(() -> {
            java.io.File exe = shortcut == null ? null
                    : com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut);
            java.io.File dir = exe == null ? null : exe.getParentFile();
            String installer = dir == null ? null
                    : com.winlator.cmod.core.RuntimeInstallers.INSTANCE.find(dir, s.getDll());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean manual = com.winlator.cmod.core.MissingRuntime.isManual(s.getComponent());
                String message = getString(manual ? R.string.missing_runtime_manual : R.string.missing_runtime_message,
                        s.getNeededBy(), s.getDll(), s.getLabel());
                if (installer != null) message += "\n\n" + getString(R.string.missing_runtime_installer, installer);
                com.winlator.cmod.ui.ThemedAlertHost.info(this, getString(R.string.missing_runtime_title), message);
            });
        }, "RuntimeInstaller").start();
    }

    private long guestStartedAt;
    private String missingRuntimeLabel;

    /** The game (or everything in the container) ended by itself. */
    private void onGuestExited(int status) {
        if (testSession != null) { testSession.guestExited(status); return; }
        if (!exiting.get()) {
            endLastStart(true);
            recordSessionEnd();
        }
        exit();
    }

    private final com.winlator.cmod.core.CrashWatch crashWatch =
            new com.winlator.cmod.core.CrashWatch(android.os.SystemClock::elapsedRealtime);
    private final com.winlator.cmod.core.GameMessage gameMessage =
            new com.winlator.cmod.core.GameMessage(android.os.SystemClock::elapsedRealtime);
    private boolean sessionEndRecorded;
    /** The "Last start" list of the game page; null in test runs and for tools. */
    private com.winlator.cmod.core.LastStart.Recorder lastStart;

    private void endLastStart(boolean byItself) {
        if (lastStart == null) return;
        com.winlator.cmod.core.VnLogSession log = com.winlator.cmod.core.VnLogSession.getCurrent();
        lastStart.end(byItself, gameWindowSeen, crashWatch.atEnd(), gameMessage,
                ddrawFailed || ddrawWatch != null && ddrawWatch.getLoaded(),
                // Without a debug switch the last log session is an older one, or none.
                log != null && (com.winlator.cmod.core.VnMediaDebug.isEnabled(preferences)
                        || com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences))
                        ? log.findings() : java.util.Collections.emptyList());
    }

    private void recordSessionEnd() {
        if (sessionEndRecorded || shortcut == null || isHelperRun()) return;
        sessionEndRecorded = true;
        long duration = android.os.SystemClock.elapsedRealtime() - guestStartedAt;
        com.winlator.cmod.core.LastSession.recordGuestExit(this, shortcutName, shortcut, duration, missingRuntimeLabel,
                ddrawFailed || ddrawWatch != null && ddrawWatch.getLoaded() ? com.winlator.cmod.core.LastSession.DDRAW_USED
                        : ddrawNamed ? com.winlator.cmod.core.LastSession.DDRAW_NAMED : "",
                crashWatch.atEnd(), lc_all, gameMessage.garbled() != null ? gameMessage.garbled() : gameMessage.atEnd(duration));
    }

    /** A window of a program other than Wine's own helpers has appeared. */
    private volatile boolean gameWindowSeen;

    private void noteWindow(String className, int pid) {
        if (gameWindowSeen || className == null || className.isEmpty()) return;
        if (com.winlator.cmod.core.GuestScheduler.isHelperWindow(className, pid)) return;
        gameWindowSeen = true;
        handler.post(() -> { if (lastStart != null) lastStart.windowSeen(); });
    }

    private static final long NO_WINDOW_MS = 45_000;

    /** A patcher or tool run with a game's settings (OtherProgram): the game's start help does not apply. */
    private boolean isHelperRun() {
        return shortcut != null && "1".equals(shortcut.getExtra(com.winlator.cmod.core.OtherProgram.EXTRA));
    }

    /** A game that hangs before its first window: offer the next thing to try instead of an endless black screen. */
    private void checkGameWindow() {
        // A test run has its own limits and next steps.
        if (testSession != null || gameWindowSeen || isHelperRun() || shortcut == null || exiting.get() || isFinishing() || isDestroyed()) return;
        if (isPaused || guestSuspended) {
            handler.postDelayed(this::checkGameWindow, NO_WINDOW_MS);
            return;
        }
        if (ddrawWatch != null && ddrawWatch.getLoaded() && suggestDDrawWrapper(getString(R.string.vn_ddraw_no_window, gameName()))) {
            handler.postDelayed(this::checkGameWindow, NO_WINDOW_MS);
            return;
        }
        if (lastStart != null) lastStart.noWindow();
        offerNextSetup("no game window after " + NO_WINDOW_MS / 1000 + " s", R.string.vn_start_no_window_title, R.string.vn_start_no_window);
    }

    /** An endless loop in an open window ([SpinWatch]). */
    private void gameHangs() {
        if (shortcut == null || isHelperRun() || exiting.get() || isFinishing() || isDestroyed()) return;
        if (com.winlator.cmod.ui.ThemedAlertHost.isShowing()) {
            handler.postDelayed(this::gameHangs, 3000);
            return;
        }
        offerNextSetup("the game hangs", R.string.vn_start_hang_title, R.string.vn_start_hang);
    }

    /** The present settings failed: leaving is no sign that they work. */
    private boolean nextSetupChosen;

    private void offerNextSetup(String event, int title, int message) {
        final com.winlator.cmod.core.StartHelp.Setup next = com.winlator.cmod.core.StartHelp.suggest(shortcut, startedExe);
        com.winlator.cmod.core.ProcessHelper.emitDebugLine("[start] " + event + ", next suggestion: " + next);
        if (next == null) return;
        com.winlator.cmod.ui.ThemedAlertHost.confirm(this, getString(title),
                getString(message, gameName(), com.winlator.cmod.core.StartHelp.describe(this, next, startedExe))
                        + com.winlator.cmod.core.StartHelp.otherReasons(this,
                                com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut), startedProtection),
                getString(R.string.vn_start_try_close), () -> {
                    com.winlator.cmod.core.StartHelp.apply(shortcut, next, startedExe);
                    nextSetupChosen = true;
                    exit();
                }, false, getString(R.string.vn_start_keep_waiting));
    }

    private com.winlator.cmod.core.ExeFile startedExe;
    private volatile com.winlator.cmod.core.Protection startedProtection;

    /** Things about the game's files that decide how it has to be started. */
    private void prepareGameFiles(EnvVars envVars) {
        java.io.File exe = com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut);
        if (exe == null) return;
        startedExe = com.winlator.cmod.core.ExeFile.read(exe);
        new Thread(() -> {
            startedProtection = com.winlator.cmod.core.Protection.of(exe);
            if (startedProtection != null) ProcessHelper.emitDebugLine("[protect] " + startedProtection.getLabel());
        }, "vn-protection").start();
        java.util.List<String> patches = com.winlator.cmod.core.PatchDlls.find(exe.getParentFile());
        if (!patches.isEmpty()) {
            envVars.put("WINEDLLOVERRIDES", com.winlator.cmod.core.PatchDlls.merge(envVars.get("WINEDLLOVERRIDES"), patches));
            ProcessHelper.emitDebugLine("[patchdll] using the game folder's own " + patches);
        }
        java.io.File gameDir = com.winlator.cmod.core.VnEngine.INSTANCE.gameDirOf(exe);
        com.winlator.cmod.core.VnEngine.Detection engine = gameDir == null ? null : com.winlator.cmod.core.VnEngine.INSTANCE.forFolder(gameDir);
        if (engine != null) ProcessHelper.emitDebugLine("[start] engine: " + engine.getName());
        // Unity's VideoPlayer shows nothing on DXVK with an Adreno GPU (no shared texture handle). Reporting an
        // AMD vendor makes Unity test sharing itself and fall back to software decoding. DXVK 2.x and later.
        // Old Unity has no VideoPlayer (it came in 5.6).
        if (engine != null && "unity".equals(engine.getId()) && !engine.getOld() && !"0".equals(shortcut.getExtra("unityVideoFix", "1"))) {
            String conf = envVars.get("DXVK_CONFIG");
            if (!conf.contains("dxgi.customVendorId")) {
                envVars.put("DXVK_CONFIG", (conf.isEmpty() ? "" : conf + "; ") + "dxgi.customVendorId = 1002");
                ProcessHelper.emitDebugLine("[start] unity video fix: dxgi.customVendorId = 1002");
            }
        }
        boolean n2System = engine != null && com.winlator.cmod.core.N2System.ID.equals(engine.getId())
                || com.winlator.cmod.core.N2System.isProgram(exe);
        // Must stay before the WINEESYNC default; wineserver and every Wine process inherit this one environment.
        if (com.winlator.cmod.core.N2System.turnEsyncOff(envVars, n2System, shortcut.getExtra("n2EsyncFix", "1")))
            ProcessHelper.emitDebugLine("[start] N2System: esync off");
        // The game speed follows the frame rate: too fast on a 90/120 Hz display.
        if (engine != null && "mages".equals(engine.getId()) && !envVars.has("DXVK_FRAME_RATE")) {
            envVars.put("DXVK_FRAME_RATE", "60");
            ProcessHelper.emitDebugLine("[start] MAGES. engine: 60 fps");
        }
        String engineScreen = com.winlator.cmod.core.ScreenAdvisor.forEngine(engine == null ? null : engine.getId(), currentScreen());
        if (engineScreen != null) handler.postDelayed(() -> suggestScreen(engineScreen, com.winlator.cmod.core.ScreenAdvisor.Kind.MODE), 3000);
        if (startedExe == null) return;
        ProcessHelper.emitDebugLine("[start] " + exe.getName() + " " + startedExe.getKind() + (startedExe.getPacked() ? " packed" : ""));
        if (startedExe.getKind() == com.winlator.cmod.core.ExeFile.Kind.WIN16 || startedExe.getKind() == com.winlator.cmod.core.ExeFile.Kind.DOS)
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                com.winlator.cmod.ui.ThemedAlertHost.info(this, getString(R.string.vn_start_16bit_title), getString(R.string.vn_start_16bit));
            });
    }

    // For the compatibility test suite.
    public boolean isSuiteGameWindowSeen() { return gameWindowSeen; }

    /** The game is on screen and running: pictures of it say something. */
    public boolean isSuiteWatchable() {
        return !isPaused && !guestSuspended && !exiting.get() && !isInPictureInPictureMode()
                && (drawerLayout == null || !drawerLayout.isDrawerVisible(GravityCompat.START));
    }

    public void suiteEnd() { exit(); }

    private void exit() {
        if (!exiting.compareAndSet(false, true)) return;
        if (testSession == null) endLastStart(false);
        if (testSession != null) testSession.onExit();
        // Wine's crash message keeps the session open; the user leaves by hand then.
        else if (crashWatch.atEnd() != null || gameMessage.garbled() != null) recordSessionEnd();
        if (!nextSetupChosen && gameWindowSeen && android.os.SystemClock.elapsedRealtime() - guestStartedAt > 120_000)
            com.winlator.cmod.core.StartHelp.worked(shortcut);
        saveSidebarGraphicsState();
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        boolean removeLoadingBar = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        if (!removeLoadingBar) preloaderDialog.showOnUiThread(R.string.shutdown);

        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);

        if (launchCancelled) {
            new Thread(() -> {
                synchronized (startupLock) { }
                runOnUiThread(this::finishExit);
            }, "CancelGameLaunch").start();
        } else finishExit();
    }

    /** Android destroyed the activity without our exit: Wine must not keep running without a screen. */
    private void stopOrphanedSession() {
        Log.w("XServerDisplayActivity", "Destroyed with a running session, stopping Wine");
        if (midiHandler != null) midiHandler.stop();
        com.winlator.cmod.core.VnLogSession.finish("activity destroyed");
        environment.stopEnvironmentComponents();
        if (winHandler != null) winHandler.stop();
        if (wineRequestHandler != null) wineRequestHandler.stop();
        final int containerId = container.id;
        final boolean lease = ownsPrefixLease;
        ownsPrefixLease = false;
        new Thread(() -> {
            stopWineProcesses();
            if (lease) com.winlator.cmod.core.ContainerSessionGate.stop(containerId);
        }, "OrphanedSession").start();
    }

    private static void stopWineProcesses() {
        ProcessHelper.terminateAllWineProcesses();

        long start = System.currentTimeMillis();
        while (!ProcessHelper.listRunningWineProcesses().isEmpty()) {
            if (System.currentTimeMillis() - start >= 1500) {
                for (String pid : ProcessHelper.listRunningWineProcesses()) {
                    ProcessHelper.killProcess(Integer.parseInt(pid));
                }
                break;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ignored) {
                break;
            }
        }
    }

    private void finishExit() {
        com.winlator.cmod.core.VnLogSession.finish("closed by the user");
        if (xServerView != null) xServerView.forceCleanup();
        if (midiHandler != null)
            midiHandler.stop();

        if (environment != null)
            environment.stopEnvironmentComponents();
        if (winHandler != null)
            winHandler.stop();
        if (wineRequestHandler != null)
            wineRequestHandler.stop();
        if (ownsPrefixLease) {
            com.winlator.cmod.core.ContainerSessionGate.stop(container.id);
            ownsPrefixLease = false;
        }

        Executors.newSingleThreadExecutor().execute(() -> {

            stopWineProcesses();
            if (shortcut != null) GameSaveManager.rememberSessionSaves(shortcut, sessionStartMillis);
            // A test run puts the saves back; its own must not push the user's out of the backups.
            if (testSession == null && shortcut != null && GameSaveManager.shouldAutoBackup(this, shortcut)) {
                GameSaveManager.BackupResult saveResult = GameSaveManager.backup(shortcut, true);
                if (saveResult.ok) {
                    Log.i("GameSaveManager", "Auto backup completed: " + saveResult.fileCount + " files");
                } else {
                    Log.w("GameSaveManager", "Auto backup skipped/failed: " + saveResult.error);
                }
            }

            preloaderDialog.closeOnUiThread();
            runOnUiThread(this::finishGameActivity);
        });
    }

    private void finishGameActivity() {
        Uri referrer = getReferrer();
        boolean externalLaunch = referrer != null
                && "android-app".equals(referrer.getScheme())
                && referrer.getHost() != null
                && !getPackageName().equals(referrer.getHost());
        if (testSession != null) {
            AppUtils.restartApplication(getApplicationContext());
        } else if (isTaskRoot()) {
            finishAndRemoveTask();
        } else if (externalLaunch) {
            // A singleTask launch can reuse a Ludashi task with MainActivity below it.
            moveTaskToBack(true);
            finish();
        } else {
            AppUtils.restartApplication(getApplicationContext());
        }
    }

    @Override
    protected void onDestroy() {
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        runtimeStatusProbeStopped = true;
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
        com.winlator.cmod.core.VnPerfLog.stop();
        com.winlator.cmod.core.GuestScheduler.stop();
        if (ddrawWatch != null) ddrawWatch.stop();
        if (spinWatch != null) spinWatch.stop();
        if (testSession != null) testSession.dispose();
        if (winlatorLogcatLogger != null) {
            ProcessHelper.removeDebugCallback(winlatorLogcatLogger);
            winlatorLogcatLogger.stop();
            winlatorLogcatLogger = null;
        }
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        if (ownsPrefixLease && environment == null && container != null) {
            com.winlator.cmod.core.ContainerSessionGate.stop(container.id);
            ownsPrefixLease = false;
        }
        if (environment != null && exiting.compareAndSet(false, true)) stopOrphanedSession();
        com.winlator.cmod.core.VnTextCapture.stop();
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (readingInput != null) readingInput.releaseAll();
        // Picture-in-picture closed or the screen went off: onPause left the game running.
        if (!exiting.get()) suspendGuest();
        savePlaytimeData(false);
        handler.removeCallbacks(savePlaytimeRunnable);
    }

    @Override
    public void onBackPressed() {
        // The app's popups are part of this screen: Back closes the popup first.
        if (com.winlator.cmod.ui.ThemedAlertHost.dismissTop()) return;
        if (testSession != null) { testSession.onBack(); return; }
        if (environment != null) {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.openDrawer(GravityCompat.START);
            } else
                drawerLayout.closeDrawers();
        }
    }

    private boolean ownsPrefixLease;
    private void showVibrationDialog() {
        if (winHandler == null)
            return;

        Context context = this;
        int maxControllers = winHandler.getMaxControllers();
        java.util.List<Boolean> checkedItems = new ArrayList<>();
        java.util.List<String> items = new ArrayList<>();

        for (int i = 0; i < maxControllers; i++) {
            items.add(getString(R.string.vibration_slot, i + 1));
            checkedItems.add(winHandler.isVibrationEnabledForSlot(i));
        }

        com.winlator.cmod.ui.ThemedAlertHost.multiChoice(this, getString(R.string.vibration), items, getString(R.string.ok), checked -> {
            for (int i = 0; i < maxControllers; i++) winHandler.setVibrationEnabledForSlot(i, checked.contains(i));
        }, checkedItems);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        if (touchpadView == null) return;
        if (hasFocus) captureMouse();
        else touchpadView.releasePointerCapture();
    }

    private void captureMouse() {
        if (!cursorLock || touchpadView == null || !hasWindowFocus() || touchpadView.hasPointerCapture()
                || com.winlator.cmod.ui.ThemedAlertHost.isShowing()
                || drawerLayout != null && drawerLayout.isDrawerVisible(GravityCompat.START)) return;
        touchpadView.requestFocus();
        touchpadView.requestPointerCapture();
    }

    private void setupWineSystemFiles() {
        String imgVersion = String.valueOf(imageFs.getVersion());
        boolean containerDataChanged = false;

        if (!container.getExtra("imgVersion").equals(imgVersion)) {
            applyGeneralPatches(container);
            container.putExtra("imgVersion", imgVersion);
            containerDataChanged = true;
        }

        String dxwrapper = this.dxwrapper;
        String ddrawrapper = com.winlator.cmod.core.DDrawAdvisor.normalize(dxwrapperConfig.get("ddrawrapper"));

        if (dxwrapper.contains("dxvk")) {
            // These optional DXVK variants are no longer bundled with the APK.
            // Keep user-installed versions working, but migrate legacy selections at launch
            // to their bundled base version instead of attempting extraction of a missing asset.
            String selectedDXVK = dxwrapperConfig.get("version");
            String bundledFallback = null;
            if ("1.10.3-arm64ec-async".equals(selectedDXVK) || "1.11.1-sarek".equals(selectedDXVK)) {
                bundledFallback = "1.10.3";
            } else if ("2.3.1-arm64ec-gplasync".equals(selectedDXVK)) {
                bundledFallback = "2.3.1";
            }
            if (bundledFallback != null
                    && contentsManager.getProfileByEntryName("dxvk-" + selectedDXVK) == null) {
                Log.w(TAG, "DXVK " + selectedDXVK + " is no longer bundled; using " + bundledFallback);
                dxwrapperConfig.put("version", bundledFallback);
                // An old async-specific selection must not leave async-specific switches enabled.
                dxwrapperConfig.put("async", "0");
                dxwrapperConfig.put("asyncCache", "0");
            }
            String dxvkWrapper = "dxvk-" + dxwrapperConfig.get("version");
            String vkd3dWrapper = "vkd3d-" + dxwrapperConfig.get("vkd3dVersion");
            dxwrapper = dxvkWrapper + ";" + vkd3dWrapper + ";" + ddrawrapper;
        } else if (dxwrapper.contains("wined3d") && !ddrawrapper.equals(com.winlator.cmod.core.DDrawAdvisor.NONE)) {
            dxwrapper += ";" + ddrawrapper;
        }
        if (ddrawrapper.equals("cnc-ddraw")) envVars.put("CNC_DDRAW_CONFIG_FILE", "C:\\windows\\syswow64\\ddraw.ini");

        if (!dxwrapper.equals(container.getExtra("dxwrapper"))) {
            extractDXWrapperFiles(dxwrapper);
            container.putExtra("dxwrapper", dxwrapper);
            containerDataChanged = true;
        }

        String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents())
                : container.getWinComponents();
        if (!wincomponents.equals(container.getExtra("wincomponents"))) {
            extractWinComponentFiles();
            container.putExtra("wincomponents", wincomponents);
            containerDataChanged = true;
        }

        String desktopTheme = container.getDesktopTheme();
        if (!(desktopTheme + "," + xServer.screenInfo).equals(container.getExtra("desktopTheme"))) {
            WineThemeManager.apply(this, new WineThemeManager.ThemeInfo(desktopTheme), xServer.screenInfo);
            container.putExtra("desktopTheme", desktopTheme + "," + xServer.screenInfo);
            containerDataChanged = true;
        }

        WineStartMenuCreator.create(this, container);
        WineUtils.createDosdevicesSymlinks(container);
        com.winlator.cmod.core.VirtualDiscs.prepare(this, container);

        int inputType = container.getInputType();
        if (shortcut != null) {
            String shortcutInputType = shortcut.getExtra("inputType");
            if (!shortcutInputType.isEmpty()) {
                inputType = Byte.parseByte(shortcutInputType);
            }
        }
        boolean dinputEnabled = (inputType & WinHandler.FLAG_INPUT_TYPE_DINPUT) == WinHandler.FLAG_INPUT_TYPE_DINPUT;

        boolean exclusiveXInput = container.isExclusiveXInput();
        if (shortcut != null) {
            String extra = shortcut.getExtra("exclusiveXInput");
            if (!extra.isEmpty())
                exclusiveXInput = extra.equals("1");
        }

        WineUtils.setJoystickRegistryKeys(container, dinputEnabled, exclusiveXInput);

        if (shortcut != null)
            startupSelection = shortcut.getExtra("startupSelection", String.valueOf(container.getStartupSelection()));
        else
            startupSelection = String.valueOf(container.getStartupSelection());

        containerDataChanged |= WineUtils.applyStartupSelection(container, startupSelection);
        if (containerDataChanged)
            container.saveData();
    }

    private void setupXEnvironment() throws PackageManager.NameNotFoundException {

        // Japanese programs (dialogs/strings in Japanese, incl. English-patched VNs) need code page 932, or their
        // Shift-JIS text shows as "????" and their font names are not found. A locale set in the shortcut wins, and
        // so does a Chinese or Korean one of the container: translation patches keep the Japanese resources but need
        // their own code page.
        if (shortcut != null && shortcut.getExtra("lc_all").isEmpty() && !lc_all.matches("(ja|zh|ko)_.*")
                && (com.winlator.cmod.core.JapaneseGame.isJapanese(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
                    || com.winlator.cmod.core.JapaneseGame.isJapaneseFolder(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
                    || com.winlator.cmod.core.JapaneseGame.isJapaneseArchive(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
                    || com.winlator.cmod.core.JapaneseGame.isJapaneseEngine(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut)))) {
            lc_all = com.winlator.cmod.core.JapaneseGame.LOCALE;
            com.winlator.cmod.core.ProcessHelper.emitDebugLine("[locale] Japanese program: using " + lc_all
                    + " (code page 932). Set a locale in the shortcut settings to override.");
        }
        envVars.put("LC_ALL", lc_all);
        envVars.put("WINEPREFIX", imageFs.wineprefix);

        boolean enableWineDebug = preferences.getBoolean("enable_wine_debug", false);
        String wineDebugChannels = preferences.getString("wine_debug_channels",
                SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS);
        boolean vnFullDebug = com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences);
        boolean vnMediaDebug = com.winlator.cmod.core.VnMediaDebug.isEnabled(preferences) || vnFullDebug;
        envVars.put("WINEDEBUG", com.winlator.cmod.core.VnMediaDebug.wineDebug(
                enableWineDebug, wineDebugChannels, vnMediaDebug, vnFullDebug));
        if (vnFullDebug) com.winlator.cmod.core.VnMediaDebug.applyFull(envVars);
        if (vnMediaDebug) com.winlator.cmod.core.VnMediaDebug.apply(envVars);

        String rootPath = imageFs.getRootDir().getPath();
        FileUtils.clear(imageFs.getTmpDir());

        guestProgramLauncherComponent = new GuestProgramLauncherComponent(
                contentsManager,
                contentsManager.getProfileByEntryName(container.getWineVersion()),
                shortcut);

        if (container != null) {
            if (Byte.parseByte(startupSelection) == Container.STARTUP_SELECTION_AGGRESSIVE) {

            }
            guestProgramLauncherComponent.setContainer(this.container);
            guestProgramLauncherComponent.setWineInfo(this.wineInfo);

            String guestExecutable = "wine explorer /desktop=shell," + xServer.screenInfo + " " + getWineStartCommand();

            guestProgramLauncherComponent.setGuestExecutable(guestExecutable);

            com.winlator.cmod.core.OpenGLDriverDefaults.migrateAutomaticMesaOverride(container);
            if (shortcut != null)
                com.winlator.cmod.core.OpenGLDriverDefaults.migrateAutomaticMesaOverride(shortcut);
            envVars.putAll(container.getEnvVars());

            if (shortcut != null)
                envVars.putAll(shortcut.getExtra("envVars"));
            // Per-game Text size / Game font (gdi32 VN patch).
            if (shortcut != null) com.winlator.cmod.core.VnFontSettings.apply(shortcut, envVars);

            if (shortcut != null) prepareGameFiles(envVars);
            // Also without the option: a shortcut before this one may have left the stand-in compiler installed.
            com.winlator.cmod.core.ShaderCache.prepare(this, new File(imageFs.wineprefix),
                    shortcut == null ? null : shortcut.name,
                    shortcut != null && "1".equals(shortcut.getExtra(com.winlator.cmod.core.ShaderCache.EXTRA)), envVars);
            if (!midiSoundFont.isEmpty()) MidiManager.installGmInstruments(this, new File(imageFs.wineprefix), midiSoundFont);

            applyOpenGLDriverEnvVars();

            if (!wineCpuTopologyValue.isEmpty()) {
                envVars.put("WINE_CPU_TOPOLOGY", wineCpuTopologyValue);
            }

            if (!envVars.has("WINEESYNC")) {
                envVars.put("WINEESYNC", "1");
            }
            if (!envVars.has("WINE_FAST_YIELD")) {
                envVars.put("WINE_FAST_YIELD", "1");
            }

            ArrayList<String> bindingPaths = new ArrayList<>();
            for (String[] drive : container.drivesIterator()) {
                bindingPaths.add(drive[1]);
            }

            guestProgramLauncherComponent.setBindingPaths(bindingPaths.toArray(new String[0]));

            guestProgramLauncherComponent.setBox64Preset(
                    shortcut != null
                            ? shortcut.getExtra("box64Preset", container.getBox64Preset())
                            : container.getBox64Preset());

            guestProgramLauncherComponent.setFEXCorePreset(
                    shortcut != null
                            ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset())
                            : container.getFEXCorePreset());
        }

        if (overrideEnvVars != null) {
            envVars.putAll(overrideEnvVars);
            overrideEnvVars.clear();
        }

        // Enable the tested offscreen check cache for Proton; keep per-game/container overrides.
        if (wineInfo != null && "proton".equals(wineInfo.type)
                && !envVars.has("WINE_OFFSCREEN_CHECK_MS")) {
            envVars.put("WINE_OFFSCREEN_CHECK_MS", "100");
        }

        if (shortcut != null && "1".equals(shortcut.getExtra(com.winlator.cmod.core.VnTextCapture.EXTRA))) {
            envVars.put("WINE_VN_TEXT", com.winlator.cmod.core.VnTextCapture.GUEST_PATH);
            com.winlator.cmod.core.VnTextCapture.start(container.getRootDir());
            com.winlator.cmod.ui.VnTextUi.attach(this);
            ProcessHelper.emitDebugLine("[text] capturing the game's text");
        }

        environment = new XEnvironment(this, imageFs);
        environment.addComponent(
                new SysVSharedMemoryComponent(
                        xServer,
                        UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH)));
        if (isNativeX11Enabled()) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setDiagnosticsEnabled(
                    "1".equals(envVars.get("WINLATOR_X11"))
                            || com.winlator.cmod.core.VnPerfLog.isEnabled(preferences),
                    !"0".equals(envVars.get("WINLATOR_X11_CMD_CACHE")));
            environment.addComponent(new com.winlator.cmod.xenvironment.components.NativeX11Component(
                    (com.winlator.cmod.widget.NativeX11View) xServerView));
            envVars.put("WINLATOR_NATIVE_X11", "1");
        } else {
            environment.addComponent(new XServerComponent(xServer,
                    UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.XSERVER_PATH)));
        }

        if (container != null) {
            String api = container.getExtra(AudioOutputSettings.API, AudioOutputSettings.AUTO);
            String buffer = container.getExtra(AudioOutputSettings.BUFFER, AudioOutputSettings.AUTO);
            String latency = container.getExtra(AudioOutputSettings.LATENCY, AudioOutputSettings.AUTO);
            AudioOutputSettings.apply(envVars, audioDriver,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.API, api) : api,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.BUFFER, buffer) : buffer,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.LATENCY, latency) : latency);
        }
        if (audioDriver.equals("alsa-oboe")) {
            environment.addComponent(new ALSAComponent(this, imageFs));
        } else if (audioDriver.equals("pulse-audio-gn")) {
            envVars.put("PULSE_SERVER", rootPath + UnixSocketConfig.PULSE_SERVER_PATH);
            environment.addComponent(
                    new PulseAudioComponent(
                            UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.PULSE_SERVER_PATH), envVars));
        }

        if (exiting.get()) return;
        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback((status) -> {
            com.winlator.cmod.core.VnLogSession.guestExited(status);
            runOnUiThread(() -> onGuestExited(status));
        });

        environment.addComponent(guestProgramLauncherComponent);

        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {

        }

        if (exiting.get()) return;
        guestStartedAt = android.os.SystemClock.elapsedRealtime();
        if (lastStart != null) lastStart.start(com.winlator.cmod.core.StartHelp.INSTANCE.current(shortcut)
                .key(startedExe != null && startedExe.getKind() == com.winlator.cmod.core.ExeFile.Kind.PE64), lc_all);
        if (shortcut != null) handler.postDelayed(this::checkGameWindow, NO_WINDOW_MS);
        environment.startEnvironmentComponents();

        com.winlator.cmod.core.GuestScheduler.start(taskAffinityMask, taskAffinityMaskWoW64);

        if (com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences)) {
            final String debugSettings = "wine=" + (wineInfo != null ? wineInfo.identifier() : "?")
                    + " emulator=" + (container == null ? "" : shortcut != null ? shortcut.getExtra("emulator", container.getEmulator()) : container.getEmulator())
                    + " box64Preset=" + (container == null ? "" : shortcut != null ? shortcut.getExtra("box64Preset", container.getBox64Preset()) : container.getBox64Preset())
                    + " fexPreset=" + (container == null ? "" : shortcut != null ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset()) : container.getFEXCorePreset())
                    + " dxwrapper=" + dxwrapper + " graphicsDriver=" + graphicsDriver
                    + " screen=" + xServer.screenInfo
                    + " cpus=" + hexMask(taskAffinityMask) + "/" + hexMask(taskAffinityMaskWoW64)
                    + " cpuTopology=" + wineCpuTopologyValue;
            final java.io.File debugExe = shortcut != null ? com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut) : null;
            final android.content.Context debugContext = getApplicationContext();
            new Thread(() -> {
                try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
                com.winlator.cmod.core.VnDebugInfo.dump(debugContext, debugSettings, debugExe);
            }, "vndebug-info").start();
        }

        if (com.winlator.cmod.core.VnPerfLog.isEnabled(preferences)) {
            String box64Preset = container == null ? "" : shortcut != null
                    ? shortcut.getExtra("box64Preset", container.getBox64Preset()) : container.getBox64Preset();
            String emulator = container == null ? "" : shortcut != null
                    ? shortcut.getExtra("emulator", container.getEmulator()) : container.getEmulator();
            String fexPreset = container == null ? "" : shortcut != null
                    ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset()) : container.getFEXCorePreset();
            com.winlator.cmod.core.VnPerfLog.log("config: wine=" + (wineInfo != null ? wineInfo.identifier() : "?")
                    + " emulator=" + emulator + " box64Preset=" + box64Preset + " fexPreset=" + fexPreset
                    + " dxwrapper=" + dxwrapper + " graphicsDriver=" + graphicsDriver
                    + " nativeX11=" + isNativeX11Enabled()
                    + " cpus=" + (com.winlator.cmod.container.Container.hasOwnCpuList(shortcut)
                            ? shortcut.getExtra("cpuList") + "(shortcut)"
                            : container == null ? "" : container.getCPUList(true) + "/" + container.getCPUListWoW64(true) + "(container)")
                    + " memoryOrder=" + com.winlator.cmod.box64.MemoryOrder.report()
                    + " vnMediaDebug=" + com.winlator.cmod.core.VnMediaDebug.isEnabled(preferences));
            com.winlator.cmod.core.VnPerfLog.start(isNativeX11Enabled()
                    ? (com.winlator.cmod.widget.NativeX11View) xServerView : null);
        }

        winHandler.start();
        com.winlator.cmod.core.GuestClipboard.start(this, winHandler, container);

        if (wineRequestHandler != null)
            wineRequestHandler.start();

        dxwrapperConfig = null;

    }

    private void createWrapperScript(String path, String content) {
        File scriptFile = new File(path);
        FileUtils.writeString(scriptFile, content);
        scriptFile.setExecutable(true);
    }

    private boolean isNativeX11Enabled() {
        String base = container != null ? container.getExtra("displayServer", "native") : "native";
        return "native".equals(shortcut != null ? shortcut.getExtra("displayServer", base) : base);
    }

    private boolean isDisplayXEnabled() {
        if (shortcut != null) return shortcut.getUseDisplayX();
        return container != null && container.getUseDisplayX();
    }

    private String getSelectedSurfaceFormat() {
        if (shortcut != null) return shortcut.getSurfaceFormat();
        return container != null ? container.getSurfaceFormat() : "rgba8";
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);

        boolean useDisplayX = isDisplayXEnabled();

        boolean useEGL = !useDisplayX && (shortcut != null ? shortcut.getRendererNative()
                : (container != null && container.getRendererNative()));

        if (isNativeX11Enabled()) {
            EnvVars nativeStartupVars = new EnvVars();
            if (container != null) nativeStartupVars.putAll(container.getEnvVars());
            if (shortcut != null) nativeStartupVars.putAll(shortcut.getExtra("envVars"));
            String nativeValidation = nativeStartupVars.get("WINLATOR_VULKAN_VALIDATION");
            boolean validationEnabled = "1".equals(nativeValidation)
                    || "true".equalsIgnoreCase(nativeValidation)
                    || "yes".equalsIgnoreCase(nativeValidation);
            String driverId = shortcut != null ? shortcut.getRendererDriverId()
                    : (container != null ? container.getRendererDriverId() : "system");
            String driverPath = "", libraryName = "";
            if (!useEGL && !useDisplayX && driverId != null && !driverId.isEmpty() && !"system".equalsIgnoreCase(driverId)) {
                AdrenotoolsManager manager = new AdrenotoolsManager(this);
                driverPath = manager.getDriverPath(driverId);
                libraryName = manager.ensureDriverLibrary(driverId);
                if (libraryName.isEmpty()) {
                    Log.w("LudashiX11", "Selected renderer driver is unavailable: " + driverId);
                    driverPath = "";
                }
            }
            String presentMode = shortcut != null ? shortcut.getRendererPresentMode()
                    : (container != null ? container.getRendererPresentMode() : "fifo");
            if (useDisplayX) presentMode = shortcut != null ? shortcut.getDisplayXPresentMode() : container.getDisplayXPresentMode();
            int displayXFlags = ((shortcut != null ? shortcut.getTrueDisplayX() : container.getTrueDisplayX()) ? 1 : 0)
                    | ((shortcut != null ? shortcut.getDisplayXPerformanceMode() : container.getDisplayXPerformanceMode()) ? 2 : 0)
                    | ((shortcut != null ? shortcut.getDisplayXPresentAtRefreshRate() : container.getDisplayXPresentAtRefreshRate()) ? 4 : 0);
            com.winlator.cmod.widget.NativeX11View nativeView =
                    new com.winlator.cmod.widget.NativeX11View(this, xServer, validationEnabled,
                            driverPath, libraryName, AppUtils.getNativeLibDir(this),
                            useDisplayX && "auto".equals(presentMode) ? 1 : com.winlator.cmod.contentdialog.RendererOptionsDialog.toVkPresentMode(presentMode),
                            shortcut != null ? shortcut.getRendererSwapRB()
                                    : container != null && container.getRendererSwapRB(),
                            useDisplayX ? 2 : useEGL ? 1 : 0, displayXFlags);
            nativeView.setFilterMode(shortcut != null ? shortcut.getRendererFilterMode()
                    : (container != null ? container.getRendererFilterMode() : 0));
            nativeView.setFitWindow(fitWindowMode());
            nativeView.setReadyCallback(() -> {
                preloaderDialog.closeOnUiThread();
                applyCursorVisibility();
            });
            xServerView = nativeView;
        } else if (useDisplayX || useEGL) {
            xServerView = new XServerView(this, xServer);
        } else {
            VulkanXServerView.loadNativeLibrary();
            xServerView = new VulkanXServerView(this, xServer);
        }
        final XServerRendererView renderer = xServerView;
        renderer.setCursorVisible(false);

        if (renderer instanceof VulkanXServerView) {
            VulkanXServerView vkRenderer = (VulkanXServerView) renderer;

            EnvVars vulkanStartupVars = new EnvVars();
            if (container != null) vulkanStartupVars.putAll(container.getEnvVars());
            if (shortcut != null) vulkanStartupVars.putAll(shortcut.getExtra("envVars"));
            String validationValue = vulkanStartupVars.get("WINLATOR_VULKAN_VALIDATION");
            boolean validationEnabled = "1".equals(validationValue)
                    || "true".equalsIgnoreCase(validationValue)
                    || "yes".equalsIgnoreCase(validationValue);
            vkRenderer.setValidationEnabled(validationEnabled, AppUtils.getNativeLibDir(this));

            String rendererDriverId = shortcut != null ? shortcut.getRendererDriverId()
                    : (container != null ? container.getRendererDriverId() : "");
            if (rendererDriverId == null || rendererDriverId.isEmpty()) {
                rendererDriverId = graphicsDriverConfig != null ? graphicsDriverConfig.get("version") : null;
            }
            if (rendererDriverId != null && !rendererDriverId.isEmpty() && !rendererDriverId.equalsIgnoreCase("system")) {
                try {
                    AdrenotoolsManager adrenotoolsManager = new AdrenotoolsManager(this);
                    String driverPath = adrenotoolsManager.getDriverPath(rendererDriverId);
                    String libraryName = adrenotoolsManager.ensureDriverLibrary(rendererDriverId);
                    String nativeLibDir = AppUtils.getNativeLibDir(this);
                    if (!libraryName.isEmpty())
                        vkRenderer.setDriverInfo(driverPath, libraryName, nativeLibDir);
                } catch (Exception ignored) {
                }
            }

            String presentMode = shortcut != null ? shortcut.getRendererPresentMode()
                    : (container != null ? container.getRendererPresentMode() : "fifo");
            vkRenderer.setVkPresentMode(com.winlator.cmod.contentdialog.RendererOptionsDialog.toVkPresentMode(presentMode));
        }
        if (supportsVulkanRendererEffects()) {
            VulkanRendererControls vkRenderer = (VulkanRendererControls) renderer;
            vkRenderer.setFilterMode(shortcut != null ? shortcut.getRendererFilterMode()
                    : (container != null ? container.getRendererFilterMode() : 0));

            String containerFrameGen = container != null ? container.getExtra("frameGen", "0") : "0";
            String containerMultiplier = container != null
                    ? container.getExtra("frameGenMultiplier", "2") : "2";
            String containerTargetRate = container != null
                    ? container.getExtra("frameGenTargetRate", "-1") : "-1";
            String containerFlowScale = container != null
                    ? container.getExtra("frameGenFlowScale", "70") : "70";
            boolean frameGenRequested = "1".equals(shortcut != null
                    ? shortcut.getExtra("frameGen", containerFrameGen) : containerFrameGen);
            int frameGenMultiplier = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenMultiplier", containerMultiplier)
                    : containerMultiplier);
            int frameGenTargetRate = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenTargetRate", containerTargetRate)
                    : containerTargetRate);
            int frameGenFlowScale = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenFlowScale", containerFlowScale)
                    : containerFlowScale);
            if (frameGenMultiplier < 2 || frameGenMultiplier > 4) frameGenMultiplier = 2;
            if (frameGenTargetRate < -1) frameGenTargetRate = -1;
            if (frameGenFlowScale < 25 || frameGenFlowScale > 100) frameGenFlowScale = 70;

            String containerEngine = container != null ? container.getExtra("frameGenEngine", "lsfg") : "lsfg";
            String frameGenEngine = shortcut != null
                    ? shortcut.getExtra("frameGenEngine", containerEngine) : containerEngine;
            boolean useWfg = "wfg".equals(frameGenEngine);
            vkRenderer.setFrameGenerationEngine(useWfg ? "wfg" : "lsfg");
            File frameGenCache = frameGenRequested && !useWfg
                    ? LosslessScaling.resolveCacheFile(this, true) : null;
            if (frameGenRequested && !useWfg && frameGenCache == null) {
                Log.w("XServerDisplayActivity",
                        "LSFG requested but Lossless.dll shaders have not been imported");
            }
            // The 60 Hz VN panel request is dropped for frame generation (PanelRefresh), and the
            // mode switch back may not have happened yet.
            float panelRefreshRate = frameGenRequested && panelModeId > 0
                    ? (chosenPanelRate() > 0 ? chosenPanelRate() : pickHighestRefreshRate()) : getWindowManager().getDefaultDisplay().getRefreshRate();
            vkRenderer.setFrameGenerationConfig(
                    frameGenRequested && (useWfg || frameGenCache != null),
                    frameGenCache != null ? frameGenCache.getAbsolutePath() : null,
                    frameGenMultiplier, frameGenTargetRate, frameGenFlowScale,
                    panelRefreshRate);
        }

        if (shortcut != null) {
            renderer.setUnviewableWMClasses("explorer.exe");
        }

        rootView.addView(xServerView);

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        touchpadView = new TouchpadView(this, xServer, timeoutHandler, hideControlsRunnable);
        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setMouseEnabled(!isMouseDisabled);
        readingInput = new com.winlator.cmod.reading.ReadingInput(xServer);
        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START))
                drawerLayout.openDrawer(GravityCompat.START);
        });

        touchpadView.setOnCapturedPointerListener(cursorLock ? new View.OnCapturedPointerListener() {
            @Override
            public boolean onCapturedPointer(View view, MotionEvent event) {
                handleCapturedPointer(event);
                return true;
            }
        } : null);
        touchpadView.setFocusable(true);
        touchpadView.setFocusableInTouchMode(true);
        rootView.addView(touchpadView);
        touchpadView.requestFocus();

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);
        inputControlsView
                .setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.GONE);
        rootView.addView(inputControlsView);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        if (isTimeoutEnabled) {
            startTouchscreenTimeout();
        }

        if (container != null) {
            try {
                int hudMode = getHudMode();

                if (hudMode == 1) {

                    classicHud = new FrameRating(this, graphicsDriverConfig);
                    classicHud.setVisibility(View.GONE);
                    rootView.addView(classicHud);
                    renderer.setFrameRating(classicHud);
                    classicHud.enableByUser();
                } else if (hudMode == 2) {

                    modernHud = new WinlatorHUD(this);
                    modernHud.setSetup(hudSetup());
                    modernHud.setVisibility(View.GONE);
                    rootView.addView(modernHud);
                    modernHud.enableByUser();
                    renderer.setFrameRating(modernHud);
                }
            } catch (Throwable e) { switchHudOff("start", e); }
        }

        String shortcutFullscreenStretched = shortcut != null ? shortcut.getExtra("fullscreenStretched") : null;

        boolean shouldStretch = false;

        if (shortcutFullscreenStretched != null && !shortcutFullscreenStretched.isEmpty()) {

            shouldStretch = shortcutFullscreenStretched.equals("1");
        } else if (container != null && container.isFullscreenStretched()) {

            shouldStretch = true;
        }

        if (shouldStretch) {

            renderer.toggleFullscreen();
            touchpadView.toggleFullscreen();
        }

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null)
                    showInputControls(profile);
            }

            String simTouchScreen = shortcut.getExtra("simTouchScreen");
            touchpadView.setSimTouchScreen(simTouchScreen.equals("1"));
            if (simulateTouchScreen) {
                renderer.setCursorVisible(false);
            }
        }

        AppUtils.observeSoftKeyboardVisibility(drawerLayout, renderer::setScreenOffsetYRelativeToCursor);

        // After the other views over the game, so the quick bar lies on top of them.
        applyReadingControls();

        setupSidebarHudControls();
        setupSidebarGraphicsControls();
        restoreDisplayMode();
    }

    private static final String EXTRA_DISPLAY_MODE = "displayMode";

    /** Soft stretch and integer scaling as chosen in the sidebar last time (fit/stretch: fullscreenStretched). */
    private void restoreDisplayMode() {
        if (shortcut == null) return;
        String saved = shortcut.getExtra(EXTRA_DISPLAY_MODE);
        int mode = "2".equals(saved) ? 2 : "3".equals(saved) ? 3 : 0;
        // The shortcut editor only knows fit/stretch: when it was changed there, that wins.
        if (mode != 0 && (mode == 2) == shortcut.getExtra("fullscreenStretched").equals("1")) applyDisplayMode(mode);
    }

    private ActivityResultLauncher<Intent> controlsEditorActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (editInputControlsCallback != null) {
                    editInputControlsCallback.run();
                    editInputControlsCallback = null;
                }
            });

    private String parseShortcutNameFromDesktopFile(File desktopFile) {
        String shortcutName = "";
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("Name=")) {
                        shortcutName = line.substring("Name=".length()).trim();
                        break;
                    }
                }
            } catch (IOException e) {
                Log.e("XServerDisplayActivity", "Error reading shortcut name from .desktop file", e);
            }
        }
        return shortcutName;
    }

    private void setTextColorForDialog(ViewGroup viewGroup, int color) {
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            View child = viewGroup.getChildAt(i);
            if (child instanceof ViewGroup) {

                setTextColorForDialog((ViewGroup) child, color);
            } else if (child instanceof TextView) {

                ((TextView) child).setTextColor(color);
            }
        }
    }

    private void wireSidebarListeners(boolean enableLogs) {

        View btItemLogs = findViewById(R.id.BTItemLogs);
        if (btItemLogs != null)
            btItemLogs.setVisibility(enableLogs ? View.VISIBLE : View.GONE);

        if (XrActivity.isEnabled(this)) {
            View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
            if (btItemMagnifier != null)
                btItemMagnifier.setVisibility(View.GONE);
        }

        toggleOnClick(R.id.BTItemInput, R.id.LLSubInput);
        toggleOnClick(R.id.BTItemMouse, R.id.LLSubMouse);
        toggleOnClick(R.id.BTItemFPS, R.id.LLSubFPS);
        toggleOnClick(R.id.BTItemGraphics, R.id.LLSubGraphics);
        toggleOnClick(R.id.BTItemScreen, R.id.LLSubScreen);
        openSidebarPanel(R.id.BTItemFPS, R.id.LLSubFPS);

        ViewGroup btItemPause = (ViewGroup) findViewById(R.id.BTItemPause);
        if (btItemPause != null) {
            ImageView pauseIcon = (ImageView) btItemPause.getChildAt(0);
            btItemPause.setOnClickListener(v -> {
                if (isPaused) {
                    ProcessHelper.resumeAllWineProcesses();
                    if (environment != null) environment.onResume();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_pause);
                } else {
                    ProcessHelper.pauseAllWineProcesses();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_play);
                }
                isPaused = !isPaused;
                drawerLayout.closeDrawers();
            });
        }

        View btSubKeyboard = findViewById(R.id.BTSubKeyboard);
        if (btSubKeyboard != null) {
            btSubKeyboard.setOnClickListener(v -> {
                AppUtils.showKeyboard(this);
                drawerLayout.closeDrawers();
            });
        }

        setupSidebarInputControls();

        View btSubVibration = findViewById(R.id.BTSubVibration);
        if (btSubVibration != null) {
            btSubVibration.setOnClickListener(v -> {
                showVibrationDialog();
                drawerLayout.closeDrawers();
            });
        }

        Switch swRelativeMouse = findViewById(R.id.SWRelativeMouse);
        if (swRelativeMouse != null) {
            swRelativeMouse.setChecked(isRelativeMouseMovement);
            swRelativeMouse.setOnCheckedChangeListener((btn, checked) -> {
                isRelativeMouseMovement = checked;
                if (xServer != null)
                    xServer.setRelativeMouseMovement(isRelativeMouseMovement);
            });
        }

        Switch swHideCursor = findViewById(R.id.SWHideCursor);
        if (swHideCursor != null) {
            swHideCursor.setChecked(isCursorHidden);
            swHideCursor.setOnCheckedChangeListener((btn, checked) -> {
                isCursorHidden = checked;
                applyCursorVisibility();
                if (shortcut != null) {
                    shortcut.putExtra("hideCursor", checked ? "1" : null);
                    shortcut.saveData();
                }
            });
        }

        Switch swDisableMouse = findViewById(R.id.SWDisableMouse);
        if (swDisableMouse != null) {
            swDisableMouse.setChecked(isMouseDisabled);
            swDisableMouse.setOnCheckedChangeListener((btn, checked) -> {
                isMouseDisabled = checked;
                if (touchpadView != null)
                    touchpadView.setMouseEnabled(!isMouseDisabled);
            });
        }

        View btItemPipMode = findViewById(R.id.BTItemPipMode);
        if (btItemPipMode != null) {
            btItemPipMode.setOnClickListener(v -> {
                enterPipMode();
                drawerLayout.closeDrawers();
            });
        }

        View btItemToggleFullscreen = findViewById(R.id.BTItemToggleFullscreen);
        if (btItemToggleFullscreen != null) {
            btItemToggleFullscreen.setOnClickListener(v -> {
                if (xServerView != null) {
                    setSidebarDisplayMode(getSidebarDisplayMode() == 0 ? 1 : 0);
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
        if (btItemMagnifier != null) {
            btItemMagnifier.setOnClickListener(v -> {
                if (xServer != null && xServer.isDisplayX() && !(xServerView instanceof com.winlator.cmod.widget.NativeX11View)) {
                    showToast(this, R.string.magnifier_not_available);
                    drawerLayout.closeDrawers();
                    return;
                }
                if (xServerView != null) {
                    final XServerRendererView renderer = xServerView;
                    if (magnifierView == null) {
                        FrameLayout flContainer = findViewById(R.id.FLXServerDisplay);
                        magnifierView = new MagnifierView(this);
                        magnifierView.setZoomButtonCallback(value -> {
                            renderer.setMagnifierZoom(Mathf.clamp(renderer.getMagnifierZoom() + value, 1.0f, 3.0f));
                            magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        });
                        magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        magnifierView.setHideButtonCallback(() -> {
                            renderer.setMagnifierZoom(1.0f);
                            flContainer.removeView(magnifierView);
                            magnifierView = null;
                        });
                        flContainer.addView(magnifierView);
                    }
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemSoftStretch = findViewById(R.id.BTItemSoftStretch);
        if (btItemSoftStretch != null) {
            btItemSoftStretch.setOnClickListener(v -> {
                if (isSidebarSoftStretchSupported())
                    setSidebarDisplayMode(softStretchEnabled ? 1 : 2);
                drawerLayout.closeDrawers();
            });
        }

        View btItemTaskManager = findViewById(R.id.BTItemTaskManager);
        if (btItemTaskManager != null) {
            btItemTaskManager.setOnClickListener(v -> {
                openSidebarPanel(R.id.BTItemTaskManager, R.id.LLSubTaskManager);
                View taskPanel = findViewById(R.id.LLSubTaskManager);
                if (taskPanel != null) {
                    if (taskManagerSidebar == null)
                        taskManagerSidebar = new TaskManagerSidebar(this, taskPanel);
                    taskManagerSidebar.start();
                }
            });
        }

        if (btItemLogs != null) {
            btItemLogs.setOnClickListener(v -> {
                if (debugDialog != null)
                    debugDialog.show();
                drawerLayout.closeDrawers();
            });
        }

        View btItemExit = findViewById(R.id.BTItemExit);
        if (btItemExit != null) {
            btItemExit.setOnClickListener(v -> {
                drawerLayout.closeDrawers();
                confirmExit(0);
            });
        }
    }

    /** Asks before closing the game; messageId 0 is the plain "unsaved progress is lost" text. */
    private void confirmExit(int messageId) {
        if (exiting.get() || isFinishing()) return;
        com.winlator.cmod.ui.ThemedAlertHost.confirm(this, getString(R.string.vn_exit_title, gameName()),
                getString(messageId != 0 ? messageId : R.string.vn_exit_message), getString(R.string.ui_exit), this::exit, true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // The activity is single-task: starting another game while one runs only comes back here.
        String path = intent.getStringExtra("shortcut_path");
        int id = intent.getIntExtra("container_id", 0);
        if ((path == null || path.isEmpty()) && id == 0) return;
        String running = getIntent().getStringExtra("shortcut_path");
        boolean same = path != null && !path.isEmpty() ? path.equals(running)
                : (running == null || running.isEmpty()) && container != null && id == container.id;
        if (!same) confirmExit(R.string.vn_exit_for_other_game);
    }

    // Read-only diagnostics adapted from squalle0nhart's Ludashi Plus.
    // The bounded probe runs away from the UI thread and stops with the Activity.
    public void cancelSidebarRuntimeStatus() {
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
    }

    public void requestSidebarRuntimeStatus() {
        if (runtimeStatusProbeRunning || runtimeStatusProbeStopped || container == null) return;
        runtimeStatusProbeRunning = true;
        final java.io.File root = container.getRootDir();
        runtimeStatusProbeThread = new Thread(() -> {
            try {
                for (int i = 0; i < 15 && !runtimeStatusProbeStopped; i++) {
                    runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.detect(root);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                    });
                    if (wineInfo == null || !wineInfo.isArm64EC()
                            || !"fexcore".equalsIgnoreCase(emulator)
                            || runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA) break;
                    Thread.sleep(1000L);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                runtimeStatusProbeRunning = false;
            }
        }, "runtime-status-probe");
        runtimeStatusProbeThread.setDaemon(true);
        runtimeStatusProbeThread.start();
    }

    public String getActiveRendererName() {
        boolean displayX = xServer != null && xServer.isDisplayX();
        String renderer = xServerView instanceof com.winlator.cmod.widget.NativeX11View
                ? ((com.winlator.cmod.widget.NativeX11View) xServerView).getBackendName()
                : xServerView instanceof VulkanXServerView ? "Vulkan" : displayX ? "DisplayX" : "EGL";
        boolean trueDisplayX = shortcut != null ? shortcut.getTrueDisplayX() : container != null && container.getTrueDisplayX();
        return "DisplayX".equals(renderer) && trueDisplayX ? "DisplayX+" : renderer;
    }

    public String[][] getSidebarRuntimeStatusRows() {
        boolean displayX = xServer != null && xServer.isDisplayX();
        String renderer = getActiveRendererName();
        Switch upscaler = findViewById(R.id.SWEnableFSR);
        Spinner mode = findViewById(R.id.SPUpscalerMode);
        boolean upscalerAvailable = supportsVulkanRendererEffects() || xServerView instanceof XServerView && !displayX;
        boolean upscalerActive = upscalerAvailable && upscaler != null && upscaler.isChecked();
        boolean arm64ec = wineInfo != null && wineInfo.isArm64EC();
        boolean fex = arm64ec && "fexcore".equalsIgnoreCase(emulator);
        String version = container == null ? "" : shortcut != null
                ? shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion()) : container.getFEXCoreVersion();
        boolean detected = runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
        boolean unixlibs = runtimeFexMode == com.winlator.cmod.core.RuntimeBackendProbe.FexMode.UNIXLIB;
        return new String[][] {
                {getString(R.string.ui_renderer), xServerView == null ? getString(R.string.sidebar_starting) : renderer, xServerView == null ? "off" : "active"},
                {getString(R.string.sidebar_upscaler), !upscalerAvailable ? getString(R.string.sidebar_unavailable) : upscalerActive && mode != null ? getString(R.string.sidebar_1_s_active, mode.getSelectedItem()) : getString(R.string.ui_off), upscalerActive ? "active" : "off"},
                {"FEXCore", !arm64ec ? getString(R.string.sidebar_not_applicable) : !fex ? getString(R.string.sidebar_off_1_s, emulator)
                        : (version == null ? "" : version + " ") + (detected ? getString(R.string.sidebar_active) : getString(R.string.sidebar_not_detected)), fex ? detected ? "active" : "warning" : "off"},
                {"Unixlibs", !fex ? getString(R.string.sidebar_not_applicable) : unixlibs ? getString(R.string.sidebar_active) : detected ? getString(R.string.sidebar_off_dll_mode) : getString(R.string.sidebar_not_detected), unixlibs ? "active" : fex && !detected ? "warning" : "off"}
        };
    }

    public boolean isSidebarFullscreenStretched() {
        return xServerView != null && xServerView.isFullscreen();
    }

    public boolean isSidebarSoftStretchSupported() {
        // The 4.2 Native X11 renderer gained the same controls as Java Vulkan.
        return supportsVulkanRendererEffects();
    }

    public int getSidebarDisplayMode() {
        if (xServerView != null && xServerView.isIntegerScaling()) return 3;
        return softStretchEnabled && isSidebarSoftStretchSupported() ? 2 : isSidebarFullscreenStretched() ? 1 : 0;
    }

    private static final String PREF_FIT_GAME_WINDOW = "fit_game_window";

    public boolean isSidebarFitWindowSupported() {
        return xServerView != null && xServerView.supportsFitWindow();
    }

    public boolean isSidebarFitWindow() {
        if (hasOwnFitWindow()) return "1".equals(shortcut.getExtra(com.winlator.cmod.core.ScreenAdvisor.FIT_WINDOW));
        return preferences != null && preferences.getBoolean(PREF_FIT_GAME_WINDOW, false);
    }

    /** Set when the user accepted a larger screen for a game's window; other games keep the common switch. */
    private boolean hasOwnFitWindow() {
        return shortcut != null && !shortcut.getExtra(com.winlator.cmod.core.ScreenAdvisor.FIT_WINDOW).isEmpty();
    }

    /** Until the user touches the switch, only full-screen games in a mode smaller than the screen are enlarged. */
    private int fitWindowMode() {
        if (!hasOwnFitWindow() && (preferences == null || !preferences.contains(PREF_FIT_GAME_WINDOW)))
            return com.winlator.cmod.widget.XServerRendererView.FIT_SMALL_FULLSCREEN;
        return isSidebarFitWindow() ? com.winlator.cmod.widget.XServerRendererView.FIT_WINDOW
                : com.winlator.cmod.widget.XServerRendererView.FIT_OFF;
    }

    /** "Fit game window": show only the game's main window, scaled to the screen (X++ only). */
    public void setSidebarFitWindow(boolean enabled) {
        if (hasOwnFitWindow()) {
            shortcut.putExtra(com.winlator.cmod.core.ScreenAdvisor.FIT_WINDOW, enabled ? "1" : "0");
            shortcut.saveData();
        } else if (preferences != null) preferences.edit().putBoolean(PREF_FIT_GAME_WINDOW, enabled).apply();
        if (xServerView != null) xServerView.setFitWindow(fitWindowMode());
    }

    public void setSidebarFullscreenStretched(boolean stretch) {
        setSidebarDisplayMode(stretch ? 1 : 0);
    }

    public void setSidebarDisplayMode(int mode) {
        if (!applyDisplayMode(mode) || shortcut == null) return;
        shortcut.putExtra("fullscreenStretched", mode == 1 || mode == 2 ? "1" : "0");
        shortcut.putExtra(EXTRA_DISPLAY_MODE, mode >= 2 ? String.valueOf(mode) : null);
        shortcut.saveData();
    }

    /** Sidebar: a text box with the phone's own keyboard; the result is typed into the game. */
    public void showTypeText() {
        drawerLayout.closeDrawers();
        com.winlator.cmod.ui.ThemedAlertHost.prompt(this, getString(R.string.vn_type_text), "",
                getString(R.string.vn_type_text_send),
                text -> com.winlator.cmod.core.TextInput.type(xServer, xServerView, text));
    }

    private com.winlator.cmod.reading.ReadingInput readingInput;
    private String readingEngine;
    private boolean readingEngineKnown;

    /** Applies the reading controls of the app and this game; the engine's default keys arrive a moment later. */
    private void applyReadingControls() {
        if (readingInput == null || touchpadView == null) return;
        readingInput.setConfig(com.winlator.cmod.reading.ReadingConfig.Companion.load(this, shortcut, readingEngine));
        touchpadView.setReadingGestures(readingInput);
        applyQuickBar();
        if (readingEngineKnown || shortcut == null) return;
        readingEngineKnown = true;
        new Thread(() -> {
            String engine = com.winlator.cmod.reading.ReadingConfig.Companion.engineOf(shortcut);
            if (engine == null) return;
            runOnUiThread(() -> {
                readingEngine = engine;
                if (!isFinishing() && !isDestroyed()) applyReadingControls();
            });
        }, "vn-reading").start();
    }

    private com.winlator.cmod.reading.QuickBar quickBar;

    private void applyQuickBar() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        if (!readingInput.getConfig().getQuickBar() || rootView == null) {
            if (quickBar != null) quickBar.remove();
            quickBar = null;
            return;
        }
        if (quickBar != null) {
            quickBar.update();
            return;
        }
        final String key = "quickBarState";
        String state = shortcut != null ? shortcut.getExtra(key) : preferences.getString(key, null);
        quickBar = new com.winlator.cmod.reading.QuickBar(this, rootView, readingInput, this::takeScreenshot, state, value -> {
            if (shortcut != null) {
                shortcut.putExtra(key, value);
                shortcut.saveData();
            }
            else preferences.edit().putString(key, value).apply();
            return kotlin.Unit.INSTANCE;
        });
        quickBar.setVisible(!isInPictureInPictureMode());
    }

    public boolean isSidebarQuickBar() {
        return readingInput != null && readingInput.getConfig().getQuickBar();
    }

    public void setSidebarQuickBar(boolean enabled) {
        setReadingSwitch(com.winlator.cmod.reading.ReadingConfig.PREF_QUICK_BAR,
                com.winlator.cmod.reading.ReadingConfig.EXTRA_QUICK_BAR, enabled);
    }

    public boolean isSidebarReadingGestures() {
        return readingInput != null && readingInput.getConfig().getGestures();
    }

    public void setSidebarReadingGestures(boolean enabled) {
        setReadingSwitch(com.winlator.cmod.reading.ReadingConfig.PREF_GESTURES,
                com.winlator.cmod.reading.ReadingConfig.EXTRA_GESTURES, enabled);
    }

    /** A switch in the sidebar is for this game; without a shortcut it is the app's. */
    private void setReadingSwitch(String preference, String extra, boolean enabled) {
        if (shortcut != null) {
            shortcut.putExtra(extra, enabled ? "1" : "0");
            shortcut.saveData();
        }
        else preferences.edit().putBoolean(preference, enabled).apply();
        applyReadingControls();
    }

    public void takeScreenshot() {
        com.winlator.cmod.core.Screenshot.take(this, xServerView, shortcut != null ? shortcut.name : null, isGameLetterboxed());
    }

    /** The game covers only a part of the screen (bars around it), and viewTransformation says which. */
    private boolean isGameLetterboxed() {
        return getSidebarDisplayMode() == 0 && xServerView != null && xServerView.getFitRect() == null;
    }

    /** "Direct touch": the game is clicked where the finger lands instead of moving a cursor. */
    public boolean isSidebarDirectTouch() {
        return simulateTouchScreen;
    }

    public void setSidebarDirectTouch(boolean enabled) {
        simulateTouchScreen = enabled;
        if (touchpadView != null) touchpadView.setSimTouchScreen(enabled);
        applyCursorVisibility();
        if (shortcut != null) {
            shortcut.putExtra("simTouchScreen", enabled ? "1" : "0");
            shortcut.saveData();
        }
    }

    private boolean applyDisplayMode(int mode) {
        if (xServerView == null || mode < 0 || mode > 3
                || (mode >= 2 && !isSidebarSoftStretchSupported())) return false;
        boolean newSoft = mode == 2;
        boolean wasInteger = xServerView.isIntegerScaling();
        boolean newInteger = mode == 3;
        if (xServerView instanceof VulkanRendererControls)
            ((VulkanRendererControls) xServerView).setStretchMode(newInteger ? 2 : newSoft ? 1 : 0);
        softStretchEnabled = newSoft;
        boolean fullscreen = mode == 1 || mode == 2;
        boolean fullscreenChanged = xServerView.isFullscreen() != fullscreen;
        if (fullscreenChanged) xServerView.toggleFullscreen();
        if ((fullscreenChanged || wasInteger != newInteger) && touchpadView != null)
            touchpadView.toggleFullscreen();
        View softButton = findViewById(R.id.BTItemSoftStretch);
        if (softButton != null) softButton.setSelected(newSoft);
        return true;
    }

    private int activeSidebarItemId = R.id.BTItemFPS;
    private int activeSidebarPanelId = R.id.LLSubFPS;

    private final int[] sidebarPanelIds = {
        R.id.LLSubInput,
        R.id.LLSubMouse,
        R.id.LLSubFPS,
        R.id.LLSubGraphics,
        R.id.LLSubScreen,
        R.id.LLSubTaskManager
    };

    private final int[] sidebarItemIds = {
        R.id.BTItemInput,
        R.id.BTItemMouse,
        R.id.BTItemFPS,
        R.id.BTItemGraphics,
        R.id.BTItemScreen,
        R.id.BTItemTaskManager
    };

    private void hideAllSidebarPanels() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        for (int panelId : sidebarPanelIds) {
            View panel = findViewById(panelId);
            if (panel != null) panel.setVisibility(View.GONE);
        }
    }

    private void setSidebarActiveItem(int activeId) {
        float density = getResources().getDisplayMetrics().density;
        for (int itemId : sidebarItemIds) {
            View item = findViewById(itemId);
            if (item == null) continue;
            if (itemId == activeId) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(Color.parseColor("#0F2D42"));
                background.setStroke((int) (1.1f * density), Color.parseColor("#0288D1"));
                background.setCornerRadius(density * 15);
                item.setBackground(background);
                item.animate().scaleX(1.025f).scaleY(1.025f).setDuration(105).start();
            } else {
                TypedValue outValue = new TypedValue();
                getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
                item.setBackgroundResource(outValue.resourceId);
                item.animate().scaleX(1.0f).scaleY(1.0f).setDuration(90).start();
            }
        }
    }

    private void openSidebarPanel(int parentId, int subId) {
        hideAllSidebarPanels();
        View sub = findViewById(subId);
        if (sub != null) {
            sub.setVisibility(View.VISIBLE);
            if (modernSidebar != null) {
                // The old sidebar is only a binding tree under Compose. Avoid
                // invisible animations and drawing invalidations on its panels.
                sub.animate().cancel();
                sub.setAlpha(1.0f);
                sub.setTranslationX(0.0f);
            } else {
                float density = getResources().getDisplayMetrics().density;
                sub.setAlpha(0.0f);
                sub.setTranslationX(-8.0f * density);
                sub.animate().alpha(1.0f).translationX(0.0f).setDuration(130).start();
            }
        }
        // This updates hidden old rail buttons; Compose owns its own rail.
        if (modernSidebar == null) setSidebarActiveItem(parentId);
        if (parentId != R.id.BTItemMouse && parentId != R.id.BTItemPause) {
            activeSidebarItemId = parentId;
            activeSidebarPanelId = subId;
        }
    }

    private void toggleOnClick(int parentId, int subId) {
        View parent = findViewById(parentId);
        View sub = findViewById(subId);
        if (parent != null && sub != null) {
            parent.setOnClickListener(v -> openSidebarPanel(parentId, subId));
        }
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items) {
        return createSidebarSpinnerAdapter(items, null);
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items, int[] labels) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Nullable
            @Override
            public String getItem(int position) {
                return labels != null && labels[position] != 0
                        ? getString(labels[position]) : super.getItem(position);
            }

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setTextSize(14);
                view.setSingleLine(true);
                return view;
            }

            @Override
            public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setBackgroundColor(Color.parseColor("#0E2231"));
                view.setTextSize(14);
                return view;
            }
        };
    }

    public void refreshSidebarControls() {
        if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
    }

    private void setupSidebarHudControls() {
        Switch       swHudMaster     = findViewById(R.id.SWHudMaster);
        Spinner      spHudStyle      = findViewById(R.id.SPHudStyle);
        LinearLayout llHudStyleRow   = findViewById(R.id.LLHudStyleRow);
        LinearLayout llModernOptions = findViewById(R.id.LLModernHudOptions);
        CheckBox     cbFps           = findViewById(R.id.CBHudFps);
        CheckBox     cbGpu           = findViewById(R.id.CBHudGpu);
        CheckBox     cbCpuRam        = findViewById(R.id.CBHudCpuRam);
        CheckBox     cbRam           = findViewById(R.id.CBHudRam);
        CheckBox     cbBattTemp      = findViewById(R.id.CBHudBattTemp);
        CheckBox     cbRenderer      = findViewById(R.id.CBHudRenderer);
        SeekBar      sbScale         = findViewById(R.id.SBHudScale);
        SeekBar      sbAlpha         = findViewById(R.id.SBHudAlpha);
        View         btResetHud      = findViewById(R.id.BTResetHud);

        int currentMode = getHudMode();
        boolean hudOn = currentMode != 0;
        // An off HUD has no selected style yet; the first activation uses Modern.
        boolean isModern = currentMode != 1;

        if (spHudStyle != null) {
            ArrayAdapter<String> styleAdapter = createSidebarSpinnerAdapter(new String[]{"Classic", "Modern"}, new int[]{R.string.ui_classic, R.string.ui_modern});
            styleAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spHudStyle.setAdapter(styleAdapter);
            spHudStyle.setSelection(isModern ? 1 : 0, false);
        }
        if (llHudStyleRow  != null) llHudStyleRow.setVisibility(hudOn ? View.VISIBLE : View.GONE);
        if (llModernOptions != null) llModernOptions.setVisibility(hudOn && isModern ? View.VISIBLE : View.GONE);

        if (modernHud != null) {
            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
        }
        if (sbScale != null) sbScale.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudScale(1f + (v - 50f) / 50f, isFinal);
        });
        if (sbAlpha != null) sbAlpha.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudAlpha(v / 100f, isFinal);
        });
        if (btResetHud != null) btResetHud.setOnClickListener(v -> {
            if (swHudMaster != null && swHudMaster.isChecked() && spHudStyle != null && spHudStyle.getSelectedItemPosition() == 1) {
                if (modernHud != null) {
                    modernHud.forceReset();
                    syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                }
            }
        });

        if (swHudMaster != null) {
            swHudMaster.setChecked(hudOn);
            swHudMaster.setOnCheckedChangeListener((btn, checked) -> {
                int style = resolveSelectedStyle(spHudStyle);
                if (checked) {
                    enableHudLazily(style);
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.VISIBLE);
                    if (llModernOptions != null)
                        llModernOptions.setVisibility(style == 2 ? View.VISIBLE : View.GONE);
                    if (style == 2 && modernHud != null) {
                        syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                    }
                    saveHudModeToContainer(style);
                } else {
                    if (classicHud != null) classicHud.disableByUser();
                    if (modernHud  != null) modernHud.disableByUser();
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.GONE);
                    if (llModernOptions != null) llModernOptions.setVisibility(View.GONE);
                    saveHudModeToContainer(0);
                }
            });
        }

        if (spHudStyle != null) {
            spHudStyle.post(() -> spHudStyle.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        if (swHudMaster == null || !swHudMaster.isChecked()) return;
                        int newStyle = (pos == 1) ? 2 : 1;
                        if (classicHud != null) classicHud.disableByUser(false);
                        if (modernHud  != null) modernHud.disableByUser(false);
                        enableHudLazily(newStyle);
                        if (llModernOptions != null)
                            llModernOptions.setVisibility(newStyle == 2 ? View.VISIBLE : View.GONE);
                        if (newStyle == 2 && modernHud != null) {
                            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                        }
                        saveHudModeToContainer(newStyle);
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                }
            ));
        }
    }

    private void syncModernHudSidebarUI(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
                                        CheckBox cbRam, CheckBox cbBattTemp,
                                        CheckBox cbRenderer, SeekBar sbScale, SeekBar sbAlpha) {
        if (modernHud == null) return;
        // Detach legacy listeners before reflecting preferences into the controls.
        for (CheckBox box : new CheckBox[]{cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer}) {
            if (box != null) box.setOnCheckedChangeListener(null);
        }
        modernHud.syncCheckboxes(cbFps, cbGpu, cbCpuRam, cbBattTemp, cbRenderer, cbRam);
        bindModernHudCheckboxes(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer);
        if (sbScale != null) sbScale.setValue((modernHud.getHudScale() - 1f) * 50f + 50f);
        if (sbAlpha != null) sbAlpha.setValue(modernHud.getHudAlpha() * 100f);
    }

    private void switchHudOff(String where, Throwable error) {
        WinlatorHUD.report(where, error);
        if (modernHud != null) modernHud.disableByUser(false);
        if (classicHud != null) classicHud.disableByUser(false);
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View)
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setHudMode(0);
    }

    private void enableHudLazily(int style) {
        try {
            showHud(style);
        } catch (Throwable e) { switchHudOff("switching on", e); }
    }

    private void showHud(int style) {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        if (rootView == null || xServerView == null) return;
        final XServerRendererView renderer = xServerView;

        boolean rendererAlreadyActive = (activeRendererWindowId != -1);
        if (style == 2) {
            if (modernHud == null) {
                modernHud = new WinlatorHUD(this);
                modernHud.setSetup(hudSetup());
                modernHud.setVisibility(View.GONE);
                rootView.addView(modernHud);
                if (rendererAlreadyActive) {

                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);

                    final String name = lastRendererName;
                    modernHud.onRendererDetected(name);
                }
            }
            renderer.setFrameRating(modernHud);
            modernHud.enableByUser();
        } else {
            if (classicHud == null) {
                classicHud = new FrameRating(this, graphicsDriverConfig);
                classicHud.setVisibility(View.GONE);
                rootView.addView(classicHud);
                if (rendererAlreadyActive) {
                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);
                    runOnUiThread(() -> classicHud.update());
                }
            }
            renderer.setFrameRating(classicHud);
            classicHud.enableByUser();
        }
    }

    private void bindModernHudCheckboxes(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
            CheckBox cbRam, CheckBox cbBattTemp, CheckBox cbRenderer) {
        if (modernHud == null) return;
        if (cbFps      != null) cbFps.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(0, v));
        if (cbGpu      != null) cbGpu.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(2, v));
        if (cbCpuRam   != null) cbCpuRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(3, v));
        if (cbRam      != null) cbRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(7, v));
        if (cbBattTemp != null) cbBattTemp.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(4, v));
        if (cbRenderer != null) cbRenderer.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(6, v));
    }

    private int resolveSelectedStyle(Spinner spHudStyle) {
        if (spHudStyle == null) return 2;
        return spHudStyle.getSelectedItemPosition() == 1 ? 2 : 1;
    }

    private void saveHudModeToContainer(int mode) {
        if (container == null) return;
        container.putExtra("hudMode", String.valueOf(mode));
        container.setShowFPS(mode != 0);
        container.saveData();
        if (shortcut != null) {
            shortcut.putExtra("hudMode", String.valueOf(mode));
            shortcut.saveData();
        }
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setHudMode(mode);
        }
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).setShowFPS(mode != 0);
        }
    }

    private String getGraphicsPreference(String key) {
        String fallback = container != null ? container.getExtra(key) : "";
        return shortcut != null ? shortcut.getExtra(key, fallback) : fallback;
    }

    private void saveSidebarFrameGeneration(boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void saveSidebarFrameGenerationEngine(String engine, boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGenEngine", engine);
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGenEngine", engine);
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void awaitSidebarFrameGeneration(VulkanRendererControls renderer,
            java.util.function.Consumer<Boolean> completion) {
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final long deadline = android.os.SystemClock.uptimeMillis() + 5000L;
        handler.post(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed() || xServerView != renderer) return;
                boolean pending = renderer instanceof com.winlator.cmod.widget.NativeX11View &&
                    ((com.winlator.cmod.widget.NativeX11View) renderer).isFrameGenerationTransitionPending();
                if (!pending) completion.accept(true);
                else if (android.os.SystemClock.uptimeMillis() >= deadline) completion.accept(false);
                else handler.postDelayed(this, 50L);
            }
        });
    }

    private void switchSidebarFrameGeneration(VulkanRendererControls renderer, String next,
            java.util.function.Consumer<Boolean> completion) {
        final String previous = renderer.getFrameGenerationEngine();
        final boolean wasEnabled = renderer.isFrameGenerationRequested() ||
            renderer.isFrameGenerationEnabled();
        if (next.equals(previous)) {
            completion.accept(true);
            return;
        }
        // An inactive LSFG selection is allowed without shaders, just like the editor.
        if (wasEnabled && "lsfg".equals(next) &&
                LosslessScaling.getStatus(this, true) != LosslessScaling.STATUS_OK) {
            completion.accept(false);
            return;
        }

        // The old engine must be fully disabled before changing its ID. The
        // native X11 worker drains GPU submissions before acknowledging this.
        if (!renderer.setFrameGenerationEnabled(false)) {
            completion.accept(false);
            return;
        }
        awaitSidebarFrameGeneration(renderer, stopped -> {
            if (!stopped || renderer.isFrameGenerationEnabled()) {
                renderer.setFrameGenerationEnabled(false);
                completion.accept(false);
                return;
            }
            renderer.setFrameGenerationEngine(next);
            if (!next.equals(renderer.getFrameGenerationEngine())) {
                if (wasEnabled) renderer.setFrameGenerationEnabled(true);
                completion.accept(false);
                return;
            }
            if (!wasEnabled) {
                completion.accept(true);
                return;
            }
            boolean requested = renderer.setFrameGenerationEnabled(true);
            awaitSidebarFrameGeneration(renderer, applied -> {
                if (requested && applied && renderer.isFrameGenerationEnabled()) {
                    completion.accept(true);
                    return;
                }
                // Roll back only after the failed/new engine has drained.
                renderer.setFrameGenerationEnabled(false);
                awaitSidebarFrameGeneration(renderer, drained -> {
                    if (!drained || renderer.isFrameGenerationEnabled()) {
                        completion.accept(false);
                        return;
                    }
                    renderer.setFrameGenerationEngine(previous);
                    if (previous.equals(renderer.getFrameGenerationEngine()))
                        renderer.setFrameGenerationEnabled(true);
                    awaitSidebarFrameGeneration(renderer, restored -> {
                        if (!restored || !renderer.isFrameGenerationEnabled())
                            renderer.setFrameGenerationEnabled(false);
                        completion.accept(false);
                    });
                });
            });
        });
    }

    private void saveSidebarFrameGenerationSettings(int multiplier, int targetRate, int flowScale) {
        String[][] values = {
            {"frameGenMultiplier", String.valueOf(multiplier)},
            {"frameGenTargetRate", String.valueOf(targetRate)},
            {"frameGenFlowScale", String.valueOf(flowScale)}
        };
        if (shortcut != null) {
            for (String[] value : values) shortcut.putExtra(value[0], value[1]);
            shortcut.saveData();
        } else if (container != null) {
            for (String[] value : values) container.putExtra(value[0], value[1]);
            container.saveData();
        }
    }

    private void saveSidebarGraphicsState() {
        if (!graphicsControlsReady || container == null) return;
        Switch enabled = findViewById(R.id.SWEnableFSR);
        Spinner upscaler = findViewById(R.id.SPUpscalerMode);
        Spinner postFx = findViewById(R.id.SPPostFXMode);
        Spinner fps = findViewById(R.id.SPNativeFPS);
        SeekBar sharpness = findViewById(R.id.SBSharpness);
        if (enabled == null || upscaler == null || postFx == null || sharpness == null) return;
        String[][] values = {
            {"graphicsFilterMode", enabled.isChecked()
                ? String.valueOf(Math.max(0, upscaler.getSelectedItemPosition()) + 2) : "0"},
            {"graphicsPostFXMode", String.valueOf(Math.max(0, postFx.getSelectedItemPosition()))},
            {"graphicsSharpness", String.valueOf(sharpness.getValue())},
            {"graphicsColorMode", "0"}
        };
        // The modern FPS control owns nativeFpsLimit. Its replacement spinner
        // is absent, so do not create an "Off" override of the container preset.
        if (fps != null) {
            String preset = String.valueOf(Math.max(0, fps.getSelectedItemPosition()));
            if (shortcut != null) shortcut.putExtra("graphicsFpsPreset", preset);
            else container.putExtra("graphicsFpsPreset", preset);
        }
        for (String[] value : values) {
            if (shortcut != null) shortcut.putExtra(value[0], value[1]);
            else container.putExtra(value[0], value[1]);
        }
        if (shortcut != null) shortcut.saveData();
        else container.saveData();
    }

    private boolean supportsVulkanRendererEffects() {
        return xServerView instanceof VulkanRendererControls && (!(xServerView instanceof com.winlator.cmod.widget.NativeX11View)
                || ((com.winlator.cmod.widget.NativeX11View) xServerView).isVulkanBackend());
    }

    private void setupSidebarGraphicsControls() {
        final boolean isVulkanRenderer = supportsVulkanRendererEffects();

        View reshadePanel = findViewById(R.id.LLSubReshade);
        View postFxDivider = findViewById(R.id.VPostFXDivider);
        View postFxOptions = findViewById(R.id.LLPostFXOptions);

        if (reshadePanel != null) {
            reshadePanel.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxDivider != null) {
            postFxDivider.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxOptions != null) {
            postFxOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }

        final XServerRendererView renderer = xServerView;
        final VulkanRendererControls vkRenderer = renderer instanceof VulkanRendererControls ? (VulkanRendererControls) renderer : null;
        final XServerView nativeRenderer = renderer instanceof XServerView ? (XServerView) renderer : null;

        Spinner spNativeFPS        = findViewById(R.id.SPNativeFPS);
        View    llStandardOptions  = findViewById(R.id.LLStandardOptions);
        Switch  swEnableFSR        = findViewById(R.id.SWEnableFSR);
        Spinner spUpscalerMode     = findViewById(R.id.SPUpscalerMode);
        View    lblSharpnessHeader = findViewById(R.id.LBLSharpnessHeader);
        SeekBar sbSharpness        = findViewById(R.id.SBSharpness);
        Spinner spPostFXMode       = findViewById(R.id.SPPostFXMode);
        Spinner spColorMode        = findViewById(R.id.SPColorMode);
        View    btSaveGraphicsPreset = findViewById(R.id.BTSaveGraphicsPreset);
        View    llFrameGenOptions  = findViewById(R.id.LLFrameGenOptions);
        Switch  swEnableFrameGen   = findViewById(R.id.SWEnableFrameGen);
        Spinner spFrameGenEngine = findViewById(R.id.SPFrameGenEngine);
        final boolean[] switchingFrameGen = {false};
        if (swEnableFrameGen != null && vkRenderer != null) {
            swEnableFrameGen.setTag(null);
            swEnableFrameGen.setText("wfg".equals(vkRenderer.getFrameGenerationEngine())
                ? "WFG Frame Generation" : getString(R.string.sidebar_lsfg_frame_generation));
        }
        View    llFrameGenSettings = findViewById(R.id.LLFrameGenSettings);
        View    llFrameGenMultiplierSettings = findViewById(R.id.LLFrameGenMultiplierSettings);
        Spinner spFrameGenMode = findViewById(R.id.SPFrameGenMode);
        Spinner spFrameGenMultiplier = findViewById(R.id.SPFrameGenMultiplier);
        Spinner spFrameGenQuality = findViewById(R.id.SPFrameGenQuality);

        if (llFrameGenOptions != null)
            llFrameGenOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (spColorMode    != null) spColorMode.setVisibility(View.GONE);
        if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (btSaveGraphicsPreset != null) btSaveGraphicsPreset.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (nativeRenderer != null) {
            if (swEnableFSR        != null) swEnableFSR.setVisibility(View.GONE);
            if (spUpscalerMode     != null) spUpscalerMode.setVisibility(View.GONE);
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(View.GONE);
            if (sbSharpness        != null) sbSharpness.setVisibility(View.GONE);
            if (spPostFXMode       != null) spPostFXMode.setVisibility(View.GONE);
        }

        final int[]    fpsValues = {0, 30, 60, 90, 120};
        final String[] fpsLabels = {getString(R.string.ui_off), "30 FPS", "60 FPS", "90 FPS", "120 FPS"};
        final int[] frameGenTargetValues = {-1, 0, 60, 90, 120, 144, 165};
        final String[] frameGenModeLabels = {
            getString(R.string.sidebar_automatic_display), getString(R.string.ui_fixed_multiplier), getString(R.string.sidebar_adaptive_1_d_fps, 60),
            getString(R.string.sidebar_adaptive_1_d_fps, 90), getString(R.string.sidebar_adaptive_1_d_fps, 120), getString(R.string.sidebar_adaptive_1_d_fps, 144),
            getString(R.string.sidebar_adaptive_1_d_fps, 165)
        };
        final int[] frameGenMultiplierValues = {2, 3, 4};
        final String[] frameGenMultiplierLabels = {"2x", "3x", "4x"};
        final int[] frameGenQualityValues = {40, 50, 70, 100};
        final String[] frameGenQualityLabels = {
            getString(R.string.ui_ultra_performance), getString(R.string.performance), getString(R.string.profile_balanced), getString(R.string.ui_quality)
        };

        if (spNativeFPS != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(fpsLabels, new int[]{R.string.ui_off, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spNativeFPS.setAdapter(a);
            String savedFps = getGraphicsPreference("graphicsFpsPreset");
            int savedFpsPos = safeParseInt(savedFps);
            if (savedFpsPos < 0 || savedFpsPos >= fpsLabels.length) savedFpsPos = 0;
            spNativeFPS.setSelection(savedFpsPos);
            int initialFpsLimit = savedFpsPos < fpsValues.length ? fpsValues[savedFpsPos] : 0;
            if (vkRenderer != null) vkRenderer.setFpsLimit(initialFpsLimit);
            if (nativeRenderer != null) nativeRenderer.setFpsLimit(initialFpsLimit);
            spNativeFPS.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
                    if (llFrameGenOptions != null)
                        llFrameGenOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
                    int fpsLimit = pos < fpsValues.length ? fpsValues[pos] : 0;
                    if (vkRenderer != null) vkRenderer.setFpsLimit(fpsLimit);
                    if (nativeRenderer != null) nativeRenderer.setFpsLimit(fpsLimit);
                    saveSidebarGraphicsState();
                    if (!isVulkanRenderer && container != null) {
                        if (shortcut != null) {
                            shortcut.putExtra("graphicsFpsPreset", String.valueOf(pos)); shortcut.saveData();
                        } else {
                            container.putExtra("graphicsFpsPreset", String.valueOf(pos)); container.saveData();
                        }
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        if (btSaveGraphicsPreset != null) {
            btSaveGraphicsPreset.setOnClickListener(v -> {
                if (container == null) return;
                container.putExtra("graphicsFpsPreset",
                    String.valueOf(spNativeFPS != null ? spNativeFPS.getSelectedItemPosition() : 0));
                if (vkRenderer != null) {
                    container.putExtra("graphicsFilterMode",
                        String.valueOf(swEnableFSR != null && swEnableFSR.isChecked()
                            ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2) : 0));
                    container.putExtra("graphicsSharpness",
                        String.valueOf(sbSharpness != null ? sbSharpness.getValue() : 50f));
                    container.putExtra("graphicsPostFXMode",
                        String.valueOf(spPostFXMode != null ? spPostFXMode.getSelectedItemPosition() : 0));
                    container.putExtra("graphicsColorMode", "0");
                    int modePos = spFrameGenMode != null
                        ? spFrameGenMode.getSelectedItemPosition() : 1;
                    int multiplierPos = spFrameGenMultiplier != null
                        ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
                    int qualityPos = spFrameGenQuality != null
                        ? spFrameGenQuality.getSelectedItemPosition() : 2;
                    modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
                    multiplierPos = Math.max(0,
                        Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
                    qualityPos = Math.max(0,
                        Math.min(frameGenQualityValues.length - 1, qualityPos));
                    String frameGenEnabledValue =
                        vkRenderer.isFrameGenerationRequested() ? "1" : "0";
                    String frameGenMultiplierValue =
                        String.valueOf(frameGenMultiplierValues[multiplierPos]);
                    String frameGenTargetValue =
                        String.valueOf(frameGenTargetValues[modePos]);
                    String frameGenQualityValue =
                        String.valueOf(frameGenQualityValues[qualityPos]);
                    container.putExtra("frameGen", frameGenEnabledValue);
                    container.putExtra("frameGenEngine", vkRenderer.getFrameGenerationEngine());
                    container.putExtra("frameGenMultiplier", frameGenMultiplierValue);
                    container.putExtra("frameGenTargetRate", frameGenTargetValue);
                    container.putExtra("frameGenFlowScale", frameGenQualityValue);
                    if (shortcut != null) {
                        shortcut.putExtra("frameGen", frameGenEnabledValue);
                        shortcut.putExtra("frameGenEngine", vkRenderer.getFrameGenerationEngine());
                        shortcut.putExtra("frameGenMultiplier", frameGenMultiplierValue);
                        shortcut.putExtra("frameGenTargetRate", frameGenTargetValue);
                        shortcut.putExtra("frameGenFlowScale", frameGenQualityValue);
                        shortcut.saveData();
                    }
                }
                container.saveData();
                Toast.makeText(this, getString(R.string.sidebar_preset_saved), Toast.LENGTH_SHORT).show();
            });
        }

        if (vkRenderer == null || !isVulkanRenderer) return;

        if (spFrameGenMode != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenModeLabels, new int[]{R.string.sidebar_automatic_display, R.string.ui_fixed_multiplier, R.string.sidebar_adaptive_60_fps, R.string.sidebar_adaptive_90_fps, R.string.sidebar_adaptive_120_fps, R.string.sidebar_adaptive_144_fps, R.string.sidebar_adaptive_165_fps});
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenMode.setAdapter(adapter);
            int selected = 1;
            int targetRate = vkRenderer.getFrameGenerationTargetRate();
            for (int i = 0; i < frameGenTargetValues.length; i++) {
                if (frameGenTargetValues[i] == targetRate) {
                    selected = i;
                    break;
                }
            }
            spFrameGenMode.setSelection(selected, false);
        }
        if (spFrameGenMultiplier != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenMultiplierLabels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenMultiplier.setAdapter(adapter);
            int multiplier = Math.max(2, Math.min(4,
                vkRenderer.getFrameGenerationMultiplier()));
            spFrameGenMultiplier.setSelection(multiplier - 2, false);
        }
        if (spFrameGenQuality != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenQualityLabels, new int[]{R.string.ui_ultra_performance, R.string.performance, R.string.profile_balanced, R.string.ui_quality});
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenQuality.setAdapter(adapter);
            int flowScale = vkRenderer.getFrameGenerationFlowScale();
            int selected = 2;
            int smallestDistance = Integer.MAX_VALUE;
            for (int i = 0; i < frameGenQualityValues.length; i++) {
                int distance = Math.abs(frameGenQualityValues[i] - flowScale);
                if (distance < smallestDistance) {
                    selected = i;
                    smallestDistance = distance;
                }
            }
            spFrameGenQuality.setSelection(selected, false);
        }

        Runnable updateFrameGenVisibility = () -> {
            boolean enabled = swEnableFrameGen != null && swEnableFrameGen.isChecked();
            if (llFrameGenSettings != null)
                llFrameGenSettings.setVisibility(enabled ? View.VISIBLE : View.GONE);
            int modePos = spFrameGenMode != null
                ? spFrameGenMode.getSelectedItemPosition() : 1;
            boolean fixedMultiplier = modePos >= 0 &&
                frameGenTargetValues[Math.min(modePos, frameGenTargetValues.length - 1)] == 0;
            if (llFrameGenMultiplierSettings != null)
                llFrameGenMultiplierSettings.setVisibility(
                    enabled && fixedMultiplier ? View.VISIBLE : View.GONE);
        };
        Runnable applyFrameGenSettings = () -> {
            if (switchingFrameGen[0] || swEnableFrameGen == null || !swEnableFrameGen.isChecked()) return;
            int modePos = spFrameGenMode != null
                ? spFrameGenMode.getSelectedItemPosition() : 1;
            int multiplierPos = spFrameGenMultiplier != null
                ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
            int qualityPos = spFrameGenQuality != null
                ? spFrameGenQuality.getSelectedItemPosition() : 2;
            modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
            multiplierPos = Math.max(0,
                Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
            qualityPos = Math.max(0,
                Math.min(frameGenQualityValues.length - 1, qualityPos));
            vkRenderer.setFrameGenerationSettings(
                frameGenMultiplierValues[multiplierPos], frameGenTargetValues[modePos],
                frameGenQualityValues[qualityPos]);
        };

        // Opening the sidebar must not overwrite inherited or saved preferences.
        final int[] previousFrameGenSelections = {
            spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1,
            spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1,
            spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1
        };
        Runnable onFrameGenSelectionChanged = () -> {
            int mode = spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1;
            int multiplier = spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1;
            int quality = spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1;
            if (mode == previousFrameGenSelections[0] &&
                multiplier == previousFrameGenSelections[1] &&
                quality == previousFrameGenSelections[2]) return;
            previousFrameGenSelections[0] = mode;
            previousFrameGenSelections[1] = multiplier;
            previousFrameGenSelections[2] = quality;
            if (swEnableFrameGen != null && swEnableFrameGen.isChecked()) {
                applyFrameGenSettings.run();
                saveSidebarFrameGenerationSettings(
                    vkRenderer.getFrameGenerationMultiplier(),
                    vkRenderer.getFrameGenerationTargetRate(),
                    vkRenderer.getFrameGenerationFlowScale());
            }
        };

        if (spFrameGenMode != null) {
            spFrameGenMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    updateFrameGenVisibility.run();
                    onFrameGenSelectionChanged.run();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }
        AdapterView.OnItemSelectedListener applyFrameGenSelection =
            new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    onFrameGenSelectionChanged.run();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            };
        if (spFrameGenMultiplier != null)
            spFrameGenMultiplier.setOnItemSelectedListener(applyFrameGenSelection);
        if (spFrameGenQuality != null)
            spFrameGenQuality.setOnItemSelectedListener(applyFrameGenSelection);

        if (swEnableFrameGen != null) {
            final boolean[] updatingFrameGenSwitch = {false};
            swEnableFrameGen.setOnCheckedChangeListener((button, checked) -> {
                if (updatingFrameGenSwitch[0] || switchingFrameGen[0]) return;
                if (checked && !"wfg".equals(vkRenderer.getFrameGenerationEngine()) && LosslessScaling.getStatus(this, true) !=
                        LosslessScaling.STATUS_OK) {
                    updatingFrameGenSwitch[0] = true;
                    swEnableFrameGen.setChecked(false);
                    updatingFrameGenSwitch[0] = false;
                    updateFrameGenVisibility.run();
                    Toast.makeText(this,
                        "Import a valid Lossless.dll in the container settings first.",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                if (!vkRenderer.setFrameGenerationEnabled(checked)) {
                    updatingFrameGenSwitch[0] = true;
                    swEnableFrameGen.setChecked(false);
                    updatingFrameGenSwitch[0] = false;
                    updateFrameGenVisibility.run();
                    Toast.makeText(this,
                        "Frame generation could not be enabled with the current Vulkan driver or surface.",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                updateFrameGenVisibility.run();
                if (checked) applyFrameGenSettings.run();
                saveSidebarFrameGeneration(checked);
                Log.i("XServerDisplayActivity",
                    vkRenderer.getFrameGenerationEngine() + " runtime toggle: " + (checked ? "enabled" : "disabled"));
            });
            vkRenderer.setOnFrameGenerationStateChangedListener(() -> {
                if (switchingFrameGen[0]) return;
                updatingFrameGenSwitch[0] = true;
                swEnableFrameGen.setChecked(vkRenderer.isFrameGenerationRequested());
                updatingFrameGenSwitch[0] = false;
                updateFrameGenVisibility.run();
                if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
            });
            updatingFrameGenSwitch[0] = true;
            swEnableFrameGen.setChecked(vkRenderer.isFrameGenerationRequested());
            updatingFrameGenSwitch[0] = false;

            if (spFrameGenEngine != null) {
                ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(new String[]{"LSFG", "WFG"});
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spFrameGenEngine.setAdapter(adapter);
                spFrameGenEngine.setSelection("wfg".equals(vkRenderer.getFrameGenerationEngine()) ? 1 : 0, false);
                spFrameGenEngine.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        if (switchingFrameGen[0]) return;
                        String next = pos == 1 ? "wfg" : "lsfg";
                        if (next.equals(vkRenderer.getFrameGenerationEngine())) return;
                        if (vkRenderer.isFrameGenerationRequested() && "lsfg".equals(next) &&
                                LosslessScaling.getStatus(XServerDisplayActivity.this, true) != LosslessScaling.STATUS_OK) {
                            spFrameGenEngine.setSelection(1, false);
                            Toast.makeText(XServerDisplayActivity.this,
                                "Import a valid Lossless.dll in the container settings first.",
                                Toast.LENGTH_LONG).show();
                            return;
                        }
                        switchingFrameGen[0] = true;
                        View[] controls = {spFrameGenEngine, swEnableFrameGen, spFrameGenMode,
                            spFrameGenMultiplier, spFrameGenQuality, btSaveGraphicsPreset};
                        for (View control : controls) if (control != null) control.setEnabled(false);
                        switchSidebarFrameGeneration(vkRenderer, next, success -> {
                            String selected = vkRenderer.getFrameGenerationEngine();
                            boolean requested = vkRenderer.isFrameGenerationRequested();
                            updatingFrameGenSwitch[0] = true;
                            spFrameGenEngine.setSelection("wfg".equals(selected) ? 1 : 0, false);
                            swEnableFrameGen.setText("wfg".equals(selected)
                                ? "WFG Frame Generation" : getString(R.string.sidebar_lsfg_frame_generation));
                            swEnableFrameGen.setChecked(requested);
                            updatingFrameGenSwitch[0] = false;
                            switchingFrameGen[0] = false;
                            for (View control : controls) if (control != null) control.setEnabled(true);
                            updateFrameGenVisibility.run();
                            saveSidebarFrameGenerationEngine(selected, requested);
                            if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                            if (!success) Toast.makeText(XServerDisplayActivity.this,
                                R.string.sidebar_frame_generation_switch_failed, Toast.LENGTH_LONG).show();
                        });
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                });
            }
        }
        updateFrameGenVisibility.run();

        final int baseFilterMode = Math.min(1, shortcut != null ? shortcut.getRendererFilterMode()
                : container != null ? container.getRendererFilterMode() : 0);
        String savedFilter = getGraphicsPreference("graphicsFilterMode");
        int initialFilter = savedFilter.isEmpty()
                ? (shortcut != null ? shortcut.getRendererFilterMode()
                    : container != null ? container.getRendererFilterMode() : 0)
                : safeParseInt(savedFilter);
        boolean fsrOn = initialFilter >= 2 && initialFilter <= 5;
        final String[] upscalerLabels = {"SGSR", "FSR", "Lanczos 2", getString(R.string.ui_color_boost)};
        if (spUpscalerMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(upscalerLabels, new int[]{0, 0, 0, R.string.ui_color_boost});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spUpscalerMode.setAdapter(a);
            spUpscalerMode.setSelection(fsrOn ? initialFilter - 2 : 0, false);
            spUpscalerMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (swEnableFSR != null && swEnableFSR.isChecked())
                        vkRenderer.setFilterMode(pos + 2);
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedSharp = getGraphicsPreference("graphicsSharpness");
        float initSharp = 50f;
        try {
            float value = Float.parseFloat(savedSharp);
            if (Float.isFinite(value)) initSharp = Math.max(0f, Math.min(100f, value));
        } catch (NumberFormatException ignored) {}
        if (sbSharpness != null) {
            sbSharpness.setValue(initSharp);
            vkRenderer.setSharpness(initSharp / 100f);
            sbSharpness.setOnValueChangeListener((sb, v, isFinal) -> {
                vkRenderer.setSharpness(v / 100f);
                if (isFinal) saveSidebarGraphicsState();
            });
        }

        Runnable updateSharpnessVis = () -> {
            boolean upscalerChecked = swEnableFSR != null && swEnableFSR.isChecked();
            boolean dlsOn = spPostFXMode != null && spPostFXMode.getSelectedItemPosition() == 1;
            int vis = (upscalerChecked || dlsOn) ? View.VISIBLE : View.GONE;
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(vis);
            if (sbSharpness        != null) sbSharpness.setVisibility(vis);
        };

        if (swEnableFSR != null) {
            swEnableFSR.setChecked(fsrOn);
            if (spUpscalerMode != null)
                spUpscalerMode.setVisibility(fsrOn ? View.VISIBLE : View.GONE);
            vkRenderer.setFilterMode(fsrOn
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
            swEnableFSR.setOnCheckedChangeListener((btn, checked) -> {
                if (spUpscalerMode != null)
                    spUpscalerMode.setVisibility(checked ? View.VISIBLE : View.GONE);
                vkRenderer.setFilterMode(checked
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
                updateSharpnessVis.run();
                saveSidebarGraphicsState();
            });
        }

        final String[] pfxLabels = {getString(R.string.none), "DLS", "CRT", "HDR", "Natural"};
        if (spPostFXMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(pfxLabels, new int[]{R.string.none, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spPostFXMode.setAdapter(a);

            String savedPFX = getGraphicsPreference("graphicsPostFXMode");
            int initPFX = safeParseInt(savedPFX);
            if (initPFX < 0 || initPFX >= pfxLabels.length) initPFX = 0;

            spPostFXMode.setSelection(initPFX, false);
            vkRenderer.setPostFXMode(initPFX);

            spPostFXMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    vkRenderer.setPostFXMode(pos);
                    updateSharpnessVis.run();
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedPFXInit = getGraphicsPreference("graphicsPostFXMode");
        boolean dlsRestored = safeParseInt(savedPFXInit) == 1;
        int sharpVis = (fsrOn || dlsRestored) ? View.VISIBLE : View.GONE;
        if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(sharpVis);
        if (sbSharpness        != null) sbSharpness.setVisibility(sharpVis);
        graphicsControlsReady = true;

    }

        private void setupSidebarInputControls() {
        if (inputControlsView == null || inputControlsManager == null) return;

        Spinner spInputControlsProfile = findViewById(R.id.SPInputControlsProfile);
        Switch swShowTouchscreenControls = findViewById(R.id.SWShowTouchscreenControls);
        Switch swEnableTimeout = findViewById(R.id.SWEnableTouchscreenTimeout);
        Switch swEnableHaptics = findViewById(R.id.SWEnableTouchscreenHaptics);
        View btInputControlsSettings = findViewById(R.id.BTInputControlsSettings);
        SeekBar sbControlsOpacity = findViewById(R.id.SBControlsOpacity);

        if (spInputControlsProfile == null)
            return;

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            int[] profileLabels = new int[profileItems.size()];
            profileLabels[0] = R.string.sidebar_disabled_profile;
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(profileItems.toArray(new String[0]), profileLabels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spInputControlsProfile.setAdapter(adapter);
            spInputControlsProfile.setSelection(selectedPosition, false);
        };
        loadProfileSpinner.run();

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());
        if (swEnableTimeout != null)
            swEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));
        if (swEnableHaptics != null)
            swEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        if (sbControlsOpacity != null) {
            sbControlsOpacity.setValue(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY) * 100f);
            sbControlsOpacity.setOnValueChangeListener((sb, v, isFinal) -> {
                float opacity = v / 100f;
                if (isFinal) preferences.edit().putFloat("overlay_opacity", opacity).apply();
                inputControlsView.setOverlayOpacity(opacity);
                inputControlsView.invalidate();
            });
        }

        Runnable applySidebarInputControls = () -> {
            if (swShowTouchscreenControls != null) {
                boolean showControls = swShowTouchscreenControls.isChecked();
                inputControlsView.setShowTouchscreenControls(showControls);
                preferences.edit().putBoolean("show_touchscreen_controls_enabled", showControls).apply();
            }

            boolean isTimeoutEnabled = swEnableTimeout != null && swEnableTimeout.isChecked();
            boolean isHapticsEnabled = swEnableHaptics != null && swEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.putInt("selected_profile_index", spInputControlsProfile.getSelectedItemPosition() - 1);
            editor.apply();

            int position = spInputControlsProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
            if (position > 0 && position - 1 < profiles.size()) {
                showInputControls(profiles.get(position - 1));
            } else {
                hideInputControls();
            }

            if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
                startTouchscreenTimeout();
            } else if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
        };

        spInputControlsProfile.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                applySidebarInputControls.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableTimeout != null)
            swEnableTimeout.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableHaptics != null)
            swEnableHaptics.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());

        if (btInputControlsSettings != null) {
            btInputControlsSettings.setOnClickListener(v -> {
                int position = spInputControlsProfile.getSelectedItemPosition();
                Intent intent = new Intent(this, MainActivity.class);
                intent.putExtra("edit_input_controls", true);
                intent.putExtra("selected_profile_id",
                        position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
                editInputControlsCallback = () -> {
                    hideInputControls();
                    inputControlsManager.loadProfiles(true);
                    loadProfileSpinner.run();
                    applySidebarInputControls.run();
                };
                controlsEditorActivityResultLauncher.launch(intent);
            });
        }
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);

        dialog.getWindow().setBackgroundDrawableResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);
        sProfile.setPopupBackgroundResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        int textColor = ContextCompat.getColor(this, isDarkMode ? R.color.white : R.color.black);
        ViewGroup dialogViewGroup = (ViewGroup) dialog.getWindow().getDecorView().findViewById(android.R.id.content);
        setTextColorForDialog(dialogViewGroup, textColor);

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileItems));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        final CheckBox cbEnableTimeout = dialog.findViewById(R.id.CBEnableTimeout);
        cbEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));

        final CheckBox cbEnableHaptics = dialog.findViewById(R.id.CBEnableHaptics);
        cbEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        final Runnable updateProfile = () -> {
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            } else
                hideInputControls();
        };

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("edit_input_controls", true);
            intent.putExtra("selected_profile_id",
                    position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
            editInputControlsCallback = () -> {
                hideInputControls();
                inputControlsManager.loadProfiles(true);
                loadProfileSpinner.run();
                updateProfile.run();
            };
            controlsEditorActivityResultLauncher.launch(intent);
        });

        dialog.setOnConfirmCallback(() -> {
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            boolean isTimeoutEnabled = cbEnableTimeout.isChecked();
            boolean isHapticsEnabled = cbEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.apply();

            if (isTimeoutEnabled) {
                startTouchscreenTimeout();
            } else {
                touchpadView.setOnTouchListener(null);
            }
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            } else
                hideInputControls();
            updateProfile.run();
        });

        dialog.setOnCancelCallback(updateProfile::run);

        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    private void simulateConfirmInputControlsDialog() {

        boolean isShowTouchscreenControls = preferences.getBoolean("show_touchscreen_controls_enabled", false);

        inputControlsView.setShowTouchscreenControls(isShowTouchscreenControls);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        boolean isHapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", false);

        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
        editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
        editor.apply();

        int selectedProfileIndex = preferences.getInt("selected_profile_index", -1);

        if (selectedProfileIndex >= 0 && selectedProfileIndex < inputControlsManager.getProfiles().size()) {

            ControlsProfile profile = inputControlsManager.getProfiles().get(selectedProfileIndex);
            showInputControls(profile);
        } else {

            hideInputControls();
        }

        if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
            startTouchscreenTimeout();
        } else {
            touchpadView.setOnTouchListener(null);
        }

        Log.d("XServerDisplayActivity", "Input controls simulated confirmation executed.");
    }

    private void startTouchscreenTimeout() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
            Log.d("XServerDisplayActivity", "Touchscreen auto-hide disabled; controls remain visible.");
            if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            return;
        }

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);

        if (isTimeoutEnabled) {
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            Log.d("XServerDisplayActivity", "Timeout is enabled, setting up timeout logic.");

            touchpadView.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (inputControlsView != null && inputControlsView.getProfile() != null) {
                        inputControlsView.setVisibility(View.VISIBLE);
                    }

                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                    timeoutHandler.postDelayed(hideControlsRunnable, 5000);
                }

                return false;
            });

            timeoutHandler.postDelayed(hideControlsRunnable, 5000);
        } else {
            Log.d("XServerDisplayActivity", "Timeout is disabled, controls will stay visible.");

            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            timeoutHandler.removeCallbacks(hideControlsRunnable);
            touchpadView.setOnTouchListener(null);
        }
    }

    private void showInputControls(ControlsProfile profile) {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setProfile(profile);
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.requestFocus();

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    private void hideInputControls() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.GONE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    public String getHudGraphicsFallback() {
        String backend = getActiveRendererName();
        if ("DisplayX".equals(backend) || "DisplayX+".equals(backend)) return backend;
        return "freedreno".equalsIgnoreCase(graphicsDriver) ? "freedreno" : backend;
    }

    private String openGlLibraryPath;

    private String getSelectedOpenGLDriver() {
        return "freedreno".equalsIgnoreCase(graphicsDriver) ? "freedreno" : "zink";
    }

    private void extractOpenGLDriver(File rootDir) {
        String selectedDriver = getSelectedOpenGLDriver();
        String version = shortcut != null ? shortcut.getExtra("freedrenoVersion", container.getExtra("freedrenoVersion", "Bundled"))
                : container.getExtra("freedrenoVersion", "Bundled");
        try {
            File directory = new com.winlator.cmod.contents.OpenGLDriverManager(this).resolve(selectedDriver, version);
            openGlLibraryPath = directory.getAbsolutePath() + ":" + imageFs.getLibDir() + ":/system/lib64";
            envVars.put("LD_LIBRARY_PATH", openGlLibraryPath);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot load selected OpenGL driver: " + error.getMessage(), error);
        }
    }

    private void applyOpenGLDriverEnvVars() {
        boolean freedreno = "freedreno".equals(getSelectedOpenGLDriver());

        envVars.remove("GALLIUM_DRIVER");
        if (openGlLibraryPath != null) envVars.put("LD_LIBRARY_PATH", openGlLibraryPath);
        envVars.put("MESA_LOADER_DRIVER_OVERRIDE", freedreno ? "kgsl" : "zink");

        if (freedreno) {
            envVars.remove("ZINK_DESCRIPTORS");
            envVars.remove("ZINK_DEBUG");
            envVars.remove("ZINK_INLINE_UNIFORMS");
            if (!envVars.has("FD_MESA_DEBUG")) envVars.put("FD_MESA_DEBUG", "hiprio,sysmem");
            if (!envVars.has("vblank_mode")) envVars.put("vblank_mode", "0");
        } else {
            if (!envVars.has("ZINK_DESCRIPTORS")) envVars.put("ZINK_DESCRIPTORS", "lazy");
            if (!envVars.has("ZINK_DEBUG")) envVars.put("ZINK_DEBUG", "compact");
        }
    }

    private void extractGraphicsDriverFiles() {
        String adrenoToolsDriverId = graphicsDriverConfig.get("version");

        Log.d("GraphicsDriverExtraction", "Adrenotools DriverID: " + adrenoToolsDriverId);

        File rootDir = imageFs.getRootDir();

        if (dxwrapper.contains("dxvk")) {
            DXVKConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
            String version = dxwrapperConfig.get("version");
            if (version.equals("1.11.1-sarek")) {
                Log.d("GraphicsDriverExtraction", "Disabling Wrapper PATCH_OPCONSTCOMP SPIR-V pass");
                envVars.put("WRAPPER_NO_PATCH_OPCONSTCOMP", "1");
            }
        } else {
            WineD3DConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
        }

        boolean useDRI3 = preferences.getBoolean("use_dri3", true);
        if (!useDRI3) {
            envVars.put("MESA_VK_WSI_DEBUG", "sw");
        }

        envVars.put("VK_ICD_FILENAMES", imageFs.getShareDir() + "/vulkan/icd.d/wrapper_icd.aarch64.json");

        // Refresh existing containers that may have received the CI-repacked
        // Gamescope wrapper instead of the repository's common wrapper asset.
        File graphicsRuntimeMarker = new File(rootDir,
                "usr/lib/.winlator-graphics-runtime-c7474f7e-25b50a11-v6-displayx-09585d59");
        if (firstTimeBoot || !graphicsRuntimeMarker.isFile()) {
            Log.d("XServerDisplayActivity", "Installing paired Pipetto wrapper and common graphics runtime");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/wrapper" + ".tzst",
                    rootDir);
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "layers" + ".tzst", rootDir);
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/extra_libs" + ".tzst",
                    rootDir);
            FileUtils.writeString(graphicsRuntimeMarker,
                    "wrapper=c7474f7e;extra_libs=25b50a11;layers=9d57736d;opengl=split-v1;displayx=09585d59a463d2cea86837a95551fd02ee3c6e3ed3c64d9f7cae1d7bee57c75a");
        }

        extractOpenGLDriver(rootDir);

        AdrenotoolsManager drivers = new AdrenotoolsManager(this);
        String actualVersion = "";
        if (!drivers.ensureDriverLibrary(adrenoToolsDriverId).isEmpty()) {
            actualVersion = GPUInformation.getVulkanVersion(adrenoToolsDriverId, this);
            if (!actualVersion.isEmpty() && !"Unknown".equals(actualVersion)) {
                drivers.setDriverById(envVars, imageFs, adrenoToolsDriverId);
            }
        }
        if (actualVersion.isEmpty() || "Unknown".equals(actualVersion)) {
            if (!"System".equalsIgnoreCase(adrenoToolsDriverId)) {
                Log.w("GraphicsDriverExtraction", "Using system Vulkan because driver is unavailable: " + adrenoToolsDriverId);
            }
            actualVersion = GPUInformation.getVulkanVersion("System", this);
        }
        String vulkanVersion = graphicsDriverConfig.get("vulkanVersion");
        String[] versionParts = actualVersion.split("\\.", -1);
        envVars.put("WRAPPER_VK_VERSION", vulkanVersion + "." + (versionParts.length == 3 ? versionParts[2] : "0"));

        String blacklistedExtensions = graphicsDriverConfig.get("blacklistedExtensions");
        envVars.put("WRAPPER_EXTENSION_BLACKLIST", blacklistedExtensions);

        String gpuName = graphicsDriverConfig.get("gpuName");
        String dxvkVersion = dxwrapperConfig.get("version");
        if (!gpuName.equals("Device") && !dxvkVersion.equals("1.11.1-sarek")) {
            envVars.put("WRAPPER_DEVICE_NAME", gpuName);
            envVars.put("WRAPPER_DEVICE_ID", WineD3DConfigDialog.getDeviceIdFromGPUName(this, gpuName));
            envVars.put("WRAPPER_VENDOR_ID", WineD3DConfigDialog.getVendorIdFromGPUName(this, gpuName));
        }

        String maxDeviceMemory = graphicsDriverConfig.get("maxDeviceMemory");
        if (maxDeviceMemory != null && Integer.parseInt(maxDeviceMemory) > 0)
            envVars.put("WRAPPER_VMEM_MAX_SIZE", maxDeviceMemory);

        String presentMode = graphicsDriverConfig.get("presentMode");
        if (presentMode.contains("immediate")) {
            envVars.put("WRAPPER_MAX_IMAGE_COUNT", "1");
        }
        envVars.put("MESA_VK_WSI_PRESENT_MODE", presentMode);

        String resourceType = graphicsDriverConfig.get("resourceType");
        envVars.put("WRAPPER_RESOURCE_TYPE", resourceType);

        String syncFrame = graphicsDriverConfig.get("syncFrame");
        if (syncFrame.equals("1"))
            envVars.put("MESA_VK_WSI_DEBUG", "forcesync");

        String disablePresentWait = graphicsDriverConfig.get("disablePresentWait");
        envVars.put("WRAPPER_DISABLE_PRESENT_WAIT", disablePresentWait);

        String bcnEmulation = graphicsDriverConfig.get("bcnEmulation");
        String bcnEmulationType = graphicsDriverConfig.get("bcnEmulationType");

        switch (bcnEmulation) {
            case "auto" -> {
                if (bcnEmulationType.equals("compute") && GPUInformation.getVendorID(null, null) != 0x5143) {
                    envVars.put("ENABLE_BCN_COMPUTE", "1");
                    envVars.put("BCN_COMPUTE_AUTO", "1");
                }
                envVars.put("WRAPPER_EMULATE_BCN", "3");
            }
            case "full" -> {
                if (bcnEmulationType.equals("compute") && GPUInformation.getVendorID(null, null) != 0x5143) {
                    envVars.put("ENABLE_BCN_COMPUTE", "1");
                    envVars.put("BCN_COMPUTE_AUTO", "0");
                }
                envVars.put("WRAPPER_EMULATE_BCN", "2");
            }
            case "none" -> envVars.put("WRAPPER_EMULATE_BCN", "0");
            default -> envVars.put("WRAPPER_EMULATE_BCN", "1");
        }

        String bcnEmulationCache = graphicsDriverConfig.get("bcnEmulationCache");
        envVars.put("WRAPPER_USE_BCN_CACHE", bcnEmulationCache);

        if (xServer.getSurfaceFormat() == Drawable.HAL_PIXEL_FORMAT_RGBA_8888) {
            envVars.put("WRAPPER_SURFACE_FORMAT", "rgba8");
        }

        if (!vkbasaltConfig.isEmpty()) {
            envVars.put("ENABLE_VKBASALT", "1");
            envVars.put("VKBASALT_CONFIG", vkbasaltConfig);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        lastInputAt = android.os.SystemClock.elapsedRealtime();
        if (testSession != null && testSession.handleTouch(event)) return true;
        if (isPaused && (drawerLayout == null || !drawerLayout.isDrawerOpen(GravityCompat.START))
                && !com.winlator.cmod.ui.ThemedAlertHost.isShowing()
                && (debugDialog == null || !debugDialog.isShowing())) return true;
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS) lastInputAt = android.os.SystemClock.elapsedRealtime();
        // Android can refuse the capture right after a focus change: try again when the mouse moves.
        if (event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) captureMouse();
        boolean handledByWinHandler = false;
        boolean handledByTouchpadView = false;

        if (winHandler != null) {
            handledByWinHandler = winHandler.onGenericMotionEvent(event);
            if (handledByWinHandler) {

            }
        }

        if (touchpadView != null) {
            handledByTouchpadView = touchpadView.onExternalMouseEvent(event);
            if (handledByTouchpadView) {

            }
        }

        boolean handledBySuper = super.dispatchGenericMotionEvent(event);
        if (!handledBySuper) {

        }

        return handledByWinHandler || handledByTouchpadView || handledBySuper;
    }

    private static final int RECAPTURE_DELAY_MS = 10000;

    static boolean isSidebarKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        if (code == KeyEvent.KEYCODE_HOME) return ExternalController.isControllerKeyEvent(event);
        return code == KeyEvent.KEYCODE_BACK && (event.getFlags() & KeyEvent.FLAG_FALLBACK) == 0
                && ExternalController.isControllerKeyEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        lastInputAt = android.os.SystemClock.elapsedRealtime();
        if (isSidebarKey(event)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                onBackPressed();
            return true;
        }

        // A text box of ours (Type text) gets its own keys.
        if (com.winlator.cmod.ui.ThemedAlertHost.isShowing()) return super.dispatchKeyEvent(event);
        // Volume keys advance and go back while the reading gestures are on; with the sidebar open they set the volume.
        if (readingInput != null && !ExternalController.isControllerKeyEvent(event)
                && (event.getAction() == KeyEvent.ACTION_UP || !drawerLayout.isDrawerOpen(GravityCompat.START))
                && readingInput.onVolumeKey(event)) return true;
        // Text from an on-screen keyboard that has no key events (kana, emoji).
        if (event.getAction() == KeyEvent.ACTION_MULTIPLE && event.getCharacters() != null) {
            com.winlator.cmod.core.TextInput.type(xServer, xServerView, event.getCharacters());
            return true;
        }

        if (inputControlsView != null && inputControlsView.onKeyEvent(event)) return true;
        if (winHandler != null && winHandler.onKeyEvent(event)) return true;
        if (xServer != null && xServer.keyboard.onKeyEvent(event)) return true;
        return !ExternalController.isControllerKeyEvent(event) && super.dispatchKeyEvent(event);
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private static final String TAG = "DXWrapperExtraction";

    private void extractDXWrapperFiles(String dxwrapper) {
        final String[] dlls = { "d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll", "d3d12core.dll",
                "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll", "d3dimm.dll" };

        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");

        if (dxwrapper.contains("dxvk")) {
            Log.d(TAG, "Extracting DXVK wrapper files, version: " + dxwrapper);

            String dxvkWrapper = dxwrapper.split(";")[0];
            String vkd3dWrapper = dxwrapper.split(";")[1];
            String ddrawrapper = dxwrapper.split(";")[2];

            // Our 2.3.1-vn brings its own d3d8, which only fits that build's d3d9.
            if (container.getExtra("dxwrapper").contains("-vn;"))
                restoreOriginalDllFiles(new String[] { "d3d8.dll" });

            ContentProfile dxvkProfile = contentsManager.getProfileByEntryName(dxvkWrapper);
            if (dxvkProfile != null) {
                Log.d(TAG, "Applying user-defined DXVK content profile: " + dxvkWrapper);
                contentsManager.applyContent(dxvkProfile);
            } else {
                Log.d(TAG, "Extracting fallback DXVK .tzst archive: " + dxvkWrapper);
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/" + dxvkWrapper + ".tzst",
                        windowsDir, onExtractFileListener);

                // DXVK 1.x is for GPUs which cannot run DXVK 2; d8vk needs what DXVK 2 needs,
                // and the archives of 1.10.3 and our own build have their own d3d8.
                if (compareVersion(dxvkWrapper, "2.0") >= 0 && compareVersion(dxvkWrapper, "2.4") < 0
                        && !dxvkWrapper.endsWith("-vn")) {
                    Log.d(TAG, "Extracting d8vk as part of DXVK version " + dxvkWrapper);
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "dxwrapper/d8vk-" + DefaultVersion.D8VK + ".tzst", windowsDir, onExtractFileListener);
                }
            }

            if (vkd3dWrapper.contains("None")) {
                Log.d(TAG, "No VKD3D has been selected, restoring original d3d12");
                restoreOriginalDllFiles(new String[] { "d3d12.dll", "d3d12core.dll" });
            } else {
                ContentProfile vkd3dProfile = contentsManager.getProfileByEntryName(vkd3dWrapper);
                if (vkd3dProfile != null) {
                    Log.d(TAG, "Applying user-defined VKD3D content profile: " + vkd3dWrapper);
                    contentsManager.applyContent(vkd3dProfile);
                } else {
                    Log.d(TAG, "Extracting fallback VKD3D .tzst archive: " + vkd3dWrapper);
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "dxwrapper/" + vkd3dWrapper + ".tzst", windowsDir, onExtractFileListener);
                }
            }

            Log.d(TAG, "Extracting nglide wrapper");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/nglide.tzst", windowsDir,
                    onExtractFileListener);

            if ("none".equalsIgnoreCase(ddrawrapper)) {
                Log.d(TAG, "No DDRaw wrapper has been selected, restoring original ddraw files");
                restoreOriginalDllFiles(new String[] { "ddraw.dll", "d3dimm.dll" });
            } else extractDDrawWrapper(ddrawrapper, windowsDir);

            Log.d(TAG, "Finished extraction of DXVK wrapper files, version: " + dxwrapper);
        } else if (dxwrapper.contains("wined3d")) {
            Log.d(TAG, "Restoring original DLL files for wined3d.");
            restoreOriginalDllFiles(dlls);
            String[] parts = dxwrapper.split(";");
            if (parts.length > 1) extractDDrawWrapper(parts[1], windowsDir);
        }
    }

    private void extractDDrawWrapper(String wrapper, File windowsDir) {
        Log.d(TAG, "Extracting ddrawrapper " + wrapper);
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/" + wrapper + ".tzst", windowsDir, onExtractFileListener);
    }

    private static int compareVersion(String varA, String varB) {
        int[] a = parseSemverLoose(varA);
        int[] b = parseSemverLoose(varB);

        if (a[0] != b[0])
            return a[0] - b[0];
        if (a[1] != b[1])
            return a[1] - b[1];
        return a[2] - b[2];
    }

    private static final Pattern SEMVER_LOOSE = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private static int[] parseSemverLoose(String s) {
        if (s == null)
            return new int[] { 0, 0, 0 };

        Matcher m = SEMVER_LOOSE.matcher(s);

        String g1 = null, g2 = null, g3 = null;
        while (m.find()) {
            g1 = m.group(1);
            g2 = m.group(2);
            g3 = m.group(3);
        }

        if (g1 == null || g2 == null) {
            return new int[] { 0, 0, 0 };
        }

        int major = safeParseInt(g1);
        int minor = safeParseInt(g2);
        int patch = safeParseInt(g3);
        return new int[] { major, minor, patch };
    }

    private static int safeParseInt(String s) {
        if (s == null || s.isEmpty())
            return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void extractWinComponentFiles() {
        Log.d("XServerDisplayActivity", "Extracting WinComponents");
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");
        File systemRegFile = new File(rootDir, ImageFs.WINEPREFIX + "/system.reg");

        try {
            JSONObject wincomponentsJSONObject = new JSONObject(
                    FileUtils.readString(this, "wincomponents/wincomponents.json"));
            ArrayList<String> dlls = new ArrayList<>();
            String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents())
                    : container.getWinComponents();

            Iterator<String[]> oldWinComponentsIter = new KeyValueSet(
                    container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS)).iterator();

            for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                if (wincomponent[1].equals(oldWinComponentsIter.next()[1]) && !firstTimeBoot)
                    continue;
                String identifier = wincomponent[0];
                boolean useNative = wincomponent[1].equals("1");

                if (firstTimeBoot && com.winlator.cmod.components.ComponentUndo.keepsLegacyComponent(
                        container.getRootDir(), wincomponentsJSONObject.getJSONArray(identifier))) continue;

                if (useNative) {
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "wincomponents/" + identifier + ".tzst", windowsDir, onExtractFileListener);
                } else {
                    JSONArray dlnames = wincomponentsJSONObject.getJSONArray(identifier);
                    for (int i = 0; i < dlnames.length(); i++) {
                        String dlname = dlnames.getString(i);
                        dlls.add(!dlname.endsWith(".exe") ? dlname + ".dll" : dlname);
                    }
                }
                Log.d("XServerDisplayActivity",
                        "Setting wincomponent " + identifier + " to " + String.valueOf(useNative));
                WineUtils.overrideWinComponentDlls(this, container, identifier, useNative);
                WineUtils.setWinComponentRegistryKeys(systemRegFile, identifier, useNative, this);
            }

            if (!dlls.isEmpty())
                restoreOriginalDllFiles(dlls.toArray(new String[0]));
        } catch (JSONException e) {
        }
    }

    private void restoreOriginalDllFiles(final String... dlls) {
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");
        File system32dlls = null;
        File syswow64dlls = null;

        if (wineInfo.isArm64EC())
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/aarch64-windows");
        else
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/x86_64-windows");

        syswow64dlls = new File(imageFs.getWinePath() + "/lib/wine/i386-windows");

        for (String dll : dlls) {
            File srcFile = new File(system32dlls, dll);
            File dstFile = new File(windowsDir, "system32/" + dll);
            FileUtils.copy(srcFile, dstFile);
            srcFile = new File(syswow64dlls, dll);
            dstFile = new File(windowsDir, "syswow64/" + dll);
            FileUtils.copy(srcFile, dstFile);
        }
    }

    /** Full debug: have the engine write its own log too (picked up by VnLogGame). */
    private String engineDebugArgs(String execArgs) {
        if (!com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences) || execArgs.contains("-forcelog")) return "";
        java.io.File exe = com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut);
        java.io.File dir = exe == null ? null : com.winlator.cmod.core.VnEngine.INSTANCE.gameDirOf(exe);
        com.winlator.cmod.core.VnEngine.Detection engine = dir == null ? null : com.winlator.cmod.core.VnEngine.INSTANCE.forFolder(dir);
        return engine != null && "kirikiri".equals(engine.getId()) ? " -forcelog=yes" : "";
    }

    private String getWineStartCommand() {

        EnvVars envVars = getOverrideEnvVars();

        String args = "";

        if (shortcut != null) {
            String execArgs = shortcut.getExtra("execArgs");
            execArgs = !execArgs.isEmpty() ? " " + execArgs : "";
            execArgs += engineDebugArgs(execArgs);

            if (shortcut.path.endsWith(".lnk")) {
                args += "\"" + shortcut.path + "\"" + execArgs;
            } else {
                String fullPath = shortcut.path.replace("\"", "");
                String exeDir;
                String filename;

                if (fullPath.contains("\\")) {
                    int lastSlash = fullPath.lastIndexOf("\\");
                    if (lastSlash != -1) {
                        exeDir = fullPath.substring(0, lastSlash);
                        filename = fullPath.substring(lastSlash + 1);
                    } else {
                        exeDir = "D:\\";
                        filename = fullPath;
                    }
                } else {
                    exeDir = FileUtils.getDirname(fullPath);
                    filename = FileUtils.getName(fullPath);
                }

                int dotIndex = filename.lastIndexOf(".");
                int spaceIndex = (dotIndex != -1) ? filename.indexOf(" ", dotIndex) : -1;

                if (spaceIndex != -1) {
                    execArgs = filename.substring(spaceIndex) + execArgs;
                    filename = filename.substring(0, spaceIndex);
                }

                args += "/dir " + StringUtils.escapeDOSPath(exeDir) + " \"" + filename + "\"" + execArgs;
            }
        } else {

            if (envVars.has("EXTRA_EXEC_ARGS")) {
                args += " " + envVars.get("EXTRA_EXEC_ARGS");
                envVars.remove("EXTRA_EXEC_ARGS");
            } else {
                args += "\"wfm.exe\"";
            }
        }

        String command = "winhandler.exe " + args;

        return command;
    }

    private String getExecutable() {
        String filename = "wfm.exe";
        if (shortcut != null && shortcut.path != null) {
            String cleanPath = shortcut.path.replace("\"", "");
            int lastSlash = cleanPath.lastIndexOf('/');
            int lastBackslash = cleanPath.lastIndexOf('\\');
            int lastSeparator = Math.max(lastSlash, lastBackslash);
            if (lastSeparator != -1) {
                filename = cleanPath.substring(lastSeparator + 1);
            } else {
                filename = cleanPath;
            }
        }
        return filename;
    }

    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerRendererView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    public Shortcut getShortcut() {
        return shortcut;
    }

    public void setDXWrapper(String dxwrapper) {
        this.dxwrapper = dxwrapper;
    }

    public EnvVars getOverrideEnvVars() {
        if (overrideEnvVars == null) {
            overrideEnvVars = new EnvVars();
        }
        return overrideEnvVars;
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            File rootDir = imageFs.getRootDir();
            File userRegFile = new File(rootDir, ImageFs.WINEPREFIX + "/user.reg");
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                if (audioDriver.equals("alsa-oboe")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
                } else if (audioDriver.equals("pulse-audio-gn")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
                }
            }
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }


    private void applyGameRefreshRateUnlock() {
        final String x11DriverKey = "Software\\Wine\\X11 Driver";
        final boolean xrandrCapable = isSelectedWineXrandrCapable();
        File userRegFile = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (xrandrCapable) {
                registryEditor.setStringValue(x11DriverKey, "EmulateModelist", "Y");
                registryEditor.setStringValue(x11DriverKey, "EmulateModeset", "Y");
            } else {
                registryEditor.removeValue(x11DriverKey, "EmulateModelist");
                registryEditor.removeValue(x11DriverKey, "EmulateModeset");
            }
            // Keep Wine GDI on its existing core drawing path.
            if (isNativeX11Enabled())
                registryEditor.setStringValue(x11DriverKey, "ClientSideWithRender", "N");
        }

        Log.d("XServerDisplayActivity", "RandR Wine mode emulation: "
                + (xrandrCapable ? "disabled" : "unchanged (layer has no XRandR)"));
    }

    private boolean isSelectedWineXrandrCapable() {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;

        String cacheKey = wineInfo.identifier() + "@" + wineInfo.path;
        synchronized (WINE_XRANDR_SUPPORT_CACHE) {
            Boolean cached = WINE_XRANDR_SUPPORT_CACHE.get(cacheKey);
            if (cached != null) return cached;
        }

        File winex11 = new File(wineInfo.path, "lib/wine/aarch64-unix/winex11.so");
        if (!winex11.isFile()) {
            winex11 = new File(wineInfo.path, "lib/wine/x86_64-unix/winex11.so");
        }

        boolean capable = winex11.isFile()
                && fileContainsAny(winex11, "libXrandr.so", "RRQueryVersion")
                && !fileContainsAny(winex11, "XRandR support not compiled in.");

        synchronized (WINE_XRANDR_SUPPORT_CACHE) {
            WINE_XRANDR_SUPPORT_CACHE.put(cacheKey, capable);
        }
        return capable;
    }

    private static boolean fileContainsAny(File file, String... markers) {
        byte[][] needles = new byte[markers.length][];
        int maxNeedle = 0;
        for (int i = 0; i < markers.length; i++) {
            needles[i] = markers[i].getBytes(StandardCharsets.US_ASCII);
            maxNeedle = Math.max(maxNeedle, needles[i].length);
        }

        final int chunkSize = 64 * 1024;
        byte[] buffer = new byte[chunkSize + maxNeedle];
        try (FileInputStream input = new FileInputStream(file)) {
            int carry = 0;
            int read;
            while ((read = input.read(buffer, carry, chunkSize)) != -1) {
                int length = carry + read;
                for (byte[] needle : needles) {
                    if (indexOfBytes(buffer, length, needle) >= 0) return true;
                }

                carry = Math.min(length, maxNeedle - 1);
                System.arraycopy(buffer, length - carry, buffer, 0, carry);
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    private static int indexOfBytes(byte[] haystack, int haystackLength, byte[] needle) {
        if (needle.length == 0 || needle.length > haystackLength) return -1;

        outer:
        for (int i = 0; i <= haystackLength - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private void applyGeneralPatches(Container container) {
        File rootDir = imageFs.getRootDir();
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "container_pattern_common.tzst", rootDir);
        WineUtils.applySystemTweaks(this, wineInfo);
        container.putExtra("graphicsDriver", null);
        container.putExtra("desktopTheme", null);
    }

    public void setRefreshRate(float refreshRate) {
        this.refreshRate = refreshRate;
    }

    private int panelModeId = -1;

    /**
     * Called by the renderer views when their FPS limit or frame generation changes: asks for the
     * lowest panel mode that covers max(60, FPS limit), see {@link com.winlator.cmod.core.PanelRefresh}.
     * A rate the user picked wins over both.
     */
    public void onRendererPacingChanged(int fpsLimit, boolean frameGeneration) {
        View decor = getWindow() != null ? getWindow().peekDecorView() : null;
        if (decor != null) decor.post(() -> applyPanelRefresh(fpsLimit, frameGeneration));
        else runOnUiThread(() -> applyPanelRefresh(fpsLimit, frameGeneration));
    }

    private int panelFpsLimit;
    private boolean panelFrameGeneration;

    /** The refresh rate slider of the sidebar was moved: the screen switches at once. */
    public void onPanelRateChosen() {
        applyPanelRefresh(panelFpsLimit, panelFrameGeneration);
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View)
            ((com.winlator.cmod.widget.NativeX11View) xServerView).refreshPanelRate();
    }

    /** The rate the user picked, 0 for automatic. */
    private int chosenPanelRate() {
        return com.winlator.cmod.core.PanelRefresh.chosen(preferences,
                com.winlator.cmod.core.PanelRefresh.rates(getWindowManager().getDefaultDisplay()));
    }

    private void applyPanelRefresh(int fpsLimit, boolean frameGeneration) {
        panelFpsLimit = fpsLimit;
        panelFrameGeneration = frameGeneration;
        if (isFinishing() || isDestroyed() || preferences == null) return;
        android.view.Display display = getWindowManager().getDefaultDisplay();
        int chosen = chosenPanelRate();
        int needed = chosen > 0 ? chosen
                : com.winlator.cmod.core.PanelRefresh.neededRate(fpsLimit, frameGeneration);
        android.view.Display.Mode mode = com.winlator.cmod.core.PanelRefresh.pickMode(display, needed);
        int modeId = mode != null ? mode.getModeId() : 0;
        if (modeId == panelModeId) return;
        panelModeId = modeId;
        android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredDisplayModeId = modeId;
        getWindow().setAttributes(params);
        if (mode != null) refreshRate = mode.getRefreshRate();
        String message = "panel: requested " + (mode != null ? Math.round(mode.getRefreshRate()) + " Hz" : "no preference")
                + (chosen > 0 ? " (chosen" : " (automatic") + ", fps limit " + fpsLimit + (frameGeneration ? ", frame generation" : "") + "), active "
                + Math.round(display.getRefreshRate()) + " Hz";
        Log.i("XServerDisplayActivity", message);
        com.winlator.cmod.core.VnPerfLog.log(message);
    }

    public float getRefreshRate() {
        return refreshRate;
    }

    private int getHudMode() {
        if (container == null) return 0;
        String base = container.getExtra("hudMode");
        String mode = shortcut != null ? shortcut.getExtra("hudMode", base) : base;
        if (mode.isEmpty()) return container.isShowFPS() ? 2 : 0;
        int parsed = safeParseInt(mode);
        return parsed == 1 || parsed == 2 ? parsed : 0;
    }

    /** Minutes since the game was launched. */
    public int getSessionMinutes() {
        return (int) ((System.currentTimeMillis() - sessionStartMillis) / 60000);
    }

    /** Emulator, Direct3D and DirectDraw translation of this session, for the HUD. */
    private String hudSetup() {
        return com.winlator.cmod.widget.hud.HudContent.setup(emulator, dxwrapper,
                dxwrapperConfig.get("version"), com.winlator.cmod.core.DDrawAdvisor.normalize(dxwrapperConfig.get("ddrawrapper")));
    }

    public boolean isShowFPS() {
        return getHudMode() != 0;
    }

    public void updateFrameRating(Window window) {
        if (window == null || frameRatingWindowId != window.id) return;
        if (classicHud != null) classicHud.update();
        if (modernHud != null) modernHud.onFrame();
    }

    private static String hexMask(int mask) {
        return "0x" + Integer.toHexString(mask);
    }

    private void applyCursorVisibility() {
        if (xServerView != null) xServerView.setCursorVisible(!isCursorHidden && !simulateTouchScreen);
    }

    private void assignTaskAffinity(Window window) {
        assignNativeTaskAffinity(window.getProcessId(), window.getClassName(), window.isWoW64());
    }

    public void assignNativeTaskAffinity(int processId, String className, boolean wow64) {
        noteWindow(className, processId);
        if (taskAffinityMask == 0 || taskAffinityMaskWoW64 == 0)
            return;
        int processAffinity = wow64 ? taskAffinityMaskWoW64 : taskAffinityMask;

        if (processId > 0) {
            winHandler.setProcessAffinity(processId, processAffinity);
        } else if (!className.isEmpty()) {
            winHandler.setProcessAffinity(className, processAffinity);
        }
    }

    private void changeFrameRatingVisibility(Window window, Property property) {

        String propName = (property != null) ? property.nameAsString() : null;

        if (property != null) {
            if (activeRendererWindowId == -1 && propName.contains("_MESA_DRV")) {
                activeRendererWindowId = window.id;
            }

            if (propName.contains("_MESA_DRV_ENGINE_NAME")
                    && (activeRendererWindowId == -1 || window.id == activeRendererWindowId)) {
                lastRendererName = property.toString();
            }
        } else if (activeRendererWindowId != -1 && window.id == activeRendererWindowId) {

            activeRendererWindowId = -1;
            lastRendererName = null;
        }

        if (classicHud == null && modernHud == null) return;

        if (property != null) {
            if (frameRatingWindowId == -1 && propName.contains("_MESA_DRV")) {
                frameRatingWindowId = window.id;
                if (xServerView != null) xServerView.setFpsWindowId(window.id);
                Log.d("XServerDisplayActivity", "Showing hud for Window " + window.getName());
                if (classicHud != null) classicHud.update();

                if (modernHud != null) {
                    final String nameToPass = lastRendererName;
                    runOnUiThread(() -> modernHud.onRendererDetected(nameToPass));
                }
            }

            if (propName.contains("_MESA_DRV_ENGINE_NAME") && window.id == frameRatingWindowId) {
                String rendererName = property.toString();
                if (classicHud != null) runOnUiThread(() -> classicHud.setRenderer(rendererName));
                if (modernHud != null) runOnUiThread(() -> modernHud.setRenderer(rendererName));
            }
            if (propName.contains("_MESA_DRV_GPU_NAME") && window.id == frameRatingWindowId) {
                String gpuName = property.toString();
                if (classicHud != null) runOnUiThread(() -> classicHud.setGpuName(gpuName));
                if (modernHud != null) runOnUiThread(() -> modernHud.setGpuName(gpuName));
            }
        } else if (frameRatingWindowId != -1 && window.id == frameRatingWindowId) {

            frameRatingWindowId = -1;
            if (xServerView != null) xServerView.setFpsWindowId(-1);
            Log.d("XServerDisplayActivity", "Hiding hud for Window " + window.getName());
            if (classicHud != null) runOnUiThread(() -> {
                classicHud.setVisibility(View.GONE);
                classicHud.reset();
            });
            if (modernHud != null) runOnUiThread(() -> modernHud.onRendererGone());
        }
    }

    public String getScreenEffectProfile() {
        return screenEffectProfile;
    }

    public void setScreenEffectProfile(String screenEffectProfile) {
        this.screenEffectProfile = screenEffectProfile;
    }

}
