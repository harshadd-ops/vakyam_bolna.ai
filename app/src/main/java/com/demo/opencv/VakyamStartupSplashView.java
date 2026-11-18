package com.demo.opencv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/**
 * High-craft 4-Act procedural startup animation for the Vakyam x Bolna AI logo
 * ("The Speaking Eye / Gaze-to-Voice"):
 * <ul>
 *   <li><b>Act I (0.00s - 0.65s)</b>: Deep midnight-sapphire cosmos, rotating CAD optical
 *       rangefinder rings, 28 converging gaze photon motes, 5-layer optical iris Bindu ignition
 *       with spring overshoot, star-flare catchlight glint, and dual sonic shockwave rings.</li>
 *   <li><b>Act II (0.18s - 1.25s)</b>: 3 concentric Eye-to-Soundwave arcs drawing outward with
 *       4-pass 3D glass-tube shaders, volumetric neon glows, blazing comet-head photon sparks at
 *       every growing wave tip, and the 59-bar spoken "VAK-YAM" acoustic waveform erupting with
 *       live harmonic oscillation.</li>
 *   <li><b>Act III (0.48s - 1.60s)</b>: Sculpted hybrid Devanagari-Latin {@code वाक्‍yam} wordmark
 *       revealed left-to-right by a vertical laser scanner beam, 3D bevel rim, diagonal metallic
 *       specular sheen sweep, and {@code GAZE TO VOICE · VAKYAM × BOLNA AI} subtitle.</li>
 *   <li><b>Act IV (1.58s - 2.55s)</b>: Precision spatial morph from the centered Hero lockup
 *       directly into {@code @id/homeWordmark}'s exact on-screen coordinates, accompanied by a
 *       Warm Ivory radial light bloom from the Bindu and zero-seam handoff to the Home Screen.</li>
 * </ul>
 */
public final class VakyamStartupSplashView extends View {

    private static final long TOTAL_DURATION_MS = 2580L;
    private static final float WORDMARK_RAW_WIDTH = 3680f;
    private static final int MOTE_COUNT = 28;

    private static boolean shownInProcess = false;
    private static boolean running = false;
    @Nullable
    private static Runnable endListener;

    private final VakyamLogoLockupDrawable logoRenderer = new VakyamLogoLockupDrawable();

    private final Path rawArcInner;
    private final Path rawArcMid;
    private final Path rawArcOuter;
    private final Path rawHindiVak;
    private final Path rawContinuousYam;

    private final Path scaledArcInner = new Path();
    private final Path scaledArcMid = new Path();
    private final Path scaledArcOuter = new Path();
    private final Path trimArcInner = new Path();
    private final Path trimArcMid = new Path();
    private final Path trimArcOuter = new Path();
    private final Path scaledHindiVak = new Path();
    private final Path scaledContinuousYam = new Path();

    private final PathMeasure pmInner = new PathMeasure();
    private final PathMeasure pmMid = new PathMeasure();
    private final PathMeasure pmOuter = new PathMeasure();
    private final float[] tipPos = new float[2];
    private final float[] tipTan = new float[2];

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint auroraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bloomPortalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cadCirclePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cadCrosshairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cadTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moteGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moteCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moteTrailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockwavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockwaveSecondaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flarePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cometGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cometCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserBeamGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserBeamCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subtitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subtitleLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Matrix tempMatrix = new Matrix();
    private final Matrix bgMatrix = new Matrix();
    private final Matrix auroraMatrix = new Matrix();
    private final Matrix portalMatrix = new Matrix();
    private final Matrix laserMatrix = new Matrix();

    private RadialGradient darkCosmosShader;
    private RadialGradient auroraShader;
    private RadialGradient ivoryPortalShader;
    private LinearGradient laserGlowShader;

    // Pre-computed deterministic gaze mote trajectories
    private final float[] moteAngles = new float[MOTE_COUNT];
    private final float[] moteRadii = new float[MOTE_COUNT];
    private final float[] moteSizes = new float[MOTE_COUNT];
    private final float[] motePhaseOffsets = new float[MOTE_COUNT];
    private final boolean[] moteIsWarm = new boolean[MOTE_COUNT];

    private final int[] tmpSelfLoc = new int[2];
    private final int[] tmpTargetLoc = new int[2];
    private final RectF wordClipRect = new RectF();

    private float progress = 0f;
    @Nullable
    private ValueAnimator masterAnimator;
    private boolean dismissed = false;
    private boolean actionsRevealedEarly = false;

    public VakyamStartupSplashView(@NonNull Context context) {
        this(context, null);
    }

    public VakyamStartupSplashView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public VakyamStartupSplashView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        rawArcInner = VakyamLogoLockupDrawable.safeCreatePath(VakyamLogoLockupDrawable.PATH_ARC_INNER);
        rawArcMid = VakyamLogoLockupDrawable.safeCreatePath(VakyamLogoLockupDrawable.PATH_ARC_MID);
        rawArcOuter = VakyamLogoLockupDrawable.safeCreatePath(VakyamLogoLockupDrawable.PATH_ARC_OUTER);
        rawHindiVak = VakyamLogoLockupDrawable.safeCreatePath(VakyamLogoLockupDrawable.PATH_HINDI_VAK);
        rawContinuousYam = VakyamLogoLockupDrawable.safeCreatePath(VakyamLogoLockupDrawable.PATH_CONTINUOUS_YAM);
        init();
    }

    /**
     * Attaches and plays the startup animation once per process cold start.
     */
    public static void attachIfFirstLaunch(@NonNull Activity activity) {
        if (shownInProcess || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) {
            return;
        }
        shownInProcess = true;
        running = true;
        VakyamStartupSplashView splash = new VakyamStartupSplashView(activity);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        splash.setElevation(100f);
        root.addView(splash, lp);
        splash.startStartupChoreography();
    }

    public static boolean isRunning() {
        return running;
    }

    /** Runs at once if the splash is already gone. */
    public static void runWhenEnded(@NonNull Runnable r) {
        if (!running) {
            r.run();
            return;
        }
        endListener = r;
    }

    public static void clearEndListener(Runnable r) {
        if (endListener == r) {
            endListener = null;
        }
    }

    private void init() {
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setLayerType(LAYER_TYPE_HARDWARE, null);
        } else {
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        // Unit-space shaders transformed via Matrix in onDraw
        darkCosmosShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0xFF10234E, 0xFF081229, 0xFF040812},
                new float[]{0f, 0.56f, 1f},
                Shader.TileMode.CLAMP);
        bgPaint.setShader(darkCosmosShader);

        auroraShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0x4438BDF8, 0x281D7AFC, 0x00040812},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP);
        auroraPaint.setShader(auroraShader);

        ivoryPortalShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0xFFFBF4E6, 0xFFF3E5CE, 0xFFEAD9BC, 0x00EAD9BC},
                new float[]{0f, 0.45f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
        bloomPortalPaint.setShader(ivoryPortalShader);

        laserGlowShader = new LinearGradient(
                0f, -150f, 0f, 60f,
                new int[]{0x0038BDF8, 0xFF38BDF8, 0xFFFFFFFF, 0xFF1D7AFC, 0x001D7AFC},
                new float[]{0f, 0.25f, 0.50f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
        laserBeamGlowPaint.setShader(laserGlowShader);
        laserBeamGlowPaint.setStyle(Paint.Style.STROKE);
        laserBeamGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        laserBeamGlowPaint.setStrokeWidth(16f);
        laserBeamGlowPaint.setMaskFilter(new BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL));

        laserBeamCorePaint.setStyle(Paint.Style.STROKE);
        laserBeamCorePaint.setStrokeCap(Paint.Cap.ROUND);
        laserBeamCorePaint.setStrokeWidth(3.5f);
        laserBeamCorePaint.setColor(0xFFFFFFFF);

        // CAD blueprint rangefinder paints
        cadCirclePaint.setStyle(Paint.Style.STROKE);
        cadCirclePaint.setStrokeWidth(1.5f);
        cadCirclePaint.setPathEffect(new DashPathEffect(new float[]{6f, 6f}, 0f));

        cadCrosshairPaint.setStyle(Paint.Style.STROKE);
        cadCrosshairPaint.setStrokeWidth(1.1f);
        cadCrosshairPaint.setPathEffect(new DashPathEffect(new float[]{4f, 6f}, 0f));

        cadTickPaint.setStyle(Paint.Style.STROKE);
        cadTickPaint.setStrokeWidth(1.6f);
        cadTickPaint.setStrokeCap(Paint.Cap.ROUND);

        // Gaze mote & comet spark paints
        moteGlowPaint.setStyle(Paint.Style.FILL);
        moteGlowPaint.setMaskFilter(new BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL));

        moteCorePaint.setStyle(Paint.Style.FILL);

        moteTrailPaint.setStyle(Paint.Style.STROKE);
        moteTrailPaint.setStrokeCap(Paint.Cap.ROUND);

        cometGlowPaint.setStyle(Paint.Style.FILL);
        cometGlowPaint.setMaskFilter(new BlurMaskFilter(11f, BlurMaskFilter.Blur.NORMAL));

        cometCorePaint.setStyle(Paint.Style.FILL);
        cometCorePaint.setColor(0xFFFFFFFF);

        // Dual sonic shockwave paints
        shockwavePaint.setStyle(Paint.Style.STROKE);
        shockwavePaint.setMaskFilter(new BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL));

        shockwaveSecondaryPaint.setStyle(Paint.Style.STROKE);

        // Bindu ignition star-flare paint
        flarePaint.setStyle(Paint.Style.STROKE);
        flarePaint.setStrokeCap(Paint.Cap.ROUND);

        // Subtitle paints
        subtitlePaint.setStyle(Paint.Style.FILL);
        subtitlePaint.setTextAlign(Paint.Align.CENTER);
        subtitlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            subtitlePaint.setLetterSpacing(0.30f);
        }

        subtitleLinePaint.setStyle(Paint.Style.STROKE);
        subtitleLinePaint.setStrokeWidth(2f);
        subtitleLinePaint.setStrokeCap(Paint.Cap.ROUND);

        // Golden-angle spiral distribution for converging gaze motes
        for (int i = 0; i < MOTE_COUNT; i++) {
            moteAngles[i] = (float) (i * 2.39996322972865332);
            moteRadii[i] = 115f + (i % 7) * 44f + (i * 7.5f);
            moteSizes[i] = 2.4f + (i % 4) * 1.15f;
            motePhaseOffsets[i] = (i % 6) * 0.045f;
            moteIsWarm[i] = (i % 3 != 0);
        }

        // Tap anywhere to skip immediately so patients, clinicians, or UI tests are never delayed.
        setOnClickListener(v -> dismissSplash(true));
    }

    public void startStartupChoreography() {
        if (dismissed) {
            return;
        }
        float animScale = 1.0f;
        try {
            animScale = Settings.Global.getFloat(
                    getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1.0f);
        } catch (Throwable ignored) {
        }

        if (animScale <= 0.01f) {
            dismissSplash(true);
            return;
        }

        if (masterAnimator != null) {
            masterAnimator.cancel();
        }

        masterAnimator = ValueAnimator.ofFloat(0f, 1f);
        masterAnimator.setDuration(TOTAL_DURATION_MS);
        masterAnimator.setInterpolator(new LinearInterpolator());
        masterAnimator.addUpdateListener(animation -> {
            progress = (float) animation.getAnimatedValue();
            // Trigger home cards reveal as the Warm Ivory bloom uncovers the Home canvas
            if (!actionsRevealedEarly && progress >= 0.74f) {
                actionsRevealedEarly = true;
                View homeActions = findViewInActivity(R.id.homeActions);
                if (homeActions != null) {
                    homeActions.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(380L)
                            .start();
                }
            }
            invalidate();
        });
        masterAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                dismissSplash(false);
            }
        });
        masterAnimator.start();
    }

    private void dismissSplash(boolean immediate) {
        if (dismissed) {
            return;
        }
        dismissed = true;
        running = false;
        Runnable done = endListener;
        endListener = null;

        ValueAnimator animator = masterAnimator;
        masterAnimator = null;
        if (animator != null) {
            animator.removeAllListeners();
            if (animator.isRunning()) {
                animator.cancel();
            }
        }

        // Snap the settled homeWordmark to 100% alpha before removing overlay for a zero-seam handoff
        View targetWordmark = findViewInActivity(R.id.homeWordmark);
        if (targetWordmark != null) {
            targetWordmark.animate().cancel();
            targetWordmark.setAlpha(1f);
        }
        View homeActions = findViewInActivity(R.id.homeActions);
        if (homeActions != null && immediate) {
            homeActions.animate().cancel();
            homeActions.setAlpha(1f);
            homeActions.setTranslationY(0f);
        }

        if (done != null) {
            done.run();
        }
        removeSelf();
    }

    private void removeSelf() {
        setVisibility(GONE);
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
    }

    @Nullable
    private View findViewInActivity(int viewId) {
        View root = getRootView();
        if (root == null) {
            return null;
        }
        return root.findViewById(viewId);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (masterAnimator != null) {
            masterAnimator.removeAllListeners();
            masterAnimator.cancel();
            masterAnimator = null;
        }
        if (!dismissed) {
            running = false;
            endListener = null;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        final float t = progress * 2.58f; // timeline in seconds (0.00s -> 2.58s)
        final boolean isLandscape = w > h;
        final float minDim = Math.min(w, h);
        final float maxDim = Math.max(w, h);

        // ====================================================================
        // 1. COMPUTE HERO vs SETTLED (HOME SCREEN) GEOMETRY
        // ====================================================================
        // Hero centered stage geometry (Acts I - III): Eye mark centered above Wordmark
        float heroScale = isLandscape
                ? Math.min(w / 1080f, h / 540f)
                : Math.min(w / 700f, h / 820f);
        float heroIconScale = heroScale * 1.15f;
        float heroIconX = w * 0.50f - 36f * heroIconScale;
        float heroIconY = h * (isLandscape ? 0.34f : 0.38f);

        float heroWordScale = heroScale * 0.165f;
        float heroWordWidth = WORDMARK_RAW_WIDTH * heroWordScale;
        float heroWordX = (w - heroWordWidth) * 0.50f;
        float heroWordY = heroIconY + (isLandscape ? 128f : 152f) * heroScale;

        // Settled Home Screen geometry (Act IV): exact fitCenter coordinates of @id/homeWordmark
        float settledLockupLeft;
        float settledLockupTop;
        float settledLockupScale;

        View targetView = findViewInActivity(R.id.homeWordmark);
        if (targetView != null && targetView.getWidth() > 0 && targetView.getHeight() > 0) {
            getLocationInWindow(tmpSelfLoc);
            targetView.getLocationInWindow(tmpTargetLoc);

            float targetLeft = tmpTargetLoc[0] - tmpSelfLoc[0] + targetView.getPaddingLeft();
            float targetTop = tmpTargetLoc[1] - tmpSelfLoc[1] + targetView.getPaddingTop();
            float targetW = targetView.getWidth() - targetView.getPaddingLeft() - targetView.getPaddingRight();
            float targetH = targetView.getHeight() - targetView.getPaddingTop() - targetView.getPaddingBottom();

            settledLockupScale = Math.min(
                    targetW / VakyamLogoLockupDrawable.VIEWPORT_W,
                    targetH / VakyamLogoLockupDrawable.VIEWPORT_H);
            float drawnW = VakyamLogoLockupDrawable.VIEWPORT_W * settledLockupScale;
            float drawnH = VakyamLogoLockupDrawable.VIEWPORT_H * settledLockupScale;
            settledLockupLeft = targetLeft + (targetW - drawnW) * 0.5f;
            settledLockupTop = targetTop + (targetH - drawnH) * 0.5f;
        } else {
            // Fallback matching home_page_fragment.xml layout metrics (300dp x 68dp portrait, 260dp x 56dp land)
            float density = getResources().getDisplayMetrics().density;
            float fallbackW = (isLandscape ? 260f : 300f) * density;
            float fallbackH = (isLandscape ? 56f : 68f) * density;
            settledLockupScale = Math.min(
                    fallbackW / VakyamLogoLockupDrawable.VIEWPORT_W,
                    fallbackH / VakyamLogoLockupDrawable.VIEWPORT_H);
            float drawnW = VakyamLogoLockupDrawable.VIEWPORT_W * settledLockupScale;
            settledLockupLeft = (w - drawnW) * 0.5f;
            settledLockupTop = h * 0.22f;
        }

        float settledIconX = settledLockupLeft + VakyamLogoLockupDrawable.LOCKUP_ICON_X * settledLockupScale;
        float settledIconY = settledLockupTop + VakyamLogoLockupDrawable.LOCKUP_ICON_Y * settledLockupScale;
        float settledIconScale = VakyamLogoLockupDrawable.LOCKUP_ICON_SCALE * settledLockupScale;

        float settledWordX = settledLockupLeft + VakyamLogoLockupDrawable.LOCKUP_WORD_X * settledLockupScale;
        float settledWordY = settledLockupTop + VakyamLogoLockupDrawable.LOCKUP_WORD_Y * settledLockupScale;
        float settledWordScale = VakyamLogoLockupDrawable.LOCKUP_WORD_SCALE * settledLockupScale;

        // Spatial morph interpolation (1.56s -> 2.36s)
        float rawSettle = clamp01((t - 1.56f) / 0.80f);
        float morph = easeInOutCubic(rawSettle);

        float iconX = lerp(heroIconX, settledIconX, morph);
        float iconY = lerp(heroIconY, settledIconY, morph);
        float iconScale = lerp(heroIconScale, settledIconScale, morph);

        float wordX = lerp(heroWordX, settledWordX, morph);
        float wordY = lerp(heroWordY, settledWordY, morph);
        float wordScale = lerp(heroWordScale, settledWordScale, morph);

        // Dark-stage to Home-Screen theme transition
        float darkThemeMix = 1f - smoothStep(1.60f, 2.26f, t);
        // Backdrop fade-out in the final 320ms while settled logo stays 100% opaque
        float backdropAlpha = 1f - smoothStep(2.20f, 2.54f, t);

        // ====================================================================
        // 2. COSMIC STAGE BACKDROP & WARM IVORY PORTAL BLOOM
        // ====================================================================
        if (backdropAlpha > 0.004f) {
            // Deep Midnight-Sapphire cosmic canvas
            float darkCanvasAlpha = backdropAlpha * clamp01(darkThemeMix * 1.15f);
            if (darkCanvasAlpha > 0.005f) {
                bgMatrix.reset();
                bgMatrix.postScale(maxDim * 0.95f, maxDim * 0.95f);
                bgMatrix.postTranslate(iconX, iconY);
                darkCosmosShader.setLocalMatrix(bgMatrix);
                bgPaint.setAlpha(Math.round(255f * darkCanvasAlpha));
                canvas.drawRect(0f, 0f, w, h, bgPaint);

                // Breathing Cyan-Sapphire Aurora halo behind the Eye
                float auroraPulse = 1f + 0.08f * (float) Math.sin(t * 4.2f);
                float auroraRadius = minDim * 0.56f * auroraPulse;
                auroraMatrix.reset();
                auroraMatrix.postScale(auroraRadius, auroraRadius * 0.78f);
                auroraMatrix.postTranslate(iconX, iconY);
                auroraShader.setLocalMatrix(auroraMatrix);
                auroraPaint.setAlpha(Math.round(235f * darkCanvasAlpha * smoothStep(0.05f, 0.45f, t)));
                canvas.drawRect(0f, 0f, w, h, auroraPaint);
            }

            // Act IV: Warm Ivory Radial Portal Bloom expanding from the Bindu
            float portalRaw = clamp01((t - 1.48f) / 0.72f);
            if (portalRaw > 0.005f) {
                float portalEased = easeOutCubic(portalRaw);
                float portalRadius = Math.max(24f, maxDim * 1.45f * portalEased);
                portalMatrix.reset();
                portalMatrix.postScale(portalRadius, portalRadius);
                portalMatrix.postTranslate(iconX, iconY);
                ivoryPortalShader.setLocalMatrix(portalMatrix);
                bloomPortalPaint.setAlpha(Math.round(255f * backdropAlpha * clamp01(portalRaw * 1.35f)));
                canvas.drawCircle(iconX, iconY, portalRadius, bloomPortalPaint);
            }
        }

        // Ambient volumetric glow aura behind the Eye Mark & Wordmark
        logoRenderer.drawSettledAmbientAura(
                canvas,
                iconX,
                iconY,
                iconScale,
                wordX,
                wordY,
                wordScale,
                darkThemeMix,
                1f);

        // ====================================================================
        // 3. ACT I: CAD OPTICAL RANGEFINDER RINGS & CONVERGING GAZE MOTES
        // ====================================================================
        float cadVisibility = smoothStep(0.02f, 0.28f, t) * (1f - smoothStep(1.46f, 1.92f, t));
        if (cadVisibility > 0.005f) {
            drawCadOpticalRangefinder(canvas, iconX, iconY, iconScale, t, cadVisibility, darkThemeMix);
        }

        float motePhase = clamp01(t / 0.58f);
        if (motePhase > 0.01f && motePhase < 0.99f) {
            drawConvergingGazeMotes(canvas, iconX, iconY, iconScale, motePhase);
        }

        // ====================================================================
        // 4. ACT II: 59-BAR SPOKEN "VAK-YAM" ACOUSTIC WAVEFORM TEXTURE
        // ====================================================================
        float waveEnter = smoothStep(0.26f, 0.92f, t);
        if (waveEnter > 0.005f) {
            float heroWaveStepX = 11.4f * heroScale;
            float heroWaveSpan = (59 - 1) * heroWaveStepX;
            float heroWaveStartX = (w - heroWaveSpan) * 0.5f;
            float heroWaveCenterY = heroIconY + 26f * heroScale;
            float heroWaveAmp = 0.72f * heroScale;

            float settledWaveStartX = settledLockupLeft + VakyamLogoLockupDrawable.LOCKUP_WAVE_START_X * settledLockupScale;
            float settledWaveStepX = VakyamLogoLockupDrawable.LOCKUP_WAVE_STEP_X * settledLockupScale;
            float settledWaveCenterY = settledLockupTop + VakyamLogoLockupDrawable.LOCKUP_WAVE_CENTER_Y * settledLockupScale;
            float settledWaveAmp = VakyamLogoLockupDrawable.LOCKUP_WAVE_AMP_SCALE * settledLockupScale;

            float waveStartX = lerp(heroWaveStartX, settledWaveStartX, morph);
            float waveStepX = lerp(heroWaveStepX, settledWaveStepX, morph);
            float waveCenterY = lerp(heroWaveCenterY, settledWaveCenterY, morph);
            float waveAmp = lerp(heroWaveAmp, settledWaveAmp, morph);
            float strokeScale = lerp(heroScale, settledLockupScale, morph);

            // Live harmonic oscillation during Acts II-III, smoothly damping to 0 as it settles
            float liveOscPhase = t * (1f - smoothStep(1.75f, 2.36f, t));
            float sheenPos = (t >= 0.88f && t <= 1.68f) ? clamp01((t - 0.88f) / 0.80f) : -1f;

            logoRenderer.drawAcousticWaveform(
                    canvas,
                    waveStartX,
                    waveStepX,
                    waveCenterY,
                    waveAmp,
                    strokeScale,
                    waveEnter,
                    liveOscPhase,
                    sheenPos,
                    1f);
        }

        // ====================================================================
        // 5. ACT I & II: SPEAKING EYE MARK + COMET-HEAD SPARKS + OPTICAL BINDU
        // ====================================================================
        float arc1Prog = easeInOutCubic(clamp01((t - 0.14f) / 0.54f));
        float arc2Prog = easeInOutCubic(clamp01((t - 0.28f) / 0.58f));
        float arc3Prog = easeInOutCubic(clamp01((t - 0.42f) / 0.64f));

        float binduScale = computeBinduSpringScale(t);
        float irisRotationDeg = (1f - easeOutCubic(clamp01(t / 1.90f))) * 150f;
        float sheenPos = (t >= 0.88f && t <= 1.68f) ? clamp01((t - 0.88f) / 0.80f) : -1f;

        // Dual expanding sonic shockwave rings from Bindu ignition
        canvas.save();
        canvas.translate(iconX, iconY);
        canvas.scale(iconScale, iconScale);
        drawSonicShockwaves(canvas, t);
        canvas.restore();

        // Transform Eye-to-Soundwave arcs to current screen coordinates and trim by progress
        tempMatrix.reset();
        tempMatrix.postScale(iconScale, iconScale);
        tempMatrix.postTranslate(iconX, iconY);
        rawArcInner.transform(tempMatrix, scaledArcInner);
        rawArcMid.transform(tempMatrix, scaledArcMid);
        rawArcOuter.transform(tempMatrix, scaledArcOuter);

        pmInner.setPath(scaledArcInner, false);
        pmMid.setPath(scaledArcMid, false);
        pmOuter.setPath(scaledArcOuter, false);

        trimArcInner.reset();
        if (arc1Prog > 0.002f && pmInner.getLength() > 0f) {
            pmInner.getSegment(0f, pmInner.getLength() * arc1Prog, trimArcInner, true);
        }
        trimArcMid.reset();
        if (arc2Prog > 0.002f && pmMid.getLength() > 0f) {
            pmMid.getSegment(0f, pmMid.getLength() * arc2Prog, trimArcMid, true);
        }
        trimArcOuter.reset();
        if (arc3Prog > 0.002f && pmOuter.getLength() > 0f) {
            pmOuter.getSegment(0f, pmOuter.getLength() * arc3Prog, trimArcOuter, true);
        }

        // 4-pass 3D glass-tube eye-wave arcs + 5-layer optical iris Bindu
        logoRenderer.drawTexturedEyeMark(
                canvas,
                trimArcInner,
                trimArcMid,
                trimArcOuter,
                iconX,
                iconY,
                iconScale,
                darkThemeMix,
                sheenPos,
                1f,
                irisRotationDeg);

        // If Bindu is still in its initial spring-overshoot phase (< 0.58s), overlay the spring Bindu
        if (t < 0.58f && binduScale > 0.01f) {
            logoRenderer.drawOpticalBindu(
                    canvas,
                    iconX,
                    iconY,
                    iconScale,
                    binduScale,
                    irisRotationDeg);
        }

        // Blazing comet-head photon sparks riding the growing tips of each wave arc
        drawArcTipCometSpark(canvas, pmInner, arc1Prog, 0xFFE0F2FE, iconScale * 1.0f);
        drawArcTipCometSpark(canvas, pmMid, arc2Prog, 0xFF38BDF8, iconScale * 0.90f);
        drawArcTipCometSpark(canvas, pmOuter, arc3Prog, 0xFF1D7AFC, iconScale * 0.80f);

        // Star-flare catchlight cross-glint on Bindu awakening
        canvas.save();
        canvas.translate(iconX, iconY);
        canvas.scale(iconScale, iconScale);
        drawBinduStarFlare(canvas, t);
        canvas.restore();

        // ====================================================================
        // 6. ACT III: HYBRID WORDMARK LASER-SCAN REVEAL & SPECULAR SHEEN SWEEP
        // ====================================================================
        float wordReveal = easeOutCubic(clamp01((t - 0.46f) / 0.68f));
        if (wordReveal > 0.004f) {
            float wordEnterY = (1f - easeOutBack(clamp01((t - 0.46f) / 0.62f))) * 22f * (1f - morph);
            float curWordY = wordY + wordEnterY;

            tempMatrix.reset();
            tempMatrix.postScale(wordScale, -wordScale);
            tempMatrix.postTranslate(wordX, curWordY);
            rawHindiVak.transform(tempMatrix, scaledHindiVak);
            rawContinuousYam.transform(tempMatrix, scaledContinuousYam);

            canvas.save();
            // Progressive left-to-right laser reveal clip during Act III
            if (wordReveal < 0.998f) {
                float clipLeft = wordX - 80f * wordScale;
                float clipRight = wordX + (WORDMARK_RAW_WIDTH + 140f) * wordScale * wordReveal;
                float clipTop = curWordY - 720f * wordScale;
                float clipBottom = curWordY + 320f * wordScale;
                wordClipRect.set(clipLeft, clipTop, clipRight, clipBottom);
                canvas.clipRect(wordClipRect);
            }

            logoRenderer.drawTexturedWordmark(
                    canvas,
                    scaledHindiVak,
                    scaledContinuousYam,
                    wordX,
                    curWordY,
                    wordScale,
                    darkThemeMix,
                    sheenPos,
                    1f);
            canvas.restore();

            // Glowing vertical laser scanner beam sweeping across the glyphs during reveal
            if (wordReveal > 0.02f && wordReveal < 0.97f) {
                float beamScreenX = wordX + WORDMARK_RAW_WIDTH * wordScale * wordReveal;
                float beamFade = (float) Math.sin(wordReveal * Math.PI);

                canvas.save();
                canvas.translate(beamScreenX, curWordY);
                canvas.scale(heroScale, heroScale);
                laserMatrix.reset();
                laserGlowShader.setLocalMatrix(laserMatrix);
                laserBeamGlowPaint.setAlpha(Math.round(235f * beamFade));
                laserBeamCorePaint.setAlpha(Math.round(255f * beamFade));
                canvas.drawLine(0f, -118f, 0f, 44f, laserBeamGlowPaint);
                canvas.drawLine(0f, -108f, 0f, 36f, laserBeamCorePaint);

                // Sparkle node at center of laser scanner beam
                cometGlowPaint.setColor(0xFF38BDF8);
                cometGlowPaint.setAlpha(Math.round(230f * beamFade));
                canvas.drawCircle(0f, -38f, 14f, cometGlowPaint);
                cometCorePaint.setAlpha(Math.round(255f * beamFade));
                canvas.drawCircle(0f, -38f, 4.5f, cometCorePaint);
                canvas.restore();
            }
        }

        // ====================================================================
        // 7. ACT III SUBTITLE ("GAZE TO VOICE  ·  VAKYAM  ×  BOLNA AI")
        // ====================================================================
        float subVisibility = smoothStep(0.84f, 1.24f, t) * (1f - smoothStep(1.54f, 1.90f, t));
        if (subVisibility > 0.005f) {
            drawHeroSubtitle(canvas, w * 0.5f, heroWordY + 52f * heroScale, heroScale, subVisibility, darkThemeMix);
        }
    }

    private float computeBinduSpringScale(float t) {
        if (t <= 0f) {
            return 0f;
        }
        if (t < 0.24f) {
            return easeOutCubic(t / 0.24f) * 1.24f;
        }
        if (t < 0.42f) {
            float p = (t - 0.24f) / 0.18f;
            return lerp(1.24f, 0.94f, easeInOutCubic(p));
        }
        if (t < 0.58f) {
            float p = (t - 0.42f) / 0.16f;
            return lerp(0.94f, 1.0f, easeInOutCubic(p));
        }
        return 1.0f;
    }

    private void drawCadOpticalRangefinder(
            Canvas canvas,
            float cx,
            float cy,
            float scale,
            float t,
            float visibility,
            float darkThemeMix) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(scale, scale);

        int ringColor = ColorUtils.blendARGB(0xFF1D56C9, 0xFF60A5FA, darkThemeMix);
        int cyanAccent = ColorUtils.blendARGB(0xFF0284C7, 0xFF38BDF8, darkThemeMix);

        // Counter-rotating outer & inner precision optical rings
        canvas.save();
        canvas.rotate(t * 24f);
        cadCirclePaint.setColor(ringColor);
        cadCirclePaint.setAlpha(Math.round(78f * visibility));
        canvas.drawCircle(0f, 0f, 82f, cadCirclePaint);
        cadCirclePaint.setAlpha(Math.round(52f * visibility));
        canvas.drawCircle(0f, 0f, 112f, cadCirclePaint);

        // 12 precision azimuth degree ticks around the 112px ring
        cadTickPaint.setColor(cyanAccent);
        cadTickPaint.setAlpha(Math.round(105f * visibility));
        for (int i = 0; i < 12; i++) {
            canvas.save();
            canvas.rotate(i * 30f);
            float innerR = (i % 3 == 0) ? 105f : 109f;
            canvas.drawLine(0f, -innerR, 0f, -116f, cadTickPaint);
            canvas.restore();
        }
        canvas.restore();

        // Inner golden-ratio harmonic ring
        canvas.save();
        canvas.rotate(-t * 36f);
        cadCirclePaint.setColor(cyanAccent);
        cadCirclePaint.setAlpha(Math.round(88f * visibility));
        canvas.drawCircle(0f, 0f, 52f, cadCirclePaint);
        canvas.restore();

        // G1 optical crosshairs
        cadCrosshairPaint.setColor(ringColor);
        cadCrosshairPaint.setAlpha(Math.round(64f * visibility));
        canvas.drawLine(-155f, 0f, 195f, 0f, cadCrosshairPaint);
        canvas.drawLine(0f, -135f, 0f, 135f, cadCrosshairPaint);

        canvas.restore();
    }

    private void drawConvergingGazeMotes(
            Canvas canvas,
            float cx,
            float cy,
            float scale,
            float motePhase) {
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(scale, scale);

        for (int i = 0; i < MOTE_COUNT; i++) {
            float localP = clamp01((motePhase - motePhaseOffsets[i]) / (1f - motePhaseOffsets[i]));
            if (localP <= 0f || localP >= 1f) {
                continue;
            }
            float implode = 1f - easeInCubic(localP);
            float swirlAngle = moteAngles[i] + (1f - implode) * 1.45f;
            float dist = moteRadii[i] * implode;
            float mx = (float) Math.cos(swirlAngle) * dist;
            float my = (float) Math.sin(swirlAngle) * dist * 0.76f;

            float tailDist = dist + 24f * (1f - localP);
            float tx = (float) Math.cos(swirlAngle - 0.10f) * tailDist;
            float ty = (float) Math.sin(swirlAngle - 0.10f) * tailDist * 0.76f;

            float alpha = (float) Math.sin(localP * Math.PI);
            int glowColor = moteIsWarm[i] ? 0xFF38BDF8 : 0xFF1D7AFC;
            int coreColor = moteIsWarm[i] ? 0xFFFFFFFF : 0xFFE0F2FE;

            moteTrailPaint.setColor(glowColor);
            moteTrailPaint.setStrokeWidth(moteSizes[i] * 0.68f);
            moteTrailPaint.setAlpha(Math.round(165f * alpha));
            canvas.drawLine(tx, ty, mx, my, moteTrailPaint);

            moteGlowPaint.setColor(glowColor);
            moteGlowPaint.setAlpha(Math.round(220f * alpha));
            canvas.drawCircle(mx, my, moteSizes[i] * 2.2f, moteGlowPaint);

            moteCorePaint.setColor(coreColor);
            moteCorePaint.setAlpha(Math.round(255f * alpha));
            canvas.drawCircle(mx, my, moteSizes[i] * 0.9f, moteCorePaint);
        }

        canvas.restore();
    }

    private void drawSonicShockwaves(Canvas canvas, float t) {
        // Primary electric cyan shockwave ring
        float sw1 = clamp01((t - 0.16f) / 0.68f);
        if (sw1 > 0f && sw1 < 1f) {
            float eased = easeOutCubic(sw1);
            float r = lerp(24f, 168f, eased);
            float fade = 1f - eased;
            shockwavePaint.setColor(0xFF38BDF8);
            shockwavePaint.setStrokeWidth(lerp(6.5f, 1.2f, eased));
            shockwavePaint.setAlpha(Math.round(215f * fade));
            canvas.drawCircle(0f, 0f, r, shockwavePaint);
        }

        // Secondary cobalt harmonic shockwave ring
        float sw2 = clamp01((t - 0.28f) / 0.76f);
        if (sw2 > 0f && sw2 < 1f) {
            float eased = easeOutCubic(sw2);
            float r = lerp(22f, 195f, eased);
            float fade = 1f - eased;
            shockwaveSecondaryPaint.setColor(0xFF60A5FA);
            shockwaveSecondaryPaint.setStrokeWidth(lerp(4.2f, 0.9f, eased));
            shockwaveSecondaryPaint.setAlpha(Math.round(175f * fade));
            canvas.drawCircle(0f, 0f, r, shockwaveSecondaryPaint);
        }
    }

    private void drawArcTipCometSpark(
            Canvas canvas,
            PathMeasure pm,
            float arcProgress,
            int sparkColor,
            float sizeMultiplier) {
        if (arcProgress <= 0.02f || arcProgress >= 0.985f) {
            return;
        }
        float len = pm.getLength();
        if (len <= 0f) {
            return;
        }
        float d = len * arcProgress;
        float sparkAlpha = (float) Math.sin(arcProgress * Math.PI);

        if (pm.getPosTan(d, tipPos, tipTan)) {
            float x = tipPos[0];
            float y = tipPos[1];

            cometGlowPaint.setColor(sparkColor);
            cometGlowPaint.setAlpha(Math.round(235f * sparkAlpha));
            canvas.drawCircle(x, y, 13.5f * sizeMultiplier, cometGlowPaint);

            cometCorePaint.setAlpha(Math.round(255f * sparkAlpha));
            canvas.drawCircle(x, y, 4.5f * sizeMultiplier, cometCorePaint);

            // Cross-glint rays on the comet head
            flarePaint.setColor(0xFFFFFFFF);
            flarePaint.setStrokeWidth(1.8f * sizeMultiplier);
            flarePaint.setAlpha(Math.round(215f * sparkAlpha));
            float ray = 12f * sizeMultiplier;
            canvas.drawLine(x - ray, y, x + ray, y, flarePaint);
            canvas.drawLine(x, y - ray, x, y + ray, flarePaint);
        }
    }

    private void drawBinduStarFlare(Canvas canvas, float t) {
        float flareProg = clamp01((t - 0.14f) / 0.52f);
        if (flareProg <= 0f || flareProg >= 1f) {
            return;
        }
        float flareAlpha = (float) Math.sin(flareProg * Math.PI);
        float flareLen = lerp(14f, 48f, easeOutCubic(flareProg));

        canvas.save();
        canvas.translate(7f, -7f); // centered on primary catchlight
        canvas.rotate(flareProg * 35f);

        flarePaint.setColor(0xFFFFFFFF);
        flarePaint.setStrokeWidth(2.6f);
        flarePaint.setAlpha(Math.round(240f * flareAlpha));
        canvas.drawLine(-flareLen, 0f, flareLen, 0f, flarePaint);
        canvas.drawLine(0f, -flareLen, 0f, flareLen, flarePaint);

        float diag = flareLen * 0.55f;
        flarePaint.setStrokeWidth(1.6f);
        flarePaint.setAlpha(Math.round(170f * flareAlpha));
        canvas.drawLine(-diag, -diag, diag, diag, flarePaint);
        canvas.drawLine(-diag, diag, diag, -diag, flarePaint);
        canvas.restore();
    }

    private void drawHeroSubtitle(
            Canvas canvas,
            float centerX,
            float baselineY,
            float scale,
            float visibility,
            float darkThemeMix) {
        float slideY = (1f - easeOutCubic(visibility)) * 14f * scale;
        float y = baselineY + slideY;

        int textColor = ColorUtils.blendARGB(0xFF1D4F91, 0xFF93C5FD, darkThemeMix);
        int lineColor = ColorUtils.blendARGB(0xFF1D7AFC, 0xFF38BDF8, darkThemeMix);

        subtitlePaint.setTextSize(13.5f * scale);
        subtitlePaint.setColor(textColor);
        subtitlePaint.setAlpha(Math.round(225f * visibility));
        canvas.drawText("GAZE TO VOICE  \u00B7  VAKYAM  \u00D7  BOLNA AI", centerX, y, subtitlePaint);

        // Expanding accent hairlines flanking the subtitle
        float lineHalfSpan = 135f * scale * easeOutCubic(visibility);
        float lineY = y + 14f * scale;
        subtitleLinePaint.setColor(lineColor);
        subtitleLinePaint.setAlpha(Math.round(175f * visibility));
        canvas.drawLine(centerX - lineHalfSpan, lineY, centerX + lineHalfSpan, lineY, subtitleLinePaint);
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smoothStep(float edge0, float edge1, float x) {
        float t = clamp01((x - edge0) / (edge1 - edge0));
        return t * t * (3f - 2f * t);
    }

    private static float easeOutCubic(float x) {
        float inv = 1f - clamp01(x);
        return 1f - inv * inv * inv;
    }

    private static float easeInCubic(float x) {
        float c = clamp01(x);
        return c * c * c;
    }

    private static float easeInOutCubic(float x) {
        float c = clamp01(x);
        return c < 0.5f ? 4f * c * c * c : 1f - (float) Math.pow(-2f * c + 2f, 3) / 2f;
    }

    private static float easeOutBack(float x) {
        float c = clamp01(x);
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        return 1f + c3 * (float) Math.pow(c - 1f, 3) + c1 * (float) Math.pow(c - 1f, 2);
    }
}
