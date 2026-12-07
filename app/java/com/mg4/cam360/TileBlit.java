package com.mg4.cam360;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Riquadri della vista "Ruote" (0.3.1). Il motore ArcSoft prepara la vista dall'alto in un suo passaggio interno:
 * ritagliarla con lo scissor di OpenGL cancellava proprio quel passaggio (riquadri neri nella 0.3.0).
 * Qui il motore disegna come sempre, a schermo pieno e senza ritagli; dallo schermo si copia il pezzo che serve in una
 * texture (glCopyTexSubImage2D), e dopo aver pulito si rimette la texture nel riquadro con un disegno semplice.
 * Tutto sul thread OpenGL.
 * <p>
 * 0.0.3: la copia in sé funzionava. L'errore 1280 (GL_INVALID_ENUM) dei log 0.0.2 era vecchio: lo lasciavano le chiamate
 * glEnable(GL_LINE_SMOOTH) e glHint(GL_LINE_SMOOTH_HINT) fatte prima del disegno del motore, che in OpenGL ES 2 non
 * esistono. glGetError restituisce il primo errore in coda, quindi la copia sembrava fallita e i riquadri restavano neri.
 * Ora la coda si svuota prima della copia e si guarda solo l'errore della copia. 0.0.4: tolte anche le chiamate alla
 * fonte; lo svuotamento resta come sicurezza (se il motore lasciasse un errore, la riga del log lo dice).
 */
final class TileBlit {
    private static final String VS = "attribute vec2 p; attribute vec2 t; varying vec2 v;"
            + "void main(){ v = t; gl_Position = vec4(p, 0.0, 1.0); }";
    private static final String FS = "precision mediump float; varying vec2 v; uniform sampler2D s;"
            + "void main(){ gl_FragColor = vec4(texture2D(s, v).rgb, 1.0); }";

    private final int[] tex = new int[4], tw = new int[4], th = new int[4];
    private int prog, aP, aT, uS;
    private final FloatBuffer quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    String error = "";
    /** Primo errore GL trovato in coda prima della copia (lasciato da altre chiamate), 0 se nessuno: solo per il log. */
    int staleError;

    /** Da chiamare quando la superficie OpenGL viene (ri)creata: i vecchi oggetti non valgono più. */
    void reset() {
        prog = 0;
        for (int i = 0; i < 4; i++) tex[i] = tw[i] = th[i] = 0;
    }

    private boolean ready() {
        if (prog != 0) return true;
        int vs = shader(GLES20.GL_VERTEX_SHADER, VS), fs = shader(GLES20.GL_FRAGMENT_SHADER, FS);
        if (vs == 0 || fs == 0) return false;
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            error = "programma: " + GLES20.glGetProgramInfoLog(p);
            return false;
        }
        prog = p;
        aP = GLES20.glGetAttribLocation(p, "p");
        aT = GLES20.glGetAttribLocation(p, "t");
        uS = GLES20.glGetUniformLocation(p, "s");
        GLES20.glGenTextures(4, tex, 0);
        return true;
    }

    private int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            error = "shader: " + GLES20.glGetShaderInfoLog(s);
            return 0;
        }
        return s;
    }

    /**
     * Copia dallo schermo il riquadro i (pixel di OpenGL: x, y dal basso, larghezza, altezza) nella sua texture.
     * Da chiamare subito dopo che il motore ha disegnato la vista ingrandita per quel riquadro.
     */
    boolean copy(int i, int x, int y, int w, int h) {
        if (!ready()) return false;
        // errori lasciati da chiamate precedenti (non riguardano la copia): si tolgono dalla coda, al massimo 16
        for (int k = 0, e0; k < 16 && (e0 = GLES20.glGetError()) != GLES20.GL_NO_ERROR; k++) {
            if (staleError == 0) staleError = e0;
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i]);
        if (tw[i] != w || th[i] != h) {
            // texture delle stesse dimensioni del riquadro (non potenza di 2: senza mipmap e con CLAMP va bene in ES 2)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, w, h, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            tw[i] = w;
            th[i] = h;
        }
        GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, x, y, w, h);
        int e = GLES20.glGetError();
        if (e != GLES20.GL_NO_ERROR) {
            error = "copia: errore GL " + e;
            return false;
        }
        return true;
    }

    /** Rimette la texture i nel suo riquadro (stesse coordinate della copia), su uno schermo di sw×sh. */
    void draw(int i, int x, int y, int w, int h, int sw, int sh) {
        if (prog == 0 || tw[i] == 0) return;
        float l = 2f * x / sw - 1f, r = 2f * (x + w) / sw - 1f, b = 2f * y / sh - 1f, t = 2f * (y + h) / sh - 1f;
        quad.clear();
        quad.put(new float[]{l, b, 0, 0, r, b, 1, 0, l, t, 0, 1, r, t, 1, 1});
        GLES20.glViewport(0, 0, sw, sh);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glUseProgram(prog);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i]);
        GLES20.glUniform1i(uS, 0);
        quad.position(0);
        GLES20.glVertexAttribPointer(aP, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aP);
        quad.position(2);
        GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(aT);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aP);
        GLES20.glDisableVertexAttribArray(aT);
        GLES20.glUseProgram(0);
    }
}
