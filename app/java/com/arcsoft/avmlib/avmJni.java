package com.arcsoft.avmlib;

import android.content.Context;

/**
 * Ponte verso il motore della telecamera 360° già installato in auto (libavmJni.so dell'app originale).
 * Nome del pacchetto, della classe e dei metodi nativi devono restare IDENTICI a quelli dell'app originale:
 * la libreria li registra da sola (JNI_OnLoad) cercando proprio "com/arcsoft/avmlib/avmJni".
 * La libreria NON è dentro MG4 Vista: la carica AvmEngine prendendola dall'app originale dell'auto,
 * quindi qui non c'è nessun System.loadLibrary.
 * Firme verificate uguali su SWI68 R46, R59, R63, R67, R69 e SWI132 R32.
 */
public class avmJni {
    public static final int ASVL_PAF_NV12 = 2049;
    public static final int ASVL_PAF_UYVY = 1283;

    /** Viste del motore. */
    public static final int CAMERA_ORIGINAL_FRONT = 0, CAMERA_ORIGINAL_BACK = 1, CAMERA_ORIGINAL_LEFT = 2,
            CAMERA_ORIGINAL_RIGHT = 3;
    public static final int CAMERA_CORRECTION_FRONT = 4, CAMERA_CORRECTION_BACK = 5, CAMERA_CORRECTION_LEFT = 6,
            CAMERA_CORRECTION_RIGHT = 7;
    public static final int ORIGINAL_BACK_AUXILIARY_STATIC_LINE = 8, ORIGINAL_BACK_AUXILIARY_DYNAMIC_LINE = 9;
    public static final int CORRECTION_BACK_AUXILIARY_STATIC_LINE = 16, CORRECTION_BACK_AUXILIARY_DYNAMIC_LINE = 17;
    public static final int AVM_2D_BACK_AUXILIARY_STATIC_LINE = 256, AVM_2D_BACK_AUXILIARY_DYNAMIC_LINE = 257;
    public static final int AVM_2D = 512;

    /** Usato dalla libreria nativa: non rinominare. */
    @SuppressWarnings("unused")
    private long nativeHandle = 0;

    public native int AVM_Draw(int mode);

    public native int AVM_FeedAngle(float angle);

    public native int AVM_FeedImage_Decode();

    public native int AVM_FeedImage_V4l2();

    public native int AVM_FeedSpeed(float speed);

    public native int AVM_Get2DBoundingBox(float[] pRect);

    public native int AVM_Init(int avm_type, int src_image_pixel_format, int camera_in_width, int camera_in_height,
                               int camera_out_width, int camera_out_height, int avm_2d_width, int avm_2d_height,
                               int avm_3d_width, int avm_3d_height, float car_width, float car_length, float car_height,
                               float car_wheelbase, float car_tailBumper, float mmPerPixel, float car_wheeldist,
                               String configPath, byte[] calibData);

    public native int AVM_UnInit();

    public native int CALI_Init(int callib_type, int src_image_pixel_format, int camera_in_width, int camera_in_height,
                                String configPath, String cornerDataFile);

    public native int CALI_Process_Decode(byte[][] calibData);

    public native int CALI_Process_V4l2(byte[][] calibData);

    public native int CALI_UnInit();

    public native int Decoder_Init(int src_image_pixel_format, int camera_in_width, int camera_in_height, String videoPath);

    public native int Decoder_UnInit();

    public native int System_Init(Object c);

    public native int V4l2_Init(int src_image_pixel_format, int camera_in_width, int camera_in_height);

    public native int V4l2_UnInit();

    public native String getVersion();

    /** Esito di System_Init (per la diagnostica). */
    public final int systemInit;

    /** Come l'originale: il motore riceve il contesto all'avvio. */
    public avmJni(Context c) {
        systemInit = System_Init(c);
    }
}
