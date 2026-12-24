# Unix-side Wine patches (not built or shipped yet)

Patches for `win32u.so`, `winex11.so` and other native libraries of the runtime. CI does not build these libraries today, so
nothing here reaches a phone. They apply to wine-11.9 and are kept for when the unix side can be rebuilt.
Do not add this folder to the PE build.

| Patch | Fixes (all backports of upstream Wine, 12.0 development) |
|---|---|
| `win32u/0001-…` | A late "you lost the foreground" notice could take the focus from a game that already had it back. |
| `win32u/0002-…` | Windows are repainted after a display mode change (full screen switch of GDI games). |
| `win32u/0003-…` | A client area that extends over the window frame is shown whole. |
| `winex11.drv/0001-…` | Keyboard focus is taken when the window already is the foreground window (Wine bug 60952). |

Checked: all four apply to 11.9 + `wine-patches/`, and `win32u.so` and `winex11.so` compile for an x86_64 host with them.
Behaviour was not tested. The test hunks of the upstream commits are left out.
