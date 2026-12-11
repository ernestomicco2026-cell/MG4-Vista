package com.mg4.cam360;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Impostazioni di MG4 Vista sul modello comune delle app MG4 (0.0.1): scheda a tutto schermo con margine 20, menu delle
 * sezioni a sinistra (icona, nome e una riga di spiegazione, versione in fondo), voci in riquadri a destra,
 * interruttori a destra, scelte a bottoni affiancati, X per chiudere. Sezioni: Retromarcia, Viste, Sensori e linee,
 * Anteprima, Sentinella, Aspetto e lingua, Sistema. Le voci che l'auto non ha (sola retrocamera, sentinella senza
 * requisiti) si nascondono. Disinstalla in rosso (E5484D) in fondo a Sistema, con conferma e ripristino
 * dell'originale. Con la guida a destra il menu va a destra, come nel launcher.
 */
final class SettingsPanel extends FrameLayout {
    interface Host {
        void closeSettings();

        void linesChanged(int mode);

        void sensorsChanged(boolean on);

        void correctedChanged(boolean on);

        void sideChanged();

        void colorChanged();

        void languageChanged();

        void retryEngine();

        void openOriginal();

        void runTest();

        void guidesChanged(int g);

        void camBarsChanged(boolean on);

        /** 0.0.3 */
        void tiresChanged(boolean on);

        void wheelZoomChanged(int z);

        void steerInvertChanged(boolean on);

        void importedOriginal();

        /** 0.0.1 */
        void themeChanged();

        void uninstall();

        void startSentinel();
    }

    static final int SEC_REVERSE = 0, SEC_VIEWS = 1, SEC_SENSORS = 2, SEC_PREVIEW = 3, SEC_DASHCAM = 4, SEC_SENTINEL = 5,
            SEC_LOOK = 6, SEC_SYSTEM = 7;
    private static final int[] SEC_ICON = {R.drawable.ic_turn, R.drawable.ic_video, R.drawable.ic_steering, R.drawable.ic_cam360,
            R.drawable.ic_rec, R.drawable.ic_shield, R.drawable.ic_palette, R.drawable.ic_gear};
    private static final int[] SEC_NAME = {R.string.h_reverse, R.string.h_views, R.string.h_sensors, R.string.h_preview,
            R.string.h_dashcam, R.string.h_sentinel, R.string.h_look, R.string.h_system};
    private static final int[] SEC_SUB = {R.string.sec_reverse_sub, R.string.sec_views_sub, R.string.sec_sensors_sub,
            R.string.sec_preview_sub, R.string.sec_dashcam_sub, R.string.sec_sentinel_sub, R.string.sec_look_sub, R.string.sec_system_sub};
    private static int section;
    private static final int DANGER = 0xFFE5484D;

    private final Theme t;
    private final Host host;
    private final boolean rhd, is360;
    private final LinearLayout menuItems, content;
    private final FrameLayout dialogLayer;

    SettingsPanel(Context c, Theme t, Host host) {
        super(c);
        this.t = t;
        this.host = host;
        rhd = !Store.controlsLeft(c);
        is360 = Dotazione.is360(c);
        if (!visible(section)) section = SEC_REVERSE;
        setBackgroundColor(t.bg);
        setClickable(true);

        LinearLayout card = row(c);
        card.setGravity(Gravity.NO_GRAVITY);
        card.setBackground(round(t.panel, dp(28)));
        card.setClipToOutline(true);
        LayoutParams clp = new LayoutParams(-1, -1);
        clp.setMargins(dp(20), dp(20), dp(20), dp(20));
        addView(card, clp);

        // --- menu delle sezioni
        LinearLayout menu = column(c);
        menu.setBackgroundColor(t.day ? 0xFFF6F7F9 : 0xFF111317);
        menu.setPadding(dp(24), dp(30), dp(24), dp(24));
        TextView title = text(c, L.s(R.string.s_title), 32, t.text, true);
        title.setPadding(dp(12), 0, dp(12), dp(22));
        menu.addView(title);
        ScrollView ms = new ScrollView(c);
        ms.setVerticalScrollBarEnabled(false);
        ms.setOverScrollMode(OVER_SCROLL_NEVER);
        menuItems = column(c);
        ms.addView(menuItems, new LayoutParams(-1, -2));
        menu.addView(ms, weight(-1, 0));
        menu.addView(footer(c), margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(12), 0, 0));

        View sep = new View(c);
        sep.setBackgroundColor(t.track);

        content = column(c);
        content.setPadding(dp(44), dp(34), dp(44), dp(30));

        if (!rhd) {
            card.addView(menu, new LinearLayout.LayoutParams(dp(440), -1));
            card.addView(sep, new LinearLayout.LayoutParams(dp(1), -1));
            card.addView(content, weight(0, -1));
        } else {
            card.addView(content, weight(0, -1));
            card.addView(sep, new LinearLayout.LayoutParams(dp(1), -1));
            card.addView(menu, new LinearLayout.LayoutParams(dp(440), -1));
        }
        dialogLayer = new FrameLayout(c);
        dialogLayer.setVisibility(GONE);
        addView(dialogLayer, new LayoutParams(-1, -1));
        buildMenu();
        showSection(section);
    }

    /** Si riapre direttamente su una sezione (es. Sistema, quando il motore è bloccato). */
    static void openAt(int s) {
        section = s;
    }

    /** Sezioni che hanno senso su questa auto (l'anteprima serve la 360°). */
    private boolean visible(int s) {
        if (s == SEC_PREVIEW) return Dotazione.is360(getContext());
        return true;
    }

    // =========================================================================================

    private void buildMenu() {
        Context c = getContext();
        menuItems.removeAllViews();
        for (int i = 0; i < SEC_NAME.length; i++) {
            if (!visible(i)) continue;
            final int idx = i;
            boolean on = i == section;
            FrameLayout item = new FrameLayout(c);
            item.setBackground(pressable(on ? t.chip : 0x00000000, 20));
            item.setClickable(true);
            item.setOnClickListener(v -> {
                if (section == idx) return;
                section = idx;
                buildMenu();
                showSection(idx);
            });
            if (on) {
                View bar = new View(c);
                bar.setBackground(round(t.text, dp(3)));
                item.addView(bar, new LayoutParams(dp(5), dp(44), Gravity.CENTER_VERTICAL | (rhd ? Gravity.RIGHT : Gravity.LEFT)));
            }
            LinearLayout r = row(c);
            r.setPadding(dp(20), 0, dp(20), 0);
            FrameLayout box = new FrameLayout(c);
            box.setBackground(round(on ? t.text : t.chip, dp(16)));
            box.addView(icon(c, SEC_ICON[i], on ? t.panel : t.text, 28), new LayoutParams(dp(28), dp(28), Gravity.CENTER));
            r.addView(box, new LinearLayout.LayoutParams(dp(52), dp(52)));
            LinearLayout tx = column(c);
            tx.addView(oneLine(text(c, L.s(SEC_NAME[i]), 23, t.text, on)));
            tx.addView(oneLine(text(c, L.s(SEC_SUB[i]), 15, t.sub, false)), margins(new LinearLayout.LayoutParams(-2, -2), 0, dp(4), 0, 0));
            r.addView(tx, margins(weight(0, -2), dp(18), 0, 0, 0));
            item.addView(r, new LayoutParams(-1, -1));
            menuItems.addView(item, margins(new LinearLayout.LayoutParams(-1, dp(84)), 0, 0, 0, dp(6)));
        }
    }

    /** In fondo al menu: nome, versione, modello e dotazione, come il riquadro della versione del launcher. */
    private View footer(Context c) {
        LinearLayout box = row(c);
        box.setPadding(dp(18), dp(14), dp(14), dp(14));
        box.setMinimumHeight(dp(70));
        box.setBackground(round(t.chip, dp(20)));
        boolean blocked = Store.engineBlocked(c);
        box.addView(icon(c, blocked ? R.drawable.ic_info : R.drawable.ic_check, blocked ? t.warn : t.ok, 26));
        LinearLayout tx = column(c);
        tx.addView(oneLine(text(c, L.s(R.string.app_name) + " " + Store.version(c) + " · ALPHA", 18, t.text, true)));
        tx.addView(oneLine(text(c, Model.label(Model.get(c)) + " · " + L.s(is360 ? R.string.d_360 : Dotazione.rearOnly(c) ? R.string.d_rear : R.string.d_unknown),
                14, t.sub, false)), margins(new LinearLayout.LayoutParams(-2, -2), 0, dp(4), 0, 0));
        box.addView(tx, margins(weight(0, -2), dp(14), 0, 0, 0));
        return box;
    }

    private void showSection(int s) {
        Context c = getContext();
        content.removeAllViews();
        LinearLayout head = row(c);
        head.addView(oneLine(text(c, L.s(SEC_NAME[s]), 34, t.text, true)), weight(0, -2));
        head.addView(iconButton(c, R.drawable.ic_close, v -> host.closeSettings()));
        content.addView(head, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout col = column(c);
        col.setPadding(0, dp(26), 0, dp(10));
        sv.addView(col, new LayoutParams(-1, -2));
        content.addView(sv, weight(-1, 0));

        switch (s) {
            case SEC_REVERSE: buildReverse(c, col); break;
            case SEC_VIEWS: buildViews(c, col); break;
            case SEC_SENSORS: buildSensors(c, col); break;
            case SEC_PREVIEW: buildPreview(c, col); break;
            case SEC_DASHCAM: buildDashcam(c, col); break;
            case SEC_SENTINEL: buildSentinel(c, col); break;
            case SEC_LOOK: buildLook(c, col); break;
            default: buildSystem(c, col); break;
        }
    }

    private void refresh() {
        showSection(section);
    }

    // ---- Retromarcia
    private void buildReverse(Context c, LinearLayout col) {
        if (!is360) {
            col.addView(label(c, L.s(R.string.h_reverse)));
            LinearLayout card = card(c);
            card.addView(row(c, L.s(Dotazione.rearOnly(c) ? R.string.s_rear_reverse : R.string.st_no_camera),
                    L.s(Dotazione.rearOnly(c) ? R.string.s_rear_reverse_sub : R.string.s_unknown_sub), spacer0(c), true));
            col.addView(card, topFull(14));
            return;
        }
        String other = Convivenza.other(c);
        if (other != null) {
            col.addView(label(c, L.s(R.string.s_owner)));
            boolean vista = Store.REVERSE_VISTA.equals(Store.reverseOwner(c));
            col.addView(choices(c, new String[]{L.s(R.string.app_name), Convivenza.otherLabel(c)}, vista ? 0 : 1, i -> {
                Store.setReverseOwner(c, i == 0 ? Store.REVERSE_VISTA : Store.REVERSE_OTHER);
                Convivenza.otherOwnsReverse(c);
                ReverseService.requestCheck(c);
                refresh();
            }), top(14));
            col.addView(text(c, L.f(R.string.s_owner_sub, Convivenza.otherLabel(c)), 17, t.sub, false), top(10));
            col.addView(label(c, L.s(R.string.h_open)), top(34));
        } else col.addView(label(c, L.s(R.string.h_open)));
        boolean otherOwns = Convivenza.otherOwnsReverse(c);
        LinearLayout card = card(c);
        if (!otherOwns) {
            card.addView(row(c, L.s(R.string.s_takeover), L.s(R.string.s_takeover_sub), toggle(c, Store.takeover(c), on -> {
                Store.setTakeover(c, on);
                Original.applyTakeover(c);
            }), false));
            card.addView(row(c, L.s(R.string.s_turn), L.s(R.string.s_turn_sub), toggle(c, Store.turnSignal(c), on -> Store.setTurnSignal(c, on)), false));
            card.addView(row(c, L.s(R.string.s_obstacle), L.s(R.string.s_obstacle_sub), toggle(c, Store.obstacle(c), on -> Store.setObstacle(c, on)), false));
        }
        card.addView(row(c, L.s(R.string.s_original), L.s(R.string.s_original_sub), button(c, L.s(R.string.b_open), v -> host.openOriginal()), true));
        col.addView(card, topFull(14));
    }

    // ---- Viste
    private void buildViews(Context c, LinearLayout col) {
        if (is360) {
            col.addView(label(c, L.s(R.string.h_view)));
            LinearLayout card = card(c);
            boolean corr = Store.corrected(c);
            LinearLayout lens = row(c);
            lens.addView(choice(c, L.s(R.string.b_wide), !corr, v -> {
                host.correctedChanged(false);
                refresh();
            }));
            lens.addView(choice(c, L.s(R.string.b_straight), corr, v -> {
                host.correctedChanged(true);
                refresh();
            }), margins(new LinearLayout.LayoutParams(-2, dp(60)), dp(8), 0, 0, 0));
            card.addView(row(c, L.s(R.string.s_corrected), L.s(R.string.s_corrected_sub), lens, true));
            col.addView(card, topFull(14));

            col.addView(label(c, L.s(R.string.s_wheelzoom)), top(34));
            col.addView(choices(c, new String[]{L.s(R.string.z_far), L.s(R.string.z_mid), L.s(R.string.z_near)},
                    Store.wheelZoom(c), i -> {
                        host.wheelZoomChanged(i);
                        refresh();
                    }), top(14));
        }

        col.addView(label(c, L.s(R.string.s_side)), is360 ? top(34) : top(0));
        String side = Store.driveSide(c);
        int sel = Store.SIDE_LEFT.equals(side) ? 1 : Store.SIDE_RIGHT.equals(side) ? 2 : 0;
        col.addView(choices(c, new String[]{L.s(R.string.s_auto), L.s(R.string.v_left), L.s(R.string.v_right)}, sel, i -> {
            Store.setDriveSide(c, i == 1 ? Store.SIDE_LEFT : i == 2 ? Store.SIDE_RIGHT : Store.SIDE_AUTO);
            host.sideChanged();
        }), top(14));
        col.addView(text(c, L.s(R.string.s_side_sub), 17, t.sub, false), top(10));

        if (is360) {
            // colore: pallini come nel launcher, più "Automatico"
            col.addView(label(c, L.s(R.string.s_color)), top(34));
            String cc = Store.carColor(c);
            LinearLayout sw = row(c);
            sw.addView(choice(c, L.s(R.string.s_auto), CarLook.AUTO.equals(cc), v -> {
                Store.setCarColor(c, CarLook.AUTO);
                host.colorChanged();
                refresh();
            }));
            for (int i = 0; i < CarLook.KEYS.length; i++) {
                final String k = CarLook.KEYS[i];
                sw.addView(swatch(c, CarLook.PAINT[i], k.equals(cc), k, v -> {
                    Store.setCarColor(c, k);
                    host.colorChanged();
                    refresh();
                }), margins(new LinearLayout.LayoutParams(dp(56), dp(56)), dp(14), 0, 0, 0));
            }
            col.addView(sw, top(14));
            String known = CarLook.knownColor();
            String colorSub = CarLook.AUTO.equals(cc)
                    ? (known != null ? known : L.f(R.string.s_color_unknown, CarLook.colorCode().isEmpty() ? "–" : CarLook.colorCode()))
                    : cc;
            col.addView(text(c, colorSub, 17, t.sub, false), top(10));
        }

        col.addView(label(c, L.s(R.string.s_model)), top(34));
        String m = Store.model(c);
        String[] models = new String[Model.ALL.length + 1];
        models[0] = L.s(R.string.s_auto);
        int msel = 0;
        for (int i = 0; i < Model.ALL.length; i++) {
            models[i + 1] = Model.ALL[i];
            if (Model.ALL[i].equals(m)) msel = i + 1;
        }
        col.addView(choices(c, models, msel, i -> {
            Store.setModel(c, i == 0 ? "" : Model.ALL[i - 1]);
            refresh();
        }), top(14));
        col.addView(text(c, Model.label(Model.get(c)) + " · " + Model.how(c), 17, t.sub, false), top(10));
    }

    // ---- Sensori e linee
    private void buildSensors(Context c, LinearLayout col) {
        col.addView(label(c, L.s(R.string.s_lines)));
        int lm = Store.linesMode(c);
        int[] ids = {R.string.l_none, R.string.l_static, R.string.l_dynamic, R.string.l_both};
        String[] names = new String[4];
        for (int i = 0; i < 4; i++) names[i] = L.s(ids[i]);
        col.addView(choices(c, names, lm, i -> {
            host.linesChanged(i);
            refresh();
        }), top(14));
        if (!is360) col.addView(text(c, L.s(R.string.s_rear_lines_sub), 17, t.sub, false), top(10));

        if (is360) {
            col.addView(label(c, L.s(R.string.s_guides)), top(34));
            col.addView(choices(c, new String[]{L.s(R.string.g_original), L.s(R.string.g_path), L.s(R.string.g_both)},
                    Store.guides(c), i -> {
                        host.guidesChanged(i);
                        refresh();
                    }), top(14));
            col.addView(text(c, L.s(R.string.s_guides_sub), 17, t.sub, false), top(10));
        }

        col.addView(label(c, L.s(R.string.s_sensors)), top(34));
        LinearLayout card = card(c);
        card.addView(row(c, L.s(R.string.s_sensors), L.s(R.string.s_sensors_sub), toggle(c, Store.sensors(c), host::sensorsChanged), false));
        card.addView(row(c, L.s(R.string.s_cambars), L.s(R.string.s_cambars_sub), toggle(c, Store.camBars(c), host::camBarsChanged), false));
        if (is360) card.addView(row(c, L.s(R.string.s_tires), L.s(R.string.s_tires_sub), toggle(c, Store.showTires(c), host::tiresChanged), false));
        card.addView(row(c, L.s(R.string.s_steer_inv), L.s(R.string.s_steer_inv_sub), toggle(c, Store.steerInvert(c), host::steerInvertChanged), true));
        col.addView(card, topFull(14));
    }

    // ---- Anteprima (solo 360°)
    private void buildPreview(Context c, LinearLayout col) {
        col.addView(label(c, L.s(R.string.h_preview)));
        LinearLayout card = card(c);
        card.addView(row(c, L.s(R.string.s_preview), L.s(R.string.s_preview_sub), toggle(c, Store.preview(c), on -> {
            Store.setPreview(c, on);
            if (!on) Anteprima.closeAll(c, "spenta nelle impostazioni");
            Store.put(c, "360.anteprima", on ? "permessa nelle impostazioni" : "spenta nelle impostazioni");
        }), true));
        col.addView(card, topFull(14));
        col.addView(text(c, L.s(R.string.s_preview_info), 17, t.sub, false), top(14));
    }

    // ---- Sentinella
    private void buildSentinel(Context c, LinearLayout col) {
        Sentinella.Requisiti r = Sentinella.lastCheck();
        col.addView(label(c, L.s(R.string.h_sentinel)));
        LinearLayout card = card(c);
        String state = r == null ? L.s(R.string.sn_checking) : r.all() ? L.s(R.string.sn_ready) : L.f(R.string.sn_missing, joinText(r.missingText));
        View act = r != null && r.all() ? button(c, L.s(R.string.sn_start), v -> confirmSentinel(c)) : spacer0(c);
        card.addView(row(c, L.s(R.string.sn_state), state, act, false));
        if (Dotazione.rearOnly(c)) card.addView(row(c, L.s(R.string.sn_rear_only), "", spacer0(c), false));
        card.addView(row(c, L.s(R.string.sn_how), L.s(R.string.sn_how_sub), spacer0(c), true));
        col.addView(card, topFull(14));
        if (r == null) post(() -> new Thread(() -> {
            CarData car = new CarData(c);
            car.connect();
            for (int i = 0; i < 20 && !car.ready(); i++) sleep(150);
            Sentinella.check(c, car);
            car.disconnect();
            post(() -> {
                if (section == SEC_SENTINEL) refresh();
            });
        }, "mg4-vista-requisiti").start());

        if (r != null && r.all()) {
            col.addView(label(c, L.s(R.string.sn_min_soc)), top(34));
            int[] socs = {20, 30, 40};
            col.addView(choices(c, new String[]{"20%", "30%", "40%"}, indexOf(socs, Store.sentinelMinSoc(c)), i -> {
                Store.setSentinelMinSoc(c, socs[i]);
                refresh();
            }), top(14));
            col.addView(label(c, L.s(R.string.sn_hours)), top(34));
            int[] hours = {2, 4, 8, 12};
            col.addView(choices(c, new String[]{"2 h", "4 h", "8 h", "12 h"}, indexOf(hours, Store.sentinelHours(c)), i -> {
                Store.setSentinelHours(c, hours[i]);
                refresh();
            }), top(14));
            col.addView(label(c, L.s(R.string.sn_where)), top(34));
            boolean usb = Archivio.usb(c) != null;
            col.addView(text(c, usb ? L.s(R.string.sn_where_usb) : L.s(R.string.sn_where_internal), 19, t.text, false), top(14));
        }
        col.addView(text(c, L.s(R.string.sn_drl), 17, t.sub, false), top(26));
        col.addView(text(c, L.s(R.string.sn_clips_where), 17, t.sub, false), top(10));
    }

    // ---- Dashcam e clip (0.0.2)
    private void buildDashcam(Context c, LinearLayout col) {
        col.addView(label(c, L.s(R.string.h_dashcam)));
        LinearLayout card = card(c);
        boolean enc = Registratore.encoderName() != null;
        if (enc) {
            card.addView(row(c, L.s(R.string.dc_on), L.s(R.string.dc_on_sub), toggle(c, Store.dashcam(c), on -> {
                Store.setDashcam(c, on);
                Store.put(c, "360.dashcam", on ? "accesa nelle impostazioni" : "spenta nelle impostazioni");
                if (!on) Dashcam.pause(c, "spenta nelle impostazioni");
            }), false));
            card.addView(row(c, L.s(R.string.dc_button), L.s(R.string.dc_button_sub), toggle(c, Store.saveButton(c), on -> Store.setSaveButton(c, on)), false));
        } else card.addView(row(c, L.s(R.string.dc_on), L.s(R.string.dc_no_encoder), spacer0(c), false));
        boolean usb = Archivio.loopDir(c) != null;
        card.addView(row(c, L.s(usb ? R.string.dc_usb_yes : R.string.dc_usb_no), L.s(usb ? R.string.dc_usb_yes_sub : R.string.dc_usb_no_sub), spacer0(c), true));
        col.addView(card, topFull(14));

        col.addView(label(c, L.s(R.string.dc_events)), top(34));
        col.addView(choices(c, new String[]{L.s(R.string.dc_internal), L.s(R.string.dc_usb)}, Store.eventsOnUsb(c) ? 1 : 0, i -> {
            Store.setEventsOnUsb(c, i == 1);
            refresh();
        }), top(14));
        col.addView(text(c, L.s(R.string.dc_events_sub), 17, t.sub, false), top(10));

        col.addView(label(c, L.s(R.string.dc_limit)), top(34));
        int[] gbs = {1, 2, 4};
        col.addView(choices(c, new String[]{"1 GB", "2 GB", "4 GB"}, indexOf(gbs, Store.sentinelInternalGb(c)), i -> {
            Store.setSentinelInternalGb(c, gbs[i]);
            refresh();
        }), top(14));

        // clip salvate (sentinella ed eventi della dashcam)
        java.util.List<java.io.File> clips = Archivio.clips(c);
        col.addView(label(c, L.f(R.string.sn_clips, clips.size())), top(34));
        if (clips.isEmpty()) {
            col.addView(text(c, L.s(R.string.sn_no_clips), 17, t.sub, false), top(10));
            return;
        }
        LinearLayout list = card(c);
        for (int i = 0; i < clips.size() && i < 30; i++) list.addView(clipRow(c, clips.get(i), i == Math.min(clips.size(), 30) - 1));
        col.addView(list, topFull(14));
    }

    private View clipRow(Context c, java.io.File f, boolean last) {
        ImageView thumb = new ImageView(c);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(round(t.track, dp(12)));
        thumb.setClipToOutline(true);
        thumb.setLayoutParams(new LinearLayout.LayoutParams(dp(160), dp(90)));
        new Thread(() -> {
            android.graphics.Bitmap bm = null;
            android.media.MediaMetadataRetriever mr = new android.media.MediaMetadataRetriever();
            try {
                mr.setDataSource(f.getAbsolutePath());
                bm = mr.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Throwable ignored) {
            } finally {
                try {
                    mr.release();
                } catch (Throwable ignored) {
                }
            }
            final android.graphics.Bitmap b = bm;
            if (b != null) post(() -> thumb.setImageBitmap(b));
        }, "mg4-vista-miniatura").start();
        String name = f.getName().replace(".mp4", "");
        String[] parts = name.split("_");
        String when = parts.length >= 2 ? parts[0] + " " + parts[1].replace('-', ':') : name;
        String type = parts.length >= 3 ? clipType(parts[2]) : "";
        LinearLayout actions = row(c);
        actions.addView(button(c, L.s(R.string.sn_play), v -> play(c, f)));
        TextView del = button(c, L.s(R.string.sn_delete), v -> confirm(c, L.s(R.string.sn_delete_q), when, L.s(R.string.sn_delete), true, () -> {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            Store.log(c, "sentinella: clip cancellata a mano");
            refresh();
        }));
        actions.addView(del, margins(new LinearLayout.LayoutParams(-2, dp(60)), dp(8), 0, 0, 0));
        LinearLayout r = row(c, when, type + " · " + (f.length() / (1024 * 1024)) + " MB", actions, last);
        r.addView(thumb, 0);
        ((LinearLayout.LayoutParams) r.getChildAt(1).getLayoutParams()).leftMargin = dp(20);
        return r;
    }

    private String clipType(String k) {
        switch (k) {
            case "sensori": return L.s(R.string.sn_ev_sensors);
            case "urto": return L.s(R.string.sn_ev_crash);
            case "movimento": return L.s(R.string.sn_ev_motion);
            case "evento": return L.s(R.string.dc_ev_saved);
            default: return k;
        }
    }

    /** Guarda una clip: lettore a tutto schermo nella scheda, X per chiudere. */
    private void play(Context c, java.io.File f) {
        dialogLayer.removeAllViews();
        dialogLayer.setVisibility(VISIBLE);
        dialogLayer.setBackgroundColor(0xF0000000);
        dialogLayer.setClickable(true);
        android.widget.VideoView vv = new android.widget.VideoView(c);
        vv.setVideoPath(f.getAbsolutePath());
        dialogLayer.addView(vv, new LayoutParams(-1, -1, Gravity.CENTER));
        View x = iconButton(c, R.drawable.ic_close, v -> {
            vv.stopPlayback();
            dialogLayer.removeAllViews();
            dialogLayer.setVisibility(GONE);
        });
        LayoutParams xl = new LayoutParams(dp(64), dp(64), Gravity.TOP | Gravity.RIGHT);
        xl.setMargins(0, dp(30), dp(30), 0);
        dialogLayer.addView(x, xl);
        vv.start();
    }

    private void confirmSentinel(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append(L.f(R.string.sn_confirm_body, Store.sentinelMinSoc(c), Store.sentinelHours(c),
                Archivio.usb(c) != null ? L.s(R.string.sn_where_usb) : L.s(R.string.sn_where_internal)));
        if (Dotazione.rearOnly(c)) sb.append("\n\n").append(L.s(R.string.sn_rear_only));
        sb.append("\n\n").append(L.s(R.string.sn_drl));
        confirm(c, L.s(R.string.sn_confirm_title), sb.toString(), L.s(R.string.sn_start), false, host::startSentinel);
    }

    // ---- Aspetto e lingua
    private void buildLook(Context c, LinearLayout col) {
        col.addView(label(c, L.s(R.string.s_theme)));
        String th = Store.theme(c);
        int ts = "giorno".equals(th) ? 1 : "notte".equals(th) ? 2 : 0;
        col.addView(choices(c, new String[]{L.s(R.string.t_auto), L.s(R.string.t_day), L.s(R.string.t_night)}, ts, i -> {
            Store.setTheme(c, i == 1 ? "giorno" : i == 2 ? "notte" : "auto");
            host.themeChanged();
        }), top(14));
        col.addView(text(c, L.s(R.string.s_theme_sub), 17, t.sub, false), top(10));

        col.addView(label(c, L.s(R.string.s_language)), top(34));
        String lang = Store.language(c);
        Flow flow = new Flow(c);
        flow.addView(choice(c, L.s(R.string.s_auto), L.AUTO.equals(lang), v -> setLang(L.AUTO)));
        for (int i = 0; i < L.CODES.length; i++) {
            final String code = L.CODES[i];
            flow.addView(choice(c, L.NAMES[i], code.equals(lang), v -> setLang(code)));
        }
        col.addView(flow, topFull(14));
    }

    // ---- Sistema
    private void buildSystem(Context c, LinearLayout col) {
        if (is360) {
            col.addView(label(c, L.s(R.string.s_engine)));
            LinearLayout card = card(c);
            String eng;
            if (Store.engineBlocked(c)) eng = L.f(R.string.s_engine_blocked, Store.engineError(c));
            else if (!Store.engineOk(c).isEmpty()) eng = L.s(R.string.s_engine_ok) + " · " + Store.engineOk(c);
            else eng = L.s(R.string.s_engine_never);
            View retry = Store.engineBlocked(c) ? button(c, L.s(R.string.s_retry), v -> host.retryEngine()) : spacer0(c);
            card.addView(row(c, L.s(R.string.s_engine), eng, retry, false));
            card.addView(row(c, L.s(R.string.s_import), L.s(R.string.s_import_sub), button(c, L.s(R.string.b_import), v -> {
                OriginalSettings.importNow(c);
                host.importedOriginal();
                refresh();
            }), true));
            col.addView(card, topFull(14));
        }

        col.addView(label(c, L.s(R.string.h_updates)), top(is360 ? 34 : 0));
        LinearLayout up = card(c);
        Updater.Release pend = Updater.pending;
        if (pend != null) {
            up.addView(row(c, L.f(R.string.u_found, pend.version) + (pend.mandatory ? " · " + L.s(R.string.u_mandatory) : ""),
                    L.f(R.string.u_data_ask, Updater.mb(pend.size)), button(c, L.s(R.string.u_download), v -> {
                        Updater.confirm(c);
                        refresh();
                    }), false));
        }
        // 0.0.8: installazione da sola non riuscita e MG4 Store assente o vecchio: avviso con il pulsante che lo apre
        String fromStore = Updater.storeNeeded(c);
        if (!fromStore.isEmpty()) {
            boolean store = Updater.storeInstalled(c);
            up.addView(row(c, L.s(R.string.u_store_title), store ? L.f(R.string.u_store_sub, fromStore) : L.s(R.string.u_store_none),
                    store ? button(c, L.s(R.string.u_store_open), v -> Updater.openStore(c)) : spacer0(c), false));
        }
        String ur = Updater.lastResult;
        String us = ur.isEmpty() ? L.s(R.string.u_never) : ur.startsWith("✓") ? L.s(R.string.u_ok)
                : ur.startsWith("✗") ? L.s(R.string.u_err) : ur.startsWith("non disponibile") ? L.s(R.string.u_na)
                : ur.startsWith("installazione") ? L.s(R.string.u_installing) : L.s(R.string.u_waiting);
        up.addView(row(c, L.s(R.string.u_state), us,
                button(c, L.s(R.string.u_check), v -> {
                    Updater.checkAsync(c, true);
                    postDelayed(this::refresh, 3000);
                }), false));
        up.addView(row(c, L.s(R.string.u_ask), L.s(R.string.u_ask_sub), toggle(c, Store.askOnMobile(c), on -> Store.setAskOnMobile(c, on)), true));
        col.addView(up, topFull(14));

        col.addView(label(c, L.s(R.string.h_diag)), top(34));
        LinearLayout card = card(c);
        // 0.0.6: avviso di sicurezza, da rileggere, con la data di accettazione
        card.addView(row(c, L.s(R.string.av_title), Avviso.accepted(c) ? L.f(R.string.av_accepted_on, Avviso.acceptedOn(c))
                : L.s(R.string.av_not_accepted), button(c, L.s(R.string.b_read), v -> {
                    try {
                        c.startActivity(new android.content.Intent(c, AvvisoActivity.class).putExtra(AvvisoActivity.EXTRA_READ, true)
                                .putExtra(AvvisoActivity.EXTRA_THEN_OPEN, true)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Throwable ignored) {
                    }
                }), false));
        card.addView(row(c, L.s(R.string.s_test), L.s(R.string.s_test_sub), button(c, L.s(R.string.b_start), v -> host.runTest()), false));
        final TextView[] diagSub = new TextView[1];
        LinearLayout diagRow = row(c, L.s(R.string.s_diag), "", button(c, L.s(R.string.b_send), v -> {
            diagSub[0].setVisibility(VISIBLE);
            diagSub[0].setText("…");
            LogSend.send(c, "manuale", r -> post(() -> diagSub[0].setText(L.f(R.string.s_diag_result, r))));
        }), true);
        diagSub[0] = (TextView) ((LinearLayout) diagRow.getChildAt(0)).getChildAt(1);
        card.addView(diagRow);
        col.addView(card, topFull(14));

        // Disinstalla, rosso, in fondo
        TextView un = text(c, L.s(R.string.s_uninstall), 22, 0xFFFFFFFF, true);
        un.setGravity(Gravity.CENTER);
        un.setMinHeight(dp(72));
        un.setBackground(pressable(DANGER, 18));
        un.setClickable(true);
        un.setOnClickListener(v -> confirm(c, L.s(R.string.s_uninstall_q), L.s(R.string.s_uninstall_body), L.s(R.string.s_uninstall), true, host::uninstall));
        col.addView(un, topFull(40));
    }

    // =========================================================================================
    // conferme

    private void confirm(Context c, String title, String body, String ok, boolean danger, Runnable onOk) {
        dialogLayer.removeAllViews();
        dialogLayer.setVisibility(VISIBLE);
        dialogLayer.setBackgroundColor(t.day ? 0x66000000 : 0x99000000);
        dialogLayer.setClickable(true);
        LinearLayout box = column(c);
        box.setBackground(round(t.panel, dp(28)));
        box.setPadding(dp(40), dp(34), dp(40), dp(30));
        box.addView(text(c, title, 30, t.text, true));
        TextView b = text(c, body, 19, t.sub, false);
        b.setLineSpacing(dp(4), 1f);
        box.addView(b, margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(16), 0, 0));
        LinearLayout btns = row(c);
        btns.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        btns.addView(choice(c, L.s(R.string.b_cancel), false, v -> {
            dialogLayer.removeAllViews();
            dialogLayer.setVisibility(GONE);
        }));
        TextView go = text(c, ok, 20, danger ? 0xFFFFFFFF : t.panel, true);
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(26), 0, dp(26), 0);
        go.setBackground(round(danger ? DANGER : t.text, dp(16)));
        go.setClickable(true);
        go.setOnClickListener(v -> {
            dialogLayer.removeAllViews();
            dialogLayer.setVisibility(GONE);
            onOk.run();
        });
        btns.addView(go, margins(new LinearLayout.LayoutParams(-2, dp(60)), dp(12), 0, 0, 0));
        box.addView(btns, margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(26), 0, 0));
        LayoutParams lp = new LayoutParams(dp(820), -2, Gravity.CENTER);
        dialogLayer.addView(box, lp);
    }

    private static String joinText(java.util.List<Integer> l) {
        StringBuilder sb = new StringBuilder();
        for (int id : l) sb.append(sb.length() == 0 ? "" : ", ").append(L.s(id));
        return sb.toString();
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return 0;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private void setLang(String code) {
        Store.setLanguage(getContext(), code);
        L.init(getContext(), code);
        host.languageChanged();
    }

    // =========================================================================================
    // componenti (stessi del launcher)

    private interface OnChoice {
        void chosen(int i);
    }

    private interface OnToggle {
        void changed(boolean on);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static LinearLayout.LayoutParams weight(int w, int h) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.weight = 1;
        return p;
    }

    private static <T extends ViewGroup.MarginLayoutParams> T margins(T p, int l, int t, int r, int b) {
        p.setMargins(l, t, r, b);
        return p;
    }

    private LinearLayout.LayoutParams top(int m) {
        return margins(new LinearLayout.LayoutParams(-2, -2), 0, dp(m), 0, 0);
    }

    private LinearLayout.LayoutParams topFull(int m) {
        return margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(m), 0, 0);
    }

    private static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    private Drawable pressable(int color, float radiusDp) {
        int r = dp(radiusDp);
        int ripple = t.day ? 0x22000000 : 0x33FFFFFF;
        return new RippleDrawable(ColorStateList.valueOf(ripple), Color.alpha(color) == 0 ? null : round(color, r), round(Color.WHITE, r));
    }

    private static TextView text(Context c, String s, float sp, int color, boolean medium) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private static TextView oneLine(TextView tv) {
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    private ImageView icon(Context c, int res, int color, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    private View iconButton(Context c, int res, OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(pressable(t.chip, 32));
        f.addView(icon(c, res, t.text, 30), new LayoutParams(dp(30), dp(30), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(64)));
        f.setClickable(true);
        f.setOnClickListener(l);
        return f;
    }

    private TextView label(Context c, String s) {
        TextView tv = text(c, s.toUpperCase(L.locale()), 15, t.sub, true);
        tv.setLetterSpacing(0.08f);
        return tv;
    }

    private LinearLayout card(Context c) {
        LinearLayout l = column(c);
        l.setBackground(round(t.chip, dp(22)));
        l.setClipToOutline(true);
        return l;
    }

    private static View spacer0(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 0));
        return v;
    }

    /** Riga grande: titolo + spiegazione a sinistra, comando a destra; separatore sotto se non è l'ultima. */
    private LinearLayout row(Context c, String title, String sub, View right, boolean last) {
        LinearLayout r = row(c);
        r.setMinimumHeight(dp(96));
        r.setPadding(dp(28), dp(14), dp(28), dp(14));
        if (!last) {
            GradientDrawable line = new GradientDrawable();
            line.setColor(t.chip);
            LayerDrawable ld = new LayerDrawable(new Drawable[]{new ColorDrawable(t.track), line});
            ld.setLayerInset(1, 0, 0, 0, dp(1));
            r.setBackground(ld);
        }
        LinearLayout tx = column(c);
        tx.addView(text(c, title, 24, t.text, false));
        TextView st = text(c, sub, 17, t.sub, false);
        tx.addView(st, margins(new LinearLayout.LayoutParams(-2, -2), 0, dp(6), 0, 0));
        if (sub.isEmpty()) st.setVisibility(GONE);
        r.addView(tx, margins(weight(0, -2), 0, 0, dp(20), 0));
        r.addView(right);
        return r;
    }

    private TextView button(Context c, String s, OnClickListener l) {
        TextView b = text(c, s, 20, t.text, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(26), 0, dp(26), 0);
        b.setMinHeight(dp(60));
        b.setBackground(pressable(t.panel, 16));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(60)));
        return b;
    }

    private TextView choice(Context c, String s, boolean on, OnClickListener l) {
        TextView b = text(c, s, 20, on ? t.panel : t.text, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(26), 0, dp(26), 0);
        b.setSingleLine(true);
        b.setBackground(on ? round(t.text, dp(16)) : pressable(t.chip, 16));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setLayoutParams(new ViewGroup.LayoutParams(-2, dp(60)));
        return b;
    }

    private LinearLayout choices(Context c, String[] names, int sel, OnChoice l) {
        LinearLayout r = row(c);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView ch = choice(c, names[i], i == sel, v -> {
                if (idx != sel) l.chosen(idx);
            });
            r.addView(ch, margins(new LinearLayout.LayoutParams(-2, dp(60)), i == 0 ? 0 : dp(8), 0, 0, 0));
        }
        return r;
    }

    private View swatch(Context c, int color, boolean selected, String desc, OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setStroke(dp(selected ? 4 : 1), selected ? t.text : t.track);
        f.setBackground(g);
        f.setContentDescription(desc);
        f.setClickable(true);
        f.setOnClickListener(l);
        return f;
    }

    private Toggle toggle(Context c, boolean on, OnToggle l) {
        Toggle tg = new Toggle(c, on, l);
        tg.setLayoutParams(new LinearLayout.LayoutParams(dp(76), dp(44)));
        return tg;
    }

    /** Interruttore del launcher: acceso = colore del testo con il pallino del pannello, spento = binario. */
    private final class Toggle extends View {
        private boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Toggle(Context c, boolean on, OnToggle l) {
            super(c);
            this.on = on;
            setClickable(true);
            setOnClickListener(v -> {
                this.on = !this.on;
                invalidate();
                l.changed(this.on);
            });
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), pad = h * 4f / 44f, d = h - 2 * pad;
            r.set(0, 0, w, h);
            p.setColor(on ? t.text : t.track);
            cv.drawRoundRect(r, h / 2, h / 2, p);
            p.setColor(on ? t.panel : t.sub);
            float cx = on ? w - pad - d / 2 : pad + d / 2;
            cv.drawCircle(cx, h / 2, d / 2, p);
        }
    }

    /** Riga di pulsanti che va a capo (lingue). */
    private final class Flow extends ViewGroup {
        private final int gap = dp(12);

        Flow(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getSize(ws);
            int x = 0, y = 0, lineH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                v.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(60), MeasureSpec.EXACTLY));
                if (x > 0 && x + v.getMeasuredWidth() > max) {
                    x = 0;
                    y += lineH + gap;
                    lineH = 0;
                }
                x += v.getMeasuredWidth() + gap;
                lineH = Math.max(lineH, v.getMeasuredHeight());
            }
            setMeasuredDimension(max, y + lineH);
        }

        @Override
        protected void onLayout(boolean changed, int l, int tt, int rr, int b) {
            int max = rr - l, x = 0, y = 0, lineH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                int w = v.getMeasuredWidth(), h = v.getMeasuredHeight();
                if (x > 0 && x + w > max) {
                    x = 0;
                    y += lineH + gap;
                    lineH = 0;
                }
                int left = rhd ? max - x - w : x;
                v.layout(left, y, left + w, y + h);
                x += w + gap;
                lineH = Math.max(lineH, h);
            }
        }
    }
}
