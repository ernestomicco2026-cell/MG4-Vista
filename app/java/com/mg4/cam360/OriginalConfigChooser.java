package com.mg4.cam360;

import android.opengl.GLSurfaceView;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;

/**
 * Configurazione OpenGL uguale a quella della 360 originale (ES2, RGBA 8888, profondità 24, multicampionamento):
 * il motore ArcSoft disegna la vista dall'alto con il test di profondità. Se l'auto non la offre, ripieghi più semplici.
 */
final class OriginalConfigChooser implements GLSurfaceView.EGLConfigChooser {
    private static final int EGL_OPENGL_ES2_BIT = 4, EGL_COLOR_BUFFER_TYPE = 0x303F, EGL_RGB_BUFFER = 0x308E;

    @Override
    public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
        int[][] tries = {
                {EGL10.EGL_LEVEL, 0, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_COLOR_BUFFER_TYPE, EGL_RGB_BUFFER,
                        EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8,
                        EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_NONE},
                {EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8,
                        EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_NONE},
                {EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8,
                        EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_NONE}};
        for (int[] a : tries) {
            EGLConfig[] c = new EGLConfig[1];
            int[] n = new int[1];
            if (egl.eglChooseConfig(display, a, c, 1, n) && n[0] > 0) return c[0];
        }
        throw new IllegalArgumentException("nessuna configurazione OpenGL adatta");
    }
}
