package com.mg4.cam360;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * 0.0.1: schermata della sentinella. Schermo scuro (luminosità bassa, consumo minimo) con un avviso grande e leggibile
 * da fuori: "Sentinella attiva: questa auto registra le telecamere". Durante il conto alla rovescia spiega cosa fare
 * (uscire con la chiave senza chiudere con la chiave); con la sola retrocamera lo dice chiaro. Dentro c'è il pulsante
 * per fermarla. Al ritorno (auto aperta) mostra il riepilogo ("3 eventi mentre eri via").
 */
public final class SentinellaActivity extends Activity {
    private static WeakReference<SentinellaActivity> current = new WeakReference<>(null);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Face face;
    private boolean summary;

    static void show(Context c) {
        try {
            c.startActivity(new Intent(c, SentinellaActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) {
            Store.log(c, "sentinella: schermata non aperta " + e);
        }
    }

    /** Fine della sentinella: riepilogo se chi era via è tornato, altrimenti si chiude. */
    static void finished(boolean showSummary) {
        new Handler(Looper.getMainLooper()).post(() -> {
            SentinellaActivity a = current.get();
            if (a == null || a.isFinishing()) return;
            if (showSummary) {
                a.summary = true;
                a.setBrightness(-1f);
                a.face.invalidate();
                a.ui.postDelayed(a::finish, 15_000);
            } else a.finish();
        });
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        current = new WeakReference<>(this);
        L.init(this, Store.language(this));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setBrightness(0.25f);
        face = new Face(this);
        setContentView(face);
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        ui.post(tick);
    }

    private void setBrightness(float v) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = v;
        getWindow().setAttributes(lp);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (face != null) face.invalidate();
            if (!summary && !Sentinella.active()) {
                finish();
                return;
            }
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // si esce solo con "Ferma" (il tasto indietro non deve fermarla per sbaglio)
        if (summary) finish();
    }

    private final class Face extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF stop = new RectF();
        private final boolean rearOnly;

        Face(Context c) {
            super(c);
            rearOnly = Dotazione.rearOnly(c);
            t.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), u = Math.max(0.5f, h / 720f);
            c.drawColor(0xFF000000);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            if (summary) {
                t.setColor(0xFFF2F3F5);
                t.setTextSize(54 * u);
                c.drawText(L.s(R.string.sn_ended), w / 2, h * 0.36f, t);
                t.setTextSize(36 * u);
                t.setColor(0xFF9BA1A9);
                String s = Store.sentinelSummary(getContext());
                if (!s.isEmpty()) c.drawText(s, w / 2, h * 0.52f, t);
                t.setTextSize(24 * u);
                c.drawText(L.s(R.string.sn_clips_where), w / 2, h * 0.64f, t);
                button(c, L.s(R.string.b_close), w, h, u);
                return;
            }
            boolean countdown = Sentinella.phase == Sentinella.PHASE_COUNTDOWN;
            // pallino rosso "REC" e titolo grande, leggibile da fuori
            p.setColor(0xFFE5484D);
            c.drawCircle(w / 2 - 330 * u, h * 0.22f - 18 * u, 18 * u, p);
            t.setColor(0xFFE5484D);
            t.setTextSize(64 * u);
            c.drawText(L.s(R.string.sn_title).toUpperCase(L.locale()), w / 2 + 20 * u, h * 0.22f, t);
            t.setColor(0xFFF2F3F5);
            t.setTextSize(46 * u);
            c.drawText(L.s(R.string.sn_banner), w / 2, h * 0.38f, t);
            t.setTextSize(26 * u);
            t.setColor(0xFF9BA1A9);
            if (countdown) {
                long left = Math.max(0, (Sentinella.countdownEnd - System.currentTimeMillis()) / 1000);
                c.drawText(L.f(R.string.sn_countdown, left), w / 2, h * 0.52f, t);
                c.drawText(L.s(R.string.sn_leave), w / 2, h * 0.60f, t);
            } else {
                long left = Math.max(0, (Sentinella.endsAt - System.currentTimeMillis()) / 60000);
                c.drawText(String.format(Locale.US, "%s · %d:%02d", L.s(R.string.sn_left), left / 60, left % 60), w / 2, h * 0.52f, t);
                c.drawText(L.f(R.string.sn_events, Sentinella.events), w / 2, h * 0.60f, t);
            }
            if (rearOnly) {
                t.setColor(0xFFFFB020);
                c.drawText(L.s(R.string.sn_rear_only), w / 2, h * 0.68f, t);
            }
            button(c, L.s(countdown ? R.string.sn_cancel : R.string.sn_stop), w, h, u);
        }

        private void button(Canvas c, String s, float w, float h, float u) {
            t.setTextSize(26 * u);
            float bw = t.measureText(s) + 80 * u, bh = 70 * u;
            stop.set(w / 2 - bw / 2, h * 0.80f - bh / 2, w / 2 + bw / 2, h * 0.80f + bh / 2);
            p.setColor(0xFF1E2126);
            c.drawRoundRect(stop, 18 * u, 18 * u, p);
            t.setColor(0xFFF2F3F5);
            c.drawText(s, stop.centerX(), stop.centerY() + 9 * u, t);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP && stop.contains(e.getX(), e.getY())) {
                if (summary) finish();
                else Sentinella.stop(getContext(), Sentinella.phase == Sentinella.PHASE_COUNTDOWN ? Sentinella.END_CANCEL : Sentinella.END_USER);
            }
            return true;
        }
    }
}
