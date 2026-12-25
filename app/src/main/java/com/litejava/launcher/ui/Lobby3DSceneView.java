package com.litejava.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewConfiguration;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Full-bleed native OpenGL ES Minecraft valley lobby.
 *
 * A natural rolling valley, layered snow-covered mountain ranges, sunset atmosphere,
 * textured trees and cliffs, animated river and waterfalls, directional lighting,
 * horizon fog, feathered cast shadows, and an articulated grounded player avatar.
 */
public final class Lobby3DSceneView extends GLSurfaceView {
    public interface OnStationClickListener { void onStationClick(int stationIndex); }
    public interface OnSceneLoadListener { void onSceneLoad(int progress, String detail); }

    private OnStationClickListener stationClickListener;
    private OnSceneLoadListener sceneLoadListener;
    private float touchDownX, touchDownY;
    private float lastX, lastY;
    private long previousMoveNs;
    private boolean touchStartedOnCharacter;
    private final int touchSlopPx;
    private final LobbyRenderer renderer;
    private final ScaleGestureDetector scaleDetector;

    public Lobby3DSceneView(Context context, Bitmap skinBitmap, boolean cape) {
        super(context);
        touchSlopPx = Math.max(18, ViewConfiguration.get(context).getScaledTouchSlop());
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        setZOrderMediaOverlay(true);
        setPreserveEGLContextOnPause(false);

        renderer = new LobbyRenderer(skinBitmap, cape);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_CONTINUOUSLY);
        setClickable(true);
        setFocusable(true);
        setKeepScreenOn(false);

        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector detector) {
                        renderer.zoom(detector.getScaleFactor());
                        return true;
                    }
                });
    }

    public void setTexture(Bitmap bitmap, boolean cape) {
        renderer.setTexture(bitmap, cape);
    }

    public void setStationBitmaps(Bitmap[] bitmaps) {
        Bitmap[] snapshot = bitmaps == null ? new Bitmap[4] : bitmaps.clone();
        queueEvent(() -> renderer.setStationBitmaps(snapshot));
    }

    public void setOnStationClickListener(OnStationClickListener listener) {
        stationClickListener = listener;
    }

    public void setSceneLoadListener(OnSceneLoadListener listener) {
        sceneLoadListener = listener;
        renderer.setSceneLoadListener(listener);
    }

    public void setEffectsEnabled(boolean enabled) {
        renderer.setEffectsEnabled(enabled);
    }

    public void setShadowsEnabled(boolean enabled) {
        renderer.setShadowsEnabled(enabled);
    }

    public void releaseRendererResources() {
        queueEvent(renderer::releaseGlResources);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = event.getX();
            lastY = event.getY();
            touchDownX = lastX;
            touchDownY = lastY;
            touchStartedOnCharacter = lastX < getWidth() * 0.56f
                    && lastY > getHeight() * 0.16f
                    && lastY < getHeight() * 0.92f;
            previousMoveNs = SystemClock.elapsedRealtimeNanos();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float x = event.getX();
            float y = event.getY();
            long now = SystemClock.elapsedRealtimeNanos();
            float dx = x - lastX;
            float dy = y - lastY;
            renderer.rotate(dx * 0.45f, dy * 0.28f, touchStartedOnCharacter);
            long elapsed = Math.max(1L, now - previousMoveNs);
            renderer.setInertia((dx * 0.45f) * 1_000_000_000f / elapsed, touchStartedOnCharacter);
            previousMoveNs = now;
            lastX = x;
            lastY = y;
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            float travel = (float) Math.hypot(event.getX() - touchDownX, event.getY() - touchDownY);
            if (action == MotionEvent.ACTION_UP && travel <= touchSlopPx) {
                int station = renderer.hitStation(event.getX(), event.getY(), getWidth(), getHeight());
                if (station >= 0 && stationClickListener != null) {
                    renderer.triggerStationPulse(station);
                    stationClickListener.onStationClick(station);
                } else {
                    performClick();
                }
            } else {
                performClick();
            }
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override public void onResume() {
        super.onResume();
        requestRender();
    }

    // -------------------------------------------------------------------------
    // Geometry & Atlas definitions
    // -------------------------------------------------------------------------

    private static final class UvRect {
        final float x, y, w, h;
        UvRect(float x, float y, float w, float h) { this.x = x; this.y = y; this.w = w; this.h = h; }
    }

    private static final class Mesh {
        FloatBuffer buffer;
        int vertexCount;
        Mesh(FloatBuffer buffer, int vertexCount) { this.buffer = buffer; this.vertexCount = vertexCount; }
    }

    private static final class PartMesh {
        Mesh base;
        Mesh overlay;
        final float px, py, pz;
        PartMesh(float px, float py, float pz) { this.px = px; this.py = py; this.pz = pz; }
    }

    private static final class Atlas {
        static final int GRID = 8;
        static final int TILE_PX = 16;
        static final int SIZE_PX = GRID * TILE_PX;

        static final int GRASS_TOP = 0;
        static final int GRASS_SIDE = 1;
        static final int DIRT = 2;
        static final int STONE = 3;
        static final int COBBLE = 4;
        static final int STONE_BRICK = 5;
        static final int SNOW = 6;
        static final int OAK_LOG = 7;
        static final int OAK_PLANKS = 8;
        static final int LEAVES_OAK = 9;
        static final int OBSIDIAN = 10;
        static final int LANTERN = 11;
        static final int PEDESTAL_RUNE = 12;
        static final int WATER = 13;
        static final int PORTAL = 14;
        static final int MOSSY_BRICK = 15;
        static final int EMERALD = 16;
        static final int LEAVES_SPRUCE = 17;
        static final int SAND = 18;
        static final int WHITE_GLOW = 19;
        static final int DARK_WOOD = 20;
        static final int ACCENT_MODS = 21;
        static final int ACCENT_SHADERS = 22;
        static final int ACCENT_PACKS = 23;
        static final int ACCENT_WORLDS = 24;
        static final int FLOWER_RED = 25;
        static final int FLOWER_GOLD = 26;
        static final int GRASS_TUFT = 27;
        static final int FLOWER_VIOLET = 28;
        static final int LILY_PAD = 29;
        static final int CLOUD = 30;
        static final int PEDESTAL_TOP = 31;

        static Bitmap build() {
            int[] pixels = new int[SIZE_PX * SIZE_PX];
            Random rng = new Random(133742L);
            for (int tile = 0; tile < 32; tile++) {
                int tx = (tile % GRID) * TILE_PX;
                int ty = (tile / GRID) * TILE_PX;
                paintTile(pixels, tx, ty, tile, rng);
            }
            return Bitmap.createBitmap(pixels, SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888);
        }

        private static void setPx(int[] p, int ox, int oy, int x, int y, int argb) {
            if (x < 0 || x >= TILE_PX || y < 0 || y >= TILE_PX) return;
            p[(oy + y) * SIZE_PX + (ox + x)] = argb;
        }

        private static int rgb(int r, int g, int b) {
            return (0xFF << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }

        private static int rgba(int r, int g, int b, int a) {
            return (clamp(a) << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }

        private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

        private static int shade(int r, int g, int b, int delta) {
            return rgb(r + delta, g + delta, b + delta);
        }

        private static void paintTile(int[] p, int ox, int oy, int tile, Random rng) {
            switch (tile) {
                case GRASS_TOP:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(34) - 17;
                        int blade = ((x * 5 + y * 3) % 7 == 0) ? 14 : 0;
                        setPx(p, ox, oy, x, y, rgb(92 + n + blade / 2, 166 + n + blade, 64 + n / 2));
                    }
                    break;
                case GRASS_SIDE:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int lip = 3 + ((x * 3 + 1) % 3) + (x % 5 == 0 ? 1 : 0);
                        int n = rng.nextInt(26) - 13;
                        if (y < lip) {
                            int tip = (y == lip - 1) ? -22 : (y == 0 ? 14 : 0);
                            setPx(p, ox, oy, x, y, rgb(88 + n + tip, 162 + n + tip, 62 + n / 2));
                        } else {
                            int peb = (rng.nextInt(14) == 0) ? -18 : (rng.nextInt(18) == 0 ? 14 : 0);
                            setPx(p, ox, oy, x, y, rgb(128 + n + peb, 86 + n + peb, 56 + n + peb));
                        }
                    }
                    break;
                case DIRT:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(28) - 14;
                        int speck = (rng.nextInt(12) == 0) ? -20 : (rng.nextInt(16) == 0 ? 18 : 0);
                        setPx(p, ox, oy, x, y, rgb(126 + n + speck, 85 + n + speck, 55 + n + speck));
                    }
                    break;
                case STONE:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int strata = ((y / 3) % 2 == 0) ? 7 : -6;
                        int n = rng.nextInt(22) - 11;
                        setPx(p, ox, oy, x, y, rgb(118 + n + strata, 118 + n + strata, 128 + n + strata));
                    }
                    break;
                case COBBLE:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int cellX = x % 4;
                        int row = y / 4;
                        int shifted = (x + (row % 2) * 2) % 4;
                        boolean mortar = (y % 4 == 0) || (shifted == 0);
                        int n = rng.nextInt(18) - 9;
                        if (mortar) {
                            setPx(p, ox, oy, x, y, rgb(70 + n, 70 + n, 82 + n));
                        } else {
                            int hi = (y % 4 == 1 || cellX == 1) ? 18 : ((y % 4 == 3) ? -14 : 0);
                            setPx(p, ox, oy, x, y, rgb(126 + hi + n, 125 + hi + n, 138 + hi + n));
                        }
                    }
                    break;
                case STONE_BRICK:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int row = y / 8;
                        int sx = (x + (row % 2) * 8) % 16;
                        boolean mortar = (y == 0 || y == 8 || sx == 0);
                        boolean bevelHi = (y == 1 || y == 9 || sx == 1);
                        boolean bevelLo = (y == 7 || y == 15 || sx == 15);
                        int n = rng.nextInt(14) - 7;
                        if (mortar) setPx(p, ox, oy, x, y, rgb(56 + n, 58 + n, 72 + n));
                        else if (bevelHi) setPx(p, ox, oy, x, y, rgb(148 + n, 150 + n, 166 + n));
                        else if (bevelLo) setPx(p, ox, oy, x, y, rgb(88 + n, 90 + n, 108 + n));
                        else setPx(p, ox, oy, x, y, rgb(118 + n, 120 + n, 136 + n));
                    }
                    break;
                case MOSSY_BRICK:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int row = y / 8;
                        int sx = (x + (row % 2) * 8) % 16;
                        boolean mortar = (y == 0 || y == 8 || sx == 0);
                        int n = rng.nextInt(16) - 8;
                        boolean moss = (y > 9 && rng.nextInt(10) < 6) || (mortar && rng.nextInt(10) < 5);
                        if (moss) setPx(p, ox, oy, x, y, rgb(66 + n, 126 + n, 62 + n));
                        else if (mortar) setPx(p, ox, oy, x, y, rgb(54 + n, 58 + n, 70 + n));
                        else setPx(p, ox, oy, x, y, rgb(114 + n, 118 + n, 130 + n));
                    }
                    break;
                case SNOW:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(12) - 6;
                        int sparkle = rng.nextInt(18) == 0 ? 12 : 0;
                        setPx(p, ox, oy, x, y, rgb(228 + n + sparkle, 232 + n + sparkle, 248 + n + sparkle));
                    }
                    break;
                case OAK_LOG:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int groove = (x % 4 == 0) ? -18 : (x % 4 == 2 ? 10 : 0);
                        int n = rng.nextInt(14) - 7;
                        setPx(p, ox, oy, x, y, rgb(104 + groove + n, 72 + groove + n, 44 + groove + n));
                    }
                    break;
                case OAK_PLANKS:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        boolean seam = (y % 4 == 0);
                        int offset = ((y / 4) % 2) * 8;
                        boolean vSeam = ((x + offset) % 16 == 0);
                        int n = rng.nextInt(14) - 7;
                        if (seam || vSeam) setPx(p, ox, oy, x, y, rgb(96 + n, 66 + n, 38 + n));
                        else {
                            int grain = (y % 4 == 1) ? 14 : (y % 4 == 3 ? -8 : 0);
                            setPx(p, ox, oy, x, y, rgb(168 + grain + n, 122 + grain + n, 72 + grain + n));
                        }
                    }
                    break;
                case DARK_WOOD:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        boolean seam = (y % 4 == 0);
                        int n = rng.nextInt(12) - 6;
                        int base = seam ? -16 : (y % 4 == 1 ? 8 : 0);
                        setPx(p, ox, oy, x, y, rgb(84 + base + n, 54 + base + n, 34 + base + n));
                    }
                    break;
                case LEAVES_OAK:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(32) - 16;
                        boolean dark = rng.nextInt(5) == 0;
                        boolean bright = rng.nextInt(7) == 0;
                        if (dark) setPx(p, ox, oy, x, y, rgb(42 + n / 2, 92 + n / 2, 34 + n / 2));
                        else if (bright) setPx(p, ox, oy, x, y, rgb(118 + n, 194 + n, 68 + n / 2));
                        else setPx(p, ox, oy, x, y, rgb(74 + n, 148 + n, 48 + n / 2));
                    }
                    break;
                case LEAVES_SPRUCE:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(26) - 13;
                        boolean dark = rng.nextInt(4) == 0;
                        if (dark) setPx(p, ox, oy, x, y, rgb(24 + n / 2, 62 + n / 2, 48 + n / 2));
                        else setPx(p, ox, oy, x, y, rgb(44 + n, 98 + n, 66 + n));
                    }
                    break;
                case OBSIDIAN:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(18) - 9;
                        boolean glint = rng.nextInt(11) == 0;
                        if (glint) setPx(p, ox, oy, x, y, rgb(78 + n, 52 + n, 118 + n));
                        else setPx(p, ox, oy, x, y, rgb(26 + n, 20 + n, 40 + n));
                    }
                    break;
                case LANTERN:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        boolean frame = (x == 0 || x == 15 || y == 0 || y == 15 || x == 1 || x == 14 || y == 1 || y == 14);
                        boolean bars = (x == 7 || x == 8);
                        if (frame) setPx(p, ox, oy, x, y, rgb(48, 44, 54));
                        else if (bars) setPx(p, ox, oy, x, y, rgb(82, 68, 52));
                        else {
                            float dx = (x - 7.5f) / 6f;
                            float dy = (y - 7.5f) / 6f;
                            float d = (float) Math.sqrt(dx * dx + dy * dy);
                            int r = (int) (255 - d * 20);
                            int g = (int) (236 - d * 95);
                            int b = (int) (140 - d * 105);
                            setPx(p, ox, oy, x, y, rgb(r, g, b));
                        }
                    }
                    break;
                case PEDESTAL_RUNE:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        boolean border = (x == 0 || y == 0 || x == 15 || y == 15);
                        boolean glow = (x == 2 || y == 2 || x == 13 || y == 13);
                        boolean corner = (x >= 1 && x <= 3 && y >= 1 && y <= 3)
                                || (x >= 12 && x <= 14 && y >= 1 && y <= 3)
                                || (x >= 1 && x <= 3 && y >= 12 && y <= 14)
                                || (x >= 12 && x <= 14 && y >= 12 && y <= 14);
                        int n = rng.nextInt(12) - 6;
                        if (border) setPx(p, ox, oy, x, y, rgb(52 + n, 56 + n, 72 + n));
                        else if (glow || corner) setPx(p, ox, oy, x, y, rgb(92, 238, 178));
                        else setPx(p, ox, oy, x, y, rgb(78 + n, 88 + n, 108 + n));
                    }
                    break;
                case PEDESTAL_TOP:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int d = Math.max(Math.abs(x - 7), Math.abs(y - 7));
                        int n = rng.nextInt(10) - 5;
                        if (d == 6 || d == 7) setPx(p, ox, oy, x, y, rgb(64 + n, 70 + n, 88 + n));
                        else if (d == 5) setPx(p, ox, oy, x, y, rgb(108, 246, 186));
                        else if (d == 3) setPx(p, ox, oy, x, y, rgb(154 + n, 168 + n, 190 + n));
                        else setPx(p, ox, oy, x, y, rgb(118 + n, 128 + n, 148 + n));
                    }
                    break;
                case WATER:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        double wave = Math.sin((x + y * 0.6) * 0.9) * 14 + Math.cos((x * 0.4 - y) * 0.8) * 10;
                        boolean foam = Math.abs(wave) > 20;
                        if (foam) setPx(p, ox, oy, x, y, rgba(168, 236, 255, 220));
                        else setPx(p, ox, oy, x, y, rgba(46 + (int) wave, 152 + (int) wave, 214 + (int) (wave * 0.6), 210));
                    }
                    break;
                case PORTAL:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        double swirl = Math.sin(x * 0.75 + Math.sin(y * 0.55) * 1.8)
                                + Math.cos(y * 0.7 - Math.cos(x * 0.5) * 1.5);
                        int r = (int) (176 + swirl * 42);
                        int g = (int) (70 + swirl * 28);
                        int b = (int) (242 + swirl * 18);
                        setPx(p, ox, oy, x, y, rgba(r, g, b, 216));
                    }
                    break;
                case EMERALD:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int d = Math.abs(x - 7) + Math.abs(y - 7);
                        int n = rng.nextInt(14) - 7;
                        if (d < 4) setPx(p, ox, oy, x, y, rgb(172 + n, 255, 210));
                        else if (d < 7) setPx(p, ox, oy, x, y, rgb(76 + n, 230 + n, 152 + n));
                        else setPx(p, ox, oy, x, y, rgb(32 + n, 168 + n, 106 + n));
                    }
                    break;
                case SAND:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(24) - 12;
                        setPx(p, ox, oy, x, y, rgb(212 + n, 192 + n, 138 + n));
                    }
                    break;
                case WHITE_GLOW:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        setPx(p, ox, oy, x, y, rgb(248, 250, 255));
                    }
                    break;
                case ACCENT_MODS:
                    paintAccentTile(p, ox, oy, 110, 238, 168);
                    break;
                case ACCENT_SHADERS:
                    paintAccentTile(p, ox, oy, 188, 146, 255);
                    break;
                case ACCENT_PACKS:
                    paintAccentTile(p, ox, oy, 122, 218, 255);
                    break;
                case ACCENT_WORLDS:
                    paintAccentTile(p, ox, oy, 255, 196, 104);
                    break;
                case FLOWER_RED:
                    paintFlowerTile(p, ox, oy, rgb(242, 72, 114), rgb(255, 196, 120));
                    break;
                case FLOWER_GOLD:
                    paintFlowerTile(p, ox, oy, rgb(255, 212, 72), rgb(255, 248, 180));
                    break;
                case FLOWER_VIOLET:
                    paintFlowerTile(p, ox, oy, rgb(196, 124, 255), rgb(242, 208, 255));
                    break;
                case GRASS_TUFT:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        boolean blade = (x == 3 && y >= 6) || (x == 4 && y >= 8)
                                || (x == 7 && y >= 4) || (x == 8 && y >= 5)
                                || (x == 11 && y >= 7) || (x == 12 && y >= 9)
                                || (x == 5 && y >= 10) || (x == 10 && y >= 11);
                        if (blade) {
                            int t = 16 - y;
                            setPx(p, ox, oy, x, y, rgb(64 + t * 3, 140 + t * 4, 48 + t));
                        } else {
                            setPx(p, ox, oy, x, y, 0);
                        }
                    }
                    break;
                case LILY_PAD:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        float dx = x - 7.5f, dy = y - 7.5f;
                        boolean inside = dx * dx + dy * dy <= 42f && !(x > 8 && y > 6 && y < 10);
                        if (inside) {
                            int n = rng.nextInt(18) - 9;
                            setPx(p, ox, oy, x, y, rgb(48 + n, 142 + n, 52 + n));
                        } else {
                            setPx(p, ox, oy, x, y, 0);
                        }
                    }
                    break;
                case CLOUD:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        int n = rng.nextInt(10) - 5;
                        setPx(p, ox, oy, x, y, shade(250, 238, 246, n));
                    }
                    break;
                default:
                    for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                        setPx(p, ox, oy, x, y, rgb(180, 180, 180));
                    }
                    break;
            }
        }

        private static void paintAccentTile(int[] p, int ox, int oy, int r, int g, int b) {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                boolean rim = (x == 0 || y == 0 || x == 15 || y == 15);
                int boost = rim ? -36 : (y < 4 ? 24 : 0);
                setPx(p, ox, oy, x, y, rgb(r + boost, g + boost, b + boost));
            }
        }

        private static void paintFlowerTile(int[] p, int ox, int oy, int petal, int core) {
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                setPx(p, ox, oy, x, y, 0);
            }
            // Stem + leaves
            for (int y = 7; y < 16; y++) setPx(p, ox, oy, 7, y, rgb(46, 134, 48));
            for (int y = 8; y < 16; y++) setPx(p, ox, oy, 8, y, rgb(58, 152, 56));
            setPx(p, ox, oy, 6, 12, rgb(70, 168, 58));
            setPx(p, ox, oy, 5, 11, rgb(78, 178, 62));
            setPx(p, ox, oy, 9, 11, rgb(70, 168, 58));
            setPx(p, ox, oy, 10, 10, rgb(78, 178, 62));
            // Blossom
            int[][] petals = {
                {7,3},{8,3},{6,4},{7,4},{8,4},{9,4},
                {5,5},{6,5},{9,5},{10,5},
                {6,6},{7,6},{8,6},{9,6},{7,7},{8,7}
            };
            for (int[] xy : petals) setPx(p, ox, oy, xy[0], xy[1], petal);
            setPx(p, ox, oy, 7, 5, core);
            setPx(p, ox, oy, 8, 5, core);
        }

        static float u0(int tile) {
            return ((tile % GRID) * TILE_PX + 0.08f) / SIZE_PX;
        }
        static float v0(int tile) {
            return ((tile / GRID) * TILE_PX + 0.08f) / SIZE_PX;
        }
        static float u1(int tile) {
            return ((tile % GRID) * TILE_PX + TILE_PX - 0.08f) / SIZE_PX;
        }
        static float v1(int tile) {
            return ((tile / GRID) * TILE_PX + TILE_PX - 0.08f) / SIZE_PX;
        }
    }

    // -------------------------------------------------------------------------
    // Renderer
    // -------------------------------------------------------------------------

    private static final class LobbyRenderer implements GLSurfaceView.Renderer {
        // World vertex layout: pos(3), normal(3), uv(2), tint/ao(3) = 11 floats (44 bytes)
        private static final int WORLD_STRIDE_FLOATS = 11;
        private static final int WORLD_STRIDE_BYTES = WORLD_STRIDE_FLOATS * 4;

        // Character / panel vertex layout: pos(3), normal(3), uv(2) = 8 floats (32 bytes)
        private static final int CHAR_STRIDE_FLOATS = 8;
        private static final int CHAR_STRIDE_BYTES = CHAR_STRIDE_FLOATS * 4;

        // Sky quad shader: rich sunset gradient + glowing solar corona + square sun + stars
        private static final String SKY_VS =
                "attribute vec2 aPos;"
                + "varying vec2 vScreen;"
                + "void main() {"
                + "  vScreen = aPos;"
                + "  gl_Position = vec4(aPos, 0.999, 1.0);"
                + "}";

        private static final String SKY_FS =
                "precision mediump float;"
                + "varying vec2 vScreen;"
                + "uniform float uYawOffset;"
                + "uniform float uTime;"
                + "uniform float uAspect;"
                + "float hash21(vec2 p) {"
                + "  p = fract(p * vec2(234.34, 435.345));"
                + "  p += dot(p, p + 34.23);"
                + "  return fract(p.x * p.y);"
                + "}"
                + "void main() {"
                + "  float h = clamp(vScreen.y * 0.5 + 0.5, 0.0, 1.0);"
                + "  vec3 deepNight = vec3(0.08, 0.09, 0.24);"
                + "  vec3 twilight  = vec3(0.24, 0.16, 0.44);"
                + "  vec3 rose      = vec3(0.76, 0.34, 0.48);"
                + "  vec3 horizon   = vec3(1.00, 0.62, 0.38);"
                + "  vec3 sky = mix(horizon, rose, smoothstep(0.08, 0.42, h));"
                + "  sky = mix(sky, twilight, smoothstep(0.36, 0.72, h));"
                + "  sky = mix(sky, deepNight, smoothstep(0.68, 1.00, h));"
                + "  vec2 sunPos = vec2(-0.42 + uYawOffset * 0.18, -0.12);"
                + "  vec2 d = vec2((vScreen.x - sunPos.x) * uAspect, vScreen.y - sunPos.y);"
                + "  float dist = length(d);"
                + "  float halo = exp(-dist * 3.1) * 0.65 + exp(-dist * 9.0) * 0.45;"
                + "  sky += vec3(1.00, 0.66, 0.32) * halo;"
                + "  float sq = max(abs(d.x), abs(d.y));"
                + "  if (sq < 0.11) {"
                + "    vec3 sunCore = mix(vec3(1.0, 0.96, 0.76), vec3(1.0, 0.78, 0.44), smoothstep(0.03, 0.11, sq));"
                + "    sky = mix(sky, sunCore, 1.0 - smoothstep(0.095, 0.11, sq));"
                + "  }"
                + "  if (h > 0.48) {"
                + "    vec2 sp = vec2((vScreen.x + uYawOffset * 0.25) * uAspect * 28.0, vScreen.y * 28.0);"
                + "    vec2 cell = floor(sp);"
                + "    vec2 f = fract(sp) - 0.5;"
                + "    float rnd = hash21(cell);"
                + "    if (rnd > 0.965) {"
                + "      float twinkle = 0.55 + 0.45 * sin(uTime * 2.4 + rnd * 62.0);"
                + "      float star = (1.0 - smoothstep(0.04, 0.22, length(f))) * twinkle * smoothstep(0.48, 0.85, h);"
                + "      sky += vec3(0.92, 0.95, 1.0) * star;"
                + "    }"
                + "  }"
                + "  gl_FragColor = vec4(sky, 1.0);"
                + "}";

        // Textured, lit, fogged voxel world shader
        private static final String WORLD_VS =
                "uniform mat4 uMvp;"
                + "uniform mat4 uModel;"
                + "uniform vec2 uUvOffset;"
                + "attribute vec3 aPosition;"
                + "attribute vec3 aNormal;"
                + "attribute vec2 aUv;"
                + "attribute vec3 aTint;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "varying vec3 vTint;"
                + "varying float vFogDist;"
                + "varying vec3 vWorldPos;"
                + "void main() {"
                + "  vec4 worldPos = uModel * vec4(aPosition, 1.0);"
                + "  vWorldPos = worldPos.xyz;"
                + "  vNormal = normalize(mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal);"
                + "  vUv = aUv + uUvOffset;"
                + "  vTint = aTint;"
                + "  gl_Position = uMvp * vec4(aPosition, 1.0);"
                + "  vFogDist = gl_Position.w;"
                + "}";

        private static final String WORLD_FS =
                "precision mediump float;"
                + "uniform sampler2D uTexture;"
                + "uniform vec3 uSunDir;"
                + "uniform vec3 uFogColor;"
                + "uniform float uFogStart;"
                + "uniform float uFogEnd;"
                + "uniform float uEmissive;"
                + "uniform float uAlpha;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "varying vec3 vTint;"
                + "varying float vFogDist;"
                + "varying vec3 vWorldPos;"
                + "void main() {"
                + "  vec4 tex = texture2D(uTexture, vUv);"
                + "  if (tex.a < 0.15) discard;"
                + "  vec3 n = normalize(vNormal);"
                + "  float ndl = max(dot(n, normalize(uSunDir)), 0.0);"
                + "  float hemi = n.y * 0.5 + 0.5;"
                + "  vec3 skyFill = vec3(0.42, 0.36, 0.62);"
                + "  vec3 groundFill = vec3(0.32, 0.22, 0.26);"
                + "  vec3 ambient = mix(groundFill, skyFill, hemi) * 0.85;"
                + "  vec3 sunColor = vec3(1.00, 0.78, 0.56) * ndl * 0.85;"
                + "  vec3 rimDir = normalize(vec3(-0.34, 0.42, 0.84));"
                + "  float rim = pow(max(dot(n, rimDir), 0.0), 3.0) * 0.30;"
                + "  vec3 light = ambient + sunColor + vec3(1.0, 0.65, 0.42) * rim;"
                + "  light = mix(light, vec3(1.25, 1.18, 1.12), uEmissive);"
                + "  vec3 lit = tex.rgb * vTint * light;"
                + "  float fogFactor = clamp((vFogDist - uFogStart) / max(0.001, uFogEnd - uFogStart), 0.0, 1.0);"
                + "  fogFactor = fogFactor * fogFactor * 0.82;"
                + "  vec3 finalColor = mix(lit, uFogColor, fogFactor * (1.0 - uEmissive * 0.6));"
                + "  gl_FragColor = vec4(finalColor, tex.a * uAlpha);"
                + "}";

        // Lit textured shader for hero skin & station panels
        private static final String CHAR_VS =
                "uniform mat4 uMvp;"
                + "uniform mat4 uModel;"
                + "attribute vec3 aPosition;"
                + "attribute vec3 aNormal;"
                + "attribute vec2 aUv;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "void main() {"
                + "  vUv = aUv;"
                + "  vNormal = normalize(mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal);"
                + "  gl_Position = uMvp * vec4(aPosition, 1.0);"
                + "}";

        private static final String CHAR_FS =
                "precision mediump float;"
                + "uniform sampler2D uTexture;"
                + "uniform vec3 uSunDir;"
                + "uniform float uUnlit;"
                + "varying vec2 vUv;"
                + "varying vec3 vNormal;"
                + "void main() {"
                + "  vec4 tex = texture2D(uTexture, vUv);"
                + "  if (tex.a < 0.12) discard;"
                + "  vec3 n = normalize(vNormal);"
                + "  float ndl = max(dot(n, normalize(uSunDir)), 0.0);"
                + "  float hemi = n.y * 0.5 + 0.5;"
                + "  vec3 ambient = mix(vec3(0.46, 0.36, 0.42), vec3(0.62, 0.58, 0.78), hemi);"
                + "  vec3 sun = vec3(1.00, 0.84, 0.68) * ndl * 0.58;"
                + "  float rim = pow(max(dot(n, normalize(vec3(-0.30, 0.42, 0.86))), 0.0), 2.5) * 0.28;"
                + "  vec3 lit = tex.rgb * (ambient + sun + vec3(1.0, 0.68, 0.45) * rim);"
                + "  vec3 outColor = mix(lit, tex.rgb, uUnlit);"
                + "  gl_FragColor = vec4(outColor, tex.a);"
                + "}";

        // Soft feathered radial contact shadow / particle glow shader
        private static final String SOFT_VS =
                "uniform mat4 uMvp;"
                + "attribute vec3 aPos;"
                + "attribute vec2 aUv;"
                + "varying vec2 vUv;"
                + "void main() {"
                + "  vUv = aUv;"
                + "  gl_Position = uMvp * vec4(aPos, 1.0);"
                + "}";

        private static final String SOFT_FS =
                "precision mediump float;"
                + "uniform vec4 uColor;"
                + "varying vec2 vUv;"
                + "void main() {"
                + "  vec2 d = vUv * 2.0 - 1.0;"
                + "  float r = length(d);"
                + "  float alpha = 1.0 - smoothstep(0.05, 1.0, r);"
                + "  alpha = alpha * alpha * uColor.a;"
                + "  gl_FragColor = vec4(uColor.rgb, alpha);"
                + "}";

        // Height datum for the procedural valley floor.
        private static final float GROUND_Y = -1.00f;
        private static final float HERO_X = -1.35f;
        private static final float HERO_Z = 0.82f;
        private static final float[] SUN_DIR = {-0.34f, 0.58f, 0.74f};
        private static final float[] FOG_COLOR = {0.92f, 0.57f, 0.43f};

        // Curved amphitheater stations flanking the hero, angled cleanly toward the camera.
        private static final float[][] STATION_POS = {
            {-3.35f, -0.20f, -0.95f},
            {-2.22f, -0.24f, -1.95f},
            { 2.22f, -0.24f, -1.95f},
            { 3.35f, -0.20f, -0.95f}
        };
        private static final float[] STATION_YAW = {28f, 15f, -15f, -28f};
        private static final int[] STATION_ACCENT_TILES = {
            Atlas.ACCENT_MODS, Atlas.ACCENT_SHADERS, Atlas.ACCENT_PACKS, Atlas.ACCENT_WORLDS
        };

        private volatile Bitmap bitmap;
        private volatile boolean cape;
        private volatile float worldYaw = -6f, worldPitch = 0f;
        private volatile float playerYaw = -16f, pitch = 0f;
        private volatile float zoom = 1f;
        private volatile boolean effectsEnabled = true;
        private volatile boolean shadowsEnabled = true;
        private volatile OnSceneLoadListener sceneLoadListener;
        private volatile boolean firstSceneFrame = false;
        private volatile int sceneLoadProgress = 2;
        private volatile String sceneLoadDetail = "بنجهّز عالم Minecraft...";
        private volatile Bitmap[] stationBitmaps = new Bitmap[4];
        private volatile boolean stationTexturesDirty = true;
        private final float[] stationPulse = new float[4];

        private Bitmap uploadedSkin;
        private int skinTextureId, atlasTextureId, waterTextureId, portalTextureId;
        private final int[] stationTextureIds = new int[4];

        // Shader programs & handles
        private int skyProgram, skyPosH, skyYawH, skyTimeH, skyAspectH;
        private int worldProgram, worldPosH, worldNormH, worldUvH, worldTintH;
        private int worldMvpH, worldModelH, worldUvOffH, worldTexH, worldSunH;
        private int worldFogColorH, worldFogStartH, worldFogEndH, worldEmissiveH, worldAlphaH;
        private int charProgram, charPosH, charNormH, charUvH, charMvpH, charModelH, charTexH, charSunH, charUnlitH;
        private int softProgram, softPosH, softUvH, softMvpH, softColorH;

        // Meshes
        private FloatBuffer skyBuffer, softQuadBuffer, panelBuffer;
        private Mesh solidWorldMesh, emissiveWorldMesh, foliageCrossMesh;
        private Mesh waterMesh, portalMesh, cloudMesh;
        private PartMesh headPart, torsoPart, rightArmPart, leftArmPart, rightLegPart, leftLegPart, capePart;
        private final Mesh[] kioskFrameMeshes = new Mesh[4];
        private final Mesh[] kioskGlowMeshes = new Mesh[4];

        // Scratch matrices
        private final float[] projection = new float[16];
        private final float[] view = new float[16];
        private final float[] vp = new float[16];
        private final float[] worldModel = new float[16];
        private final float[] worldMvp = new float[16];
        private final float[] tempModel = new float[16];
        private final float[] partModel = new float[16];
        private final float[] combinedModel = new float[16];
        private final float[] mvp = new float[16];
        private final float[] identity = new float[16];

        // Animation state
        private long lastFrameNs;
        private float idleTime;
        private float worldInertiaYaw, playerInertiaYaw;
        private int slowFrameCount;
        private float aspect = 16f / 9f;

        // Firefly seeds
        private static final int FIREFLY_COUNT = 22;
        private final float[][] fireflies = new float[FIREFLY_COUNT][5];

        LobbyRenderer(Bitmap skin, boolean isCape) {
            bitmap = skin;
            cape = isCape;
            Matrix.setIdentityM(identity, 0);
            Random rng = new Random(90210L);
            for (int i = 0; i < FIREFLY_COUNT; i++) {
                float angle = rng.nextFloat() * 6.28318f;
                float radius = 1.4f + rng.nextFloat() * 3.8f;
                fireflies[i][0] = (float) Math.cos(angle) * radius;
                fireflies[i][1] = -0.35f + rng.nextFloat() * 1.95f;
                fireflies[i][2] = (float) Math.sin(angle) * radius - 0.8f;
                fireflies[i][3] = rng.nextFloat() * 6.28318f; // phase
                fireflies[i][4] = 0.08f + rng.nextFloat() * 0.09f; // size
            }
        }

        void setTexture(Bitmap image, boolean isCape) {
            bitmap = image;
            cape = isCape;
            uploadedSkin = null;
        }

        void setStationBitmaps(Bitmap[] images) {
            Bitmap[] next = new Bitmap[4];
            if (images != null) {
                for (int i = 0; i < Math.min(4, images.length); i++) next[i] = images[i];
            }
            stationBitmaps = next;
            stationTexturesDirty = true;
        }

        void setEffectsEnabled(boolean enabled) { effectsEnabled = enabled; }
        void setShadowsEnabled(boolean enabled) { shadowsEnabled = enabled; }
        void setSceneLoadListener(OnSceneLoadListener listener) {
            sceneLoadListener = listener;
            if (listener != null) {
                int progress = firstSceneFrame ? 100 : sceneLoadProgress;
                String detail = firstSceneFrame
                        ? "العالم جاهز، استمتع بالمغامرة!" : sceneLoadDetail;
                listener.onSceneLoad(progress, detail);
            }
        }
        private void reportSceneLoad(int progress, String detail) {
            sceneLoadProgress = Math.max(0, Math.min(100, progress));
            sceneLoadDetail = detail == null ? "" : detail;
            OnSceneLoadListener listener = sceneLoadListener;
            if (listener != null) listener.onSceneLoad(sceneLoadProgress, sceneLoadDetail);
        }

        void rotate(float dx, float dy, boolean player) {
            if (player) {
                playerYaw += dx;
                pitch = Math.max(-14f, Math.min(14f, pitch + dy * 0.25f));
            } else {
                worldYaw = Math.max(-38f, Math.min(38f, worldYaw + dx));
                worldPitch = Math.max(-6f, Math.min(8f, worldPitch + dy * 0.18f));
            }
        }

        void setInertia(float velocity, boolean player) {
            if (player) playerInertiaYaw = Math.max(-520f, Math.min(520f, velocity));
            else worldInertiaYaw = Math.max(-280f, Math.min(280f, velocity));
        }

        void zoom(float factor) {
            zoom = Math.max(0.86f, Math.min(1.18f, zoom * factor));
        }

        void triggerStationPulse(int index) {
            if (index >= 0 && index < 4) stationPulse[index] = 1f;
        }

        int hitStation(float x, float y, int width, int height) {
            // The lobby is now a continuous landscape: no floating kiosk hit-targets.
            // All library navigation remains available through the native launcher tabs.
            return -1;
        }

                void releaseGlResources() {
            if (skinTextureId != 0) { GLES20.glDeleteTextures(1, new int[]{skinTextureId}, 0); skinTextureId = 0; }
            if (atlasTextureId != 0) { GLES20.glDeleteTextures(1, new int[]{atlasTextureId}, 0); atlasTextureId = 0; }
            if (waterTextureId != 0) { GLES20.glDeleteTextures(1, new int[]{waterTextureId}, 0); waterTextureId = 0; }
            if (portalTextureId != 0) { GLES20.glDeleteTextures(1, new int[]{portalTextureId}, 0); portalTextureId = 0; }
            if (stationTextureIds[0] != 0) {
                GLES20.glDeleteTextures(4, stationTextureIds, 0);
                for (int i = 0; i < 4; i++) stationTextureIds[i] = 0;
            }
            if (skyProgram != 0) { GLES20.glDeleteProgram(skyProgram); skyProgram = 0; }
            if (worldProgram != 0) { GLES20.glDeleteProgram(worldProgram); worldProgram = 0; }
            if (charProgram != 0) { GLES20.glDeleteProgram(charProgram); charProgram = 0; }
            if (softProgram != 0) { GLES20.glDeleteProgram(softProgram); softProgram = 0; }
            skyBuffer = null;
            softQuadBuffer = null;
            panelBuffer = null;
            solidWorldMesh = null;
            emissiveWorldMesh = null;
            foliageCrossMesh = null;
            waterMesh = null;
            portalMesh = null;
            cloudMesh = null;
            headPart = null; torsoPart = null; rightArmPart = null; leftArmPart = null;
            rightLegPart = null; leftLegPart = null; capePart = null;
            for (int i = 0; i < 4; i++) {
                kioskFrameMeshes[i] = null;
                kioskGlowMeshes[i] = null;
            }
            uploadedSkin = null;
            stationTexturesDirty = true;
        }

        @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            GLES20.glClearColor(0.10f, 0.09f, 0.22f, 1f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthFunc(GLES20.GL_LEQUAL);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
            GLES20.glCullFace(GLES20.GL_BACK);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

            reportSceneLoad(4, "بنجهّز محرك العالم...");
            compilePrograms();
            reportSceneLoad(14, "بنحمّل خامات Minecraft والإضاءة...");
            uploadAtlasTexture();
            createSkinAndStationTextures();
            buildSkyAndQuads();
            reportSceneLoad(30, "بنرسم الوادي والجبال الثلجية...");
            buildWorldGeometry();
            reportSceneLoad(92, "بنجهّز الشخصية والظلال...");
            uploadedSkin = null;
        }

        @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
            aspect = width / (float) Math.max(1, height);
            // Cinematic 38-deg FOV framed cleanly above the bottom play bar and below the header.
            Matrix.perspectiveM(projection, 0, aspect < 0.85f ? 48f : 44f, aspect, 0.1f, 90f);
            // Lower horizon composition keeps the foreground valley visible on portrait tablets
            // while still exposing the full skyline and the setting sun.
            Matrix.setLookAtM(view, 0,
                    0f, 3.00f, 10.5f,
                    0f, 0.65f, -20.0f,
                    0f, 1f, 0f);
        }

        @Override public void onDrawFrame(GL10 gl) {
            long now = SystemClock.elapsedRealtimeNanos();
            float dt = lastFrameNs == 0L ? 0.033f
                    : Math.min(0.08f, (now - lastFrameNs) / 1_000_000_000f);
            lastFrameNs = now;
            idleTime += dt;

            if (dt > 0.050f) slowFrameCount = Math.min(12, slowFrameCount + 1);
            else slowFrameCount = Math.max(0, slowFrameCount - 1);

            worldYaw = Math.max(-38f, Math.min(38f, worldYaw + worldInertiaYaw * dt));
            playerYaw += playerInertiaYaw * dt;
            worldInertiaYaw *= (float) Math.pow(0.08f, dt);
            playerInertiaYaw *= (float) Math.pow(0.08f, dt);
            if (Math.abs(worldInertiaYaw) < 0.25f) worldInertiaYaw = 0f;
            if (Math.abs(playerInertiaYaw) < 0.25f) playerInertiaYaw = 0f;

            for (int i = 0; i < 4; i++) {
                if (stationPulse[i] > 0f) stationPulse[i] = Math.max(0f, stationPulse[i] - dt * 3.8f);
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

            Matrix.setIdentityM(worldModel, 0);
            Matrix.rotateM(worldModel, 0, worldYaw, 0f, 1f, 0f);
            Matrix.rotateM(worldModel, 0, worldPitch, 1f, 0f, 0f);
            Matrix.multiplyMM(vp, 0, projection, 0, view, 0);
            Matrix.multiplyMM(worldMvp, 0, vp, 0, worldModel, 0);

            // 1. Sunset sky dome with glowing corona, square sun, and zenith stars
            drawSky();

            // 2. Drifting voxel clouds in the far distance
            if (effectsEnabled && cloudMesh != null) drawClouds();

            // 3. Solid opaque world geometry (culling on)
            drawWorldMesh(solidWorldMesh, worldModel, worldMvp, 0f, 0f, 0f, 1f, true);
            drawWorldMesh(emissiveWorldMesh, worldModel, worldMvp, 0f, 0f, 0.92f, 1f, true);

            // 4. Cross-quad flowers & grass tufts (culling off)
            drawWorldMesh(foliageCrossMesh, worldModel, worldMvp, 0f, 0f, 0f, 1f, false);

            // 5. Soft contact and cast shadows over the natural valley floor
            if (shadowsEnabled) {
                drawEnvironmentShadows();
                drawHeroShadow();
            }

            // 6. Grounded articulated player, positioned clear of the glass launch card
            drawHeroCharacter();

            // 7. Translucent animated river and waterfall ribbons
            GLES20.glDepthMask(false);
            drawWorldMeshWithTexture(waterMesh, waterTextureId, worldModel, worldMvp,
                    idleTime * 0.08f, -idleTime * 0.36f, 0.25f, 0.86f, false);
            GLES20.glDepthMask(true);

            // 8. Floating golden motes over the valley
            if (effectsEnabled) drawFireflies();

            if (!firstSceneFrame) {
                firstSceneFrame = true;
                reportSceneLoad(100, "العالم جاهز، استمتع بالمغامرة!");
            }
        }

        // ---------------------------------------------------------------------
        // Shader & texture initialization
        // ---------------------------------------------------------------------

        private void compilePrograms() {
            skyProgram = createProgram(SKY_VS, SKY_FS);
            skyPosH = GLES20.glGetAttribLocation(skyProgram, "aPos");
            skyYawH = GLES20.glGetUniformLocation(skyProgram, "uYawOffset");
            skyTimeH = GLES20.glGetUniformLocation(skyProgram, "uTime");
            skyAspectH = GLES20.glGetUniformLocation(skyProgram, "uAspect");

            worldProgram = createProgram(WORLD_VS, WORLD_FS);
            worldPosH = GLES20.glGetAttribLocation(worldProgram, "aPosition");
            worldNormH = GLES20.glGetAttribLocation(worldProgram, "aNormal");
            worldUvH = GLES20.glGetAttribLocation(worldProgram, "aUv");
            worldTintH = GLES20.glGetAttribLocation(worldProgram, "aTint");
            worldMvpH = GLES20.glGetUniformLocation(worldProgram, "uMvp");
            worldModelH = GLES20.glGetUniformLocation(worldProgram, "uModel");
            worldUvOffH = GLES20.glGetUniformLocation(worldProgram, "uUvOffset");
            worldTexH = GLES20.glGetUniformLocation(worldProgram, "uTexture");
            worldSunH = GLES20.glGetUniformLocation(worldProgram, "uSunDir");
            worldFogColorH = GLES20.glGetUniformLocation(worldProgram, "uFogColor");
            worldFogStartH = GLES20.glGetUniformLocation(worldProgram, "uFogStart");
            worldFogEndH = GLES20.glGetUniformLocation(worldProgram, "uFogEnd");
            worldEmissiveH = GLES20.glGetUniformLocation(worldProgram, "uEmissive");
            worldAlphaH = GLES20.glGetUniformLocation(worldProgram, "uAlpha");

            charProgram = createProgram(CHAR_VS, CHAR_FS);
            charPosH = GLES20.glGetAttribLocation(charProgram, "aPosition");
            charNormH = GLES20.glGetAttribLocation(charProgram, "aNormal");
            charUvH = GLES20.glGetAttribLocation(charProgram, "aUv");
            charMvpH = GLES20.glGetUniformLocation(charProgram, "uMvp");
            charModelH = GLES20.glGetUniformLocation(charProgram, "uModel");
            charTexH = GLES20.glGetUniformLocation(charProgram, "uTexture");
            charSunH = GLES20.glGetUniformLocation(charProgram, "uSunDir");
            charUnlitH = GLES20.glGetUniformLocation(charProgram, "uUnlit");

            softProgram = createProgram(SOFT_VS, SOFT_FS);
            softPosH = GLES20.glGetAttribLocation(softProgram, "aPos");
            softUvH = GLES20.glGetAttribLocation(softProgram, "aUv");
            softMvpH = GLES20.glGetUniformLocation(softProgram, "uMvp");
            softColorH = GLES20.glGetUniformLocation(softProgram, "uColor");
        }

        private void uploadAtlasTexture() {
            int[] ids = new int[3];
            GLES20.glGenTextures(3, ids, 0);
            atlasTextureId = ids[0];
            waterTextureId = ids[1];
            portalTextureId = ids[2];

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTextureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            Bitmap atlas = Atlas.build();
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, atlas, 0);

            // Extract seamless repeating 16x16 water & portal tiles with GL_REPEAT
            uploadRepeatingTile(waterTextureId, atlas, Atlas.WATER);
            uploadRepeatingTile(portalTextureId, atlas, Atlas.PORTAL);
            atlas.recycle();
        }

        private void uploadRepeatingTile(int texId, Bitmap atlas, int tile) {
            int tx = (tile % Atlas.GRID) * Atlas.TILE_PX;
            int ty = (tile / Atlas.GRID) * Atlas.TILE_PX;
            Bitmap sub = Bitmap.createBitmap(atlas, tx, ty, Atlas.TILE_PX, Atlas.TILE_PX);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, sub, 0);
            sub.recycle();
        }

        private void createSkinAndStationTextures() {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            skinTextureId = ids[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTextureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            GLES20.glGenTextures(4, stationTextureIds, 0);
            for (int i = 0; i < 4; i++) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            }
            stationTexturesDirty = true;
        }

        private void buildSkyAndQuads() {
            float[] sky = {-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f};
            skyBuffer = toFloatBuffer(sky);

            // Centered unit quad in XY plane (for shadow disc when rotated, and firefly billboards)
            float[] soft = {
                -0.5f, -0.5f, 0f, 0f, 0f,
                 0.5f, -0.5f, 0f, 1f, 0f,
                 0.5f,  0.5f, 0f, 1f, 1f,
                -0.5f, -0.5f, 0f, 0f, 0f,
                 0.5f,  0.5f, 0f, 1f, 1f,
                -0.5f,  0.5f, 0f, 0f, 1f
            };
            softQuadBuffer = toFloatBuffer(soft);

            // Double-sided station display screen mesh (width 1.02, height 0.70)
            float hw = 0.51f, hh = 0.35f, hz = 0.048f;
            float[] p = {
                // Front (+Z)
                -hw, -hh,  hz,  0f, 0f, 1f,  0f, 1f,
                 hw, -hh,  hz,  0f, 0f, 1f,  1f, 1f,
                 hw,  hh,  hz,  0f, 0f, 1f,  1f, 0f,
                -hw, -hh,  hz,  0f, 0f, 1f,  0f, 1f,
                 hw,  hh,  hz,  0f, 0f, 1f,  1f, 0f,
                -hw,  hh,  hz,  0f, 0f, 1f,  0f, 0f,
                // Back (-Z)
                 hw, -hh, -hz,  0f, 0f,-1f,  0f, 1f,
                -hw, -hh, -hz,  0f, 0f,-1f,  1f, 1f,
                -hw,  hh, -hz,  0f, 0f,-1f,  1f, 0f,
                 hw, -hh, -hz,  0f, 0f,-1f,  0f, 1f,
                -hw,  hh, -hz,  0f, 0f,-1f,  1f, 0f,
                 hw,  hh, -hz,  0f, 0f,-1f,  0f, 0f
            };
            panelBuffer = toFloatBuffer(p);
        }

        // ---------------------------------------------------------------------
        // World Scene Construction
        // ---------------------------------------------------------------------

        private void buildWorldGeometry() {
            List<Float> solid = new ArrayList<>();
            List<Float> emissive = new ArrayList<>();
            List<Float> cross = new ArrayList<>();
            List<Float> water = new ArrayList<>();
            List<Float> portal = new ArrayList<>();
            List<Float> clouds = new ArrayList<>();

            reportSceneLoad(36, "بنجهّز سطح الوادي...");
            addValleyTerrain(solid);
            reportSceneLoad(52, "بنشكّل الوادي وسلاسل الجبال...");

            // Distant snow ranges: overlapping ridge profiles create several peaks,
            // uneven shoulders and a continuous mountain horizon instead of stacked cubes.
            addMountain(solid, -20.0f, -2.35f, -28.0f, 24f, 12.0f, 15f, 13);
            addMountain(solid, -8.5f, -2.10f, -31.0f, 23f, 13.4f, 16f, 29);
            addMountain(solid, 4.5f, -2.20f, -33.0f, 25f, 14.2f, 17f, 43);
            addMountain(solid, 18.0f, -2.10f, -29.0f, 24f, 12.8f, 15f, 57);
            addMountain(solid, -31.0f, -2.40f, -23.0f, 18f, 10.0f, 12f, 71);
            addMountain(solid, 30.0f, -2.30f, -24.0f, 19f, 10.6f, 12f, 83);
            addMountain(solid, -15.0f, -1.75f, -19.0f, 14f, 7.2f, 8.5f, 97);
            addMountain(solid, 15.5f, -1.80f, -20.0f, 15f, 7.6f, 8.8f, 109);

            // Rocky shoulders frame the valley without forming a wall in front of the sun.
            boxUniform(solid, -8.8f, 0.05f, -7.6f, 3.8f, 2.3f, 4.6f, Atlas.STONE, 0.70f, 0.70f, 0.78f);
            boxGrass(solid, -8.8f, 1.22f, -7.6f, 4.0f, 0.12f, 4.8f, 0.82f, 0.91f, 0.72f);
            boxUniform(solid, 8.9f, 0.35f, -8.3f, 4.1f, 2.7f, 4.8f, Atlas.STONE, 0.72f, 0.70f, 0.78f);
            boxGrass(solid, 8.9f, 1.72f, -8.3f, 4.25f, 0.13f, 4.9f, 0.84f, 0.93f, 0.74f);

            addValleyRiver(water);
            addCascade(solid, water, 6.7f, -0.15f, -7.4f, 1.18f, 2.35f);
            addCascade(solid, water, -7.3f, -0.05f, -11.6f, 0.92f, 2.0f);

            // Layered forest follows the natural ground height, not floating above a platform.
            addOakTree(solid, -5.8f, valleyHeight(-5.8f, 0.2f), 0.2f, 1.22f);
            addOakTree(solid, 5.6f, valleyHeight(5.6f, -0.6f), -0.6f, 1.10f);
            addSpruceTree(solid, -8.0f, valleyHeight(-8.0f, -4.2f), -4.2f, 1.18f);
            addSpruceTree(solid, 8.2f, valleyHeight(8.2f, -5.0f), -5.0f, 1.15f);
            addOakTree(solid, -10.0f, valleyHeight(-10.0f, -8.4f), -8.4f, 1.12f);
            addSpruceTree(solid, 10.6f, valleyHeight(10.6f, -10.0f), -10.0f, 1.12f);
            addSpruceTree(solid, -3.5f, valleyHeight(-3.5f, -10.2f), -10.2f, 0.88f);
            addOakTree(solid, 3.9f, valleyHeight(3.9f, -12.0f), -12.0f, 0.94f);
            addOakTree(solid, -14.0f, valleyHeight(-14.0f, -12.2f), -12.2f, 1.28f);
            addSpruceTree(solid, 14.2f, valleyHeight(14.2f, -13.4f), -13.4f, 1.28f);

            // A few naturally placed rocks break up the banks without creating a plaza.
            for (int i = 0; i < 24; i++) {
                float side = (i % 2 == 0) ? -1f : 1f;
                float x = side * (7.2f + (i % 5) * 0.78f);
                float z = -13.0f + (i / 2) * 1.10f;
                float s = 0.34f + (i % 4) * 0.13f;
                float y = valleyHeight(x, z);
                boxUniform(solid, x, y + s * 0.28f, z, s * 1.8f, s * 0.9f, s * 1.2f,
                        Atlas.STONE, 0.65f + (i % 3) * 0.06f, 0.63f + (i % 4) * 0.04f,
                        0.70f + (i % 2) * 0.06f);
            }

            // Small foreground plants are scattered along both banks, leaving the hero clear.
            for (int i = 0; i < 42; i++) {
                float x = ((i * 17) % 25) - 12f;
                float z = 2.8f - ((i * 11) % 18) * 0.78f;
                if (Math.abs(x - HERO_X) < 1.4f && z > -0.7f && z < 2.5f) continue;
                float y = valleyHeight(x, z) + 0.02f;
                int tile = i % 4 == 0 ? Atlas.FLOWER_GOLD
                        : (i % 4 == 1 ? Atlas.FLOWER_RED
                        : (i % 4 == 2 ? Atlas.FLOWER_VIOLET : Atlas.GRASS_TUFT));
                addCrossPlant(cross, x, y, z, 0.25f + (i % 3) * 0.055f, tile);
            }

            addCloudCluster(clouds, -15.5f, 7.8f, -28.5f, 1.85f);
            addCloudCluster(clouds, -5.0f, 8.9f, -31.0f, 2.0f);
            addCloudCluster(clouds, 6.8f, 8.4f, -32.5f, 1.9f);
            addCloudCluster(clouds, 18.0f, 7.7f, -27.0f, 1.7f);

            reportSceneLoad(76, "بنضيف الأشجار والمياه وتفاصيل العالم...");
            solidWorldMesh = toWorldMesh(solid);
            emissiveWorldMesh = toWorldMesh(emissive);
            foliageCrossMesh = toWorldMesh(cross);
            waterMesh = toWorldMesh(water);
            portalMesh = null;
            cloudMesh = toWorldMesh(clouds);
        }

        private float valleyHeight(float x, float z) {
            float edge = Math.max(0f, Math.abs(x) / 15.0f - 0.18f);
            float banks = (float) Math.pow(edge, 1.85f) * 3.7f;
            float rolling = 0.12f * (float) Math.sin(x * 0.42f + z * 0.18f)
                    + 0.09f * (float) Math.cos(z * 0.46f - x * 0.21f)
                    + 0.045f * (float) Math.sin((x + z) * 0.83f);
            float riverX = 4.55f + 0.95f * (float) Math.sin(z * 0.28f);
            float riverCut = 0.34f * (float) Math.exp(-((x-riverX)*(x-riverX))/1.0f);
            return GROUND_Y + 0.08f + banks + rolling - riverCut;
        }

        private void addValleyTerrain(List<Float> out) {
            final int columns = 64, rows = 48;
            final float minX = -15.5f, maxX = 15.5f, minZ = -16.0f, maxZ = 8.0f;
            for (int row = 0; row < rows; row++) {
                float z0 = minZ + (maxZ - minZ) * row / rows;
                float z1 = minZ + (maxZ - minZ) * (row + 1) / rows;
                for (int col = 0; col < columns; col++) {
                    float x0 = minX + (maxX - minX) * col / columns;
                    float x1 = minX + (maxX - minX) * (col + 1) / columns;
                    float h00 = valleyHeight(x0, z0), h10 = valleyHeight(x1, z0);
                    float h11 = valleyHeight(x1, z1), h01 = valleyHeight(x0, z1);
                    float variation = ((col * 13 + row * 7) % 11) * 0.009f;
                    float green = 0.94f + variation;
                    addLitTriangle(out, x0,h00,z0, x0,h01,z1, x1,h11,z1,
                            Atlas.GRASS_TOP, 0.93f, green, 0.86f);
                    addLitTriangle(out, x0,h00,z0, x1,h11,z1, x1,h10,z0,
                            Atlas.GRASS_TOP, 0.88f, green - 0.025f, 0.82f);
                }
            }
        }

        private void addValleyRiver(List<Float> out) {
            final int segments = 42;
            for (int i = 0; i < segments; i++) {
                float z0 = 5.0f - i * 0.60f;
                float z1 = z0 - 0.62f;
                float center0 = 4.55f + 0.95f * (float) Math.sin(z0 * 0.28f);
                float center1 = 4.55f + 0.95f * (float) Math.sin(z1 * 0.28f);
                float half = 0.54f + 0.08f * (float) Math.sin(i * 0.73f);
                float left0 = center0 - half, right0 = center0 + half;
                float left1 = center1 - half, right1 = center1 + half;
                float y00 = valleyHeight(left0,z0) + 0.055f;
                float y10 = valleyHeight(right0,z0) + 0.055f;
                float y11 = valleyHeight(right1,z1) + 0.055f;
                float y01 = valleyHeight(left1,z1) + 0.055f;
                wQuadUv(out,left0,y00,z0,right0,y10,z0,right1,y11,z1,left1,y01,z1,
                        0f,1f,0f,0f,0f,1.8f,0.65f,0.82f,0.95f,1f);
            }
        }

        private void addCascade(List<Float> solid, List<Float> water, float x, float topY,
                                float z, float width, float height) {
            float baseY = topY - height;
            boxUniform(solid, x, topY - 0.35f, z - 0.30f,
                    width + 0.95f, 0.78f, 1.25f, Atlas.STONE, 0.66f, 0.64f, 0.72f);
            boxGrass(solid, x, topY + 0.06f, z - 0.38f,
                    width + 1.05f, 0.15f, 1.32f, 0.82f, 0.92f, 0.74f);
            boxUniform(solid, x, baseY - 0.12f, z - 0.05f,
                    width + 0.85f, 0.42f, 0.88f, Atlas.STONE, 0.60f, 0.61f, 0.69f);
            addVerticalWater(water, x, topY - height * 0.5f, z + 0.30f, width, height);
            addHorizontalWater(water, x, valleyHeight(x,z + 0.82f) + 0.08f,
                    z + 0.82f, width * 1.9f, 1.6f);
        }

        private void addMountain(List<Float> out, float cx, float baseY, float cz,
                                 float width, float height, float depth, int seed) {
            final int columns = 28, rows = 20;
            float[][] heights = new float[rows + 1][columns + 1];
            for (int row = 0; row <= rows; row++) {
                float nz = -1f + 2f * row / rows;
                for (int col = 0; col <= columns; col++) {
                    float nx = -1f + 2f * col / columns;
                    float radius = (float) Math.sqrt(nx * nx + nz * nz * 0.90f);
                    float edge = Math.max(0f, 1f - radius);
                    float p1 = (float) Math.exp(-((nx + 0.34f) * (nx + 0.34f) * 13f
                            + (nz + 0.10f) * (nz + 0.10f) * 5.5f));
                    float p2 = 0.92f * (float) Math.exp(-((nx - 0.26f) * (nx - 0.26f) * 15f
                            + (nz - 0.17f) * (nz - 0.17f) * 7.0f));
                    float p3 = 0.58f * (float) Math.exp(-((nx + 0.04f) * (nx + 0.04f) * 28f
                            + (nz - 0.47f) * (nz - 0.47f) * 12f));
                    float ridge = Math.max(p1, Math.max(p2, p3));
                    float noise = 0.035f * (float) Math.sin(seed * 0.17f + nx * 17f + nz * 11f);
                    float profile = (float) Math.pow(edge, 0.70f) * (0.025f + 0.97f * ridge + noise);
                    heights[row][col] = baseY + height * Math.max(0f, profile);
                }
            }
            for (int row = 0; row < rows; row++) {
                float z0 = cz - depth * 0.5f + depth * row / rows;
                float z1 = cz - depth * 0.5f + depth * (row + 1) / rows;
                for (int col = 0; col < columns; col++) {
                    float x0 = cx - width * 0.5f + width * col / columns;
                    float x1 = cx - width * 0.5f + width * (col + 1) / columns;
                    float h00 = heights[row][col], h10 = heights[row][col + 1];
                    float h11 = heights[row + 1][col + 1], h01 = heights[row + 1][col];
                    float center = ((h00 + h01 + h11) / 3f - baseY) / height;
                    float snow = center + 0.035f * (float) Math.sin(seed + row * 0.9f + col) > 0.68f ? 1f : 0f;
                    int tile = snow > 0.5f ? Atlas.SNOW : Atlas.STONE;
                    float shade = 0.84f + ((col * 3 + row * 5 + seed) & 7) * 0.025f;
                    addLitTriangle(out,x0,h00,z0,x0,h01,z1,x1,h11,z1,tile,
                            (snow > 0f ? 0.96f : 0.77f) * shade,
                            (snow > 0f ? 0.98f : 0.76f) * shade,
                            (snow > 0f ? 1.00f : 0.86f) * shade);
                    center = ((h00 + h11 + h10) / 3f - baseY) / height;
                    snow = center + 0.035f * (float) Math.cos(seed + row + col * 1.3f) > 0.68f ? 1f : 0f;
                    tile = snow > 0.5f ? Atlas.SNOW : Atlas.STONE;
                    shade = 0.80f + ((col * 7 + row * 2 + seed) & 7) * 0.027f;
                    addLitTriangle(out,x0,h00,z0,x1,h11,z1,x1,h10,z0,tile,
                            (snow > 0f ? 0.97f : 0.68f) * shade,
                            (snow > 0f ? 0.99f : 0.70f) * shade,
                            (snow > 0f ? 1.00f : 0.80f) * shade);
                }
            }
        }

        private void addLitTriangle(List<Float> out,
                                    float x0,float y0,float z0,float x1,float y1,float z1,
                                    float x2,float y2,float z2,int tile,float r,float g,float b) {
            float ux=x1-x0,uy=y1-y0,uz=z1-z0;
            float vx=x2-x0,vy=y2-y0,vz=z2-z0;
            float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
            float length=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
            if(length>0.00001f){nx/=length;ny/=length;nz/=length;}else{nx=0f;ny=1f;nz=0f;}
            float u0=Atlas.u0(tile),u1=Atlas.u1(tile),v0=Atlas.v0(tile),v1=Atlas.v1(tile);
            wVert(out,x0,y0,z0,nx,ny,nz,u0,v1,r,g,b);
            wVert(out,x1,y1,z1,nx,ny,nz,u0,v0,r,g,b);
            wVert(out,x2,y2,z2,nx,ny,nz,u1,v0,r,g,b);
        }

                private void addOakTree(List<Float> out, float x, float y, float z, float s) {
            // Root base + sturdy trunk
            boxUniform(out, x, y + 0.12f * s, z, 0.34f * s, 0.24f * s, 0.34f * s, Atlas.OAK_LOG, 0.84f, 0.78f, 0.76f);
            boxUniform(out, x, y + 0.68f * s, z, 0.26f * s, 1.12f * s, 0.26f * s, Atlas.OAK_LOG, 0.92f, 0.88f, 0.84f);
            // Multi-cluster lush canopy
            boxUniform(out, x, y + 1.24f * s, z, 1.18f * s, 0.48f * s, 1.12f * s, Atlas.LEAVES_OAK, 0.82f, 0.92f, 0.76f);
            boxUniform(out, x - 0.14f * s, y + 1.56f * s, z + 0.08f * s, 0.90f * s, 0.40f * s, 0.88f * s, Atlas.LEAVES_OAK, 0.95f, 1.00f, 0.84f);
            boxUniform(out, x + 0.18f * s, y + 1.48f * s, z - 0.14f * s, 0.64f * s, 0.36f * s, 0.66f * s, Atlas.LEAVES_OAK, 0.88f, 0.96f, 0.80f);
            boxUniform(out, x + 0.02f * s, y + 1.84f * s, z, 0.56f * s, 0.28f * s, 0.56f * s, Atlas.LEAVES_OAK, 1.02f, 1.06f, 0.88f);
        }

        private void addSpruceTree(List<Float> out, float x, float y, float z, float s) {
            boxUniform(out, x, y + 0.52f * s, z, 0.22f * s, 1.04f * s, 0.22f * s, Atlas.OAK_LOG, 0.80f, 0.72f, 0.70f);
            boxUniform(out, x, y + 0.92f * s, z, 1.12f * s, 0.34f * s, 1.12f * s, Atlas.LEAVES_SPRUCE, 0.82f, 0.92f, 0.86f);
            boxUniform(out, x, y + 1.24f * s, z, 0.88f * s, 0.34f * s, 0.88f * s, Atlas.LEAVES_SPRUCE, 0.88f, 0.98f, 0.90f);
            boxUniform(out, x, y + 1.56f * s, z, 0.64f * s, 0.34f * s, 0.64f * s, Atlas.LEAVES_SPRUCE, 0.94f, 1.04f, 0.94f);
            boxUniform(out, x, y + 1.88f * s, z, 0.40f * s, 0.34f * s, 0.40f * s, Atlas.LEAVES_SPRUCE, 1.00f, 1.08f, 0.98f);
            boxUniform(out, x, y + 2.16f * s, z, 0.22f * s, 0.26f * s, 0.22f * s, Atlas.LEAVES_SPRUCE, 1.06f, 1.12f, 1.02f);
        }

        private void addLampPost(List<Float> solid, List<Float> emissive, float x, float y, float z) {
            boxUniform(solid, x, y + 0.08f, z, 0.28f, 0.16f, 0.28f, Atlas.STONE_BRICK, 0.88f, 0.88f, 0.96f);
            boxUniform(solid, x, y + 0.62f, z, 0.11f, 0.94f, 0.11f, Atlas.DARK_WOOD, 0.92f, 0.86f, 0.82f);
            boxUniform(solid, x, y + 1.12f, z, 0.26f, 0.06f, 0.26f, Atlas.DARK_WOOD, 0.92f, 0.86f, 0.82f);
            boxUniform(emissive, x, y + 1.27f, z, 0.22f, 0.24f, 0.22f, Atlas.LANTERN, 1.0f, 0.94f, 0.82f);
            boxUniform(solid, x, y + 1.43f, z, 0.30f, 0.08f, 0.30f, Atlas.DARK_WOOD, 0.88f, 0.84f, 0.82f);
        }

        private void addRuinPillar(List<Float> out, float x, float y, float z, float s) {
            boxUniform(out, x, y + 0.12f * s, z, 0.60f * s, 0.24f * s, 0.60f * s, Atlas.MOSSY_BRICK, 0.92f, 0.94f, 0.96f);
            boxUniform(out, x, y + 0.68f * s, z, 0.42f * s, 0.92f * s, 0.42f * s, Atlas.STONE_BRICK, 0.88f, 0.90f, 0.96f);
            boxUniform(out, x, y + 1.20f * s, z, 0.56f * s, 0.16f * s, 0.56f * s, Atlas.MOSSY_BRICK, 0.94f, 0.96f, 0.98f);
        }

        private void addCloudCluster(List<Float> out, float x, float y, float z, float s) {
            boxUniform(out, x, y, z, 2.8f * s, 0.42f * s, 1.3f * s, Atlas.CLOUD, 1.00f, 0.94f, 0.96f);
            boxUniform(out, x + 0.5f * s, y + 0.32f * s, z - 0.1f * s, 1.6f * s, 0.32f * s, 0.95f * s, Atlas.CLOUD, 1.02f, 0.96f, 0.98f);
        }

        // ---------------------------------------------------------------------
        // Drawing routines
        // ---------------------------------------------------------------------

        private void drawSky() {
            if (skyBuffer == null) return;
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glDepthMask(false);
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glUseProgram(skyProgram);
            GLES20.glUniform1f(skyYawH, worldYaw / 45f);
            GLES20.glUniform1f(skyTimeH, idleTime);
            GLES20.glUniform1f(skyAspectH, aspect);
            skyBuffer.position(0);
            GLES20.glEnableVertexAttribArray(skyPosH);
            GLES20.glVertexAttribPointer(skyPosH, 2, GLES20.GL_FLOAT, false, 8, skyBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            GLES20.glDisableVertexAttribArray(skyPosH);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawClouds() {
            float drift = 2.8f * (float) Math.sin(idleTime * 0.08f);
            Matrix.setIdentityM(tempModel, 0);
            Matrix.translateM(tempModel, 0, drift, 0f, 0f);
            Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);
            GLES20.glDepthMask(false);
            drawWorldMesh(cloudMesh, combinedModel, mvp, 0f, 0f, 0.65f, 0.80f, true);
            GLES20.glDepthMask(true);
        }

        private void drawWorldMesh(Mesh mesh, float[] modelMat, float[] mvpMat,
                                   float uvX, float uvY, float emissive, float alpha, boolean cull) {
            drawWorldMeshWithTexture(mesh, atlasTextureId, modelMat, mvpMat, uvX, uvY, emissive, alpha, cull);
        }

        private void drawWorldMeshWithTexture(Mesh mesh, int textureId, float[] modelMat, float[] mvpMat,
                                              float uvX, float uvY, float emissive, float alpha, boolean cull) {
            if (mesh == null || mesh.vertexCount <= 0 || mesh.buffer == null || textureId == 0) return;
            if (cull) GLES20.glEnable(GLES20.GL_CULL_FACE);
            else GLES20.glDisable(GLES20.GL_CULL_FACE);

            GLES20.glUseProgram(worldProgram);
            GLES20.glUniformMatrix4fv(worldMvpH, 1, false, mvpMat, 0);
            GLES20.glUniformMatrix4fv(worldModelH, 1, false, modelMat, 0);
            GLES20.glUniform2f(worldUvOffH, uvX, uvY);
            GLES20.glUniform3f(worldSunH, SUN_DIR[0], SUN_DIR[1], SUN_DIR[2]);
            GLES20.glUniform3f(worldFogColorH, FOG_COLOR[0], FOG_COLOR[1], FOG_COLOR[2]);
            GLES20.glUniform1f(worldFogStartH, 13.0f);
            GLES20.glUniform1f(worldFogEndH, 56.0f);
            GLES20.glUniform1f(worldEmissiveH, emissive);
            GLES20.glUniform1f(worldAlphaH, alpha);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glUniform1i(worldTexH, 0);

            FloatBuffer buf = mesh.buffer;
            buf.position(0);
            GLES20.glEnableVertexAttribArray(worldPosH);
            GLES20.glVertexAttribPointer(worldPosH, 3, GLES20.GL_FLOAT, false, WORLD_STRIDE_BYTES, buf);
            buf.position(3);
            GLES20.glEnableVertexAttribArray(worldNormH);
            GLES20.glVertexAttribPointer(worldNormH, 3, GLES20.GL_FLOAT, false, WORLD_STRIDE_BYTES, buf);
            buf.position(6);
            GLES20.glEnableVertexAttribArray(worldUvH);
            GLES20.glVertexAttribPointer(worldUvH, 2, GLES20.GL_FLOAT, false, WORLD_STRIDE_BYTES, buf);
            buf.position(8);
            GLES20.glEnableVertexAttribArray(worldTintH);
            GLES20.glVertexAttribPointer(worldTintH, 3, GLES20.GL_FLOAT, false, WORLD_STRIDE_BYTES, buf);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);

            GLES20.glDisableVertexAttribArray(worldPosH);
            GLES20.glDisableVertexAttribArray(worldNormH);
            GLES20.glDisableVertexAttribArray(worldUvH);
            GLES20.glDisableVertexAttribArray(worldTintH);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawHeroShadow() {
            if (softQuadBuffer == null) return;
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(false);
            Matrix.setIdentityM(tempModel, 0);
            Matrix.translateM(tempModel, 0, HERO_X, valleyHeight(HERO_X,HERO_Z) + 0.015f, HERO_Z);
            Matrix.rotateM(tempModel, 0, -90f, 1f, 0f, 0f);
            float pulse = 1.0f - 0.04f * (float) Math.sin(idleTime * 1.6f);
            Matrix.scaleM(tempModel, 0, 1.34f * zoom * pulse, 0.92f * zoom * pulse, 1f);
            Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);
            drawSoftQuad(mvp, 0.035f, 0.028f, 0.045f, 0.82f);
            // A stretched secondary lobe gives the grounded contact shadow a visible
            // direction, following the same low sunset angle as the tree shadows.
            float castX = HERO_X + 0.42f, castZ = HERO_Z - 1.05f;
            Matrix.setIdentityM(tempModel, 0);
            Matrix.translateM(tempModel, 0, castX, valleyHeight(castX,castZ) + 0.020f, castZ);
            Matrix.rotateM(tempModel, 0, -90f, 1f, 0f, 0f);
            Matrix.scaleM(tempModel, 0, 0.76f * zoom, 1.62f * zoom, 1f);
            Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);
            drawSoftQuad(mvp, 0.035f, 0.028f, 0.045f, 0.42f);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawEnvironmentShadows() {
            if (softQuadBuffer == null) return;
            float[][] trees = {
                    {-5.8f,0.2f,1.22f},{5.6f,-0.6f,1.10f},
                    {-8.0f,-4.2f,1.18f},{8.2f,-5.0f,1.15f},
                    {-10.0f,-8.4f,1.12f},{10.6f,-10.0f,1.12f},
                    {-3.5f,-10.2f,0.88f},{3.9f,-12.0f,0.94f}
            };
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(false);
            for (float[] tree : trees) {
                float x = tree[0], z = tree[1], scale = tree[2];
                // Narrow trunk shadow, then several overlapping crown lobes. Each lobe
                // uses a feathered radial shader so the silhouette fades into the grass
                // instead of looking like a hard black decal.
                drawGroundShadowBlob(x + 0.45f*scale, z - 0.92f*scale,
                        0.20f*scale, 0.78f*scale, 0.24f);
                drawGroundShadowBlob(x + 0.95f*scale, z - 2.12f*scale,
                        0.76f*scale, 1.06f*scale, 0.27f);
                drawGroundShadowBlob(x + 0.30f*scale, z - 2.52f*scale,
                        0.66f*scale, 0.82f*scale, 0.22f);
                drawGroundShadowBlob(x + 1.72f*scale, z - 2.38f*scale,
                        0.62f*scale, 0.86f*scale, 0.23f);
            }
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawGroundShadowBlob(float x, float z, float radiusX,
                                          float radiusZ, float alpha) {
            Matrix.setIdentityM(tempModel, 0);
            Matrix.translateM(tempModel, 0, x, valleyHeight(x,z) + 0.020f, z);
            Matrix.rotateM(tempModel, 0, -90f, 1f, 0f, 0f);
            Matrix.scaleM(tempModel, 0, radiusX, radiusZ, 1f);
            Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);
            drawSoftQuad(mvp, 0.026f, 0.028f, 0.040f, alpha);
        }

                private void drawHeroCharacter() {
            Bitmap image = bitmap;
            if (image == null || image.isRecycled()) return;
            if (uploadedSkin != image) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTextureId);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0);
                buildCharacterParts(image, image.getWidth(), image.getHeight(), cape);
                uploadedSkin = image;
            }
            if (torsoPart == null) return;

            // Hero root is placed at the sampled natural ground height; local feet begin at Y=0
            // Model local feet bottom is Y = 0.0f; head top is Y = 1.92f (Minecraft 32px scaled by 0.06)
            Matrix.setIdentityM(tempModel, 0);
            Matrix.translateM(tempModel, 0, HERO_X, valleyHeight(HERO_X,HERO_Z), HERO_Z);
            Matrix.rotateM(tempModel, 0, playerYaw, 0f, 1f, 0f);
            Matrix.rotateM(tempModel, 0, pitch, 1f, 0f, 0f);
            Matrix.scaleM(tempModel, 0, zoom * 1.08f, zoom * 1.08f, zoom * 1.08f);
            Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);

            GLES20.glUseProgram(charProgram);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTextureId);
            GLES20.glUniform1i(charTexH, 0);
            GLES20.glUniform3f(charSunH, SUN_DIR[0], SUN_DIR[1], SUN_DIR[2]);
            GLES20.glUniform1f(charUnlitH, 0f);

            if (cape) {
                float sway = 6f + 4.5f * (float) Math.sin(idleTime * 1.55f);
                drawPart(capePart, combinedModel, sway, 0f, 0f, 0f);
                return;
            }

            float breath = (float) Math.sin(idleTime * 1.65f);
            float headYaw = 8f * (float) Math.sin(idleTime * 0.62f);
            float headPitch = -2.5f + 2.2f * (float) Math.sin(idleTime * 0.95f);
            float armSwing = 5.5f + 3.8f * breath;
            float armFlare = 3.2f + 1.1f * (float) Math.cos(idleTime * 1.65f);

            // Grounded legs with slight heroic stance offset
            drawPart(rightLegPart, combinedModel, 0f, -2.5f, 0f, 0f);
            drawPart(leftLegPart, combinedModel, 0f, 2.5f, 0f, 0f);

            // Torso breathing slightly
            drawPart(torsoPart, combinedModel, 0f, 0f, 0f, 0.012f * breath);

            // Arms swung naturally with shoulder pivot
            drawPart(rightArmPart, combinedModel, -armSwing, 0f, -armFlare, 0.012f * breath);
            drawPart(leftArmPart, combinedModel, armSwing * 0.65f, 0f, armFlare, 0.012f * breath);

            // Head gently glancing around
            drawPart(headPart, combinedModel, headPitch, headYaw, 0f, 0.015f * breath);
        }

        private void drawPart(PartMesh part, float[] rootModel, float rx, float ry, float rz, float bobY) {
            if (part == null || part.base == null) return;
            Matrix.setIdentityM(partModel, 0);
            Matrix.translateM(partModel, 0, part.px, part.py + bobY, part.pz);
            if (ry != 0f) Matrix.rotateM(partModel, 0, ry, 0f, 1f, 0f);
            if (rx != 0f) Matrix.rotateM(partModel, 0, rx, 1f, 0f, 0f);
            if (rz != 0f) Matrix.rotateM(partModel, 0, rz, 0f, 0f, 1f);

            float[] worldPart = new float[16];
            Matrix.multiplyMM(worldPart, 0, rootModel, 0, partModel, 0);
            Matrix.multiplyMM(mvp, 0, vp, 0, worldPart, 0);

            GLES20.glUniformMatrix4fv(charModelH, 1, false, worldPart, 0);
            GLES20.glUniformMatrix4fv(charMvpH, 1, false, mvp, 0);

            GLES20.glEnable(GLES20.GL_CULL_FACE);
            drawCharMesh(part.base);
            if (part.overlay != null) {
                GLES20.glDisable(GLES20.GL_CULL_FACE);
                drawCharMesh(part.overlay);
                GLES20.glEnable(GLES20.GL_CULL_FACE);
            }
        }

        private void drawCharMesh(Mesh mesh) {
            if (mesh == null || mesh.vertexCount <= 0) return;
            FloatBuffer buf = mesh.buffer;
            buf.position(0);
            GLES20.glEnableVertexAttribArray(charPosH);
            GLES20.glVertexAttribPointer(charPosH, 3, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, buf);
            buf.position(3);
            GLES20.glEnableVertexAttribArray(charNormH);
            GLES20.glVertexAttribPointer(charNormH, 3, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, buf);
            buf.position(6);
            GLES20.glEnableVertexAttribArray(charUvH);
            GLES20.glVertexAttribPointer(charUvH, 2, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, buf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);
            GLES20.glDisableVertexAttribArray(charPosH);
            GLES20.glDisableVertexAttribArray(charNormH);
            GLES20.glDisableVertexAttribArray(charUvH);
        }

        private void drawStationPanels() {
            if (panelBuffer == null) return;
            Bitmap[] images = stationBitmaps;
            boolean upload = stationTexturesDirty;

            for (int i = 0; i < 4; i++) {
                Bitmap img = images != null ? images[i] : null;
                if (img != null && !img.isRecycled() && upload) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, img, 0);
                }

                float pulseScale = 1f + 0.08f * stationPulse[i];

                // Grounded architectural kiosk frame drawn with the atlas world shader
                Matrix.setIdentityM(tempModel, 0);
                Matrix.translateM(tempModel, 0, STATION_POS[i][0], STATION_POS[i][1], STATION_POS[i][2]);
                Matrix.rotateM(tempModel, 0, STATION_YAW[i], 0f, 1f, 0f);
                Matrix.scaleM(tempModel, 0, pulseScale, pulseScale, pulseScale);
                Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
                Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);

                // Build kiosk frame locally via cached small geometry
                drawKioskFrame(i, combinedModel, mvp);

                if (img == null || img.isRecycled() || stationTextureIds[i] == 0) continue;

                // Crisp live display card inside the kiosk frame (slightly unlit for easy readability)
                GLES20.glUseProgram(charProgram);
                GLES20.glUniformMatrix4fv(charModelH, 1, false, combinedModel, 0);
                GLES20.glUniformMatrix4fv(charMvpH, 1, false, mvp, 0);
                GLES20.glUniform3f(charSunH, SUN_DIR[0], SUN_DIR[1], SUN_DIR[2]);
                GLES20.glUniform1f(charUnlitH, 0.88f);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stationTextureIds[i]);
                GLES20.glUniform1i(charTexH, 0);

                panelBuffer.position(0);
                GLES20.glEnableVertexAttribArray(charPosH);
                GLES20.glVertexAttribPointer(charPosH, 3, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, panelBuffer);
                panelBuffer.position(3);
                GLES20.glEnableVertexAttribArray(charNormH);
                GLES20.glVertexAttribPointer(charNormH, 3, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, panelBuffer);
                panelBuffer.position(6);
                GLES20.glEnableVertexAttribArray(charUvH);
                GLES20.glVertexAttribPointer(charUvH, 2, GLES20.GL_FLOAT, false, CHAR_STRIDE_BYTES, panelBuffer);
                GLES20.glEnable(GLES20.GL_CULL_FACE);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 12);
                GLES20.glDisableVertexAttribArray(charPosH);
                GLES20.glDisableVertexAttribArray(charNormH);
                GLES20.glDisableVertexAttribArray(charUvH);
            }
            if (upload) stationTexturesDirty = false;
        }

        private void drawKioskFrame(int index, float[] modelMat, float[] mvpMat) {
            if (kioskFrameMeshes[index] == null) {
                List<Float> frame = new ArrayList<>();
                List<Float> glow = new ArrayList<>();
                // Frame border behind & around the screen
                boxUniform(frame, 0f, 0f, 0f, 1.12f, 0.80f, 0.082f, Atlas.DARK_WOOD, 0.90f, 0.88f, 0.94f);
                // Side pillars
                boxUniform(frame, -0.58f, -0.22f, 0f, 0.09f, 1.16f, 0.11f, Atlas.DARK_WOOD, 0.88f, 0.85f, 0.84f);
                boxUniform(frame,  0.58f, -0.22f, 0f, 0.09f, 1.16f, 0.11f, Atlas.DARK_WOOD, 0.88f, 0.85f, 0.84f);
                // Sloped overhang roof cap
                boxUniform(frame, 0f, 0.44f, 0f, 1.32f, 0.09f, 0.30f, Atlas.OAK_PLANKS, 0.98f, 0.92f, 0.88f);
                boxUniform(frame, 0f, 0.50f, 0f, 1.14f, 0.06f, 0.22f, Atlas.DARK_WOOD, 0.92f, 0.88f, 0.90f);
                // Stone pedestal foot
                boxUniform(frame, 0f, -0.78f, 0f, 1.30f, 0.14f, 0.30f, Atlas.STONE_BRICK, 0.90f, 0.90f, 0.98f);
                // Glowing category accent strip on top & base
                int accent = STATION_ACCENT_TILES[index];
                boxUniform(glow, 0f, 0.39f, 0.08f, 1.06f, 0.045f, 0.04f, accent, 1f, 1f, 1f);
                boxUniform(glow, 0f, -0.40f, 0.06f, 1.06f, 0.045f, 0.04f, accent, 1f, 1f, 1f);
                kioskFrameMeshes[index] = toWorldMesh(frame);
                kioskGlowMeshes[index] = toWorldMesh(glow);
            }
            drawWorldMesh(kioskFrameMeshes[index], modelMat, mvpMat, 0f, 0f, 0f, 1f, true);
            drawWorldMesh(kioskGlowMeshes[index], modelMat, mvpMat, 0f, 0f, 0.96f, 1f, true);
        }

        private void drawFireflies() {
            if (softQuadBuffer == null) return;
            GLES20.glDisable(GLES20.GL_CULL_FACE);
            GLES20.glDepthMask(false);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE);

            for (int i = 0; i < FIREFLY_COUNT; i++) {
                float[] f = fireflies[i];
                float phase = f[3];
                float fx = f[0] + 0.18f * (float) Math.sin(idleTime * 0.65f + phase);
                float fy = f[1] + 0.22f * (float) Math.sin(idleTime * 1.1f + phase * 1.3f);
                float fz = f[2] + 0.16f * (float) Math.cos(idleTime * 0.55f + phase);
                float twinkle = 0.45f + 0.55f * (float) Math.sin(idleTime * 2.8f + phase * 2.1f);
                float s = f[4] * (0.8f + 0.35f * twinkle);

                Matrix.setIdentityM(tempModel, 0);
                Matrix.translateM(tempModel, 0, fx, fy, fz);
                // Counter-rotate so soft glow billboards always face the viewer
                Matrix.rotateM(tempModel, 0, -worldYaw, 0f, 1f, 0f);
                Matrix.scaleM(tempModel, 0, s, s, s);
                Matrix.multiplyMM(combinedModel, 0, worldModel, 0, tempModel, 0);
                Matrix.multiplyMM(mvp, 0, vp, 0, combinedModel, 0);

                // Cool motes skim over the river; golden fireflies stay around the grass.
                if (Math.abs(fx - 4.5f) < 1.8f && fz < -2.0f) {
                    drawSoftQuad(mvp, 0.40f, 0.82f, 1.00f, twinkle * 0.82f);
                } else {
                    drawSoftQuad(mvp, 1.00f, 0.82f, 0.38f, twinkle * 0.86f);
                }
            }

            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(true);
            GLES20.glEnable(GLES20.GL_CULL_FACE);
        }

        private void drawSoftQuad(float[] mvpMat, float r, float g, float b, float a) {
            GLES20.glUseProgram(softProgram);
            GLES20.glUniformMatrix4fv(softMvpH, 1, false, mvpMat, 0);
            GLES20.glUniform4f(softColorH, r, g, b, a);
            softQuadBuffer.position(0);
            GLES20.glEnableVertexAttribArray(softPosH);
            GLES20.glVertexAttribPointer(softPosH, 3, GLES20.GL_FLOAT, false, 20, softQuadBuffer);
            softQuadBuffer.position(3);
            GLES20.glEnableVertexAttribArray(softUvH);
            GLES20.glVertexAttribPointer(softUvH, 2, GLES20.GL_FLOAT, false, 20, softQuadBuffer);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
            GLES20.glDisableVertexAttribArray(softPosH);
            GLES20.glDisableVertexAttribArray(softUvH);
        }

        // ---------------------------------------------------------------------
        // Articulated Minecraft Character Geometry Builder (feet flush at Y = 0)
        // ---------------------------------------------------------------------

        private void buildCharacterParts(Bitmap skin, int tw, int th, boolean isCape) {
            final float px = 0.06f; // 1 Minecraft skin pixel = 0.06 world units (32px tall = 1.92)
            if (isCape) {
                capePart = new PartMesh(0f, 1.44f, -0.02f);
                List<Float> d = new ArrayList<>();
                UvRect f = new UvRect(0, 0, tw, th);
                charBox(d, 0f, -0.60f, -0.08f, 10 * px, 16 * px, 1 * px, f, f, f, f, f, f, tw, th);
                capePart.base = toCharMesh(d);
                return;
            }

            boolean classic64 = tw >= 64 && th >= 64;
            boolean slimRight = classic64 && hasTransparentColumn(skin, 54, 20, 12);
            boolean slimLeft = classic64 && hasTransparentColumn(skin, 46, 52, 12);
            float armW = slimRight ? 3f : 4f;
            float leftArmW = slimLeft ? 3f : 4f;

            // Legs: pivot at hip (Y = 12px = 0.72), bottom at Y = 0
            rightLegPart = new PartMesh(-2f * px, 12f * px, 0f);
            List<Float> rl = new ArrayList<>(), rlo = new ArrayList<>();
            charBox(rl, 0f, -6f * px, 0f, 4 * px, 12 * px, 4 * px,
                    new UvRect(4, 20, 4, 12), new UvRect(12, 20, 4, 12),
                    new UvRect(8, 20, 4, 12), new UvRect(0, 20, 4, 12),
                    new UvRect(4, 16, 4, 4), new UvRect(8, 16, 4, 4), tw, th);
            if (classic64) {
                charBox(rlo, 0f, -6f * px, 0f, 4.45f * px, 12.45f * px, 4.45f * px,
                        new UvRect(4, 36, 4, 12), new UvRect(12, 36, 4, 12),
                        new UvRect(8, 36, 4, 12), new UvRect(0, 36, 4, 12),
                        new UvRect(4, 32, 4, 4), new UvRect(8, 32, 4, 4), tw, th);
            }
            rightLegPart.base = toCharMesh(rl);
            rightLegPart.overlay = rlo.isEmpty() ? null : toCharMesh(rlo);

            leftLegPart = new PartMesh(2f * px, 12f * px, 0f);
            List<Float> ll = new ArrayList<>(), llo = new ArrayList<>();
            if (classic64) {
                charBox(ll, 0f, -6f * px, 0f, 4 * px, 12 * px, 4 * px,
                        new UvRect(20, 52, 4, 12), new UvRect(28, 52, 4, 12),
                        new UvRect(24, 52, 4, 12), new UvRect(16, 52, 4, 12),
                        new UvRect(20, 48, 4, 4), new UvRect(24, 48, 4, 4), tw, th);
                charBox(llo, 0f, -6f * px, 0f, 4.45f * px, 12.45f * px, 4.45f * px,
                        new UvRect(4, 52, 4, 12), new UvRect(12, 52, 4, 12),
                        new UvRect(8, 52, 4, 12), new UvRect(0, 52, 4, 12),
                        new UvRect(4, 48, 4, 4), new UvRect(8, 48, 4, 4), tw, th);
            } else {
                charBox(ll, 0f, -6f * px, 0f, 4 * px, 12 * px, 4 * px,
                        new UvRect(4, 20, 4, 12), new UvRect(12, 20, 4, 12),
                        new UvRect(8, 20, 4, 12), new UvRect(0, 20, 4, 12),
                        new UvRect(4, 16, 4, 4), new UvRect(8, 16, 4, 4), tw, th);
            }
            leftLegPart.base = toCharMesh(ll);
            leftLegPart.overlay = llo.isEmpty() ? null : toCharMesh(llo);

            // Torso: Y = 12px..24px
            torsoPart = new PartMesh(0f, 18f * px, 0f);
            List<Float> t = new ArrayList<>(), to = new ArrayList<>();
            charBox(t, 0f, 0f, 0f, 8 * px, 12 * px, 4 * px,
                    new UvRect(20, 20, 8, 12), new UvRect(32, 20, 8, 12),
                    new UvRect(28, 20, 4, 12), new UvRect(16, 20, 4, 12),
                    new UvRect(20, 16, 8, 4), new UvRect(28, 16, 8, 4), tw, th);
            if (classic64) {
                charBox(to, 0f, 0f, 0f, 8.5f * px, 12.5f * px, 4.5f * px,
                        new UvRect(20, 36, 8, 12), new UvRect(32, 36, 8, 12),
                        new UvRect(28, 36, 4, 12), new UvRect(16, 36, 4, 12),
                        new UvRect(20, 32, 8, 4), new UvRect(28, 32, 8, 4), tw, th);
            }
            torsoPart.base = toCharMesh(t);
            torsoPart.overlay = to.isEmpty() ? null : toCharMesh(to);

            // Arms: pivot at shoulder (Y = 22px)
            rightArmPart = new PartMesh(-(4f + armW * 0.5f) * px, 22f * px, 0f);
            List<Float> ra = new ArrayList<>(), rao = new ArrayList<>();
            UvRect[] raUv = armFaces(false, slimRight, false);
            charBox(ra, 0f, -4f * px, 0f, armW * px, 12 * px, 4 * px,
                    raUv[0], raUv[1], raUv[2], raUv[3], raUv[4], raUv[5], tw, th);
            if (classic64) {
                UvRect[] raoUv = armFaces(false, slimRight, true);
                charBox(rao, 0f, -4f * px, 0f, (armW + 0.5f) * px, 12.5f * px, 4.5f * px,
                        raoUv[0], raoUv[1], raoUv[2], raoUv[3], raoUv[4], raoUv[5], tw, th);
            }
            rightArmPart.base = toCharMesh(ra);
            rightArmPart.overlay = rao.isEmpty() ? null : toCharMesh(rao);

            leftArmPart = new PartMesh((4f + leftArmW * 0.5f) * px, 22f * px, 0f);
            List<Float> la = new ArrayList<>(), lao = new ArrayList<>();
            UvRect[] laUv = classic64 ? armFaces(true, slimLeft, false) : raUv;
            charBox(la, 0f, -4f * px, 0f, leftArmW * px, 12 * px, 4 * px,
                    laUv[0], laUv[1], laUv[2], laUv[3], laUv[4], laUv[5], tw, th);
            if (classic64) {
                UvRect[] laoUv = armFaces(true, slimLeft, true);
                charBox(lao, 0f, -4f * px, 0f, (leftArmW + 0.5f) * px, 12.5f * px, 4.5f * px,
                        laoUv[0], laoUv[1], laoUv[2], laoUv[3], laoUv[4], laoUv[5], tw, th);
            }
            leftArmPart.base = toCharMesh(la);
            leftArmPart.overlay = lao.isEmpty() ? null : toCharMesh(lao);

            // Head: pivot at neck (Y = 24px)
            headPart = new PartMesh(0f, 24f * px, 0f);
            List<Float> h = new ArrayList<>(), ho = new ArrayList<>();
            charBox(h, 0f, 4f * px, 0f, 8 * px, 8 * px, 8 * px,
                    new UvRect(8, 8, 8, 8), new UvRect(24, 8, 8, 8),
                    new UvRect(0, 8, 8, 8), new UvRect(16, 8, 8, 8),
                    new UvRect(8, 0, 8, 8), new UvRect(16, 0, 8, 8), tw, th);
            charBox(ho, 0f, 4f * px, 0f, 8.65f * px, 8.65f * px, 8.65f * px,
                    new UvRect(40, 8, 8, 8), new UvRect(56, 8, 8, 8),
                    new UvRect(32, 8, 8, 8), new UvRect(48, 8, 8, 8),
                    new UvRect(40, 0, 8, 8), new UvRect(48, 0, 8, 8), tw, th);
            headPart.base = toCharMesh(h);
            headPart.overlay = toCharMesh(ho);
        }

        private boolean hasTransparentColumn(Bitmap image, int x, int y, int height) {
            if (image == null || image.isRecycled() || x < 0 || x >= image.getWidth()
                    || y < 0 || y + height > image.getHeight()) return false;
            for (int row = y; row < y + height; row++) {
                if (((image.getPixel(x, row) >>> 24) & 0xFF) != 0) return false;
            }
            return true;
        }

        private UvRect[] armFaces(boolean left, boolean slim, boolean overlay) {
            if (!left) {
                int y = overlay ? 36 : 20;
                int top = overlay ? 32 : 16;
                if (slim) return new UvRect[]{
                    new UvRect(44, y, 3, 12), new UvRect(51, y, 3, 12),
                    new UvRect(47, y, 4, 12), new UvRect(40, y, 4, 12),
                    new UvRect(44, top, 3, 4), new UvRect(47, top, 3, 4)
                };
                return new UvRect[]{
                    new UvRect(44, y, 4, 12), new UvRect(52, y, 4, 12),
                    new UvRect(48, y, 4, 12), new UvRect(40, y, 4, 12),
                    new UvRect(44, top, 4, 4), new UvRect(48, top, 4, 4)
                };
            }
            int xBase = overlay ? 48 : 32;
            int y = 52, top = 48;
            if (slim) return new UvRect[]{
                new UvRect(xBase + 4, y, 3, 12), new UvRect(xBase + 11, y, 3, 12),
                new UvRect(xBase + 7, y, 4, 12), new UvRect(xBase, y, 4, 12),
                new UvRect(xBase + 4, top, 3, 4), new UvRect(xBase + 7, top, 3, 4)
            };
            return new UvRect[]{
                new UvRect(xBase + 4, y, 4, 12), new UvRect(xBase + 12, y, 4, 12),
                new UvRect(xBase + 8, y, 4, 12), new UvRect(xBase, y, 4, 12),
                new UvRect(xBase + 4, top, 4, 4), new UvRect(xBase + 8, top, 4, 4)
            };
        }

        // ---------------------------------------------------------------------
        // Low-level voxel / mesh emitters
        // ---------------------------------------------------------------------

        private void boxGrass(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                              float r, float g, float b) {
            boxTiles(out, cx, cy, cz, w, h, d,
                    Atlas.GRASS_SIDE, Atlas.GRASS_TOP, Atlas.DIRT, r, g, b);
        }

        private void boxTopSide(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                                int topTile, int sideTile, float r, float g, float b) {
            boxTiles(out, cx, cy, cz, w, h, d, sideTile, topTile, sideTile, r, g, b);
        }

        private void boxUniform(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                                int tile, float r, float g, float b) {
            boxTiles(out, cx, cy, cz, w, h, d, tile, tile, tile, r, g, b);
        }

        private void boxTiles(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                              int sideTile, int topTile, int bottomTile, float r, float g, float b) {
            float x0 = cx - w * 0.5f, x1 = cx + w * 0.5f;
            float y0 = cy - h * 0.5f, y1 = cy + h * 0.5f;
            float z0 = cz - d * 0.5f, z1 = cz + d * 0.5f;

            // Front (+Z)
            wQuad(out, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1, 0f,0f,1f, sideTile, r, g, b, 1.00f);
            // Back (-Z)
            wQuad(out, x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0, 0f,0f,-1f, sideTile, r, g, b, 0.90f);
            // Left (-X)
            wQuad(out, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0, -1f,0f,0f, sideTile, r, g, b, 0.92f);
            // Right (+X)
            wQuad(out, x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1, 1f,0f,0f, sideTile, r, g, b, 0.94f);
            // Top (+Y)
            wQuad(out, x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0, 0f,1f,0f, topTile, r, g, b, 1.04f);
            // Bottom (-Y)
            wQuad(out, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1, 0f,-1f,0f, bottomTile, r, g, b, 0.72f);
        }

        private void wQuad(List<Float> out,
                           float x0, float y0, float z0, float x1, float y1, float z1,
                           float x2, float y2, float z2, float x3, float y3, float z3,
                           float nx, float ny, float nz, int tile, float r, float g, float b, float ao) {
            float u0 = Atlas.u0(tile), u1 = Atlas.u1(tile);
            float v0 = Atlas.v0(tile), v1 = Atlas.v1(tile);
            float cr = r * ao, cg = g * ao, cb = b * ao;
            wVert(out, x0, y0, z0, nx, ny, nz, u0, v1, cr, cg, cb);
            wVert(out, x1, y1, z1, nx, ny, nz, u1, v1, cr, cg, cb);
            wVert(out, x2, y2, z2, nx, ny, nz, u1, v0, cr, cg, cb);
            wVert(out, x0, y0, z0, nx, ny, nz, u0, v1, cr, cg, cb);
            wVert(out, x2, y2, z2, nx, ny, nz, u1, v0, cr, cg, cb);
            wVert(out, x3, y3, z3, nx, ny, nz, u0, v0, cr, cg, cb);
        }

        private void wVert(List<Float> out, float x, float y, float z,
                           float nx, float ny, float nz, float u, float v, float r, float g, float b) {
            out.add(x); out.add(y); out.add(z);
            out.add(nx); out.add(ny); out.add(nz);
            out.add(u); out.add(v);
            out.add(r); out.add(g); out.add(b);
        }

        private void addCrossPlant(List<Float> out, float cx, float baseY, float cz, float size, int tile) {
            float hs = size * 0.5f;
            float y1 = baseY + size;
            wQuad(out, cx - hs, baseY, cz - hs, cx + hs, baseY, cz + hs,
                    cx + hs, y1, cz + hs, cx - hs, y1, cz - hs, 0f, 1f, 0f, tile, 1f, 1f, 1f, 1f);
            wQuad(out, cx - hs, baseY, cz + hs, cx + hs, baseY, cz - hs,
                    cx + hs, y1, cz - hs, cx - hs, y1, cz + hs, 0f, 1f, 0f, tile, 1f, 1f, 1f, 1f);
        }

        private void addLilyPad(List<Float> out, float cx, float y, float cz, float size) {
            float hs = size * 0.5f;
            wQuad(out, cx - hs, y, cz + hs, cx + hs, y, cz + hs,
                    cx + hs, y, cz - hs, cx - hs, y, cz - hs, 0f, 1f, 0f, Atlas.LILY_PAD, 1f, 1f, 1f, 1f);
        }

        private void wQuadUv(List<Float> out,
                             float x0, float y0, float z0, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float nx, float ny, float nz, float u0, float v0, float u1, float v1,
                             float r, float g, float b) {
            wVert(out, x0, y0, z0, nx, ny, nz, u0, v1, r, g, b);
            wVert(out, x1, y1, z1, nx, ny, nz, u1, v1, r, g, b);
            wVert(out, x2, y2, z2, nx, ny, nz, u1, v0, r, g, b);
            wVert(out, x0, y0, z0, nx, ny, nz, u0, v1, r, g, b);
            wVert(out, x2, y2, z2, nx, ny, nz, u1, v0, r, g, b);
            wVert(out, x3, y3, z3, nx, ny, nz, u0, v0, r, g, b);
        }

        private void addHorizontalWater(List<Float> out, float cx, float y, float cz, float w, float d) {
            float hw = w * 0.5f, hd = d * 0.5f;
            wQuadUv(out, cx - hw, y, cz + hd, cx + hw, y, cz + hd,
                    cx + hw, y, cz - hd, cx - hw, y, cz - hd, 0f, 1f, 0f,
                    0f, 0f, 2.2f, 1.6f, 0.85f, 0.96f, 1.0f);
        }

        private void addVerticalWater(List<Float> out, float cx, float cy, float cz, float w, float h) {
            float hw = w * 0.5f, hh = h * 0.5f;
            wQuadUv(out, cx - hw, cy - hh, cz, cx + hw, cy - hh, cz,
                    cx + hw, cy + hh, cz, cx - hw, cy + hh, cz, 0f, 0f, 1f,
                    0f, 0f, 0.85f, 2.4f, 0.88f, 0.98f, 1.0f);
        }

        private void addPortalQuad(List<Float> out, float cx, float cy, float cz, float w, float h) {
            float hw = w * 0.5f, hh = h * 0.5f;
            wQuadUv(out, cx - hw, cy - hh, cz, cx + hw, cy - hh, cz,
                    cx + hw, cy + hh, cz, cx - hw, cy + hh, cz, 0f, 0f, 1f,
                    0f, 0f, 1.0f, 1.8f, 1f, 0.88f, 1.0f);
        }

        private void charBox(List<Float> out, float cx, float cy, float cz, float w, float h, float d,
                             UvRect front, UvRect back, UvRect left, UvRect right, UvRect top, UvRect bottom,
                             int tw, int th) {
            float x0 = cx - w * 0.5f, x1 = cx + w * 0.5f;
            float y0 = cy - h * 0.5f, y1 = cy + h * 0.5f;
            float z0 = cz - d * 0.5f, z1 = cz + d * 0.5f;
            cQuad(out, x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1, 0f,0f,1f, front, tw, th);
            cQuad(out, x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0, 0f,0f,-1f, back, tw, th);
            cQuad(out, x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0, -1f,0f,0f, left, tw, th);
            cQuad(out, x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1, 1f,0f,0f, right, tw, th);
            cQuad(out, x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0, 0f,1f,0f, top, tw, th);
            cQuad(out, x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1, 0f,-1f,0f, bottom, tw, th);
        }

        private void cQuad(List<Float> out,
                           float x0, float y0, float z0, float x1, float y1, float z1,
                           float x2, float y2, float z2, float x3, float y3, float z3,
                           float nx, float ny, float nz, UvRect f, int tw, int th) {
            float u0 = f.x / tw, u1 = (f.x + f.w) / tw;
            float v0 = f.y / th, v1 = (f.y + f.h) / th;
            cVert(out, x0, y0, z0, nx, ny, nz, u0, v1);
            cVert(out, x1, y1, z1, nx, ny, nz, u1, v1);
            cVert(out, x2, y2, z2, nx, ny, nz, u1, v0);
            cVert(out, x0, y0, z0, nx, ny, nz, u0, v1);
            cVert(out, x2, y2, z2, nx, ny, nz, u1, v0);
            cVert(out, x3, y3, z3, nx, ny, nz, u0, v0);
        }

        private void cVert(List<Float> out, float x, float y, float z,
                           float nx, float ny, float nz, float u, float v) {
            out.add(x); out.add(y); out.add(z);
            out.add(nx); out.add(ny); out.add(nz);
            out.add(u); out.add(v);
        }

        private Mesh toWorldMesh(List<Float> data) {
            return new Mesh(toFloatBuffer(data), data.size() / WORLD_STRIDE_FLOATS);
        }

        private Mesh toCharMesh(List<Float> data) {
            return new Mesh(toFloatBuffer(data), data.size() / CHAR_STRIDE_FLOATS);
        }

        private FloatBuffer toFloatBuffer(List<Float> data) {
            float[] arr = new float[data.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = data.get(i);
            return toFloatBuffer(arr);
        }

        private FloatBuffer toFloatBuffer(float[] arr) {
            ByteBuffer bb = ByteBuffer.allocateDirect(arr.length * 4).order(ByteOrder.nativeOrder());
            FloatBuffer fb = bb.asFloatBuffer();
            fb.put(arr).position(0);
            return fb;
        }

        private int compileShader(int type, String source) {
            int id = GLES20.glCreateShader(type);
            GLES20.glShaderSource(id, source);
            GLES20.glCompileShader(id);
            int[] status = new int[1];
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0);
            if (status[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(id);
                GLES20.glDeleteShader(id);
                throw new IllegalStateException("Shader compile error: " + log);
            }
            return id;
        }

        private int createProgram(String vsSrc, String fsSrc) {
            int vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc);
            int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
            int id = GLES20.glCreateProgram();
            GLES20.glAttachShader(id, vs);
            GLES20.glAttachShader(id, fs);
            GLES20.glLinkProgram(id);
            int[] status = new int[1];
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0);
            if (status[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(id);
                GLES20.glDeleteProgram(id);
                throw new IllegalStateException("Program link error: " + log);
            }
            GLES20.glDeleteShader(vs);
            GLES20.glDeleteShader(fs);
            return id;
        }
    }
}
