package com.winlator.cmod.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Finds the text a game draws, wherever its text box is, and splits it from what is behind it, so the text alone can
 * be drawn larger while the picture underneath stays as it is. Plain Java (no Android types) so it can be tested on
 * screenshots on a desktop JVM.
 *
 * <p>Detection works on a reduced copy of the whole frame:
 * <ol>
 * <li>Thin bright and thin dark structures are taken from the brightness with a morphological top-hat / black-hat
 *     (brightness minus its opening, closing minus brightness). Glyph strokes are a few pixels wide and stand out from
 *     what is around them; large areas (white clothes, sky, the box itself) do not.</li>
 * <li>Connected pieces of that mask are glyphs (or parts of them). Pieces of similar height, vertically aligned, with
 *     small gaps and similar colour make a text line. Pictures rarely produce several such pieces in a row.</li>
 * <li>Lines close to each other make a block (a paragraph, the speaker's name).</li>
 * </ol>
 *
 * <p>{@link #build} then works on a full-resolution copy of one block: the glyph mask is widened to take the outline
 * and shadow, the pixels under it are filled from the pixels around them (a "patch" that hides the original text),
 * and the text layer keeps each pixel with an opacity given by how much it differs from that fill, so outlines and
 * anti-aliasing come along and the box background does not.
 */
public final class TextDetector {
    public static final int POLARITY_AUTO = 0;
    public static final int POLARITY_LIGHT = 1;
    public static final int POLARITY_DARK = 2;

    private TextDetector() {}

    public static final class Params {
        /** 1 (strict: fewer false hits) .. 10 (loose: finds faint or short text). */
        public int looseness = 5;
        public int polarity = POLARITY_AUTO;
        /** Optional search areas as fractions of the frame (left, top, right, bottom, ...). Empty = whole frame. */
        public float[] areas = new float[0];
        /** Optional areas never searched (menus, buttons), same layout as {@link #areas}. */
        public float[] ignore = new float[0];

        int threshold() { return 50 - 3 * clamp(looseness, 1, 10); }
        int minGlyphs() { return looseness >= 7 ? 3 : looseness >= 3 ? 4 : 5; }
    }

    public static final class Line {
        public int left, top, right, bottom;
        public boolean light;
        public int glyphs;
        /** Ink per column cell, see {@link Tracker}. */
        public int[] signature = new int[0];

        public int width() { return right - left; }
        public int height() { return bottom - top; }
    }

    public static final class Block {
        public int left, top, right, bottom;
        public boolean light;
        public final ArrayList<Line> lines = new ArrayList<>();

        public int width() { return right - left; }
        public int height() { return bottom - top; }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Detection

    private static final class Piece {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1, count;
        long r, g, b;
        int h() { return maxY - minY + 1; }
        int w() { return maxX - minX + 1; }
    }

    /** Text blocks in a frame of {@code w}x{@code h} ARGB pixels, in that frame's pixel coordinates. */
    public static List<Block> detect(int[] argb, int w, int h, Params params) {
        int[] lum = luminance(argb, w * h);
        int radius = Math.max(2, Math.round(h / 150f));
        int threshold = params.threshold();
        boolean[] lightMask = mask(lum, w, h, radius, threshold, true, params);
        boolean[] darkMask = mask(lum, w, h, radius, threshold, false, params);
        List<Piece> lightPieces = components(lightMask, argb, w, h);
        List<Piece> darkPieces = components(darkMask, argb, w, h);
        List<Piece> all = new ArrayList<>(lightPieces);
        all.addAll(darkPieces);
        List<Line> lines = new ArrayList<>();
        if (params.polarity != POLARITY_DARK) lines.addAll(findLines(lightPieces, all, h, true, params));
        if (params.polarity != POLARITY_LIGHT) lines.addAll(findLines(darkPieces, all, h, false, params));
        lines = dropOverlaps(lines);
        for (Line line : lines) extend(line, lightMask, darkMask, w, h);
        lines = dropOverlaps(lines);
        lines = joinRows(lines);
        for (Line line : lines) line.signature = signature(lightMask, darkMask, w, line);
        return groupBlocks(lines, w, h);
    }

    /**
     * Continues a line sideways while its band keeps having ink that the rows just above and below it do not have:
     * the rest of a line whose glyphs merged with the picture behind them (white text over a white area), which the
     * piece grouping cannot use.
     */
    private static void extend(Line line, boolean[] light, boolean[] dark, int w, int h) {
        int lh = line.height();
        int step = Math.max(2, lh / 2);
        int maxGap = Math.round(lh * 1.2f);
        int aboveTop = Math.max(0, line.top - lh * 6 / 10), aboveBottom = Math.max(0, line.top - lh / 10);
        int belowTop = Math.min(h, line.bottom + lh / 10), belowBottom = Math.min(h, line.bottom + lh * 6 / 10);
        // Only to the right: the end of a line is what goes missing (a leading quote is joined as a piece).
        for (int dir = 1; dir <= 1; dir += 2) {
            int edge = dir > 0 ? line.right : line.left;
            int gap = 0;
            int x = edge;
            while (gap <= maxGap) {
                int x0 = dir > 0 ? x : x - step, x1 = dir > 0 ? x + step : x;
                if (x0 < 0 || x1 > w) break;
                float in = density(light, dark, w, x0, x1, line.top, line.bottom);
                float out = Math.min(density(light, dark, w, x0, x1, aboveTop, aboveBottom), density(light, dark, w, x0, x1, belowTop, belowBottom));
                if (in >= 0.08f && in >= 2.5f * out) {
                    edge = dir > 0 ? x1 : x0;
                    gap = 0;
                } else {
                    gap += step;
                }
                x += dir * step;
            }
            if (dir > 0) line.right = edge; else line.left = edge;
        }
    }

    private static float density(boolean[] light, boolean[] dark, int w, int x0, int x1, int y0, int y1) {
        if (y1 <= y0 || x1 <= x0) return 0;
        int count = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { int i = y * w + x; if (light[i] || dark[i]) count++; }
        return count / (float) ((y1 - y0) * (x1 - x0));
    }

    private static boolean[] mask(int[] lum, int w, int h, int radius, int threshold, boolean light, Params params) {
        int[] hat = hat(lum, w, h, radius, light);
        boolean[] mask = new boolean[w * h];
        for (int i = 0; i < mask.length; i++) mask[i] = hat[i] >= threshold;
        applyAreas(mask, w, h, params.areas, false);
        applyAreas(mask, w, h, params.ignore, true);
        return mask;
    }

    /** Ink per column cell (half a line height wide) of a line: what the line says, roughly, for comparing frames. */
    private static int[] signature(boolean[] light, boolean[] dark, int w, Line line) {
        int cell = Math.max(1, line.height() / 2);
        int[] out = new int[(line.width() + cell - 1) / cell];
        for (int y = line.top; y < line.bottom; y++) for (int x = line.left; x < line.right; x++) {
            int i = y * w + x;
            if (light[i] || dark[i]) out[(x - line.left) / cell]++;
        }
        return out;
    }

    private static List<Line> findLines(List<Piece> pieces, List<Piece> absorbable, int h, boolean light, Params params) {
        float minLineH = h * 0.02f;
        float maxLineH = h * 0.08f;
        List<Piece> seeds = new ArrayList<>();
        for (Piece p : pieces) {
            if (p.count < 2 || p.h() > maxLineH || p.w() > maxLineH * 3) continue;
            if (p.h() >= minLineH * 0.5f) seeds.add(p);
        }
        Collections.sort(seeds, (a, b) -> Integer.compare(a.minX, b.minX));

        // Greedy left-to-right grouping into lines.
        List<int[]> boxes = new ArrayList<>(); // left, top, right, bottom (inclusive), count
        List<List<Piece>> members = new ArrayList<>();
        for (Piece p : seeds) {
            int best = -1;
            int bestGap = Integer.MAX_VALUE;
            for (int i = 0; i < boxes.size(); i++) {
                int[] b = boxes.get(i);
                int lineH = b[3] - b[1] + 1;
                int overlap = Math.min(b[3], p.maxY) - Math.max(b[1], p.minY) + 1;
                if (overlap < 0.5f * Math.min(lineH, p.h())) continue;
                if (p.h() > lineH * 2.2f || lineH > p.h() * 4f) continue;
                int gap = p.minX - b[2];
                if (gap > 1.6f * lineH || gap < -lineH) continue;
                if (gap < bestGap) { bestGap = gap; best = i; }
            }
            if (best < 0) {
                boxes.add(new int[]{p.minX, p.minY, p.maxX, p.maxY});
                List<Piece> list = new ArrayList<>();
                list.add(p);
                members.add(list);
            } else {
                int[] b = boxes.get(best);
                b[0] = Math.min(b[0], p.minX); b[1] = Math.min(b[1], p.minY);
                b[2] = Math.max(b[2], p.maxX); b[3] = Math.max(b[3], p.maxY);
                members.get(best).add(p);
            }
        }

        List<Line> result = new ArrayList<>();
        int colourTolerance = 18 + 2 * clamp(params.looseness, 1, 10);
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i);
            List<Piece> list = members.get(i);
            int lineH = b[3] - b[1] + 1;
            int lineW = b[2] - b[0] + 1;
            if (list.size() < params.minGlyphs() || lineH < minLineH || lineH > maxLineH || lineW < lineH * 1.5f) continue;
            int[] heights = new int[list.size()];
            for (int k = 0; k < heights.length; k++) heights[k] = list.get(k).h();
            Arrays.sort(heights);
            int median = heights[heights.length / 2];
            // Text: glyph heights cluster (x-height / cap height / full-width boxes) and the line is not much taller
            // than a typical glyph. Pieces of a picture vary wildly.
            if (median < lineH * 0.45f || heights[heights.length * 3 / 4] > 2.2f * heights[heights.length / 4]) continue;
            // Most glyphs sit on a common baseline (Latin) or in a common box (CJK): their bottoms line up.
            int[] bottoms = new int[list.size()];
            for (int k = 0; k < bottoms.length; k++) bottoms[k] = list.get(k).maxY;
            Arrays.sort(bottoms);
            int baseline = bottoms[bottoms.length / 2];
            int aligned = 0;
            for (int v : bottoms) if (Math.abs(v - baseline) <= Math.max(1, Math.round(0.15f * lineH))) aligned++;
            if (aligned < 0.6f * bottoms.length) continue;
            if (colourSpread(list) > colourTolerance) continue;
            // Pieces on the same row belong to the line even if they failed the grouping (punctuation, glyphs drawn in
            // another colour, the end of the line behind a gap). The band is fixed to the line as found, so absorbed
            // pieces cannot pull the line upward or downward.
            // To the left only an opening quote or bracket or two: chaining further would walk into the picture.
            int t0 = b[1], b0 = b[3];
            int leftPieces = 0;
            boolean grew = true;
            while (grew) {
                grew = false;
                for (Piece p : absorbable) {
                    if (p.count < 2 || p.minX >= b[0] && p.maxX <= b[2]) continue;
                    float cy = (p.minY + p.maxY) / 2f;
                    if (cy < t0 - 0.2f * lineH || cy > b0 + 0.2f * lineH || p.h() > 1.3f * lineH || p.w() > 3 * lineH) continue;
                    boolean right = p.maxX > b[2];
                    int gap = right ? p.minX - b[2] : b[0] - p.maxX;
                    if (right ? gap > 1.2f * lineH : (gap > 0.6f * lineH || p.w() > lineH || leftPieces >= 2)) continue;
                    if (!right && p.minX < b[0]) leftPieces++;
                    b[0] = Math.min(b[0], p.minX); b[2] = Math.max(b[2], p.maxX);
                    b[1] = Math.max(t0 - lineH / 4, Math.min(b[1], p.minY)); b[3] = Math.min(b0 + lineH / 4, Math.max(b[3], p.maxY));
                    grew = true;
                }
            }
            Line line = new Line();
            line.left = b[0]; line.top = b[1]; line.right = b[2] + 1; line.bottom = b[3] + 1;
            line.light = light;
            line.glyphs = list.size();
            result.add(line);
        }
        return result;
    }

    /** Mean absolute deviation of the pieces' average colours (text is drawn in one colour per line). */
    private static int colourSpread(List<Piece> pieces) {
        int n = pieces.size();
        float[] r = new float[n], g = new float[n], b = new float[n];
        float mr = 0, mg = 0, mb = 0;
        for (int i = 0; i < n; i++) {
            Piece p = pieces.get(i);
            r[i] = p.r / (float) p.count; g[i] = p.g / (float) p.count; b[i] = p.b / (float) p.count;
            mr += r[i]; mg += g[i]; mb += b[i];
        }
        mr /= n; mg /= n; mb /= n;
        float dev = 0;
        for (int i = 0; i < n; i++) dev += Math.max(Math.abs(r[i] - mr), Math.max(Math.abs(g[i] - mg), Math.abs(b[i] - mb)));
        return Math.round(dev / n);
    }

    /** Where a light and a dark line cover the same text (outlined text answers both), keeps the one with more glyphs. */
    private static List<Line> dropOverlaps(List<Line> lines) {
        Collections.sort(lines, (a, b) -> Integer.compare(b.glyphs, a.glyphs));
        List<Line> kept = new ArrayList<>();
        for (Line line : lines) {
            boolean covered = false;
            for (Line k : kept) {
                int ix = Math.min(k.right, line.right) - Math.max(k.left, line.left);
                int iy = Math.min(k.bottom, line.bottom) - Math.max(k.top, line.top);
                if (ix > 0 && iy > 0 && (long) ix * iy > 0.3f * Math.min((long) line.width() * line.height(), (long) k.width() * k.height())) {
                    covered = true;
                    // The same row (one part found by its glyphs, one by its outline, or grown into each other): keep
                    // all of it.
                    boolean sameRow = iy >= 0.6f * Math.min(k.height(), line.height())
                            && ix >= 0.5f * Math.min(k.width(), line.width())
                            && Math.max(k.height(), line.height()) <= 1.4f * Math.min(k.height(), line.height());
                    if (sameRow) {
                        k.left = Math.min(k.left, line.left); k.right = Math.max(k.right, line.right);
                        k.top = Math.min(k.top, line.top); k.bottom = Math.max(k.bottom, line.bottom);
                    }
                    break;
                }
            }
            if (!covered) kept.add(line);
        }
        return kept;
    }

    /** Joins lines on the same row split at a wide gap (word spaces of letter-spaced fonts, "Name: text"). */
    private static List<Line> joinRows(List<Line> lines) {
        Collections.sort(lines, (a, b) -> Integer.compare(a.left, b.left));
        List<Line> out = new ArrayList<>();
        for (Line line : lines) {
            Line target = null;
            for (Line o : out) {
                int lineH = Math.max(o.height(), line.height());
                int overlap = Math.min(o.bottom, line.bottom) - Math.max(o.top, line.top);
                if (overlap < 0.6f * Math.min(o.height(), line.height())) continue;
                if (Math.max(o.height(), line.height()) > 1.6f * Math.min(o.height(), line.height())) continue;
                int gap = line.left - o.right;
                if (gap <= 4 * lineH) { target = o; break; }
            }
            if (target == null) { out.add(line); continue; }
            target.left = Math.min(target.left, line.left); target.right = Math.max(target.right, line.right);
            target.top = Math.min(target.top, line.top); target.bottom = Math.max(target.bottom, line.bottom);
            target.glyphs += line.glyphs;
        }
        return out;
    }

    private static List<Block> groupBlocks(List<Line> lines, int w, int h) {
        Collections.sort(lines, (a, b) -> Integer.compare(a.top, b.top));
        List<Block> blocks = new ArrayList<>();
        for (Line line : lines) {
            Block target = null;
            for (Block b : blocks) {
                int lineH = Math.max(line.height(), b.lines.get(b.lines.size() - 1).height());
                int gap = line.top - b.bottom;
                boolean overlapsX = Math.min(b.right, line.right) - Math.max(b.left, line.left) > 0;
                Line last = b.lines.get(b.lines.size() - 1);
                boolean similar = Math.max(last.height(), line.height()) <= 1.5f * Math.min(last.height(), line.height());
                if (similar && gap <= lineH * 0.9f && gap > -lineH / 2 && (overlapsX || Math.abs(line.left - b.left) < lineH * 3)) { target = b; break; }
            }
            if (target == null) {
                target = new Block();
                target.left = line.left; target.top = line.top; target.right = line.right; target.bottom = line.bottom;
                target.light = line.light;
                blocks.add(target);
            } else {
                target.left = Math.min(target.left, line.left); target.top = Math.min(target.top, line.top);
                target.right = Math.max(target.right, line.right); target.bottom = Math.max(target.bottom, line.bottom);
            }
            target.lines.add(line);
        }
        return blocks;
    }

    private static void applyAreas(boolean[] mask, int w, int h, float[] areas, boolean exclude) {
        if (areas == null || areas.length < 4) return;
        boolean[] inside = new boolean[w * h];
        for (int a = 0; a + 3 < areas.length; a += 4) {
            int l = clamp(Math.round(areas[a] * w), 0, w), t = clamp(Math.round(areas[a + 1] * h), 0, h);
            int r = clamp(Math.round(areas[a + 2] * w), 0, w), b = clamp(Math.round(areas[a + 3] * h), 0, h);
            for (int y = t; y < b; y++) Arrays.fill(inside, y * w + l, y * w + r, true);
        }
        for (int i = 0; i < mask.length; i++) if (inside[i] == exclude) mask[i] = false;
    }

    private static List<Piece> components(boolean[] mask, int[] argb, int w, int h) {
        int[] label = new int[w * h];
        int[] stack = new int[w * h];
        List<Piece> pieces = new ArrayList<>();
        for (int start = 0; start < mask.length; start++) {
            if (!mask[start] || label[start] != 0) continue;
            Piece p = new Piece();
            pieces.add(p);
            int id = pieces.size();
            int sp = 0;
            stack[sp++] = start;
            label[start] = id;
            while (sp > 0) {
                int i = stack[--sp];
                int x = i % w, y = i / w;
                p.count++;
                if (x < p.minX) p.minX = x; if (x > p.maxX) p.maxX = x;
                if (y < p.minY) p.minY = y; if (y > p.maxY) p.maxY = y;
                int c = argb[i];
                p.r += (c >> 16) & 0xff; p.g += (c >> 8) & 0xff; p.b += c & 0xff;
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = y + dy;
                    if (ny < 0 || ny >= h) continue;
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx;
                        if (nx < 0 || nx >= w) continue;
                        int j = ny * w + nx;
                        if (mask[j] && label[j] == 0) { label[j] = id; stack[sp++] = j; }
                    }
                }
            }
        }
        return pieces;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Separating one block at full resolution

    /** A block split into a background patch (hides the original text) and a text layer, plus each line's ink columns. */
    public static final class Rendered {
        public int width, height;
        /** ARGB, opaque where the original text was (filled from around it), transparent elsewhere. */
        public int[] patch;
        /** ARGB, the text with its outline/shadow; transparent elsewhere. */
        public int[] text;
        /** Line rectangles in this crop's coordinates: left, top, right, bottom per line. */
        public int[] lines;
        /** For each line, which columns (relative to the line's left) contain ink. */
        public List<boolean[]> ink = new ArrayList<>();
    }

    /**
     * Splits a block. {@code crop} is the block's area (with some margin) at full resolution; {@code lineRects} are its
     * lines in the crop's coordinates; {@code scale} is full resolution / detection resolution.
     */
    public static Rendered build(int[] crop, int cw, int ch, int[] lineRects, boolean light, float scale, Params params) {
        int n = cw * ch;
        int[] lum = luminance(crop, n);
        int threshold = params.threshold();
        int maxLineH = 1;
        for (int l = 0; l + 3 < lineRects.length; l += 4) maxLineH = Math.max(maxLineH, lineRects[l + 3] - lineRects[l + 1]);
        // Just wider than a stroke (strokes are up to ~12% of the glyph height). A wider kernel would also report the
        // gaps between glyphs that a glow or outline encloses.
        int radius = clamp(Math.round(maxLineH * 0.07f), 2, 10);
        int[] hat = hat(lum, cw, ch, radius, light);

        boolean[] core = new boolean[n];
        for (int l = 0; l + 3 < lineRects.length; l += 4) {
            int left = clamp(lineRects[l], 0, cw), top = clamp(lineRects[l + 1], 0, ch);
            int right = clamp(lineRects[l + 2], 0, cw), bottom = clamp(lineRects[l + 3], 0, ch);
            for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
                int i = y * cw + x;
                if (hat[i] >= threshold) core[i] = true;
            }
        }
        // Outline / shadow / glow around the glyphs, then one more pixel so the fill starts on clean background.
        int grow = clamp(Math.round(maxLineH * 0.08f), 2, 8);
        // A clear outline of the other polarity right next to the strokes is part of the glyph (white text with a
        // black outline over a white picture is found by its outline).
        int[] other = hat(lum, cw, ch, radius, !light);
        boolean[] near = dilate(core, cw, ch, grow);
        for (int i = 0; i < n; i++) if (near[i] && !core[i] && other[i] >= threshold && inside(lineRects, i % cw, i / cw)) core[i] = true;
        boolean[] area = dilate(core, cw, ch, grow + 1);
        // Distance (in steps of one pixel, square neighbourhood) from the nearest glyph pixel, up to grow.
        byte[] distance = new byte[n];
        boolean[] reach = core;
        for (int d = 1; d <= grow; d++) {
            boolean[] next = dilate(reach, cw, ch, 1);
            for (int i = 0; i < n; i++) if (next[i] && !reach[i]) distance[i] = (byte) d;
            reach = next;
        }

        int[] fill = fill(crop, area, cw, ch, Math.max(3, grow * 2));
        Rendered out = new Rendered();
        out.width = cw;
        out.height = ch;
        out.patch = new int[n];
        out.text = new int[n];
        int soft = Math.max(1, threshold / 3);
        int range = Math.max(1, threshold - soft);
        for (int i = 0; i < n; i++) {
            if (!area[i]) continue;
            int f = fill[i];
            out.patch[i] = 0xff000000 | (f & 0xffffff);
            int c = crop[i];
            int alpha;
            if (core[i]) {
                alpha = 255;
            } else {
                int d = distance[i];
                if (d == 0) continue;
                // Anti-aliased glyph edge right next to a stroke.
                int edge = d == 1 ? clamp(hat[i] - soft, 0, range) * 255 / range : 0;
                // Outline / shadow / glow: kept where it differs from the background, fading with the distance so the
                // square neighbourhood never shows as a box.
                int diff = Math.max(Math.abs(((c >> 16) & 0xff) - ((f >> 16) & 0xff)),
                        Math.max(Math.abs(((c >> 8) & 0xff) - ((f >> 8) & 0xff)), Math.abs((c & 0xff) - (f & 0xff))));
                int contrast = clamp((diff - 12) * 255 / 48, 0, 255);
                int falloff = 255 * (grow + 1 - d) / (grow + 1);
                alpha = Math.max(edge, contrast * falloff / 255);
            }
            if (alpha > 0) out.text[i] = (alpha << 24) | (c & 0xffffff);
        }
        out.lines = lineRects.clone();
        for (int l = 0; l + 3 < lineRects.length; l += 4) {
            int left = clamp(lineRects[l], 0, cw), top = clamp(lineRects[l + 1], 0, ch);
            int right = clamp(lineRects[l + 2], 0, cw), bottom = clamp(lineRects[l + 3], 0, ch);
            boolean[] cols = new boolean[Math.max(0, right - left)];
            for (int x = left; x < right; x++) {
                for (int y = top; y < bottom; y++) if ((out.text[y * cw + x] >>> 24) > 40) { cols[x - left] = true; break; }
            }
            out.ink.add(cols);
        }
        return out;
    }

    /**
     * Fills the pixels under {@code mask} with a blur of the clean pixels around them (normalised box blur, twice), so
     * the original text disappears into a smooth patch without streaks. Pixels too far from any clean pixel get a
     * wider blur.
     */
    private static int[] fill(int[] src, boolean[] mask, int w, int h, int radius) {
        int n = w * h;
        float[] r = new float[n], g = new float[n], b = new float[n], wt = new float[n];
        for (int i = 0; i < n; i++) {
            if (mask[i]) continue;
            int c = src[i];
            r[i] = (c >> 16) & 0xff; g[i] = (c >> 8) & 0xff; b[i] = c & 0xff; wt[i] = 1;
        }
        int[] out = src.clone();
        for (int attempt = 0; attempt < 3; attempt++) {
            float[][] blurred = {r.clone(), g.clone(), b.clone(), wt.clone()};
            for (float[] ch : blurred) { boxBlur(ch, w, h, radius); boxBlur(ch, w, h, radius); }
            boolean missing = false;
            for (int i = 0; i < n; i++) {
                if (!mask[i]) continue;
                float weight = blurred[3][i];
                if (weight < 1e-3f) { missing = true; continue; }
                int rr = clamp(Math.round(blurred[0][i] / weight), 0, 255);
                int gg = clamp(Math.round(blurred[1][i] / weight), 0, 255);
                int bb = clamp(Math.round(blurred[2][i] / weight), 0, 255);
                out[i] = 0xff000000 | (rr << 16) | (gg << 8) | bb;
            }
            if (!missing) break;
            radius *= 3;
        }
        return out;
    }

    /** In-place box blur (sum over the window divided by the window size, edges clamped), rows then columns. */
    private static void boxBlur(float[] v, int w, int h, int radius) {
        float[] tmp = new float[Math.max(w, h)];
        float norm = 1f / (2 * radius + 1);
        for (int y = 0; y < h; y++) {
            int base = y * w;
            float sum = 0;
            for (int k = -radius; k <= radius; k++) sum += v[base + clamp(k, 0, w - 1)];
            for (int x = 0; x < w; x++) {
                tmp[x] = sum * norm;
                sum += v[base + clamp(x + radius + 1, 0, w - 1)] - v[base + clamp(x - radius, 0, w - 1)];
            }
            System.arraycopy(tmp, 0, v, base, w);
        }
        for (int x = 0; x < w; x++) {
            float sum = 0;
            for (int k = -radius; k <= radius; k++) sum += v[clamp(k, 0, h - 1) * w + x];
            for (int y = 0; y < h; y++) {
                tmp[y] = sum * norm;
                sum += v[clamp(y + radius + 1, 0, h - 1) * w + x] - v[clamp(y - radius, 0, h - 1) * w + x];
            }
            for (int y = 0; y < h; y++) v[y * w + x] = tmp[y];
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Layout of the enlarged text

    /** One enlarged piece of a line: source rectangle in the crop, destination in screen coordinates. */
    public static final class Placement {
        public int srcLeft, srcTop, srcRight, srcBottom;
        public float dstLeft, dstTop, dstRight, dstBottom;
    }

    /** A block ready to draw: its split pixels and where its crop sits on screen. */
    public static final class Placed {
        public Rendered rendered;
        /** Screen position of the crop's (0, 0) and screen pixels per crop pixel. */
        public float originX, originY, toScreen;
        public List<Placement> placements = Collections.emptyList();

        float textLeft() {
            float left = Float.MAX_VALUE;
            for (int l = 0; l + 3 < rendered.lines.length; l += 4) left = Math.min(left, originX + rendered.lines[l] * toScreen);
            return left;
        }
        float textTop() { return originY + rendered.lines[1] * toScreen; }
        float textRight() {
            float right = 0;
            for (int l = 0; l + 3 < rendered.lines.length; l += 4) right = Math.max(right, originX + rendered.lines[l + 2] * toScreen);
            return right;
        }
    }

    /**
     * Lays all blocks out with one zoom (the largest up to {@code maxZoom} at which everything fits), so a name and
     * its dialogue grow alike. Each block keeps its left edge and line spacing, wraps at gaps between glyphs
     * (preferring word gaps) at the screen edge, and starts below the enlarged blocks above it that it overlaps
     * horizontally. Fills each block's {@link Placed#placements}; returns the zoom used (1 = nothing to enlarge).
     */
    public static float layoutAll(List<Placed> blocks, float screenW, float screenH, float maxZoom) {
        List<Placed> sorted = new ArrayList<>(blocks);
        Collections.sort(sorted, (a, b) -> Float.compare(a.textTop(), b.textTop()));
        for (Placed p : blocks) p.placements = Collections.emptyList();
        if (sorted.isEmpty()) return 1f;
        float margin = screenW * 0.015f;
        for (float zoom = maxZoom; zoom >= 1.1f; zoom -= 0.1f) {
            boolean ok = true;
            List<float[]> taken = new ArrayList<>(); // left, right, bottom of enlarged blocks placed so far
            List<List<Placement>> result = new ArrayList<>();
            for (Placed p : sorted) {
                float left = p.textLeft(), right = p.textRight();
                float top = p.textTop();
                for (float[] t : taken) if (Math.min(t[1], left + (right - left) * zoom) > Math.max(t[0], left)) top = Math.max(top, t[2] + margin * 0.3f);
                List<Placement> pl = tryLayout(p.rendered, p.originX, p.toScreen, left, top, zoom, screenW - margin - left);
                if (pl == null) { ok = false; break; }
                float bottom = top, maxRight = left;
                for (Placement q : pl) { bottom = Math.max(bottom, q.dstBottom); maxRight = Math.max(maxRight, q.dstRight); }
                if (bottom > screenH - margin) {
                    // Move up into the space above, as long as it stays below what was placed before.
                    float floor = 0;
                    for (float[] t : taken) if (Math.min(t[1], maxRight) > Math.max(t[0], left)) floor = Math.max(floor, t[2]);
                    float shift = bottom - (screenH - margin);
                    if (top - shift < floor) { ok = false; break; }
                    for (Placement q : pl) { q.dstTop -= shift; q.dstBottom -= shift; }
                    bottom -= shift;
                }
                taken.add(new float[]{left, maxRight, bottom});
                result.add(pl);
            }
            if (!ok) continue;
            for (int i = 0; i < sorted.size(); i++) sorted.get(i).placements = result.get(i);
            return zoom;
        }
        return 1f;
    }

    private static List<Placement> tryLayout(Rendered block, float originX, float toScreen, float left, float top,
                                             float zoom, float availW) {
        int count = block.lines.length / 4;
        float s = toScreen * zoom;
        List<Placement> out = new ArrayList<>();
        float y = top;
        int firstTop = block.lines[1];
        float prevBottomSrc = firstTop;
        for (int l = 0; l < count; l++) {
            int lx = block.lines[l * 4], ly = block.lines[l * 4 + 1], rx = block.lines[l * 4 + 2], by = block.lines[l * 4 + 3];
            int lineH = by - ly;
            if (lineH <= 0 || rx <= lx) continue;
            if (l > 0) y += Math.max(0, ly - prevBottomSrc) * s; // keep the original spacing between lines, scaled
            boolean[] ink = block.ink.get(l);
            // Indentation relative to the block's left edge, scaled.
            float indent = (originX + lx * toScreen - left) * zoom;
            int start = lx;
            boolean firstPiece = true;
            while (start < rx) {
                // Skip leading empty columns of a wrapped piece.
                while (!firstPiece && start < rx && !ink[start - lx]) start++;
                if (start >= rx) break;
                float x0 = left + (firstPiece ? indent : 0);
                int maxCols = (int) Math.floor((availW - (x0 - left)) / s);
                if (maxCols < lineH) return null; // not even one glyph fits
                int end = rx;
                if (end - start > maxCols) end = breakPoint(ink, lx, start, start + maxCols, lineH);
                Placement p = new Placement();
                p.srcLeft = start; p.srcTop = ly; p.srcRight = end; p.srcBottom = by;
                p.dstLeft = x0; p.dstTop = y;
                p.dstRight = x0 + (end - start) * s; p.dstBottom = y + lineH * s;
                out.add(p);
                y += lineH * s;
                start = end;
                firstPiece = false;
            }
            prevBottomSrc = by;
        }
        return out;
    }

    /** Where to wrap a line piece that must end by {@code limit}: the last wide gap (a word space), else any gap. */
    private static int breakPoint(boolean[] ink, int lineLeft, int start, int limit, int lineH) {
        int minWord = Math.max(2, lineH / 4);
        int lowest = start + (limit - start) / 3;
        int anyGap = -1;
        int runEnd = -1; // exclusive end of the empty run being scanned
        for (int x = limit - 1; x >= lowest; x--) {
            boolean empty = !ink[x - lineLeft];
            if (empty && runEnd < 0) runEnd = x + 1;
            if (!empty) { runEnd = -1; continue; }
            boolean gapStart = x == lowest || ink[x - 1 - lineLeft];
            if (!gapStart) continue;
            if (runEnd - x >= minWord) return x;
            if (anyGap < 0) anyGap = x;
        }
        return anyGap > start ? anyGap : limit;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Telling dialogue from things that only look like text

    /**
     * Keeps what was detected in earlier frames and lets through only text that behaves like dialogue: a line counts
     * once it appears or changes (typing out, next line) while the area around it stays still. Details of a picture,
     * signs drawn in a CG and menu buttons never do that, so they are not enlarged. Where confirmed text was seen is
     * remembered ("slots", saved per game), so a box that fades in later with its text is accepted right away.
     */
    public static final class Tracker {
        private static final int MAX_SLOTS = 24;
        private int[] prevLum;
        private int prevW, prevH;
        private List<Line> prevLines = new ArrayList<>();
        private boolean[] prevConfirmed = new boolean[0];
        /** Learned text positions as fractions of the frame: left, top, height per slot, newest last. */
        private final ArrayList<float[]> slots = new ArrayList<>();
        private boolean slotsChanged;

        public synchronized float[] slots() {
            float[] out = new float[slots.size() * 3];
            for (int i = 0; i < slots.size(); i++) System.arraycopy(slots.get(i), 0, out, i * 3, 3);
            return out;
        }

        public synchronized void setSlots(float[] values) {
            slots.clear();
            if (values == null) return;
            for (int i = 0; i + 2 < values.length && slots.size() < MAX_SLOTS; i += 3) slots.add(new float[]{values[i], values[i + 1], values[i + 2]});
        }

        /** Whether new slots were learned since the last call (time to save them). */
        public boolean takeSlotsChanged() {
            boolean changed = slotsChanged;
            slotsChanged = false;
            return changed;
        }

        public void reset() {
            prevLum = null;
            prevLines = new ArrayList<>();
            prevConfirmed = new boolean[0];
        }

        /** Filters {@code blocks} (detected in this {@code argb} frame) down to confirmed text. */
        public List<Block> update(int[] argb, int w, int h, List<Block> blocks, boolean confirmAll) {
            int[] lum = luminance(argb, w * h);
            boolean comparable = prevLum != null && prevW == w && prevH == h;
            List<Line> lines = new ArrayList<>();
            for (Block b : blocks) lines.addAll(b.lines);
            boolean[] confirmed = new boolean[lines.size()];
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (confirmAll) { confirmed[i] = true; continue; }
                int match = -1;
                boolean same = false, prefix = false;
                for (int j = 0; j < prevLines.size(); j++) {
                    Line old = prevLines.get(j);
                    int overlap = Math.min(old.bottom, line.bottom) - Math.max(old.top, line.top);
                    if (overlap < 0.6f * Math.min(old.height(), line.height()) || Math.abs(old.left - line.left) > line.height()) continue;
                    match = j;
                    same = similar(old.signature, line.signature, false);
                    prefix = !same && similar(old.signature, line.signature, true);
                    break;
                }
                boolean wasConfirmed = match >= 0 && prevConfirmed[match];
                if (wasConfirmed && (same || prefix)) confirmed[i] = true;
                else if (inSlot(line, w, h)) confirmed[i] = true;
                else if (!same && comparable && stillAround(lum, line, lines, w, h)) confirmed[i] = true;
                if (confirmed[i] && !(match >= 0 && same)) learn(line, w, h);
            }
            prevLum = lum;
            prevW = w;
            prevH = h;
            prevLines = lines;
            prevConfirmed = confirmed;

            // A block counts if any of its lines does (the speaker's name, the other lines of a paragraph).
            List<Block> out = new ArrayList<>();
            int index = 0;
            for (Block b : blocks) {
                boolean any = false;
                for (int k = 0; k < b.lines.size(); k++) any |= confirmed[index + k];
                index += b.lines.size();
                if (any) out.add(b);
            }
            return out;
        }

        private synchronized boolean inSlot(Line line, int w, int h) {
            for (float[] s : slots) {
                float sh = s[2] * h;
                if (Math.abs(line.left - s[0] * w) <= sh && Math.abs(line.top - s[1] * h) <= sh * 0.5f && Math.abs(line.height() - sh) <= sh * 0.3f) return true;
            }
            return false;
        }

        private synchronized void learn(Line line, int w, int h) {
            if (inSlot(line, w, h)) return;
            if (slots.size() >= MAX_SLOTS) slots.remove(0);
            slots.add(new float[]{line.left / (float) w, line.top / (float) h, line.height() / (float) h});
            slotsChanged = true;
        }

        /** Whether the surroundings of {@code line} (outside every text line) barely changed since the last frame. */
        private boolean stillAround(int[] lum, Line line, List<Line> lines, int w, int h) {
            int lh = line.height();
            int left = Math.max(0, line.left - 2 * lh), right = Math.min(w, line.right + 2 * lh);
            int top = Math.max(0, line.top - lh * 3 / 2), bottom = Math.min(h, line.bottom + lh * 3 / 2);
            int counted = 0, changed = 0, total = 0;
            for (int y = top; y < bottom; y += 2) for (int x = left; x < right; x += 2) {
                total++;
                if (covered(lines, x, y) || covered(prevLines, x, y)) continue;
                counted++;
                if (Math.abs(lum[y * w + x] - prevLum[y * w + x]) > 20) changed++;
            }
            return counted >= total * 0.3f && changed <= counted * 0.12f;
        }

        private static boolean covered(List<Line> lines, int x, int y) {
            for (Line l : lines) {
                int pad = l.height() / 3;
                if (x >= l.left - pad && x < l.right + pad && y >= l.top - pad && y < l.bottom + pad) return true;
            }
            return false;
        }

        /** Same ink pattern (or, with {@code prefix}, the old line is the start of the new one: text typing out). */
        private static boolean similar(int[] a, int[] b, boolean prefix) {
            int n = prefix ? Math.min(a.length, b.length) : Math.max(a.length, b.length);
            if (n == 0) return false;
            if (!prefix && Math.abs(a.length - b.length) > Math.max(1, n / 10)) return false;
            long diff = 0, sum = 0;
            for (int i = 0; i < n; i++) {
                int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
                diff += Math.abs(x - y);
                sum += x + y;
            }
            return sum > 0 && diff <= 0.2f * sum;
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Image helpers

    private static int[] luminance(int[] argb, int n) {
        int[] lum = new int[n];
        for (int i = 0; i < n; i++) {
            int c = argb[i];
            lum[i] = (((c >> 16) & 0xff) * 77 + ((c >> 8) & 0xff) * 150 + (c & 0xff) * 29) >> 8;
        }
        return lum;
    }

    /** Top-hat (light) or black-hat (dark) with a square of side 2*radius+1. */
    private static int[] hat(int[] lum, int w, int h, int radius, boolean light) {
        int[] tmp;
        if (light) {
            tmp = morph(morph(lum, w, h, radius, false), w, h, radius, true); // opening
            for (int i = 0; i < tmp.length; i++) tmp[i] = lum[i] - tmp[i];
        } else {
            tmp = morph(morph(lum, w, h, radius, true), w, h, radius, false); // closing
            for (int i = 0; i < tmp.length; i++) tmp[i] = tmp[i] - lum[i];
        }
        return tmp;
    }

    /** Square min (erosion) or max (dilation) filter, separable, van Herk / Gil-Werman (constant time per pixel). */
    private static int[] morph(int[] src, int w, int h, int radius, boolean max) {
        int k = 2 * radius + 1;
        int longest = Math.max(w, h) + 2 * radius + k;
        int[] g = new int[longest], hh = new int[longest];
        int[] rows = new int[w * h], out = new int[w * h];
        for (int y = 0; y < h; y++) filter1d(src, rows, y * w, 1, w, radius, max, g, hh);
        for (int x = 0; x < w; x++) filter1d(rows, out, x, w, h, radius, max, g, hh);
        return out;
    }

    private static void filter1d(int[] src, int[] dst, int start, int step, int n, int r, boolean max, int[] g, int[] h) {
        int k = 2 * r + 1;
        int pad = max ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        int m = n + 2 * r;
        m = ((m + k - 1) / k) * k;
        for (int j = 0; j < m; j++) {
            int idx = j - r;
            int v = idx >= 0 && idx < n ? src[start + idx * step] : pad;
            g[j] = j % k == 0 ? v : (max ? Math.max(g[j - 1], v) : Math.min(g[j - 1], v));
        }
        for (int j = m - 1; j >= 0; j--) {
            int idx = j - r;
            int v = idx >= 0 && idx < n ? src[start + idx * step] : pad;
            h[j] = (j % k == k - 1 || j == m - 1) ? v : (max ? Math.max(h[j + 1], v) : Math.min(h[j + 1], v));
        }
        for (int i = 0; i < n; i++) {
            int a = h[i], b = g[i + k - 1];
            dst[start + i * step] = max ? Math.max(a, b) : Math.min(a, b);
        }
    }

    private static boolean[] dilate(boolean[] mask, int w, int h, int radius) {
        int[] v = new int[mask.length];
        for (int i = 0; i < v.length; i++) v[i] = mask[i] ? 1 : 0;
        int[] d = morph(v, w, h, radius, true);
        boolean[] out = new boolean[mask.length];
        for (int i = 0; i < out.length; i++) out[i] = d[i] > 0;
        return out;
    }

    private static boolean inside(int[] rects, int x, int y) {
        for (int l = 0; l + 3 < rects.length; l += 4) if (x >= rects[l] && x < rects[l + 2] && y >= rects[l + 1] && y < rects[l + 3]) return true;
        return false;
    }

    static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
