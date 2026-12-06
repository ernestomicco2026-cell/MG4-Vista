package com.mg4.cam360;

import android.content.Context;
import android.content.res.Resources;

import java.io.File;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Impostazioni della 360 originale (0.2.5), riprese in MG4 Vista al primo avvio e dal pulsante nelle impostazioni.
 * L'originale ne ha due, nel file shared_prefs/com.saicmotor.hmi.aroundview.ConfigData.xml (leggibile perché MG4 Vista
 * gira con lo stesso utente di sistema):
 * <ul>
 *   <li>"LowSpeedTurnAutoStartAVM": apertura automatica con la freccia a bassa velocità (predefinita sì);</li>
 *   <li>"SeclectAuxlineStatusID": linee di parcheggio, salvate come ID del pulsante scelto (btnCarFree = nessuna,
 *       btnStatic, btnDynamic, btnStaticDynamic). Gli ID cambiano tra le versioni, quindi si confrontano con quelli
 *       dell'app originale installata.</li>
 * </ul>
 * Il lato di guida l'originale lo legge dalla configurazione dell'auto, come fa ora MG4 Vista (lato "automatico").
 */
final class OriginalSettings {
    private static final String FILE = "/data/data/" + Original.PKG + "/shared_prefs/com.saicmotor.hmi.aroundview.ConfigData.xml";

    private OriginalSettings() {
    }

    /** Riprende le impostazioni; restituisce una descrizione di cosa è stato ripreso (per i log e l'avviso). */
    static String importNow(Context c) {
        File f = new File(FILE);
        String xml;
        try {
            xml = new String(Files.readAllBytes(f.toPath()), "UTF-8");
        } catch (Throwable e) {
            Store.log(c, "impostazioni dell'originale non leggibili (" + e.getMessage() + "): restano quelle predefinite");
            Store.setImportedOriginal(c);
            return "";
        }
        StringBuilder done = new StringBuilder();
        Matcher m = Pattern.compile("name=\"LowSpeedTurnAutoStartAVM\"\\s+value=\"(true|false)\"").matcher(xml);
        if (m.find()) {
            boolean on = Boolean.parseBoolean(m.group(1));
            Store.setTurnSignal(c, on);
            done.append("freccia=").append(on).append(' ');
        }
        m = Pattern.compile("name=\"SeclectAuxlineStatusID\"\\s+value=\"(-?\\d+)\"").matcher(xml);
        if (m.find()) {
            int id = Integer.parseInt(m.group(1));
            int mode = linesFromId(c, id);
            if (mode >= 0) {
                Store.setLinesMode(c, mode);
                done.append("linee=").append(mode).append(' ');
            } else done.append("linee: ID ").append(id).append(" non riconosciuto ");
        }
        Store.setImportedOriginal(c);
        Store.log(c, "impostazioni riprese dalla 360 originale: " + (done.length() == 0 ? "nessuna (valori predefiniti)" : done));
        return done.toString().trim();
    }

    /** Da ID del pulsante dell'originale a modo delle linee (-1 se sconosciuto). */
    private static int linesFromId(Context c, int id) {
        try {
            Resources r = c.getPackageManager().getResourcesForApplication(Original.PKG);
            String[] names = {"btnCarFree", "btnStatic", "btnDynamic", "btnStaticDynamic"};
            int[] modes = {Store.LINES_NONE, Store.LINES_STATIC, Store.LINES_DYNAMIC, Store.LINES_BOTH};
            for (int i = 0; i < names.length; i++) if (r.getIdentifier(names[i], "id", Original.PKG) == id) return modes[i];
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Al primo avvio (una volta sola). */
    static void importOnce(Context c) {
        if (!Store.importedOriginal(c)) importNow(c);
    }
}
