package com.pooltrainer;

import java.util.ArrayList;
import java.util.List;

/** يحلّل لقطة الشاشة (RGBA) ويطلّع: الطاولة، الكرة البيضاء، اتجاه التصويب، دائرة الاصطدام، والكرات. */
public class Detector {

    public static class Cfg {
        public float radiusScale = 1f;   // تكبير/تصغير حجم الكرة المقدّر
        public float wallAdjust = 0f;    // بكسل: موجب = الجدار يدخل للداخل
    }

    public static class Result {
        public boolean tableOk, cueOk, aimOk, ringOk;
        public float L, T, R, B, r;
        public float cx, cy;       // مركز البيضاء
        public float dx, dy;       // اتجاه التصويب (موحّد)
        public float gx, gy;       // مركز دائرة الاصطدام
        public List<float[]> balls = new ArrayList<float[]>();
        public float[][] pockets = new float[0][];   // {x, y, نصف قطر الالتقاط}
        public String note = "";
    }

    public static boolean DEBUG = false;
    private byte[] felt = new byte[0];
    private byte[] white = new byte[0];
    private int[] integ = new int[0];
    private int W, H, RS;
    private byte[] D;

    private boolean isWhite(int x, int y) {
        return x >= 0 && y >= 0 && x < W && y < H && white[y * W + x] != 0;
    }

    /** أبيض مخفف (للحلقة الرفيعة الباهتة): مو جوخ وفاتح وقليل التلوّن */
    private boolean softWhite(int x, int y) {
        if (x < 0 || y < 0 || x >= W || y >= H || felt[y * W + x] != 0) return false;
        int o = y * RS + x * 4;
        int r = D[o] & 255, g = D[o + 1] & 255, b = D[o + 2] & 255;
        int mn = Math.min(r, Math.min(g, b)), mx = Math.max(r, Math.max(g, b));
        return mn >= 150 && mx - mn <= 70;
    }

    private boolean isDark(int x, int y) {
        if (x < 0 || y < 0 || x >= W || y >= H) return false;
        int o = y * RS + x * 4;
        return (D[o] & 255) < 45 && (D[o + 1] & 255) < 45 && (D[o + 2] & 255) < 45;
    }

    public Result analyze(byte[] d, int w, int h, int rs, Cfg cfg) {
        Result res = new Result();
        W = w; H = h; RS = rs; D = d;
        if (felt.length != w * h) {
            felt = new byte[w * h];
            white = new byte[w * h];
            integ = new int[(w + 1) * (h + 1)];
        }

        // ---- A) لون الجوخ (القماش) الأساسي ----
        int[] hist = new int[256];
        for (int y = 0; y < h; y += 4) {
            int row = y * rs;
            for (int x = 0; x < w; x += 4) {
                int o = row + x * 4;
                int r = d[o] & 255, g = d[o + 1] & 255, b = d[o + 2] & 255;
                if (g > 70 && g * 10 > r * 13 && g * 10 > b * 13) hist[g]++;
            }
        }
        int peak = 0, best = 0;
        for (int g = 3; g < 253; g++) {
            int s = hist[g - 2] + hist[g - 1] + hist[g] + hist[g + 1] + hist[g + 2];
            if (s > best) { best = s; peak = g; }
        }
        if (best < 200) { res.note = "ما لقيت الطاولة الخضراء"; return res; }
        double sRG = 0, sBG = 0; int cnt = 0;
        for (int y = 0; y < h; y += 4) {
            int row = y * rs;
            for (int x = 0; x < w; x += 4) {
                int o = row + x * 4;
                int r = d[o] & 255, g = d[o + 1] & 255, b = d[o + 2] & 255;
                if (g >= peak - 8 && g <= peak + 8 && g * 10 > r * 13 && g * 10 > b * 13) {
                    sRG += r / (double) g; sBG += b / (double) g; cnt++;
                }
            }
        }
        float refRG = (float) (sRG / cnt), refBG = (float) (sBG / cnt);
        int gLo = (int) (peak * 0.7f), gHi = (int) (peak * 1.35f);

        // ---- B) أقنعة الجوخ والأبيض + حدود الطاولة ----
        int[] col = new int[w], rowc = new int[h];
        for (int y = 0; y < h; y++) {
            int row = y * rs;
            for (int x = 0; x < w; x++) {
                int o = row + x * 4;
                int r = d[o] & 255, g = d[o + 1] & 255, b = d[o + 2] & 255;
                boolean f = false;
                if (g >= gLo && g <= gHi) {
                    float rg = r / (float) g, bg = b / (float) g;
                    if (Math.abs(rg - refRG) < 0.13f && Math.abs(bg - refBG) < 0.15f) f = true;
                }
                int idx = y * w + x;
                felt[idx] = (byte) (f ? 1 : 0);
                if (f) { col[x]++; rowc[y]++; }
                int mn = Math.min(r, Math.min(g, b)), mx = Math.max(r, Math.max(g, b));
                white[idx] = (byte) ((mn >= 185 && mx - mn <= 45) ? 1 : 0);
            }
        }
        int maxC = 0, maxR = 0;
        for (int x = 0; x < w; x++) maxC = Math.max(maxC, col[x]);
        for (int y = 0; y < h; y++) maxR = Math.max(maxR, rowc[y]);
        int left = -1, right = -1, top = -1, bottom = -1;
        for (int x = 0; x < w; x++) if (col[x] >= maxC * 0.5f) { if (left < 0) left = x; right = x; }
        for (int y = 0; y < h; y++) if (rowc[y] >= maxR * 0.5f) { if (top < 0) top = y; bottom = y; }
        if (left < 0 || top < 0 || (right - left) < 0.3f * w || (bottom - top) < 0.3f * h) {
            res.note = "حدود الطاولة غير منطقية";
            return res;
        }
        float tw = right - left + 1;
        float r = tw / 39.3f * cfg.radiusScale;
        res.L = left + cfg.wallAdjust;
        res.R = right + 1 - cfg.wallAdjust;
        res.T = top + cfg.wallAdjust;
        res.B = bottom + 1 - cfg.wallAdjust;
        res.r = r;
        res.tableOk = true;

        // ---- C) الكرة البيضاء ----
        int N = 16;
        float[] ox = new float[N + 8], oy = new float[N + 8];
        for (int k = 0; k < N; k++) {
            double a = 2 * Math.PI * k / N;
            ox[k] = (float) (0.6 * r * Math.cos(a)); oy[k] = (float) (0.6 * r * Math.sin(a));
        }
        for (int k = 0; k < 8; k++) {
            double a = 2 * Math.PI * k / 8;
            ox[N + k] = (float) (0.3 * r * Math.cos(a)); oy[N + k] = (float) (0.3 * r * Math.sin(a));
        }
        float bestFrac = 0, bcx = -1, bcy = -1;
        int y0 = (int) res.T, y1 = (int) res.B, x0 = (int) res.L, x1 = (int) res.R;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                if (white[y * w + x] == 0) continue;
                int hit = 1;
                for (int k = 0; k < N + 8; k++) {
                    if (isWhite(Math.round(x + ox[k]), Math.round(y + oy[k]))) hit++;
                }
                float frac = hit / (float) (N + 9);
                if (frac > bestFrac) { bestFrac = frac; bcx = x; bcy = y; }
            }
        }
        if (bestFrac < 0.9f) { res.note = "ما لقيت الكرة البيضاء"; return res; }
        for (int it = 0; it < 4; it++) {
            double sx = 0, sy = 0; int n = 0;
            int rr = (int) Math.ceil(1.15f * r);
            for (int y = (int) bcy - rr; y <= bcy + rr; y++) {
                for (int x = (int) bcx - rr; x <= bcx + rr; x++) {
                    float ddx = x - bcx, ddy = y - bcy;
                    if (ddx * ddx + ddy * ddy <= (1.15f * r) * (1.15f * r) && isWhite(x, y)) { sx += x; sy += y; n++; }
                }
            }
            if (n > 0) { bcx = (float) (sx / n); bcy = (float) (sy / n); }
        }
        res.cx = bcx + 0.5f; res.cy = bcy + 0.5f;
        res.cueOk = true;

        // ---- D) خط التصويب (الأبيض الرفيع) ----
        float startD = 1.25f * r;
        float maxD = (float) Math.hypot(res.R - res.L, res.B - res.T);
        // بحث خشن (كل درجة) ثم دقيق حول أفضل 3 اتجاهات
        float[] topV = new float[3];
        double[] topAng = new double[3];
        for (int a = 0; a < 360; a++) {
            double ang = a * Math.PI / 180.0;
            float[] rr = scanRay(bcx, bcy, ang, startD, maxD);
            if (rr == null) continue;
            for (int k = 0; k < 3; k++) {
                if (rr[0] > topV[k]) {
                    for (int m = 2; m > k; m--) { topV[m] = topV[m - 1]; topAng[m] = topAng[m - 1]; }
                    topV[k] = rr[0]; topAng[k] = ang;
                    break;
                }
            }
        }
        float bestRun = 0, bestEnd = 0, bux = 0, buy = 0;
        for (int k = 0; k < 3; k++) {
            if (topV[k] <= 0) continue;
            for (int j = -20; j <= 20; j++) {
                double ang = topAng[k] + j * 0.05 * Math.PI / 180.0;
                float[] rr = scanRay(bcx, bcy, ang, startD, maxD);
                if (rr != null && rr[0] > bestRun) {
                    bestRun = rr[0]; bestEnd = rr[1];
                    bux = (float) Math.cos(ang); buy = (float) Math.sin(ang);
                }
            }
        }
        if (bestRun < 3 * r) { res.note = "ما فيه خط تصويب"; return res; }

        // تحسين الاتجاه: PCA على بكسلات الخط
        double sx = 0, sy = 0; int n = 0;
        List<float[]> pts = new ArrayList<float[]>();
        for (float t = 2 * r; t <= bestEnd; t += 1f) {
            for (int o = -3; o <= 3; o++) {
                int px = Math.round(bcx + bux * t - buy * o), py = Math.round(bcy + buy * t + bux * o);
                if (isWhite(px, py)) { pts.add(new float[]{px, py}); sx += px; sy += py; n++; }
            }
        }
        float ux = bux, uy = buy;
        if (n >= 30) {
            double mx = sx / n, my = sy / n, cxx = 0, cyy = 0, cxy = 0;
            for (float[] p : pts) {
                double a = p[0] - mx, b = p[1] - my;
                cxx += a * a; cyy += b * b; cxy += a * b;
            }
            double th = 0.5 * Math.atan2(2 * cxy, cxx - cyy);
            float fx = (float) Math.cos(th), fy = (float) Math.sin(th);
            if (fx * bux + fy * buy < 0) { fx = -fx; fy = -fy; }
            ux = fx; uy = fy;
        }

        // ---- E) دائرة الاصطدام (الحلقة البيضاء في نهاية الخط) ----
        float g0x = bcx + ux * (bestEnd + 1.05f * r), g0y = bcy + uy * (bestEnd + 1.05f * r);
        List<float[]> ring = new ArrayList<float[]>();
        int rr2 = (int) Math.ceil(1.6f * r);
        for (int y = (int) g0y - rr2; y <= g0y + rr2; y++) {
            for (int x = (int) g0x - rr2; x <= g0x + rr2; x++) {
                if (!softWhite(x, y)) continue;
                float ddx = x - g0x, ddy = y - g0y, dd = (float) Math.hypot(ddx, ddy);
                if (dd < 0.6f * r || dd > 1.5f * r) continue;
                float along = ddx * ux + ddy * uy;
                float perp = Math.abs(-ddx * uy + ddy * ux);
                if (along < 0 && perp < 4.5f) continue; // قصاصة الخط نفسه
                ring.add(new float[]{x, y});
            }
        }
        float[] circ = fitCircle(ring);
        if (DEBUG) System.out.println("ring pts=" + ring.size() + " g0=" + g0x + "," + g0y + " end=" + bestEnd + " circ=" + (circ == null ? "null" : circ[0] + "," + circ[1] + " r=" + circ[2]) + " r=" + r);
        if (circ != null) {                      // نشيل النقاط الشاذة ونعيد المطابقة
            List<float[]> inl = new ArrayList<float[]>();
            for (float[] pt : ring) {
                double dd = Math.hypot(pt[0] - circ[0], pt[1] - circ[1]);
                if (Math.abs(dd - circ[2]) < 2.2) inl.add(pt);
            }
            float[] c2 = inl.size() >= 12 ? fitCircle(inl) : null;
            circ = c2;
        }
        float gx = g0x, gy = g0y;
        if (circ != null && circ[2] > 0.65f * r && circ[2] < 1.5f * r
                && Math.hypot(circ[0] - g0x, circ[1] - g0y) < 1.0f * r) {
            gx = circ[0]; gy = circ[1];
            res.ringOk = true;
        }
        res.gx = gx; res.gy = gy;
        if (res.ringOk) {
            float ddx = gx - res.cx, ddy = gy - res.cy, dl = (float) Math.hypot(ddx, ddy);
            float cosd = (ddx * ux + ddy * uy) / dl;
            if (cosd > 0.9995f) { ux = ddx / dl; uy = ddy / dl; }   // ≤ ~1.8° فرق
        }
        res.dx = ux; res.dy = uy;
        res.aimOk = true;

        // ---- F) باقي الكرات: بقع غير خضراء صلبة بحجم كرة ----
        int iw = w + 1;
        for (int x = 0; x <= w; x++) integ[x] = 0;
        for (int y = 0; y < h; y++) {
            int rowSum = 0;
            integ[(y + 1) * iw] = 0;
            for (int x = 0; x < w; x++) {
                rowSum += felt[y * w + x] == 0 ? 1 : 0;
                integ[(y + 1) * iw + x + 1] = integ[y * iw + x + 1] + rowSum;
            }
        }
        int q = Math.max(2, Math.round(0.62f * r));
        float area = (2 * q + 1) * (2 * q + 1);
        float midY = (res.T + res.B) / 2f;
        float[][] pk = {{res.L, res.T}, {res.R, res.T}, {res.L, res.B}, {res.R, res.B}, {res.L, midY}, {res.R, midY}};
        List<float[]> cand = new ArrayList<float[]>();
        int ya = (int) (res.T + 0.6f * r), yb = (int) (res.B - 0.6f * r);
        int xa = (int) (res.L + 0.6f * r), xb = (int) (res.R - 0.6f * r);
        for (int y = ya; y < yb && cand.size() < 80; y += 2) {
            for (int x = xa; x < xb && cand.size() < 80; x += 2) {
                int xl = x - q, xr = x + q + 1, yt = y - q, yb2 = y + q + 1;
                if (xl < 0 || yt < 0 || xr > w || yb2 > h) continue;
                int s = integ[yb2 * iw + xr] - integ[yt * iw + xr] - integ[yb2 * iw + xl] + integ[yt * iw + xl];
                if (s / area < 0.93f) continue;
                boolean nearPocket = false;
                for (int pi = 0; pi < pk.length; pi++) {
                    float lim = (pi < 4 ? 3.4f : 2.6f) * r;
                    if (Math.hypot(x - pk[pi][0], y - pk[pi][1]) < lim) { nearPocket = true; break; }
                }
                if (nearPocket) continue;
                boolean dup = false;
                for (float[] c : cand) if (Math.hypot(x - c[0], y - c[1]) < 1.75f * r) { dup = true; break; }
                if (!dup) cand.add(new float[]{x, y});
            }
        }
        for (float[] c : cand) {
            float px = c[0], py = c[1];
            for (int it = 0; it < 3; it++) {
                double sx2 = 0, sy2 = 0; int n2 = 0;
                int rr3 = (int) Math.ceil(r);
                for (int y = (int) py - rr3; y <= py + rr3; y++) {
                    for (int x = (int) px - rr3; x <= px + rr3; x++) {
                        if (x < 0 || y < 0 || x >= w || y >= h) continue;
                        float ddx = x - px, ddy = y - py;
                        if (ddx * ddx + ddy * ddy <= r * r && felt[y * w + x] == 0) { sx2 += x; sy2 += y; n2++; }
                    }
                }
                if (n2 > 0) { px = (float) (sx2 / n2); py = (float) (sy2 / n2); }
            }
            if (Math.hypot(px - res.cx, py - res.cy) < 1.0f * r) continue;   // هذي البيضاء نفسها
            if (res.balls.size() >= 24) break;
            // عصا التصويب: خلف البيضاء عكس اتجاه التصويب
            {
                float vx = px - res.cx, vy = py - res.cy;
                float along = -(vx * ux + vy * uy);
                float perp = Math.abs(vx * -uy + vy * ux);
                if (along > 1.2f * r && perp < 1.2f * r) continue;
            }
            // مركز الكرة ما يقدر يكون أقرب من نصف القطر للجدار (يستبعد طرف العصا عند الجدار)
            if (px < res.L + 0.95f * r || px > res.R - 0.95f * r || py < res.T + 0.95f * r || py > res.B - 0.95f * r) continue;
            // لازم يكون حول الكرة جوخ أخضر (يستبعد العصا والجيوب والجدران)
            int feltHit = 0;
            for (int k = 0; k < 12; k++) {
                double aa = 2 * Math.PI * k / 12;
                int fx = Math.round((float) (px + 1.5f * r * Math.cos(aa))), fy = Math.round((float) (py + 1.5f * r * Math.sin(aa)));
                if (fx >= 0 && fy >= 0 && fx < w && fy < h && felt[fy * w + fx] != 0) feltHit++;
            }
            if (feltHit < 4) continue;
            res.balls.add(new float[]{px + 0.5f, py + 0.5f});
        }
        res.pockets = findPockets(res);
        return res;
    }

    /** الجيوب: أكبر بقعة سودا قرب كل زاوية ومنتصف الجنب. تعطي المركز ونصف قطر الالتقاط */
    private float[][] findPockets(Result res) {
        float r = res.r, midY = (res.T + res.B) / 2f;
        float[][] ep = {{res.L, res.T}, {res.R, res.T}, {res.L, res.B}, {res.R, res.B}, {res.L, midY}, {res.R, midY}};
        float[][] out = new float[6][];
        for (int i = 0; i < 6; i++) {
            float half = (i < 4 ? 4.5f : 3.5f) * r;
            int x0 = Math.max(0, (int) (ep[i][0] - half)), x1 = Math.min(W - 1, (int) (ep[i][0] + half));
            int y0 = Math.max(0, (int) (ep[i][1] - half)), y1 = Math.min(H - 1, (int) (ep[i][1] + half));
            int ww = x1 - x0 + 1, hh = y1 - y0 + 1;
            byte[] st = new byte[ww * hh];
            for (int y = y0; y <= y1; y++)
                for (int x = x0; x <= x1; x++)
                    if (isDark(x, y)) st[(y - y0) * ww + (x - x0)] = 1;
            int[] stack = new int[ww * hh];
            int bestArea = 0; double bsx = 0, bsy = 0;
            for (int k = 0; k < st.length; k++) {
                if (st[k] != 1) continue;
                int sp = 0, area = 0; double sx = 0, sy = 0;
                stack[sp++] = k; st[k] = 2;
                while (sp > 0) {
                    int cur = stack[--sp];
                    int cx = cur % ww, cy = cur / ww;
                    area++; sx += cx; sy += cy;
                    if (cx > 0 && st[cur - 1] == 1) { st[cur - 1] = 2; stack[sp++] = cur - 1; }
                    if (cx < ww - 1 && st[cur + 1] == 1) { st[cur + 1] = 2; stack[sp++] = cur + 1; }
                    if (cy > 0 && st[cur - ww] == 1) { st[cur - ww] = 2; stack[sp++] = cur - ww; }
                    if (cy < hh - 1 && st[cur + ww] == 1) { st[cur + ww] = 2; stack[sp++] = cur + ww; }
                }
                if (area > bestArea) { bestArea = area; bsx = sx / area + x0; bsy = sy / area + y0; }
            }
            double rad = Math.sqrt(bestArea / Math.PI);
            if (rad >= 1.0 * r && rad <= 4.5 * r) {
                out[i] = new float[]{(float) bsx, (float) bsy, (float) (0.8 * rad)};
            } else {
                out[i] = new float[]{ep[i][0], ep[i][1], (i < 4 ? 1.9f : 1.5f) * r};
            }
        }
        return out;
    }

    /** يمشي على شعاع من (cx,cy) ويعدّ بكسلات الخط الأبيض. يرجع {عدد الضربات، آخر مسافة} أو null */
    private float[] scanRay(float cx, float cy, double ang, float startD, float maxD) {
        float ux = (float) Math.cos(ang), uy = (float) Math.sin(ang);
        float lastGood = -1; int gap = 0, hits = 0, hitsAtGood = 0;
        for (float t = startD; t < maxD; t += 1f) {
            float px = cx + ux * t, py = cy + uy * t;
            int ix = Math.round(px), iy = Math.round(py);
            if (ix < 2 || iy < 2 || ix >= W - 2 || iy >= H - 2) break;
            boolean ok = white[iy * W + ix] != 0;
            if (!ok) ok = white[Math.round(py + ux) * W + Math.round(px - uy)] != 0;
            if (!ok) ok = white[Math.round(py - ux) * W + Math.round(px + uy)] != 0;
            if (ok) { lastGood = t; gap = 0; hits++; hitsAtGood = hits; }
            else { gap++; if (gap > 14) break; }       // نتجاوز خطوط التطبيق اللي تقطع الخط
        }
        if (lastGood < 0) return null;
        float span = lastGood - startD + 1;
        if (hitsAtGood < 0.75f * span) return null;    // لازم الخط كثيف مو نقاط متفرقة
        return new float[]{hitsAtGood, lastGood};
    }

    /** مطابقة دائرة (Kåsa) على نقاط، ترجع {cx, cy, radius} أو null */
    private static float[] fitCircle(List<float[]> pts) {
        int n = pts.size();
        if (n < 10) return null;
        double mx = 0, my = 0;
        for (float[] p : pts) { mx += p[0]; my += p[1]; }
        mx /= n; my /= n;
        double sxx = 0, sxy = 0, syy = 0, sx = 0, sy = 0, sxz = 0, syz = 0, sz = 0;
        for (float[] p : pts) {
            double x = p[0] - mx, y = p[1] - my, z = x * x + y * y;
            sx += x; sy += y; sxx += x * x; sxy += x * y; syy += y * y;
            sz += z; sxz += x * z; syz += y * z;
        }
        double[][] M = {{sxx, sxy, sx}, {sxy, syy, sy}, {sx, sy, n}};
        double[] v = {sxz, syz, sz};
        double det = det3(M);
        if (Math.abs(det) < 1e-9) return null;
        double A = det3(repl(M, 0, v)) / det, Bq = det3(repl(M, 1, v)) / det, C = det3(repl(M, 2, v)) / det;
        double a = A / 2, b = Bq / 2, rad2 = C + a * a + b * b;
        if (rad2 <= 0) return null;
        return new float[]{(float) (a + mx), (float) (b + my), (float) Math.sqrt(rad2)};
    }

    private static double[][] repl(double[][] m, int c, double[] v) {
        double[][] o = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) o[i][j] = (j == c) ? v[i] : m[i][j];
        return o;
    }

    private static double det3(double[][] m) {
        return m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1])
             - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
             + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]);
    }
}
