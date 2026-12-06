package com.mg4.cam360;

import android.content.Context;
import android.content.res.Configuration;

/** Colori delle app MG4 (stessa palette del launcher): giorno / notte secondo la modalità dell'auto. */
final class Theme {
    final boolean day;
    final int bg, panel, text, sub, track, chip, ok, warn, stop, onText, overlay, glow;

    private Theme(boolean day) {
        this.day = day;
        if (day) {
            bg = 0xFFE6E8EB; panel = 0xFFFFFFFF; text = 0xFF111318; sub = 0xFF555C66; track = 0xFFE1E4E8; chip = 0xFFF1F3F5;
            overlay = 0xEBFFFFFF; glow = 0xFFC9D3E0;
        } else {
            bg = 0xFF0A0B0D; panel = 0xFF15171B; text = 0xFFF2F3F5; sub = 0xFF9BA1A9; track = 0xFF262A30; chip = 0xFF1E2126;
            overlay = 0xEB15171B; glow = 0xFF1F2A3A;
        }
        // stessi colori del launcher: verde della batteria (giorno / notte) e ambra degli avvisi (retronebbia, batteria
        // bassa); il rosso serve solo per l'ostacolo vicinissimo (il launcher non ha un colore di allarme)
        ok = day ? 0xFF1E9E5A : 0xFF34C77B;
        warn = 0xFFFFB020;
        stop = 0xFFE5484D;
        onText = day ? 0xFFFFFFFF : 0xFF111318;   // testo sui pulsanti selezionati (sfondo = colore del testo)
    }

    /** Come il launcher (il tema lo decide lui e lo scrive nel sistema), oppure fisso se scelto nelle impostazioni. */
    static Theme resolve(Context c) {
        String pref = Store.theme(c);
        if ("giorno".equals(pref)) return new Theme(true);
        if ("notte".equals(pref)) return new Theme(false);
        int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return new Theme(night == Configuration.UI_MODE_NIGHT_NO);
    }
}
