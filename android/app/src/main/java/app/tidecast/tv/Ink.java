package app.tidecast.tv;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.annotation.NonNull;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Makes channel logos readable on a dark ground: their black parts turn white, and dark blue turns light blue. Only parts
 * that lie directly on the ground change, so a black number on a yellow disc stays as it is.
 */
final class Ink extends BitmapTransformation {
    private static final byte[] ID = "tidecast.ink.1".getBytes(StandardCharsets.UTF_8);
    @Override public void updateDiskCacheKey(@NonNull MessageDigest d) { d.update(ID); }
    @Override public boolean equals(Object o) { return o instanceof Ink; }
    @Override public int hashCode() { return 0x71DE; }
    @Override protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap in, int w, int h) { return light(in); }

    private static final byte CLEAR = 0, DARK = 1, LIGHT = 2, OTHER = 3, SEEN = 4;

    /** The same picture when there is nothing to change. */
    static Bitmap light(Bitmap in) {
        if (!in.hasAlpha()) return in;
        int w = in.getWidth(), h = in.getHeight(), n = w * h, dark = 0;
        int[] px = new int[n];
        in.getPixels(px, 0, w, 0, 0, w, h);
        byte[] kind = new byte[n];
        int left = w, top = h, right = -1, bottom = -1; // what is drawn on
        for (int i = 0; i < n; i++) {
            int p = px[i], a = p >>> 24;
            if (a < 24) continue;
            int r = Color.red(p), g = Color.green(p), b = Color.blue(p), sum = 30 * r + 59 * g + 11 * b;
            if (sum < 6000 && Math.max(r, Math.max(g, b)) < 130) { kind[i] = DARK; dark++; } else kind[i] = sum > 15000 ? LIGHT : OTHER;
            int x = i % w, y = i / w;
            left = Math.min(left, x); right = Math.max(right, x); top = Math.min(top, y); bottom = y;
        }
        if (dark == 0) return in;
        int[] part = new int[dark];
        boolean changed = false;
        for (int s = 0; s < n; s++) {
            if (kind[s] != DARK) continue;
            int size = 0, clear = 0, light = 0, other = 0, x0 = w, x1 = 0, y0 = h, y1 = 0;
            part[size++] = s; kind[s] = SEEN;
            for (int k = 0; k < size; k++) { // all that hangs together, and what lies around it
                int i = part[k], x = i % w, y = i / w;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), ny = y + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) { clear++; continue; }
                    int j = ny * w + nx;
                    if (kind[j] == DARK) { kind[j] = SEEN; part[size++] = j; }
                    else if (kind[j] == CLEAR) clear++; else if (kind[j] == LIGHT) light++; else if (kind[j] == OTHER) other++;
                }
            }
            float around = Math.max(1, clear + light + other);
            if (clear / around < 0.3f || light / around > 0.25f) continue; // on a shape, or with a light edge: readable already
            float box = (float) (x1 - x0 + 1) * (y1 - y0 + 1), whole = (float) (right - left + 1) * (bottom - top + 1);
            if (light + other > 0 && box > whole * 0.5f && size > box * 0.55f) continue; // a plate with the name on it
            for (int k = 0; k < size; k++) px[part[k]] = turn(px[part[k]]);
            changed = true;
        }
        if (!changed) return in;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }
    /** As light as it was dark, in the same colour. */
    private static int turn(int p) {
        int r = Color.red(p), g = Color.green(p), b = Color.blue(p), up = 255 - Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        return Color.argb(p >>> 24, Math.min(255, r + up), Math.min(255, g + up), Math.min(255, b + up));
    }
}
