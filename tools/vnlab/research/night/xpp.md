# X++ correctness against a real X server (night of 2026-12-24, agent xpp)

Claims: [tested], [source], [guess].

## Done

1. Core drawing (660e7f2) [tested, `tests/test_xvfb_differential.py`: same random requests to X++ and Xvfb].
   Scenes differing from Xvfb before -> after (60 per group): PolyLine 43->0, PolySegment 47->0, wide lines 53->6 (only
   dashed wide), dashed 53->4 (a double-dashed line crossing itself), FillPoly 48->0, PolyFillArc 45->7 (1-2 px),
   PolyPoint 15->0, PutImage 20->0, PutImage with raster op 46->0, XYBitmap 16->0, CopyArea 12->0, with raster op 2->0.
   PolyArc stays 36/60 (172 px in all: our arc is an approximation).
   Visible on the phone where Wine draws through X (windows without a surface, e.g. GDI over a Direct3D child window):
   XOR/NOT pens and InvertRect (selection, rubber band), clip regions on BitBlt, dotted focus lines, thick pens.

## Next / open
