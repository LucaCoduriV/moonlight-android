package com.limelight.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;

import com.limelight.R;

import java.io.File;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The room the library sits in, lit by the focused game's box art. The whole picture is made once
 * on a worker thread, so drawing it costs one textured rectangle.
 */
public class BackdropView extends View {
    private static final int WIDTH = 96, HEIGHT = 54;
    private static final int FADE_MS = 420;
    private static final float STRENGTH = 0.78f;
    private static final int OUT_WIDTH = 960, OUT_HEIGHT = 540;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF bounds = new RectF();
    private final Drawable night;

    private Bitmap current, previous;
    private float fade = 1;
    private ValueAnimator animator;
    private File wanted;

    public BackdropView(Context context, AttributeSet attrs) {
        super(context, attrs);
        night = getResources().getDrawable(R.drawable.night);
    }

    /** Light the room with this picture, or with nothing. */
    public void show(final File art) {
        wanted = art;
        handler.removeCallbacksAndMessages(null);
        // Wait for the row to settle, so running through the library doesn't decode every cover
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                load(art, 4);
            }
        }, 140);
    }

    private void load(final File art, final int retries) {
        if (worker.isShutdown()) {
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                final boolean missing = art != null && !art.exists();
                final Bitmap light = art == null || missing ? null : render(art);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (wanted != art) {
                            return;
                        }
                        swap(light);
                        if (missing && retries > 0) {
                            // The art may still be on its way from the PC
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    load(art, retries - 1);
                                }
                            }, 1200);
                        }
                    }
                });
            }
        });
    }

    private void swap(Bitmap light) {
        if (light == null && current == null) {
            return;
        }
        previous = current;
        current = light;
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(0, 1);
        animator.setDuration(FADE_MS);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                fade = (float) animation.getAnimatedValue();
                if (fade == 1) {
                    previous = null;
                }
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        bounds.set(0, 0, w, h);
        night.setBounds(0, 0, w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        night.draw(canvas);
        if (previous != null) {
            paint.setAlpha((int) (255 * (current == null ? 1 - fade : 1)));
            canvas.drawBitmap(previous, null, bounds, paint);
        }
        if (current != null) {
            paint.setAlpha((int) (255 * fade));
            canvas.drawBitmap(current, null, bounds, paint);
        }
    }

    public void release() {
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }

    /** The light of this art, darker behind the text and the row. */
    private static Bitmap render(File art) {
        int[] light = blur(art);
        if (light == null) {
            return null;
        }

        float[][] small = new float[3][WIDTH * HEIGHT];
        int[] ink = {0x05, 0x06, 0x09};
        for (int y = 0; y < HEIGHT; y++) {
            float floor = 0.72f * Math.max(0, (y / (HEIGHT - 1f) - 0.4f) / 0.6f);
            for (int x = 0; x < WIDTH; x++) {
                float across = x / (WIDTH - 1f);
                float side = across < 0.6f ? 0.72f - 0.37f * across / 0.6f : 0.35f + 0.18f * (across - 0.6f) / 0.4f;
                float amount = STRENGTH * (1 - side) * (1 - floor);
                int p = light[y * WIDTH + x];
                for (int c = 0; c < 3; c++) {
                    small[c][y * WIDTH + x] = ink[c] + ((p >> (16 - 8 * c) & 255) - ink[c]) * amount;
                }
            }
        }

        // Dark gradients show as bands on a TV, so a little noise goes in before the colours are rounded
        Random random = new Random(1);
        int[] out = new int[OUT_WIDTH * OUT_HEIGHT];
        for (int y = 0; y < OUT_HEIGHT; y++) {
            float v = y * (HEIGHT - 1f) / (OUT_HEIGHT - 1);
            int row = Math.min((int) v, HEIGHT - 2);
            v -= row;
            for (int x = 0; x < OUT_WIDTH; x++) {
                float u = x * (WIDTH - 1f) / (OUT_WIDTH - 1);
                int i = Math.min((int) u, WIDTH - 2);
                u -= i;
                i += row * WIDTH;
                int color = 0xFF;
                for (int c = 0; c < 3; c++) {
                    float[] s = small[c];
                    float value = (s[i] * (1 - u) + s[i + 1] * u) * (1 - v) +
                            (s[i + WIDTH] * (1 - u) + s[i + WIDTH + 1] * u) * v;
                    color = color << 8 | Math.min(255, (int) (value + random.nextFloat()));
                }
                out[y * OUT_WIDTH + x] = color;
            }
        }
        return Bitmap.createBitmap(out, OUT_WIDTH, OUT_HEIGHT, Bitmap.Config.ARGB_8888);
    }

    private static int[] blur(File art) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(art.getAbsolutePath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            return null;
        }
        options.inSampleSize = Math.max(1, Integer.highestOneBit(options.outWidth / WIDTH));
        options.inJustDecodeBounds = false;
        Bitmap whole = BitmapFactory.decodeFile(art.getAbsolutePath(), options);
        if (whole == null) {
            return null;
        }

        // A wide slice of the upper half, where covers keep their picture rather than their text
        int slice = Math.min(whole.getHeight(), whole.getWidth() * HEIGHT / WIDTH);
        int top = (whole.getHeight() - slice) * 2 / 5;
        Bitmap small = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        new Canvas(small).drawBitmap(whole, new Rect(0, top, whole.getWidth(), top + slice),
                new Rect(0, 0, WIDTH, HEIGHT), new Paint(Paint.FILTER_BITMAP_FLAG));
        whole.recycle();

        int[] pixels = new int[WIDTH * HEIGHT];
        small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
        for (int pass = 0; pass < 3; pass++) {
            pixels = boxBlur(pixels, WIDTH, HEIGHT, 1, WIDTH);
            pixels = boxBlur(pixels, HEIGHT, WIDTH, WIDTH, 1);
        }
        small.recycle();
        return pixels;
    }

    private static int[] boxBlur(int[] in, int length, int lines, int step, int lineStep) {
        int radius = 8;
        int size = radius * 2 + 1;
        int[] out = new int[in.length];
        for (int line = 0; line < lines; line++) {
            int start = line * lineStep;
            int r = 0, g = 0, b = 0;
            for (int i = -radius; i <= radius; i++) {
                int p = in[start + clamp(i, length) * step];
                r += p >> 16 & 255;
                g += p >> 8 & 255;
                b += p & 255;
            }
            for (int i = 0; i < length; i++) {
                out[start + i * step] = 0xFF000000 | r / size << 16 | g / size << 8 | b / size;
                int add = in[start + clamp(i + radius + 1, length) * step];
                int drop = in[start + clamp(i - radius, length) * step];
                r += (add >> 16 & 255) - (drop >> 16 & 255);
                g += (add >> 8 & 255) - (drop >> 8 & 255);
                b += (add & 255) - (drop & 255);
            }
        }
        return out;
    }

    private static int clamp(int i, int length) {
        return i < 0 ? 0 : Math.min(i, length - 1);
    }
}
