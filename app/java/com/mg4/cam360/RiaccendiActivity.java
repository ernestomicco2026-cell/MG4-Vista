package com.mg4.cam360;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 0.0.4: finestra «La telecamera originale è rimasta spenta da un'app che è stata tolta. La riaccendo?» con
 * «Riaccendi» e «Non ora», nello stile delle conferme delle impostazioni. Si riaccende solo con «Riaccendi».
 * Chiusa senza scelta (Home, altra app) vale come «Non ora».
 */
public final class RiaccendiActivity extends Activity {
    private boolean decided;
    private Theme t;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        L.init(this, Store.language(this));
        t = Theme.resolve(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(t.day ? 0x66000000 : 0x99000000);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(t.panel);
        bg.setCornerRadius(dp(28));
        box.setBackground(bg);
        box.setPadding(dp(40), dp(34), dp(40), dp(30));
        box.addView(text(L.s(R.string.rl_title), 30, t.text, true));
        TextView body = text(L.s(R.string.rl_body), 19, t.sub, false);
        body.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(16);
        box.addView(body, bp);
        TextView result = text("", 18, t.sub, false);
        result.setVisibility(View.GONE);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(14);
        box.addView(result, rp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView later = button(L.s(R.string.rl_later), false);
        TextView yes = button(L.s(R.string.rl_yes), true);
        btns.addView(later, new LinearLayout.LayoutParams(-2, dp(60)));
        LinearLayout.LayoutParams yp = new LinearLayout.LayoutParams(-2, dp(60));
        yp.leftMargin = dp(12);
        btns.addView(yes, yp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(26);
        box.addView(btns, lp);

        later.setOnClickListener(v -> {
            decided = true;
            Riaccensione.later(this, "non ora");
            finish();
        });
        yes.setOnClickListener(v -> {
            if (decided) return;
            decided = true;
            later.setVisibility(View.GONE);
            yes.setEnabled(false);
            // una sola riaccensione, poi controllo (in un thread: chiamate al sistema)
            new Thread(() -> {
                boolean ok = Riaccensione.accept(getApplicationContext());
                runOnUiThread(() -> {
                    result.setText(L.s(ok ? R.string.rl_done : R.string.rl_fail));
                    result.setTextColor(ok ? t.ok : t.warn);
                    result.setVisibility(View.VISIBLE);
                    yes.setText(L.s(R.string.b_close));
                    yes.setEnabled(true);
                    yes.setOnClickListener(x -> finish());
                });
            }, "mg4-vista-riaccensione").start();
        });
        root.addView(box, new FrameLayout.LayoutParams(dp(820), -2, Gravity.CENTER));
        setContentView(root);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // chiusa senza scelta: vale come «Non ora» (la finestra non torna prima di un giorno)
        if (!decided) {
            decided = true;
            Riaccensione.later(this, "chiusa senza scelta");
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (!decided) {
            decided = true;
            Riaccensione.later(this, "non ora (indietro)");
        }
        finish();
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
        TextView v = text(s, 20, primary ? t.panel : t.text, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(26), 0, dp(26), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary ? t.text : t.chip);
        g.setCornerRadius(dp(16));
        v.setBackground(g);
        v.setClickable(true);
        return v;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
