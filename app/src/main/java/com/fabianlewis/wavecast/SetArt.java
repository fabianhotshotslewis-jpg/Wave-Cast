package com.fabianlewis.wavecast;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/** The built-in studio sets, drawn at 1920×1080 with the station's name and colour. */
public class SetArt {
    public static final String[][] SETS = {
            {"news", "News desk"}, {"talk", "Talk show lounge"}, {"radio", "Radio studio"},
            {"stage", "Stage"}, {"city", "Night city"}, {"brand", "Station backdrop"},
    };

    public static Bitmap draw(String id, String station, int accent, Bitmap logo, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float u = h / 1080f;
        switch (id) {
            case "talk": talk(c, w, h, u, accent); break;
            case "radio": radio(c, w, h, u, accent, station); break;
            case "stage": stage(c, w, h, u, accent); break;
            case "city": city(c, w, h, u, accent); break;
            case "brand": brand(c, w, h, u, accent, station, logo); break;
            default: news(c, w, h, u, accent, station, logo);
        }
        return b;
    }

    private static int a(int color, int alpha) { return (alpha << 24) | (color & 0xFFFFFF); }

    private static void glow(Canvas c, float x, float y, float r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(x, y, r, color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
    }

    private static void bokeh(Canvas c, int w, int h, float u, int seed, int n, int[] colors, float yMax) {
        Random r = new Random(seed);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < n; i++) {
            float x = r.nextFloat() * w, y = r.nextFloat() * h * yMax, rad = (20 + r.nextFloat() * 70) * u;
            p.setColor(a(colors[i % colors.length], 30 + r.nextInt(60)));
            c.drawCircle(x, y, rad, p);
        }
    }

    private static void skyline(Canvas c, int w, float base, float u, int seed, int body, int windows) {
        Random r = new Random(seed);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), win = new Paint();
        p.setColor(body);
        win.setColor(windows);
        float x = 0;
        while (x < w) {
            float bw = (60 + r.nextFloat() * 120) * u, bh = (120 + r.nextFloat() * 380) * u;
            c.drawRect(x, base - bh, x + bw, base, p);
            for (float wy = base - bh + 14 * u; wy < base - 10 * u; wy += 22 * u)
                for (float wx = x + 10 * u; wx < x + bw - 10 * u; wx += 18 * u)
                    if (r.nextFloat() < 0.35f) c.drawRect(wx, wy, wx + 8 * u, wy + 10 * u, win);
            x += bw + 6 * u;
        }
    }

    private static void news(Canvas c, int w, int h, float u, int accent, String station, Bitmap logo) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h, 0xFF0A1A3A, 0xFF050B18, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // city window behind
        RectF win = new RectF(w * 0.06f, h * 0.12f, w * 0.94f, h * 0.66f);
        p.setShader(new LinearGradient(0, win.top, 0, win.bottom, 0xFF1B2D5C, 0xFF3B2A55, Shader.TileMode.CLAMP));
        c.drawRect(win, p);
        p.setShader(null);
        c.save();
        c.clipRect(win);
        bokeh(c, w, h, u, 7, 40, new int[]{0xFFFFC56B, 0xFF6FA8FF, 0xFFFFFFFF}, 0.62f);
        skyline(c, w, win.bottom, u, 3, 0xFF0D1630, 0xAAFFD27A);
        c.restore();
        // window frames
        p.setColor(0xFF08101F);
        for (int i = 0; i <= 4; i++) { float x = win.left + i * win.width() / 4f; c.drawRect(x - 8 * u, win.top, x + 8 * u, win.bottom, p); }
        c.drawRect(win.left, win.top - 10 * u, win.right, win.top + 10 * u, p);
        // LED wall strip with accent
        p.setShader(new LinearGradient(0, 0, w, 0, a(accent, 255), Overlay.blend(accent, 0xFF1E88E5, 0.4f), Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.66f, w, h * 0.68f, p);
        p.setShader(null);
        // floor and lights
        p.setShader(new LinearGradient(0, h * 0.68f, 0, h, 0xFF101B33, 0xFF04070F, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.68f, w, h, p);
        p.setShader(null);
        glow(c, w * 0.5f, h * 0.7f, 700 * u, a(accent, 70));
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        t.setTextSize(46 * u);
        t.setColor(0xCCFFFFFF);
        t.setLetterSpacing(0.12f);
        String s = station.toUpperCase() + "  NEWS";
        c.drawText(s, w - 60 * u - t.measureText(s), h * 0.1f, t);
    }

    private static void talk(Canvas c, int w, int h, float u, int accent) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, w, h, 0xFF3A1E4D, 0xFF140A1F, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        glow(c, w * 0.2f, h * 0.25f, 520 * u, 0x55FF9A3C);
        glow(c, w * 0.85f, h * 0.3f, 480 * u, a(accent, 80));
        bokeh(c, w, h, u, 11, 55, new int[]{0xFFFFB86B, 0xFFFF7AC6, 0xFFFFFFFF}, 0.8f);
        // curved wall slats
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(10 * u);
        for (int i = 0; i < 7; i++) {
            s.setColor(a(0xFFFFD9A8, 40 + i * 8));
            RectF arc = new RectF(-w * 0.2f + i * 40 * u, h * 0.05f + i * 30 * u, w * 1.2f - i * 40 * u, h * 1.6f);
            c.drawArc(arc, 200, 140, false, s);
        }
        p.setShader(new LinearGradient(0, h * 0.75f, 0, h, 0x00000000, 0xCC000000, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.75f, w, h, p);
    }

    private static void radio(Canvas c, int w, int h, float u, int accent, String station) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF15171C);
        c.drawRect(0, 0, w, h, p);
        // acoustic panels
        Random r = new Random(5);
        float pw = 150 * u, ph = 150 * u;
        for (float y = 0; y < h * 0.8f; y += ph + 10 * u)
            for (float x = 0; x < w; x += pw + 10 * u) {
                int shade = 0xFF1E222A + (r.nextInt(3) * 0x00030303);
                p.setShader(new LinearGradient(x, y, x, y + ph, shade, 0xFF111318, Shader.TileMode.CLAMP));
                c.drawRoundRect(new RectF(x, y, x + pw, y + ph), 10 * u, 10 * u, p);
            }
        p.setShader(null);
        // warm light strip
        p.setShader(new LinearGradient(0, h * 0.8f, 0, h * 0.82f, 0xFFFFB45C, 0xFF8A4A10, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.8f, w, h * 0.82f, p);
        p.setShader(null);
        glow(c, w * 0.5f, h * 0.81f, 900 * u, 0x40FFB45C);
        p.setColor(0xFF0B0C10);
        c.drawRect(0, h * 0.82f, w, h, p);
        // neon ON AIR sign
        RectF sign = new RectF(w * 0.68f, h * 0.1f, w * 0.68f + 360 * u, h * 0.1f + 130 * u);
        glow(c, sign.centerX(), sign.centerY(), 360 * u, 0x66FF2A2A);
        Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(8 * u);
        box.setColor(0xFFFF4D4D);
        c.drawRoundRect(sign, 24 * u, 24 * u, box);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        t.setTextSize(78 * u);
        t.setColor(0xFFFF6B6B);
        t.setShadowLayer(18 * u, 0, 0, 0xFFFF2A2A);
        c.drawText("ON AIR", sign.centerX() - t.measureText("ON AIR") / 2, sign.centerY() + 28 * u, t);
        Paint n = new Paint(Paint.ANTI_ALIAS_FLAG);
        n.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        n.setTextSize(40 * u);
        n.setColor(a(accent, 220));
        n.setShadowLayer(14 * u, 0, 0, a(accent, 200));
        c.drawText(station, 70 * u, h * 0.16f, n);
    }

    private static void stage(Canvas c, int w, int h, float u, int accent) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h, 0xFF0B0716, 0xFF05030A, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        int[] beams = {0xFF8E44FF, 0xFF2F80FF, a(accent, 255), 0xFF8E44FF, 0xFF2F80FF};
        for (int i = 0; i < beams.length; i++) {
            float x = w * (0.1f + i * 0.2f);
            Path beam = new Path();
            beam.moveTo(x - 30 * u, 0);
            beam.lineTo(x + 30 * u, 0);
            beam.lineTo(x + 260 * u + (i - 2) * 80 * u, h);
            beam.lineTo(x - 260 * u + (i - 2) * 80 * u, h);
            beam.close();
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
            bp.setShader(new LinearGradient(0, 0, 0, h, a(beams[i], 110), a(beams[i], 0), Shader.TileMode.CLAMP));
            c.drawPath(beam, bp);
            glow(c, x, 0, 120 * u, a(beams[i], 200));
        }
        // truss
        p.setColor(0xFF2A2A33);
        c.drawRect(0, 0, w, 34 * u, p);
        // haze and floor glow
        glow(c, w * 0.5f, h * 1.05f, 900 * u, 0x558E44FF);
        bokeh(c, w, h, u, 21, 30, new int[]{0xFFFFFFFF, 0xFFB98CFF}, 0.5f);
    }

    private static void city(Canvas c, int w, int h, float u, int accent) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h, 0xFF0B1640, 0xFF3A1B4D, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        glow(c, w * 0.75f, h * 0.2f, 120 * u, 0xCCFFF3D6);
        bokeh(c, w, h, u, 31, 60, new int[]{0xFFFFC56B, 0xFF6FA8FF, 0xFFFF7AC6}, 0.9f);
        skyline(c, w, h * 0.92f, u, 9, 0xFF0A0F24, 0xCCFFD27A);
        skyline(c, w, h, u, 13, 0xFF05070F, 0xAAFFE6A8);
        glow(c, w * 0.5f, h, 800 * u, a(accent, 60));
    }

    private static void brand(Canvas c, int w, int h, float u, int accent, String station, Bitmap logo) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, w, h, Overlay.blend(accent, 0xFF0B1220, 0.55f), 0xFF070B14, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        Paint streak = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 6; i++) {
            streak.setColor(a(0xFFFFFFFF, 10 + i * 4));
            Path s = new Path();
            float x = w * (0.15f * i);
            s.moveTo(x, 0); s.lineTo(x + 120 * u, 0); s.lineTo(x - 300 * u, h); s.lineTo(x - 420 * u, h); s.close();
            c.drawPath(s, streak);
        }
        glow(c, w * 0.78f, h * 0.35f, 620 * u, a(accent, 90));
        if (logo != null && !logo.isRecycled()) {
            float lh = 360 * u, lw = lh * logo.getWidth() / Math.max(1f, logo.getHeight());
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setAlpha(60);
            c.drawBitmap(logo, null, new RectF(w * 0.72f - lw / 2, h * 0.35f - lh / 2, w * 0.72f + lw / 2, h * 0.35f + lh / 2), lp);
        } else {
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
            t.setTextSize(150 * u);
            t.setColor(0x26FFFFFF);
            c.drawText(station.toUpperCase(), w * 0.95f - t.measureText(station.toUpperCase()), h * 0.42f, t);
        }
    }
}
