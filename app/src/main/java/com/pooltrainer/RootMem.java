package com.pooltrainer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

/** قراءة ذاكرة اللعبة بصلاحية الروت (قراءة فقط). احتياطي لمّا الكشف من الشاشة يضعف. */
public class RootMem {

    public interface Reader { byte[] read(long start, long len); }

    public static class Region {
        public long start, end;
        public String perms = "", path = "";
        public long size() { return end - start; }
    }

    public static class Diag {
        public String report = "";
        public boolean hot;
        public long hotStart, hotLen;
        public float ballSize;
    }

    // ---------- su ----------
    public static byte[] run(String cmd, int maxBytes, int timeoutSec) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd).start();
            final InputStream err = p.getErrorStream();
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    try { byte[] x = new byte[4096]; while (err.read(x) >= 0) { } } catch (Throwable e) { }
                }
            });
            t.setDaemon(true);
            t.start();
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (bo.size() + n > maxBytes) { bo.write(buf, 0, maxBytes - bo.size()); break; }
                bo.write(buf, 0, n);
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) p.destroy();
            return bo.toByteArray();
        } catch (Throwable e) {
            return null;
        }
    }

    public static String runText(String cmd, int timeoutSec) {
        byte[] b = run(cmd, 8 * 1024 * 1024, timeoutSec);
        return b == null ? null : new String(b);
    }

    public static boolean hasRoot() {
        String s = runText("id", 10);
        return s != null && s.contains("uid=0");
    }

    public static int findPid(String pkg) {
        String s = runText("pidof " + pkg, 10);
        if (s != null) {
            for (String tok : s.trim().split("\\s+")) {
                try { return Integer.parseInt(tok); } catch (Throwable e) { }
            }
        }
        s = runText("ps -A -o PID,NAME", 10);
        if (s != null) {
            for (String line : s.split("\n")) {
                String[] a = line.trim().split("\\s+");
                if (a.length >= 2 && a[1].equals(pkg)) {
                    try { return Integer.parseInt(a[0]); } catch (Throwable e) { }
                }
            }
        }
        return -1;
    }

    public static List<Region> maps(int pid) {
        List<Region> out = new ArrayList<Region>();
        String s = runText("cat /proc/" + pid + "/maps", 20);
        if (s == null) return out;
        for (String line : s.split("\n")) {
            String[] a = line.trim().split("\\s+", 6);
            if (a.length < 5) continue;
            try {
                String[] r = a[0].split("-");
                Region g = new Region();
                g.start = Long.parseUnsignedLong(r[0], 16);
                g.end = Long.parseUnsignedLong(r[1], 16);
                g.perms = a[1];
                g.path = a.length >= 6 ? a[5] : "";
                out.add(g);
            } catch (Throwable e) { }
        }
        return out;
    }

    /** يقرأ len بايت من start (لازم start مضاعف 4096) بواسطة dd */
    public static byte[] readMem(int pid, long start, long len) {
        long skip = start / 4096L;
        long count = (len + 4095L) / 4096L;
        return run("dd if=/proc/" + pid + "/mem bs=4096 skip=" + skip + " count=" + count + " 2>/dev/null",
                (int) Math.min(len + 4096L, 64L * 1024 * 1024), 30);
    }

    public static void writeRootFile(String path, String text) {
        try {
            Process p = new ProcessBuilder("su", "-c", "cat > '" + path + "'").start();
            p.getOutputStream().write(text.getBytes("UTF-8"));
            p.getOutputStream().close();
            p.waitFor(10, TimeUnit.SECONDS);
        } catch (Throwable e) { }
    }

    // ---------- التحليل ----------
    private static final long CHUNK = 8L * 1024 * 1024;
    private static final long BUDGET = 160L * 1024 * 1024;

    public static Diag analyze(String header, List<Region> kgsl, Reader rd) {
        Diag d = new Diag();
        StringBuilder sb = new StringBuilder(header);
        sb.append("مناطق كرت الشاشة: ").append(kgsl.size()).append("\n");
        List<Region> rs = new ArrayList<Region>(kgsl);
        Collections.sort(rs, new Comparator<Region>() {
            @Override public int compare(Region a, Region b) { return Long.compare(a.size(), b.size()); }
        });
        for (int i = 0; i < Math.min(rs.size(), 25); i++) {
            Region r = rs.get(i);
            sb.append(String.format("  0x%X - 0x%X  %s  %.1fMB  %s%n", r.start, r.end, r.perms, r.size() / 1048576.0, r.path));
        }

        TreeMap<Long, QuadParser.Quad> all = new TreeMap<Long, QuadParser.Quad>();
        long read = 0;
        for (Region r : rs) {
            if (read >= BUDGET) break;
            if (!r.perms.startsWith("r")) continue;
            for (long off = 0; off < r.size() && read < BUDGET; off += CHUNK) {
                long len = Math.min(CHUNK + 4096L, r.size() - off);
                byte[] b = rd.read(r.start + off, len);
                if (b == null || b.length < 100) continue;
                read += b.length;
                List<QuadParser.Quad> qs = QuadParser.parse(b, b.length, r.start + off, 6f, 4000f);
                for (QuadParser.Quad q : qs) all.put(q.addr, q);
            }
        }
        sb.append(String.format("المقروء: %.1fMB | مستطيلات رسم: %d%n", read / 1048576.0, all.size()));

        // أكثر حجم مربع شيوعاً بين 20 و 90 بكسل = غالباً الكرة
        Map<Integer, Integer> hist = new HashMap<Integer, Integer>();
        for (QuadParser.Quad q : all.values()) {
            if (q.axis && Math.abs(q.w - q.h) < 1f && q.w >= 20f && q.w <= 90f) {
                int key = Math.round(q.w);
                Integer c = hist.get(key);
                hist.put(key, c == null ? 1 : c + 1);
            }
        }
        int bestKey = -1, bestCnt = 0;
        for (Map.Entry<Integer, Integer> e : hist.entrySet()) {
            int sum = e.getValue();
            Integer a = hist.get(e.getKey() - 1), c = hist.get(e.getKey() + 1);
            if (a != null) sum += a;
            if (c != null) sum += c;
            if (sum > bestCnt) { bestCnt = sum; bestKey = e.getKey(); }
        }
        sb.append("توزيع أحجام المربعات (حجم:عدد): ");
        List<Integer> keys = new ArrayList<Integer>(hist.keySet());
        Collections.sort(keys);
        for (int k : keys) sb.append(k).append(":").append(hist.get(k)).append(" ");
        sb.append("\n");

        if (bestKey > 0 && bestCnt >= 6) {
            float S = bestKey;
            List<QuadParser.Quad> balls = new ArrayList<QuadParser.Quad>();
            for (QuadParser.Quad q : all.values()) {
                if (q.axis && Math.abs(q.w - q.h) < 1f && Math.abs(q.w - S) <= 0.1f * S) balls.add(q);
            }
            long mn = Long.MAX_VALUE, mx = 0;
            for (QuadParser.Quad q : balls) { mn = Math.min(mn, q.addr); mx = Math.max(mx, q.addr); }
            long start = (mn - 4096L) & ~4095L;
            long len = Math.min(((mx + 4096L + 80L) & ~4095L) - start + 4096L, 8L * 1024 * 1024);
            d.hot = true; d.hotStart = start; d.hotLen = len; d.ballSize = S;
            sb.append(String.format("حجم الكرة المحتمل: %.0f بكسل | عدد المربعات: %d | نافذة القراءة: 0x%X (%d KB)%n",
                    S, balls.size(), start, len / 1024));
            sb.append("أول 60 مربع بحجم الكرة (العنوان | المركز | u,v):\n");
            for (int i = 0; i < Math.min(60, balls.size()); i++) {
                QuadParser.Quad q = balls.get(i);
                sb.append(String.format("  0x%X | (%.1f, %.1f) | u[%.3f-%.3f] v[%.3f-%.3f]%n", q.addr, q.cx, q.cy, q.u0, q.u1, q.v0, q.v1));
            }
        } else {
            sb.append("ما لقيت مربعات بحجم الكرة (يمكن ما فيه لعبة شغّالة قدامك أو الصيغة مختلفة).\n");
        }

        // مستطيلات طويلة (عصا التصويب غالباً)
        sb.append("مستطيلات طويلة (نسبة > 8): \n");
        int shown = 0;
        for (QuadParser.Quad q : all.values()) {
            float lo = Math.min(q.w, q.h), hi = Math.max(q.w, q.h);
            if (lo >= 6f && hi / lo > 8f && shown < 15) {
                sb.append(String.format("  0x%X | مركز (%.1f, %.1f) | %.1fx%.1f | زاوية %.2f°%n", q.addr, q.cx, q.cy, q.w, q.h, q.angle));
                shown++;
            }
        }
        d.report = sb.toString();
        return d;
    }

    public static Diag diagnose(String pkg) {
        StringBuilder h = new StringBuilder("=== PoolTrainer: اختبار الذاكرة (روت) ===\n");
        String id = runText("id", 10);
        h.append("su: ").append(id == null ? "ما فيه صلاحية root" : id.trim()).append("\n");
        Diag d = new Diag();
        if (id == null || !id.contains("uid=0")) { d.report = h.toString(); return d; }
        final int pid = findPid(pkg);
        h.append("اللعبة: ").append(pkg).append(" | pid=").append(pid).append("\n");
        if (pid <= 0) { d.report = h.toString() + "اللعبة مو شغّالة.\n"; return d; }
        List<Region> all = maps(pid);
        List<Region> kgsl = new ArrayList<Region>();
        for (Region r : all) if (r.path.contains("kgsl")) kgsl.add(r);
        return analyze(h.toString(), kgsl, new Reader() {
            @Override public byte[] read(long start, long len) { return readMem(pid, start, len); }
        });
    }

    /** مراكز الكرات من النافذة الساخنة (بكسلات الشاشة) */
    public static List<float[]> readBalls(int pid, long start, long len, float size) {
        byte[] b = readMem(pid, start, len);
        if (b == null || b.length < 100) return null;
        List<QuadParser.Quad> qs = QuadParser.parse(b, b.length, start, size * 0.9f, size * 1.1f);
        List<float[]> out = new ArrayList<float[]>();
        for (QuadParser.Quad q : qs) {
            if (q.axis && Math.abs(q.w - q.h) < 1f) out.add(new float[]{q.cx, q.cy});
        }
        return out;
    }
}
