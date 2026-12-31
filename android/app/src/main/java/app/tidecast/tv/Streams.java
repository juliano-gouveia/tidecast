package app.tidecast.tv;

import android.content.Context;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.*;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import java.util.Locale;

/** Opens streams, for the player and for the live picture behind the menus. */
@OptIn(markerClass = UnstableApi.class)
final class Streams {
    /** A channel that already plays behind the menus. The player takes it over, so it opens at once and the provider sees one connection. */
    static final class Live {
        final ExoPlayer player; final Item item; final int source;
        Live(ExoPlayer player, Item item, int source) { this.player = player; this.item = item; this.source = source; }
    }
    static Live ready;
    static Live take(Item i) {
        Live l = ready;
        ready = null;
        if (l == null || i != null && l.item == i) return l;
        l.player.release();
        return null;
    }

    static ExoPlayer player(Context c, boolean live) {
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(c.getApplicationContext()).setEnableDecoderFallback(true);
        // Live starts on little video; after a stall it waits for more, so weak connections settle.
        DefaultLoadControl load = live
                ? new DefaultLoadControl.Builder().setBufferDurationsMs(15000, 50000, 1500, 3000).build()
                : new DefaultLoadControl.Builder().setBufferDurationsMs(30000, 60000, 2500, 5000).build();
        return new ExoPlayer.Builder(c.getApplicationContext(), renderers).setLoadControl(load).build();
    }
    static AudioAttributes sound() { return new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(); }
    static boolean hls(String url) { return url.split("[?#]")[0].toLowerCase(Locale.ROOT).endsWith(".m3u8"); }

    static MediaSource open(String url, @NonNull LoadErrorHandlingPolicy patience) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(Provider.UA)
                .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(12000).setReadTimeoutMs(12000);
        MediaItem m = MediaItem.fromUri(Uri.parse(url));
        if (hls(url)) return new HlsMediaSource.Factory(http).setLoadErrorHandlingPolicy(patience).setAllowChunklessPreparation(true).createMediaSource(m);
        DefaultExtractorsFactory ex = new DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES | DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS);
        return new ProgressiveMediaSource.Factory(http, ex).setLoadErrorHandlingPolicy(patience).createMediaSource(m);
    }
}
