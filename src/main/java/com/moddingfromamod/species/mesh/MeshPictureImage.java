package com.moddingfromamod.species.mesh;

import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * The picture handling of the named-character picture step (the prototype's {@code refpics22.py}): a downloaded
 * picture read to non-premultiplied ARGB, its "is it a cut-out" check (a PNG with an alpha channel or a palette, a
 * GIF, or a WebP with alpha), laid on white, and the numbered contact sheet Ember picks from (each picture shrunk by
 * our own area average to fit its cell). Written for the JDK's {@code javax.imageio}; Minecraft-free.
 *
 * <p>The contact sheet only feeds Ember's pick, so it is not held to the Python's pixels: {@code MeshPictureTest}
 * checks its size, its layout and that it looks like the Python's sheet to within a few levels. The number in each
 * cell's black corner is drawn from a small built-in digit font (a server has no fonts to rely on). WebP (every Fandom
 * thumbnail) is read with the core's bundled TwelveMonkeys reader.
 */
public final class MeshPictureImage {

    private MeshPictureImage() {}

    /** Whether WebP can be read. Fandom serves its thumbnails as WebP whatever is asked for (measured 2026-12-25);
     *  ImageIO cannot read it without the core's bundled TwelveMonkeys reader, which the core's
     *  {@code ReferenceImages} registers (through Minecraft's classloaders) when it is first touched. */
    public static final boolean WEBP = com.moddingfromamod.reference.ReferenceImages.TYPES.contains("image/webp");

    /** A picture as non-premultiplied ARGB, and whether its file is of a kind that can be a cut-out (it carries alpha
     *  or a palette). */
    public record Rgba(int width, int height, int[] argb, boolean cutoutMode) {}

    /** Reads a picture to ARGB; IOException when it is not a picture Java can read. */
    public static Rgba decode(byte[] bytes) throws IOException {
        BufferedImage im = ImageIO.read(new ByteArrayInputStream(bytes));
        if (im == null) {
            throw new IOException("cannot identify image file");
        }
        int w = im.getWidth();
        int h = im.getHeight();
        int[] out = new int[w * h];
        ColorModel cm = im.getColorModel();
        Raster r = im.getRaster();
        if (cm instanceof IndexColorModel icm) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    out[y * w + x] = icm.getRGB(r.getSample(x, y, 0));
                }
            }
        } else if (cm instanceof ComponentColorModel) {
            // the raster's own samples, never getRGB (which runs a grey picture through a linear colour space)
            int nb = r.getNumBands();
            int[] bits = cm.getComponentSize();
            int[] s = new int[nb];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    for (int b = 0; b < nb; b++) {
                        int v = r.getSample(x, y, b);
                        s[b] = bits[b] > 8 ? v >>> (bits[b] - 8) : bits[b] < 8 ? v * 255 / ((1 << bits[b]) - 1) : v;
                    }
                    int rr, gg, bb, aa;
                    switch (nb) {
                        case 1 -> { rr = gg = bb = s[0]; aa = 255; }
                        case 2 -> { rr = gg = bb = s[0]; aa = s[1]; }
                        case 3 -> { rr = s[0]; gg = s[1]; bb = s[2]; aa = 255; }
                        default -> { rr = s[0]; gg = s[1]; bb = s[2]; aa = s[3]; }
                    }
                    out[y * w + x] = aa << 24 | rr << 16 | gg << 8 | bb;
                }
            }
        } else {
            im.getRGB(0, 0, w, h, out, 0, w);
        }
        return new Rgba(w, h, out, isWebp(bytes) ? cm.hasAlpha() : cutoutMode(bytes));
    }

    static boolean isWebp(byte[] b) {
        return b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E'
                && b[10] == 'B' && b[11] == 'P';
    }

    /** The file can be a cut-out: a PNG of colour type 6 (RGB + alpha), 4 (grey + alpha) or 3 (palette), or a GIF. A
     *  WebP is judged from the decoded picture instead (whether it carries alpha). */
    static boolean cutoutMode(byte[] b) {
        if (b.length > 25 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            int type = b[25] & 0xff;
            return type == 6 || type == 4 || type == 3;
        }
        return b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8';
    }

    /** The picture laid on opaque white: each channel {@code c * a + 255 * (255 - a)}, divided by 255 and rounded.
     *  -> 0xRRGGBB pixels. */
    public static int[] onWhite(Rgba im) {
        int[] out = new int[im.argb().length];
        for (int i = 0; i < out.length; i++) {
            int p = im.argb()[i];
            int a = p >>> 24;
            int rgb = 0;
            for (int sh = 16; sh >= 0; sh -= 8) {
                int c = (p >>> sh) & 0xff;
                int v = (c * a + 255 * (255 - a) + 127) / 255;
                rgb |= v << sh;
            }
            out[i] = rgb;
        }
        return out;
    }

    /** Writes 0xRRGGBB pixels as an RGB PNG. */
    public static void writePng(int[] rgb, int w, int h, Path to) throws IOException {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        im.setRGB(0, 0, w, h, rgb, 0, w);
        Files.createDirectories(to.toAbsolutePath().getParent());
        if (!ImageIO.write(im, "png", to.toFile())) {
            throw new IOException("no PNG writer");
        }
    }

    /** An RGB picture: 0xRRGGBB pixels. */
    public record Rgb(int width, int height, int[] rgb) {}

    // ------------------------------------------------------------------ the contact sheet

    static final int CELL = 220;
    static final int COLS = 4;

    /** The numbered contact sheet: 4 columns of 220 px cells, each picture fitted in 196 px
     *  ({@link #thumbnail}), centred under a 20 px band, its number in a black box at the cell's corner. */
    public static Rgb contactSheet(List<Rgb> pictures) {
        int rows = (pictures.size() + COLS - 1) / COLS;
        int sw = COLS * CELL;
        int sh = rows * CELL;
        int[] sheet = new int[sw * sh];
        java.util.Arrays.fill(sheet, 0xffffff);
        for (int i = 0; i < pictures.size(); i++) {
            Rgb t = thumbnail(pictures.get(i), CELL - 24, CELL - 24);
            int x = (i % COLS) * CELL;
            int y = (i / COLS) * CELL;
            int px = x + Math.floorDiv(CELL - t.width(), 2);
            int py = y + 20 + Math.floorDiv(CELL - 24 - t.height(), 2);
            for (int yy = 0; yy < t.height(); yy++) {
                for (int xx = 0; xx < t.width(); xx++) {
                    int sx = px + xx;
                    int sy = py + yy;
                    if (sx >= 0 && sy >= 0 && sx < sw && sy < sh) {
                        sheet[sy * sw + sx] = t.rgb()[yy * t.width() + xx];
                    }
                }
            }
            for (int yy = y; yy <= y + 18; yy++) {
                for (int xx = x; xx <= x + 26; xx++) {
                    sheet[yy * sw + xx] = 0;
                }
            }
            drawNumber(sheet, sw, x + 4, y + 3, Integer.toString(i + 1), 0xffff00);
        }
        return new Rgb(sw, sh, sheet);
    }

    /** A 5x9 digit font (each row 5 bits, high bit left), drawn 1:1. */
    private static final int[][] DIGITS = {
        {14, 17, 17, 19, 21, 25, 17, 17, 14}, {4, 12, 4, 4, 4, 4, 4, 4, 14}, {14, 17, 1, 1, 2, 4, 8, 16, 31},
        {31, 1, 2, 4, 14, 1, 1, 17, 14}, {2, 6, 10, 18, 18, 31, 2, 2, 2}, {31, 16, 16, 30, 1, 1, 1, 17, 14},
        {6, 8, 16, 30, 17, 17, 17, 17, 14}, {31, 1, 1, 2, 2, 4, 4, 8, 8}, {14, 17, 17, 17, 14, 17, 17, 17, 14},
        {14, 17, 17, 17, 15, 1, 1, 2, 12}};

    private static void drawNumber(int[] px, int w, int x0, int y0, String n, int colour) {
        for (int k = 0; k < n.length(); k++) {
            int[] g = DIGITS[n.charAt(k) - '0'];
            for (int row = 0; row < g.length; row++) {
                for (int col = 0; col < 5; col++) {
                    if ((g[row] >> (4 - col) & 1) != 0) {
                        int x = x0 + k * 6 + col;
                        int y = y0 + 2 + row;
                        if (x < w && y * w + x < px.length) {
                            px[y * w + x] = colour;
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ fitting a picture into a cell

    /** The picture shrunk to fit inside {@code maxW x maxH} with its shape kept (never enlarged): each side is the
     *  original times the smaller of the two ratios, rounded, at least 1 px. The shrink is an area average. */
    public static Rgb thumbnail(Rgb im, int maxW, int maxH) {
        int w = im.width();
        int h = im.height();
        if (w <= maxW && h <= maxH) {
            return im;
        }
        double k = Math.min((double) maxW / w, (double) maxH / h);
        int tw = Math.min(maxW, Math.max(1, (int) Math.round(w * k)));
        int th = Math.min(maxH, Math.max(1, (int) Math.round(h * k)));
        return shrink(im, tw, th);
    }

    /** Shrinks a picture to {@code ow x oh} by area averaging: every output pixel is the mean of the source area it
     *  covers, a source pixel cut by the output pixel's edge counted by the fraction inside it. One pass across, one
     *  down, in doubles, rounded at the end. For shrinking only (an output side no larger than the source's). */
    static Rgb shrink(Rgb im, int ow, int oh) {
        int w = im.width();
        int h = im.height();
        Span[] across = spans(w, ow);
        Span[] down = spans(h, oh);
        int[] src = im.rgb();
        // across: h rows of ow pixels, three channels each
        double[] mid = new double[h * ow * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < ow; x++) {
                Span s = across[x];
                double r = 0;
                double g = 0;
                double b = 0;
                for (int i = 0; i < s.weight().length; i++) {
                    int p = src[y * w + s.first() + i];
                    double f = s.weight()[i];
                    r += f * (p >>> 16 & 0xff);
                    g += f * (p >>> 8 & 0xff);
                    b += f * (p & 0xff);
                }
                int o = (y * ow + x) * 3;
                mid[o] = r;
                mid[o + 1] = g;
                mid[o + 2] = b;
            }
        }
        int[] out = new int[ow * oh];
        for (int y = 0; y < oh; y++) {
            Span s = down[y];
            for (int x = 0; x < ow; x++) {
                double r = 0;
                double g = 0;
                double b = 0;
                for (int i = 0; i < s.weight().length; i++) {
                    int o = ((s.first() + i) * ow + x) * 3;
                    double f = s.weight()[i];
                    r += f * mid[o];
                    g += f * mid[o + 1];
                    b += f * mid[o + 2];
                }
                out[y * ow + x] = level(r) << 16 | level(g) << 8 | level(b);
            }
        }
        return new Rgb(ow, oh, out);
    }

    /** The source pixels one output pixel covers along one side: the first, and each one's share (summing to 1). */
    private record Span(int first, double[] weight) {}

    private static Span[] spans(int in, int out) {
        double step = (double) in / out;
        Span[] spans = new Span[out];
        for (int o = 0; o < out; o++) {
            double lo = o * step;
            double hi = Math.min(in, (o + 1) * step);
            int first = (int) Math.floor(lo);
            int last = Math.min(in - 1, (int) Math.ceil(hi) - 1);
            double[] wt = new double[last - first + 1];
            for (int i = first; i <= last; i++) {
                wt[i - first] = (Math.min(hi, i + 1) - Math.max(lo, i)) / (hi - lo);
            }
            spans[o] = new Span(first, wt);
        }
        return spans;
    }

    private static int level(double v) {
        long r = Math.round(v);
        return r < 0 ? 0 : (int) Math.min(255, r);
    }
}
