# MG4 Vista — API dell'anteprima (versione 1)

Servizio di MG4 Vista che disegna una telecamera laterale dentro una superficie prestata da un'altra app (il launcher
MG4, riquadro dell'auto quando si mette la freccia). Solo sulle auto con la 360°.

API scritta da zero per MG4 Vista: nomi, transazioni, codici e numeri sono suoi. Non deriva da altre app.

> **Contratto unico (verificato sul codice di `Anteprima.java`, 0.0.3).** L'interface token è
> **`com.mg4.vista.anteprima`**. `com.mg4.cam360.Anteprima` è solo il nome della classe del servizio (serve per il
> bind esplicito), **non** il token. Un vecchio documento della «MG4 Vista 360 0.4.0», strada mai pubblicata, usava
> `com.mg4.cam360.Anteprima` come token, con transazioni AVVIA/FERMA/LATO/DIMENSIONI: non vale e nessun APK lo
> implementa. Con quel token il servizio risponde con `SecurityException` (enforceInterface).

## Collegamento

| Cosa | Valore |
|---|---|
| Pacchetto | `com.mg4.cam360` |
| Servizio | `com.mg4.cam360.Anteprima`: nome della classe per il bind esplicito, non il token (c'è anche l'azione `com.mg4.cam360.ANTEPRIMA`) |
| Permesso | `com.mg4.cam360.permission.ANTEPRIMA`, `protectionLevel="signature"`: il client deve avere la stessa firma platform e dichiarare `<uses-permission>` |
| Descrittore dell'interfaccia | `com.mg4.vista.anteprima` (prima scrittura di ogni parcel: `writeInterfaceToken`) |
| Versione dell'API | `1` |

Ogni risposta comincia con `readException()` (convenzione AIDL), poi i valori.

## Transazioni

`FIRST_CALL_TRANSACTION` = 1.

| Codice | Nome | Argomenti (in ordine) | Risposta |
|---|---|---|---|
| 1 | VERSIONE | nessuno | `int` versione dell'API (oggi 1) |
| 2 | MOSTRA | `int lato` (1 sinistro, 2 destro) · `int 1` + `Surface` (scritta con `writeToParcel`), oppure `int 0` per nessuna superficie · `int larghezza` · `int altezza` (pixel della superficie) | `int esito` |
| 3 | NASCONDI | nessuno | `int esito` (sempre 0) |
| 4 | STATO | nessuno | `int stato` · `int lato` (0 nessuno) · `long età dell'ultimo fotogramma in ms` (-1 se nessuno) · `long fotogrammi disegnati` |

MOSTRA torna subito: le telecamere si aprono in un thread di MG4 Vista. Il client chiede STATO (ogni 250–500 ms)
finché non diventa PRONTA, e solo allora mostra la sua TextureView. Chiedere di nuovo MOSTRA con un altro lato cambia
lato; con lo stesso lato già aperto non fa niente (resta la superficie della prima chiamata: per cambiarla, prima
NASCONDI).

### Esiti di MOSTRA

| Valore | Significato |
|---|---|
| 0 | OK, in apertura |
| 1 | OCCUPATA: adesso no (retromarcia, MG4 Vista davanti, sentinella, test automatico). Si può riprovare alla prossima freccia |
| 2 | NON_DISPONIBILE: auto senza 360°, anteprima spenta nelle impostazioni di MG4 Vista, motore bloccato |
| 3 | LATO_NON_VALIDO |
| 4 | SUPERFICIE_NON_VALIDA (nulla, non valida, misure a zero) |
| 5 | ERRORE_MOTORE (riservato) |

### Stati di STATO

| Valore | Significato |
|---|---|
| 0 | FERMA: niente aperto, si può chiedere MOSTRA |
| 1 | IN_AVVIO: telecamere in apertura, nessun fotogramma recente |
| 2 | PRONTA: ultimo fotogramma più giovane di 1500 ms |
| 3 | OCCUPATA: come l'esito 1 |
| 4 | NON_DISPONIBILE: come l'esito 2 |
| 5 | ERRORE: le telecamere non sono partite o le immagini si sono fermate; il client deve chiamare NASCONDI |

## Regole

- Una cosa alla volta sulle telecamere. L'anteprima si chiude da sola (senza avvisare: lo si vede da STATO) quando si
  mette la retromarcia, quando si apre la telecamera col tasto 360, quando MG4 Vista va davanti, quando parte la
  sentinella o il test automatico.
- Se il client si scollega (anche se il suo processo muore) MG4 Vista chiude l'anteprima e libera le telecamere.
- Prima di aprire la propria schermata o una telecamera di un'altra app, il client chiama NASCONDI.
- L'immagine riempie la superficie mantenendo le proporzioni del motore (930×640), con il ritaglio al centro. È già
  nel verso giusto: il client non deve ruotarla né specchiarla. Raddrizzata o grandangolare segue la scelta
  "Immagine" nelle impostazioni di MG4 Vista.
- Nei log di MG4 Vista: riga `360.anteprima` (aperta, chiusa e perché, rifiutata e perché). Mai immagini nei log.

## Esempio di client (Java)

```java
static final String D = "com.mg4.vista.anteprima";

int version(IBinder b) throws RemoteException {
    Parcel d = Parcel.obtain(), r = Parcel.obtain();
    try {
        d.writeInterfaceToken(D);
        b.transact(IBinder.FIRST_CALL_TRANSACTION, d, r, 0);
        r.readException();
        return r.readInt();
    } finally { d.recycle(); r.recycle(); }
}

int show(IBinder b, int side, Surface s, int w, int h) throws RemoteException {
    Parcel d = Parcel.obtain(), r = Parcel.obtain();
    try {
        d.writeInterfaceToken(D);
        d.writeInt(side);
        d.writeInt(1);
        s.writeToParcel(d, 0);
        d.writeInt(w);
        d.writeInt(h);
        b.transact(IBinder.FIRST_CALL_TRANSACTION + 1, d, r, 0);
        r.readException();
        return r.readInt();
    } finally { d.recycle(); r.recycle(); }
}
```

Collegamento: `new Intent().setComponent(new ComponentName("com.mg4.cam360", "com.mg4.cam360.Anteprima"))` con
`bindService(..., BIND_AUTO_CREATE)`.
