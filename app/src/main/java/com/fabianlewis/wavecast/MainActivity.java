package com.fabianlewis.wavecast;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.pedro.common.ConnectChecker;
import com.pedro.encoder.input.gl.render.filters.object.SurfaceFilterRender;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.Camera2Source;
import com.pedro.library.base.recording.RecordController;
import com.pedro.library.generic.GenericStream;
import com.pedro.library.util.BitrateAdapter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** WAVECAST studio: camera, Go Live, record, and the graphics desk. */
public class MainActivity extends Activity implements ConnectChecker {

    // ---------- colours (solid, readable) ----------
    static final int BG = 0xFF0E1420, PANEL = 0xFF151D2C, CARD = 0xFF1E2839, LINE = 0xFF2C384D, TEXT = 0xFFFFFFFF, MUTED = 0xFFB4C0D3,
            RED = 0xFFE53935, GREEN = 0xFF2ECC71;
    int ACCENT = 0xFFFF6A1F;
    static final int[] ACCENTS = {0xFFFF6A1F, 0xFFE53935, 0xFFFFC21A, 0xFF2ECC71, 0xFF1E88E5, 0xFF8E44AD, 0xFF00ACC1, 0xFFFFFFFF};

    private Store store;
    private final Overlay ov = new Overlay();
    private final Bible bible = new Bible();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private GenericStream stream;
    private SurfaceView sv;
    private FrameLayout stageBox;
    private SurfaceFilterRender overlayFilter;
    private final VirtualSetFilter setFilter = new VirtualSetFilter();
    private PersonFinder finder;
    private BitrateAdapter adapter;
    private boolean prepared = false, wantLive = false, muted = false, torch = false;
    private long liveSince = 0;
    private String recordPath = null;
    private long lastBitrate = 0;

    // top / bottom bar
    private TextView status, stats, recChip, goLive, recBtn, micBtn, panelBtn;
    private LinearLayout panel, tabs, body;
    private String tab = "graphics";

    // ---------- start ----------
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        store = new Store(this);
        ACCENT = store.num("accent", ACCENT);
        applyBranding();
        new Thread(() -> bible.load(this)).start();
        buildUi();
        if (needPermissions()) requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 7);
        else startStudio();
        ui.postDelayed(() -> Updater.check(this, false), 4000);
    }

    private boolean needPermissions() {
        return checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (needPermissions()) {
            status.setText("CAMERA AND MICROPHONE NEEDED");
            new AlertDialog.Builder(this).setTitle("Camera and microphone")
                    .setMessage("WAVECAST needs the camera and microphone to broadcast. Allow them in Settings → Apps → WAVECAST → Permissions, then open WAVECAST again.")
                    .setPositiveButton("OK", null).show();
        } else startStudio();
    }

    private void startStudio() {
        stream = new GenericStream(this, this);
        stream.getGlInterface().setAutoHandleOrientation(true);
        stream.getStreamClient().setReTries(30);
        adapter = new BitrateAdapter(bitrate -> stream.setVideoBitrateOnFly(bitrate));
        prepare();
        sv.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) { startPreview(); }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { if (stream != null) stream.getGlInterface().setPreviewResolution(w, hh); }
            @Override public void surfaceDestroyed(SurfaceHolder h) { if (stream != null && stream.isOnPreview() && !stream.isStreaming() && !stream.isRecording()) stream.stopPreview(); }
        });
        if (sv.getHolder().getSurface() != null && sv.getHolder().getSurface().isValid()) startPreview();
        ov.start();
    }

    private int[] quality() {
        switch (store.num("quality", 720)) {
            case 480: return new int[]{854, 480, 1500 * 1000};
            case 1080: return new int[]{1920, 1080, 5000 * 1000};
            default: return new int[]{1280, 720, 3000 * 1000};
        }
    }

    private void prepare() {
        int[] q = quality();
        try {
            prepared = stream.prepareVideo(q[0], q[1], q[2]) && stream.prepareAudio(44100, true, 128 * 1000);
        } catch (Exception e) { prepared = false; }
        if (!prepared) {
            // fall back to 720p, which every phone camera can do
            try { prepared = stream.prepareVideo(1280, 720, 2500 * 1000) && stream.prepareAudio(44100, true, 128 * 1000); } catch (Exception ignored) { }
        }
        adapter.setMaxBitrate(q[2] + 128 * 1000);
        if (!prepared) toast("This phone's camera or microphone couldn't be set up.");
    }

    private void startPreview() {
        if (stream == null || !prepared || stream.isOnPreview()) return;
        try { stream.startPreview(sv); } catch (Exception e) { toast("Camera: " + e.getMessage()); return; }
        // the graphics layer, mixed over the camera for preview and viewers alike
        overlayFilter = new SurfaceFilterRender(st -> ov.setSurface(overlayFilter.getSurface()));
        overlayFilter.setScale(100f, 100f);
        if (finder == null) { finder = new PersonFinder(setFilter); setFilter.setFrames(finder); }
        setFilter.softness = store.num("setSoft", 50) / 100f;
        stream.getGlInterface().clearFilters();
        stream.getGlInterface().addFilter(setFilter);       // virtual set first: graphics go on top of it
        stream.getGlInterface().addFilter(overlayFilter);
        if (store.str("camera", "back").equals("front")) { try { ((Camera2Source) stream.getVideoSource()).switchCamera(); } catch (Exception ignored) { } }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ov.stop();
        if (finder != null) finder.close();
        if (stream != null) {
            if (stream.isRecording()) finishRecording();
            if (stream.isStreaming()) stream.stopStream();
            stream.release();
        }
    }

    @Override
    public void onBackPressed() {
        if (stream != null && (stream.isStreaming() || stream.isRecording())) {
            new AlertDialog.Builder(this).setTitle("Leave WAVECAST?")
                    .setMessage("You're " + (stream.isStreaming() ? "live" : "recording") + ". Leaving ends it.")
                    .setPositiveButton("End and leave", (d, w) -> finish()).setNegativeButton("Stay", null).show();
        } else super.onBackPressed();
    }

    // ---------- going live ----------
    private String destUrl() {
        JSONArray ds = store.list("dests");
        int sel = store.num("dest", 0);
        if (ds.length() == 0) return null;
        JSONObject d = ds.optJSONObject(Math.min(sel, ds.length() - 1));
        String type = d.optString("type"), key = d.optString("key").trim(), url = d.optString("url").trim();
        if (type.equals("youtube")) return "rtmp://a.rtmp.youtube.com/live2/" + key;
        if (type.equals("facebook")) return "rtmps://live-api-s.facebook.com:443/rtmp/" + key;
        if (key.isEmpty()) return url;
        return url.endsWith("/") ? url + key : url + "/" + key;
    }

    private String destName() {
        JSONArray ds = store.list("dests");
        if (ds.length() == 0) return "No destination";
        JSONObject d = ds.optJSONObject(Math.min(store.num("dest", 0), ds.length() - 1));
        return d.optString("name");
    }

    private void toggleLive() {
        if (stream == null || !prepared) return;
        if (stream.isStreaming() || wantLive) {
            new AlertDialog.Builder(this).setTitle("End the broadcast?")
                    .setPositiveButton("End broadcast", (d, w) -> stopLive()).setNegativeButton("Keep going", null).show();
            return;
        }
        String url = destUrl();
        if (url == null) { toast("Add where to stream first: Setup → Add destination"); showTab("setup"); return; }
        wantLive = true;
        adapter.reset();
        try { stream.startStream(url); } catch (Exception e) { wantLive = false; toast("Couldn't start: " + e.getMessage()); }
        setStatus("CONNECTING…", 0xFFFFA000);
        refreshBottom();
    }

    private void stopLive() {
        wantLive = false;
        if (stream != null && stream.isStreaming()) stream.stopStream();
        liveSince = 0;
        ov.live = false;
        setStatus("OFF AIR", LINE);
        refreshBottom();
    }

    @Override public void onConnectionStarted(String url) { }

    @Override public void onConnectionSuccess() {
        ui.post(() -> {
            if (liveSince == 0) liveSince = SystemClock.elapsedRealtime();
            ov.live = true;
            setStatus("LIVE", RED);
            refreshBottom();
            toast("You're live on " + destName());
        });
    }

    @Override public void onConnectionFailed(String reason) {
        ui.post(() -> {
            if (wantLive && stream != null && stream.getStreamClient().reTry(3000, reason)) {
                setStatus("RECONNECTING…", 0xFFFFA000);
                ov.live = false;
                return;
            }
            wantLive = false;
            if (stream != null && stream.isStreaming()) stream.stopStream();
            liveSince = 0; ov.live = false;
            setStatus("OFF AIR", LINE);
            refreshBottom();
            new AlertDialog.Builder(this).setTitle("Couldn't stay connected")
                    .setMessage(reason + "\n\nCheck the internet connection and the stream key in Setup.").setPositiveButton("OK", null).show();
        });
    }

    @Override public void onDisconnect() {
        ui.post(() -> { if (!wantLive) { liveSince = 0; ov.live = false; setStatus("OFF AIR", LINE); refreshBottom(); } });
    }

    @Override public void onAuthError() {
        ui.post(() -> { stopLive(); toast("The server refused the stream key. Check it in Setup."); });
    }

    @Override public void onAuthSuccess() { }

    @Override public void onNewBitrate(long bitrate) {
        lastBitrate = bitrate;
        if (adapter != null && stream != null) adapter.adaptBitrate(bitrate, stream.getStreamClient().hasCongestion());
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (liveSince > 0) {
                long s = (SystemClock.elapsedRealtime() - liveSince) / 1000;
                status.setText(String.format(Locale.US, "●  LIVE  %d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60));
            }
            if (stream != null && stream.isStreaming()) stats.setText(String.format(Locale.US, "%s  ·  %.1f Mbps", destName(), lastBitrate / 1_000_000f));
            else stats.setText(destName() + "  ·  " + store.num("quality", 720) + "p");
            ui.postDelayed(this, 1000);
        }
    };

    // ---------- recording ----------
    private void toggleRecord() {
        if (stream == null || !prepared) return;
        if (stream.isRecording()) { finishRecording(); return; }
        File dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (dir != null) dir.mkdirs();
        recordPath = new File(dir, "WAVECAST_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4").getAbsolutePath();
        try {
            stream.startRecord(recordPath, new RecordController.Listener() {
                @Override public void onStatusChange(RecordController.Status s) { ui.post(MainActivity.this::refreshBottom); }
                @Override public void onError(Exception e) { ui.post(() -> toast("Recording problem: " + (e != null ? e.getMessage() : ""))); }
            });
        } catch (Exception e) { toast("Couldn't record: " + e.getMessage()); }
        refreshBottom();
    }

    /** Stop and put the video in the phone's gallery (Movies/WAVECAST). */
    private void finishRecording() {
        try { stream.stopRecord(); } catch (Exception ignored) { }
        final String path = recordPath;
        refreshBottom();
        if (path == null) return;
        new Thread(() -> {
            try {
                File f = new File(path);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Video.Media.DISPLAY_NAME, f.getName());
                    v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                    v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/WAVECAST");
                    Uri u = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                    if (u != null) {
                        try (OutputStream o = getContentResolver().openOutputStream(u); InputStream in = new FileInputStream(f)) {
                            byte[] buf = new byte[256 * 1024]; int n;
                            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                        }
                        f.delete();
                    }
                    ui.post(() -> toast("Recording saved to Movies/WAVECAST"));
                } else ui.post(() -> toast("Recording saved: " + path));
            } catch (Exception e) { ui.post(() -> toast("Saved in the app's folder: " + path)); }
        }).start();
    }

    // ---------- branding ----------
    private void applyBranding() {
        ov.station = store.str("station", "Island Wave");
        ov.accent = ACCENT;
        ov.showLogo = store.flag("showLogo", true);
        ov.showClock = store.flag("showClock", false);
        ov.showLive = store.flag("showLive", true);
        ov.tickerLabel = store.str("tickerLabel", "NEWS");
        ov.tickerSpeed = store.num("tickerSpeed", 10) / 10f;
        String lu = store.str("logo", "");
        if (!lu.isEmpty()) new Thread(() -> { Bitmap bm = loadBitmap(Uri.parse(lu), 800); if (bm != null) ov.logo = bm; ui.post(this::redrawSet); }).start();
        else ui.post(this::redrawSet);
        setThumbs.clear();
    }

    // ---------- virtual sets ----------
    private final java.util.HashMap<String, Bitmap> setThumbs = new java.util.HashMap<>();

    /** Draw the chosen set (with the current name, colour and logo) and hand it to the picture. */
    private void redrawSet() {
        String id = store.str("set", "");
        if (id.isEmpty()) { setFilter.setOn(false); return; }
        final String station = ov.station; final int accent = ACCENT; final Bitmap logo = ov.logo;
        new Thread(() -> {
            Bitmap b = SetArt.draw(id, station, accent, logo, 1280, 720);
            setFilter.setBackground(b);
            setFilter.setOn(true);
        }).start();
    }

    private void tabSets() {
        add(heading("Virtual set — no green screen needed"));
        add(text("Puts you in a studio: the app finds you in the picture and replaces what's behind you. Best with good light on your face, a background that isn't busy, and 1–3 metres from the phone.", 12, MUTED, false));
        String cur = store.str("set", "");
        add(item((cur.isEmpty() ? "✓  " : "") + "Off — real background", null, cur.isEmpty(), v -> { store.put("set", ""); setFilter.setOn(false); showTab("sets"); }, null), 8);
        LinearLayout grid = null;
        for (int i = 0; i < SetArt.SETS.length; i++) {
            String[] s = SetArt.SETS[i];
            if (i % 2 == 0) { grid = new LinearLayout(this); grid.setOrientation(LinearLayout.HORIZONTAL); add(grid, 8); }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            boolean on = s[0].equals(cur);
            GradientDrawable bg = round(on ? Overlay.blend(ACCENT, CARD, 0.35f) : CARD, dp(10));
            if (on) bg.setStroke(dp(2), ACCENT);
            cell.setBackground(bg);
            cell.setPadding(dp(6), dp(6), dp(6), dp(8));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setBackground(round(0xFF000000, dp(8)));
            Bitmap th = setThumbs.get(s[0]);
            if (th != null) iv.setImageBitmap(th);
            else {
                final String station = ov.station; final int accent = ACCENT; final Bitmap logo = ov.logo;
                new Thread(() -> { Bitmap t = SetArt.draw(s[0], station, accent, logo, 320, 180); setThumbs.put(s[0], t); ui.post(() -> iv.setImageBitmap(t)); }).start();
            }
            cell.addView(iv, new LinearLayout.LayoutParams(-1, dp(92)));
            TextView name = text((on ? "✓  " : "") + s[1], 13, TEXT, true);
            name.setPadding(dp(4), dp(6), 0, 0);
            cell.addView(name);
            cell.setOnClickListener(v -> { store.put("set", on ? "" : s[0]); if (on) setFilter.setOn(false); else redrawSet(); showTab("sets"); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = dp(8);
            grid.addView(cell, lp);
        }
        add(heading("Edges"));
        SeekBar soft = new SeekBar(this);
        soft.setMax(100);
        soft.setProgress(store.num("setSoft", 50));
        soft.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean u) { store.put("setSoft", p); setFilter.softness = p / 100f; }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        add(soft);
        add(text("Left: sharper outline · Right: softer, blends hair and edges more", 12, MUTED, false));
    }

    private Bitmap loadBitmap(Uri u, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (o.outWidth / s > max * 2 || o.outHeight / s > max * 2) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            try (InputStream in = getContentResolver().openInputStream(u)) { return BitmapFactory.decodeStream(in, null, o2); }
        } catch (Exception e) { return null; }
    }

    // ======================= screen =======================
    private int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics())); }

    private static GradientDrawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(r); return g; }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String s, int bg, int fg, View.OnClickListener l) {
        TextView t = text(s, 14, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(bg, dp(10)));
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setOnClickListener(l);
        return t;
    }

    private EditText input(String hint, String value, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(TEXT);
        e.setHintTextColor(0xFF7F8CA3);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setBackground(round(CARD, dp(10)));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (multi) { e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); e.setMinLines(4); e.setGravity(Gravity.TOP); }
        else e.setSingleLine(true);
        return e;
    }

    private LinearLayout row(View... vs) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = dp(8);
            r.addView(v, lp);
        }
        return r;
    }

    private void add(View v) { add(v, 10); }

    private void add(View v, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(gap);
        body.addView(v, lp);
    }

    private TextView heading(String s) {
        TextView t = text(s.toUpperCase(Locale.US), 12, MUTED, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(2), dp(8), 0, dp(2));
        return t;
    }

    /** A list row: main text, small text, tap and long-press actions. */
    private TextView item(String main, String sub, boolean on, View.OnClickListener tap, View.OnLongClickListener hold) {
        TextView t = text(sub == null || sub.isEmpty() ? main : main + "\n" + sub, 15, TEXT, false);
        t.setBackground(round(on ? Overlay.blend(ACCENT, CARD, 0.35f) : CARD, dp(10)));
        if (on) { GradientDrawable g = round(Overlay.blend(ACCENT, CARD, 0.35f), dp(10)); g.setStroke(dp(2), ACCENT); t.setBackground(g); }
        t.setPadding(dp(14), dp(11), dp(14), dp(11));
        t.setMaxLines(4);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setOnClickListener(tap);
        if (hold != null) t.setOnLongClickListener(hold);
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(split, new FrameLayout.LayoutParams(-1, -1));

        // ---- stage: camera with its bars ----
        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(0xFF000000);
        split.addView(stage, new LinearLayout.LayoutParams(0, -1, 1));
        stageBox = new FrameLayout(this);
        sv = new SurfaceView(this);
        stageBox.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        stage.addView(stageBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitStage(r - l, b - t));
        sv.setOnTouchListener((v, e) -> {   // pinch to zoom
            if (e.getPointerCount() > 1 && stream != null && stream.getVideoSource() instanceof Camera2Source) {
                try { ((Camera2Source) stream.getVideoSource()).setZoom(e, 0.1f); } catch (Exception ignored) { }
                return true;
            }
            return false;
        });

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(10), dp(12), 0);
        status = text("OFF AIR", 13, TEXT, true);
        status.setPadding(dp(12), dp(6), dp(12), dp(6));
        status.setBackground(round(LINE, dp(8)));
        top.addView(status);
        stats = text("", 13, TEXT, true);
        stats.setPadding(dp(12), dp(6), dp(12), dp(6));
        stats.setBackground(round(0xE6101724, dp(8)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = dp(8);
        top.addView(stats, slp);
        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));
        recChip = text("●  REC", 13, TEXT, true);
        recChip.setPadding(dp(12), dp(6), dp(12), dp(6));
        recChip.setBackground(round(RED, dp(8)));
        recChip.setVisibility(View.GONE);
        top.addView(recChip);
        panelBtn = button("☰  Studio", 0xE6101724, TEXT, v -> setPanel(panel.getVisibility() != View.VISIBLE));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
        plp.leftMargin = dp(8);
        top.addView(panelBtn, plp);
        stage.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(12), 0, dp(12), dp(12));
        micBtn = button("🎙  Mic on", 0xE6101724, TEXT, v -> toggleMic());
        bottom.addView(micBtn);
        TextView flip = button("⟲  Flip", 0xE6101724, TEXT, v -> flipCamera());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = dp(8);
        bottom.addView(flip, blp);
        TextView light = button("💡  Light", 0xE6101724, TEXT, v -> toggleTorch());
        bottom.addView(light, new LinearLayout.LayoutParams(blp));
        View sp2 = new View(this);
        bottom.addView(sp2, new LinearLayout.LayoutParams(0, 1, 1));
        recBtn = button("●  Record", 0xE6101724, TEXT, v -> toggleRecord());
        bottom.addView(recBtn, new LinearLayout.LayoutParams(blp));
        goLive = button("GO LIVE", RED, TEXT, v -> toggleLive());
        goLive.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        goLive.setPadding(dp(26), dp(12), dp(26), dp(12));
        bottom.addView(goLive, new LinearLayout.LayoutParams(blp));
        stage.addView(bottom, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        // ---- the desk ----
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(PANEL);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(8), dp(10), dp(8), dp(6));
        hs.addView(tabs);
        panel.addView(hs);
        ScrollView sc = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(8), dp(14), dp(24));
        sc.addView(body);
        panel.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        split.addView(panel, new LinearLayout.LayoutParams(dp(380), -1));

        setContentView(root);
        showTab("graphics");
        ui.post(tick);
        refreshBottom();
    }

    /** Keep the camera picture 16:9 in whatever space is left. */
    private void fitStage(int w, int h) {
        if (w <= 0 || h <= 0) return;
        int bw = w, bh = Math.round(w * 9f / 16f);
        if (bh > h) { bh = h; bw = Math.round(h * 16f / 9f); }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) stageBox.getLayoutParams();
        if (lp.width != bw || lp.height != bh) { lp.width = bw; lp.height = bh; lp.gravity = Gravity.CENTER; stageBox.setLayoutParams(lp); }
    }

    private void setPanel(boolean on) {
        panel.setVisibility(on ? View.VISIBLE : View.GONE);
        panelBtn.setText(on ? "✕  Hide desk" : "☰  Studio");
    }

    private void setStatus(String s, int color) { status.setText(s.equals("LIVE") ? "●  LIVE" : s); status.setBackground(round(color, dp(8))); }

    private void refreshBottom() {
        boolean live = stream != null && (stream.isStreaming() || wantLive);
        goLive.setText(live ? "END" : "GO LIVE");
        goLive.setBackground(round(live ? 0xFF3A4458 : RED, dp(10)));
        boolean rec = stream != null && stream.isRecording();
        recBtn.setText(rec ? "■  Stop rec" : "●  Record");
        recChip.setVisibility(rec ? View.VISIBLE : View.GONE);
        micBtn.setText(muted ? "🔇  Mic off" : "🎙  Mic on");
        micBtn.setBackground(round(muted ? RED : 0xE6101724, dp(10)));
    }

    private void toggleMic() {
        if (stream == null) return;
        muted = !muted;
        try {
            MicrophoneSource m = (MicrophoneSource) stream.getAudioSource();
            if (muted) m.mute(); else m.unMute();
        } catch (Exception ignored) { }
        refreshBottom();
    }

    private void flipCamera() {
        if (stream == null) return;
        try {
            Camera2Source c = (Camera2Source) stream.getVideoSource();
            c.switchCamera();
            if (finder != null) finder.recheck();
            store.put("camera", store.str("camera", "back").equals("back") ? "front" : "back");
        } catch (Exception e) { toast("Couldn't switch camera"); }
    }

    private void toggleTorch() {
        if (stream == null) return;
        try {
            Camera2Source c = (Camera2Source) stream.getVideoSource();
            torch = !torch;
            if (torch) c.enableLantern(); else c.disableLantern();
        } catch (Exception e) { torch = false; toast("This camera has no light"); }
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }

    // ======================= the desk's tabs =======================
    private void showTab(String t) {
        tab = t;
        if (panel.getVisibility() != View.VISIBLE) setPanel(true);
        tabs.removeAllViews();
        String[][] all = {{"graphics", "Graphics"}, {"sets", "Sets"}, {"ticker", "Ticker"}, {"bible", "Bible"}, {"lyrics", "Lyrics"}, {"slides", "Pictures"}, {"scenes", "Scenes"}, {"setup", "Setup"}};
        for (String[] a : all) {
            boolean on = a[0].equals(t);
            TextView c = button(a[1], on ? ACCENT : CARD, on && Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> showTab(a[0]));
            c.setPadding(dp(14), dp(8), dp(14), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            tabs.addView(c, lp);
        }
        body.removeAllViews();
        switch (t) {
            case "graphics": tabGraphics(); break;
            case "sets": tabSets(); break;
            case "ticker": tabTicker(); break;
            case "bible": tabBible(); break;
            case "lyrics": tabLyrics(); break;
            case "slides": tabSlides(); break;
            case "scenes": tabScenes(); break;
            default: tabSetup();
        }
    }

    // ---------- Graphics: lower thirds, logo, clock ----------
    private void tabGraphics() {
        add(heading("Name strip (lower third)"));
        EditText title = input("Name or headline", ov.ltTitle, false);
        EditText sub = input("Second line (e.g. Presenter, Island Wave)", ov.ltSub, false);
        add(title, 8); add(sub);
        add(row(button(ov.ltOn ? "Update on air" : "Show on air", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> {
                    ov.ltTitle = title.getText().toString().trim(); ov.ltSub = sub.getText().toString().trim(); ov.ltOn = !ov.ltTitle.isEmpty(); showTab("graphics"); }),
                button("Hide", CARD, TEXT, v -> { ov.ltOn = false; showTab("graphics"); }),
                button("Save", CARD, TEXT, v -> {
                    String tt = title.getText().toString().trim();
                    if (tt.isEmpty()) return;
                    JSONArray a = store.list("lts"); a.put(Store.obj("t", tt, "s", sub.getText().toString().trim())); store.list("lts", a); showTab("graphics"); })));
        JSONArray lts = store.list("lts");
        if (lts.length() > 0) add(heading("Saved — tap to put on air, hold to delete"));
        for (int i = 0; i < lts.length(); i++) {
            JSONObject o = lts.optJSONObject(i);
            final int idx = i;
            boolean on = ov.ltOn && ov.ltTitle.equals(o.optString("t")) && ov.ltSub.equals(o.optString("s"));
            add(item(o.optString("t"), o.optString("s"), on, v -> {
                if (on) ov.ltOn = false; else { ov.ltTitle = o.optString("t"); ov.ltSub = o.optString("s"); ov.ltOn = true; }
                showTab("graphics");
            }, v -> { confirmDelete("this name strip", () -> { store.list("lts", Store.remove(store.list("lts"), idx)); showTab("graphics"); }); return true; }), 6);
        }
        add(heading("Always on screen"));
        add(row(toggle("Logo", "showLogo", true), toggle("Clock", "showClock", false), toggle("LIVE badge", "showLive", true)));
    }

    private TextView toggle(String label, String key, boolean def) {
        boolean on = store.flag(key, def);
        return button((on ? "✓  " : "") + label, on ? Overlay.blend(ACCENT, CARD, 0.45f) : CARD, TEXT, v -> {
            store.put(key, !store.flag(key, def)); applyBranding(); showTab(tab); });
    }

    private void confirmDelete(String what, Runnable go) {
        new AlertDialog.Builder(this).setTitle("Delete " + what + "?").setPositiveButton("Delete", (d, w) -> go.run()).setNegativeButton("Cancel", null).show();
    }

    // ---------- Ticker ----------
    private void tabTicker() {
        add(heading("Scrolling text along the bottom"));
        EditText label = input("Label (e.g. NEWS, BREAKING)", store.str("tickerLabel", "NEWS"), false);
        add(label, 8);
        JSONArray msgs = store.list("ticker");
        EditText msg = input("Add a message", "", false);
        add(row(msg, button("Add", CARD, TEXT, v -> {
            String m = msg.getText().toString().trim();
            if (m.isEmpty()) return;
            JSONArray a = store.list("ticker"); a.put(m); store.list("ticker", a);
            store.put("tickerLabel", label.getText().toString().trim());
            if (ov.tickerOn) startTicker();
            showTab("ticker");
        })));
        for (int i = 0; i < msgs.length(); i++) {
            final int idx = i;
            add(item(msgs.optString(i), null, false, v -> { }, v -> { confirmDelete("this message", () -> { store.list("ticker", Store.remove(store.list("ticker"), idx)); if (ov.tickerOn) startTicker(); showTab("ticker"); }); return true; }), 6);
        }
        if (msgs.length() > 0) add(text("Hold a message to delete it.", 12, MUTED, false));
        add(heading("Speed"));
        SeekBar speed = new SeekBar(this);
        speed.setMax(30);
        speed.setProgress(store.num("tickerSpeed", 10));
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { int v = Math.max(3, p); store.put("tickerSpeed", v); ov.tickerSpeed = v / 10f; }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        add(speed);
        add(row(button(ov.tickerOn ? "Update on air" : "Show on air", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> {
                    store.put("tickerLabel", label.getText().toString().trim()); startTicker(); showTab("ticker"); }),
                button("Hide", CARD, TEXT, v -> { ov.tickerOn = false; showTab("ticker"); })));
    }

    private void startTicker() {
        JSONArray a = store.list("ticker");
        ArrayList<String> parts = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) parts.add(a.optString(i));
        if (parts.isEmpty()) { toast("Add a message first"); return; }
        ov.tickerLabel = store.str("tickerLabel", "NEWS").toUpperCase(Locale.getDefault());
        ov.tickerText = TextUtils.join("     •     ", parts);
        ov.tickerOn = true;
    }

    // ---------- Bible (King James) ----------
    private List<Bible.Verse> bResults = new ArrayList<>();
    private Bible.Verse bOn = null;
    private String bQuery = "";

    private void tabBible() {
        add(heading("King James Bible"));
        EditText q = input("John 3:16 · Ps 23 · 1 Cor 13:4-7 · or a word", bQuery, false);
        Runnable find = () -> {
            bQuery = q.getText().toString().trim();
            if (!bible.ready) { toast("The Bible is still loading, try again in a moment"); return; }
            bResults = bible.find(bQuery);
            if (bResults.isEmpty()) toast("Nothing found for \u201c" + bQuery + "\u201d");
            showTab("bible");
        };
        q.setOnEditorActionListener((v, a, e) -> { find.run(); return true; });
        add(row(q, button("Find", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> find.run())));
        if (bOn != null) {
            add(text("On air: " + bible.ref(bOn), 14, ACCENT, true));
            add(row(button("‹ Previous", CARD, TEXT, v -> showVerse(bible.step(bOn, -1))),
                    button("Next ›", CARD, TEXT, v -> showVerse(bible.step(bOn, 1))),
                    button("Hide", CARD, TEXT, v -> { ov.bandOn = false; bOn = null; showTab("bible"); })));
        }
        if (!bResults.isEmpty()) add(heading(bResults.size() + (bResults.size() >= 150 ? "+ verses" : " verses") + " — tap to put on air"));
        for (Bible.Verse v : bResults) {
            boolean on = bOn != null && bOn.book == v.book && bOn.chapter == v.chapter && bOn.verse == v.verse;
            add(item(bible.ref(v), v.text, on, x -> { if (on) { ov.bandOn = false; bOn = null; showTab("bible"); } else showVerse(v); }, null), 6);
        }
    }

    private void showVerse(Bible.Verse v) {
        if (v == null) return;
        bOn = v;
        ov.bandRef = bible.ref(v) + "  (KJV)";
        ov.bandText = v.text;
        ov.bandOn = true;
        lyricOn = -1;
        showTab("bible");
    }

    // ---------- Lyrics ----------
    private int songSel = -1, lyricOn = -1;

    private List<String> sections(String lyrics) {
        ArrayList<String> out = new ArrayList<>();
        for (String s : lyrics.replace("\r", "").split("\\n\\s*\\n")) { s = s.trim(); if (!s.isEmpty()) out.add(s); }
        return out;
    }

    private void tabLyrics() {
        JSONArray songs = store.list("songs");
        if (songSel >= songs.length()) songSel = -1;
        if (songSel < 0) {
            add(heading("Songs"));
            add(button("+  New song", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> editSong(-1)));
            if (songs.length() == 0) add(text("Add a song: type the title, then the words. Leave an empty line between verses; each verse becomes one screen.", 13, MUTED, false));
            for (int i = 0; i < songs.length(); i++) {
                final int idx = i;
                JSONObject s = songs.optJSONObject(i);
                add(item(s.optString("t"), sections(s.optString("l")).size() + " screens", false, v -> { songSel = idx; showTab("lyrics"); },
                        v -> { editSong(idx); return true; }), 6);
            }
            if (songs.length() > 0) add(text("Hold a song to edit or delete it.", 12, MUTED, false));
            return;
        }
        JSONObject s = songs.optJSONObject(songSel);
        List<String> secs = sections(s.optString("l"));
        add(row(button("‹ Songs", CARD, TEXT, v -> { songSel = -1; showTab("lyrics"); }), button("Edit", CARD, TEXT, v -> editSong(songSel))));
        add(text(s.optString("t"), 18, TEXT, true));
        if (lyricOn >= 0) add(row(button("‹ Previous", CARD, TEXT, v -> showLyric(s, secs, lyricOn - 1)),
                button("Next ›", CARD, TEXT, v -> showLyric(s, secs, lyricOn + 1)),
                button("Hide", CARD, TEXT, v -> { ov.bandOn = false; lyricOn = -1; showTab("lyrics"); })));
        for (int i = 0; i < secs.size(); i++) {
            final int idx = i;
            add(item(secs.get(i), null, ov.bandOn && lyricOn == i, v -> { if (ov.bandOn && lyricOn == idx) { ov.bandOn = false; lyricOn = -1; showTab("lyrics"); } else showLyric(s, secs, idx); }, null), 6);
        }
    }

    private void showLyric(JSONObject song, List<String> secs, int i) {
        if (i < 0 || i >= secs.size()) return;
        lyricOn = i;
        bOn = null;
        ov.bandRef = song.optString("t");
        ov.bandText = secs.get(i);
        ov.bandOn = true;
        showTab("lyrics");
    }

    private void editSong(int idx) {
        JSONArray songs = store.list("songs");
        JSONObject s = idx >= 0 ? songs.optJSONObject(idx) : null;
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText t = input("Song title", s != null ? s.optString("t") : "", false);
        EditText l = input("Words — an empty line between verses", s != null ? s.optString("l") : "", true);
        l.setMinLines(8);
        f.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8);
        f.addView(l, lp);
        AlertDialog.Builder bd = new AlertDialog.Builder(this).setTitle(idx >= 0 ? "Edit song" : "New song").setView(f)
                .setPositiveButton("Save", (d, w) -> {
                    String tt = t.getText().toString().trim();
                    if (tt.isEmpty()) return;
                    JSONArray a = store.list("songs");
                    JSONObject o = Store.obj("t", tt, "l", l.getText().toString());
                    if (idx >= 0) { try { a.put(idx, o); } catch (Exception ignored) { } } else a.put(o);
                    store.list("songs", a);
                    showTab("lyrics");
                }).setNegativeButton("Cancel", null);
        if (idx >= 0) bd.setNeutralButton("Delete", (d, w) -> confirmDelete("this song", () -> { store.list("songs", Store.remove(store.list("songs"), idx)); songSel = -1; showTab("lyrics"); }));
        bd.show();
    }

    // ---------- Pictures ----------
    private static final int PICK_SLIDES = 11, PICK_LOGO = 12;
    private int slideOnIdx = -1;

    private void tabSlides() {
        add(heading("Pictures on air"));
        add(row(button("+  Add pictures", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> pick(PICK_SLIDES, true)),
                button((ov.slidePip ? "✓  " : "") + "In the corner", ov.slidePip ? Overlay.blend(ACCENT, CARD, 0.45f) : CARD, TEXT, v -> { ov.slidePip = !ov.slidePip; showTab("slides"); })));
        if (slideOnIdx >= 0) add(button("Hide picture", CARD, TEXT, v -> { ov.slideOn = false; slideOnIdx = -1; showTab("slides"); }));
        JSONArray a = store.list("slides");
        if (a.length() == 0) add(text("Add posters, flyers or photos. Tap one to show it full screen (or in the corner), hold to remove it.", 13, MUTED, false));
        LinearLayout grid = null;
        for (int i = 0; i < a.length(); i++) {
            if (i % 3 == 0) { grid = new LinearLayout(this); grid.setOrientation(LinearLayout.HORIZONTAL); add(grid, 8); }
            final int idx = i;
            final Uri u = Uri.parse(a.optString(i));
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable bg = round(CARD, dp(8));
            if (slideOnIdx == i) bg.setStroke(dp(3), ACCENT);
            iv.setBackground(bg);
            iv.setPadding(dp(3), dp(3), dp(3), dp(3));
            iv.setClipToOutline(true);
            new Thread(() -> { Bitmap bm = loadBitmap(u, 200); if (bm != null) ui.post(() -> iv.setImageBitmap(bm)); }).start();
            iv.setOnClickListener(v -> {
                if (slideOnIdx == idx) { ov.slideOn = false; slideOnIdx = -1; showTab("slides"); return; }
                slideOnIdx = idx;
                new Thread(() -> { Bitmap bm = loadBitmap(u, 1920); ui.post(() -> { if (bm == null) { toast("Couldn't open that picture"); return; } ov.slide = bm; ov.slideOn = true; showTab("slides"); }); }).start();
            });
            iv.setOnLongClickListener(v -> { confirmDelete("this picture", () -> { store.list("slides", Store.remove(store.list("slides"), idx)); if (slideOnIdx == idx) { ov.slideOn = false; slideOnIdx = -1; } showTab("slides"); }); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(90), 1);
            lp.rightMargin = dp(8);
            grid.addView(iv, lp);
        }
        if (grid != null) while (grid.getChildCount() < 3) { View pad = new View(this); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(90), 1); lp.rightMargin = dp(8); grid.addView(pad, lp); }
    }

    private void pick(int code, boolean multi) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        if (multi) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, code); } catch (Exception e) { toast("No picture picker on this phone"); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null) return;
        ArrayList<Uri> got = new ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) got.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) got.add(data.getData());
        for (Uri u : got) { try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { } }
        if (code == PICK_SLIDES) {
            JSONArray a = store.list("slides");
            for (Uri u : got) a.put(u.toString());
            store.list("slides", a);
            showTab("slides");
        } else if (code == PICK_LOGO && !got.isEmpty()) {
            store.put("logo", got.get(0).toString());
            applyBranding();
            showTab("setup");
        }
    }

    // ---------- Scenes ----------
    private String sceneOnName = null;

    private void tabScenes() {
        add(heading("Full-screen scenes (cover the camera)"));
        add(text("The microphone stays as it is; use Mic off if you don't want to be heard.", 12, MUTED, false));
        String[][] sc = {{"Starting soon", "Stay tuned"}, {"Be right back", "Don't go anywhere"}, {"Thanks for watching", ""}, {"Technical difficulties", "Please stand by"}};
        for (String[] s : sc) {
            boolean on = ov.sceneOn && s[0].equals(sceneOnName);
            add(item(s[0], s[1].isEmpty() ? null : s[1], on, v -> { if (on) hideScene(); else showScene(s[0], s[1]); }, null), 6);
        }
        add(heading("Your own"));
        EditText t = input("Big text", store.str("sceneT", ""), false);
        EditText s2 = input("Small text", store.str("sceneS", ""), false);
        add(t, 8); add(s2);
        add(row(button("Show", ACCENT, Color.luminance(ACCENT) > 0.6f ? 0xFF111111 : TEXT, v -> {
                    String tt = t.getText().toString().trim();
                    if (tt.isEmpty()) return;
                    store.put("sceneT", tt); store.put("sceneS", s2.getText().toString().trim());
                    showScene(tt, s2.getText().toString().trim()); }),
                button("Back to camera", CARD, TEXT, v -> hideScene())));
    }

    private void showScene(String t, String s) { ov.sceneTitle = t; ov.sceneSub = s; ov.sceneOn = true; sceneOnName = t; showTab("scenes"); }

    private void hideScene() { ov.sceneOn = false; sceneOnName = null; showTab("scenes"); }

    // ---------- Setup ----------
    private void tabSetup() {
        add(heading("Where to stream"));
        JSONArray ds = store.list("dests");
        int sel = store.num("dest", 0);
        for (int i = 0; i < ds.length(); i++) {
            JSONObject d = ds.optJSONObject(i);
            final int idx = i;
            String type = d.optString("type");
            String sub = type.equals("youtube") ? "YouTube Live" : type.equals("facebook") ? "Facebook Live" : d.optString("url");
            add(item((i == sel ? "✓  " : "") + d.optString("name"), sub, i == sel, v -> { store.put("dest", idx); showTab("setup"); },
                    v -> { editDest(idx); return true; }), 6);
        }
        add(button("+  Add destination", CARD, TEXT, v -> editDest(-1)));
        if (ds.length() > 0) add(text("Tap to choose where GO LIVE sends the stream. Hold one to change or delete it.", 12, MUTED, false));

        add(heading("Picture quality"));
        boolean busy = stream != null && (stream.isStreaming() || stream.isRecording());
        int q = store.num("quality", 720);
        add(row(qBtn(480, q, busy), qBtn(720, q, busy), qBtn(1080, q, busy)));
        add(text("720p suits most connections. Use 480p on slow mobile data, 1080p only on strong internet. The stream also lowers itself when the connection struggles.", 12, MUTED, false));

        add(heading("Station"));
        EditText st = input("Station name", store.str("station", "Island Wave"), false);
        add(row(st, button("Save", CARD, TEXT, v -> { store.put("station", st.getText().toString().trim()); applyBranding(); toast("Saved"); })));
        add(row(button(store.str("logo", "").isEmpty() ? "+  Choose logo" : "Change logo", CARD, TEXT, v -> pick(PICK_LOGO, false)),
                button("Remove logo", CARD, TEXT, v -> { store.put("logo", ""); ov.logo = null; showTab("setup"); })));
        add(heading("Colour of the graphics"));
        LinearLayout cs = new LinearLayout(this);
        cs.setOrientation(LinearLayout.HORIZONTAL);
        for (int c : ACCENTS) {
            View dot = new View(this);
            GradientDrawable g = round(c, dp(20));
            if (c == ACCENT) g.setStroke(dp(3), TEXT);
            dot.setBackground(g);
            dot.setOnClickListener(v -> { ACCENT = c; store.put("accent", c); applyBranding(); showTab("setup"); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.rightMargin = dp(8);
            cs.addView(dot, lp);
        }
        add(cs);
        add(heading("App"));
        add(button("Check for updates", CARD, TEXT, v -> Updater.check(this, true)));
        add(text("WAVECAST build " + BuildConfig.VERSION_CODE, 12, MUTED, false));
    }

    private TextView qBtn(int q, int cur, boolean busy) {
        return button((q == cur ? "✓  " : "") + q + "p", q == cur ? Overlay.blend(ACCENT, CARD, 0.45f) : CARD, TEXT, v -> {
            if (busy) { toast("Stop the broadcast and recording first"); return; }
            store.put("quality", q);
            if (stream != null) {
                boolean on = stream.isOnPreview();
                if (on) stream.stopPreview();
                prepare();
                if (on) startPreview();
            }
            showTab("setup");
        });
    }

    private void editDest(int idx) {
        JSONArray ds = store.list("dests");
        JSONObject d = idx >= 0 ? ds.optJSONObject(idx) : new JSONObject();
        final String[] type = {d.optString("type", "youtube")};
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        LinearLayout types = new LinearLayout(this);
        types.setOrientation(LinearLayout.HORIZONTAL);
        EditText name = input("Name (e.g. Island Wave YouTube)", d.optString("name"), false);
        EditText url = input("Server address (rtmp://… or srt://…)", d.optString("url"), false);
        EditText key = input("Stream key", d.optString("key"), false);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        TextView help = text("", 12, 0xFF555555, false);
        Runnable paint = () -> {
            for (int i = 0; i < types.getChildCount(); i++) {
                TextView b = (TextView) types.getChildAt(i);
                boolean on = b.getTag().equals(type[0]);
                b.setBackground(round(on ? ACCENT : 0xFFDDDDDD, dp(8)));
                b.setTextColor(on ? 0xFFFFFFFF : 0xFF222222);
            }
            url.setVisibility(type[0].equals("custom") ? View.VISIBLE : View.GONE);
            help.setText(type[0].equals("youtube") ? "In YouTube Studio: Create → Go live → Stream. Copy the Stream key here."
                    : type[0].equals("facebook") ? "On Facebook: Live video → Streaming software. Copy the Stream key here."
                    : "Your server's RTMP or SRT address. Leave the key empty if it's already in the address.");
        };
        for (String[] t : new String[][]{{"youtube", "YouTube"}, {"facebook", "Facebook"}, {"custom", "Own server"}}) {
            TextView b = text(t[1], 14, 0xFF222222, true);
            b.setTag(t[0]);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(10), dp(8), dp(10), dp(8));
            b.setOnClickListener(v -> { type[0] = t[0]; paint.run(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = dp(6);
            types.addView(b, lp);
        }
        for (EditText e : new EditText[]{name, url, key}) { e.setTextColor(0xFF111111); e.setBackground(round(0xFFF1F3F6, dp(8))); }
        f.addView(types);
        for (View v : new View[]{name, url, key, help}) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8); f.addView(v, lp); }
        paint.run();
        AlertDialog.Builder bd = new AlertDialog.Builder(this).setTitle(idx >= 0 ? "Change destination" : "Add destination").setView(f)
                .setPositiveButton("Save", (x, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) n = type[0].equals("youtube") ? "YouTube" : type[0].equals("facebook") ? "Facebook" : "My server";
                    if (type[0].equals("custom") && url.getText().toString().trim().isEmpty()) { toast("Enter the server address"); return; }
                    if (!type[0].equals("custom") && key.getText().toString().trim().isEmpty()) { toast("Enter the stream key"); return; }
                    JSONArray a = store.list("dests");
                    JSONObject o = Store.obj("type", type[0], "name", n, "url", url.getText().toString().trim(), "key", key.getText().toString().trim());
                    if (idx >= 0) { try { a.put(idx, o); } catch (Exception ignored) { } } else { a.put(o); store.put("dest", a.length() - 1); }
                    store.list("dests", a);
                    showTab("setup");
                }).setNegativeButton("Cancel", null);
        if (idx >= 0) bd.setNeutralButton("Delete", (x, w) -> confirmDelete("this destination", () -> { store.list("dests", Store.remove(store.list("dests"), idx)); store.put("dest", 0); showTab("setup"); }));
        bd.show();
    }
}
