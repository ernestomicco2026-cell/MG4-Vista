package com.mg4.cam360;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * 0.0.8: l'APK dell'aggiornamento, già scaricato e controllato (peso e sha256), letto da MG4 Store quando MG4 Vista gli
 * chiede di installarlo (contratto in docs/STORE-INSTALLA.md). Solo lettura, solo i file
 * {@code files/aggiornamenti/MG4-Vista-<versione>.apk}, solo per chi ha il permesso di firma
 * {@code com.mg4.cam360.permission.AGGIORNA} (le app MG4 firmate con la stessa chiave).
 * <p>
 * Indirizzo: {@code content://com.mg4.cam360.aggiornamenti/apk/MG4-Vista-0.0.9.apk}
 */
public final class ApkCondiviso extends ContentProvider {
    static final String AUTHORITY = "com.mg4.cam360.aggiornamenti";
    static final String MIME = "application/vnd.android.package-archive";

    static Uri uri(String name) {
        return Uri.parse("content://" + AUTHORITY + "/apk/" + name);
    }

    /** Nome valido: solo il nostro APK di una versione (niente percorsi). Provato in test/controlli.py. */
    static boolean validName(String name) {
        return name != null && name.matches("MG4-Vista-[0-9]+(\\.[0-9]+){1,3}\\.apk");
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("solo lettura");
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 2 || !"apk".equals(seg.get(0)) || !validName(seg.get(1))) throw new FileNotFoundException("non condiviso");
        File f = new File(Updater.sharedDir(getContext()), seg.get(1));
        if (!f.isFile()) throw new FileNotFoundException(seg.get(1));
        Store.put(getContext(), "aggiornamento.store", "MG4 Store sta leggendo " + seg.get(1));
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return MIME;
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
