package com.paxsenix.lyrically.lyrics.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.*;
import android.util.AttributeSet;
import android.util.Pair;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import java.util.HashMap;
import java.util.Map;

/**
 * A highly optimized, beautiful, and fluid animated background view for lyrics.
 * It renders the artwork bitmap with animated rotations, color boosts, and a soft blur wash,
 * creating a gorgeous, slowly-moving background effect in the spirit of Apple Music.
 */
public class LyricsBackgroundLayerView extends View {

    // Static fields
    public static final float V;  // blur radius (24f or 16f based on DPI)
    public static final float W;  // reduced effects scale (72f or 48f based on DPI)
    public static final Bitmap a0; // 1x1 black bitmap sentinel

    // Apple draws two scrim passes over the moving artwork before the final blur (onDraw lines
    // 367-372 fill the canvas with lyrics_bg_layer_black_scrim then lyrics_bg_layer_white_scrim via
    // b$d.a(context, ...), which resolves per-theme). The lyrics player is a DARK/night UI, so Apple
    // uses the night variants there:
    //   black scrim = black_alpha_50 = #80000000  (light theme would be black_alpha_30 = #4d000000)
    //   white scrim = white_alpha_5  = #0dffffff  (light theme would be white_alpha_10 = #1affffff)
    // The port previously hardcoded the lighter light-theme values, which is why the background read
    // brighter than Apple Music. These night values darken it to match.
    private static final int COLOR_GRADIENT_1 = 0x80000000;
    private static final int COLOR_GRADIENT_2 = 0x0DFFFFFF;

    // Instance fields
    public Bitmap A;  // current artwork bitmap
    public Bitmap B;  // pending next artwork bitmap
    public final Map<Pair<Integer, Integer>, Pair<Bitmap, Bitmap>> C; // bitmap cache by size
    public Bitmap D;  // current render target bitmap
    public BitmapShader E;  // current shader
    public Paint F;   // main paint (with shader, alpha-animated)
    public BitmapShader G;  // previous shader (for crossfade)
    public Paint H;   // secondary paint (for old shader)
    public Matrix I;  // scale matrix
    public Path J;    // rounded rect clip path
    public float[] K; // mesh warp points
    public ValueAnimator L; // fade-in animator (1.0 -> 0.0, 1000ms)
    public ValueAnimator M; // rotation animator 1 (-360 deg, 120000ms, infinite)
    public ValueAnimator N; // rotation animator 2 (+360 deg, 90000ms, infinite)
    public ValueAnimator O; // rotation animator 3 (+360 deg, 70000ms, infinite)
    public boolean P;  // isWarpEnabled / mesh distortion active
    public int Q;      // consecutive fast-frame counter
    public boolean R;  // paused state: true after c(true), false after c(false)
    public boolean S;  // skipInvalidate flag
    public float T;    // current blur/scale radius
    public float U;    // current saturation
    public final float z; // corner radius

    // Reusable per-frame drawing objects to avoid allocations inside onDraw()
    private final Canvas reusableCanvas = new Canvas();
    private final ColorMatrix reusableColorMatrix = new ColorMatrix();
    private final Paint reusableColorPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint reusableScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Matrix reusableMat1 = new Matrix();
    private final Matrix reusableMat2 = new Matrix();
    private final Matrix reusableMat3 = new Matrix();
    private final Matrix reusableShaderMat = new Matrix();
    private final float[] reusableWarpVerts = new float[72];
    private float lastColorFilterSaturation = Float.NaN;

    // Reusable StackBlur scratch buffers (eliminates ~700KB per-frame allocations)
    private static int cachedDivRadius = -1;
    private static int[] cachedDivTable;
    private int[] blurPixBuf;
    private int[] blurRBuf;
    private int[] blurGBuf;
    private int[] blurBBuf;
    private int[] blurVminBuf;
    private int[][] blurStackBuf;

    static {
        int densityDpi = Resources.getSystem().getConfiguration().densityDpi;
        V = densityDpi >= 420 ? 24.0f : 16.0f;
        W = densityDpi >= 420 ? 72.0f : 48.0f;

        int[] pixels = new int[]{0xFF000000};
        a0 = Bitmap.createBitmap(pixels, 1, 1, Bitmap.Config.ARGB_8888);
    }

    public LyricsBackgroundLayerView(Context context) {
        this(context, null);
    }

    public LyricsBackgroundLayerView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LyricsBackgroundLayerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr, 0);

        // Default corner radius to 0 for full-screen background
        z = 0f;

        C = new HashMap<>();
        P = false;
        Q = 0;
        T = V;
        U = 2.5f;

        I = new Matrix();
        I.setScale(V, V);

        F = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        H = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

        F.setAlpha(0);
        H.setAlpha(0xFF);

        // Fade-in animator: 1.0 -> 0.0, 1000ms, custom easing
        L = ValueAnimator.ofFloat(1.0f, 0.0f);
        L.setDuration(1000);
        L.setInterpolator(new PathInterpolator(0f, 0f, 0.3f, 1.0f));
        L.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (detached) return;
                F.setAlpha(0xFF);
                if (B != null) {
                    Bitmap pending = B;
                    B = null;
                    post(() -> {
                        if (!detached) setArtwork(pending);
                    });
                }
                invalidate();
            }
        });

        // Rotation animator M: 0 -> -360, 120000ms, linear, infinite
        M = ValueAnimator.ofFloat(0f, -360.0f);
        M.setDuration(120000);
        M.setInterpolator(new LinearInterpolator());
        M.setRepeatCount(ValueAnimator.INFINITE);

        // Rotation animator N: 0 -> +360, 90000ms, linear, infinite
        N = ValueAnimator.ofFloat(0f, 360.0f);
        N.setDuration(90000);
        N.setInterpolator(new LinearInterpolator());
        N.setRepeatCount(ValueAnimator.INFINITE);

        // Rotation animator O: 0 -> +360, 70000ms, linear, infinite
        O = ValueAnimator.ofFloat(0f, 360.0f);
        O.setDuration(70000);
        O.setInterpolator(new LinearInterpolator());
        O.setRepeatCount(ValueAnimator.INFINITE);
    }

    /**
     * Fills a canvas with given colors sequentially, returns Pair(bitmap, canvas).
     */
    public static Pair<Bitmap, Canvas> a(Bitmap bitmap, Canvas canvas, int... colors) {
        for (int color : colors) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawPaint(paint);
        }
        return new Pair<>(bitmap, canvas);
    }

    /**
     * Renders the artwork bitmap with animated rotations + color boost into a new bitmap.
     * Used for off-thread / static-time rendering given a playback position (timeMs).
     */
    public static Bitmap b(Bitmap srcBitmap, int width, int height, long timeMs, Context context) {
        float blurRadius = V;
        float scaledW = Math.round(width  * 1.3f / blurRadius);
        float scaledH = Math.round(height * 1.3f / blurRadius);

        Bitmap workBitmap = Bitmap.createBitmap(
                (int) scaledW, (int) scaledH, Bitmap.Config.ARGB_8888);
        Canvas workCanvas = new Canvas(workBitmap);

        float maxDim = Math.round(Math.max(scaledW, scaledH) * 1.3f);
        float scale = maxDim / srcBitmap.getHeight();
        float offsetX = -(maxDim - scaledW) / 2f;
        float offsetY = -(maxDim - scaledH) / 2f;
        float pivot = maxDim / 2f;

        // Animator M: -360 deg rotation, 120000ms
        ValueAnimator animM = ValueAnimator.ofFloat(0f, -360.0f);
        animM.setDuration(120000);
        animM.setInterpolator(new LinearInterpolator());
        animM.setRepeatCount(ValueAnimator.INFINITE);

        // Animator N: +360 deg rotation, 90000ms
        ValueAnimator animN = ValueAnimator.ofFloat(0f, 360.0f);
        animN.setDuration(90000);
        animN.setInterpolator(new LinearInterpolator());
        animN.setRepeatCount(ValueAnimator.INFINITE);

        // Animator O: +360 deg rotation, 70000ms
        ValueAnimator animO = ValueAnimator.ofFloat(0f, 360.0f);
        animO.setDuration(70000);
        animO.setInterpolator(new LinearInterpolator());
        animO.setRepeatCount(ValueAnimator.INFINITE);

        animM.setCurrentPlayTime(timeMs);
        float rotM = (Float) animM.getAnimatedValue();

        // Color boost paint (saturation 2.5)
        ColorMatrix colorMatrix = new ColorMatrix();
        colorMatrix.setSaturation(2.5f);
        ColorMatrixColorFilter colorFilter = new ColorMatrixColorFilter(colorMatrix);
        Paint colorPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        colorPaint.setColorFilter(colorFilter);

        // Draw layer 1: scale + rotate by M, centered
        Matrix mat1 = new Matrix();
        mat1.setScale(scale, scale);
        mat1.postRotate(rotM, pivot, pivot);
        mat1.postTranslate(offsetX, offsetY);
        workCanvas.drawBitmap(srcBitmap, mat1, colorPaint);

        // Draw layer 2: scale + rotate by N, offset by (-0.95*W, -0.7*H)
        animN.setCurrentPlayTime(timeMs);
        float rotN = (Float) animN.getAnimatedValue();
        Matrix mat2 = new Matrix();
        mat2.setScale(scale, scale);
        mat2.postRotate(rotN, pivot, pivot);
        mat2.postTranslate(offsetX, offsetY);
        mat2.postTranslate(-0.95f * scaledW, -0.7f * scaledH);
        workCanvas.drawBitmap(srcBitmap, mat2, colorPaint);

        // Draw layer 3: scale + rotate by O, offset by (-0.5*W, +0.7*H), then secondary rotate
        animO.setCurrentPlayTime(timeMs);
        float rotO = (Float) animO.getAnimatedValue();
        Matrix mat3 = new Matrix();
        mat3.setScale(scale, scale);
        mat3.postRotate(rotO, pivot, pivot);
        mat3.postTranslate(offsetX, offsetY);
        mat3.postTranslate(-0.5f * scaledW, 0.7f * scaledH);
        mat3.postRotate(rotO, scaledW / 2f, scaledH / 2f);
        workCanvas.drawBitmap(srcBitmap, mat3, colorPaint);

        // Apply background gradient colors
        int[] gradientColors = new int[]{COLOR_GRADIENT_1, COLOR_GRADIENT_2};
        Pair<Bitmap, Canvas> colored = a(workBitmap, workCanvas, gradientColors);
        Bitmap coloredBitmap = colored.first;

        // Blur with the native RenderScript Toolkit when available, else fast Java StackBlur (radius 25)
        Bitmap blurred = blurBitmap(coloredBitmap, 25);

        // Scale back to original size with centering offset
        float bw = blurred.getWidth();
        float bh = blurred.getHeight();
        float tx = -(bw - bw / 1.3f) / 2f;
        float ty = -(bh - bh / 1.3f) / 2f;

        Matrix scaleBack = new Matrix();
        scaleBack.setScale(blurRadius, blurRadius);
        Matrix finalMat = new Matrix(scaleBack);
        finalMat.preTranslate(tx, ty);

        Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas outCanvas = new Canvas(output);
        outCanvas.drawBitmap(blurred, finalMat, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));

        return output;
    }

    /**
     * Matches Apple: c(true) pauses, c(false) resumes.
     */
    public void c(boolean paused) {
        R = paused;
        if (paused) {
            d();
        } else {
            if (A != null && A != a0 && !M.isStarted()) {
                M.start();
                N.start();
                O.start();
            }
            e();
            invalidate();
        }
    }

    /** Pause all rotation animators. */
    public final void d() {
        if (M.isStarted()) {
            M.pause();
            N.pause();
            O.pause();
        }
    }

    /** Resume all rotation animators if paused. */
    public final void e() {
        if (M.isStarted() && M.isPaused()) {
            M.resume();
            N.resume();
            O.resume();
        }
    }

    @Override
    public void invalidate() {
        if (S && !L.isStarted()) {
            return;
        }
        super.invalidate();
    }

    private boolean detached = false;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        detached = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        detached = true;
        super.onDetachedFromWindow();
        B = null;
        L.cancel();
        M.cancel();
        N.cancel();
        O.cancel();
        E = null;
        G = null;
        D = null;
        F.setShader(null);
        H.setShader(null);
        for (Pair<Bitmap, Bitmap> pair : C.values()) {
            if (pair.first != null && !pair.first.isRecycled()) pair.first.recycle();
            if (pair.second != null && !pair.second.isRecycled()) pair.second.recycle();
        }
        C.clear();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (A == null || A.isRecycled() || getWidth() == 0 || getHeight() == 0) {
            L.cancel();
            M.cancel();
            N.cancel();
            O.cancel();
            return;
        }

        // If shader is ready and animations are running/unpaused, skip re-render
        if (E != null && (!M.isStarted() || M.isPaused())) {
            drawPaths(canvas);
            scheduleNextFrame();
            return;
        }

        long startTime = System.currentTimeMillis();

        float saturation = U;
        float blurRadius  = T;

        int scaledW = Math.max(1, Math.round(getWidth() * 1.3f / blurRadius));
        int scaledH = Math.max(1, Math.round(getHeight() * 1.3f / blurRadius));

        Pair<Integer, Integer> sizeKey = new Pair<>(scaledW, scaledH);

        Bitmap bitmapA, bitmapB;
        if (C.containsKey(sizeKey)) {
            Pair<Bitmap, Bitmap> cached = C.get(sizeKey);
            bitmapA = cached.first;
            bitmapB = cached.second;
        } else {
            // Evict previous dimensions to keep bitmap cache bounded
            for (Pair<Bitmap, Bitmap> oldPair : C.values()) {
                if (oldPair.first != null && !oldPair.first.isRecycled()) oldPair.first.recycle();
                if (oldPair.second != null && !oldPair.second.isRecycled()) oldPair.second.recycle();
            }
            C.clear();
            D = null;
            E = null;
            G = null;
            F.setShader(null);
            H.setShader(null);
            bitmapA = Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888);
            bitmapB = Bitmap.createBitmap(scaledW, scaledH, Bitmap.Config.ARGB_8888);
            C.put(sizeKey, new Pair<>(bitmapA, bitmapB));
        }

        // Alternate between the two cached bitmaps
        D = (D == bitmapA) ? bitmapB : bitmapA;
        D.eraseColor(Color.TRANSPARENT);

        reusableCanvas.setBitmap(D);

        float maxDim = Math.round(Math.max(scaledW, scaledH) * 1.3f);
        float scale = maxDim / Math.max(1, A.getHeight());
        float offsetX = -(maxDim - scaledW) / 2f;
        float offsetY = -(maxDim - scaledH) / 2f;
        float pivot = maxDim / 2f;

        float rotM = M.isStarted() ? (Float) M.getAnimatedValue() : 0f;
        float rotN = N.isStarted() ? (Float) N.getAnimatedValue() : 0f;
        float rotO = O.isStarted() ? (Float) O.getAnimatedValue() : 0f;

        if (lastColorFilterSaturation != saturation) {
            reusableColorMatrix.setSaturation(saturation);
            reusableColorPaint.setColorFilter(new ColorMatrixColorFilter(reusableColorMatrix));
            lastColorFilterSaturation = saturation;
        }

        // Layer 1
        reusableMat1.setScale(scale, scale);
        reusableMat1.postRotate(rotM, pivot, pivot);
        reusableMat1.postTranslate(offsetX, offsetY);
        reusableCanvas.drawBitmap(A, reusableMat1, reusableColorPaint);

        // Layer 2
        reusableMat2.setScale(scale, scale);
        reusableMat2.postRotate(rotN, pivot, pivot);
        reusableMat2.postTranslate(offsetX, offsetY);
        reusableMat2.postTranslate(-0.95f * scaledW, -0.7f * scaledH);
        reusableCanvas.drawBitmap(A, reusableMat2, reusableColorPaint);

        // Layer 3
        reusableMat3.setScale(scale, scale);
        reusableMat3.postRotate(rotO, pivot, pivot);
        reusableMat3.postTranslate(offsetX, offsetY);
        reusableMat3.postTranslate(-0.5f * scaledW, 0.7f * scaledH);
        reusableMat3.postRotate(rotO, scaledW / 2f, scaledH / 2f);
        reusableCanvas.drawBitmap(A, reusableMat3, reusableColorPaint);

        // Apply mesh warp if enabled
        if (P && K != null) {
            int bwInt = D.getWidth();
            int bhInt = D.getHeight();
            for (int row = 0; row <= 5; row++) {
                for (int col = 0; col <= 5; col++) {
                    int vi = row * 12 + col * 2;
                    reusableWarpVerts[vi] = K[vi] * bwInt;
                    reusableWarpVerts[vi + 1] = K[vi + 1] * bhInt;
                }
            }
            reusableCanvas.drawBitmapMesh(D, 5, 5, reusableWarpVerts, 0, null, 0, null);
        }

        // Apply scrims & in-place zero-allocation StackBlur (unless sentinel bitmap)
        if (A != a0) {
            reusableScrimPaint.setStyle(Paint.Style.FILL);
            reusableScrimPaint.setColor(COLOR_GRADIENT_1);
            reusableCanvas.drawPaint(reusableScrimPaint);
            reusableScrimPaint.setColor(COLOR_GRADIENT_2);
            reusableCanvas.drawPaint(reusableScrimPaint);
            blurInPlace(D, 25);
        }

        Bitmap finalBitmap = D;
        float bw = finalBitmap.getWidth();
        float bh = finalBitmap.getHeight();
        float tx = -(bw - bw / 1.3f) / 2f;
        float ty = -(bh - bh / 1.3f) / 2f;

        reusableShaderMat.set(I);
        reusableShaderMat.preTranslate(tx, ty);

        BitmapShader shader = new BitmapShader(
                finalBitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR);
        shader.setLocalMatrix(reusableShaderMat);
        E = shader;

        if (!P && A != a0 && M.isStarted() && !M.isPaused()) {
            long elapsed = System.currentTimeMillis() - startTime;
            if (elapsed > 15L) {
                Q++;
            } else {
                Q = 0;
            }
            if (Q > 3) {
                Q = 0;
                // Apple guard: one-shot switch into mesh mode. It posts h0, whose run()
                // does setArtwork(A) then P=true. It does NOT call setReducedEffects(true)
                // here; changing T/U mid-frame caused visible shader/animator resets in
                // the port. P prevents this guard from firing again.
                post(() -> {
                    if (detached) return;
                    setArtwork(A);
                    P = true;
                });
            }
        }

        F.setShader(E);

        drawPaths(canvas);
        scheduleNextFrame();
    }

    private void drawPaths(Canvas canvas) {
        if (G != null) {
            canvas.drawPath(J, H);
        }
        canvas.drawPath(J, F);
    }

    private void scheduleNextFrame() {
        if (L.isStarted()) {
            // Fade-in in progress: update alpha and schedule next frame
            float animVal = (Float) L.getAnimatedValue();
            int alpha = (int) ((1.0f - animVal) * 255.0f);
            F.setAlpha(alpha);
            postInvalidateDelayed(42);
        } else if (M.isStarted() && !M.isPaused()) {
            postInvalidateDelayed(42);
        } else {
            // Animations ended: finalize state
            H.setAlpha(0xFF);
            F.setAlpha(0xFF);

            if (B != null) {
                Bitmap pending = B;
                B = null;
                setArtwork(pending);
            } else if (!P && !R && A != a0) {
                // Restart rotation loop
                M.end(); N.end(); O.end();
                M.start(); N.start(); O.start();
                invalidate();
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);

        // Build rounded-rect clip path
        J = new Path();
        float[] radii = new float[]{z, z, z, z, 0f, 0f, 0f, 0f};
        RectF rect = new RectF(0f, 0f, w, h);
        J.addRoundRect(rect, radii, Path.Direction.CW);

        // Re-render if we have a pending or current bitmap
        if (B != null) {
            Bitmap pending = B;
            B = null;
            setArtwork(pending);
        } else if (A != null) {
            setArtwork(A);
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE) {
            if (!R) e();
            invalidate();
        } else {
            d();
        }
    }

    public void setArtwork(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) bitmap = a0;

        // If fade-in is active, queue the new bitmap as pending
        if (L.isStarted()) {
            if (bitmap == B) {
                B = bitmap;
                return;
            }
            if (B != null && !B.isRecycled() && bitmap.sameAs(B)) return;
            B = bitmap;
            return;
        }

        // If artwork content is the same but the object is different, no-op like Apple.
        // If bitmap == A, DO NOT early-return: Apple's slow-frame guard calls setArtwork(A)
        // specifically to reset the shader/cache state before setting P=true.
        if (A != null && !A.isRecycled() && bitmap != A && bitmap.sameAs(A)) {
            if (!M.isStarted() || M.isPaused()) {
                invalidate();
            }
            return;
        }

        // Cancel all animators
        L.cancel();
        M.cancel();
        N.cancel();
        O.cancel();

        A = bitmap;
        B = null;

        // Keep old shader for crossfade
        G = E;
        H.setShader(G);
        E = null;

        // Reset mesh warp to neutral
        K = createNeutralMesh();

        // Start fade-in
        L.start();
        F.setAlpha(0);
        Q = 0;
        P = false;

        // Start the slow rotation drift immediately so the background actually moves, instead of
        // waiting on the FPS heuristic (which often never tripped, leaving it static).
        if (A != a0 && !R && !M.isStarted()) {
            M.start();
            N.start();
            O.start();
        }

        invalidate();
    }

    public void setReducedEffects(boolean reduced) {
        float newT = reduced ? W    : V;
        float newU = reduced ? 3.5f : 2.5f;

        if (newT == T && newU == U) return;

        d(); // pause animations

        T = newT;
        U = newU;

        I.reset();
        I.setScale(T, T);

        if (B != null) {
            Bitmap pending = B;
            B = null;
            setArtwork(pending);
        } else {
            setArtwork(A);
        }
    }

    public void setCustomSaturation(float saturation) {
        float clamped = Math.max(0.5f, Math.min(3.5f, saturation));
        if (Math.abs(U - clamped) < 0.005f) return;
        U = clamped;
        lastColorFilterSaturation = Float.NaN;
        invalidate();
    }

    public void setSkipInvalidate(boolean skip) {
        S = skip;
        if (!skip) {
            invalidate();
        }
    }

    /**
     * Creates a neutral, unwarped 6x6 grid mesh.
     */
    public static float[] createNeutralMesh() {
        float[] mesh = new float[72];
        for (int row = 0; row <= 5; row++) {
            for (int col = 0; col <= 5; col++) {
                int vi = row * 12 + col * 2;
                mesh[vi]     = col / 5.0f;
                mesh[vi + 1] = row / 5.0f;
            }
        }
        return mesh;
    }

    // Native-blur bridge state. Resolved once via reflection so the build does NOT hard-depend on
    // the AAR being present: if com.google.android.renderscript.Toolkit is on the classpath (drop
    // renderscript-intrinsics-replacement-toolkit into app/libs), we use its native NEON blur — the
    // same library Apple Music bundles (librenderscript-toolkit.so). Otherwise we fall back to the
    // pure-Java StackBlur below. Reflection cost is one lookup total, not per pixel.
    private static boolean nativeBlurResolved;
    private static Object toolkitInstance;
    private static java.lang.reflect.Method toolkitBlurMethod;

    private void blurInPlace(Bitmap bitmap, int radius) {
        if (bitmap == null || radius < 1) return;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int wh = w * h;
        if (wh == 0) return;

        if (blurPixBuf == null || blurPixBuf.length < wh) {
            blurPixBuf = new int[wh];
            blurRBuf = new int[wh];
            blurGBuf = new int[wh];
            blurBBuf = new int[wh];
        }
        int maxDim = Math.max(w, h);
        if (blurVminBuf == null || blurVminBuf.length < maxDim) {
            blurVminBuf = new int[maxDim];
        }

        int div = radius + radius + 1;
        if (blurStackBuf == null || blurStackBuf.length != div) {
            blurStackBuf = new int[div][3];
        }
        int[] dv = getOrBuildDivTable(radius);

        int[] pix = blurPixBuf;
        int[] r = blurRBuf;
        int[] g = blurGBuf;
        int[] b = blurBBuf;
        int[] vmin = blurVminBuf;
        int[][] stack = blurStackBuf;

        bitmap.getPixels(pix, 0, w, 0, 0, w, h);

        int wm = w - 1;
        int hm = h - 1;
        int r1 = radius + 1;
        int rinsum, ginsum, binsum, routsum, goutsum, boutsum, rsum, gsum, bsum;
        int x, y, i, p, yp, yi, yw = 0;
        int stackpointer, stackstart, rbs;
        int[] sir;

        yi = 0;
        for (y = 0; y < h; y++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            for (i = -radius; i <= radius; i++) {
                p = pix[yi + Math.min(wm, Math.max(i, 0))];
                sir = stack[i + radius];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);
                rbs = r1 - Math.abs(i);
                rsum += sir[0] * rbs;
                gsum += sir[1] * rbs;
                bsum += sir[2] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
            }
            stackpointer = radius;
            for (x = 0; x < w; x++) {
                r[yi] = dv[rsum];
                g[yi] = dv[gsum];
                b[yi] = dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (y == 0) vmin[x] = Math.min(x + radius + 1, wm);
                p = pix[yw + vmin[x]];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer % div];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi++;
            }
            yw += w;
        }

        for (x = 0; x < w; x++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            yp = -radius * w;
            for (i = -radius; i <= radius; i++) {
                yi = Math.max(0, yp) + x;
                sir = stack[i + radius];
                sir[0] = r[yi];
                sir[1] = g[yi];
                sir[2] = b[yi];
                rbs = r1 - Math.abs(i);
                rsum += r[yi] * rbs;
                gsum += g[yi] * rbs;
                bsum += b[yi] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
                if (i < hm) yp += w;
            }
            yi = x;
            stackpointer = radius;
            for (y = 0; y < h; y++) {
                pix[yi] = (0xff000000 & pix[yi]) | (dv[rsum] << 16) | (dv[gsum] << 8) | dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (x == 0) vmin[y] = Math.min(y + r1, hm) * w;
                p = x + vmin[y];
                sir[0] = r[p];
                sir[1] = g[p];
                sir[2] = b[p];

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi += w;
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static synchronized int[] getOrBuildDivTable(int radius) {
        if (cachedDivRadius == radius && cachedDivTable != null) {
            return cachedDivTable;
        }
        int div = radius + radius + 1;
        int divsum = (div + 1) >> 1;
        divsum *= divsum;
        int[] table = new int[256 * divsum];
        for (int i = 0; i < table.length; i++) {
            table[i] = i / divsum;
        }
        cachedDivRadius = radius;
        cachedDivTable = table;
        return table;
    }

    /**
     * Blurs {@code bitmap} at {@code radius} (1..25). Prefers the native Toolkit; falls back to the
     * Java StackBlur when the library isn't bundled. Never returns null for a valid input so callers
     * always get a usable bitmap.
     */
    public static Bitmap blurBitmap(Bitmap bitmap, int radius) {
        if (bitmap == null) return null;
        if (!nativeBlurResolved) {
            nativeBlurResolved = true;
            try {
                Class<?> toolkit = Class.forName("com.google.android.renderscript.Toolkit");
                toolkitInstance = toolkit.getField("INSTANCE").get(null);
                toolkitBlurMethod = toolkit.getMethod("blur", Bitmap.class, int.class);
            } catch (Throwable ignored) {
                toolkitInstance = null;
                toolkitBlurMethod = null;
            }
        }
        if (toolkitBlurMethod != null && toolkitInstance != null) {
            try {
                // Toolkit only accepts ARGB_8888; our work bitmaps already are, but guard anyway.
                Bitmap src = bitmap.getConfig() == Bitmap.Config.ARGB_8888
                        ? bitmap : bitmap.copy(Bitmap.Config.ARGB_8888, false);
                Object out = toolkitBlurMethod.invoke(toolkitInstance, src,
                        Math.max(1, Math.min(25, radius)));
                if (out instanceof Bitmap) return (Bitmap) out;
            } catch (Throwable ignored) {
                // Fall through to StackBlur on any reflective/native failure.
            }
        }
        Bitmap stack = blur(bitmap, radius);
        return stack != null ? stack : bitmap;
    }

    /**
     * Highly optimized StackBlur algorithm in Java.
     * Blurs the given bitmap with the specified radius.
     */
    public static Bitmap blur(Bitmap sentBitmap, int radius) {
        if (radius < 1) {
            return null;
        }

        Bitmap bitmap = sentBitmap.copy(sentBitmap.getConfig(), true);

        int w = bitmap.getWidth();
        int h = bitmap.getHeight();

        int[] pix = new int[w * h];
        bitmap.getPixels(pix, 0, w, 0, 0, w, h);

        int wm = w - 1;
        int hm = h - 1;
        int wh = w * h;
        int div = radius + radius + 1;

        int[] r = new int[wh];
        int[] g = new int[wh];
        int[] b = new int[wh];
        int rinsum, ginsum, binsum, routsum, goutsum, boutsum, rsum, gsum, bsum, x, y, i, p, yp, yi, yw;
        int[] vmin = new int[Math.max(w, h)];

        int divsum = (div + 1) >> 1;
        divsum *= divsum;
        int[] temp = new int[256 * divsum];
        for (i = 0; i < 256 * divsum; i++) {
            temp[i] = (i / divsum);
        }

        yw = yi = 0;

        int[][] stack = new int[div][3];
        int stackpointer;
        int stackstart;
        int[] sir;
        int rbs;

        for (y = 0; y < h; y++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            for (i = -radius; i <= radius; i++) {
                p = pix[yi + Math.min(wm, Math.max(i, 0))];
                sir = stack[i + radius];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);
                rbs = radius + 1 - Math.abs(i);
                rsum += sir[0] * rbs;
                gsum += sir[1] * rbs;
                bsum += sir[2] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
            }
            stackpointer = radius;

            for (x = 0; x < w; x++) {
                r[yi] = temp[rsum];
                g[yi] = temp[gsum];
                b[yi] = temp[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (y == 0) {
                    vmin[x] = Math.min(x + radius + 1, wm);
                }
                p = pix[yw + vmin[x]];

                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[(stackpointer) % div];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi++;
            }
            yw += w;
        }
        for (x = 0; x < w; x++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            yp = -radius * w;
            for (i = -radius; i <= radius; i++) {
                yi = Math.max(0, yp) + x;

                sir = stack[i + radius];

                sir[0] = r[yi];
                sir[1] = g[yi];
                sir[2] = b[yi];

                rbs = radius + 1 - Math.abs(i);

                rsum += r[yi] * rbs;
                gsum += g[yi] * rbs;
                bsum += b[yi] * rbs;

                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }

                if (i < hm) {
                    yp += w;
                }
            }
            yi = x;
            stackpointer = radius;
            for (y = 0; y < h; y++) {
                pix[yi] = (0xff000000 & pix[yi]) | (temp[rsum] << 16) | (temp[gsum] << 8) | temp[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (x == 0) {
                    vmin[y] = Math.min(y + radius + 1, hm) * w;
                }
                p = x + vmin[y];

                sir[0] = r[p];
                sir[1] = g[p];
                sir[2] = b[p];

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi += w;
            }
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h);

        return bitmap;
    }
}
