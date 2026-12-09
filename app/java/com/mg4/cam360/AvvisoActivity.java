package com.mg4.cam360;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 0.0.6: schermata a tutto schermo dell'avviso di sicurezza, con la palette MG4 di Vista.
 * <ul>
 *   <li>«Accetto» si abilita dopo 5 secondi (conto alla rovescia nel pulsante);</li>
 *   <li>«Non accetto» chiude l'app e lascia tutto all'originale; alla prossima apertura l'avviso torna;</li>
 *   <li>sotto, «Disinstalla MG4 Vista» in rosso, come in Sistema;</li>
 *   <li>da Impostazioni → Sistema si rilegge ({@link #EXTRA_READ}): se è già accettato c'è solo «Chiudi».</li>
 * </ul>
 * Dopo «Accetto» si apre la schermata di MG4 Vista ({@link #EXTRA_THEN_OPEN}).
 */
public final class AvvisoActivity extends Activity {
    static final String EXTRA_READ = "rileggi", EXTRA_THEN_OPEN = "poi_apri";
    static final int WAIT_S = 5;
    /** Blu MG4 (riga dell'icona di MG4 Vista). */
    static final int BLUE = 0xFF4FB3FF;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Theme t;
    private int left = WAIT_S;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        L.init(this, Store.language(this));
        t = Theme.resolve(this);
        boolean already = Avviso.accepted(this);
        boolean read = getIntent().getBooleanExtra(EXTRA_READ, false) && already;
        Store.put(this, "avviso.sicurezza", read ? "riletto dalle impostazioni" : "mostrato");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(t.bg);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(t.panel);
        bg.setCornerRadius(dp(28));
        card.setBackground(bg);
        card.setPadding(dp(44), dp(30), dp(44), dp(24));

        if (!read) card.addView(alphaStrip(), new LinearLayout.LayoutParams(-1, -2));   // 0.0.6: solo all'installazione
        TextView title = text(L.s(R.string.av_title), 30, t.text, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        if (!read) tlp.topMargin = dp(16);
        card.addView(title, tlp);
        if (already) {
            TextView when = text(L.f(R.string.av_accepted_on, Avviso.acceptedOn(this)), 15, t.sub, false);
            card.addView(when);
        }
        ScrollView sv = new ScrollView(this);
        TextView body = text(L.s(R.string.av_body), 18, t.text, false);
        body.setLineSpacing(dp(3), 1f);
        sv.addView(body);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1f);
        sp.topMargin = dp(14);
        card.addView(sv, sp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(18);
        card.addView(row, rp);

        if (read) {
            TextView close = button(L.s(R.string.b_close), true);
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            row.addView(close, new LinearLayout.LayoutParams(-2, dp(60)));
            close.setOnClickListener(v -> back());
        } else {
            TextView uninstall = text(L.s(R.string.s_uninstall), 17, t.stop, true);
            uninstall.setPadding(0, dp(12), dp(20), dp(12));
            uninstall.setClickable(true);
            uninstall.setOnClickListener(v -> uninstall());
            row.addView(uninstall, new LinearLayout.LayoutParams(-2, -2));
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            TextView no = button(L.s(R.string.av_decline), false);
            TextView yes = button(L.f(R.string.av_accept_wait, WAIT_S), true);
            yes.setEnabled(false);
            yes.setAlpha(0.45f);
            row.addView(no, new LinearLayout.LayoutParams(-2, dp(60)));
            LinearLayout.LayoutParams yp = new LinearLayout.LayoutParams(-2, dp(60));
            yp.leftMargin = dp(12);
            row.addView(yes, yp);
            no.setOnClickListener(v -> decline());
            yes.setOnClickListener(v -> {
                Avviso.accept(this);
                back();
            });
            // conto alla rovescia: «Accetto» solo dopo che il testo è stato mostrato per 5 secondi
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    left--;
                    if (left > 0) {
                        yes.setText(L.f(R.string.av_accept_wait, left));
                        h.postDelayed(this, 1000);
                    } else {
                        yes.setText(L.s(R.string.av_accept));
                        yes.setEnabled(true);
                        yes.setAlpha(1f);
                    }
                }
            }, 1000);
        }
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -1);
        cp.setMargins(dp(60), dp(26), dp(60), dp(26));
        root.addView(card, cp);
        setContentView(root);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (Avviso.accepted(this)) back();
        else decline();
    }

    /**
     * Uscita con l'avviso accettato: se l'avviso è stato aperto dalla schermata (primo avvio o Impostazioni → Sistema,
     * che chiudendosi lascia il posto all'avviso) si torna a MG4 Vista, altrimenti si chiude e basta.
     */
    private void back() {
        if (getIntent().getBooleanExtra(EXTRA_THEN_OPEN, false)) {
            try {
                startActivity(new Intent(this, Cam360Activity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(Cam360Activity.EXTRA_WHY, "dopo l'avviso di sicurezza"));
            } catch (Throwable ignored) {
            }
        }
        finish();
    }

    /** «Non accetto»: tutto all'originale, l'app si chiude; l'avviso torna alla prossima apertura. */
    private void decline() {
        Store.put(this, "avviso.sicurezza", "non accettato: resta la telecamera originale");
        Avviso.check(this);
        finishAffinity();
    }

    /** Come «Disinstalla» in Impostazioni → Sistema: prima l'originale com'era, poi la richiesta di Android. */
    private void uninstall() {
        Store.put(this, "avviso.sicurezza", "disinstallazione chiesta dall'avviso");
        try {
            Original.repair(this, "Disinstalla dall'avviso di sicurezza", true);
            Anteprima.closeAll(this, "disinstallazione");
            stopService(new Intent(this, ReverseService.class));
            Original.release(this, "Disinstalla dall'avviso (servizio fermato)", true);
        } catch (Throwable ignored) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) {
            Store.log(this, "richiesta di disinstallazione non aperta: " + e);
        }
        finishAffinity();
    }

    /** 0.0.6: striscia ambra «ALPHA · può essere pericolosa», uguale a quella fissa della schermata. */
    private View alphaStrip() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.HORIZONTAL);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setPadding(dp(12), dp(6), dp(12), dp(6));
        s.setMinimumHeight(dp(44));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF3A2A08);
        bg.setStroke(Math.max(1, dp(1.5f)), 0xFFC98A12);
        bg.setCornerRadius(dp(10));
        s.setBackground(bg);
        TextView badge = text(L.s(R.string.alpha_badge), 15, 0xFF2A1A00, true);
        badge.setPadding(dp(9), dp(2), dp(9), dp(2));
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(0xFFFFB020);
        bb.setCornerRadius(dp(6));
        badge.setBackground(bb);
        s.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        TextView warn = text("\u26A0", 18, 0xFFFFD27A, true);
        warn.setPadding(dp(12), 0, dp(10), 0);
        s.addView(warn, new LinearLayout.LayoutParams(-2, -2));
        TextView msg = text(L.s(R.string.alpha_strip), 16, 0xFFFFD27A, false);
        msg.setSingleLine(false);
        msg.setMaxLines(2);
        s.addView(msg, new LinearLayout.LayoutParams(0, -2, 1f));
        return s;
    }

    private TextView text(String s, float sizeDp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }

    private TextView button(String s, boolean primary) {
        TextView v = text(s, 20, primary ? 0xFF0A0B0D : t.text, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(30), 0, dp(30), 0);
        v.setMinWidth(dp(200));
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary ? BLUE : t.chip);
        g.setCornerRadius(dp(16));
        v.setBackground(g);
        v.setClickable(true);
        return v;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
