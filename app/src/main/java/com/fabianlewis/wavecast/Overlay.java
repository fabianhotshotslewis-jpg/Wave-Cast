package com.fabianlewis.wavecast;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.Surface;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Everything drawn on top of the camera: logo, clock, LIVE badge, lower third, ticker,
 * verse / lyrics band, picture slides and full-screen scenes.
 * Drawn onto a Surface that the streaming library mixes over the camera picture,
 * so viewers and the preview both see it.
 */
public class Overlay {

    // ---------- what's showing (set from the screen, read by the drawing thread) ----------
    public volatile String station = "WAVECAST";
    public volatile int accent = 0xFFFF6A1F;
    public volatile Bitmap logo;
    public volatile boolean showLogo = true, showClock = false, showLive = true;
    public volatile boolean live = false;

    public volatile String ltTitle = "", ltSub = "";
    public volatile boolean ltOn = false;
    private float ltAnim = 0f;

    public volatile String tickerLabel = "NEWS", tickerText = "";
    public volatile boolean tickerOn = false;
    public volatile float tickerSpeed = 1f;
    private float tickerX = 0f;

    /** Bible verse or lyrics band at the bottom. */
    public volatile String bandRef = "", bandText = "";
    public volatile boolean bandOn = false;
    private float bandAnim = 0f;

    public volatile Bitmap slide;
    public volatile boolean slideOn = false, slidePip = false;
    private float slideAnim = 0f;

    /** Full-screen scene over the camera: "Starting soon", "Be right back"... */
    public volatile String sceneTitle = "", sceneSub = "";
    public volatile boolean sceneOn = false;
    private float sceneAnim = 0f;

    // ---------- drawing ----------
    private volatile Surface surface;
    private HandlerThread thread;
    private Handler h;
    private long last = 0;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface black = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());

    public void start() {
        if (thread != null) return;
        thread = new HandlerThread("overlay");
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(frame);
    }

    public void stop() {
        if (thread != null) { thread.quitSafely(); thread = null; }
    }

    public void setSurface(Surface s) { surface = s; }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? 0.033f : Math.min(0.1f, (now - last) / 1000f);
            last = now;
            try { draw(dt); } catch (Exception ignored) { }
            if (h != null) h.postDelayed(this, 33);   // about 30 pictures a second
        }
    };

    private static float approach(float v, boolean on, float dt, float speed) {
        float t = on ? 1f : 0f;
        if (v < t) return Math.min(t, v + dt * speed);
        if (v > t) return Math.max(t, v - dt * speed);
        return v;
    }

    private static float ease(float x) { return 1f - (1f - x) * (1f - x) * (1f - x); }

    private void draw(float dt) {
        Surface s = surface;
        if (s == null || !s.isValid()) return;
        ltAnim = approach(ltAnim, ltOn, dt, 3.5f);
        bandAnim = approach(bandAnim, bandOn, dt, 4f);
        slideAnim = approach(slideAnim, slideOn && slide != null, dt, 4f);
        sceneAnim = approach(sceneAnim, sceneOn, dt, 3f);
        Canvas c;
        try {
            c = Build.VERSION.SDK_INT >= 23 ? s.lockHardwareCanvas() : s.lockCanvas(null);
        } catch (Exception e) { return; }
        if (c == null) return;
        try {
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            int w = c.getWidth(), hh = c.getHeight();
            float u = hh / 1080f;   // one unit at 1080p
            if (sceneAnim > 0) drawScene(c, w, hh, u);
            if (slideAnim > 0) drawSlide(c, w, hh, u);
            if (bandAnim > 0) drawBand(c, w, hh, u);
            if (ltAnim > 0) drawLowerThird(c, w, hh, u);
            if (tickerOn && tickerText.length() > 0) drawTicker(c, w, hh, u, dt);
            drawCorner(c, w, hh, u);
        } finally {
            try { s.unlockCanvasAndPost(c); } catch (Exception ignored) { }
        }
    }

    // ---------- pieces ----------
    private int alpha(int color, float a) { return (Math.round(Color.alpha(color) * Math.max(0, Math.min(1, a))) << 24) | (color & 0xFFFFFF); }

    private void drawCorner(Canvas c, int w, int hh, float u) {
        float m = 36 * u;
        // logo (top right)
        Bitmap lg = logo;
        if (showLogo && lg != null && !lg.isRecycled()) {
            float lh = 110 * u, lw = lh * lg.getWidth() / Math.max(1f, lg.getHeight());
            if (lw > 300 * u) { lw = 300 * u; lh = lw * lg.getHeight() / Math.max(1f, lg.getWidth()); }
            p.setAlpha(230);
            c.drawBitmap(lg, null, new RectF(w - m - lw, m, w - m, m + lh), p);
            p.setAlpha(255);
        } else if (showLogo) {
            tp.setTypeface(black); tp.setTextSize(40 * u); tp.setColor(0xE6FFFFFF);
            tp.setShadowLayer(6 * u, 0, 2 * u, 0x99000000);
            float tw = tp.measureText(station);
            c.drawText(station, w - m - tw, m + 40 * u, tp);
            tp.clearShadowLayer();
        }
        // LIVE badge and clock (top left)
        float x = m;
        if (showLive && live) {
            tp.setTypeface(bold); tp.setTextSize(30 * u);
            String t = "LIVE";
            float tw = tp.measureText(t);
            RectF r = new RectF(x, m, x + tw + 58 * u, m + 52 * u);
            p.setColor(0xFFE53935); c.drawRoundRect(r, 10 * u, 10 * u, p);
            boolean blink = (SystemClock.uptimeMillis() / 600) % 2 == 0;
            p.setColor(blink ? 0xFFFFFFFF : 0x66FFFFFF);
            c.drawCircle(x + 22 * u, m + 26 * u, 8 * u, p);
            tp.setColor(0xFFFFFFFF);
            c.drawText(t, x + 38 * u, m + 37 * u, tp);
            x = r.right + 14 * u;
        }
        if (showClock) {
            tp.setTypeface(bold); tp.setTextSize(30 * u);
            String t = clockFmt.format(new Date());
            float tw = tp.measureText(t);
            RectF r = new RectF(x, m, x + tw + 32 * u, m + 52 * u);
            p.setColor(0xCC000000); c.drawRoundRect(r, 10 * u, 10 * u, p);
            tp.setColor(0xFFFFFFFF);
            c.drawText(t, x + 16 * u, m + 37 * u, tp);
        }
    }

    private void drawLowerThird(Canvas c, int w, int hh, float u) {
        float a = ease(ltAnim);
        float left = 90 * u, bottom = hh - (tickerOn && tickerText.length() > 0 ? 150 : 96) * u;
        tp.setTypeface(black); tp.setTextSize(58 * u);
        float tw = tp.measureText(ltTitle);
        TextPaint sp = new TextPaint(tp); sp.setTypeface(bold); sp.setTextSize(34 * u);
        float sw = ltSub.isEmpty() ? 0 : sp.measureText(ltSub);
        float boxW = Math.min(w - 2 * left, Math.max(tw, sw) + 90 * u);
        float titleH = 86 * u, subH = ltSub.isEmpty() ? 0 : 58 * u;
        float top = bottom - titleH - subH;
        float reveal = boxW * a;
        c.save();
        c.clipRect(left - 20 * u, top - 10 * u, left + 14 * u + reveal, bottom + 10 * u);
        // accent bar
        p.setColor(alpha(accent, a)); c.drawRect(left, top, left + 14 * u, bottom, p);
        // title panel
        p.setShader(new LinearGradient(left, 0, left + boxW, 0, alpha(0xF2101724, a), alpha(0xE6101724, a), Shader.TileMode.CLAMP));
        c.drawRect(left + 14 * u, top, left + 14 * u + boxW, top + titleH, p);
        p.setShader(null);
        tp.setColor(alpha(0xFFFFFFFF, a));
        c.drawText(ellipsize(ltTitle, tp, boxW - 50 * u), left + 44 * u, top + 62 * u, tp);
        if (!ltSub.isEmpty()) {
            p.setColor(alpha(accent, a));
            c.drawRect(left + 14 * u, top + titleH, left + 14 * u + Math.min(boxW, sw + 70 * u), bottom, p);
            sp.setColor(alpha(0xFFFFFFFF, a));
            c.drawText(ellipsize(ltSub, sp, boxW - 50 * u), left + 44 * u, top + titleH + 41 * u, sp);
        }
        c.restore();
    }

    private String ellipsize(String s, TextPaint t, float max) {
        if (t.measureText(s) <= max) return s;
        String e = s;
        while (e.length() > 1 && t.measureText(e + "…") > max) e = e.substring(0, e.length() - 1);
        return e + "…";
    }

    private void drawTicker(Canvas c, int w, int hh, float u, float dt) {
        float barH = 64 * u, top = hh - barH;
        p.setColor(0xF0101724); c.drawRect(0, top, w, hh, p);
        tp.setTypeface(bold); tp.setTextSize(34 * u); tp.setColor(0xFFFFFFFF);
        String text = tickerText + "     •     ";
        float tw = tp.measureText(text);
        tickerX -= 140 * u * tickerSpeed * dt;
        if (tickerX < -tw) tickerX += tw;
        float labelW = 0;
        if (!tickerLabel.isEmpty()) {
            TextPaint lp = new TextPaint(tp); lp.setTypeface(black);
            labelW = lp.measureText(tickerLabel) + 56 * u;
        }
        c.save();
        c.clipRect(labelW, top, w, hh);
        for (float x = labelW + tickerX; x < w; x += tw) c.drawText(text, x, top + 44 * u, tp);
        c.restore();
        if (labelW > 0) {
            p.setColor(accent); c.drawRect(0, top, labelW, hh, p);
            TextPaint lp = new TextPaint(tp); lp.setTypeface(black);
            lp.setColor(Color.luminance(accent) > 0.6f ? 0xFF111111 : 0xFFFFFFFF);
            c.drawText(tickerLabel, 28 * u, top + 45 * u, lp);
        }
    }

    /** Verse or lyrics: a wide band in the lower part of the picture, text sized to fit. */
    private void drawBand(Canvas c, int w, int hh, float u) {
        float a = ease(bandAnim);
        float side = 110 * u, maxW = w - 2 * side;
        float bottom = hh - (tickerOn && tickerText.length() > 0 ? 100 : 60) * u + (1 - a) * 60 * u;
        TextPaint t = new TextPaint(tp);
        t.setTypeface(bold); t.setColor(alpha(0xFFFFFFFF, a)); t.clearShadowLayer();
        float size = 50 * u;
        StaticLayout lay;
        while (true) {
            t.setTextSize(size);
            lay = StaticLayout.Builder.obtain(bandText, 0, bandText.length(), t, (int) (maxW - 80 * u))
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0, 1.12f).build();
            if (lay.getHeight() <= 330 * u || size <= 26 * u) break;
            size -= 3 * u;
        }
        float refH = bandRef.isEmpty() ? 0 : 54 * u;
        float boxH = lay.getHeight() + 60 * u + refH;
        float top = bottom - boxH;
        RectF r = new RectF(side, top, w - side, bottom);
        p.setColor(alpha(0xE60D1320, a)); c.drawRoundRect(r, 18 * u, 18 * u, p);
        p.setColor(alpha(accent, a)); c.drawRect(side + 18 * u, top, w - side - 18 * u, top + 6 * u, p);
        float y = top + 30 * u;
        if (!bandRef.isEmpty()) {
            TextPaint rp = new TextPaint(t); rp.setTypeface(black); rp.setTextSize(32 * u); rp.setColor(alpha(accent, a));
            float rw = rp.measureText(bandRef);
            c.drawText(bandRef, w / 2f - rw / 2f, y + 32 * u, rp);
            y += refH;
        }
        c.save();
        c.translate(side + 40 * u, y);
        lay.draw(c);
        c.restore();
    }

    private void drawSlide(Canvas c, int w, int hh, float u) {
        Bitmap b = slide;
        if (b == null || b.isRecycled()) return;
        float a = ease(slideAnim);
        p.setAlpha(Math.round(255 * a));
        if (slidePip) {
            float pw = w * 0.36f, ph = pw * b.getHeight() / Math.max(1f, b.getWidth());
            if (ph > hh * 0.5f) { ph = hh * 0.5f; pw = ph * b.getWidth() / Math.max(1f, b.getHeight()); }
            float x = w - pw - 40 * u, y = 120 * u;
            Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG); sh.setColor(alpha(0x99000000, a));
            c.drawRoundRect(new RectF(x - 6 * u, y - 6 * u, x + pw + 6 * u, y + ph + 6 * u), 14 * u, 14 * u, sh);
            c.drawBitmap(b, null, new RectF(x, y, x + pw, y + ph), p);
        } else {
            Paint bg = new Paint(); bg.setColor(alpha(0xFF000000, a));
            c.drawRect(0, 0, w, hh, bg);
            float sc = Math.min(w / (float) b.getWidth(), hh / (float) b.getHeight());
            float dw = b.getWidth() * sc, dh = b.getHeight() * sc;
            c.drawBitmap(b, null, new RectF((w - dw) / 2, (hh - dh) / 2, (w + dw) / 2, (hh + dh) / 2), p);
        }
        p.setAlpha(255);
    }

    private void drawScene(Canvas c, int w, int hh, float u) {
        float a = ease(sceneAnim);
        p.setShader(new LinearGradient(0, 0, w, hh, alpha(blend(accent, 0xFF0B1220, 0.35f), a), alpha(0xFF070B14, a), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, hh, p);
        p.setShader(null);
        // soft rings for some movement
        float t = (SystemClock.uptimeMillis() % 6000) / 6000f;
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG); ring.setStyle(Paint.Style.STROKE); ring.setStrokeWidth(4 * u);
        for (int i = 0; i < 3; i++) {
            float k = (t + i / 3f) % 1f;
            ring.setColor(alpha(accent, a * (1 - k) * 0.5f));
            c.drawCircle(w * 0.5f, hh * 0.42f, (120 + 520 * k) * u, ring);
        }
        Bitmap lg = logo;
        float cy = hh * 0.42f;
        if (lg != null && !lg.isRecycled()) {
            float lh = 200 * u, lw = lh * lg.getWidth() / Math.max(1f, lg.getHeight());
            if (lw > 520 * u) { lw = 520 * u; lh = lw * lg.getHeight() / Math.max(1f, lg.getWidth()); }
            p.setAlpha(Math.round(255 * a));
            c.drawBitmap(lg, null, new RectF(w / 2f - lw / 2, cy - lh / 2, w / 2f + lw / 2, cy + lh / 2), p);
            p.setAlpha(255);
        } else {
            tp.setTypeface(black); tp.setTextSize(64 * u); tp.setColor(alpha(0xFFFFFFFF, a * 0.9f));
            float sw = tp.measureText(station);
            c.drawText(station, w / 2f - sw / 2, cy + 22 * u, tp);
        }
        tp.setTypeface(black); tp.setTextSize(92 * u); tp.setColor(alpha(0xFFFFFFFF, a));
        String title = ellipsize(sceneTitle, tp, w - 160 * u);
        float tw = tp.measureText(title);
        c.drawText(title, w / 2f - tw / 2, hh * 0.72f, tp);
        if (!sceneSub.isEmpty()) {
            TextPaint sp = new TextPaint(tp); sp.setTypeface(bold); sp.setTextSize(40 * u); sp.setColor(alpha(accent, a));
            String sub = ellipsize(sceneSub, sp, w - 160 * u);
            float sw = sp.measureText(sub);
            c.drawText(sub, w / 2f - sw / 2, hh * 0.72f + 70 * u, sp);
        }
    }

    static int blend(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) * t + Color.red(b) * (1 - t)), Math.round(Color.green(a) * t + Color.green(b) * (1 - t)), Math.round(Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }
}
