package com.pooltrainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.List;

/** يرسم مسار الكرة فوق اللعبة. شفاف ولا يلمس اللمس. */
public class OverlayView extends View {

    public static class Frame {
        public float sx = 1f, sy = 1f;
        public float offX = 0f, offY = 0f;       // إزاحة يدوية بالبكسل لمعايرة التطابق          // مقياس من الصورة الملتقطة إلى الشاشة
        public List<TrajectoryPredictor.Seg> segs;
        public Detector.Result det;
        public boolean debug, showObj;
    }

    private volatile Frame frame;
    private final Paint pCue = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pObj = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pAfter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pPocket = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDbg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        int[] cols = {0xFF00E5FF, 0xFFFFA000, 0xFFFF40FF, 0xFF00E676, 0xFFFFEB3B};
        Paint[] ps = {pCue, pObj, pAfter, pPocket, pDbg};
        for (int i = 0; i < ps.length; i++) {
            ps[i].setColor(cols[i]);
            ps[i].setStyle(Paint.Style.STROKE);
            ps[i].setStrokeWidth(2.2f * d);
            ps[i].setStrokeCap(Paint.Cap.ROUND);
        }
        pText.setColor(0xFFFFFF00);
        pText.setTextSize(14 * d);
    }

    public void setFrame(Frame f) {
        frame = f;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        Frame f = frame;
        if (f == null) return;
        if (f.segs != null) {
            int i = 0;
            for (TrajectoryPredictor.Seg s : f.segs) {
                // الخط الأول ترسمه اللعبة نفسها، ما نرسم فوقه عشان ما نخرّب الكشف
                if (i++ == 0) continue;
                if (s.type == TrajectoryPredictor.GHOST) continue;
                Paint p = pCue;
                if (s.type == TrajectoryPredictor.OBJECT) p = pObj;
                else if (s.type == TrajectoryPredictor.CUE_AFTER) p = pAfter;
                if ((s.type == TrajectoryPredictor.OBJECT || s.type == TrajectoryPredictor.CUE_AFTER) && !f.showObj) continue;
                c.drawLine(s.x1 * f.sx + f.offX, s.y1 * f.sy + f.offY, s.x2 * f.sx + f.offX, s.y2 * f.sy + f.offY, p);
                if (s.pocketed) {
                    float rr = (f.det != null ? f.det.r : 12f) * f.sx * 1.2f;
                    c.drawCircle(s.x2 * f.sx + f.offX, s.y2 * f.sy + f.offY, rr, pPocket);
                }
            }
        }
        if (f.debug && f.det != null) {
            Detector.Result d = f.det;
            if (d.tableOk) {
                c.drawRect(d.L * f.sx, d.T * f.sy, d.R * f.sx, d.B * f.sy, pDbg);
                for (float[] b : d.balls) c.drawCircle(b[0] * f.sx, b[1] * f.sy, d.r * f.sx, pObj);
            }
            if (d.cueOk) c.drawCircle(d.cx * f.sx, d.cy * f.sy, d.r * f.sx, pCue);
            String t = "table=" + d.tableOk + " cue=" + d.cueOk + " aim=" + d.aimOk
                    + " ring=" + d.ringOk + " balls=" + d.balls.size() + " " + d.note;
            c.drawText(t, 20f, 120f, pText);
        }
    }
}
