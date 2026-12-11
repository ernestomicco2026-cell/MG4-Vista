#!/usr/bin/env python3
"""Simulatore (modello) della telecamera originale con MG4 Vista 0.0.1.

NON è un emulatore Android: riproduce in piccolo lo stato che conta (componente .car.CarBroadcastReceiver
dell'originale, file della presa, processi di MG4 Vista e della guardia, launcher MG4 con la rete di sicurezza) e le
regole scritte nel codice (Original.take/release/repair, ReverseService.healthy/watchdog, Guardia, VistaApp,
BootReceiver, pulsante Disinstalla). Per ogni scenario controlla l'unica cosa che conta: dopo l'evento, con la R e con
il tasto 360 si apre una telecamera (e, dove MG4 Vista non c'è o non è sana, quella originale).

Uso: python3 test/simulatore_originale.py   → tabella degli scenari, esce con 1 se uno fallisce.
"""
import sys

DEFAULT, DISABLED = "DEFAULT", "DISABLED"


# 0.0.5: MG4 Vista non spegne più il ricevitore della retromarcia dell'originale (Original.TAKE_DISABLED)
PRESA_SPENTA = True


class Auto:
    def __init__(self, launcher=True, altra_app=False):
        self.receiver = DEFAULT          # stato persistente del componente dell'originale
        self.vista_installata = True
        self.presa = False               # file "presa-originale" (sopravvive solo finché c'è l'app)
        self.main_vivo = False           # processo principale di MG4 Vista (servizio + schermata)
        self.guardia_viva = False
        self.motore_bloccato = False
        self.motore_in_avvio = False
        self.sessione = 0                # file "sessione-telecamera" (vista aperta dall'auto)
        self.launcher = launcher         # launcher MG4 con la rete di sicurezza (OrigCamera, dalla SWI68 1.0.9)
        self.altra_app = altra_app
        self.davanti = "home"
        self.log = []
        self.proposta = False            # 0.0.4: finestra «Riaccendi / Non ora» da mostrare
        self.avviso = True               # 0.0.6: avviso di sicurezza accettato (False = mai accettato o «Non accetto»)

    # ---------------------------------------------------------------- Original
    def take(self):
        if PRESA_SPENTA:                                                      # 0.0.5: strada sicura
            self.log.append("take: non si prende più (originale sempre accesa)")
            return
        if self.receiver == DISABLED and not self.presa:
            self.log.append("take: ricevitore già spento da altri, non lo prendo")   # 0.0.4
            return
        self.presa = True
        self.receiver = DISABLED

    def release(self, why, force=False):
        ours = self.presa
        self.presa = False
        if self.receiver == DISABLED:
            if ours or (force and not self.altra_app):
                self.receiver = DEFAULT
            elif not self.altra_app:
                self.proposta = True                  # 0.0.4: si riaccende solo con l'ok
        self.log.append("release: " + why)

    def repair(self, why, force=False):
        self.release(why, force)

    def riaccendi(self):
        """0.0.4: «Riaccendi» nella finestra."""
        if self.proposta and not self.altra_app:
            self.receiver = DEFAULT
            self.proposta = False

    def apri_originale(self, why):
        self.release("ripiego: " + why)
        self.davanti = "originale"
        self.log.append("360.ripiego = " + why)

    # ---------------------------------------------------------------- ReverseService
    def sano(self):
        return (self.vista_installata and self.main_vivo and self.guardia_viva and not self.motore_bloccato
                and not self.altra_app and self.davanti not in ("impostazioni", "installer"))

    def servizio_giro(self):
        """health(): prende o lascia la presa (ogni secondo)."""
        if not self.main_vivo:
            return
        if self.sano() and not self.presa:
            self.take()
        elif not self.sano() and self.presa:
            self.release("non sana")

    def avvio_servizio(self):
        self.main_vivo = True
        self.repair("avvio del servizio")          # prima si lascia
        if self.motore_in_avvio:                    # crash durante l'avvio precedente del motore
            self.motore_bloccato = True
            self.motore_in_avvio = False
        self.guardia_viva = True                    # bind della guardia (processo :guardia)
        self.servizio_giro()

    def boot(self):
        self.main_vivo = False
        self.guardia_viva = False
        if self.vista_installata:
            self.repair("accensione")               # BootReceiver
            self.avvio_servizio()

    def spegnimento(self):
        if self.main_vivo:
            self.release("ACTION_SHUTDOWN")
        self.main_vivo = self.guardia_viva = False

    # ---------------------------------------------------------------- eventi dell'auto
    def retromarcia(self, schermata="sana"):
        """Il servizio dell'originale manda il broadcast al suo ricevitore; MG4 Vista guarda la marcia da sé."""
        self.davanti = "home"
        if self.receiver == DEFAULT:
            self.davanti = "originale"               # il ricevitore dell'originale apre la sua schermata
        if not (self.vista_installata and self.main_vivo):
            return self.davanti
        if self.motore_bloccato or self.altra_app:
            return self.davanti
        if not self.avviso:                          # 0.0.6: «active» chiede l'avviso accettato: resta l'originale
            return self.davanti
        # ReverseService.open(): la schermata di MG4 Vista
        self.sessione = 1
        if schermata == "sana":
            self.davanti = "MG4 Vista"
        elif schermata == "lenta":                   # non davanti entro 2 s → watchdog
            self.apri_originale("MG4 Vista non partita entro 2 s")
        elif schermata == "crash_java":              # VistaApp lascia la presa; la guardia apre l'originale a processo morto
            self.release("crash")
            self.apri_originale("guardia: crash durante la telecamera")
            self.main_vivo = False
            self.guardia_viva = False                # la guardia si scollega (onUnbind) ma la presa è già lasciata
            self.sessione = 0
            self.avvio_servizio()                    # START_STICKY: il servizio riparte
            self.davanti = "originale"
        elif schermata == "crash_nativo":            # nessun gestore Java: la guardia vede morire il processo
            self.motore_in_avvio = True
            self.main_vivo = False
            self.release("guardia: processo terminato")
            self.apri_originale("MG4 Vista si è chiusa mentre mostrava la telecamera")
            self.guardia_viva = False
            self.avvio_servizio()                    # riparte: motore bloccato (crash all'avvio) → niente presa
            self.davanti = "originale"
        elif schermata == "senza_immagini":          # 4 s senza fotogrammi → fail(): blocco + originale
            self.motore_bloccato = True
            self.apri_originale("nessuna immagine dalle telecamere")
            self.servizio_giro()
        elif schermata == "errore_motore":
            self.motore_bloccato = True
            self.apri_originale("avvio del motore non riuscito")
            self.servizio_giro()
        self.sessione = 0
        return self.davanti

    def tasto_360(self):
        """Launcher MG4 (dalla 1.0.9): apre MG4 Vista se c'è; se dopo 3 s non è davanti, l'originale."""
        if self.launcher and self.vista_installata and self.main_vivo and not self.motore_bloccato and not self.altra_app:
            if not self.avviso:                      # 0.0.6: Cam360Activity in P mostra l'avviso, non le telecamere
                return "avviso"
            return "MG4 Vista"
        return "originale"                           # l'attività dell'originale si apre esplicitamente

    # ---------------------------------------------------------------- disinstallazioni
    def disinstalla_dal_pulsante(self):
        self.davanti = "impostazioni"
        self.repair("pulsante Disinstalla", force=True)
        self.release("servizio fermato", force=True)  # stopService → onDestroy
        self.main_vivo = self.guardia_viva = False
        self.davanti = "installer"
        self.vista_installata = False
        self.presa = False
        self.davanti = "home"

    def disinstalla_dalle_impostazioni_android(self):
        """Impostazioni → App → MG4 Vista → Disinstalla: davanti c'è com.android.settings, poi il packageinstaller."""
        self.davanti = "impostazioni"
        self.servizio_giro()                          # entro ~0,5–1 s: schermata "di guardia" → presa lasciata
        self.davanti = "installer"
        self.servizio_giro()
        self.vista_installata = False                 # pacchetto tolto senza avviso all'app
        self.main_vivo = self.guardia_viva = False
        self.presa = False
        self.launcher_rete_di_sicurezza()
        self.davanti = "home"

    def lascia_presa(self, da):
        """0.0.8: intent com.mg4.cam360.action.LASCIA_PRESA (Presa.java): come il pulsante Disinstalla, senza chiudere."""
        if not self.vista_installata:
            return
        self.repair("lascia la presa, richiesta di " + da, force=True)
        self.log.append("verifica.presa: " + ("ricevitore DEFAULT" if self.receiver == DEFAULT else "ricevitore ancora spento"))

    def disinstalla_dallo_store(self):
        """0.0.8: MG4 Store 0.4.4 manda «lascia la presa» e solo dopo toglie il pacchetto (PackageInstaller.uninstall)."""
        self.lascia_presa("MG4 Store")
        self.vista_installata = False
        self.main_vivo = self.guardia_viva = False
        self.presa = False
        self.launcher_rete_di_sicurezza()
        self.davanti = "home"

    def chiusura_dal_task_manager(self):
        """0.0.8: MG4 Task Manager manda «lascia la presa», poi chiude a forza MG4 Vista e la guardia."""
        self.lascia_presa("MG4 Task Manager")
        self.main_vivo = self.guardia_viva = False

    def disinstalla_adb(self):
        """Caso peggiore: pacchetto tolto mentre la presa è attiva (nessuna schermata, nessun avviso)."""
        self.vista_installata = False
        self.main_vivo = self.guardia_viva = False
        self.presa = False
        self.launcher_rete_di_sicurezza()

    def launcher_rete_di_sicurezza(self):
        # OrigCamera del launcher: PACKAGE_REMOVED → se nessuna app sostitutiva è installata, riaccende l'originale
        if self.launcher and not self.altra_app and self.receiver == DISABLED:
            self.receiver = DEFAULT
            self.log.append("launcher: originale riaccesa")

    def sospensione_e_risveglio(self, schermo_riavvia=True):
        """0.0.5: l'infotainment si sospende (il processo viene chiuso di colpo, nessun avviso) e si risveglia senza
        BOOT_COMPLETED; SCREEN_ON/USER_PRESENT o il controllo periodico riavviano il servizio se il processo riparte."""
        self.main_vivo = self.guardia_viva = False
        if schermo_riavvia:
            self.avvio_servizio()

    def chiusura_a_forza(self):
        """am force-stop / kill: processo chiuso di colpo, nessuna riparazione."""
        self.main_vivo = self.guardia_viva = False

    def forza_interruzione(self):
        self.davanti = "impostazioni"
        self.servizio_giro()
        self.main_vivo = self.guardia_viva = False   # processo ucciso: la guardia muore con lui (stesso pacchetto)
        self.davanti = "home"

    def aggiornamento(self):
        self.repair("installazione dell'aggiornamento")   # Updater, prima di installare
        self.main_vivo = self.guardia_viva = False
        self.repair("aggiornamento di MG4 Vista")         # MY_PACKAGE_REPLACED
        self.avvio_servizio()


def scenario(nome, fn, atteso_r, atteso_360, noto=False):
    a = fn()
    r = a.retromarcia() if a.vista_installata else ("originale" if a.receiver == DEFAULT else "NESSUNA")
    t = a.tasto_360()
    ok = (r == atteso_r or (atteso_r == "una telecamera" and r in ("MG4 Vista", "originale"))) and t == atteso_360
    return nome, r, t, a.receiver, ok, noto


def main():
    def sana():
        a = Auto(); a.boot(); return a

    def crash_java():
        a = Auto(); a.boot(); assert a.retromarcia("crash_java") == "originale"; return a

    def crash_nativo():
        a = Auto(); a.boot(); assert a.retromarcia("crash_nativo") == "originale"; return a

    def senza_immagini():
        a = Auto(); a.boot(); assert a.retromarcia("senza_immagini") == "originale"; return a

    def lenta():
        a = Auto(); a.boot(); assert a.retromarcia("lenta") == "originale"; return a

    def pulsante():
        a = Auto(); a.boot(); a.disinstalla_dal_pulsante(); return a

    def impostazioni():
        a = Auto(); a.boot(); a.disinstalla_dalle_impostazioni_android(); return a

    def impostazioni_senza_launcher():
        a = Auto(launcher=False); a.boot(); a.disinstalla_dalle_impostazioni_android(); return a

    def adb_con_launcher():
        a = Auto(); a.boot(); a.disinstalla_adb(); return a

    def adb_senza_launcher():
        a = Auto(launcher=False); a.boot(); a.disinstalla_adb(); return a

    def forza():
        a = Auto(launcher=False); a.boot(); a.forza_interruzione(); return a

    def spegni_riaccendi():
        a = Auto(); a.boot(); a.spegnimento(); a.boot(); return a

    def aggiorna():
        a = Auto(); a.boot(); a.aggiornamento(); return a

    def altra_app():
        a = Auto(altra_app=True); a.boot(); return a

    # 0.0.4: un'altra app 360 ha spento il ricevitore ed è stata tolta
    def tolta_proposta():
        a = Auto(); a.receiver = DISABLED; a.boot(); assert a.proposta and not a.presa; return a

    def tolta_riaccesa():
        a = Auto(); a.receiver = DISABLED; a.boot(); a.riaccendi(); a.servizio_giro(); return a

    def tolta_riaccesa_poi_vista_tolta():
        a = Auto(launcher=False); a.receiver = DISABLED; a.boot(); a.riaccendi(); a.servizio_giro()
        a.disinstalla_dalle_impostazioni_android(); return a

    def tolta_non_ora_vista_tolta_senza_launcher():
        a = Auto(launcher=False); a.receiver = DISABLED; a.boot(); a.disinstalla_dalle_impostazioni_android(); return a

    def sospesa_senza_riavvio():
        a = Auto(); a.boot(); a.sospensione_e_risveglio(schermo_riavvia=False); return a

    def sospesa_con_riavvio():
        a = Auto(); a.boot(); a.sospensione_e_risveglio(); return a

    def chiusa_a_forza():
        a = Auto(launcher=False); a.boot(); a.chiusura_a_forza(); return a

    def avviso_mai_accettato():
        a = Auto(); a.avviso = False; a.boot(); return a

    def avviso_non_accetto():
        a = Auto(); a.avviso = False; a.boot(); a.tasto_360(); a.spegnimento(); a.boot(); return a

    def avviso_accettato_dopo():
        a = Auto(); a.avviso = False; a.boot(); a.retromarcia(); a.avviso = True; return a

    def non_ora_poi_store_toglie_vista():
        a = Auto(launcher=False); a.receiver = DISABLED; a.boot(); a.disinstalla_dallo_store(); return a

    def store_toglie_vista():
        a = Auto(launcher=False); a.boot(); a.disinstalla_dallo_store(); return a

    def task_manager_chiude():
        a = Auto(launcher=False); a.receiver = DISABLED; a.boot(); a.chiusura_dal_task_manager(); return a

    righe = [
        scenario("0.0.8 «Non ora», poi MG4 Store toglie MG4 Vista senza launcher (lascia la presa)", non_ora_poi_store_toglie_vista, "originale", "originale"),
        scenario("0.0.8 MG4 Store toglie MG4 Vista senza launcher", store_toglie_vista, "originale", "originale"),
        scenario("0.0.8 Task Manager chiude a forza MG4 Vista (lascia la presa) senza launcher", task_manager_chiude, "originale", "originale"),
        scenario("0.0.6 avviso di sicurezza non ancora accettato", avviso_mai_accettato, "originale", "avviso"),
        scenario("0.0.6 «Non accetto», poi riaccensione", avviso_non_accetto, "originale", "avviso"),
        scenario("0.0.6 avviso accettato dopo una retromarcia", avviso_accettato_dopo, "MG4 Vista", "MG4 Vista"),
        scenario("MG4 Vista sana", sana, "MG4 Vista", "MG4 Vista"),
        scenario("crash Java durante la retromarcia, poi R", crash_java, "MG4 Vista", "MG4 Vista"),
        scenario("crash nativo del motore, poi R", crash_nativo, "originale", "originale"),
        scenario("nessuna immagine, poi R", senza_immagini, "originale", "originale"),
        scenario("schermata non partita in 2 s, poi R", lenta, "MG4 Vista", "MG4 Vista"),
        scenario("Disinstalla dal pulsante", pulsante, "originale", "originale"),
        scenario("disinstallata dalle impostazioni di Android", impostazioni, "originale", "originale"),
        scenario("idem, senza launcher MG4", impostazioni_senza_launcher, "originale", "originale"),
        scenario("tolta con adb (presa attiva), con launcher", adb_con_launcher, "originale", "originale"),
        scenario("tolta con adb (presa attiva), senza launcher", adb_senza_launcher, "originale", "originale", noto=True),
        scenario("Forza interruzione (impostazioni)", forza, "originale", "originale"),
        scenario("spegnimento e riaccensione", spegni_riaccendi, "MG4 Vista", "MG4 Vista"),
        scenario("aggiornamento", aggiorna, "MG4 Vista", "MG4 Vista"),
        scenario("altra app 360 installata", altra_app, "originale", "originale"),
        scenario("0.0.5 sospensione e risveglio, servizio non ripartito", sospesa_senza_riavvio, "originale", "originale"),
        scenario("0.0.5 sospensione e risveglio, servizio ripartito (schermo acceso)", sospesa_con_riavvio, "MG4 Vista", "MG4 Vista"),
        scenario("0.0.5 MG4 Vista chiusa a forza (am force-stop / kill), senza launcher", chiusa_a_forza, "originale", "originale"),
        scenario("0.0.4 altra app tolta, ricevitore spento: proposta", tolta_proposta, "MG4 Vista", "MG4 Vista"),
        scenario("0.0.4 idem, «Riaccendi»", tolta_riaccesa, "MG4 Vista", "MG4 Vista"),
        scenario("0.0.4 «Riaccendi», poi MG4 Vista tolta senza launcher", tolta_riaccesa_poi_vista_tolta, "originale", "originale"),
        scenario("0.0.4 «Non ora», poi MG4 Vista tolta senza launcher", tolta_non_ora_vista_tolta_senza_launcher, "originale", "originale", noto=True),
    ]
    fail = 0
    print("| scenario | R apre | tasto 360 apre | ricevitore originale | esito |")
    print("|---|---|---|---|---|")
    for nome, r, t, rec, ok, noto in righe:
        esito = "✓" if ok else ("✗ rischio noto (vedi Errori rimasti)" if noto else "✗")
        print("| %s | %s | %s | %s | %s |" % (nome, r, t, rec, esito))
        fail += 0 if ok or noto else 1
    return 1 if fail else 0


if __name__ == "__main__":
    sys.exit(main())
