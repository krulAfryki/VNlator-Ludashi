# DXVK 2.3.1-vn

`.github/scripts/build-dxvk-vn.sh` builds DXVK 2.3.1 plus these patches (upstream commits, `git format-patch` form) and the
Direct3D 8 front end of DXVK 2.4.1 (`src/d3d8`, its bridge to d3d9 is the one 2.3.1 already has). With stock 2.3.1 the app uses the older, separate d8vk 1.0. It is a selectable version
in the app; the default stays 2.3.1.

| Patch | Upstream | What a game gets |
|---|---|---|
| 0001 | 9c5551cb | Right colours from packed YUV surfaces (movies drawn through d3d9; 2.3.1 shows 200,60,40 as 150,87,27). |
| 0002, 0003 | 9c898bd2, 64b35c5c | `Present` without a window returns instead of crashing. |
| 0004, 0006 | 6bc6d9ec, b2c2622c | A device reset with another window (switching full screen) uses the new window. |
| 0005 | 21eb344f | Creating a full-screen device activates the focus window. |
| 0007 | 4282829f | Race when 32-bit address space for textures is unmapped and freed. |
| 0008 | 1e1551e5 | Crash with system-memory or missing textures in `GetVulkanImageInfo`. |
| 0009 | 92523fc0 (d3d9 part) | No crash on an overflowing shader constant index. |
| 0010 | ours | Build the d3d8 directory. |

PresentGDI (903f1af1, partial `Present` with rectangles) is already in 2.3.1.
