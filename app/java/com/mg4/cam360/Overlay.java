package com.mg4.cam360;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interfaccia in stile Tesla (palette del launcher) disegnata sopra le immagini del motore:
 * <ul>
 *   <li>pannello sinistro: marce, velocità e distanza; scheda con la vista dall'alto vera e l'auto originale sopra,
 *       con il fascio della telecamera attiva e i sensori che si accendono solo dove c'è un ostacolo;</li>
 *   <li>scheda della telecamera: selettore a pillola (Dall'alto, Anteriore, Posteriore, Sinistra, Destra), chiudi,
 *       impostazioni, linee guida, distanza e avviso di veicolo in arrivo;</li>
 *   <li>modalità "Dall'alto": la vista dall'alto ingrandita nella scheda grande, e nel pannello l'auto con i sensori;</li>
 *   <li>modalità "Ruote" (0.3.0): quattro primi piani delle ruote ricavati dalla vista dall'alto, con le distanze vere
 *       dalla fiancata (20, 50, 100 cm) e il percorso della gomma;</li>
 *   <li>traiettoria dell'auto calcolata dallo sterzo, sulle viste dall'alto (0.3.0);</li>
 *   <li>barre dei sensori dentro l'immagine della telecamera anteriore e posteriore (0.3.0).</li>
 * </ul>
 * Toccando l'auto si passa alla modalità "Dall'alto" e ritorno.
 */
final class Overlay extends View {
    interface Listener {
        void onView(int view);

        void onClose();

        void onSettings();

        void onLines();

        /** 0.0.1: pulsante della sentinella nella schermata. */
        void onSentinel();
    }

    // ---- disposizione (pixel di questa vista), impostata dall'activity
    final RectF camCard = new RectF(), birdCard = new RectF(), panel = new RectF(), info = new RectF(), zoom = new RectF();
    /** Immagine della telecamera (può uscire in alto dalla scheda: lì la copre il fondo). */
    final RectF camImage = new RectF();
    /** Riquadri della vista "Ruote": anteriore sinistra, anteriore destra, posteriore sinistra, posteriore destra. */
    final RectF[] wheelTile = {new RectF(), new RectF(), new RectF(), new RectF()};
    /** Area dei comandi: la telecamera, oppure tutto lo schermo in "Dall'alto". */
    private final RectF ua = new RectF();
    /** Auto nella vista 2D, in pixel del motore (450×640); null = posizione standard. */
    volatile float[] carBox;

    // ---- stato e dati
    volatile int view = Cam360Activity.VIEW_BACK;
    volatile int[] front = none(), rear = none();
    volatile int frontDist = CarData.NONE, rearDist = CarData.NONE, status = CarData.NONE, rctaL, rctaR;
    volatile int gear = CarData.NONE, turn;
    volatile float speed = Float.NaN;
    volatile boolean sensorsOn = true, linesOn = true;
    /** Nome della scelta delle linee (Fisse + dinamiche, Nessuna, …). */
    volatile String linesLabel = "";
    /** Gomme in bar (AS, AD, PS, PD), NaN se non lette; telecamera coperta o sporca. */
    volatile float[] tires = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};
    volatile boolean covered;
    volatile String message;
    Theme theme;
    Bitmap car;
    /** Auto di tre quarti dal modello 3D (pannello "Dall'alto"). */
    Bitmap carSide;
    /** Oltre i 15 km/h: la 360 sta per chiudersi (avviso dell'originale). */
    volatile boolean tooFast;
    /** Angolo del volante in gradi (per la traiettoria) e scelte dalle impostazioni. */
    volatile float angle = Float.NaN;
    volatile int guides = Store.GUIDES_PATH, wheelZoom = 1;
    volatile boolean camBars = true, steerInvert;
    /** 0.0.1: auto con la sola retrocamera (niente vista dall'alto, viste laterali, ruote). */
    volatile boolean rearOnly;
    /** 0.0.1: sentinella disponibile su questa auto (pulsante nella schermata). */
    volatile boolean sentinelOn;
    Listener listener;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), carR = new RectF(), tmp = new RectF(), carPx = new RectF(), area = new RectF();
    private static final RectF FULL = new RectF(0, 0, AvmEngine.TOP_W, AvmEngine.TOP_H);
    private final float[] pt = new float[2];
    private final android.graphics.DashPathEffect dash = new android.graphics.DashPathEffect(new float[]{14, 10}, 0);
    private final Path path = new Path();
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    // zone toccabili
    private final RectF hitClose = new RectF(), hitSettings = new RectF(), hitLines = new RectF(), hitCar = new RectF(),
            hitSentinel = new RectF();
    private final RectF[] hitSeg = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    /** Ordine del selettore: Dall'alto, Ruote, Anteriore, Posteriore, Sinistra, Destra. */
    static final int[] SEG_VIEW = {Cam360Activity.VIEW_TOP, Cam360Activity.VIEW_WHEELS, Cam360Activity.VIEW_FRONT,
            Cam360Activity.VIEW_BACK, Cam360Activity.VIEW_LEFT, Cam360Activity.VIEW_RIGHT};
    private static final int[] SEG_TEXT = {R.string.v_top, R.string.v_wheels, R.string.v_front, R.string.v_back,
            R.string.v_left, R.string.v_right};
    private static final int[] WHEEL_TEXT = {R.string.w_fl, R.string.w_fr, R.string.w_rl, R.string.w_rr};
    private int lastSideView = Cam360Activity.VIEW_BACK;

    Overlay(Context c) {
        super(c);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    private static int[] none() {
        return new int[]{CarData.NONE, CarData.NONE, CarData.NONE, CarData.NONE};
    }

    /** Unità: 1 a 720 pixel di altezza. */
    private float u() {
        return Math.max(0.5f, getHeight() / 720f);
    }

    // =====================================================================================================

    @Override
    protected void onDraw(Canvas c) {
        if (theme == null || camCard.width() <= 0) return;
        float u = u();
        boolean top = view == Cam360Activity.VIEW_TOP, wheels = view == Cam360Activity.VIEW_WHEELS;
        if (!top && !wheels) lastSideView = view;
        // 0.2.6: schede come il launcher: il fondo copre tutto quello che esce dalle schede (angoli arrotondati compresi)
        float rad = 28 * u;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(panel, Path.Direction.CW);
        path.addRoundRect(camCard, rad, rad, Path.Direction.CW);
        if (!birdCard.isEmpty()) path.addRoundRect(birdCard, rad, rad, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.bg);
        c.drawPath(path, p);
        ua.set(camCard);
        if (rearOnly) {
            // 0.0.1: sola retrocamera: linee che seguono lo sterzo disegnate qui (posizione indicativa), sensori
            hitCar.setEmpty();
            if (linesOn) drawRearGuides(c, u);
            if (sensorsOn && camBars) drawCamBars(c, u);
            drawCamUi(c, u, false);
            if (message != null) drawMessage(c, message, u);
            return;
        }
        if (wheels) {
            drawBird(c, u);
            drawWheels(c, u);
        } else if (!top) {
            drawBird(c, u);
            if (sensorsOn && camBars) drawCamBars(c, u);
        } else {
            // scheda piccola come i pannelli del launcher: marce, velocità e distanza
            p.setColor(theme.panel);
            c.drawRoundRect(birdCard, rad, rad, p);
            drawSideCar(c, u);
            c.save();
            c.clipRect(camCard);
            drawZoomCar(c, u);
            c.restore();
            drawInfo(c, u, true);
        }
        drawCamUi(c, u, top);
        if (message != null) drawMessage(c, message, u);
    }

    /** Angoli arrotondati delle schede (le immagini del motore sono rettangolari): si coprono col colore di fondo. */
    private void corners(Canvas c, RectF card, float rad) {
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(card.left - 1, card.top - 1, card.right + 1, card.bottom + 1, Path.Direction.CW);
        path.addRoundRect(card, rad, rad, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.bg);
        c.drawPath(path, p);
    }

    /**
     * Scheda del pannello come quelle del launcher (colore pannello, angoli arrotondati); in modalità normale ha un
     * "buco" arrotondato dove si vede la vista dall'alto del motore.
     */
    private void drawPanelCard(Canvas c, float u, boolean top) {
        float rad = 26 * u;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRoundRect(panel, rad, rad, Path.Direction.CW);
        if (!top) path.addRoundRect(birdCard, 20 * u, 20 * u, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.panel);
        c.drawPath(path, p);
    }

    /** Alone sotto l'auto come nel launcher (luce sul "pavimento"). */
    private void glow(Canvas c, RectF box) {
        float cx = box.centerX(), cy = box.centerY(), rad = Math.max(box.width(), box.height()) * 0.75f;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new android.graphics.RadialGradient(cx, cy, rad, theme.glow, theme.glow & 0x00FFFFFF,
                android.graphics.Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, p);
        p.setShader(null);
    }

    /** Rettangolo dell'auto nella vista 2D del motore (dal motore se lo fornisce, altrimenti al centro). */
    private void carInBird(RectF card, RectF out) {
        float sx = card.width() / AvmEngine.TOP_W, sy = card.height() / AvmEngine.TOP_H;
        float[] b = carBox;
        if (b != null) {
            float cx1 = (b[0] + b[2]) / 2f, cx2 = b[0] + b[2] / 2f;
            boolean ltrb = Math.abs(cx1 - AvmEngine.TOP_W / 2f) <= Math.abs(cx2 - AvmEngine.TOP_W / 2f);
            float l = b[0], t = b[1], rr = ltrb ? b[2] : b[0] + b[2], bb = ltrb ? b[3] : b[1] + b[3];
            if (rr - l > 20 && bb - t > 40 && rr <= AvmEngine.TOP_W + 1 && bb <= AvmEngine.TOP_H + 1) {
                out.set(card.left + l * sx, card.top + t * sy, card.left + rr * sx, card.top + bb * sy);
                return;
            }
        }
        float w = AvmEngine.TOP_W * 0.34f * sx, h = AvmEngine.TOP_H * 0.42f * sy;
        out.set(card.centerX() - w / 2, card.centerY() - h / 2, card.centerX() + w / 2, card.centerY() + h / 2);
    }

    private void drawBird(Canvas c, float u) {
        carInBird(birdCard, carR);
        hitCar.set(carR.left - carR.width() * 0.4f, carR.top - 20 * u, carR.right + carR.width() * 0.4f, carR.bottom + 20 * u);
        beam(c, birdCard, carR, view);
        if (guides != Store.GUIDES_ORIGINAL) {
            c.save();
            c.clipRect(birdCard);
            drawPath(c, FULL, birdCard, u * 0.7f);
            c.restore();
        }
        if (sensorsOn) sensors(c, carR, Math.max(5 * u, carR.width() * 0.07f));
        drawCarImage(c, carR);
        if (turn == 1 || turn == 2) {
            txt.setTypeface(medium);
            txt.setTextSize(17 * u);
            String s = turn == 1 ? "◀ " + L.s(R.string.st_turn) : L.s(R.string.st_turn) + " ▶";
            glassChip(c, s, birdCard.centerX(), birdCard.bottom - 50 * u, theme.ok, u);
        }
    }

    /** Auto: immagine originale (ricolorata) o sagoma disegnata. */
    private void drawCarImage(Canvas c, RectF box) {
        Bitmap b = car;
        if (b != null) {
            // l'immagine originale ha un piccolo margine trasparente: si allarga di poco per coprire il buco del motore
            float k = box.height() / b.getHeight();
            float w = b.getWidth() * k;
            tmp.set(box.centerX() - w / 2, box.top, box.centerX() + w / 2, box.bottom);
            c.drawBitmap(b, null, tmp, p);
            return;
        }
        float w = box.width(), h = box.height(), rad = w * 0.28f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFD9DCE1);
        c.drawRoundRect(box, rad, rad, p);
        p.setColor(0xFF22262C);
        r.set(box.left + w * .14f, box.top + h * .26f, box.right - w * .14f, box.top + h * .40f);
        c.drawRoundRect(r, w * .08f, w * .08f, p);
        r.set(box.left + w * .16f, box.top + h * .41f, box.right - w * .16f, box.top + h * .83f);
        c.drawRoundRect(r, w * .08f, w * .08f, p);
    }

    /** Fascio verde della telecamera attiva. */
    private void beam(Canvas c, RectF card, RectF box, int v) {
        float w = box.width(), h = box.height(), cx = box.centerX(), cy = box.centerY();
        path.reset();
        path.setFillType(Path.FillType.WINDING);
        switch (v) {
            case Cam360Activity.VIEW_FRONT:
                path.moveTo(cx, box.top + h * .08f);
                path.lineTo(cx - w * 1.1f, card.top);
                path.lineTo(cx + w * 1.1f, card.top);
                break;
            case Cam360Activity.VIEW_BACK:
                path.moveTo(cx, box.bottom - h * .08f);
                path.lineTo(cx - w * 1.1f, card.bottom);
                path.lineTo(cx + w * 1.1f, card.bottom);
                break;
            case Cam360Activity.VIEW_LEFT:
                path.moveTo(box.left + w * .1f, cy - h * .12f);
                path.lineTo(card.left, cy - h * .7f);
                path.lineTo(card.left, cy + h * .5f);
                break;
            case Cam360Activity.VIEW_RIGHT:
                path.moveTo(box.right - w * .1f, cy - h * .12f);
                path.lineTo(card.right, cy - h * .7f);
                path.lineTo(card.right, cy + h * .5f);
                break;
            default:
                return;
        }
        path.close();
        c.save();
        c.clipRect(card);
        p.setStyle(Paint.Style.FILL);
        p.setColor((theme.ok & 0x00FFFFFF) | 0x50000000);
        c.drawPath(path, p);
        c.restore();
    }

    /** Livello del sensore → fasce accese (3 vicinissimo rosso, 2 vicino giallo, 1 lontano verde), 0 = niente. */
    private static int bands(int level) {
        if (level == 1) return 3;
        if (level >= 2 && level <= 6) return 2;
        if (level >= 7 && level <= 9) return 1;
        return 0;
    }

    private int bandColor(int level) {
        return level == 1 ? theme.stop : level <= 6 ? theme.warn : theme.ok;
    }

    /** Sensori in stile Tesla: fasce attaccate al paraurti, solo dove c'è un ostacolo. */
    private void sensors(Canvas c, RectF box, float th) {
        float cx = box.centerX(), cy = box.centerY(), rx = box.width() / 2f * 0.92f, ry = box.height() / 2f * 0.97f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(th);
        for (int side = 0; side < 2; side++) {
            int[] lv = side == 0 ? front : rear;
            float start = side == 0 ? 218f : 142f;
            for (int i = 0; i < 4; i++) {
                int n = bands(lv[i]);
                if (n == 0) continue;
                int col = bandColor(lv[i]);
                for (int b = 0; b < n; b++) {
                    float g = th * 1.5f + b * th * 1.45f;
                    r.set(cx - rx - g, cy - ry - g, cx + rx + g, cy + ry + g);
                    p.setColor(b == 0 ? col : (col & 0x00FFFFFF) | ((255 - b * 70) << 24));
                    float a = side == 0 ? start + i * 26f : start - (i + 1) * 26f;
                    c.drawArc(r, a + 1.5f, 23f, false, p);
                }
            }
        }
    }

    /** Modalità "Dall'alto": nel pannello l'auto grande con i sensori e la distanza, come Tesla. */
    private void drawCarPanel(Canvas c, float u) {
        float h = panel.height() * 0.58f;
        float w = car != null ? h * car.getWidth() / car.getHeight() : h * 0.46f;
        float cx = panel.centerX() + (info.width() > 0 ? info.width() / 2f : 0f), cy = panel.centerY() + 4 * u;
        carR.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        hitCar.set(carR.left - w * 0.4f, carR.top - 30 * u, carR.right + w * 0.4f, carR.bottom + 30 * u);
        glow(c, carR);
        if (sensorsOn) sensors(c, carR, Math.max(6 * u, w * 0.08f));
        drawCarImage(c, carR);
        drawTires(c, carR, u);
    }

    /** Auto di tre quarti con l'alone del launcher, al centro del pannello "Dall'alto". */
    private void drawSideCar(Canvas c, float u) {
        Bitmap b = carSide;
        if (b == null) return;
        float w = birdCard.width() * 0.86f, h = w * b.getHeight() / b.getWidth();
        float cx = birdCard.centerX(), cy = birdCard.top + birdCard.height() * 0.45f;
        tmp.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        RectF g = new RectF(tmp.left, tmp.bottom - h * 0.35f, tmp.right, tmp.bottom + h * 0.15f);
        glow(c, g);
        c.drawBitmap(b, null, tmp, p);
    }

    /**
     * Avvisi come la 360 originale, in un riquadro del launcher sotto il selettore: ostacolo vicinissimo (rosso),
     * velocità troppo alta (la 360 si chiude), sensori di parcheggio guasti, telecamera coperta. Uno alla volta, il più
     * importante.
     */
    private void drawBanner(Canvas c, float u, float y) {
        String s = null;
        int col = theme.warn;
        if (sensorsOn && anyVeryClose()) {
            s = L.s(R.string.st_obstacle_close);
            col = theme.stop;
        } else if (tooFast) s = L.s(R.string.st_too_fast);
        else if (sensorsOn && status == 2) s = L.s(R.string.st_sensors_fail);
        else if (covered) s = L.s(R.string.st_covered);
        if (s == null) return;
        txt.setTypeface(medium);
        txt.setTextSize(18 * u);
        float w = txt.measureText(s) + 84 * u, h = 54 * u;
        r.set(ua.centerX() - w / 2, y, ua.centerX() + w / 2, y + h);
        glass(c, r, 16 * u);
        // triangolo di avviso
        float tx = r.left + 30 * u, ty = r.centerY();
        path.reset();
        path.setFillType(Path.FillType.WINDING);
        path.moveTo(tx, ty - 11 * u);
        path.lineTo(tx + 12 * u, ty + 10 * u);
        path.lineTo(tx - 12 * u, ty + 10 * u);
        path.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        c.drawPath(path, p);
        txt.setColor(theme.text);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText(s, r.left + 54 * u, r.centerY() + 6 * u, txt);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    private boolean anyVeryClose() {
        for (int[] a : new int[][]{front, rear}) for (int x : a) if (x == 1) return true;
        return false;
    }

    /** Pressione delle gomme accanto alle ruote (ambra sotto 2,1 bar, come avviso del launcher). */
    private void drawTires(Canvas c, RectF box, float u) {
        float[] t = tires;
        boolean any = false;
        for (float v : t) if (!Float.isNaN(v)) any = true;
        if (!any) return;
        txt.setTypeface(medium);
        txt.setTextSize(20 * u);
        float[][] pos = {{box.left - 44 * u, box.top + box.height() * 0.24f}, {box.right + 44 * u, box.top + box.height() * 0.24f},
                {box.left - 44 * u, box.top + box.height() * 0.78f}, {box.right + 44 * u, box.top + box.height() * 0.78f}};
        for (int i = 0; i < 4; i++) {
            if (Float.isNaN(t[i])) continue;
            txt.setColor(t[i] < 2.1f ? theme.warn : theme.text);
            c.drawText(String.format(java.util.Locale.ITALY, "%.1f", t[i]), pos[i][0], pos[i][1], txt);
            txt.setTextSize(13 * u);
            txt.setColor(theme.sub);
            c.drawText("bar", pos[i][0], pos[i][1] + 18 * u, txt);
            txt.setTextSize(20 * u);
        }
    }

    /** Modalità "Dall'alto": l'auto sopra la vista ingrandita nella scheda grande (stesso centro del motore). */
    private void drawZoomCar(Canvas c, float u) {
        carInBird(zoom, carR);
        RectF box = new RectF(carR);
        if (guides != Store.GUIDES_ORIGINAL) drawPath(c, FULL, zoom, u);
        hitCar.set(box.left - box.width() * 0.4f, box.top - 30 * u, box.right + box.width() * 0.4f, box.bottom + 30 * u);
        if (sensorsOn) sensors(c, box, Math.max(8 * u, box.width() * 0.06f));
        drawCarImage(c, box);
        drawTires(c, box, u);
    }

    /** Marce, velocità e distanza (nella colonna libera del pannello, se c'è; altrimenti sulla scheda). */
    private void drawInfo(Canvas c, float u, boolean top) {
        boolean column = top && info.width() > 160 * u;
        float x = column ? info.left + 28 * u : birdCard.left + 20 * u;
        float y = column ? info.top + 56 * u : birdCard.top + 44 * u;
        txt.setTextAlign(Paint.Align.LEFT);
        String gears = "PRND";
        int sel = gear == 1 ? 0 : gear == 2 ? 1 : gear == 3 ? 2 : gear == 4 ? 3 : -1;
        if (!column) {
            r.set(x - 12 * u, y - 34 * u, x + 260 * u, y + 14 * u);
            p.setStyle(Paint.Style.FILL);
            p.setColor(theme.overlay);
            c.drawRoundRect(r, 16 * u, 16 * u, p);
        }
        int on = theme.text, off = theme.sub;
        for (int i = 0; i < 4; i++) {
            txt.setTypeface(i == sel ? medium : regular);
            txt.setTextSize((column ? 34 : 26) * u);
            txt.setColor(i == sel ? on : off);
            c.drawText(String.valueOf(gears.charAt(i)), x, y, txt);
            x += (column ? 44 : 34) * u;
        }
        if (!Float.isNaN(speed)) {
            txt.setTypeface(regular);
            txt.setTextSize((column ? 22 : 18) * u);
            txt.setColor(off);
            if (column) c.drawText(Math.round(Math.abs(speed)) + " km/h", info.left + 28 * u, y + 40 * u, txt);
            else c.drawText(Math.round(Math.abs(speed)) + " km/h", x + 6 * u, y - 2 * u, txt);
        }
        // distanza grande (solo nella colonna; nella scheda della telecamera c'è comunque la pillola)
        if (column && sensorsOn) {
            int d = relevantDistance();
            if (d != CarData.NONE && d > 0 && d <= 250) {
                txt.setTypeface(light);
                txt.setTextSize(92 * u);
                txt.setColor(theme.text);
                String s = String.valueOf(d);
                float bx = info.left + 28 * u, by = info.bottom - 70 * u;
                c.drawText(s, bx, by, txt);
                float w = txt.measureText(s);
                txt.setTypeface(regular);
                txt.setTextSize(26 * u);
                txt.setColor(theme.sub);
                c.drawText("cm", bx + w + 10 * u, by, txt);
                p.setStyle(Paint.Style.FILL);
                p.setColor(distanceColor());
                c.drawRoundRect(bx, by + 22 * u, bx + 120 * u, by + 30 * u, 4 * u, 4 * u, p);
            }
            if (status == 2) {
                txt.setTypeface(medium);
                txt.setTextSize(18 * u);
                txt.setColor(theme.warn);
                c.drawText(L.s(R.string.st_sensors_fail), info.left + 28 * u, info.bottom - 24 * u, txt);
            }
        }
        txt.setTextAlign(Paint.Align.CENTER);
    }

    private int relevantDistance() {
        int v = view == Cam360Activity.VIEW_TOP ? lastSideView : view;
        if (v == Cam360Activity.VIEW_FRONT) return frontDist;
        if (v == Cam360Activity.VIEW_BACK) return rearDist;
        int a = frontDist, b = rearDist;
        if (a == CarData.NONE || a <= 0) return b;
        if (b == CarData.NONE || b <= 0) return a;
        return Math.min(a, b);
    }

    private int distanceColor() {
        int worst = 0;
        for (int[] a : new int[][]{front, rear})
            for (int v : a) worst = Math.max(worst, bands(v));
        return worst == 3 ? theme.stop : worst == 2 ? theme.warn : theme.ok;
    }

    private boolean anyStop() {
        int v = view == Cam360Activity.VIEW_TOP ? lastSideView : view;
        int[][] all = v == Cam360Activity.VIEW_FRONT ? new int[][]{front} : v == Cam360Activity.VIEW_BACK ? new int[][]{rear}
                : new int[][]{front, rear};
        for (int[] a : all) for (int x : a) if (x == 1) return true;
        return false;
    }

    // ---- conti tra pixel del motore e schermo

    /** Da pixel del motore (area reg della vista dall'alto) a schermo (riquadro tile). */
    private float sx(RectF reg, RectF tile, float ex) {
        return tile.left + (ex - reg.left) * tile.width() / reg.width();
    }

    private float sy(RectF reg, RectF tile, float ey) {
        return tile.top + (ey - reg.top) * tile.height() / reg.height();
    }

    /** Punto dell'auto (mm) spostato di s mm lungo la traiettoria, in coordinate dello schermo dentro pt. */
    private void screenPoint(RectF reg, RectF tile, float k, float x, float y, float s) {
        Geometry.move(k, x, y, s, pt);
        pt[0] = sx(reg, tile, Geometry.px(carPx, pt[0]));
        pt[1] = sy(reg, tile, Geometry.py(carPx, pt[1]));
    }

    /** Colore del tratto di traiettoria: primo mezzo metro rosso, fino a un metro giallo, poi verde. */
    private int pathColor(float s) {
        return s < 500 ? theme.stop : s < 1000 ? theme.warn : theme.ok;
    }

    /**
     * Traiettoria dell'auto calcolata dallo sterzo (modello a bicicletta con passo e sbalzi della MG4), sul terreno
     * della vista dall'alto: angoli del paraurti per 3 metri, traverse a 0,5, 1 e 2 metri, e in tratteggio la parte che
     * "spazza" di lato (il muso che si allarga in retromarcia, la ruota posteriore interna che taglia la curva in avanti).
     */
    private void drawPath(Canvas c, RectF reg, RectF tile, float u) {
        Geometry.carPx(carBox, carPx);
        float k = Geometry.curvature(angle, steerInvert);
        boolean rev = gear == CarData.GEAR_REVERSE;
        float dir = rev ? -1f : 1f, hx = Geometry.WIDTH / 2f;
        float edgeY = rev ? -Geometry.REAR_OVERHANG : Geometry.WHEELBASE + Geometry.FRONT_OVERHANG;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setPathEffect(null);
        float w = Math.max(3f, 5 * u);
        for (int side = -1; side <= 1; side += 2) {
            float px0 = 0, py0 = 0;
            for (int s = 0; s <= 3000; s += 100) {
                screenPoint(reg, tile, k, side * hx, edgeY, dir * s);
                if (s > 0) {
                    p.setStrokeWidth(w * 1.9f);
                    p.setColor(0x66000000);
                    c.drawLine(px0, py0, pt[0], pt[1], p);
                    p.setStrokeWidth(w);
                    p.setColor(pathColor(s - 50));
                    c.drawLine(px0, py0, pt[0], pt[1], p);
                }
                px0 = pt[0];
                py0 = pt[1];
            }
        }
        // traverse
        for (int s : new int[]{500, 1000, 2000}) {
            screenPoint(reg, tile, k, -hx, edgeY, dir * s);
            float x0 = pt[0], y0 = pt[1];
            screenPoint(reg, tile, k, hx, edgeY, dir * s);
            p.setStrokeWidth(w * 0.8f);
            p.setColor(pathColor(s - 1));
            c.drawLine(x0, y0, pt[0], pt[1], p);
        }
        // parte che spazza di lato, solo se si sterza
        if (k == 0f) return;
        p.setPathEffect(dash);
        p.setStrokeWidth(Math.max(2f, 3 * u));
        p.setColor((theme.text & 0x00FFFFFF) | 0xCC000000);
        float x, y;
        if (rev) {   // muso dal lato esterno alla curva
            x = k > 0 ? hx : -hx;
            y = Geometry.WHEELBASE + Geometry.FRONT_OVERHANG;
        } else {     // ruota posteriore dal lato interno
            x = k > 0 ? -(Geometry.TRACK / 2 + Geometry.TIRE_HALF) : Geometry.TRACK / 2 + Geometry.TIRE_HALF;
            y = 0f;
        }
        path.reset();
        for (int s = 0; s <= 3000; s += 100) {
            screenPoint(reg, tile, k, x, y, dir * s);
            if (s == 0) path.moveTo(pt[0], pt[1]);
            else path.lineTo(pt[0], pt[1]);
        }
        c.drawPath(path, p);
        p.setPathEffect(null);
    }

    // ---- vista "Ruote"

    /**
     * Quattro riquadri, uno per ruota, ritagliati dalla vista dall'alto del motore (le immagini le disegna l'activity
     * nello stesso posto). Qui: fondo della scheda tra i riquadri, auto, linee a 20/50/100 cm dalla fiancata,
     * percorso della gomma e nome della ruota.
     */
    private void drawWheels(Canvas c, float u) {
        float rad = 18 * u;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRoundRect(camCard, 28 * u, 28 * u, Path.Direction.CW);
        for (RectF t : wheelTile) path.addRoundRect(t, rad, rad, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.panel);
        c.drawPath(path, p);
        Geometry.carPx(carBox, carPx);
        boolean rev = gear == CarData.GEAR_REVERSE;
        float k = Geometry.curvature(angle, steerInvert);
        for (int i = 0; i < 4; i++) {
            RectF t = wheelTile[i];
            if (t.width() <= 0) continue;
            boolean left = i == Geometry.FL || i == Geometry.RL, frontW = i == Geometry.FL || i == Geometry.FR;
            float side = left ? -1f : 1f;
            Geometry.wheelArea(carPx, i, t.width() / t.height(), wheelZoom, area);
            c.save();
            c.clipRect(t);
            // auto
            tmp.set(sx(area, t, carPx.left), sy(area, t, carPx.top), sx(area, t, carPx.right), sy(area, t, carPx.bottom));
            drawCarImage(c, new RectF(tmp));
            // la gomma (nella vista dall'alto la copre la carrozzeria): dove sta davvero
            float wy = frontW ? Geometry.WHEELBASE : 0f;
            float gx0 = side * (Geometry.TRACK / 2 - Geometry.TIRE_HALF), gx1 = side * (Geometry.TRACK / 2 + Geometry.TIRE_HALF);
            tmp.set(sx(area, t, Geometry.px(carPx, Math.min(gx0, gx1))), sy(area, t, Geometry.py(carPx, wy + Geometry.TIRE_RADIUS)),
                    sx(area, t, Geometry.px(carPx, Math.max(gx0, gx1))), sy(area, t, Geometry.py(carPx, wy - Geometry.TIRE_RADIUS)));
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xF0202227);
            c.drawRoundRect(tmp, tmp.width() * 0.3f, tmp.width() * 0.3f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, 2 * u));
            p.setColor(theme.sub);
            c.drawRoundRect(tmp, tmp.width() * 0.3f, tmp.width() * 0.3f, p);
            // distanze dalla fiancata: vere sul terreno (la vista dall'alto è in scala)
            int[] cm = {20, 50, 100};
            int[] col = {theme.stop, theme.warn, theme.ok};
            txt.setTypeface(medium);
            txt.setTextSize(15 * u);
            for (int j = 0; j < 3; j++) {
                float x = sx(area, t, Geometry.px(carPx, side * (Geometry.WIDTH / 2 + cm[j] * 10f)));
                if (x < t.left || x > t.right) continue;
                p.setStyle(Paint.Style.STROKE);
                p.setPathEffect(dash);
                p.setStrokeWidth(Math.max(2f, 3 * u));
                p.setColor((col[j] & 0x00FFFFFF) | 0xDD000000);
                c.drawLine(x, t.top, x, t.bottom, p);
                p.setPathEffect(null);
                glassChip(c, cm[j] + " cm", x, t.top + 24 * u, col[j], u);
            }
            // percorso della gomma (bordo esterno) per un metro e mezzo, avanti o indietro secondo la marcia
            float gx = side * (Geometry.TRACK / 2 + Geometry.TIRE_HALF), gy = frontW ? Geometry.WHEELBASE : 0f;
            path.reset();
            for (int s = 0; s <= 1500; s += 75) {
                screenPoint(area, t, k, gx, gy, (rev ? -1 : 1) * s);
                if (s == 0) path.moveTo(pt[0], pt[1]);
                else path.lineTo(pt[0], pt[1]);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(Math.max(3f, 5 * u));
            p.setColor(0x66000000);
            c.drawPath(path, p);
            p.setStrokeWidth(Math.max(2f, 3 * u));
            p.setColor(theme.text);
            c.drawPath(path, p);
            c.restore();
            // nome della ruota
            txt.setTypeface(medium);
            txt.setTextSize(15 * u);
            glassChip(c, L.s(WHEEL_TEXT[i]), left ? t.left + 90 * u : t.right - 90 * u, t.bottom - 26 * u, theme.text, u);
        }
    }

    // ---- sensori dentro l'immagine della telecamera

    /**
     * Barre colorate sul terreno davanti al paraurti, una per sensore, nell'immagine della telecamera anteriore o
     * posteriore: più l'ostacolo è vicino più la barra scende verso il paraurti e diventa rossa. La posizione è
     * approssimata (la telecamera è grandangolare); le distanze vere restano nella vista dall'alto e nella pillola.
     */
    /**
     * 0.0.1: linee guida sull'immagine della sola retrocamera (le disegna l'app, non c'è il motore 360): due binari
     * larghi come l'auto che piegano con lo sterzo (stessa geometria della traiettoria: passo e diametro di sterzata
     * della MG4), con traverse a 0,5, 1 e 2 m. Prospettiva approssimata (telecamera sul portellone, circa 1 m di
     * altezza, inclinata verso il basso): è un aiuto, non una misura. "Inverti sterzo" vale anche qui.
     */
    private void drawRearGuides(Canvas c, float u) {
        if (camImage.width() <= 0) return;
        float a = Float.isNaN(angle) ? 0f : angle * (steerInvert ? -1f : 1f);
        // raggio di curvatura dal volante (rapporto di sterzo ~15,8, passo 2,69 m), segno: a destra positivo
        float wheel = (float) Math.toRadians(a / 15.8f);
        float halfW = 0.92f;   // metà larghezza dell'auto (m)
        c.save();
        c.clipRect(camCard);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int side = -1; side <= 1; side += 2) {
            path.reset();
            boolean first = true;
            for (float d = 0.2f; d <= 3.01f; d += 0.1f) {
                float[] xy = groundPoint(side * halfW, d, wheel);
                if (first) path.moveTo(xy[0], xy[1]);
                else path.lineTo(xy[0], xy[1]);
                first = false;
            }
            p.setStrokeWidth(9 * u);
            p.setColor(0x66000000);
            c.drawPath(path, p);
            p.setStrokeWidth(5 * u);
            p.setColor(0xFFFFD34D);
            c.drawPath(path, p);
        }
        float[] marks = {0.5f, 1f, 2f};
        int[] cols = {theme.stop, theme.warn, theme.ok};
        for (int i = 0; i < marks.length; i++) {
            float[] l = groundPoint(-halfW, marks[i], wheel), r2 = groundPoint(halfW, marks[i], wheel);
            p.setStrokeWidth(6 * u);
            p.setColor(cols[i]);
            c.drawLine(l[0], l[1], r2[0], r2[1], p);
        }
        c.restore();
    }

    /** Punto sul terreno (x laterale, d distanza dietro il paraurti, in metri) → pixel nell'immagine. */
    private float[] groundPoint(float x, float d, float wheel) {
        // traiettoria: arco di cerchio con raggio R = passo / tan(angolo ruote), centro all'altezza dell'asse posteriore
        float wb = 2.69f, over = 0.745f;
        float px = x, back = d;
        if (Math.abs(wheel) > 0.002f) {
            double R = wb / Math.tan(wheel);
            double th = (d + over) / R;
            px = (float) (R - (R - x) * Math.cos(th));
            back = (float) ((R - x) * Math.sin(th) - over);
            if (back < 0.05f) back = 0.05f;
        }
        // proiezione grandangolare semplice: telecamera alta 1,0 m, inclinata di 35°, campo 130° × 95°
        double h = 1.0, tilt = Math.toRadians(35), vfov = Math.toRadians(95), hfov = Math.toRadians(130);
        double dist = Math.sqrt(h * h + back * back);
        float fy = (float) (0.5 + (Math.atan2(h, back) - tilt) / vfov);
        float fx = (float) (0.5 + Math.atan2(px, dist) / hfov);
        return new float[]{camImage.left + fx * camImage.width(), camImage.top + fy * camImage.height()};
    }

    private void drawCamBars(Canvas c, float u) {
        int[] lv = view == Cam360Activity.VIEW_BACK ? rear : view == Cam360Activity.VIEW_FRONT ? front : null;
        if (lv == null || camImage.width() <= 0) return;
        float ih = camImage.height(), bottom = camImage.bottom, cx = camImage.centerX();
        c.save();
        c.clipRect(camCard);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 4; i++) {
            int level = lv[i];
            if (bands(level) == 0) continue;
            float cm = level == 1 ? 25 : level <= 6 ? 30 + (level - 2) * 20 : 130 + (level - 7) * 25;
            float f = 0.12f + 0.30f * Math.min(1f, cm / 180f);
            float y = bottom - f * ih;
            float half = camImage.width() / 2f * 0.86f * (1f - 0.45f * (f - 0.12f) / 0.30f);
            float seg = 2 * half / 4f, gap = seg * 0.06f;
            float x0 = cx - half + i * seg + gap, x1 = x0 + seg - 2 * gap;
            float bow = 0.07f * ih;
            float y0 = y - bow * sq((x0 - cx) / half), y1 = y - bow * sq((x1 - cx) / half), xm = (x0 + x1) / 2;
            float ym = y - bow * sq((xm - cx) / half);
            path.reset();
            path.moveTo(x0, y0);
            path.quadTo(xm, 2 * ym - (y0 + y1) / 2, x1, y1);
            p.setStrokeWidth(18 * u);
            p.setColor(0x55000000);
            c.drawPath(path, p);
            p.setStrokeWidth(11 * u);
            p.setColor(bandColor(level));
            c.drawPath(path, p);
        }
        c.restore();
    }

    private static float sq(float v) {
        return v * v;
    }

    // ---- scheda della telecamera

    private void drawCamUi(Canvas c, float u, boolean top) {
        float pad = 22 * u, bh = 60 * u;
        // selettore
        txt.setTypeface(medium);
        txt.setTextSize(19 * u);
        float seg = 0;
        // 0.0.1: con la sola retrocamera il selettore ha solo "Posteriore"
        int first = rearOnly ? 3 : 0, last = rearOnly ? 3 : SEG_TEXT.length - 1, count = last - first + 1;
        for (int i = first; i <= last; i++) seg = Math.max(seg, txt.measureText(L.s(SEG_TEXT[i])) + 44 * u);
        float tw = seg * count + 12 * u;
        float maxW = ua.width() - 2 * (pad + 2 * bh + 32 * u);
        if (tw > maxW) {
            seg = (maxW - 12 * u) / count;
            tw = maxW;
        }
        float sx = ua.centerX() - tw / 2, sy = ua.top + pad;
        r.set(sx, sy, sx + tw, sy + bh);
        glass(c, r, 16 * u);
        for (int i = 0; i < SEG_TEXT.length; i++) {
            if (i < first || i > last) {
                hitSeg[i].setEmpty();
                continue;
            }
            float x0 = sx + 6 * u + (i - first) * seg;
            hitSeg[i].set(x0, sy, x0 + seg, sy + bh);
            boolean sel = SEG_VIEW[i] == view;
            if (sel) {
                r.set(x0, sy + 6 * u, x0 + seg, sy + bh - 6 * u);
                p.setStyle(Paint.Style.FILL);
                p.setColor(theme.text);
                c.drawRoundRect(r, 12 * u, 12 * u, p);
            }
            txt.setColor(sel ? theme.panel : theme.sub);
            c.drawText(L.s(SEG_TEXT[i]), x0 + seg / 2, sy + bh / 2 + 7 * u, txt);
        }
        // chiudi e impostazioni
        roundButton(c, ua.left + pad, sy, bh, "✕", hitClose, u);
        roundButton(c, ua.right - pad - bh, sy, bh, "⚙", hitSettings, u);
        // 0.0.1: sentinella (solo se l'auto ha tutto quello che serve)
        if (sentinelOn) roundButton(c, ua.right - pad - 2 * bh - 14 * u, sy, bh, "◉", hitSentinel, u);
        else hitSentinel.setEmpty();
        // linee guida (solo per la posteriore)
        if (view == Cam360Activity.VIEW_BACK) {
            txt.setTypeface(medium);
            txt.setTextSize(18 * u);
            String s = L.s(R.string.b_lines) + (linesLabel.isEmpty() ? "" : " · " + linesLabel);
            float w = txt.measureText(s) + 56 * u, h = 54 * u;
            r.set(ua.right - pad - w, ua.bottom - pad - h, ua.right - pad, ua.bottom - pad);
            hitLines.set(r);
            glass(c, r, 16 * u);
            p.setStyle(Paint.Style.FILL);
            p.setColor(linesOn ? theme.ok : theme.track);
            c.drawCircle(r.left + 22 * u, r.centerY(), 6 * u, p);
            txt.setColor(theme.text);
            c.drawText(s, r.centerX() + 10 * u, r.centerY() + 6 * u, txt);
        } else hitLines.setEmpty();
        drawBanner(c, u, sy + bh + 14 * u);
        // avviso discreto
        txt.setTextAlign(Paint.Align.LEFT);
        txt.setTypeface(regular);
        txt.setTextSize(15 * u);
        txt.setColor(0xCCFFFFFF);
        c.drawText(L.s(R.string.st_check), ua.left + 30 * u, ua.bottom - 30 * u, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        if (!sensorsOn) return;
        // distanza in pillola
        int d = relevantDistance();
        boolean stop = anyStop();
        if ((d != CarData.NONE && d > 0 && d <= 150) || stop) {
            String s = stop && (d == CarData.NONE || d < 30) ? L.s(R.string.st_stop) : d + " cm";
            txt.setTypeface(medium);
            txt.setTextSize(38 * u);
            float w = txt.measureText(s) + 48 * u, h = 70 * u;
            r.set(ua.centerX() - w / 2, ua.bottom - pad - h - 40 * u, ua.centerX() + w / 2, ua.bottom - pad - 40 * u);
            glass(c, r, 18 * u);
            txt.setColor(stop ? theme.stop : distanceColor());
            c.drawText(s, r.centerX(), r.centerY() + 13 * u, txt);
        }
        // veicolo in arrivo (retro)
        if (view == Cam360Activity.VIEW_BACK) {
            txt.setTextSize(17 * u);
            if (rctaL > 0 && rctaL != CarData.NONE) rcta(c, true, u);
            if (rctaR > 0 && rctaR != CarData.NONE) rcta(c, false, u);
        }
    }

    private void rcta(Canvas c, boolean left, float u) {
        String s = (left ? "◀ " : "") + L.s(R.string.st_rcta) + (left ? "" : " ▶");
        float w = txt.measureText(s) + 36 * u, h = 52 * u, y = ua.centerY() - h / 2;
        if (left) r.set(ua.left + 22 * u, y, ua.left + 22 * u + w, y + h);
        else r.set(ua.right - 22 * u - w, y, ua.right - 22 * u, y + h);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.stop);
        c.drawRoundRect(r, h / 2, h / 2, p);
        txt.setColor(0xFFFFFFFF);
        c.drawText(s, r.centerX(), r.centerY() + 6 * u, txt);
    }

    /** Contenitore dei comandi come le schede del launcher (pannello semitrasparente, angoli 16). */
    private void glass(Canvas c, RectF rr, float rad) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.overlay);
        c.drawRoundRect(rr, rad, rad, p);
    }

    private void glassChip(Canvas c, String s, float cx, float cy, int color, float u) {
        float w = txt.measureText(s) + 36 * u, h = txt.getTextSize() * 2.1f;
        r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
        glass(c, r, h / 2);
        txt.setColor(color);
        c.drawText(s, cx, cy + txt.getTextSize() * 0.36f, txt);
    }

    private void roundButton(Canvas c, float x, float y, float s, String icon, RectF hit, float u) {
        r.set(x, y, x + s, y + s);
        hit.set(r);
        glass(c, r, s / 2);   // pulsante tondo come il "chiudi" del launcher
        txt.setTypeface(regular);
        txt.setTextSize(26 * u);
        txt.setColor(theme.text);
        c.drawText(icon, r.centerX(), r.centerY() + 9 * u, txt);
    }

    private void drawMessage(Canvas c, String s, float u) {
        txt.setTypeface(regular);
        txt.setTextSize(19 * u);
        float maxW = ua.width() * 0.7f;
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String t = line.length() == 0 ? word : line + " " + word;
            if (txt.measureText(t) > maxW && line.length() > 0) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else line = new StringBuilder(t);
        }
        if (line.length() > 0) lines.add(line.toString());
        float lh = txt.getTextSize() * 1.45f, h = lines.size() * lh + 36 * u;
        r.set(ua.centerX() - maxW / 2 - 26 * u, ua.centerY() - h / 2, ua.centerX() + maxW / 2 + 26 * u, ua.centerY() + h / 2);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xE6000000);
        c.drawRoundRect(r, 22 * u, 22 * u, p);
        txt.setColor(0xFFFFFFFF);
        float y = r.top + 18 * u + lh * 0.75f;
        for (String l : lines) {
            c.drawText(l, r.centerX(), y, txt);
            y += lh;
        }
    }

    // ---- tocchi

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || listener == null) return true;
        float x = e.getX(), y = e.getY();
        if (hitClose.contains(x, y)) listener.onClose();
        else if (hitSettings.contains(x, y)) listener.onSettings();
        else if (hitSentinel.contains(x, y)) listener.onSentinel();
        else if (hitLines.contains(x, y)) listener.onLines();
        else if (hitCar.contains(x, y))
            listener.onView(view == Cam360Activity.VIEW_TOP ? lastSideView : Cam360Activity.VIEW_TOP);
        else for (int i = 0; i < hitSeg.length; i++)
                if (hitSeg[i].contains(x, y)) {
                    listener.onView(SEG_VIEW[i]);
                    break;
                }
        return true;
    }
}
