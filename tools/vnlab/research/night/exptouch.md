# Night 2026-12-24, agent exptouch: ease of use for reading on a phone

Branch `night/exptouch` (on top of `experimental`). Everything is off by default except the failure advisor's wording,
and nothing changes a setting without a tap. Built and tested on the host only (Gradle unit tests, Robolectric renders);
nothing has run on a phone.

## 1. Reading gestures (commit "Reading gestures")
- Switch: Settings, "Reading controls" (app) and shortcut settings, Input tab (per game: as app / on / off); sidebar Input panel.
- Defaults: swipe down = wheel up (backlog), swipe up = wheel down, two finger tap = right click, two finger swipe down =
  hide text key, long press = Ctrl while held, volume down = Enter, volume up = wheel up. Side edge swipes: nothing until set
  (vertical along the left/right edge, so Android's back gesture, which is horizontal, is untouched).
- A short tap is never a gesture. Trackpad mode: unchanged timing. Direct touch with gestures on: the button goes down when the
  finger lifts (or on a sideways drag, or after the long press time when long press is "nothing") instead of 50 ms after the
  touch, and comes up sooner than before (90 ms after lifting; before 140 ms), so games that act on release are not slower.
- Trackpad mode takes only a quick flick (< 350 ms) as a swipe, so moving the cursor slowly still works.
- Costs when on: a vertical drag no longer drags in the game (vertical sliders); two finger scroll is replaced by the swipes.
- Code: `reading/ReadingGestures.kt` (pure, 12 tests), `ReadingControls.kt`, `ReadingInput.kt`, `widget/TouchpadView.java`.

## Engine keys (`EngineKeys`)
| Engine | hide text | auto | source |
|---|---|---|---|
| KiriKiri | right click | A | KAG3 `MainWindow.tjs` (right click hides, wheel up history, A auto); games may change it |
| NScripter | right click (menu) | A | ONScripter `ONScripter_event.cpp` (Esc/right click menu, A auto) |
| Ren'Py | middle click | none | renpy.org/doc/html/keymap.html |
| all others | Space | none | usual convention, no source per engine [guess]; CatSystem2 Space+Ctrl is from an open remake only |
No source was found for Siglus, BGI, Artemis, AdvHD, QLIE, Majiro, YU-RIS, FVP, NeXAS, or quick save/load keys of any engine:
those buttons are hidden until the user picks a key.

## Owner: check on the phone
- Gestures on, both touch modes: tap speed, swipe down opens the backlog, two finger tap opens the menu, hold skips and stops
  when lifted, volume keys (and that they set the volume again with the sidebar open).
- KiriKiri game: two finger swipe down hides the text. Other engines: is Space right? If not, note the key.
- Quick bar in landscape and portrait: move, fold, comes back at the same place for that game.
