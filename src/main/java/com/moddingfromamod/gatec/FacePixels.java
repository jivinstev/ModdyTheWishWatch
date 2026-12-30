package com.moddingfromamod.gatec;

/**
 * <b>Which face-coloured pixels are the creature's</b> (#171, #188). Its eyes are near black, and so is the
 * far edge of the stage's floor when a starved client draws it unlit: a strip at the horizon, touching his hair on both
 * sides (filmed 2026-12-30, the creature itself drawn right). {@code vanillapitch} then read 1079 "face" pixels from row
 * 126 where a good frame has 240 from row 216 ("the head did not tilt up"), and {@code vanillahair}'s face box grew over
 * the hair. An eye is set in skin (or, on the fault that film looks for, shows through hair); a patch of floor borders on
 * floor. So a patch of face-coloured pixels counts when at least half of what surrounds it is skin or hair.
 *
 * <p>Pure: colours in, a mask out.
 */
final class FacePixels {

    private FacePixels() {
    }

    /** True where a pixel is face-coloured and belongs to the creature. */
    static boolean[][] of(int[][] px) {
        int h = px.length;
        int w = px[0].length;
        boolean[][] out = new boolean[h][w];
        boolean[][] seen = new boolean[h][w];
        int[] patch = new int[h * w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (seen[y][x] || !VanillaHairClientTest.Census.isFace(px[y][x])) {
                    continue;
                }
                int n = 0;
                int around = 0;
                int creature = 0;
                patch[n++] = y * w + x;
                seen[y][x] = true;
                for (int i = 0; i < n; i++) {
                    int py = patch[i] / w;
                    int px0 = patch[i] % w;
                    for (int d = 0; d < 4; d++) {
                        int ny = py + (d == 0 ? 1 : d == 1 ? -1 : 0);
                        int nx = px0 + (d == 2 ? 1 : d == 3 ? -1 : 0);
                        if (ny < 0 || nx < 0 || ny >= h || nx >= w) {
                            around++;
                        } else if (VanillaHairClientTest.Census.isFace(px[ny][nx])) {
                            if (!seen[ny][nx]) {
                                seen[ny][nx] = true;
                                patch[n++] = ny * w + nx;
                            }
                        } else {
                            around++;
                            if (VanillaHairClientTest.Census.isSkin(px[ny][nx]) || VanillaHairClientTest.Census.isHair(px[ny][nx])) {
                                creature++;
                            }
                        }
                    }
                }
                if (creature * 2 >= around) {
                    for (int i = 0; i < n; i++) {
                        out[patch[i] / w][patch[i] % w] = true;
                    }
                }
            }
        }
        return out;
    }
}
