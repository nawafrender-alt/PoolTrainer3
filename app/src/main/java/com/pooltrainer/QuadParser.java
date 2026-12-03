package com.pooltrainer;

import java.util.ArrayList;
import java.util.List;

/**
 * يفتّش بافر ذاكرة (غالباً ذاكرة كرت الشاشة) عن مربعات/مستطيلات الرسم:
 * 4 رؤوس متتالية، كل رأس 5 قيم: (u, v, x, y, لون) = 20 بايت. x,y بكسلات الشاشة.
 */
public class QuadParser {

    public static class Quad {
        public long addr;
        public float cx, cy;     // المركز
        public float w, h;       // طول الضلعين (الأول والثاني)
        public float angle;      // اتجاه الضلع الأطول بالدرجات
        public float u0, v0, u1, v1;
        public boolean axis;     // موازي لحواف الشاشة؟
    }

    public static final int STRIDE = 20;

    private static float f(byte[] b, int o) {
        int bits = (b[o] & 255) | ((b[o + 1] & 255) << 8) | ((b[o + 2] & 255) << 16) | ((b[o + 3] & 255) << 24);
        return Float.intBitsToFloat(bits);
    }

    private static boolean uv(float u) { return u >= -0.01f && u <= 1.01f; }
    private static boolean xy(float x) { return x > -4000f && x < 4000f; }

    /** minSide/maxSide: حدود طول الضلعين بالبكسل */
    public static List<Quad> parse(byte[] b, int len, long base, float minSide, float maxSide) {
        List<Quad> out = new ArrayList<Quad>();
        int need = 3 * STRIDE + 16;
        for (int i = 0; i + need <= len; i += 4) {
            float u0 = f(b, i), v0 = f(b, i + 4);
            if (!(uv(u0) && uv(v0))) continue;
            float x0 = f(b, i + 8), y0 = f(b, i + 12);
            if (!(xy(x0) && xy(y0))) continue;
            float u1 = f(b, i + 20), v1 = f(b, i + 24), x1 = f(b, i + 28), y1 = f(b, i + 32);
            if (!(uv(u1) && uv(v1) && xy(x1) && xy(y1))) continue;
            float u2 = f(b, i + 40), v2 = f(b, i + 44), x2 = f(b, i + 48), y2 = f(b, i + 52);
            if (!(uv(u2) && uv(v2) && xy(x2) && xy(y2))) continue;
            float u3 = f(b, i + 60), v3 = f(b, i + 64), x3 = f(b, i + 68), y3 = f(b, i + 72);
            if (!(uv(u3) && uv(v3) && xy(x3) && xy(y3))) continue;

            float e1x = x1 - x0, e1y = y1 - y0, e2x = x2 - x1, e2y = y2 - y1;
            float l1 = (float) Math.hypot(e1x, e1y), l2 = (float) Math.hypot(e2x, e2y);
            if (l1 < minSide || l2 < minSide || l1 > maxSide || l2 > maxSide) continue;
            if (Math.abs(e1x * e2x + e1y * e2y) > 0.03f * l1 * l2) continue;          // لازم زاوية قائمة
            if (Math.abs(x3 - (x0 + e2x)) > 0.3f || Math.abs(y3 - (y0 + e2y)) > 0.3f) continue; // مستطيل

            Quad q = new Quad();
            q.addr = base + i;
            q.cx = (x0 + x1 + x2 + x3) / 4f;
            q.cy = (y0 + y1 + y2 + y3) / 4f;
            q.w = l1; q.h = l2;
            float ax = l1 >= l2 ? e1x : e2x, ay = l1 >= l2 ? e1y : e2y;
            q.angle = (float) Math.toDegrees(Math.atan2(ay, ax));
            q.u0 = Math.min(Math.min(u0, u1), Math.min(u2, u3));
            q.u1 = Math.max(Math.max(u0, u1), Math.max(u2, u3));
            q.v0 = Math.min(Math.min(v0, v1), Math.min(v2, v3));
            q.v1 = Math.max(Math.max(v0, v1), Math.max(v2, v3));
            q.axis = Math.abs(e1x) < 0.05f || Math.abs(e1y) < 0.05f;
            out.add(q);
            i += 4 * STRIDE - 4;        // نتخطى هذا المربع كله
        }
        return out;
    }
}
