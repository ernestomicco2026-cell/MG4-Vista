# MG4 Vista → MG4 Store: «installa per me» (dalla 0.0.8)

MG4 Vista si aggiorna da sola: scarica dal catalogo dello Store, controlla peso e sha256, segue la regola Wi-Fi/dati
e installa con il PackageInstaller (dalla 0.0.5 con memoria interna esplicita: così funziona, vedi i log del 09/12 e
del 10/12). Se l'installazione da sola **non riesce** (per esempio «Not allowed to install non-system apps on internal
storage», visto con la 0.0.4), MG4 Vista chiede a MG4 Store di installare lo stesso file. Lo Store 0.4.4 implementa la
sua parte.

## Richiesta (MG4 Vista → Store)

Broadcast esplicito, mandato con `sendBroadcast(intent, "com.mg4.cam360.permission.AGGIORNA")`.

| campo | valore |
|---|---|
| pacchetto di destinazione | `com.mg4.store` |
| azione | `com.mg4.store.action.INSTALLA` |
| flag | `FLAG_INCLUDE_STOPPED_PACKAGES` |
| extra `pacchetto` (String) | `com.mg4.cam360` |
| extra `versione` (String) | versione da installare, per esempio `0.0.9` |
| extra `sha256` (String) | sha256 dell'APK, minuscolo, già controllato da MG4 Vista |
| extra `dimensione` (long) | byte dell'APK |
| extra `uri` (String) | `content://com.mg4.cam360.aggiornamenti/apk/MG4-Vista-<versione>.apk` |
| extra `risposta` (PendingIntent) | dove rispondere (vedi sotto) |

## Cosa deve fare lo Store

1. **Dichiarare** `<uses-permission android:name="com.mg4.cam360.permission.AGGIORNA" />`. È di firma: lo hanno solo le
   app MG4 firmate con la stessa chiave. Serve per due cose:
   - ricevere la richiesta: il ricevitore dello Store può chiedere lo stesso permesso a chi manda, con
     `android:permission`;
   - leggere il file dal provider di MG4 Vista.
2. **Ricevitore** esportato per `com.mg4.store.action.INSTALLA` (la presenza del ricevitore è il modo in cui MG4 Vista
   capisce che lo Store è abbastanza nuovo: `queryBroadcastReceivers`).
3. **Controlli prima di installare:**
   - `pacchetto` deve essere `com.mg4.cam360`;
   - la versione deve essere più nuova di quella installata;
   - il file letto da `uri` deve avere esattamente `dimensione` byte e lo `sha256` dato;
   - meglio ancora se lo sha256 coincide con quello del catalogo per quella versione.
4. **Installazione:** con il proprio PackageInstaller (come per ogni app del catalogo).
5. **Risposta:** `risposta.send(context, 0, intent)` con l'extra `esito` (String) e l'extra `messaggio` (String,
   facoltativo, in italiano, finisce nel log). Valori di `esito`:
   - `in_corso`: installazione partita;
   - `ok`: installata;
   - `rifiutato`: controlli non passati;
   - `errore`: installazione fallita.

## Cosa fa MG4 Vista con la risposta

- `ok` e `in_corso`: solo una riga nel log `aggiornamento.store`.
- `rifiutato` ed `errore`: avviso «Aggiorna da MG4 Store» (notifica e riga in Impostazioni → Sistema con il pulsante
  «Apri MG4 Store»).
- Store assente o senza il ricevitore (versione vecchia): lo stesso avviso, senza mandare niente.

## Provider del file

- Autorità `com.mg4.cam360.aggiornamenti`, permesso di lettura `com.mg4.cam360.permission.AGGIORNA`.
- Solo lettura, solo i nomi `MG4-Vista-<numeri>.apk` della cartella `files/aggiornamenti/` di MG4 Vista (uno alla
  volta).
- Il file resta finché MG4 Vista non risulta aggiornata (al controllo successivo si cancella).
- Tipo `application/vnd.android.package-archive`. Si legge con
  `getContentResolver().openFileDescriptor(Uri.parse(uri), "r")`.

## Log

`aggiornamento.store` (richiesta, lettura del file da parte dello Store, risposta, avviso) e
`verifica.aggiornamenti`.
