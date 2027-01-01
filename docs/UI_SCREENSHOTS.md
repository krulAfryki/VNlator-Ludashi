# Local UI screenshots for review (Robolectric)

The app has Robolectric UI tests that draw screens with native Android graphics and save PNGs when
`VN_SHOTS=<dir>` is set. On this phone they run locally in a glibc Debian proot (JDK 21 +
Android SDK pieces), so an agent can produce screenshots of UI work **before** an APK is built or
pushed.

## Run

Dependencies are already installed on this device. If the Termux/Debian setup is ever removed:

```sh
bash tools/agent/setup-ui-tests.sh      # one time; downloads/installs JDK 21 in proot Debian + Android SDK 35
```

Render the built-in screenshot tests:

```sh
bash tools/agent/ui-shots.sh --label before
```

Or only the test(s) you are working on (class or class.method):

```sh
bash tools/agent/ui-shots.sh --label dialog-v2 com.winlator.cmod.ui.ThemedAlertHostTest
bash tools/agent/ui-shots.sh --label all-checks        # every test in the module (slower)
```

Output:

```
artifacts/ui-shots/<label>/
  *.png          drawn screenshots
  index.html     gallery of the PNGs
  gradle.log     full Gradle output
```

`artifacts/` is gitignored. The script prints one `SHOT <path>` line per PNG and an `INDEX <path>`
line; the agent can report those paths (or the user opens `index.html`). Different labels keep
versions side by side (`--label v1`, `--label v2`) so the owner can pick one.

The default filter runs the existing `VN_SHOTS`-capable classes: `ThemedAlertHostTest`,
`HudTest`, `ReadingViewsTest`, `TextPanelTest`, `LogPickerTest`, `CompatBadgeTest`,
`LastStartCardTest`, `CompareDialogTest`, `VndbAddGameTest`, `PanelRefreshTest`.

## Adding a screenshot for a new UI change

1. Add/extend a Robolectric test in `app/src/test/java/...` following the existing pattern:

```kotlin
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h400dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MyScreenTest {
    @Test fun stateA() {
        val activity = Robolectric.buildActivity(MyHostActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        UiShots.capture(activity, "my-screen-state-a")   // writes PNG only when VN_SHOTS is set
    }
}
```

- For **Compose** UI: host the composable in an `AppCompatActivity` with `setContent { WinZOverlayTheme { ... } }`
  (see `HudTest.Host` / `TextPanelTest`), call `ComposeQueue.wake()` before settling, then
  `shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))` and `UiShots.capture(activity, name)`.
- For **Java/View** UI or popups: use the app theme/host pattern from `ThemedAlertHostTest` and
  capture the decor view after settling.
- Capture multiple states and/or variants with distinct names (`dialog-empty`, `dialog-long-title`,
  `v1`, `v2`); use `@Config(qualifiers = "w360dp-h780dp-port-xhdpi")` for portrait.
- Use `@Config(sdk = [28])` for new local screenshot tests: Robolectric 4.18.1's ARM64 native
  graphics runtime currently fails to bind `Typeface.nativeWarmUpCache` on SDK 34
  (`ExceptionInInitializerError`). The existing pure-Compose/HUD drawing tests that used SDK 34
  were aligned to 28 for this reason; logic-only tests can stay on 34/35.
- `UiShots.capture` is a no-op without `VN_SHOTS`, so the test stays safe in normal CI.
- Do not commit generated PNGs/logs.

## Workflow for agent + owner

1. Agent implements candidate UI on its `agent/<topic>` branch and adds a small screenshot test
   for each relevant state.
2. Agent runs `bash tools/agent/ui-shots.sh --label <variant>` (one run per variant; no push, no APK).
3. Agent reports the PNG paths / `index.html`; the owner reviews and picks a variant.
4. Agent iterates or finalizes; run `bash tools/agent/check-local.sh` and commit only source/tests
   (not `artifacts/`).

## Notes / limits

- This is Robolectric's real native Android graphics runtime on Linux ARM64 (`@GraphicsMode(NATIVE)`),
  not the phone's GPU/driver. Layout, text metrics, colours, dialogs, Compose/HUD panels and
  popups are representative; real game surfaces (X++/Wine) are **not** covered.
- Test-only dependencies were bumped for ARM64 Linux support: Robolectric `4.18.1` (native Linux
  arm64 graphics; includes Linux arm64 `libandroid_runtime` for SDK 26–37) and Conscrypt
  `2.10.0` (adds `linux-aarch_64` JNI). CI's Robolectric image cache script uses the matching
  android-all versions.
- First run downloads Gradle/Maven dependencies and Android-all jars (network needed; ~2–3 GB on
  device with caches). Later runs are much faster (compilation is cached; a filtered test run is
  typically under ~1–2 minutes).
- `tools/agent/setup-ui-tests.sh` creates a small Debian proot (`proot-distro install debian`) with
  JDK 21, Android SDK platform 35/build-tools 35, Termux aapt2 symlink and a stub NDK directory;
  it does not build native code. If `debian` is removed later, re-run the setup script.
