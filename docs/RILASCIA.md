# «Lascia la presa»: MG4 Store e MG4 Task Manager → MG4 Vista (dalla 0.0.8)

## Perché

La 360 originale (`com.saicmotor.hmi.aroundview`) apre la retromarcia con il ricevitore `.car.CarBroadcastReceiver`.
Se quel ricevitore resta spento e il launcher MG4 non c'è, in R non compare nessuna telecamera.

- **Fino alla 0.0.4** MG4 Vista lo spegneva mentre era sana: era la «presa».
- **Dalla 0.0.5** non lo spegne più (`Original.TAKE_DISABLED`): l'originale resta accesa e MG4 Vista si mette davanti a
  lei.

Restano però due casi:
- una presa rimasta da versioni vecchie;
- pezzi dell'originale spenti da un'altra app 360 tolta, quando l'utente ha detto «Non ora» alla riaccensione.

Il pulsante Disinstalla di MG4 Vista sistema tutto. Lo Store, l'adb e il Task Manager invece la tolgono o la chiudono
senza passare di lì. Con questa richiesta lo fanno prima.

## Richiesta (Store o Task Manager → MG4 Vista)

Broadcast esplicito, meglio ordinato (`sendOrderedBroadcast`) per avere la risposta.

| campo | valore |
|---|---|
| pacchetto di destinazione | `com.mg4.cam360` |
| azione | `com.mg4.cam360.action.LASCIA_PRESA` (nome fisso) |
| permesso del mittente | `com.mg4.cam360.permission.PRESA` (di firma: chi manda deve dichiarare `<uses-permission android:name="com.mg4.cam360.permission.PRESA" />` ed essere firmato con la chiave delle app MG4) |
| extra `da` (String, facoltativo) | chi chiede, per il log: `MG4 Store`, `MG4 Task Manager` |
| extra `risposta` (PendingIntent, facoltativo) | per chi non usa il broadcast ordinato |

Il ricevitore è `directBootAware`: risponde anche subito dopo l'accensione.

## Cosa fa MG4 Vista

Fa lo stesso del suo pulsante Disinstalla, ma non si chiude:
- **ricevitore:** il ricevitore della retromarcia dell'originale torna a DEFAULT;
- **senza un'altra app 360 installata:** anche tutti i pezzi spenti delle app originali (`aroundview` ed `evs`) tornano
  a DEFAULT;
- **con un'altra app 360 installata:** quei pezzi non si toccano, li gestisce lei;
- **sessione:** la sessione della telecamera si chiude, così la guardia non apre l'originale quando il processo viene
  chiuso a forza;
- **motore:** il segno «motore in avvio» si toglie, perché una chiusura voluta non è un crash.

## Risposta

- **Broadcast ordinato:** codice risultato `1` = retromarcia all'originale garantita, `0` = no; dati risultato =
  frase per il log.
- **`risposta`:** extra `esito` (`ok` / `errore`) e `messaggio`.

È `ok` quando, dopo la richiesta, una di queste è vera:
- il ricevitore è acceso;
- la 360 originale non è installata;
- il ricevitore lo spegne un'altra app 360 ancora installata, che lo gestisce lei.

## Ordine consigliato

- **Store:** `LASCIA_PRESA` → aspetta la risposta (massimo 3 s) → `PackageInstaller.uninstall`. Anche se la risposta
  non arriva, si disinstalla lo stesso: il launcher MG4, se c'è, riaccende l'originale da solo.
- **Task Manager:** `LASCIA_PRESA` → aspetta la risposta (massimo 3 s) → `forceStopPackage("com.mg4.cam360")`.

## Log

`verifica.presa`, alla richiesta e a ogni avvio (stato del ricevitore e «lascia la presa» pronto), e `360.originale`.
