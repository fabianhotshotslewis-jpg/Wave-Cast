package com.fabianlewis.wavecast;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import androidx.annotation.NonNull;

import com.pedro.encoder.input.gl.render.filters.BaseFilterRender;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Virtual set: keeps the person and replaces everything else with a studio picture.
 * Every other frame a small copy of the camera picture is handed out to find the person
 * (see PersonFinder); the answer comes back as a mask that's used on the following frames.
 */
public class VirtualSetFilter extends BaseFilterRender {

    public interface Frames { void onSmallFrame(ByteBuffer rgba, int w, int h); }

    static final int SW = 256, SH = 144;   // size of the copy used to find the person

    private static final String VERTEX =
            "attribute vec4 aPosition;\n" +
            "attribute vec4 aTextureCoord;\n" +
            "uniform mat4 uMVPMatrix;\n" +
            "uniform mat4 uSTMatrix;\n" +
            "varying vec2 vTextureCoord;\n" +
            "void main() {\n" +
            "  gl_Position = uMVPMatrix * aPosition;\n" +
            "  vTextureCoord = (uSTMatrix * aTextureCoord).xy;\n" +
            "}\n";

    private static final String FRAGMENT =
            "precision mediump float;\n" +
            "uniform sampler2D uSampler;\n" +
            "uniform sampler2D uBg;\n" +
            "uniform sampler2D uMask;\n" +
            "uniform float uOn;\n" +
            "uniform float uLo;\n" +
            "uniform float uHi;\n" +
            "varying vec2 vTextureCoord;\n" +
            "void main() {\n" +
            "  vec4 cam = texture2D(uSampler, vTextureCoord);\n" +
            "  if (uOn < 0.5) { gl_FragColor = cam; return; }\n" +
            "  float m = smoothstep(uLo, uHi, texture2D(uMask, vTextureCoord).r);\n" +
            "  vec4 bg = texture2D(uBg, vTextureCoord);\n" +
            "  gl_FragColor = vec4(mix(bg.rgb, cam.rgb, m), 1.0);\n" +
            "}\n";

    private static final String COPY =
            "precision mediump float;\n" +
            "uniform sampler2D uSampler;\n" +
            "varying vec2 vTextureCoord;\n" +
            "void main() { gl_FragColor = texture2D(uSampler, vTextureCoord); }\n";

    private final float[] quad = {
            -1f, -1f, 0f, 0f, 0f,
            1f, -1f, 0f, 1f, 0f,
            -1f, 1f, 0f, 0f, 1f,
            1f, 1f, 0f, 1f, 1f,
    };

    private int program = -1, copyProgram = -1;
    private int aPos, aTex, uMVP, uST, uSampler, uBg, uMask, uOn, uLo, uHi;
    private int cPos, cTex, cMVP, cST, cSampler;
    private final int[] bgTex = {-1}, maskTex = {-1}, smallFbo = {-1}, smallTex = {-1};
    private final ByteBuffer readBuf = ByteBuffer.allocateDirect(SW * SH * 4).order(ByteOrder.nativeOrder());

    private volatile boolean on = false;
    private volatile Bitmap pendingBg;
    private volatile byte[] pendingMask;
    private volatile int maskW, maskH;
    private boolean haveMask = false;
    private int frame = 0;
    private volatile Frames frames;
    private volatile boolean busy = false;
    public volatile float softness = 0.5f;   // 0 sharp … 1 soft edges

    public VirtualSetFilter() {
        squareVertex = ByteBuffer.allocateDirect(quad.length * FLOAT_SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
        squareVertex.put(quad).position(0);
        Matrix.setIdentityM(MVPMatrix, 0);
        Matrix.setIdentityM(STMatrix, 0);
    }

    public void setFrames(Frames f) { frames = f; }
    public void setOn(boolean v) { on = v; if (!v) haveMask = false; }
    public boolean isOn() { return on; }
    public void setBackground(Bitmap b) { pendingBg = b; }
    /** The person-finder is done with the last copy; the next one can go. */
    public void done() { busy = false; }

    /** Person mask, same row order as the copies handed out, 0 = background … 255 = person. */
    public void setMask(byte[] m, int w, int h) { maskW = w; maskH = h; pendingMask = m; busy = false; }

    private static int compile(String vs, String fs) {
        int v = shader(GLES20.GL_VERTEX_SHADER, vs), f = shader(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }

    private static void makeTexture(int[] id) {
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    @Override
    protected void initGlFilter(@NonNull Context context) {
        program = compile(VERTEX, FRAGMENT);
        aPos = GLES20.glGetAttribLocation(program, "aPosition");
        aTex = GLES20.glGetAttribLocation(program, "aTextureCoord");
        uMVP = GLES20.glGetUniformLocation(program, "uMVPMatrix");
        uST = GLES20.glGetUniformLocation(program, "uSTMatrix");
        uSampler = GLES20.glGetUniformLocation(program, "uSampler");
        uBg = GLES20.glGetUniformLocation(program, "uBg");
        uMask = GLES20.glGetUniformLocation(program, "uMask");
        uOn = GLES20.glGetUniformLocation(program, "uOn");
        uLo = GLES20.glGetUniformLocation(program, "uLo");
        uHi = GLES20.glGetUniformLocation(program, "uHi");
        copyProgram = compile(VERTEX, COPY);
        cPos = GLES20.glGetAttribLocation(copyProgram, "aPosition");
        cTex = GLES20.glGetAttribLocation(copyProgram, "aTextureCoord");
        cMVP = GLES20.glGetUniformLocation(copyProgram, "uMVPMatrix");
        cST = GLES20.glGetUniformLocation(copyProgram, "uSTMatrix");
        cSampler = GLES20.glGetUniformLocation(copyProgram, "uSampler");
        makeTexture(bgTex);
        makeTexture(maskTex);
        makeTexture(smallTex);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, SW, SH, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glGenFramebuffers(1, smallFbo, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, smallFbo[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, smallTex[0], 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        haveMask = false;
        if (pendingBg == null && lastBg != null) pendingBg = lastBg;   // the set survives a restart of the picture
    }

    private Bitmap lastBg;

    private void attribs(int pos, int tex) {
        squareVertex.position(SQUARE_VERTEX_DATA_POS_OFFSET);
        GLES20.glVertexAttribPointer(pos, 3, GLES20.GL_FLOAT, false, SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
        GLES20.glEnableVertexAttribArray(pos);
        squareVertex.position(SQUARE_VERTEX_DATA_UV_OFFSET);
        GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, SQUARE_VERTEX_DATA_STRIDE_BYTES, squareVertex);
        GLES20.glEnableVertexAttribArray(tex);
    }

    /** Draw the camera picture small and read it back for the person-finder. */
    private void handOutSmallCopy() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, smallFbo[0]);
        GLES20.glViewport(0, 0, SW, SH);
        GLES20.glUseProgram(copyProgram);
        attribs(cPos, cTex);
        GLES20.glUniformMatrix4fv(cMVP, 1, false, MVPMatrix, 0);
        GLES20.glUniformMatrix4fv(cST, 1, false, STMatrix, 0);
        GLES20.glUniform1i(cSampler, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(cPos);
        GLES20.glDisableVertexAttribArray(cTex);
        readBuf.position(0);
        GLES20.glReadPixels(0, 0, SW, SH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, readBuf);
        // back to the picture this filter is drawing
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, getRenderHandler().getFboId()[0]);
        GLES20.glViewport(0, 0, getWidth(), getHeight());
        Frames f = frames;
        if (f != null) {
            busy = true;
            ByteBuffer copy = ByteBuffer.allocateDirect(SW * SH * 4).order(ByteOrder.nativeOrder());
            readBuf.position(0);
            copy.put(readBuf);
            copy.position(0);
            f.onSmallFrame(copy, SW, SH);
        }
    }

    @Override
    protected void drawFilter() {
        Bitmap bg = pendingBg;
        if (bg != null && !bg.isRecycled()) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex[0]);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bg, 0);
            lastBg = bg;
            pendingBg = null;
        }
        byte[] m = pendingMask;
        if (m != null) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex[0]);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, maskW, maskH, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.wrap(m));
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
            pendingMask = null;
            haveMask = true;
        }
        boolean active = on && lastBg != null;
        if (active && !busy && (frame++ % 2 == 0)) handOutSmallCopy();

        GLES20.glUseProgram(program);
        attribs(aPos, aTex);
        GLES20.glUniformMatrix4fv(uMVP, 1, false, MVPMatrix, 0);
        GLES20.glUniformMatrix4fv(uST, 1, false, STMatrix, 0);
        GLES20.glUniform1f(uOn, active && haveMask ? 1f : 0f);
        float s = Math.max(0f, Math.min(1f, softness));
        GLES20.glUniform1f(uLo, 0.50f - 0.25f * s);
        GLES20.glUniform1f(uHi, 0.62f + 0.20f * s);
        GLES20.glUniform1i(uSampler, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousTexId);
        GLES20.glUniform1i(uBg, 1);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex[0]);
        GLES20.glUniform1i(uMask, 2);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex[0]);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    }

    @Override
    protected void disableResources() {
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    @Override
    public void release() {
        if (program != -1) GLES20.glDeleteProgram(program);
        if (copyProgram != -1) GLES20.glDeleteProgram(copyProgram);
        GLES20.glDeleteTextures(1, bgTex, 0);
        GLES20.glDeleteTextures(1, maskTex, 0);
        GLES20.glDeleteTextures(1, smallTex, 0);
        GLES20.glDeleteFramebuffers(1, smallFbo, 0);
        program = copyProgram = -1;
        busy = false;
    }
}
