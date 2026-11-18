package com.demo.opencv;

import android.animation.ValueAnimator;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;

/**
 * Hardware/Canvas procedural drawable for the Vakyam × Bolna AI horizontal lockup.
 * Renders the concentric Eye-to-Soundwave mark, optical iris Bindu with radial stroma fibers,
 * 59-bar spoken "VAK-YAM" acoustic waveform texture, volumetric neon/ambient glows,
 * 3D cylindrical light-pipe highlights, and the hybrid Devanagari-Latin wordmark with
 * beveled edge glow and multi-stop gradients.
 *
 * Shares its exact coordinate system (1380x300 viewport) and rendering pipeline with
 * {@link VakyamStartupSplashView} so the startup animation settles onto the Home Screen
 * with zero visual seam.
 */
public final class VakyamLogoLockupDrawable extends Drawable {

    public static final float VIEWPORT_W = 1380f;
    public static final float VIEWPORT_H = 300f;

    // Settled lockup coordinates inside the 1380x300 viewport (mapped from 1600x1000 stage - (110, 390))
    public static final float LOCKUP_ICON_X = 165f;      // 275 - 110
    public static final float LOCKUP_ICON_Y = 100f;      // 490 - 390
    public static final float LOCKUP_ICON_SCALE = 1.22f;

    public static final float LOCKUP_WORD_X = 445f;      // 555 - 110
    public static final float LOCKUP_WORD_Y = 185f;      // 575 - 390
    public static final float LOCKUP_WORD_SCALE = 0.245f;

    public static final float LOCKUP_WAVE_START_X = 422f; // 532 - 110
    public static final float LOCKUP_WAVE_STEP_X = 16f;
    public static final float LOCKUP_WAVE_CENTER_Y = 115f; // 505 - 390
    public static final float LOCKUP_WAVE_AMP_SCALE = 0.88f;

    // Concentric Eye-to-Soundwave icon paths (in icon local space centered at Bindu 0,0)
    public static final String PATH_ARC_INNER =
            "M 36.77 -36.77 A 52 52 0 1 0 36.77 36.77 A 112 112 0 0 1 115.97 3.97 L 196.0 3.97";
    public static final String PATH_ARC_MID =
            "M -21.22 -79.21 A 82 82 0 1 0 57.98 57.98 A 82 82 0 0 1 115.97 33.97 L 196.0 33.97";
    public static final String PATH_ARC_OUTER =
            "M -108.18 -29.00 A 112 112 0 0 0 79.20 79.20 A 52 52 0 0 1 115.97 63.97 L 196.0 63.97";

    // Option A (Baloo 2 Bold) Hindi "वाक्‍" path in font UPM space
    public static final String PATH_HINDI_VAK =
            "M382.9925537109375 236.487548828125 432.8880615234375 167.960205078125Q415.18408203125 141.8482666015625 391.8880615234375 119.88433837890625Q368.592041015625 97.92041015625 334.74005126953125 85.16046142578125Q300.8880615234375 72.4005126953125 251.960205078125 72.4005126953125Q191.328369140625 72.4005126953125 142.2164306640625 95.06842041015625Q93.1044921875 117.736328125 64.45648193359375 161.2562255859375Q35.8084716796875 204.776123046875 35.8084716796875 266.4801025390625Q35.8084716796875 324.7039794921875 61.3084716796875 367.0198974609375Q86.8084716796875 409.3358154296875 132.27239990234375 432.2437744140625Q177.736328125 455.1517333984375 236.776123046875 455.1517333984375Q287.3681640625 455.1517333984375 312.83209228515625 435.81591796875Q338.2960205078125 416.4801025390625 338.2960205078125 384.8084716796875Q338.2960205078125 371.880615234375 334.3880615234375 359.10076904296875Q330.4801025390625 346.3209228515625 324.0721435546875 337.5050048828125Q314.7039794921875 340.39306640625 301.39178466796875 343.04107666015625Q288.07958984375 345.6890869140625 272.487548828125 345.6890869140625Q224.791015625 345.6890869140625 200.88677978515625 322.9527587890625Q176.9825439453125 300.2164306640625 176.9825439453125 263.4801025390625Q176.9825439453125 225.263671875 203.6268310546875 203.56341552734375Q230.2711181640625 181.8631591796875 274.1517333984375 181.8631591796875Q312.8880615234375 181.8631591796875 340.38433837890625 198.17535400390625Q367.880615234375 214.487548828125 382.9925537109375 236.487548828125ZM459.5994873046875 516.801025390625H3.5198974609375Q-18.223876953125 516.801025390625 -27.3358154296875 529.932861328125Q-36.44775390625 543.064697265625 -36.44775390625 568.6243896484375Q-36.44775390625 578.8482666015625 -33.68780517578125 593.7400512695312Q-30.9278564453125 608.6318359375 -27.5198974609375 617.039794921875H429.263671875Q469.2313232421875 617.039794921875 469.2313232421875 566.6243896484375Q469.2313232421875 555.696533203125 466.47137451171875 540.6007690429688Q463.71142578125 525.5050048828125 459.5994873046875 516.801025390625ZM381.28857421875 563.776123046875H517.7586669921875V-2.0721435546875Q508.23876953125 -5.18408203125 493.34698486328125 -8.092041015625Q478.4552001953125 -11.0 459.1915283203125 -11.0Q414.960205078125 -11.0 398.1243896484375 3.8358154296875Q381.28857421875 18.671630859375 381.28857421875 51.1591796875ZM613.6790771484375 516.801025390625H313.9278564453125Q292.18408203125 516.801025390625 283.0721435546875 529.932861328125Q273.960205078125 543.064697265625 273.960205078125 568.6243896484375Q273.960205078125 578.8482666015625 276.72015380859375 593.7400512695312Q279.4801025390625 608.6318359375 282.8880615234375 617.039794921875H583.34326171875Q623.3109130859375 617.039794921875 623.3109130859375 566.6243896484375Q623.3109130859375 555.696533203125 620.5509643554688 540.6007690429688Q617.791015625 525.5050048828125 613.6790771484375 516.801025390625Z M664.4005126953125 563.776123046875H800.87060546875V-2.0721435546875Q791.3507080078125 -5.18408203125 776.4589233398438 -8.092041015625Q761.567138671875 -11.0 742.303466796875 -11.0Q698.0721435546875 -11.0 681.236328125 3.8358154296875Q664.4005126953125 18.671630859375 664.4005126953125 51.1591796875ZM896.791015625 516.801025390625H597.039794921875Q575.2960205078125 516.801025390625 566.18408203125 529.932861328125Q557.0721435546875 543.064697265625 557.0721435546875 568.6243896484375Q557.0721435546875 578.8482666015625 559.8320922851562 593.7400512695312Q562.592041015625 608.6318359375 566.0 617.039794921875H866.4552001953125Q906.4228515625 617.039794921875 906.4228515625 566.6243896484375Q906.4228515625 555.696533203125 903.6629028320312 540.6007690429688Q900.9029541015625 525.5050048828125 896.791015625 516.801025390625Z M1237.55224609375 246.5994873046875 1279.7437744140625 175.3681640625Q1267.5198974609375 149.92041015625 1245.0559692382812 126.4005126953125Q1222.592041015625 102.880615234375 1187.276123046875 88.6766357421875Q1151.960205078125 74.47265625 1100.736328125 74.47265625Q1050.6243896484375 74.47265625 1006.7164306640625 96.5845947265625Q962.8084716796875 118.696533203125 935.8084716796875 161.7164306640625Q908.8084716796875 204.736328125 908.8084716796875 267.960205078125Q908.8084716796875 327.0 934.2164306640625 367.81591796875Q959.6243896484375 408.6318359375 1000.328369140625 429.48382568359375Q1041.0323486328125 450.3358154296875 1086.92041015625 450.3358154296875Q1135.144287109375 450.3358154296875 1158.2201538085938 431.85198974609375Q1181.2960205078125 413.3681640625 1181.2960205078125 382.696533203125Q1181.2960205078125 369.1766357421875 1177.092041015625 356.69281005859375Q1172.8880615234375 344.208984375 1166.4801025390625 335.39306640625Q1159.1119384765625 338.2811279296875 1150.9278564453125 339.72515869140625Q1142.7437744140625 341.169189453125 1129.5596923828125 341.169189453125Q1095.97509765625 341.169189453125 1072.9788208007812 321.3209228515625Q1049.9825439453125 301.47265625 1049.9825439453125 263.960205078125Q1049.9825439453125 227.6318359375 1074.0347900390625 205.7835693359375Q1098.0870361328125 183.935302734375 1136.8955078125 183.935302734375Q1165.6318359375 183.935302734375 1186.0 193.619384765625Q1206.3681640625 203.303466796875 1219.1082153320312 217.6915283203125Q1231.8482666015625 232.07958984375 1237.55224609375 246.5994873046875Z M1438.3 516.80H876.52Q854.78 516.80 845.66 529.93Q836.55 543.06 836.55 568.62Q836.55 578.85 839.31 593.74Q842.07 608.63 845.48 617.04H1408Q1448.0 617.04 1448.0 566.62Q1448.0 555.70 1445.2 540.60Q1442.4 525.51 1438.3 516.80Z M1220.9925537109375 563.776123046875H1357.462646484375V-2.0721435546875Q1347.9427490234375 -5.18408203125 1333.0509643554688 -8.092041015625Q1318.1591796875 -11.0 1298.8955078125 -11.0Q1254.6641845703125 -11.0 1237.828369140625 3.8358154296875Q1220.9925537109375 18.671630859375 1220.9925537109375 51.1591796875Z";

    // Option A (Baloo 2 Bold) Continuous half-ka arch into "yam" path in font UPM space
    public static final String PATH_CONTINUOUS_YAM =
            "M 1308.5 364.5 Q 1365.0 448.0 1465.0 448.0 Q 1622.0 448.0 1672.0 315.0 L 1730.2 167.9 H 1735.2 Q 1757.0 223.8 1779.1 295.4 Q 1801.2 367.0 1820.9 443.4 Q 1840.5 519.8 1853.6 590.1 Q 1871.1 599.1 1890.0 604.5 Q 1909.0 609.8 1930.3 609.8 Q 1967.3 609.8 1994.2 593.5 Q 2021.1 577.1 2021.1 538.3 Q 2021.1 504.3 2010.7 453.6 Q 2000.4 402.8 1982.4 343.2 Q 1964.3 283.7 1941.0 221.4 Q 1917.6 159.2 1891.3 101.2 Q 1865.1 43.2 1838.6 -3.4 Q 1772.4 -120.0 1716.2 -178.1 Q 1660.0 -236.2 1605.1 -236.2 Q 1561.5 -236.2 1533.2 -209.8 Q 1504.8 -183.4 1499.3 -142.4 Q 1525.9 -119.6 1554.9 -89.5 Q 1584.0 -59.4 1607.0 -28.0 Q 1662.0 18.0 1642.0 62.0 L 1548.0 265.0 Q 1515.0 336.0 1445.0 336.0 Q 1390.0 336.0 1352.2 295.6 Z M2352.091328125 114.09571875Q2382.54316796875 114.09571875 2410.713203125 120.31088671875Q2438.8832382812498 126.5260546875 2452.10210546875 134.752921875V258.60610546875L2343.03555859375 248.5320703125Q2299.22515234375 245.297203125 2274.1751171875 229.49230078125Q2249.12508203125 213.6873984375 2249.12508203125 182.8164609375Q2249.12508203125 151.57608984375 2273.64115234375 132.83590429687501Q2298.15722265625 114.09571875 2352.091328125 114.09571875ZM2344.69336328125 615.6427265625Q2472.5978242187502 615.6427265625 2548.9850371093753 562.138611328125Q2625.37225 508.63449609375 2625.37225 395.01683203125V110.6621953125Q2625.37225 79.6919296875 2609.4928515624997 60.947097656249994Q2593.613453125 42.202265625 2569.76175390625 27.9651328125Q2532.78122265625 6.469734375 2477.58982421875 -6.379699218750001Q2422.39842578125 -19.2291328125 2352.091328125 -19.2291328125Q2225.11509765625 -19.2291328125 2150.30030078125 30.021849609375003Q2075.48550390625 79.27283203125 2075.48550390625 177.17562890625Q2075.48550390625 261.80989453125 2128.01637109375 307.062310546875Q2180.54723828125 352.3147265625 2283.67176953125 362.807859375L2451.2235390625 380.279859375V396.77396484375Q2451.2235390625 440.7240703125 2417.737087890625 460.203123046875Q2384.25063671875 479.68217578125 2323.2383359375 479.68217578125Q2275.5846015625 479.68217578125 2229.66316796875 468.22044140625Q2183.741734375 456.75870703125 2147.549734375 440.67440625Q2133.17290234375 451.1675390625 2122.864486328125 470.93063671875Q2112.5560703125 490.693734375 2112.5560703125 511.9593984375Q2112.5560703125 563.735859375 2168.07653125 586.4792578125Q2203.5296640625 601.31555859375 2251.3479296875003 608.479142578125Q2299.1661953125 615.6427265625 2344.69336328125 615.6427265625Z M3301.817984375 411.6599296875V269.8970625H3122.9070078125V389.23630078125Q3122.9070078125 433.6955390625 3097.00323828125 454.053158203125Q3071.09946875 474.41077734375 3031.7719296875002 474.41077734375Q3003.6267265625 474.41077734375 2980.6132226562504 465.884326171875Q2957.59971875 457.357875 2942.30394921875 448.16240625V269.8970625H2763.39297265625V465.13456640625Q2763.39297265625 496.24453125 2776.636671875 516.35223046875Q2789.88037109375 536.4599296875 2815.2098046875 553.56249609375Q2855.05576953125 580.9284609375 2914.7548671875 598.28559375Q2974.45396484375 615.6427265625 3038.291328125 615.6427265625Q3098.4250625 615.6427265625 3150.611328125 597.17729296875Q3202.79759375 578.711859375 3240.56665625 540.62302734375Q3249.8117890625 532.2564609375 3258.757337890625 524.259328125Q3267.70288671875 516.2621953125 3272.6948867187502 506.2781953125Q3284.94515234375 486.90936328125 3293.381568359375 462.318796875Q3301.817984375 437.72823046875 3301.817984375 411.6599296875ZM3661.33201953125 395.1068671875V269.8970625H3482.42104296875V389.23630078125Q3482.42104296875 433.6955390625 3458.01983984375 454.053158203125Q3433.61863671875 474.41077734375 3393.41253125 474.41077734375Q3363.7895937499998 474.41077734375 3336.847373046875 462.4647421875Q3309.90515234375 450.51870703125 3290.6356484375 432.63690234375L3197.10709765625 537.527859375Q3237.4621953124997 569.09729296875 3290.3174785156248 592.370009765625Q3343.17276171875 615.6427265625 3418.471859375 615.6427265625Q3483.22816015625 615.6427265625 3538.674125 593.54816015625Q3594.12008984375 571.45359375 3627.7260546875 522.941478515625Q3661.33201953125 474.42936328125 3661.33201953125 395.1068671875ZM2763.39297265625 327.2553984375H2942.30394921875V1.61743359375Q2930.79255078125 -1.7571328125 2909.0876035156252 -5.316416015625Q2887.38265625 -8.87569921875 2861.863859375 -8.87569921875Q2811.056 -8.87569921875 2787.224486328125 9.200115234375Q2763.39297265625 27.2759296875 2763.39297265625 74.70922265625ZM3122.9070078125 327.2553984375H3301.817984375V1.61743359375Q3290.3065859375 -1.7571328125 3268.4169218750003 -5.316416015625Q3246.5272578125 -8.87569921875 3221.37789453125 -8.87569921875Q3170.2006015625 -8.87569921875 3146.5538046875 9.200115234375Q3122.9070078125 27.2759296875 3122.9070078125 74.70922265625ZM3482.42104296875 327.2553984375H3661.33201953125V1.61743359375Q3649.82062109375 -1.7571328125 3627.93095703125 -5.316416015625Q3606.04129296875 -8.87569921875 3580.8919296875 -8.87569921875Q3529.7146367187497 -8.87569921875 3506.06783984375 9.200115234375Q3482.42104296875 27.2759296875 3482.42104296875 74.70922265625Z";

    // Authentic 59-bar spoken "VAK-YAM" acoustic waveform half-heights (from final_logo SVG)
    public static final float[] WAVE_HALF_HEIGHTS = new float[]{
            8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.8f,
            15.1f, 26.4f, 39.7f, 48.5f, 52.7f, 61.8f, 83.5f, 108.6f, 117.5f, 104.7f,
            87.1f, 82.1f, 85.9f, 81.4f, 61.0f, 33.4f, 9.4f, 8.0f, 8.0f, 8.0f,
            8.0f, 11.8f, 29.1f, 48.8f, 72.3f, 88.0f, 87.9f, 80.5f, 82.5f, 96.5f,
            106.1f, 96.9f, 74.1f, 54.9f, 47.3f, 44.3f, 37.1f, 25.5f, 15.1f, 9.2f,
            8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f, 8.0f
    };

    public static final float[] WAVE_OPACITIES = new float[]{
            0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.072f, 0.079f,
            0.09f, 0.104f, 0.122f, 0.144f, 0.168f, 0.193f, 0.216f, 0.235f, 0.246f, 0.25f,
            0.245f, 0.232f, 0.212f, 0.188f, 0.159f, 0.124f, 0.08f, 0.07f, 0.07f, 0.07f,
            0.07f, 0.084f, 0.123f, 0.153f, 0.178f, 0.198f, 0.216f, 0.228f, 0.235f, 0.235f,
            0.228f, 0.216f, 0.198f, 0.178f, 0.157f, 0.137f, 0.118f, 0.102f, 0.09f, 0.08f,
            0.073f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f, 0.07f
    };

    private final Path rawArcInner;
    private final Path rawArcMid;
    private final Path rawArcOuter;
    private final Path rawHindiVak;
    private final Path rawContinuousYam;

    private final Path scaledArcInner = new Path();
    private final Path scaledArcMid = new Path();
    private final Path scaledArcOuter = new Path();
    private final Path scaledHindiVak = new Path();
    private final Path scaledContinuousYam = new Path();
    private final Matrix tempMatrix = new Matrix();

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waveGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint arcGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcMidPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcSpecularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint binduBloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binduSpherePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binduFiberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binduRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint binduPupilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint wordShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordBevelVakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordBevelYamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hindiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yamPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wordSpecularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int drawableAlpha = 255;
    private float shimmerProgress = -1f; // -1 when idle; 0..1 during post-settle or tap pulse
    private ValueAnimator pulseAnimator;

    public VakyamLogoLockupDrawable() {
        rawArcInner = safeCreatePath(PATH_ARC_INNER);
        rawArcMid = safeCreatePath(PATH_ARC_MID);
        rawArcOuter = safeCreatePath(PATH_ARC_OUTER);
        rawHindiVak = safeCreatePath(PATH_HINDI_VAK);
        rawContinuousYam = safeCreatePath(PATH_CONTINUOUS_YAM);

        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        waveGlowPaint.setStyle(Paint.Style.STROKE);
        waveGlowPaint.setStrokeCap(Paint.Cap.ROUND);

        for (Paint p : new Paint[]{
                arcGlowPaint, arcShadowPaint, arcRimPaint,
                arcInnerPaint, arcMidPaint, arcOuterPaint, arcSpecularPaint
        }) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        binduFiberPaint.setStyle(Paint.Style.STROKE);
        binduFiberPaint.setStrokeCap(Paint.Cap.ROUND);
        binduRingPaint.setStyle(Paint.Style.STROKE);

        wordShadowPaint.setStyle(Paint.Style.FILL);
        wordBevelVakPaint.setStyle(Paint.Style.STROKE);
        wordBevelVakPaint.setStrokeJoin(Paint.Join.ROUND);
        wordBevelVakPaint.setStrokeCap(Paint.Cap.ROUND);
        wordBevelYamPaint.setStyle(Paint.Style.STROKE);
        wordBevelYamPaint.setStrokeJoin(Paint.Join.ROUND);
        wordBevelYamPaint.setStrokeCap(Paint.Cap.ROUND);
        hindiPaint.setStyle(Paint.Style.FILL);
        yamPaint.setStyle(Paint.Style.FILL);
        wordSpecularPaint.setStyle(Paint.Style.FILL);
    }

    public static Path safeCreatePath(String pathData) {
        Path p = PathParser.createPathFromPathData(pathData);
        return p != null ? p : new Path();
    }

    /**
     * Triggers a finite 1.15s luminous sheen & acoustic ripple across the settled logo.
     */
    public void playArrivalPulse() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
        }
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f);
        pulseAnimator.setDuration(1150L);
        pulseAnimator.setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f));
        pulseAnimator.addUpdateListener(anim -> {
            shimmerProgress = (float) anim.getAnimatedValue();
            invalidateSelf();
        });
        pulseAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                shimmerProgress = -1f;
                invalidateSelf();
            }
        });
        pulseAnimator.start();
    }

    @Override
    public int getIntrinsicWidth() {
        return Math.round(VIEWPORT_W);
    }

    @Override
    public int getIntrinsicHeight() {
        return Math.round(VIEWPORT_H);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty() || drawableAlpha <= 0) return;

        float bw = b.width();
        float bh = b.height();
        float s = Math.min(bw / VIEWPORT_W, bh / VIEWPORT_H);
        float ox = b.left + (bw - VIEWPORT_W * s) * 0.5f;
        float oy = b.top + (bh - VIEWPORT_H * s) * 0.5f;

        float iconX = ox + LOCKUP_ICON_X * s;
        float iconY = oy + LOCKUP_ICON_Y * s;
        float iconScale = LOCKUP_ICON_SCALE * s;

        float wordX = ox + LOCKUP_WORD_X * s;
        float wordY = oy + LOCKUP_WORD_Y * s;
        float wordScale = LOCKUP_WORD_SCALE * s;

        float waveStartX = ox + LOCKUP_WAVE_START_X * s;
        float waveStepX = LOCKUP_WAVE_STEP_X * s;
        float waveCenterY = oy + LOCKUP_WAVE_CENTER_Y * s;
        float waveAmpScale = LOCKUP_WAVE_AMP_SCALE * s;

        float masterAlpha = drawableAlpha / 255f;

        // 1. Ambient Volumetric Glow behind Icon & Wordmark
        drawSettledAmbientAura(canvas, iconX, iconY, iconScale, wordX, wordY, wordScale, 0f, masterAlpha);

        // 2. 59-Bar Spoken "VAK-YAM" Acoustic Waveform Texture
        drawAcousticWaveform(
                canvas,
                waveStartX,
                waveStepX,
                waveCenterY,
                waveAmpScale,
                s,
                1f,
                0f,
                shimmerProgress,
                masterAlpha
        );

        // 3. 4-Pass Sculpted Eye-to-Soundwave Arcs + 5-Layer Optical Iris Bindu
        tempMatrix.reset();
        tempMatrix.postScale(iconScale, iconScale);
        tempMatrix.postTranslate(iconX, iconY);
        rawArcInner.transform(tempMatrix, scaledArcInner);
        rawArcMid.transform(tempMatrix, scaledArcMid);
        rawArcOuter.transform(tempMatrix, scaledArcOuter);

        drawTexturedEyeMark(
                canvas,
                scaledArcInner,
                scaledArcMid,
                scaledArcOuter,
                iconX,
                iconY,
                iconScale,
                0f,
                shimmerProgress,
                masterAlpha,
                0f
        );

        // 4. Sculpted Hybrid Devanagari + Latin Wordmark with Bevel Edge Glow & Gradients
        tempMatrix.reset();
        tempMatrix.postScale(wordScale, -wordScale);
        tempMatrix.postTranslate(wordX, wordY);
        rawHindiVak.transform(tempMatrix, scaledHindiVak);
        rawContinuousYam.transform(tempMatrix, scaledContinuousYam);

        drawTexturedWordmark(
                canvas,
                scaledHindiVak,
                scaledContinuousYam,
                wordX,
                wordY,
                wordScale,
                0f,
                shimmerProgress,
                masterAlpha
        );
    }

    /**
     * Draws the soft volumetric aura behind the Eye Mark and Wordmark.
     * {@code darkThemeMix}: 1.0 during deep cosmic opening stage, 0.0 when settled on Warm Ivory (#EAD9BC).
     */
    public void drawSettledAmbientAura(
            @NonNull Canvas canvas,
            float iconX,
            float iconY,
            float iconScale,
            float wordX,
            float wordY,
            float wordScale,
            float darkThemeMix,
            float alphaFactor
    ) {
        if (alphaFactor <= 0.001f) return;

        // Eye Mark radial bioluminescent halo
        float eyeGlowR = Math.max(12f, 185f * iconScale);
        float eyeGlowCx = iconX + 34f * iconScale;
        float eyeGlowCy = iconY + 12f * iconScale;

        int eyeCoreColor = ColorUtils.blendARGB(0x381D7AFC, 0x660066FF, darkThemeMix);
        int eyeMidColor = ColorUtils.blendARGB(0x1838BDF8, 0x2E0044CC, darkThemeMix);
        auraPaint.setShader(new RadialGradient(
                eyeGlowCx, eyeGlowCy, eyeGlowR,
                new int[]{
                        scaleAlpha(eyeCoreColor, alphaFactor),
                        scaleAlpha(eyeMidColor, alphaFactor),
                        0x00000000
                },
                new float[]{0f, 0.56f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(eyeGlowCx, eyeGlowCy, eyeGlowR, auraPaint);

        // Wordmark elliptical cyan-sapphire aura (centered under the continuous ka->yam arch)
        float wordGlowRx = Math.max(20f, 2100f * wordScale);
        float wordGlowRy = Math.max(10f, 560f * wordScale);
        float wordGlowCx = wordX + 1950f * wordScale;
        float wordGlowCy = wordY - 260f * wordScale;

        int wordCoreColor = ColorUtils.blendARGB(0x281D7AFC, 0x4C0066FF, darkThemeMix);
        int wordMidColor = ColorUtils.blendARGB(0x1038BDF8, 0x220044CC, darkThemeMix);
        auraPaint.setShader(new RadialGradient(
                0f, 0f, 1f,
                new int[]{
                        scaleAlpha(wordCoreColor, alphaFactor),
                        scaleAlpha(wordMidColor, alphaFactor),
                        0x00000000
                },
                new float[]{0f, 0.6f, 1f},
                Shader.TileMode.CLAMP
        ));
        tempMatrix.reset();
        tempMatrix.postScale(wordGlowRx, wordGlowRy);
        tempMatrix.postTranslate(wordGlowCx, wordGlowCy);
        auraPaint.getShader().setLocalMatrix(tempMatrix);
        canvas.save();
        canvas.translate(wordGlowCx, wordGlowCy);
        canvas.scale(wordGlowRx, wordGlowRy);
        canvas.drawCircle(0f, 0f, 1f, auraPaint);
        canvas.restore();
    }

    /**
     * Draws the 59-bar spoken "VAK-YAM" acoustic waveform texture.
     */
    public void drawAcousticWaveform(
            @NonNull Canvas canvas,
            float startX,
            float stepX,
            float centerY,
            float ampScale,
            float strokeScale,
            float revealProgress,
            float liveOscillationPhase,
            float shimmerPos,
            float alphaFactor
    ) {
        if (revealProgress <= 0.001f || alphaFactor <= 0.001f) return;

        float strokeW = Math.max(1.4f, 2.5f * strokeScale);
        wavePaint.setStrokeWidth(strokeW);
        waveGlowPaint.setStrokeWidth(strokeW * 2.6f);

        int count = WAVE_HALF_HEIGHTS.length;
        float centerIdx = (count - 1) * 0.5f;

        for (int i = 0; i < count; i++) {
            float distFromCenter = Math.abs(i - centerIdx) / centerIdx;
            float barDelay = distFromCenter * 0.42f;
            float localProg = clamp01((revealProgress - barDelay) / (1f - barDelay));
            if (localProg <= 0f) continue;

            float baseHalfH = WAVE_HALF_HEIGHTS[i] * ampScale;
            // Harmonic standing wave during opening + subtle shimmer boost on arrival
            float liveMod = 1f;
            if (liveOscillationPhase > 0f) {
                float harmonic = (float) Math.sin(i * 0.42f - liveOscillationPhase * 11.5f);
                float envelopeWeight = Math.min(1f, WAVE_HALF_HEIGHTS[i] / 60f);
                liveMod += 0.28f * harmonic * envelopeWeight * Math.min(1f, liveOscillationPhase);
            }
            float shimmerBoost = 0f;
            if (shimmerPos >= 0f && shimmerPos <= 1f) {
                float normX = i / (float) (count - 1);
                float d = Math.abs(normX - shimmerPos);
                if (d < 0.22f) {
                    shimmerBoost = (1f - d / 0.22f) * 0.35f;
                }
            }

            float halfH = Math.max(2f * strokeScale, baseHalfH * localProg * (liveMod + shimmerBoost));
            float x = startX + i * stepX;

            float op = WAVE_OPACITIES[i] * (1f + shimmerBoost * 1.4f) * alphaFactor * Math.min(1f, localProg * 1.4f);
            int barAlpha = clamp255(Math.round(255f * op));
            if (barAlpha <= 1) continue;

            // Color shifts from cyan (#38BDF8) at tips to royal blue (#1D7AFC) at center
            int barColor = ColorUtils.blendARGB(0xFF1D7AFC, 0xFF38BDF8, Math.min(1f, WAVE_HALF_HEIGHTS[i] / 110f));
            wavePaint.setColor(barColor);
            wavePaint.setAlpha(barAlpha);

            if (WAVE_HALF_HEIGHTS[i] > 45f && op > 0.12f) {
                waveGlowPaint.setColor(0xFF38BDF8);
                waveGlowPaint.setAlpha(clamp255(Math.round(barAlpha * 0.38f)));
                canvas.drawLine(x, centerY - halfH, x, centerY + halfH, waveGlowPaint);
            }
            canvas.drawLine(x, centerY - halfH, x, centerY + halfH, wavePaint);
        }
    }

    /**
     * Renders the 4-pass sculpted Eye-to-Soundwave arcs and the 5-layer optical iris Bindu.
     */
    public void drawTexturedEyeMark(
            @NonNull Canvas canvas,
            @NonNull Path pathInner,
            @NonNull Path pathMid,
            @NonNull Path pathOuter,
            float iconX,
            float iconY,
            float iconScale,
            float darkThemeMix,
            float shimmerPos,
            float alphaFactor,
            float irisRotationDeg
    ) {
        if (alphaFactor <= 0.001f || iconScale <= 0.0001f) return;

        float strokeW = 18f * iconScale;

        // --- PASS 1: Volumetric Outer Neon Glow ---
        float glowBlur = Math.max(1.5f, 13f * iconScale);
        arcGlowPaint.setMaskFilter(new BlurMaskFilter(glowBlur, BlurMaskFilter.Blur.NORMAL));
        arcGlowPaint.setStrokeWidth(strokeW * 1.75f);

        float glowIntensity = (0.34f + 0.28f * darkThemeMix) * alphaFactor;
        arcGlowPaint.setShader(null);

        arcGlowPaint.setColor(scaleAlpha(0xFF38BDF8, glowIntensity * 0.95f));
        canvas.drawPath(pathInner, arcGlowPaint);

        arcGlowPaint.setColor(scaleAlpha(0xFF1D7AFC, glowIntensity));
        canvas.drawPath(pathMid, arcGlowPaint);

        arcGlowPaint.setColor(scaleAlpha(0xFF0052CC, glowIntensity * 0.9f));
        canvas.drawPath(pathOuter, arcGlowPaint);

        // --- PASS 2: Crisp Elevation Contact Shadow ---
        float shadowBlur = Math.max(1f, 6.5f * iconScale);
        arcShadowPaint.setMaskFilter(new BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL));
        arcShadowPaint.setStrokeWidth(strokeW * 1.04f);
        arcShadowPaint.setColor(scaleAlpha(0x42002266, alphaFactor));
        canvas.save();
        canvas.translate(0f, 5.5f * iconScale);
        canvas.drawPath(pathInner, arcShadowPaint);
        canvas.drawPath(pathMid, arcShadowPaint);
        canvas.drawPath(pathOuter, arcShadowPaint);
        canvas.restore();

        // Subtle sapphire definition rim around the brightest inner arc on light ivory backgrounds
        if (darkThemeMix < 0.85f) {
            arcRimPaint.setStrokeWidth(strokeW + Math.max(1.2f, 2.4f * iconScale));
            arcRimPaint.setColor(scaleAlpha(0x360044AA, (1f - darkThemeMix) * alphaFactor));
            canvas.drawPath(pathInner, arcRimPaint);
        }

        // --- PASS 3: Primary Multi-Stop Gradient Bodies ---
        arcInnerPaint.setStrokeWidth(strokeW);
        arcMidPaint.setStrokeWidth(strokeW);
        arcOuterPaint.setStrokeWidth(strokeW);

        int innerStart = ColorUtils.blendARGB(0xFFE0F2FE, 0xFFFFFFFF, darkThemeMix);
        int innerMid = ColorUtils.blendARGB(0xFF7DD3FC, 0xFFE0F2FE, darkThemeMix);
        int innerEnd = ColorUtils.blendARGB(0xFF0EA5E9, 0xFF38BDF8, darkThemeMix);
        arcInnerPaint.setShader(new LinearGradient(
                iconX - 52f * iconScale, iconY - 36f * iconScale,
                iconX + 196f * iconScale, iconY + 12f * iconScale,
                new int[]{
                        scaleAlpha(innerStart, alphaFactor),
                        scaleAlpha(innerMid, alphaFactor),
                        scaleAlpha(innerEnd, alphaFactor)
                },
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP
        ));

        arcMidPaint.setShader(new LinearGradient(
                iconX - 82f * iconScale, iconY - 70f * iconScale,
                iconX + 196f * iconScale, iconY + 42f * iconScale,
                new int[]{
                        scaleAlpha(0xFF7DD3FC, alphaFactor),
                        scaleAlpha(0xFF38BDF8, alphaFactor),
                        scaleAlpha(0xFF1D7AFC, alphaFactor),
                        scaleAlpha(0xFF0052CC, alphaFactor)
                },
                new float[]{0f, 0.28f, 0.68f, 1f},
                Shader.TileMode.CLAMP
        ));

        arcOuterPaint.setShader(new LinearGradient(
                iconX - 112f * iconScale, iconY - 25f * iconScale,
                iconX + 196f * iconScale, iconY + 75f * iconScale,
                new int[]{
                        scaleAlpha(0xFF1D7AFC, alphaFactor),
                        scaleAlpha(0xFF0066FF, alphaFactor),
                        scaleAlpha(0xFF003D99, alphaFactor),
                        scaleAlpha(0xFF002266, alphaFactor)
                },
                new float[]{0f, 0.38f, 0.78f, 1f},
                Shader.TileMode.CLAMP
        ));

        canvas.drawPath(pathInner, arcInnerPaint);
        canvas.drawPath(pathMid, arcMidPaint);
        canvas.drawPath(pathOuter, arcOuterPaint);

        // --- PASS 4: 3D Cylindrical Glass-Tube Specular Core Filament ---
        arcSpecularPaint.setStrokeWidth(Math.max(1.2f, 3.6f * iconScale));
        float specBoost = (shimmerPos >= 0f && shimmerPos <= 1f)
                ? 0.25f * (float) Math.sin(shimmerPos * Math.PI)
                : 0f;
        float specAlpha = Math.min(1f, (0.62f + specBoost) * alphaFactor);
        arcSpecularPaint.setShader(new LinearGradient(
                iconX - 100f * iconScale, iconY - 80f * iconScale,
                iconX + 196f * iconScale, iconY + 60f * iconScale,
                new int[]{
                        scaleAlpha(0xFFFFFFFF, specAlpha),
                        scaleAlpha(0xB3E0F2FE, specAlpha),
                        scaleAlpha(0x407DD3FC, specAlpha)
                },
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.save();
        canvas.translate(-0.8f * iconScale, -2.1f * iconScale);
        canvas.drawPath(pathInner, arcSpecularPaint);
        canvas.drawPath(pathMid, arcSpecularPaint);
        canvas.drawPath(pathOuter, arcSpecularPaint);
        canvas.restore();

        // --- 5-LAYER OPTICAL IRIS BINDU ---
        drawOpticalBindu(canvas, iconX, iconY, iconScale, alphaFactor, irisRotationDeg);
    }

    /**
     * Draws the 5-layer optical iris Bindu with radial stroma fibers, limbal rings,
     * 3D sphere shading, and dual specular catchlights.
     */
    public void drawOpticalBindu(
            @NonNull Canvas canvas,
            float cx,
            float cy,
            float iconScale,
            float binduProgress,
            float irisRotationDeg
    ) {
        if (binduProgress <= 0.001f || iconScale <= 0.0001f) return;

        float r = 24f * iconScale * binduProgress;
        if (r <= 0.5f) return;

        float alphaFactor = clamp01(binduProgress);

        // Layer 1: Outer Bioluminescent Iris Bloom
        float bloomR = r * 1.85f;
        binduBloomPaint.setShader(new RadialGradient(
                cx, cy, bloomR,
                new int[]{
                        scaleAlpha(0x7838BDF8, alphaFactor),
                        scaleAlpha(0x2E0066FF, alphaFactor),
                        0x00000000
                },
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, bloomR, binduBloomPaint);

        // Layer 2: 3D Sphere Radial Gradient Body
        float lightX = cx - r * 0.28f;
        float lightY = cy - r * 0.30f;
        float sphereGradR = r * 1.55f;
        binduSpherePaint.setShader(new RadialGradient(
                lightX, lightY, sphereGradR,
                new int[]{
                        scaleAlpha(0xFFFFFFFF, alphaFactor),
                        scaleAlpha(0xFFBAE6FD, alphaFactor),
                        scaleAlpha(0xFF38BDF8, alphaFactor),
                        scaleAlpha(0xFF0284C7, alphaFactor),
                        scaleAlpha(0xFF003D99, alphaFactor)
                },
                new float[]{0f, 0.20f, 0.50f, 0.78f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(cx, cy, r, binduSpherePaint);

        // Layer 3: Optical Iris Stroma Fibers & Concentric Collarette / Limbal Rings
        if (r > 4f) {
            canvas.save();
            canvas.rotate(irisRotationDeg, cx, cy);

            int fiberCount = 24;
            binduFiberPaint.setStrokeWidth(Math.max(0.8f, 1.15f * iconScale));
            for (int i = 0; i < fiberCount; i++) {
                double angle = (i * (360.0 / fiberCount)) * (Math.PI / 180.0);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                float rIn = r * ((i % 2 == 0) ? 0.26f : 0.36f);
                float rOut = r * ((i % 3 == 0) ? 0.88f : 0.78f);
                binduFiberPaint.setColor(scaleAlpha(
                        (i % 2 == 0) ? 0x52E0F2FE : 0x38002266,
                        alphaFactor
                ));
                canvas.drawLine(
                        cx + cos * rIn, cy + sin * rIn,
                        cx + cos * rOut, cy + sin * rOut,
                        binduFiberPaint
                );
            }
            canvas.restore();

            // Inner refractive collarette ring
            binduRingPaint.setStrokeWidth(Math.max(0.8f, 1.1f * iconScale));
            binduRingPaint.setColor(scaleAlpha(0x58E0F2FE, alphaFactor));
            canvas.drawCircle(cx, cy, r * 0.58f, binduRingPaint);

            // Outer sapphire limbal ring
            binduRingPaint.setStrokeWidth(Math.max(1f, 1.6f * iconScale));
            binduRingPaint.setColor(scaleAlpha(0x66002266, alphaFactor));
            canvas.drawCircle(cx, cy, r * 0.95f, binduRingPaint);

            // Subtle deep optical pupil aperture at center
            float pupilR = r * 0.30f;
            binduPupilPaint.setShader(new RadialGradient(
                    cx, cy, pupilR,
                    new int[]{
                            scaleAlpha(0x88001A4D, alphaFactor),
                            scaleAlpha(0x28003D99, alphaFactor),
                            0x00000000
                    },
                    new float[]{0f, 0.7f, 1f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(cx, cy, pupilR, binduPupilPaint);
        }

        // Layer 4 & 5: Primary & Counter Specular Catchlight Glints
        float glintX = cx + 7f * iconScale * binduProgress;
        float glintY = cy - 7f * iconScale * binduProgress;
        float glintR = 6.5f * iconScale * binduProgress;

        glintHaloPaint.setShader(new RadialGradient(
                glintX, glintY, glintR * 2.1f,
                new int[]{
                        scaleAlpha(0x99FFFFFF, alphaFactor),
                        scaleAlpha(0x28E0F2FE, alphaFactor),
                        0x00000000
                },
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(glintX, glintY, glintR * 2.1f, glintHaloPaint);

        glintPaint.setColor(scaleAlpha(0xF5FFFFFF, alphaFactor));
        canvas.drawCircle(glintX, glintY, glintR, glintPaint);

        // Secondary counter-refraction glint at bottom-left of iris
        float subGlintX = cx - 7.8f * iconScale * binduProgress;
        float subGlintY = cy + 8.2f * iconScale * binduProgress;
        float subGlintR = 2.3f * iconScale * binduProgress;
        glintPaint.setColor(scaleAlpha(0x9AE0F2FE, alphaFactor));
        canvas.drawCircle(subGlintX, subGlintY, subGlintR, glintPaint);
    }

    /**
     * Renders the sculpted Hybrid Devanagari + Latin Wordmark ("वाक्‍" + continuous "क्→yam")
     * with soft drop glow, beveled fillet edge rim, multi-stop gradients, and diagonal specular sheen.
     */
    public void drawTexturedWordmark(
            @NonNull Canvas canvas,
            @NonNull Path pathHindiVak,
            @NonNull Path pathContinuousYam,
            float wordX,
            float wordY,
            float wordScale,
            float darkThemeMix,
            float shimmerPos,
            float alphaFactor
    ) {
        if (alphaFactor <= 0.001f || wordScale <= 0.0001f) return;

        // 1. Soft Dimensional Drop Shadow / Outer Glow
        float shadowBlur = Math.max(1f, 22f * wordScale);
        wordShadowPaint.setMaskFilter(new BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL));
        canvas.save();
        canvas.translate(0f, 20f * wordScale);
        int vakShadowCol = ColorUtils.blendARGB(0x302C2419, 0x580044CC, darkThemeMix);
        wordShadowPaint.setColor(scaleAlpha(vakShadowCol, alphaFactor));
        canvas.drawPath(pathHindiVak, wordShadowPaint);

        int yamShadowCol = ColorUtils.blendARGB(0x420052CC, 0x680066FF, darkThemeMix);
        wordShadowPaint.setColor(scaleAlpha(yamShadowCol, alphaFactor));
        canvas.drawPath(pathContinuousYam, wordShadowPaint);
        canvas.restore();

        // 2. Fillet-Smooth Beveled Outer Rim (matches final_logo SVG stroke="#8EC4FF" / "#2F6BFF")
        float bevelStroke = Math.max(1f, 26f * wordScale);
        wordBevelVakPaint.setStrokeWidth(bevelStroke);
        wordBevelYamPaint.setStrokeWidth(bevelStroke);

        int vakBevelColor = ColorUtils.blendARGB(0x68FFF7E8, 0xB88EC4FF, darkThemeMix);
        wordBevelVakPaint.setColor(scaleAlpha(vakBevelColor, alphaFactor));
        canvas.drawPath(pathHindiVak, wordBevelVakPaint);

        int yamBevelColor = ColorUtils.blendARGB(0x5260A5FA, 0xA88EC4FF, darkThemeMix);
        wordBevelYamPaint.setColor(scaleAlpha(yamBevelColor, alphaFactor));
        canvas.drawPath(pathContinuousYam, wordBevelYamPaint);

        // 3. Multi-Stop Sculpted Gradient Fills
        // Wordmark vertical span in screen coords is [wordY - 620*wordScale .. wordY + 240*wordScale]
        float topY = wordY - 620f * wordScale;
        float botY = wordY + 180f * wordScale;

        int vakTop = ColorUtils.blendARGB(0xFF1A140C, 0xFFFFFFFF, darkThemeMix);
        int vakMid = ColorUtils.blendARGB(0xFF2C2419, 0xFFF1F5F9, darkThemeMix);
        int vakBot = ColorUtils.blendARGB(0xFF473928, 0xFFBAE6FD, darkThemeMix);
        hindiPaint.setShader(new LinearGradient(
                wordX, topY,
                wordX, botY,
                new int[]{
                        scaleAlpha(vakTop, alphaFactor),
                        scaleAlpha(vakMid, alphaFactor),
                        scaleAlpha(vakBot, alphaFactor)
                },
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
        ));

        int yamStart = ColorUtils.blendARGB(0xFF38BDF8, 0xFFFFFFFF, darkThemeMix * 0.85f);
        int yamC1 = ColorUtils.blendARGB(0xFF1D7AFC, 0xFF38BDF8, darkThemeMix);
        int yamC2 = ColorUtils.blendARGB(0xFF0055FF, 0xFF1D7AFC, darkThemeMix);
        int yamEnd = ColorUtils.blendARGB(0xFF003D99, 0xFF0052CC, darkThemeMix);
        yamPaint.setShader(new LinearGradient(
                wordX + 1320f * wordScale, wordY - 460f * wordScale,
                wordX + 3660f * wordScale, wordY - 120f * wordScale,
                new int[]{
                        scaleAlpha(yamStart, alphaFactor),
                        scaleAlpha(yamC1, alphaFactor),
                        scaleAlpha(yamC2, alphaFactor),
                        scaleAlpha(yamEnd, alphaFactor)
                },
                new float[]{0f, 0.22f, 0.64f, 1f},
                Shader.TileMode.CLAMP
        ));

        canvas.drawPath(pathHindiVak, hindiPaint);
        canvas.drawPath(pathContinuousYam, yamPaint);

        // 4. Top-Lit Satin Luster & Animated Diagonal Specular Sheen Sweep
        if (shimmerPos >= 0f && shimmerPos <= 1f) {
            float totalW = 3750f * wordScale;
            float bandCenter = wordX - 200f * wordScale + (totalW + 400f * wordScale) * shimmerPos;
            float bandHalfW = 380f * wordScale;
            wordSpecularPaint.setShader(new LinearGradient(
                    bandCenter - bandHalfW, topY,
                    bandCenter + bandHalfW, botY,
                    new int[]{
                            0x00FFFFFF,
                            scaleAlpha(0x78FFFFFF, alphaFactor),
                            scaleAlpha(0xB8E0F2FE, alphaFactor),
                            scaleAlpha(0x78FFFFFF, alphaFactor),
                            0x00FFFFFF
                    },
                    new float[]{0f, 0.35f, 0.5f, 0.65f, 1f},
                    Shader.TileMode.CLAMP
            ));
            canvas.drawPath(pathHindiVak, wordSpecularPaint);
            canvas.drawPath(pathContinuousYam, wordSpecularPaint);
        }
    }

    public static int scaleAlpha(int color, float factor) {
        int a = Color.alpha(color);
        int na = clamp255(Math.round(a * clamp01(factor)));
        return (color & 0x00FFFFFF) | (na << 24);
    }

    public static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    @Override
    public void setAlpha(int alpha) {
        int clamped = clamp255(alpha);
        if (this.drawableAlpha != clamped) {
            this.drawableAlpha = clamped;
            invalidateSelf();
        }
    }

    @Override
    public int getAlpha() {
        return drawableAlpha;
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        hindiPaint.setColorFilter(colorFilter);
        yamPaint.setColorFilter(colorFilter);
        arcInnerPaint.setColorFilter(colorFilter);
        arcMidPaint.setColorFilter(colorFilter);
        arcOuterPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
