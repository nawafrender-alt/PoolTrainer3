package com.pooltrainer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** فقاعة 🎱 قابلة للسحب فوق اللعبة، تضغطها تفتح قائمة تحكم سريعة. */
public class FloatingMenu {

    private final Context ctx;
    private final WindowManager wm;
    private final SharedPreferences sp;
    private final Runnable onStop, onMemTest;
    private final float d;
    private TextView bubble;
    private LinearLayout panel;
    private WindowManager.LayoutParams bp, pp;
    private boolean open = false;

    public FloatingMenu(Context c, WindowManager wm, SharedPreferences sp, Runnable onStop, Runnable onMemTest) {
        this.ctx = c;
        this.wm = wm;
        this.sp = sp;
        this.onStop = onStop;
        this.onMemTest = onMemTest;
        this.d = c.getResources().getDisplayMetrics().density;
    }

    private WindowManager.LayoutParams lp(int x, int y) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                            : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = x;
        p.y = y;
        return p;
    }

    public void show() {
        bubble = new TextView(ctx);
        bubble.setText("🎱");
        bubble.setTextSize(22);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xCC202020);
        bubble.setBackground(g);
        bp = lp(Math.round(6 * d), Math.round(120 * d));
        bp.width = Math.round(46 * d);
        bp.height = Math.round(46 * d);
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float rx, ry;
            int sx0, sy0;
            boolean moved;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        rx = e.getRawX(); ry = e.getRawY();
                        sx0 = bp.x; sy0 = bp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - rx, dy = e.getRawY() - ry;
                        if (Math.abs(dx) > 8 * d || Math.abs(dy) > 8 * d) moved = true;
                        if (moved) {
                            bp.x = sx0 + Math.round(dx);
                            bp.y = sy0 + Math.round(dy);
                            try {
                                wm.updateViewLayout(bubble, bp);
                                if (open) {
                                    pp.x = bp.x + bp.width + Math.round(6 * d);
                                    pp.y = bp.y;
                                    wm.updateViewLayout(panel, pp);
                                }
                            } catch (Throwable t) { }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!moved) toggle();
                        return true;
                    default:
                        return false;
                }
            }
        });
        wm.addView(bubble, bp);
    }

    private TextView item(String text, View.OnClickListener l) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(0xFFFFE082);
        t.setPadding(Math.round(14 * d), Math.round(9 * d), Math.round(14 * d), Math.round(9 * d));
        t.setOnClickListener(l);
        return t;
    }

    private String srcName() {
        int s = sp.getInt("src", 1);
        return s == 0 ? "شاشة فقط" : (s == 1 ? "تلقائي" : "ذاكرة");
    }

    private void toggle() {
        if (open) {
            try { wm.removeView(panel); } catch (Throwable t) { }
            open = false;
            return;
        }
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(12 * d);
        g.setColor(0xE6202020);
        panel.setBackground(g);

        panel.addView(item("⏹ إيقاف المساعد", new View.OnClickListener() {
            @Override public void onClick(View v) { onStop.run(); }
        }));

        final TextView dbg = item("", null);
        dbg.setText("🐞 التصحيح: " + (sp.getBoolean("debug", false) ? "شغّال" : "طافي"));
        dbg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean n = !sp.getBoolean("debug", false);
                sp.edit().putBoolean("debug", n).apply();
                ((TextView) v).setText("🐞 التصحيح: " + (n ? "شغّال" : "طافي"));
            }
        });
        panel.addView(dbg);

        final TextView bn = item("", null);
        bn.setText("↕ الارتدادات: " + sp.getInt("bounces", 3));
        bn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = sp.getInt("bounces", 3) + 1;
                if (n > 6) n = 1;
                sp.edit().putInt("bounces", n).apply();
                ((TextView) v).setText("↕ الارتدادات: " + n);
            }
        });
        panel.addView(bn);

        final TextView ln = item("", null);
        ln.setText("📏 خطوط طويلة: " + (sp.getBoolean("long", true) ? "نعم" : "لا"));
        ln.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean n = !sp.getBoolean("long", true);
                sp.edit().putBoolean("long", n).apply();
                ((TextView) v).setText("📏 خطوط طويلة: " + (n ? "نعم" : "لا"));
            }
        });
        panel.addView(ln);

        final TextView sr = item("", null);
        sr.setText("🧠 الكرات من: " + srcName());
        sr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = (sp.getInt("src", 1) + 1) % 3;
                sp.edit().putInt("src", n).apply();
                ((TextView) v).setText("🧠 الكرات من: " + srcName());
            }
        });
        panel.addView(sr);

        panel.addView(item("🔬 اختبار الذاكرة (روت)", new View.OnClickListener() {
            @Override public void onClick(View v) { onMemTest.run(); toggle(); }
        }));
        panel.addView(item("✖ إغلاق القائمة", new View.OnClickListener() {
            @Override public void onClick(View v) { toggle(); }
        }));

        pp = lp(bp.x + bp.width + Math.round(6 * d), bp.y);
        wm.addView(panel, pp);
        open = true;
    }

    public void remove() {
        try { if (open && panel != null) wm.removeView(panel); } catch (Throwable t) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Throwable t) { }
        open = false;
        bubble = null;
    }
}
