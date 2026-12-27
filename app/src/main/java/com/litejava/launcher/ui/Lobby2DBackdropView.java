package com.litejava.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * Lightweight, static Minecraft-inspired lobby illustration.
 *
 * It is rendered with the Android Canvas only when the view is invalidated.
 * There is no GLSurfaceView, EGL context, texture upload, animation loop or timer.
 */
public final class Lobby2DBackdropView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public Lobby2DBackdropView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        setContentDescription("رسم خلفية وادي وجبال بأسلوب Minecraft");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final int width = getWidth();
        final int height = getHeight();
        if (width <= 0 || height <= 0) return;

        int save = canvas.save();
        // Center-crop without distorting the landscape. Bias slightly left so the
        // sunset and open valley remain visible behind the launch card on portrait screens.
        float scale = Math.max(width / 1000f, height / 600f);
        float offsetX = (width - 1000f * scale) * 0.28f;
        float offsetY = height - 600f * scale;
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale, scale);

        // Sunset sky.
        paint.setShader(new LinearGradient(0f, 0f, 0f, 600f,
                new int[]{0xFF101A2B, 0xFF243952, 0xFF8C6170, 0xFFE59A69},
                new float[]{0f, 0.43f, 0.76f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, 1000f, 600f, paint);
        paint.setShader(null);

        // Warm atmospheric glow and the low horizon sun.
        paint.setShader(new RadialGradient(295f, 274f, 280f,
                new int[]{0x66FFD39A, 0x24F5A77B, 0x00F5A77B},
                new float[]{0f, 0.43f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, 700f, 600f, paint);
        paint.setShader(null);
        paint.setColor(0xFFFFD9A2);
        canvas.drawCircle(298f, 282f, 47f, paint);
        paint.setColor(0x44FFF1D9);
        canvas.drawCircle(298f, 282f, 62f, paint);

        drawCloud(canvas, 115f, 155f, 0.9f);
        drawCloud(canvas, 505f, 118f, 0.66f);
        drawCloud(canvas, 750f, 205f, 0.72f);

        // Distant mountain range.
        polygon(canvas, 0xFF5A657B,
                0, 382, 100, 292, 178, 342, 278, 226, 362, 319,
                475, 235, 582, 326, 690, 238, 804, 333, 900, 264, 1000, 351, 1000, 600, 0, 600);
        polygon(canvas, 0xFF9EACB8,
                100, 294, 178, 342, 278, 226, 362, 319, 331, 294, 278, 249, 229, 306, 178, 322, 142, 302);
        polygon(canvas, 0xFFE3E8E8,
                242, 268, 278, 226, 313, 270, 293, 263, 278, 249, 263, 267);
        polygon(canvas, 0xFF7F93A3,
                475, 235, 582, 326, 690, 238, 804, 333, 760, 307, 690, 260, 628, 322, 582, 286, 541, 304);
        polygon(canvas, 0xFFE6ECEB,
                652, 278, 690, 238, 727, 277, 706, 268, 690, 254, 675, 271);
        polygon(canvas, 0xFF64788D,
                804, 333, 900, 264, 1000, 351, 1000, 425, 880, 385);

        // Middle range, with cooler shade planes.
        polygon(canvas, 0xFF354E61,
                0, 416, 118, 344, 214, 390, 354, 301, 472, 380,
                606, 303, 742, 392, 864, 326, 1000, 408, 1000, 600, 0, 600);
        polygon(canvas, 0xFF496577,
                118, 344, 214, 390, 354, 301, 472, 380, 410, 354, 354, 323, 289, 377, 214, 365, 174, 352);
        polygon(canvas, 0xFF2B4357,
                472, 380, 606, 303, 742, 392, 690, 372, 606, 329, 548, 376);
        polygon(canvas, 0xFF3D5B66,
                742, 392, 864, 326, 1000, 408, 1000, 480, 875, 430);

        // Valley floor.
        path.reset();
        path.moveTo(0f, 430f);
        path.cubicTo(155f, 390f, 230f, 462f, 382f, 424f);
        path.cubicTo(550f, 380f, 640f, 456f, 770f, 413f);
        path.cubicTo(865f, 385f, 940f, 424f, 1000f, 410f);
        path.lineTo(1000f, 600f);
        path.lineTo(0f, 600f);
        path.close();
        fillPath(canvas, path, 0xFF24483F);

        path.reset();
        path.moveTo(0f, 482f);
        path.cubicTo(180f, 438f, 282f, 500f, 420f, 468f);
        path.cubicTo(590f, 430f, 704f, 497f, 840f, 455f);
        path.cubicTo(924f, 433f, 966f, 455f, 1000f, 442f);
        path.lineTo(1000f, 600f);
        path.lineTo(0f, 600f);
        path.close();
        fillPath(canvas, path, 0xFF183B35);

        // A quiet river ribbon across the lower valley.
        path.reset();
        path.moveTo(410f, 415f);
        path.cubicTo(454f, 443f, 442f, 463f, 392f, 484f);
        path.cubicTo(326f, 511f, 355f, 548f, 455f, 600f);
        paint.setColor(0xFF3B9EAA);
        paint.setStrokeWidth(19f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(path, paint);
        paint.setColor(0xFF91D7D0);
        paint.setStrokeWidth(3.2f);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);

        // Tree groups frame the open valley but leave the launch card legible.
        drawPine(canvas, 55f, 406f, 1.04f, 0xFF102D2B);
        drawPine(canvas, 108f, 421f, 0.82f, 0xFF143A35);
        drawPine(canvas, 181f, 438f, 0.72f, 0xFF1C4B3C);
        drawPine(canvas, 528f, 405f, 0.75f, 0xFF12342F);
        drawPine(canvas, 584f, 414f, 0.92f, 0xFF153A32);
        drawPine(canvas, 651f, 425f, 0.68f, 0xFF1D4938);
        drawPine(canvas, 865f, 414f, 0.82f, 0xFF12322E);
        drawPine(canvas, 936f, 408f, 0.98f, 0xFF102C29);

        // Foreground silhouette and bottom fade behind the identity chip.
        paint.setShader(new LinearGradient(0f, 405f, 0f, 600f,
                new int[]{0x00101C25, 0xCC08151D, 0xF208121A},
                new float[]{0f, 0.68f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 405f, 1000f, 600f, paint);
        paint.setShader(null);

        // A small blocky adventurer silhouette anchors the scene.
        drawPlayer(canvas, 275f, 423f);

        // Soft vignette at the far edges.
        paint.setShader(new LinearGradient(0f, 0f, 1000f, 0f,
                new int[]{0x55202A3A, 0x00101828, 0x00101828, 0x66202A3A},
                null, Shader.TileMode.CLAMP));
        canvas.drawRect(0f, 0f, 1000f, 600f, paint);
        paint.setShader(null);
        canvas.restoreToCount(save);
    }

    private void polygon(Canvas canvas, int color, float... points) {
        path.reset();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
        path.close();
        fillPath(canvas, path, color);
    }

    private void fillPath(Canvas canvas, Path value, int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(value, paint);
    }

    private void drawCloud(Canvas canvas, float x, float y, float scale) {
        int save = canvas.save();
        canvas.translate(x, y);
        canvas.scale(scale, scale);
        paint.setColor(0x27E6EAF0);
        paint.setStrokeWidth(15f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        path.reset();
        path.moveTo(0f, 0f);
        path.cubicTo(28f, -14f, 52f, -12f, 76f, -1f);
        path.cubicTo(96f, -3f, 110f, 2f, 125f, 0f);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restoreToCount(save);
    }

    private void drawPine(Canvas canvas, float x, float baseY, float scale, int color) {
        int save = canvas.save();
        canvas.translate(x, baseY);
        canvas.scale(scale, scale);
        paint.setColor(0xFF3A3027);
        canvas.drawRect(-4f, -18f, 4f, 3f, paint);
        paint.setColor(color);
        path.reset();
        path.moveTo(0f, -116f);
        path.lineTo(-29f, -69f);
        path.lineTo(-15f, -69f);
        path.lineTo(-39f, -34f);
        path.lineTo(-20f, -34f);
        path.lineTo(-43f, -5f);
        path.lineTo(43f, -5f);
        path.lineTo(20f, -34f);
        path.lineTo(39f, -34f);
        path.lineTo(15f, -69f);
        path.lineTo(29f, -69f);
        path.close();
        canvas.drawPath(path, paint);
        paint.setColor(0x3323A17C);
        canvas.drawRect(-2f, -103f, 3f, -20f, paint);
        canvas.restoreToCount(save);
    }

    private void drawPlayer(Canvas canvas, float x, float y) {
        int save = canvas.save();
        canvas.translate(x, y);
        paint.setColor(0x55030A10);
        canvas.drawOval(-22f, 0f, 22f, 9f, paint);
        // Legs and boots.
        paint.setColor(0xFF273B53);
        canvas.drawRect(-13f, -31f, -2f, 0f, paint);
        canvas.drawRect(3f, -31f, 14f, 0f, paint);
        paint.setColor(0xFF47372C);
        canvas.drawRect(-14f, -5f, -1f, 1f, paint);
        canvas.drawRect(2f, -5f, 15f, 1f, paint);
        // Green jacket and arms.
        paint.setColor(0xFF176B4A);
        canvas.drawRect(-15f, -61f, 16f, -29f, paint);
        paint.setColor(0xFF2A8A61);
        canvas.drawRect(-23f, -58f, -15f, -31f, paint);
        canvas.drawRect(16f, -58f, 24f, -31f, paint);
        paint.setColor(0xFFE8B68C);
        canvas.drawRect(-23f, -35f, -15f, -29f, paint);
        canvas.drawRect(16f, -35f, 24f, -29f, paint);
        // Head and hair.
        paint.setColor(0xFFB77D58);
        canvas.drawRect(-12f, -86f, 13f, -61f, paint);
        paint.setColor(0xFF3B281F);
        canvas.drawRect(-13f, -89f, 14f, -80f, paint);
        paint.setColor(0xFFEEDBC2);
        canvas.drawRect(-8f, -75f, -4f, -72f, paint);
        canvas.drawRect(5f, -75f, 9f, -72f, paint);
        paint.setColor(0xFF17312C);
        canvas.drawRect(-6f, -75f, -4f, -72f, paint);
        canvas.drawRect(6f, -75f, 8f, -72f, paint);
        canvas.restoreToCount(save);
    }
}
