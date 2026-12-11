# MG4 Vista

<p align="center"><img src="docs/hero.png" alt="MG4 Vista, le telecamere della MG4 con la grafica delle app MG4 (simulazione) · MG4 Vista, the MG4 cameras with the MG4 apps look (mock-up)" width="100%"></p>

<p align="center">
<b>Le telecamere della tua MG4 con la grafica delle app MG4</b><br>
<i>Your MG4 cameras with the MG4 apps look</i>
</p>

> 🛑 **Avviso di sicurezza.** MG4 Vista è un'app non ufficiale, ALPHA, non prodotta né approvata da MG/SAIC. Immagini,
> linee e distanze sono solo un aiuto: possono sbagliare, arrivare in ritardo o mancare. Controlla sempre di persona
> (specchietti, sguardo, sensori, telecamera originale) e non guardare lo schermo mentre guidi: il conducente resta
> l'unico responsabile. Al primo avvio l'app chiede di accettare questo avviso; finché non lo accetti, in retromarcia
> resta la telecamera originale.
> · **Safety notice.** MG4 Vista is an unofficial ALPHA app, not made or approved by MG/SAIC. Images, lines and
> distances are only an aid: they may be wrong, late or missing. Always check for yourself (mirrors, looking, sensors,
> original camera) and do not look at the screen while driving: the driver remains solely responsible. On first launch
> the app asks you to accept this notice; until you do, reverse keeps showing the original camera.

> ⚠️ **Disinstallazione.** Se non hai il launcher MG4, togli MG4 Vista dal suo pulsante **Disinstalla** (Impostazioni →
> Sistema) oppure da MG4 Store: così la retromarcia torna di sicuro alla telecamera originale.
> · **Uninstalling.** If you don't have the MG4 launcher, remove MG4 Vista with its own **Uninstall** button (Settings →
> System) or from MG4 Store: this way reverse surely goes back to the original camera.

<p align="center">
<a href="releases/MG4-Vista-0.0.8.apk"><img alt="Scarica / Download 0.0.8 ALPHA" src="https://img.shields.io/badge/Scarica%20%2F%20Download-0.0.8%20ALPHA-FFB020?style=for-the-badge&logo=android&logoColor=black"></a>
<a href="https://paypal.me/ErnestoMicco?locale.x=it_IT&country.x=IT"><img alt="Sostieni il progetto con PayPal · Support the project with PayPal" src="https://img.shields.io/badge/Sostieni%20%2F%20Support-PayPal-0070BA?style=for-the-badge&logo=paypal&logoColor=white"></a>
</p>

<p align="center">
🇮🇹 <a href="#italiano">Italiano</a> · 🇬🇧 <a href="#english">English</a> ·
<a href="#versioni">Novità</a> / <a href="#changelog">What's new</a>
</p>

> ⚠️ **ALPHA.** Versione di prova: usala sapendo che può avere errori. La telecamera originale dell'auto resta sempre
> disponibile: se MG4 Vista non parte, in retromarcia si apre quella. · **ALPHA.** Test version: use it knowing it may
> have bugs. The car's original camera always stays available: if MG4 Vista fails, reverse opens the original.

> ℹ️ **Non è l'altra «MG4 360».** Esiste un'app chiamata «MG4 360» di un altro sviluppatore (`com.drivehub.kamera`).
> MG4 Vista è un'altra app (`com.mg4.cam360`, prima si chiamava anche lei MG4 360) e non contiene codice di quella.
> Se le hai tutte e due, nelle impostazioni di MG4 Vista scegli quale apre la telecamera in retromarcia.
> · **This is not the other “MG4 360”.** There is an app called “MG4 360” by another developer (`com.drivehub.kamera`).
> MG4 Vista is a different app (`com.mg4.cam360`, it used to be called MG4 360 as well) and contains none of its code.
> If you have both, choose in MG4 Vista's settings which one opens the camera in reverse.

> 🛍️ Si trova anche nello **[MG4 Store](https://github.com/ernestomicco2026-cell/store)**, con l'etichetta ALPHA ·
> Also available in the **[MG4 Store](https://github.com/ernestomicco2026-cell/store)**, labelled ALPHA.

---

## Schermate / Screenshots

<table>
<tr>
<td width="50%" valign="top"><img src="docs/schermata-360.png" alt="Auto con la 360°: telecamera posteriore, linee che seguono lo sterzo e vista dall'alto (simulazione)" width="100%"><br>
<sub><b>Con la 360°</b>: telecamera, linee che seguono lo sterzo, distanza e vista dall'alto · <i><b>With 360°</b>: camera, steering guide lines, distance and top view</i></sub></td>
<td width="50%" valign="top"><img src="docs/schermata-solo-posteriore.png" alt="Auto con la sola retrocamera: immagine posteriore a tutto schermo (simulazione)" width="100%"><br>
<sub><b>Sola retrocamera</b>: immagine a tutto schermo, linee e sensori · <i><b>Rear camera only</b>: full-screen image, lines and sensors</i></sub></td>
</tr>
<tr>
<td width="50%" valign="top"><img src="docs/sentinella.png" alt="Sentinella attiva, schermo scuro con l'avviso (simulazione)" width="100%"><br>
<sub><b>Sentinella</b>: schermo scuro con l'avviso leggibile da fuori · <i><b>Sentry</b>: dark screen with a notice readable from outside</i></sub></td>
<td width="50%" valign="top"><img src="docs/impostazioni-sistema.png" alt="Impostazioni, sezione Sistema (simulazione)" width="100%"><br>
<sub><b>Impostazioni</b> come le altre app MG4 · <i><b>Settings</b> like the other MG4 apps</i></sub></td>
</tr>
</table>

---

## Italiano

MG4 Vista mostra le telecamere della **MG4** con la grafica delle app MG4: un'unica app per i software
**SWI68, SWI69, SWI132 e SWI133** (anche DBI68, trattato come SWI68). Funziona sulle auto con la **telecamera 360°** e
su quelle con la **sola telecamera posteriore**. Usa quello che c'è già in auto (il motore delle telecamere dell'app
originale): nessuna libreria dell'auto è dentro l'APK.

**Indice:** [Cosa fa](#cosa-fa) · [Installazione](#installazione) · [Aggiornamenti](#aggiornamenti) · [La telecamera originale](#la-telecamera-originale) · [Segnalare un problema](#segnalare-un-problema) · [Sostieni il progetto](#sostieni-il-progetto) · [Versioni](#versioni)

### Cosa fa

| | Auto con la 360° | Auto con la sola retrocamera |
|---|---|---|
| Retromarcia | si apre MG4 Vista al posto dell'originale (se MG4 Vista non parte entro 2 s, l'originale) | resta la telecamera originale |
| Immagine | anteriore, posteriore, sinistra, destra, grandangolo o raddrizzata | posteriore a tutto schermo |
| Vista dall'alto e vista ruote | sì, con la distanza dal marciapiede | no |
| Linee che seguono lo sterzo | sì (quelle dell'originale e la traiettoria) | sì, disegnate da MG4 Vista, posizione indicativa |
| Sensori di parcheggio e distanza minima | sì | sì, se l'auto li ha |
| Telecamera laterale con la freccia | sì, a bassa velocità | no |
| Anteprima nel riquadro del launcher | sì (serve un launcher che la supporti) | no |
| Dashcam in marcia | sì, quattro telecamere in un'immagine | sì, retrocamera |
| Sentinella | sì, se l'auto permette tutto quello che serve | solo retrocamera e sensori, se l'auto permette tutto quello che serve |

**Dashcam.** Si accende nelle impostazioni (spenta di serie) e poi parte da sola quando guidi. Con una chiavetta USB
registra di continuo in `MG4Vista/Dashcam`, a spezzoni di un minuto, e cancella i più vecchi quando lo spazio finisce:
la chiavetta è consigliata. Urti e il pallino rosso «Salva evento» salvano una clip con i 30 s prima e i 30 s dopo
nella memoria interna o sulla chiavetta, come scegli tu; la registrazione continua non li cancella mai. Su ogni
immagine ci sono data e ora. Niente audio. Si mette in pausa quando apri MG4 Vista, l'anteprima o la sentinella.

**Sentinella.** Si accende solo in P, ad auto ferma. Dopo 60 s chiude le porte e spegne il clima; l'auto resta accesa.
Registra brevi clip (30 s prima e 30 s dopo) solo quando succede qualcosa: un ostacolo che si avvicina ai sensori, un
urto, un movimento nelle immagini. Niente audio, niente in rete: le clip vanno sulla chiavetta USB (cartella
`MG4Vista/Sentinella`) o, senza chiavetta, nella memoria interna con un limite di spazio. Si ferma quando apri l'auto,
se cambi marcia, con la batteria sotto la soglia o a fine tempo; a tempo scaduto o con la batteria bassa l'auto si
spegne da sola. Le luci diurne (o i fari, quando è buio) restano accese, perché l'auto è accesa. Se l'auto non
permette una di queste cose, la sentinella non compare.

### Installazione

Scarica `MG4-Vista-0.0.8.apk` dalla cartella [`releases/`](releases/) e installalo come una normale app (chiavetta USB
con il file manager dell'auto, oppure `adb install -r MG4-Vista-0.0.8.apk`). Si installa sopra le versioni di prova
«MG4 360» già in auto, senza disinstallarle.

### Aggiornamenti

In Wi-Fi gli aggiornamenti si scaricano e si installano da soli. Con la connessione dati dell'auto prima ti chiede
l'ok, con il peso del file, perché l'auto ha pochi MB di dati: vale anche per gli aggiornamenti obbligatori. La voce
è in Impostazioni → Sistema → «Con la connessione dati: chiedi prima».

### La telecamera originale

MG4 Vista non blocca mai la telecamera dell'auto. Dalla 0.0.5 non spegne più niente dell'app originale: in
retromarcia l'originale si apre come sempre e MG4 Vista si mette davanti a lei. Se MG4 Vista è chiusa o non parte,
resta l'originale. Per toglierla usa **Impostazioni → Sistema → Disinstalla
MG4 Vista**: prima la telecamera originale torna com'era, poi Android chiede la conferma.

Se un'altra app 360 (per esempio MG4 Camera Mod) ha spento la telecamera originale, MG4 Vista non la tocca finché
quell'app è installata. Se l'app viene tolta e lascia l'originale spenta, MG4 Vista chiede se riaccenderla e lo fa
solo se rispondi «Riaccendi».

### Segnalare un problema

In Impostazioni → Sistema → Prove e diagnostica, **Invia diagnostica** manda il registro di MG4 Vista in forma anonima.
Nel registro non ci sono immagini delle telecamere, clip, posizione né dati personali. Le segnalazioni si aprono nelle
issue di questo repository.

### Sostieni il progetto

MG4 Vista è e resterà **gratuita**. Se ti è utile e ti va di contribuire alle ore passate a svilupparla e provarla in
auto, puoi lasciare un'offerta: è del tutto **volontaria** e **non c'è un importo minimo**. Anche solo **2 €** sono un
aiuto prezioso per continuare a provare in auto le nuove versioni. Una stella al repository o una segnalazione sono
già un aiuto. Grazie!

[![Offrimi un caffè con PayPal](https://img.shields.io/badge/Offrimi%20un%20caff%C3%A8-PayPal-0070BA?style=for-the-badge&logo=paypal&logoColor=white)](https://paypal.me/ErnestoMicco?locale.x=it_IT&country.x=IT)

### Versioni

#### 0.0.8 (ALPHA)

- Motore della 360: vale come prova di crash anche la guardia che vede chiudersi MG4 Vista di colpo mentre il motore
  parte; una chiusura normale no.
- Aggiornamento: se l'installazione da sola non riesce, MG4 Vista la chiede a MG4 Store (dalla 0.4.4); se lo Store non
  c'è o è vecchio, avviso «Aggiorna da MG4 Store». Durante l'installazione la telecamera originale non si apre più
  (nella 0.0.7 la correzione non funzionava).
- «Lascia la presa» per MG4 Store e MG4 Task Manager: prima di togliere o chiudere MG4 Vista la retromarcia torna
  all'originale.
- Sentinella: quello che il modello non ha (clima e spegnimento su SWI69/SWI132) è «non disponibile», non un errore.
- Si compila da un repository appena scaricato (strumenti in tools/, scaricati da Google con controllo).

#### 0.0.7 (ALPHA)

- Il motore della 360 non si blocca più da solo per un avvio interrotto senza crash (schermata chiusa subito, auto
  spenta, sospensione, app chiusa da Android). Si blocca solo con una prova vera: crash registrato dal sistema o due
  arresti di fila. Si sblocca da solo al primo test automatico riuscito ad auto ferma. In retromarcia, finché c'è un
  dubbio, resta sempre la 360 originale.
- Sentinella: la batteria si rilegge per qualche secondo prima di dirla mancante e, se serve, si legge anche dal
  CarBMSManager. Sulle SWI69 e SWI132 la batteria arriva da lì; clima e spegnimento a fine sentinella non si toccano.
- Verso dello sterzo: la prova conta solo con il volante oltre 90°, sotto i 20 km/h e con freccia e volante fermi da un
  secondo. Nella diagnostica il conteggio delle conferme.
- Aggiornamento da dentro l'app: durante l'installazione non si apre più la telecamera originale.

#### 0.0.6 (ALPHA)

- Linee di traiettoria dal lato giusto: sulle MG4 l'angolo del volante è positivo a sinistra e negativo a destra, e le
  linee piegavano al contrario. Corretto in tutte le viste (dall'alto, ruote, retrocamera).
- Chi aveva acceso «Inverti lo sterzo» per raddrizzarle se lo ritrova spento una volta, da solo. L'opzione resta.
- Una prova per viaggio, solo lettura: con la freccia accesa e il volante girato, l'app controlla che il verso sia
  quello delle MG4 e lo scrive nel log.
- Avviso di sicurezza al primo avvio, da accettare. Finché non lo accetti MG4 Vista non si mette davanti in retromarcia
  e resta la telecamera originale. Si rilegge da Impostazioni → Sistema.
- Striscia ALPHA fissa in alto nella schermata delle telecamere: ricorda che è un'app di prova e che può essere
  pericolosa. La stessa striscia è in cima all'avviso di sicurezza al primo avvio.

#### 0.0.5 (ALPHA)

- Retromarcia sempre con una telecamera: MG4 Vista non spegne più la retromarcia della 360 originale. L'originale si
  apre come sempre e MG4 Vista si mette davanti; se MG4 Vista è chiusa, resta l'originale.
- Il servizio della retromarcia riparte anche quando l'infotainment si risveglia senza un riavvio completo, e un
  controllo ogni 15 minuti lo riavvia se manca.
- Aggiornamento da dentro l'app: corretto l'errore «Not allowed to install non-system apps on internal storage».
- Verifiche più chiare: chi riceve la retromarcia adesso e l'ultimo risveglio.

#### 0.0.4 (ALPHA)

- Con un'altra app 360 installata la verifica non segna più un errore quando la telecamera originale è spenta da
  quell'app: lo dice e basta. Nel test una sola riga dice chi si apre davvero in retromarcia.
- Se un'app 360 tolta lascia spenta la telecamera originale, MG4 Vista chiede «La riaccendo?» e la riaccende solo con
  l'ok; «Non ora» la richiede al massimo una volta al giorno.
- Tolto l'errore grafico che compariva a ogni apertura della vista Ruote.
- Aggiornamenti dall'app: lo scaricamento riprende da dove si era fermato dopo una caduta di rete e si ferma se la
  rete passa ai dati, per chiedere prima.

#### 0.0.3 (ALPHA)

- Grafica nuova a tre schede, come il launcher: a sinistra marcia, velocità, scelta della visuale con sei tasti
  grandi e distanza dall'ostacolo; al centro la vista dall'alto, sempre presente; a destra la telecamera. In
  «Dall'alto» a destra c'è la telecamera di marcia (posteriore in R). Sopra l'immagine non ci sono più pulsanti.
- Pressione delle gomme accanto alle ruote: si accende nelle impostazioni (Sensori), di serie è spenta.
- Sola retrocamera: scheda dei dati a sinistra e retrocamera grande.
- Vista Ruote: le quattro immagini si vedono di nuovo (prima i riquadri restavano neri). Se la copia non riesce si
  vedono le telecamere laterali intere, mai riquadri neri.
- Vista Ruote: il nome «Post. sinistra» non finisce più sopra l'avviso in basso.
- Vista dall'alto, anche nel riquadro piccolo e nella vista Ruote: l'auto copre tutta la zona sotto la macchina, niente
  più rettangolo nero.
- Nuova verifica della vista Ruote e colore medio di ogni telecamera nei log, per il confronto con la 360 originale.

#### 0.0.2 (ALPHA)
- Dashcam in marcia: registrazione continua sulla chiavetta USB, urti e «Salva evento» con 30 s prima e dopo,
  nella memoria interna o sulla chiavetta a scelta
- Data e ora scritte su tutte le clip, anche quelle della sentinella
- Sentinella: avviso che le luci diurne restano accese e stato delle luci nel registro

#### 0.0.1 (ALPHA)
- Nome nuovo: **MG4 Vista** (prima MG4 360), uguale in tutte le lingue; il pacchetto resta lo stesso
- La telecamera originale non resta mai bloccata: presa solo mentre MG4 Vista è accesa e funziona, rimessa a posto a
  ogni spegnimento, errore, aggiornamento e disinstallazione; guardia che apre l'originale se MG4 Vista si chiude
  all'improvviso; ripiego all'originale se MG4 Vista non parte entro 2 s
- Convivenza con l'altra app «MG4 360»: scegli tu chi apre la telecamera in retromarcia
- Auto con la sola retrocamera: immagine posteriore a tutto schermo, linee che seguono lo sterzo, sensori
- Anteprima della telecamera laterale nel riquadro del launcher MG4, con la freccia
- Sentinella: registra brevi clip quando succede qualcosa mentre sei lontano
- Impostazioni nuove sul modello delle app MG4, con Disinstalla in rosso; icona nuova
- Aggiornamenti: in Wi-Fi da soli, con i dati dell'auto solo dopo il tuo ok
- Controlli automatici a ogni avvio, con l'esito nel registro

---

## English

MG4 Vista shows the **MG4** cameras with the MG4 apps look: one app for the **SWI68, SWI69, SWI132 and SWI133**
software (DBI68 too, handled as SWI68). It works on cars with the **360° camera** and on cars with the **rear camera
only**. It uses what is already in the car (the camera engine of the original app): no car library is inside the APK.

### Features

| | Cars with 360° | Rear camera only |
|---|---|---|
| Reverse | MG4 Vista opens instead of the original (if it does not start within 2 s, the original) | the original camera stays |
| Image | front, rear, left, right, wide-angle or straightened | rear, full screen |
| Top view and wheel view | yes, with the distance to the kerb | no |
| Steering guide lines | yes (the original ones and the path) | yes, drawn by MG4 Vista, approximate position |
| Parking sensors and minimum distance | yes | yes, if the car has them |
| Side camera with the indicator | yes, at low speed | no |
| Preview in the launcher tile | yes (needs a launcher that supports it) | no |
| Dashcam while driving | yes, four cameras in one picture | yes, rear camera |
| Sentry | yes, if the car allows everything it needs | rear camera and sensors only, if the car allows everything it needs |

**Dashcam.** You turn it on in the settings (off by default), then it starts by itself when you drive. With a USB
stick it records continuously in `MG4Vista/Dashcam`, in one-minute parts, deleting the oldest when space runs out: a
stick is recommended. Impacts and the red “Save event” dot save a clip with 30 s before and 30 s after, in internal
memory or on the stick, as you choose; continuous recording never deletes them. Date and time are on every picture.
No audio. It pauses when you open MG4 Vista, the preview or the sentry.

**Sentry.** It starts only in P, with the car stopped. After 60 s it locks the doors and turns the climate off; the
car stays on. It records short clips (30 s before and 30 s after) only when something happens: an obstacle getting
close to the sensors, an impact, movement in the images. No audio, nothing online: clips go to the USB stick (folder
`MG4Vista/Sentinella`) or, without a stick, to internal memory with a space limit. It stops when you unlock the car,
change gear, when the battery drops below the threshold or when time is up; when time is up or the battery is low the
car switches itself off. The daytime running lights (or the headlights, when it is dark) stay on, because the car is
on. If the car does not allow one of these things, the sentry does not show up.

### Installation

Download `MG4-Vista-0.0.8.apk` from the [`releases/`](releases/) folder and install it like a normal app (USB stick with
the car's file manager, or `adb install -r MG4-Vista-0.0.8.apk`). It installs over the “MG4 360” test versions already
in the car, without uninstalling them.

### Updates

On Wi-Fi updates download and install by themselves. On the car's mobile data it asks first, showing the file size,
because the car has few MB of data; this applies to mandatory updates too. The option is in Settings → System → “On
mobile data: ask first”.

### The original camera

MG4 Vista never blocks the car's camera. From 0.0.5 it no longer switches off any part of the original app: in reverse
the original opens as always and MG4 Vista places itself in front of it. If MG4 Vista is closed or does not start, the
original stays. To remove it use **Settings → System → Uninstall MG4 Vista**: first the original camera goes back
as it was, then Android asks for confirmation.

If another 360 app (for example MG4 Camera Mod) has switched off the original camera, MG4 Vista leaves it alone while
that app is installed. If the app is removed and leaves the original switched off, MG4 Vista asks whether to switch it
back on, and does so only if you answer “Switch on”.

### Reporting a problem

In Settings → System → Tests and diagnostics, **Send diagnostics** sends MG4 Vista's log anonymously. The log contains
no camera images, no clips, no location and no personal data. Please open an issue in this repository.

### Support the project

MG4 Vista is and will stay **free**. If you find it useful, you can leave a **voluntary** donation, **no minimum
amount**: even **€2** helps to keep testing new versions in the car. A star or a bug report helps too. Thank you!

[![Buy me a coffee with PayPal](https://img.shields.io/badge/Buy%20me%20a%20coffee-PayPal-0070BA?style=for-the-badge&logo=paypal&logoColor=white)](https://paypal.me/ErnestoMicco?locale.x=it_IT&country.x=IT)

### Changelog

#### 0.0.8 (ALPHA)

- 360 engine: the guard seeing MG4 Vista close suddenly while the engine starts also counts as crash proof; a normal
  close does not.
- Update: if installing by itself fails, MG4 Vista asks MG4 Store (from 0.4.4); if the Store is missing or old, notice
  «Update from MG4 Store». During the installation the original camera no longer opens (the 0.0.7 fix did not work).
- «Release the hold» for MG4 Store and MG4 Task Manager: before MG4 Vista is removed or closed, reverse goes back to the
  original.
- Sentry: what the model does not have (climate and switch-off on SWI69/SWI132) is «not available», not an error.
- Builds from a freshly cloned repository (tools in tools/, downloaded from Google and checked).

#### 0.0.7 (ALPHA)

- The 360 engine no longer locks itself after a start that was interrupted without a crash (screen closed at once, car
  switched off, standby, app closed by Android). It locks only with real proof: a crash recorded by the system or two
  stops in a row. It unlocks by itself at the first successful automatic test with the car stopped. In reverse, while
  in doubt, the original 360 always stays.
- Sentry: the battery is read again for a few seconds before it counts as missing and, if needed, also from the
  CarBMSManager. On SWI69 and SWI132 the battery comes from there; climate and switching off at the end are not touched.
- Steering direction: the check counts only with the wheel beyond 90°, below 20 km/h and with indicator and wheel held
  for one second. Diagnostics shows how many times it was confirmed.
- In-app update: the original camera no longer opens during the installation.

#### 0.0.6 (ALPHA)

- Trajectory lines on the correct side: on MG4 cars the steering angle is positive to the left and negative to the
  right, and the lines bent the wrong way. Fixed in every view (top, wheels, rear camera).
- If you had turned on “Invert steering” to straighten them, it is switched off once, automatically. The option stays.
- One read-only check per trip: with the indicator on and the wheel turned, the app checks the direction matches the
  MG4 one and writes it to the log.
- Safety notice on first launch, to be accepted. Until you accept it, MG4 Vista does not take over in reverse and the
  original camera stays. You can read it again in Settings → System.
- Fixed ALPHA strip at the top of the camera screen: a reminder that this is a test app and may be dangerous. The same
  strip sits at the top of the safety notice on first launch.

#### 0.0.5 (ALPHA)

- Reverse always shows a camera: MG4 Vista no longer switches off the reverse trigger of the original 360. The original
  opens as always and MG4 Vista places itself in front; if MG4 Vista is closed, the original stays.
- The reverse service restarts even when the infotainment wakes up without a full restart, and a check every 15
  minutes restarts it if it is missing.
- In-app update: fixed the error “Not allowed to install non-system apps on internal storage”.
- Clearer checks: who receives reverse right now and the last wake-up.

#### 0.0.4 (ALPHA)

- With another 360 app installed, the check no longer reports an error when that app has switched off the original
  camera: it just says so. In the test a single line says what really opens in reverse.
- If a removed 360 app leaves the original camera switched off, MG4 Vista asks “Shall I switch it back on?” and does it
  only with your OK; “Not now” asks again at most once a day.
- Removed the graphics error that showed up every time the Wheels view opened.
- In-app updates: the download resumes where it stopped after a network drop, and stops if the network switches to
  mobile data, to ask first.

#### 0.0.3 (ALPHA)

- New three-panel layout, like the launcher: on the left gear, speed, six large view buttons and the distance to the
  nearest obstacle; in the middle the top view, always there; on the right the camera. In “Top view” the right panel
  shows the driving camera (rear in R). No more buttons over the image.
- Tyre pressure next to the wheels: switch it on in the settings (Sensors), off by default.
- Rear camera only: data panel on the left and a large rear camera.
- Wheels view: the four images show again (the tiles used to stay black). If the copy fails you get the full side
  cameras, never black tiles.
- Wheels view: the “Rear left” label no longer sits on top of the notice at the bottom.
- Top view, also in the small panel and in the Wheels view: the car covers the whole area under the car, no more black
  rectangle.
- New check for the Wheels view and average colour of each camera in the logs, to compare with the original 360.

#### 0.0.2 (ALPHA)
- Dashcam while driving: continuous recording on the USB stick, impacts and “Save event” with 30 s before and after,
  in internal memory or on the stick as you choose
- Date and time written on every clip, sentry clips included
- Sentry: notice that the daytime running lights stay on, light state in the log

#### 0.0.1 (ALPHA)
- New name: **MG4 Vista** (formerly MG4 360), the same in every language; the package stays the same
- The original camera is never left blocked: taken only while MG4 Vista is running and healthy, put back at every
  switch-off, error, update and uninstall; a guard opens the original if MG4 Vista closes suddenly; fallback to the
  original if MG4 Vista does not start within 2 s
- Coexistence with the other “MG4 360” app: you choose which one opens the camera in reverse
- Rear-camera-only cars: full-screen rear image, steering guide lines, sensors
- Side camera preview in the MG4 launcher tile, with the indicator
- Sentry: records short clips when something happens while you are away
- New settings on the MG4 apps model, with a red Uninstall; new icon
- Updates: on Wi-Fi by themselves, on the car's data only after your OK
- Automatic checks at every start, with the result in the log
