package com.pooltrainer;

import java.util.ArrayList;
import java.util.List;

/** يربط نتيجة الكشف بحساب المسار. */
public class Planner {

    /** power: 10..100 (50 = ضربة متوسطة بطول قطر الطاولة تقريباً) */
    public static List<TrajectoryPredictor.Seg> plan(Detector.Result d, int bounces, int power, boolean longLines, float wallE, float wallKt) {
        List<TrajectoryPredictor.Seg> none = new ArrayList<TrajectoryPredictor.Seg>();
        if (d == null || !d.tableOk || !d.cueOk || !d.aimOk) return none;
        float r = d.r;
        TrajectoryPredictor tp = new TrajectoryPredictor(d.L, d.T, d.R, d.B, r);
        tp.maxBounces = bounces;
        float diag = (float) Math.hypot(d.R - d.L, d.B - d.T);
        tp.shotLen = diag * (longLines ? 3f : Math.max(10, power) / 50f);
        tp.longLines = longLines;
        tp.wallE = wallE;
        tp.wallKt = wallKt;
        tp.pockets = d.pockets;

        List<float[]> balls = new ArrayList<float[]>();
        for (float[] b : d.balls) balls.add(new float[]{b[0], b[1]});

        // نثبّت أقرب كرة لدائرة الاصطدام بحيث تكون ملاصقة لها بالضبط (2r)
        if (d.ringOk) {
            int bi = -1; float bd = 1e9f;
            for (int i = 0; i < balls.size(); i++) {
                float dd = (float) Math.hypot(balls.get(i)[0] - d.gx, balls.get(i)[1] - d.gy);
                if (dd < bd) { bd = dd; bi = i; }
            }
            if (bi >= 0 && bd > 1.2f * r && bd < 2.7f * r) {
                float[] b = balls.get(bi);
                float ux = (b[0] - d.gx) / bd, uy = (b[1] - d.gy) / bd;
                b[0] = d.gx + ux * 2 * r;
                b[1] = d.gy + uy * 2 * r;
            } else {
                boolean nearWall = d.gx < d.L + 1.6f * r || d.gx > d.R - 1.6f * r
                                || d.gy < d.T + 1.6f * r || d.gy > d.B - 1.6f * r;
                if (!nearWall) balls.add(new float[]{d.gx + d.dx * 2 * r, d.gy + d.dy * 2 * r});
            }
        }
        return tp.predict(d.cx, d.cy, d.dx, d.dy, balls);
    }
}
