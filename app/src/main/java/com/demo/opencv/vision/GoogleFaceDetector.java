package com.demo.opencv.vision;


import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.Rect;
import android.media.Image;
import android.util.Log;

import androidx.annotation.OptIn;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageProxy;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceContour;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public class GoogleFaceDetector {

    FaceDetectorOptions realTimeOpts;
    FaceDetector detector;

    // required public data
    public boolean faceDetected = false;
    public FaceContour leftEyeContour, rightEyeContour;
    public PointF leftEyePos, rightEyePos;
    public float rightEyeOpenProb = 1.0f, leftEyeOpenProb = 1.0f, rotY, rotZ;
    // Expression, for the call tone (FacialToneEstimator): ML Kit's smile score, -1 when unknown, and the
    // eyebrow-bottom-to-eye distance over eye width, averaged over both sides, NaN without contours.
    public float smilingProb = -1f;
    public float browEyeRatio = Float.NaN;
    public Rect faceBound; // full-frame coordinates
    public List<PointF> leftEyePoints, rightEyePoints; // full-frame coordinates
    private int offsetX = 0, offsetY = 0; // origin of the crop passed to detect()

    public void initialize() {

        realTimeOpts = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .build();

        detector = FaceDetection.getClient(realTimeOpts);
    }

    public void analyze(List<Face> faces) {
        if (faces == null || faces.size() == 0) { // prevent the previous input from continuing to work
            faceDetected = false;
            leftEyeContour = null;
            rightEyeContour = null;
            leftEyePoints = null;
            rightEyePoints = null;
            faceBound = null;
            leftEyeOpenProb = 1.0f;
            rightEyeOpenProb = 1.0f;
            smilingProb = -1f;
            browEyeRatio = Float.NaN;
            return;
        }
        Face largestFace = null;
        int maxSize = -1;
        for (Face face: faces) { // determine the largest face
            Rect boundingBox = face.getBoundingBox();
            if (boundingBox.height() * boundingBox.width() > maxSize) {
                largestFace = face;
                maxSize = boundingBox.height() * boundingBox.width();
            }
        }

        if (largestFace != null) {
            faceDetected = true;
            faceBound = new Rect(largestFace.getBoundingBox());
            faceBound.offset(offsetX, offsetY);
            leftEyeContour = largestFace.getContour(FaceContour.LEFT_EYE);
            rightEyeContour = largestFace.getContour(FaceContour.RIGHT_EYE);
            leftEyePoints = shifted(leftEyeContour);
            rightEyePoints = shifted(rightEyeContour);

            // If classification was enabled:
            if (largestFace.getLeftEyeOpenProbability() != null) {
                leftEyeOpenProb = largestFace.getLeftEyeOpenProbability();
            }
            if (largestFace.getRightEyeOpenProbability() != null) {
                rightEyeOpenProb = largestFace.getRightEyeOpenProbability();
            }
            Float smile = largestFace.getSmilingProbability();
            smilingProb = smile != null ? smile : -1f;
            browEyeRatio = averageBrowRatio(
                    largestFace.getContour(FaceContour.LEFT_EYEBROW_BOTTOM), leftEyeContour,
                    largestFace.getContour(FaceContour.RIGHT_EYEBROW_BOTTOM), rightEyeContour);
        }
    }

    /** Mean of both sides' brow ratios; NaN when neither side has both contours. */
    static float averageBrowRatio(FaceContour leftBrow, FaceContour leftEye, FaceContour rightBrow, FaceContour rightEye) {
        float left = browRatio(leftBrow != null ? leftBrow.getPoints() : null, leftEye != null ? leftEye.getPoints() : null);
        float right = browRatio(rightBrow != null ? rightBrow.getPoints() : null, rightEye != null ? rightEye.getPoints() : null);
        if (Float.isNaN(left)) return right;
        if (Float.isNaN(right)) return left;
        return (left + right) / 2f;
    }

    /** Vertical gap from the brow's lower edge to the eye's top edge, over the eye's width (scale free). */
    static float browRatio(List<PointF> brow, List<PointF> eye) {
        if (brow == null || eye == null || brow.isEmpty() || eye.size() < 4) return Float.NaN;
        float browY = 0f;
        for (PointF p : brow) browY += p.y;
        browY /= brow.size();
        float eyeTop = Float.MAX_VALUE, minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        for (PointF p : eye) {
            eyeTop = Math.min(eyeTop, p.y);
            minX = Math.min(minX, p.x);
            maxX = Math.max(maxX, p.x);
        }
        float width = maxX - minX;
        if (width <= 1f) return Float.NaN;
        return Math.max(0f, eyeTop - browY) / width;
    }

    private List<PointF> shifted(FaceContour contour) {
        if (contour == null) return null;
        List<PointF> src = contour.getPoints();
        List<PointF> out = new ArrayList<>(src.size());
        for (PointF p : src) out.add(new PointF(p.x + offsetX, p.y + offsetY));
        return out;
    }

    public void detect(Bitmap bm) { detect(bm, 0, 0); }

    @OptIn(markerClass = ExperimentalGetImage.class)
    public void detect(Bitmap bm, int offsetX, int offsetY) {
        this.offsetX = offsetX;
        this.offsetY = offsetY;

        InputImage newImage = InputImage.fromBitmap(bm, 0);
        Log.d("googleFaceDetector", "detect begins");

        try {
            List<Face> faces = Tasks.await(detector.process(newImage), 100, TimeUnit.MILLISECONDS);
            analyze(faces);
        } catch (Exception e) {
            Log.e("googleFaceDetector", "detection failed or timed out", e);
            analyze(null); // safely reset state on failure or timeout
        }
    }
}
