package com.pooltrainer;

import java.util.ArrayList;
import java.util.List;

/**
 * توقّع مسار الكرات: ارتداد من الجدران، اصطدام بالكرات (سلسلة اصطدامات)، ودخول الجيوب.
 * بعد كل اصطدام الطاقة تتوزع: الكرة المضروبة تاخذ cos² والبيضاء sin² (ضربة كاملة = البيضاء تقف).
 */
public class TrajectoryPredictor {

    public static final int CUE = 0;       // البيضاء قبل الاصطدام
    public static final int GHOST = 1;     // نقطة الاصطدام
    public static final int OBJECT = 2;    // الكرة المضروبة (وأي كرة تنضرب بعدها)
    public static final int CUE_AFTER = 3; // البيضاء بعد الاصطدام

    public static class Seg {
        public final float x1, y1, x2, y2;
        public final int type;
        public final boolean pocketed;
        public Seg(float x1, float y1, float x2, float y2, int type, boolean pocketed) {
            this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
            this.type = type; this.pocketed = pocketed;
        }
        @Override public String toString() {
            return String.format("type=%d (%.1f,%.1f)->(%.1f,%.1f)%s", type, x1, y1, x2, y2, pocketed ? " POCKET" : "");
        }
    }

    private final float L, T, R, B, r;
    /** كل جيب: {x, y, نصف قطر الالتقاط} */
    public float[][] pockets = new float[0][];
    public int maxBounces = 3;
    /** المسافة الكلية اللي تقطعها الضربة بالبكسل (قوة الضربة) */
    public float shotLen = 1200f;
    /** خطوط طويلة: نخفف تقليل الطاقة بعد الاصطدام (cos و sin بدل مربعها) */
    public boolean longLines = false;
    /** فيزياء الجدار: e = ارتداد عمودي، kt = مركبة موازية للجدار (1 = مثالي) */
    public float wallE = 1f, wallKt = 1f;

    public TrajectoryPredictor(float left, float top, float right, float bottom, float ballRadius) {
        this.r = ballRadius;
        this.L = left + ballRadius;
        this.T = top + ballRadius;
        this.R = right - ballRadius;
        this.B = bottom - ballRadius;
    }

    public List<Seg> predict(float cx, float cy, float dx, float dy, List<float[]> balls) {
        List<Seg> out = new ArrayList<Seg>();
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-6f) return out;
        simulate(out, cx, cy, dx / len, dy / len, shotLen, CUE, balls, 0);
        return out;
    }

    private void simulate(List<Seg> out, float x, float y, float dx, float dy, float remain,
                          int type, List<float[]> balls, int depth) {
        for (int bounce = 0; bounce <= maxBounces && remain > 3f; bounce++) {
            float tBall = Float.MAX_VALUE;
            float[] hit = null;
            for (float[] b : balls) {
                float t = rayCircle(x, y, dx, dy, b[0], b[1], 2 * r);
                if (t > 1e-3f && t < tBall) { tBall = t; hit = b; }
            }
            float tWall = Float.MAX_VALUE;
            boolean vertical = false;
            if (dx > 1e-6f)  { float t = (R - x) / dx; if (t < tWall) { tWall = t; vertical = true; } }
            if (dx < -1e-6f) { float t = (L - x) / dx; if (t < tWall) { tWall = t; vertical = true; } }
            if (dy > 1e-6f)  { float t = (B - y) / dy; if (t < tWall) { tWall = t; vertical = false; } }
            if (dy < -1e-6f) { float t = (T - y) / dy; if (t < tWall) { tWall = t; vertical = false; } }
            float tPocket = Float.MAX_VALUE;
            for (float[] p : pockets) {
                float t = rayCircle(x, y, dx, dy, p[0], p[1], p[2]);
                if (t > 0 && t < tPocket) tPocket = t;
            }

            float tMin = Math.min(Math.min(tBall, tWall), Math.min(tPocket, remain));
            float ex = x + dx * tMin, ey = y + dy * tMin;

            if (tMin == remain) {                       // خلصت الطاقة
                out.add(new Seg(x, y, ex, ey, type, false));
                return;
            }
            if (tMin == tPocket) {                      // دخلت جيب
                out.add(new Seg(x, y, ex, ey, type, true));
                return;
            }
            if (tMin == tBall) {                        // اصطدام بكرة
                out.add(new Seg(x, y, ex, ey, type, false));
                out.add(new Seg(ex, ey, ex, ey, GHOST, false));
                float rem = remain - tMin;
                float nx = hit[0] - ex, ny = hit[1] - ey;
                float nl = (float) Math.hypot(nx, ny);
                if (nl < 1e-3f) return;
                nx /= nl; ny /= nl;
                float dot = dx * nx + dy * ny;
                float c = Math.abs(dot);
                float s = (float) Math.sqrt(Math.max(0f, 1f - dot * dot));
                float fo = longLines ? c : c * c, fc = longLines ? s : s * s;
                if (depth < 2) {
                    List<float[]> rest = new ArrayList<float[]>(balls);
                    rest.remove(hit);
                    simulate(out, hit[0], hit[1], nx, ny, rem * fo, OBJECT, rest, depth + 1);
                    if (s > 0.12f) {
                        float tx = dx - dot * nx, ty = dy - dot * ny;
                        float tl = (float) Math.hypot(tx, ty);
                        tx /= tl; ty /= tl;
                        simulate(out, ex, ey, tx, ty, rem * fc,
                                type == OBJECT ? OBJECT : CUE_AFTER, rest, depth + 1);
                    }
                }
                return;
            }
            // جدار
            boolean toPocket = false;
            for (float[] p : pockets) {
                if (Math.hypot(ex - p[0], ey - p[1]) < p[2] * 1.15f) { toPocket = true; break; }
            }
            out.add(new Seg(x, y, ex, ey, type, toPocket));
            if (toPocket) return;
            remain -= tMin;
            x = ex; y = ey;
            if (vertical) { dx = -dx * wallE; dy = dy * wallKt; }
            else { dy = -dy * wallE; dx = dx * wallKt; }
            float sp2 = dx * dx + dy * dy;
            if (sp2 < 1e-6f) return;
            float sp = (float) Math.sqrt(sp2);
            dx /= sp; dy /= sp;
            remain *= sp2;                     // كل ارتداد ياخذ من الطاقة
        }
    }

    /** أصغر t>0 بحيث |P + t*D - C| = rad (D موحّد). MAX لو ما فيه تقاطع */
    private static float rayCircle(float px, float py, float dx, float dy, float cx, float cy, float rad) {
        float fx = px - cx, fy = py - cy;
        float b = fx * dx + fy * dy;
        float c = fx * fx + fy * fy - rad * rad;
        if (c < 0 && b >= 0) return Float.MAX_VALUE;
        float disc = b * b - c;
        if (disc < 0) return Float.MAX_VALUE;
        float t = -b - (float) Math.sqrt(disc);
        return t > 0 ? t : Float.MAX_VALUE;
    }
}
