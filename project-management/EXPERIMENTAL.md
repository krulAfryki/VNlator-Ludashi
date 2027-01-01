# Branch `experimental` (experimental features)

`experimental` is now the main integration branch (`AGENTS.md`); features listed here may break. Every feature is off by default. The APK has the same application id, so it
replaces the normal build and the normal build can be installed over it again.

| Feature | Where to switch it on | Notes |
|---|---|---|
| Game text | shortcut editor "Capture this game's text", sidebar "Game text" | `tools/vnlab/research/night/exptext.md`; lines are incomplete with engines that keep drawn characters (Siglus) |
| Reading gestures, quick bar | Settings "Reading controls", shortcut Input tab | `research/night/exptouch.md` |
| Keep compiled shaders | shortcut editor | `research/night/dxvk-vn.md`; needs Microsoft's d3dcompiler (direct3d component); test: Steins;Gate, second start |
| DXVK 2.3.1-vn | DXVK version list | our backports on 2.3.1, own Direct3D 8 |
| Self-built `winegstreamer.so` | shortcut variable `VN_UNIX_LIBS=1` | `research/night/unix.md` |

Workflow "Windows reference" (`tools/winref`) runs our probes, VNprobe and Wine's tests on GitHub's Windows machines; only the output of our own
programs is kept. Differences to our Wine go to `tools/vnlab/research/night/windows-diff.md`.

None of these features has run on a phone yet.
