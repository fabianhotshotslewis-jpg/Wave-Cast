package com.fabianlewis.wavecast;

import android.graphics.Bitmap;
import android.graphics.Matrix;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finds the person in the small copies of the camera picture (Google ML Kit, on the phone, no internet).
 * The copies come straight from the picture's memory, which can be upside down compared with how
 * people stand; the first few frames are tried both ways and the way that finds a person best is kept.
 */
public class PersonFinder implements VirtualSetFilter.Frames {
    private final VirtualSetFilter filter;
    private final Segmenter seg;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private int tries = 0;
    private float scoreAsIs = 0, scoreFlipped = 0;
    private Boolean flip = null;   // decided after the first frames

    public PersonFinder(VirtualSetFilter f) {
        filter = f;
        seg = Segmentation.getClient(new SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.STREAM_MODE).build());
    }

    /** Start the orientation check again (e.g. after the camera was switched). */
    public void recheck() { tries = 0; scoreAsIs = 0; scoreFlipped = 0; flip = null; }

    public void close() { try { seg.close(); } catch (Exception ignored) { } work.shutdown(); }

    @Override
    public void onSmallFrame(ByteBuffer rgba, int w, int h) {
        work.execute(() -> {
            try {
                Bitmap raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                raw.copyPixelsFromBuffer(rgba);
                final boolean useFlip = flip != null ? flip : (tries % 2 == 1);
                Bitmap in = raw;
                if (useFlip) {
                    Matrix m = new Matrix();
                    m.preScale(1, -1);
                    in = Bitmap.createBitmap(raw, 0, 0, w, h, m, false);
                }
                SegmentationMask mask = com.google.android.gms.tasks.Tasks.await(seg.process(InputImage.fromBitmap(in, 0)));
                int mw = mask.getWidth(), mh = mask.getHeight();
                ByteBuffer buf = mask.getBuffer();
                buf.order(ByteOrder.nativeOrder());
                buf.rewind();
                byte[] out = new byte[mw * mh];
                int sure = 0;
                for (int y = 0; y < mh; y++) {
                    int row = useFlip ? (mh - 1 - y) : y;   // back to the picture's own row order
                    for (int x = 0; x < mw; x++) {
                        float c = buf.getFloat();
                        if (c > 0.8f) sure++;
                        out[row * mw + x] = (byte) Math.max(0, Math.min(255, Math.round(c * 255f)));
                    }
                }
                if (flip == null) {
                    float score = sure / (float) (mw * mh);
                    if (useFlip) scoreFlipped += score; else scoreAsIs += score;
                    tries++;
                    if (tries >= 6) flip = scoreFlipped > scoreAsIs;
                }
                filter.setMask(out, mw, mh);
            } catch (Exception e) {
                filter.done();
            }
        });
    }
}
