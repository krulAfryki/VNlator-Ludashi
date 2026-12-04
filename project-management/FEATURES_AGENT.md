# Features Agent Journal

Keep entries short: what was done, commit, status.

## Done
- (pending test) Reading tab in VNDB screen; per-day tracking in `reading_stats` prefs via `ReadingStats.addTime` hook in `XServerDisplayActivity.savePlaytimeData`; dynamic theme options `WinlatorThemeType.DYNAMIC` / `DYNAMIC_LIGHT` / `DYNAMIC_DARK` (Android 12+); light-mode fixes: in-game sidebar `IngameSidebarTheme_DynamicLight/Dark` (values-v31 system palette), store screens follow the app scheme on light/Material You themes (`StoreStyle.kt`), library header/toolbar icons and orientation popup use theme colours (`WinlatorThemeManager.legacyColors` for Java views)
- VNDB tab, cover linking, playtime dialog, Wine font/AA setup (`0e67a44`)
- VNDB live tag suggestions, list label sync fix (`6990dee`)

## In progress
- Input QoL + text size (this push, untested on device, needs a build): controls profiles get a **TOUCH-AREA** element (resizable rectangle, tap sends binding(s); `ControlElement.Type.TOUCH_AREA`, area ratios reused, buttons win over areas) and **touch gestures** (profile JSON `gestures`: fingers 1-4 x swipe up/down/left/right/tap -> binding; `TouchGesture`, `widget/TouchGestureRecognizer`; editor toolbar gesture icon). Per-shortcut **Text size** slider (General tab, extra `vnTextScale`) -> env `WINE_VN_FONT_SCALE` (`core/VnTextScale.kt`); does nothing until the gdi32 patch below is in the patch set.
- Reading tab (daily goal ring, totals, streaks, 7-day chart, ranking) and Material You "System colors" theme (auto/light/dark); light-mode fixes for sidebar, stores, library icons; owner checks the build

## External services (host: what is sent)
- api.vndb.org: search text/filters, VN ids, tag search; with a user-pasted API token (stored app-private, never logged) for list read/write. Only on user action, except the opt-in (off by default) "mark as Playing on launch" switch.
- images.vndb.org: cover image download (user action: link game / match library). Bulk "match covers" sends each unlinked game's title to api.vndb.org, button press only.

## Requests for PM / compat agent
- **Compat agent: please add a gdi32 patch for per-game text size** (owner request: small text in PC VNs, e.g. Subahibi; no zoom). Draft below, against `wine-11.9`, i386 PE build tested here (`make dlls/gdi32/i386-windows/gdi32.dll`, no warnings); not run on device. Needs `gdi32` in `MODULES` and a README row. Behaviour: with `WINE_VN_FONT_SCALE=<50..400>` every `CreateFontIndirectExW` (all CreateFont* paths, D3DX fonts) gets `lfHeight`/`lfWidth` scaled; `GetObjectW` on fonts reports the unscaled size so copied fonts are not scaled twice. Unset/100 = vanilla. The app sets the variable from the shortcut's Text size slider (only if the user did not set it in the shortcut env vars).
```diff
diff --git a/dlls/gdi32/gdi_private.h b/dlls/gdi32/gdi_private.h
index ee94e5e..fdd850f 100644
--- a/dlls/gdi32/gdi_private.h
+++ b/dlls/gdi32/gdi_private.h
@@ -298,4 +298,6 @@ static inline int get_dib_info_size( const BITMAPINFO *info, UINT coloruse )
 
 extern HMODULE gdi32_module;
 
+extern int vn_font_scale(void);
+
 #endif /* __WINE_GDI_PRIVATE_H */
diff --git a/dlls/gdi32/objects.c b/dlls/gdi32/objects.c
index f2b353c..f31a1d0 100644
--- a/dlls/gdi32/objects.c
+++ b/dlls/gdi32/objects.c
@@ -369,6 +369,18 @@ INT WINAPI GetObjectW( HGDIOBJ handle, INT count, void *buffer )
     TRACE( "%p %d %p\n", handle, count, buffer );
 
     result = NtGdiExtGetObjectW( handle, count, buffer );
+    if (result && buffer && count >= 2 * sizeof(LONG) && get_object_type( handle ) == NTGDI_OBJ_FONT)
+    {
+        /* Report the size the program asked for (see CreateFontIndirectExW). */
+        int scale = vn_font_scale();
+        LOGFONTW *lf = buffer;
+
+        if (scale != 100)
+        {
+            lf->lfHeight = MulDiv( lf->lfHeight, 100, scale );
+            lf->lfWidth = MulDiv( lf->lfWidth, 100, scale );
+        }
+    }
     if (!result && count)
     {
         switch(get_object_type( handle ))
diff --git a/dlls/gdi32/text.c b/dlls/gdi32/text.c
index 0b58abe..5464d29 100644
--- a/dlls/gdi32/text.c
+++ b/dlls/gdi32/text.c
@@ -45,6 +45,7 @@
 
 #include <stdarg.h>
 #include <limits.h>
+#include <stdlib.h>
 #include <assert.h>
 
 #include "windef.h"
@@ -852,8 +853,43 @@ HFONT WINAPI CreateFontIndirectExA( const ENUMLOGFONTEXDVA *enumexA )
 /***********************************************************************
  *           CreateFontIndirectExW   (GDI32.@)
  */
+/* VNnlator: per-game text scale for programs that draw text with GDI fonts (most visual novels).
+ * WINE_VN_FONT_SCALE is a percentage (100 = off, 50-400). Fonts are created that much larger, so
+ * glyphs, text metrics and extents grow together and engines that measure text lay it out at the
+ * new size. GetObject reports the size the program asked for, so copying a font does not scale twice. */
+int vn_font_scale(void)
+{
+    static LONG scale;
+    LONG value = ReadAcquire( &scale );
+
+    if (!value)
+    {
+        WCHAR buffer[16];
+
+        value = 100;
+        if (GetEnvironmentVariableW( L"WINE_VN_FONT_SCALE", buffer, ARRAY_SIZE(buffer) ))
+        {
+            value = wcstol( buffer, NULL, 10 );
+            if (value < 50 || value > 400) value = 100;
+        }
+        WriteRelease( &scale, value );
+    }
+    return value;
+}
+
 HFONT WINAPI CreateFontIndirectExW( const ENUMLOGFONTEXDVW *enumex )
 {
+    int scale = vn_font_scale();
+
+    if (enumex && scale != 100)
+    {
+        ENUMLOGFONTEXDVW scaled = *enumex;
+        LOGFONTW *lf = &scaled.elfEnumLogfontEx.elfLogFont;
+
+        lf->lfHeight = MulDiv( lf->lfHeight, scale, 100 );
+        lf->lfWidth = MulDiv( lf->lfWidth, scale, 100 );
+        return NtGdiHfontCreate( &scaled, sizeof(scaled), 0, 0, NULL );
+    }
     return NtGdiHfontCreate( enumex, sizeof(*enumex), 0, 0, NULL );
 }
 
```
- Owner dropped the in-app VNDB play time vote form (low priority); Playtime dialog keeps Copy time / Open on VNDB.

## Ready for merge
- [ ] re-ready after owner tests Reading tab + System colors theme. Previous batch: owner tested on device: VNDB search/list/labels/tags work.
  - What changed: VNDB tab (token login, filtered search with live tag suggestions, list editing, log by id), library menu Playtime + VNDB link/cover tiles, optional auto "Playing" label, CJK font install + font anti-aliasing (Settings > Fonts and text).
  - How to test: VNDB tab > Account, paste token; search, open a VN, set a label and save, check it on vndb.org. Library > menu > VNDB links a game and downloads its cover. Start a VN with text drawn by Windows and compare text rendering.
  - May break: font setup copies Noto CJK (about 20-40 MB) into each container on first launch; touches Settings screen, bottom nav (5 items), library item menu, XServerDisplayActivity startup.
  - Not included: in-app VNDB play time vote.
