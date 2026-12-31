package app.tidecast.tv;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Pictures, sized for where they are shown so that a small device stays quick. */
final class Art {
    static boolean usable(String url) { return url != null && url.regionMatches(true, 0, "http", 0, 4); }

    /** Many providers link to the film database, whose addresses say which size to send. */
    static String sized(String url, String size) { return url.replaceFirst("(image\\.tmdb\\.org/t/p/)[^/]+/", "$1" + size + "/"); }

    interface Shown { void shown(boolean ok); }
    static RequestListener<Drawable> then(Shown s) {
        return new RequestListener<Drawable>() {
            @Override public boolean onLoadFailed(@Nullable GlideException e, Object m, @NonNull Target<Drawable> t, boolean first) { s.shown(false); return false; }
            @Override public boolean onResourceReady(@NonNull Drawable d, @NonNull Object m, Target<Drawable> t, @NonNull DataSource f, boolean first) { s.shown(true); return false; }
        };
    }

    static final int WIDE = 0, POSTER = 1, LOGO = 2;
    /** Loads a picture that fills the screen, already faded where words and rows lie over it. */
    static void behind(Context c, String url, int mode, ImageView into, Shown done) {
        Glide.with(c).load(sized(url, mode == WIDE ? "w1280" : "w500")).override(1280, 720).transform(new Shade(mode)).listener(then(done)).into(into);
    }

    /** Draws the fades into the picture once, instead of over it on every frame. A poster stands full height on the right and melts into its own colours. */
    static final class Shade extends BitmapTransformation {
        private final int mode, bg = Ui.BG;
        Shade(int mode) { this.mode = mode; }
        private String id() { return "tidecast.shade.3|" + mode + "|" + bg; }
        @Override public void updateDiskCacheKey(@NonNull MessageDigest d) { d.update(id().getBytes(StandardCharsets.UTF_8)); }
        @Override public boolean equals(Object o) { return o instanceof Shade && ((Shade) o).id().equals(id()); }
        @Override public int hashCode() { return id().hashCode(); }

        @Override protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap in, int w, int h) {
            Bitmap out = pool.get(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            c.drawColor(bg);
            if (mode == WIDE) c.drawBitmap(in, cover(in, w, h), new RectF(0, 0, w, h), p);
            else {
                Bitmap soft = soften(in, w, h);
                p.setAlpha(mode == LOGO ? 110 : 170);
                c.drawBitmap(soft, null, new RectF(0, 0, w, h), p);
                p.setAlpha(255);
                soft.recycle();
                if (mode == POSTER) {
                    float wide = Math.min(w * 0.5f, (float) h * in.getWidth() / in.getHeight());
                    RectF box = new RectF(w - wide, 0, w, h);
                    int layer = c.saveLayer(box, null);
                    c.drawBitmap(in, cover(in, Math.round(wide), h), box, p);
                    Paint edge = new Paint();
                    edge.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
                    edge.setShader(new LinearGradient(box.left, 0, box.left + wide * 0.55f, 0, 0, 0xFF000000, Shader.TileMode.CLAMP));
                    c.drawRect(box, edge);
                    c.restoreToCount(layer);
                } else {
                    float k = Math.min(w * 0.3f / in.getWidth(), h * 0.3f / in.getHeight()), iw = in.getWidth() * k, ih = in.getHeight() * k, x = w * 0.76f, y = h * 0.3f;
                    c.drawBitmap(in, null, new RectF(x - iw / 2, y - ih / 2, x + iw / 2, y + ih / 2), p);
                }
            }
            fade(c, w, h, 0, 0, w * 0.62f, 0, 0xD8, 0);
            fade(c, w, h, 0, h * 0.36f, 0, h * 0.94f, 0, 0xF2);
            c.setBitmap(null);
            return out;
        }
        private void fade(Canvas c, int w, int h, float x0, float y0, float x1, float y1, int from, int to) {
            Paint p = new Paint(Paint.DITHER_FLAG);
            int mid = (from * 6 + to * 4) / 10;
            p.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{Ui.alpha(bg, from), Ui.alpha(bg, mid), Ui.alpha(bg, to)}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
        }
        /** Shrinking and growing again blurs it. */
        static Bitmap soften(Bitmap in, int w, int h) {
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
            Bitmap soft = in;
            for (int s : new int[]{96, 24, 8, 24, 96}) {
                Bitmap next = Bitmap.createBitmap(s, Math.max(1, s * h / w), Bitmap.Config.ARGB_8888);
                new Canvas(next).drawBitmap(soft, cover(soft, w, h), new RectF(0, 0, next.getWidth(), next.getHeight()), p);
                if (soft != in) soft.recycle();
                soft = next;
            }
            return soft;
        }
        /** The middle part of the picture that has the wanted shape. */
        private static Rect cover(Bitmap b, int w, int h) {
            int bw = b.getWidth(), bh = b.getHeight(), cw = Math.min(bw, Math.max(1, bh * w / h)), ch = Math.min(bh, Math.max(1, bw * h / w));
            int x = (bw - cw) / 2, y = (bh - ch) / 3; // faces are mostly above the middle
            return new Rect(x, y, x + cw, y + ch);
        }
    }
}
