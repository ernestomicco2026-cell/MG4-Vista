# MG4 Vista — regole del progetto

## Che cos'è
- **App unica.** MG4 Vista (pacchetto `com.mg4.cam360`, ex MG4 360) è l'app delle telecamere per l'infotainment MG4,
  un'unica app per SWI68, SWI69, SWI132 e SWI133. Il modello si riconosce da solo (`Model.java`), la dotazione anche
  (`Dotazione.java`).
- **360°:** usa il motore dell'app originale `com.saicmotor.hmi.aroundview`. Le librerie si caricano dall'originale
  installata, non si ridistribuiscono mai.
- **Sola retrocamera:** Camera2, come `com.saicmotor.evs`.
- **Utente di sistema:** gira con `android.uid.system` (sharedUserId) ed è firmata con la chiave platform.
- **La telecamera originale deve restare sempre disponibile.**
  - Dalla 0.0.5 MG4 Vista non spegne più il ricevitore della retromarcia dell'originale (`Original.TAKE_DISABLED`): si
    mette davanti a lei.
  - Motore bloccato o in dubbio → in R parte la 360 originale (`Motore.java`, dalla 0.0.7).
  - La guardia (processo `:guardia`) apre l'originale se MG4 Vista muore mentre mostra una telecamera aperta dall'auto.
- **Avviso di sicurezza** (0.0.6): finché non è accettato, MG4 Vista non sostituisce mai l'originale. Il testo è in
  `i18n.py` (`av_*`). Se cambia il testo, si alza `Avviso.VERSION`.
- **Contratti con le altre app** (documenti in `docs/`):
  - `ANTEPRIMA_API.md`: anteprima per il launcher;
  - `STORE-INSTALLA.md`: aggiornamento tramite MG4 Store di riserva;
  - `RILASCIA.md`: intent `com.mg4.cam360.action.LASCIA_PRESA` per Store e Task Manager.

## Come rispondere
- Sempre in italiano, in modo semplice.
- Se manca qualcosa (un file, uno strumento, una chiave), fermarsi e chiedere a Ernesto. Non inventare.

## Git, GitHub e Store
- **Niente su GitHub senza l'ok esplicito di Ernesto.** Prima si consegnano l'APK di prova
  (`APK_SUFFIX=-prova ./build.sh`), il resoconto e il copione di MG4 Collaudo; dopo l'ok si fa commit e push.
- **Commit:** sempre `Aggiornamento`, autore `ernestomicco2026-cell <ernesto.micco@gmail.com>`. I dettagli vanno solo
  nel changelog del README.
- **Pubblicazione:**
  - APK in `releases/MG4-Vista-<versione>.apk`. Gli APK vecchi restano, e restano anche le Release.
  - `releases/latest.json` alla radice con `version`, `versionCode`, `apk`, `size`, `sha256`, `notes`.
  - La Release su GitHub la crea l'azione «Release automatica»: non a mano.
- **Store:** nel catalogo dello Store (repository `Store`) MG4 Vista è di tipo **locale**. L'APK sta in `apk/vista/`
  (uno solo); in `fonti.json` si aggiornano `versione` e `note`. Lo aggiorna la regia, oppure Ernesto lo chiede
  esplicitamente. Prima si copia il nuovo APK, poi si toglie il vecchio: mai un momento senza file.
- **Log delle auto:** in sola lettura, nel repository `mg4-launcher-logs`, cartelle `360-<modello>/<installazione>/`.
  Mai log di prova nella cartella vera.

## Segreti (mai nel repository, mai stampati)
- `keys/platform.p12`: chiave di firma.
- `tools/log-token.txt` e `tools/log-relay.txt`: chiave e indirizzo del ponte Cloudflare dei log (oppure
  `MG4_LOG_TOKEN` / `MG4_LOG_RELAY`). Mai un token GitHub nell'APK.
- `.gitignore` li esclude. `build.sh` li cerca nel repository e poi nella cartella accanto (`../keys`, `../tools`, come
  nell'Occorrente).
- Nei log nessun dato personale: niente telaio, posizione, indirizzi o contatti.

## Come compilare
```bash
./build.sh                     # APK finale in build/MG4-Vista-<VERSION_NAME>.apk
APK_SUFFIX=-prova ./build.sh   # APK di prova
```
- Serve Java (JDK 17 o più recente), `python3`, `zip`, `unzip`, `curl`.
- `tools/aapt2` e `tools/src/Sign.java` sono nel repository. `android.jar` (API 28, platform-28_r06), `d8.jar`
  (R8 8.5.35) e `apksig.jar` (8.5.2) si scaricano da Google con sha256 controllato, se mancano.
- Se manca un file, `build.sh` dice quale allegare.
- Passaggi: `i18n.py` (testi) → aapt2 → javac (bytecode 8) → D8 → firma v1+v2.

## Prove prima di ogni consegna
```bash
python3 i18n.py && APK_SUFFIX=-prova ./build.sh
python3 test/controlli.py               # testi, permessi, sicurezza, regole fisse
python3 test/motore.py                  # protezione del motore e verso dello sterzo (classi vere)
python3 test/sterzo.py                  # linee di traiettoria (classe Geometry vera)
python3 test/simulatore_originale.py    # retromarcia e originale in tutti i casi
```
- **Copione di MG4 Collaudo:** `collaudo/copioni/com.mg4.cam360/<versione>.json`, controllato con il validatore di
  MG4 Collaudo. I passi fisici sono richieste all'utente.
- **Resoconto:** tabelle «Errori trovati → corretti», «Errori rimasti (e perché)», «Controllo danni: area | controllato
  come | esito».

## Regole fisse
- **Testi:** tutti in `i18n.py`, in 8 lingue (it, en, es, de, pt, fr, tr, pl). Nel codice nessun testo visibile.
- **Log:** sempre in italiano, date con `Locale.US`. Chiavi `verifica.*` per ogni controllo (`verifica.motore`,
  `verifica.sentinella`, `sterzo.verifica`, `verifica.aggiornamenti`, `verifica.presa`, …).
- **Comandi all'auto:**
  - nessun comando in marcia;
  - la sentinella chiude le porte solo in P dopo la conferma;
  - lo spegnimento a fine sentinella passa solo dal servizio veicolo SAIC.
- **Aggiornamenti:** in Wi-Fi da soli; con i dati si chiede prima, con il peso in MB. Se l'installazione da sola non
  riesce, si chiede a MG4 Store.
- **Grafica:** palette MG4 fissa (`Theme.java`). Disinstalla in rosso. Striscia ALPHA fissa in alto.
- **README:** changelog in italiano e in inglese, solo numeri di versione, niente date.
- **A ogni versione:**
  - `VERSION_CODE` e `VERSION_NAME` in `version.properties`;
  - changelog del README;
  - copione;
  - resoconto;
  - Occorrente (`ProgettiMG4/360/Occorrente` sul NAS).
