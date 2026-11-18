package com.demo.opencv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.PathParser;

/**
 * Opening plate. The eye draws on, the wordmark settles out of it, then the
 * plate dissolves onto the home screen. A tap skips. Nothing else moves.
 */
public final class VakyamStartupSplashView extends View {

    private static boolean shownInProcess = false;
    private static boolean running = false;
    private static Runnable endListener;
    private float backdropFade = 1f;
    private float iconFade = 1f;

    // Concentric Eye-to-Soundwave icon paths (in icon local space centered at Bindu 0,0)
    private static final String PATH_ARC_INNER =
            "M 36.77 -36.77 A 52 52 0 1 0 36.77 36.77 A 112 112 0 0 1 115.97 3.97 L 196.0 3.97";
    private static final String PATH_ARC_MID =
            "M -21.22 -79.21 A 82 82 0 1 0 57.98 57.98 A 82 82 0 0 1 115.97 33.97 L 196.0 33.97";
    private static final String PATH_ARC_OUTER =
            "M -108.18 -29.00 A 112 112 0 0 0 79.20 79.20 A 52 52 0 0 1 115.97 63.97 L 196.0 63.97";

    // Option A (Baloo 2 Bold) Hindi "वाक्‍" path in font UPM space
    private static final String PATH_HINDI_VAK =
            "M382.9925537109375 236.487548828125 432.8880615234375 167.960205078125Q415.18408203125 141.8482666015625 391.8880615234375 119.88433837890625Q368.592041015625 97.92041015625 334.74005126953125 85.16046142578125Q300.8880615234375 72.4005126953125 251.960205078125 72.4005126953125Q191.328369140625 72.4005126953125 142.2164306640625 95.06842041015625Q93.1044921875 117.736328125 64.45648193359375 161.2562255859375Q35.8084716796875 204.776123046875 35.8084716796875 266.4801025390625Q35.8084716796875 324.7039794921875 61.3084716796875 367.0198974609375Q86.8084716796875 409.3358154296875 132.27239990234375 432.2437744140625Q177.736328125 455.1517333984375 236.776123046875 455.1517333984375Q287.3681640625 455.1517333984375 312.83209228515625 435.81591796875Q338.2960205078125 416.4801025390625 338.2960205078125 384.8084716796875Q338.2960205078125 371.880615234375 334.3880615234375 359.10076904296875Q330.4801025390625 346.3209228515625 324.0721435546875 337.5050048828125Q314.7039794921875 340.39306640625 301.39178466796875 343.04107666015625Q288.07958984375 345.6890869140625 272.487548828125 345.6890869140625Q224.791015625 345.6890869140625 200.88677978515625 322.9527587890625Q176.9825439453125 300.2164306640625 176.9825439453125 263.4801025390625Q176.9825439453125 225.263671875 203.6268310546875 203.56341552734375Q230.2711181640625 181.8631591796875 274.1517333984375 181.8631591796875Q312.8880615234375 181.8631591796875 340.38433837890625 198.17535400390625Q367.880615234375 214.487548828125 382.9925537109375 236.487548828125ZM459.5994873046875 516.801025390625H3.5198974609375Q-18.223876953125 516.801025390625 -27.3358154296875 529.932861328125Q-36.44775390625 543.064697265625 -36.44775390625 568.6243896484375Q-36.44775390625 578.8482666015625 -33.68780517578125 593.7400512695312Q-30.9278564453125 608.6318359375 -27.5198974609375 617.039794921875H429.263671875Q469.2313232421875 617.039794921875 469.2313232421875 566.6243896484375Q469.2313232421875 555.696533203125 466.47137451171875 540.6007690429688Q463.71142578125 525.5050048828125 459.5994873046875 516.801025390625ZM381.28857421875 563.776123046875H517.7586669921875V-2.0721435546875Q508.23876953125 -5.18408203125 493.34698486328125 -8.092041015625Q478.4552001953125 -11.0 459.1915283203125 -11.0Q414.960205078125 -11.0 398.1243896484375 3.8358154296875Q381.28857421875 18.671630859375 381.28857421875 51.1591796875ZM613.6790771484375 516.801025390625H313.9278564453125Q292.18408203125 516.801025390625 283.0721435546875 529.932861328125Q273.960205078125 543.064697265625 273.960205078125 568.6243896484375Q273.960205078125 578.8482666015625 276.72015380859375 593.7400512695312Q279.4801025390625 608.6318359375 282.8880615234375 617.039794921875H583.34326171875Q623.3109130859375 617.039794921875 623.3109130859375 566.6243896484375Q623.3109130859375 555.696533203125 620.5509643554688 540.6007690429688Q617.791015625 525.5050048828125 613.6790771484375 516.801025390625Z M664.4005126953125 563.776123046875H800.87060546875V-2.0721435546875Q791.3507080078125 -5.18408203125 776.4589233398438 -8.092041015625Q761.567138671875 -11.0 742.303466796875 -11.0Q698.0721435546875 -11.0 681.236328125 3.8358154296875Q664.4005126953125 18.671630859375 664.4005126953125 51.1591796875ZM896.791015625 516.801025390625H597.039794921875Q575.2960205078125 516.801025390625 566.18408203125 529.932861328125Q557.0721435546875 543.064697265625 557.0721435546875 568.6243896484375Q557.0721435546875 578.8482666015625 559.8320922851562 593.7400512695312Q562.592041015625 608.6318359375 566.0 617.039794921875H866.4552001953125Q906.4228515625 617.039794921875 906.4228515625 566.6243896484375Q906.4228515625 555.696533203125 903.6629028320312 540.6007690429688Q900.9029541015625 525.5050048828125 896.791015625 516.801025390625Z M1237.55224609375 246.5994873046875 1279.7437744140625 175.3681640625Q1267.5198974609375 149.92041015625 1245.0559692382812 126.4005126953125Q1222.592041015625 102.880615234375 1187.276123046875 88.6766357421875Q1151.960205078125 74.47265625 1100.736328125 74.47265625Q1050.6243896484375 74.47265625 1006.7164306640625 96.5845947265625Q962.8084716796875 118.696533203125 935.8084716796875 161.7164306640625Q908.8084716796875 204.736328125 908.8084716796875 267.960205078125Q908.8084716796875 327.0 934.2164306640625 367.81591796875Q959.6243896484375 408.6318359375 1000.328369140625 429.48382568359375Q1041.0323486328125 450.3358154296875 1086.92041015625 450.3358154296875Q1135.144287109375 450.3358154296875 1158.2201538085938 431.85198974609375Q1181.2960205078125 413.3681640625 1181.2960205078125 382.696533203125Q1181.2960205078125 369.1766357421875 1177.092041015625 356.69281005859375Q1172.8880615234375 344.208984375 1166.4801025390625 335.39306640625Q1159.1119384765625 338.2811279296875 1150.9278564453125 339.72515869140625Q1142.7437744140625 341.169189453125 1129.5596923828125 341.169189453125Q1095.97509765625 341.169189453125 1072.9788208007812 321.3209228515625Q1049.9825439453125 301.47265625 1049.9825439453125 263.960205078125Q1049.9825439453125 227.6318359375 1074.0347900390625 205.7835693359375Q1098.0870361328125 183.935302734375 1136.8955078125 183.935302734375Q1165.6318359375 183.935302734375 1186.0 193.619384765625Q1206.3681640625 203.303466796875 1219.1082153320312 217.6915283203125Q1231.8482666015625 232.07958984375 1237.55224609375 246.5994873046875Z M1438.3 516.80H876.52Q854.78 516.80 845.66 529.93Q836.55 543.06 836.55 568.62Q836.55 578.85 839.31 593.74Q842.07 608.63 845.48 617.04H1408Q1448.0 617.04 1448.0 566.62Q1448.0 555.70 1445.2 540.60Q1442.4 525.51 1438.3 516.80Z M1220.9925537109375 563.776123046875H1357.462646484375V-2.0721435546875Q1347.9427490234375 -5.18408203125 1333.0509643554688 -8.092041015625Q1318.1591796875 -11.0 1298.8955078125 -11.0Q1254.6641845703125 -11.0 1237.828369140625 3.8358154296875Q1220.9925537109375 18.671630859375 1220.9925537109375 51.1591796875Z";

    // Option A (Baloo 2 Bold) Continuous half-ka arch into "yam" path in font UPM space
    private static final String PATH_CONTINUOUS_YAM =
            "M 1308.5 364.5 Q 1365.0 448.0 1465.0 448.0 Q 1622.0 448.0 1672.0 315.0 L 1730.2 167.9 H 1735.2 Q 1757.0 223.8 1779.1 295.4 Q 1801.2 367.0 1820.9 443.4 Q 1840.5 519.8 1853.6 590.1 Q 1871.1 599.1 1890.0 604.5 Q 1909.0 609.8 1930.3 609.8 Q 1967.3 609.8 1994.2 593.5 Q 2021.1 577.1 2021.1 538.3 Q 2021.1 504.3 2010.7 453.6 Q 2000.4 402.8 1982.4 343.2 Q 1964.3 283.7 1941.0 221.4 Q 1917.6 159.2 1891.3 101.2 Q 1865.1 43.2 1838.6 -3.4 Q 1772.4 -120.0 1716.2 -178.1 Q 1660.0 -236.2 1605.1 -236.2 Q 1561.5 -236.2 1533.2 -209.8 Q 1504.8 -183.4 1499.3 -142.4 Q 1525.9 -119.6 1554.9 -89.5 Q 1584.0 -59.4 1607.0 -28.0 Q 1662.0 18.0 1642.0 62.0 L 1548.0 265.0 Q 1515.0 336.0 1445.0 336.0 Q 1390.0 336.0 1352.2 295.6 Z M2352.091328125 114.09571875Q2382.54316796875 114.09571875 2410.713203125 120.31088671875Q2438.8832382812498 126.5260546875 2452.10210546875 134.752921875V258.60610546875L2343.03555859375 248.5320703125Q2299.22515234375 245.297203125 2274.1751171875 229.49230078125Q2249.12508203125 213.6873984375 2249.12508203125 182.8164609375Q2249.12508203125 151.57608984375 2273.64115234375 132.83590429687501Q2298.15722265625 114.09571875 2352.091328125 114.09571875ZM2344.69336328125 615.6427265625Q2472.5978242187502 615.6427265625 2548.9850371093753 562.138611328125Q2625.37225 508.63449609375 2625.37225 395.01683203125V110.6621953125Q2625.37225 79.6919296875 2609.4928515624997 60.947097656249994Q2593.613453125 42.202265625 2569.76175390625 27.9651328125Q2532.78122265625 6.469734375 2477.58982421875 -6.379699218750001Q2422.39842578125 -19.2291328125 2352.091328125 -19.2291328125Q2225.11509765625 -19.2291328125 2150.30030078125 30.021849609375003Q2075.48550390625 79.27283203125 2075.48550390625 177.17562890625Q2075.48550390625 261.80989453125 2128.01637109375 307.062310546875Q2180.54723828125 352.3147265625 2283.67176953125 362.807859375L2451.2235390625 380.279859375V396.77396484375Q2451.2235390625 440.7240703125 2417.737087890625 460.203123046875Q2384.25063671875 479.68217578125 2323.2383359375 479.68217578125Q2275.5846015625 479.68217578125 2229.66316796875 468.22044140625Q2183.741734375 456.75870703125 2147.549734375 440.67440625Q2133.17290234375 451.1675390625 2122.864486328125 470.93063671875Q2112.5560703125 490.693734375 2112.5560703125 511.9593984375Q2112.5560703125 563.735859375 2168.07653125 586.4792578125Q2203.5296640625 601.31555859375 2251.3479296875003 608.479142578125Q2299.1661953125 615.6427265625 2344.69336328125 615.6427265625Z M3301.817984375 411.6599296875V269.8970625H3122.9070078125V389.23630078125Q3122.9070078125 433.6955390625 3097.00323828125 454.053158203125Q3071.09946875 474.41077734375 3031.7719296875002 474.41077734375Q3003.6267265625 474.41077734375 2980.6132226562504 465.884326171875Q2957.59971875 457.357875 2942.30394921875 448.16240625V269.8970625H2763.39297265625V465.13456640625Q2763.39297265625 496.24453125 2776.636671875 516.35223046875Q2789.88037109375 536.4599296875 2815.2098046875 553.56249609375Q2855.05576953125 580.9284609375 2914.7548671875 598.28559375Q2974.45396484375 615.6427265625 3038.291328125 615.6427265625Q3098.4250625 615.6427265625 3150.611328125 597.17729296875Q3202.79759375 578.711859375 3240.56665625 540.62302734375Q3249.8117890625 532.2564609375 3258.757337890625 524.259328125Q3267.70288671875 516.2621953125 3272.6948867187502 506.2781953125Q3284.94515234375 486.90936328125 3293.381568359375 462.318796875Q3301.817984375 437.72823046875 3301.817984375 411.6599296875ZM3661.33201953125 395.1068671875V269.8970625H3482.42104296875V389.23630078125Q3482.42104296875 433.6955390625 3458.01983984375 454.053158203125Q3433.61863671875 474.41077734375 3393.41253125 474.41077734375Q3363.7895937499998 474.41077734375 3336.847373046875 462.4647421875Q3309.90515234375 450.51870703125 3290.6356484375 432.63690234375L3197.10709765625 537.527859375Q3237.4621953124997 569.09729296875 3290.3174785156248 592.370009765625Q3343.17276171875 615.6427265625 3418.471859375 615.6427265625Q3483.22816015625 615.6427265625 3538.674125 593.54816015625Q3594.12008984375 571.45359375 3627.7260546875 522.941478515625Q3661.33201953125 474.42936328125 3661.33201953125 395.1068671875ZM2763.39297265625 327.2553984375H2942.30394921875V1.61743359375Q2930.79255078125 -1.7571328125 2909.0876035156252 -5.316416015625Q2887.38265625 -8.87569921875 2861.863859375 -8.87569921875Q2811.056 -8.87569921875 2787.224486328125 9.200115234375Q2763.39297265625 27.2759296875 2763.39297265625 74.70922265625ZM3122.9070078125 327.2553984375H3301.817984375V1.61743359375Q3290.3065859375 -1.7571328125 3268.4169218750003 -5.316416015625Q3246.5272578125 -8.87569921875 3221.37789453125 -8.87569921875Q3170.2006015625 -8.87569921875 3146.5538046875 9.200115234375Q3122.9070078125 27.2759296875 3122.9070078125 74.70922265625ZM3482.42104296875 327.2553984375H3661.33201953125V1.61743359375Q3649.82062109375 -1.7571328125 3627.93095703125 -5.316416015625Q3606.04129296875 -8.87569921875 3580.8919296875 -8.87569921875Q3529.7146367187497 -8.87569921875 3506.06783984375 9.200115234375Q3482.42104296875 27.2759296875 3482.42104296875 74.70922265625Z";

    private static final long TOTAL_DURATION_MS = 2400L;
    private static final long DISSOLVE_MS = 320L;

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
    private float lenInner;
    private float lenMid;
    private float lenOuter;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ambientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcMidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binduPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hindiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subtitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final PathInterpolator springOut = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    private final Matrix tempMatrix = new Matrix();

    private float animSeconds = 0f;
    private ValueAnimator masterAnimator;
    private boolean dismissed = false;

    private int lastW = -1;
    private int lastH = -1;
    private float stageScale = 1f;
    private float stageOffsetX = 0f;
    private float stageOffsetY = 0f;

    public VakyamStartupSplashView(@NonNull Context context) {
        super(context);
        setBackgroundColor(Color.parseColor("#EAD9BC"));
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        rawArcInner = safeCreatePath(PATH_ARC_INNER);
        rawArcMid = safeCreatePath(PATH_ARC_MID);
        rawArcOuter = safeCreatePath(PATH_ARC_OUTER);
        rawHindiVak = safeCreatePath(PATH_HINDI_VAK);
        rawContinuousYam = safeCreatePath(PATH_CONTINUOUS_YAM);

        setupStaticPaints();

        // Tap anywhere to skip immediately so patients, clinicians, or UI tests are never delayed.
        setOnClickListener(v -> dismissSplash(true));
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
        if (endListener == r) endListener = null;
    }

    private static Path safeCreatePath(String pathData) {
        Path p = PathParser.createPathFromPathData(pathData);
        return p != null ? p : new Path();
    }

    private void setupStaticPaints() {
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        wavePaint.setColor(Color.TRANSPARENT);

        for (Paint p : new Paint[]{arcInnerPaint, arcMidPaint, arcOuterPaint}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }
        arcInnerPaint.setColor(Color.parseColor("#7DD3FC"));
        arcMidPaint.setColor(Color.parseColor("#1D7AFC"));
        arcOuterPaint.setColor(Color.parseColor("#003D99"));

        glintPaint.setStyle(Paint.Style.FILL);
        glintPaint.setColor(Color.WHITE);

        hindiPaint.setStyle(Paint.Style.FILL);
        hindiPaint.setColor(Color.parseColor("#2C2419"));

        yamPaint.setStyle(Paint.Style.FILL);
        yamPaint.setColor(Color.parseColor("#1D7AFC"));

        wordEdgePaint.setStyle(Paint.Style.FILL);
        wordEdgePaint.setColor(Color.TRANSPARENT);

        subtitlePaint.setStyle(Paint.Style.FILL);
        subtitlePaint.setColor(Color.parseColor("#5C5348"));
        subtitlePaint.setTextAlign(Paint.Align.CENTER);
        subtitlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        subtitlePaint.setLetterSpacing(0.45f);
    }

    private void rebuildStageGeometry(int w, int h) {
        if (w <= 0 || h <= 0 || (w == lastW && h == lastH)) {
            return;
        }
        lastW = w;
        lastH = h;

        // Fit 1600x1000 master artboard cleanly inside any landscape or portrait screen
        float sx = w / 1600f;
        float sy = h / 1000f;
        stageScale = Math.min(sx, sy);
        stageOffsetX = (w - 1600f * stageScale) * 0.5f;
        stageOffsetY = (h - 1000f * stageScale) * 0.5f;

        bgPaint.setShader(null);
        bgPaint.setColor(Color.parseColor("#EAD9BC"));
        ambientPaint.setShader(null);
        ambientPaint.setColor(Color.TRANSPARENT);

        // Horizontal lockup from final_logo, dropped into the vertical centre of the 1600×1000 stage.
        float iconScale = 1.22f * stageScale;
        float iconOriginX = toStageX(275f);
        float iconOriginY = toStageY(490f);

        tempMatrix.reset();
        tempMatrix.postScale(iconScale, iconScale);
        tempMatrix.postTranslate(iconOriginX, iconOriginY);

        rawArcInner.transform(tempMatrix, scaledArcInner);
        rawArcMid.transform(tempMatrix, scaledArcMid);
        rawArcOuter.transform(tempMatrix, scaledArcOuter);

        pmInner.setPath(scaledArcInner, false);
        lenInner = pmInner.getLength();
        pmMid.setPath(scaledArcMid, false);
        lenMid = pmMid.getLength();
        pmOuter.setPath(scaledArcOuter, false);
        lenOuter = pmOuter.getLength();

        float strokeW = 18f * iconScale;
        arcInnerPaint.setStrokeWidth(strokeW);
        arcMidPaint.setStrokeWidth(strokeW);
        arcOuterPaint.setStrokeWidth(strokeW);

        arcInnerPaint.setShader(null);
        arcMidPaint.setShader(null);
        arcOuterPaint.setShader(null);
        arcInnerPaint.setColor(Color.parseColor("#7DD3FC"));
        arcMidPaint.setColor(Color.parseColor("#1D7AFC"));
        arcOuterPaint.setColor(Color.parseColor("#003D99"));

        binduPaint.setShader(null);
        binduPaint.setColor(Color.parseColor("#38BDF8"));

        // The eye and the wordmark sit side by side, the same lockup as final_logo.
        float wordScale = 0.245f * stageScale;
        float wordOriginX = toStageX(555f);
        float wordOriginY = toStageY(575f);

        tempMatrix.reset();
        tempMatrix.postScale(wordScale, -wordScale);
        tempMatrix.postTranslate(wordOriginX, wordOriginY);

        rawHindiVak.transform(tempMatrix, scaledHindiVak);
        rawContinuousYam.transform(tempMatrix, scaledContinuousYam);

        yamPaint.setShader(null);
        hindiPaint.setShader(null);
        hindiPaint.clearShadowLayer();
        yamPaint.clearShadowLayer();

        wavePaint.setStrokeWidth(Math.max(1.5f, 2.5f * stageScale));
        subtitlePaint.setTextSize(14f * stageScale);
    }

    private float toStageX(float x) {
        return stageOffsetX + x * stageScale;
    }

    private float toStageY(float y) {
        return stageOffsetY + y * stageScale;
    }

    public void startStartupChoreography() {
        if (masterAnimator != null) {
            masterAnimator.cancel();
        }
        masterAnimator = ValueAnimator.ofFloat(0f, TOTAL_DURATION_MS / 1000f);
        masterAnimator.setDuration(TOTAL_DURATION_MS);
        masterAnimator.setInterpolator(null); // linear master clock; per-element spring curves applied in onDraw
        masterAnimator.addUpdateListener(anim -> {
            animSeconds = (float) anim.getAnimatedValue();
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
        if (animator != null && animator.isRunning()) animator.cancel();
        long fade = immediate ? 120L : DISSOLVE_MS;
        animate().alpha(0f).setDuration(fade).withEndAction(() -> {
            removeSelf();
            if (done != null) done.run();
        }).start();
    }

    private void removeSelf() {
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (masterAnimator != null) {
            masterAnimator.cancel();
            masterAnimator = null;
        }
        if (!dismissed) {
            running = false;
            endListener = null;
        }
    }

    private float phaseProgress(float startSec, float durationSec) {
        if (animSeconds <= startSec) return 0f;
        if (animSeconds >= startSec + durationSec) return 1f;
        return springOut.getInterpolation((animSeconds - startSec) / durationSec);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        rebuildStageGeometry(w, h);
        bgPaint.setAlpha(Math.round(255 * backdropFade));

        canvas.drawRect(0, 0, w, h, bgPaint);

        float lift = phaseProgress(1.55f, 0.70f);
        int layer = canvas.saveLayerAlpha(0, 0, w, h, Math.round(255 * iconFade));
        canvas.translate(0f, -h * 0.16f * lift);
        drawConcentricEyeWaveIcon(canvas);
        drawHybridWordmark(canvas);
        canvas.restoreToCount(layer);
    }

    private void drawConcentricEyeWaveIcon(@NonNull Canvas canvas) {
        float iconScale = 1.22f * stageScale;
        float iconOriginX = toStageX(275f);
        float iconOriginY = toStageY(490f);

        // Strokes draw in order. The pupil settles with them, without overshoot.
        float pInner = phaseProgress(0.00f, 0.55f);
        if (pInner > 0f && lenInner > 0f) {
            trimArcInner.reset();
            pmInner.getSegment(0f, lenInner * pInner, trimArcInner, true);
            arcInnerPaint.setAlpha(Math.round(255 * Math.min(1f, pInner * 2.5f)));
            canvas.drawPath(trimArcInner, arcInnerPaint);
        }

        float pMid = phaseProgress(0.12f, 0.60f);
        if (pMid > 0f && lenMid > 0f) {
            trimArcMid.reset();
            pmMid.getSegment(0f, lenMid * pMid, trimArcMid, true);
            arcMidPaint.setAlpha(Math.round(255 * Math.min(1f, pMid * 2.5f)));
            canvas.drawPath(trimArcMid, arcMidPaint);
        }

        float pOuter = phaseProgress(0.22f, 0.62f);
        if (pOuter > 0f && lenOuter > 0f) {
            trimArcOuter.reset();
            pmOuter.getSegment(0f, lenOuter * pOuter, trimArcOuter, true);
            arcOuterPaint.setAlpha(Math.round(255 * Math.min(1f, pOuter * 2.5f)));
            canvas.drawPath(trimArcOuter, arcOuterPaint);
        }

        float binduProg = phaseProgress(0.00f, 0.35f);
        if (binduProg > 0f) {
            float r = 24f * iconScale * binduProg;
            binduPaint.setAlpha(Math.round(255 * binduProg));
            canvas.drawCircle(iconOriginX, iconOriginY, r, binduPaint);
            glintPaint.setAlpha(Math.round(210 * binduProg));
            canvas.drawCircle(
                    iconOriginX + 7f * iconScale,
                    iconOriginY - 7f * iconScale,
                    5f * iconScale,
                    glintPaint
            );
        }
    }

    private void drawHybridWordmark(@NonNull Canvas canvas) {
        float reveal = phaseProgress(0.40f, 0.55f);
        if (reveal <= 0f) return;
        int alpha = Math.round(255 * reveal);
        hindiPaint.setAlpha(alpha);
        yamPaint.setAlpha(alpha);
        canvas.save();
        canvas.translate((1f - reveal) * -16f * stageScale, 0f);
        canvas.drawPath(scaledHindiVak, hindiPaint);
        canvas.drawPath(scaledContinuousYam, yamPaint);
        canvas.restore();
    }
}
