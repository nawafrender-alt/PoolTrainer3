package com.pooltrainer;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private SharedPreferences sp;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("cfg", Context.MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        }

        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        sv.addView(root);
        setContentView(sv);
        sv.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView title = new TextView(this);
        title.setText("مساعد تدريب البلياردو");
        title.setTextSize(22);
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("١) اسمح بالعرض فوق التطبيقات.\n"
                + "٢) اضغط تشغيل واختر «الشاشة بالكامل» (مو تطبيق واحد).\n"
                + "٣) ارجع للعبة وصوّب: يطلع لك مسار البيضاء بعد الاصطدام وارتداد الكرة المضروبة.\n"
                + "الخط الأول ترسمه اللعبة نفسها، المساعد يكمّله بعده.");
        help.setPadding(0, dp(8), 0, dp(12));
        root.addView(help);

        addButton(root, "١) السماح بالعرض فوق التطبيقات", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        addButton(root, "٢) تشغيل المساعد", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "أول شي اضغط الزر ١ واسمح بالعرض فوق التطبيقات", Toast.LENGTH_LONG).show();
                    return;
                }
                MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                startActivityForResult(mpm.createScreenCaptureIntent(), 1);
            }
        });
        addButton(root, "إيقاف", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent s = new Intent(MainActivity.this, CaptureService.class);
                s.setAction("STOP");
                startService(s);
                Toast.makeText(MainActivity.this, "تم الإيقاف", Toast.LENGTH_SHORT).show();
            }
        });

        addButton(root, "٣) اختبار الذاكرة (يحتاج روت، واللعبة شغّالة)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(MainActivity.this, "جاري الاختبار... وافق على طلب الروت وانتظر دقيقة", Toast.LENGTH_LONG).show();
                new Thread(new Runnable() {
                    @Override public void run() {
                        String msg;
                        try {
                            RootMem.Diag d = RootMem.diagnose("com.plato.android.mena");
                            if (d.hot) {
                                sp.edit().putString("hotStart", Long.toString(d.hotStart)).putLong("hotLen", d.hotLen)
                                        .putFloat("ballSize", d.ballSize).apply();
                            }
                            RootMem.writeRootFile("/sdcard/Download/pooltrainer_mem.txt", d.report);
                            msg = d.hot ? "✅ لقيت بيانات الكرات. التقرير: Download/pooltrainer_mem.txt"
                                        : "ما لقيت بيانات الكرات. التقرير: Download/pooltrainer_mem.txt";
                        } catch (Throwable t) {
                            msg = "فشل: " + t;
                        }
                        final String m = msg;
                        runOnUiThread(new Runnable() {
                            @Override public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); }
                        });
                    }
                }).start();
            }
        });

        TextView set = new TextView(this);
        set.setText("\nالضبط (يتحدّث مباشرة وانت تلعب):");
        set.setTextSize(18);
        root.addView(set);

        addSeek(root, "عدد الارتدادات", "bounces", 6, 3);
        addSeek(root, "مصدر الكرات (٠ شاشة فقط، ١ تلقائي، ٢ ذاكرة)", "src", 2, 1);
        addSeek(root, "قوة الضربة المتوقعة = طول المسارات (٥٠ متوسطة)", "power", 100, 50);
        addSeek(root, "طاقة ارتداد الجدار (أقل = الخط يقصر بعد كل ارتداد)", "wallE", 50, 40);
        addSeek(root, "زاوية ارتداد الجدار (زِد لو الكرة الحقيقية تنحرف أكثر مع الجدار)", "wallKt", 40, 30);
        addSeek(root, "إزاحة الرسم أفقياً (٢٠ = بدون)", "offx", 40, 20);
        addSeek(root, "إزاحة الرسم عمودياً (٢٠ = بدون)", "offy", 40, 20);
        addSeek(root, "حجم الكرة (٣٠ = تلقائي، زِد لو الدوائر صغيرة)", "radius", 60, 30);
        addSeek(root, "حافة الجدار (٢٠ = تلقائي، زِد لو الخط يعدّي الجدار)", "wall", 40, 20);
        addCheck(root, "خطوط طويلة دائماً (تتجاهل قوة الضربة)", "long", true);
        addCheck(root, "إظهار مسار الكرة المضروبة والبيضاء بعد الاصطدام", "obj", true);
        addCheck(root, "وضع التصحيح (يرسم اللي كشفه: الطاولة والكرات)", "debug", false);
    }

    private void addButton(LinearLayout root, String text, View.OnClickListener l) {
        Button bt = new Button(this);
        bt.setText(text);
        bt.setOnClickListener(l);
        root.addView(bt);
    }

    private void addSeek(LinearLayout root, final String label, final String key, int max, int def) {
        final TextView tv = new TextView(this);
        tv.setText(label + ": " + sp.getInt(key, def));
        tv.setPadding(0, dp(12), 0, 0);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(sp.getInt(key, def));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                sp.edit().putInt(key, p).apply();
                tv.setText(label + ": " + p);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(tv);
        root.addView(sb);
    }

    private void addCheck(LinearLayout root, String label, final String key, boolean def) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setChecked(sp.getBoolean(key, def));
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean on) {
                sp.edit().putBoolean(key, on).apply();
            }
        });
        root.addView(cb);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && res == RESULT_OK && data != null) {
            Intent s = new Intent(this, CaptureService.class);
            s.putExtra("code", res);
            s.putExtra("data", data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
            Toast.makeText(this, "شغّال، ارجع للعبة", Toast.LENGTH_SHORT).show();
            moveTaskToBack(true);
        }
    }
}
