package app.tidecast.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.*;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.ui.PlayerView;
import java.util.*;

/** Full screen player. Live: Up/Down change channel, OK shows what is on. */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerActivity extends Activity {
    private ExoPlayer player;
    private PlayerView view;
    private LinearLayout banner;
    private TextView name, now, next, status;
    private ImageView logo;
    private View bar, track;
    private Item item;
    private List<String> sources;
    private int source, retries, tune, seen;
    private boolean live;
    private volatile boolean played; // also read by the loading thread
    private long startAt;
    private String missing = "";
    private final ArrayDeque<Long> spare = new ArrayDeque<>();
    private final Runnable hide = () -> banner.setVisibility(View.GONE);
    private final Runnable retry = this::load;
    private final Runnable tick = this::tick;

    /** Plays App.queue from App.index, starting at a time in milliseconds. */
    static void start(Context c, long at) { c.startActivity(new Intent(c, PlayerActivity.class).putExtra("at", at)); }

    @Override protected void onCreate(Bundle b) {
        Ui.dress(this);
        super.onCreate(b);
        if (App.library == null || App.index >= App.queue.size()) { finish(); return; }
        item = App.queue.get(App.index);
        live = item.live();
        startAt = b != null ? b.getLong("at") : getIntent().getLongExtra("at", 0);
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(0xFF000000);
        view = new PlayerView(this);
        view.setUseController(!live);
        view.setShowNextButton(false); view.setShowPreviousButton(false);
        view.setKeepScreenOn(true);
        page.addView(view);
        status = Ui.text(this, "", 20, Ui.WHITE);
        status.setGravity(Gravity.CENTER);
        page.addView(status, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        View time = view.findViewById(androidx.media3.ui.R.id.exo_progress);
        if (time instanceof androidx.media3.ui.DefaultTimeBar) {
            ((androidx.media3.ui.DefaultTimeBar) time).setPlayedColor(Ui.ACCENT);
            ((androidx.media3.ui.DefaultTimeBar) time).setScrubberColor(Ui.WHITE);
        }
        if (!live) controls(time);
        banner = Ui.box(this, LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        if (live) banner.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xF2000000, 0xB3000000, 0}));
        int p = Ui.dp(this, 56);
        banner.setPadding(p, Ui.dp(this, 70), p, Ui.dp(this, live ? 32 : 112));
        logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lpr = Ui.lp(Ui.dp(this, 120), Ui.dp(this, 80), 0);
        lpr.rightMargin = Ui.dp(this, 28);
        banner.addView(logo, lpr);
        LinearLayout words = Ui.box(this, LinearLayout.VERTICAL);
        words.addView(name = Ui.display(this, "", 34));
        name.setTextColor(0xFFFFFFFF); Ui.oneLine(name);
        words.addView(now = Ui.text(this, "", 17, 0xFFFFFFFF));
        FrameLayout line = new FrameLayout(this);
        line.addView(track = new View(this), new FrameLayout.LayoutParams(Ui.dp(this, 360), Ui.FILL));
        track.setBackground(new android.graphics.drawable.ColorDrawable(0x55FFFFFF));
        line.addView(bar = new View(this), new FrameLayout.LayoutParams(0, Ui.FILL));
        bar.setBackground(new android.graphics.drawable.ColorDrawable(Ui.ACCENT));
        LinearLayout.LayoutParams tp = Ui.lp(Ui.WRAP, Ui.dp(this, 3), 0);
        tp.topMargin = tp.bottomMargin = Ui.dp(this, 7);
        words.addView(line, tp);
        words.addView(next = Ui.text(this, "", 15, 0xFFCCCCCC));
        banner.addView(words, Ui.lp(0, Ui.WRAP, 1));
        page.addView(banner, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.BOTTOM));
        setContentView(page);
    }

    /** The player's own buttons, set out like the rest: the name and the time low on the left, over a fade. */
    private void controls(View time) {
        View shade = view.findViewById(androidx.media3.ui.R.id.exo_controls_background), foot = view.findViewById(androidx.media3.ui.R.id.exo_bottom_bar);
        if (shade != null) shade.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x59000000, 0x26000000}));
        int side = Ui.dp(this, 56);
        if (foot != null) { foot.setBackground(null); foot.setPadding(side - Ui.dp(this, 10), 0, side - Ui.dp(this, 10), 0); }
        if (time != null && time.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) { ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) time.getLayoutParams(); m.leftMargin = m.rightMargin = side - Ui.dp(this, 8); time.setLayoutParams(m); }
        view.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) v -> { if (banner != null) banner.setVisibility(v); });
    }

    @Override protected void onStart() {
        super.onStart();
        if (item == null) return;
        Streams.Live on = Streams.take(live ? item : null);
        player = on != null ? on.player : Streams.player(this, live);
        player.setVolume(1);
        player.setAudioAttributes(Streams.sound(), true);
        view.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_READY) { played = true; status.setText(missing); }
                else if (s == Player.STATE_BUFFERING) { spare.clear(); status.setText(played ? "" : "Connecting…"); }
                else if (s == Player.STATE_ENDED) ended();
            }
            /** Without this, a format the device cannot decode would just be a black or silent screen. */
            @Override public void onTracksChanged(@NonNull Tracks t) {
                boolean noPicture = t.containsType(C.TRACK_TYPE_VIDEO) && !t.isTypeSupported(C.TRACK_TYPE_VIDEO, true);
                boolean noSound = t.containsType(C.TRACK_TYPE_AUDIO) && !t.isTypeSupported(C.TRACK_TYPE_AUDIO, true);
                missing = noPicture ? "This device cannot decode this picture format." : noSound ? "No sound: this device cannot decode this audio format." : "";
                if (played) status.setText(missing);
            }
            @Override public void onPlayerError(@NonNull PlaybackException e) { failed(e); }
        });
        if (on == null) play(item);
        else { // it is already running
            sources = App.library.sources(item);
            source = on.source; retries = 0; seen = 0; tune++;
            played = true;
            showBanner();
        }
        App.ui.postDelayed(tick, 500);
    }
    @Override protected void onStop() {
        super.onStop();
        if (player == null) return;
        remember();
        App.ui.removeCallbacks(tick); App.ui.removeCallbacks(retry); App.ui.removeCallbacks(hide);
        tune++;
        player.release(); // also closes the provider connection
        player = null;
    }
    @Override protected void onSaveInstanceState(@NonNull Bundle b) { super.onSaveInstanceState(b); b.putLong("at", startAt); }

    private void play(Item i) {
        item = i; source = 0; retries = 0; seen = 0;
        sources = App.library.sources(i);
        tune++;
        showBanner();
        load();
    }

    private void load() {
        if (player == null) return;
        App.ui.removeCallbacks(retry);
        played = false; missing = ""; spare.clear();
        player.setPlaybackSpeed(1f);
        String url = sources.get(source);
        MediaSource s = Streams.open(url, patience);
        if (startAt > 0 && !live) player.setMediaSource(s, startAt); else player.setMediaSource(s);
        player.prepare();
        player.setPlayWhenReady(true);
    }
    /** A clear "no" from the provider (404, 403...) before anything played is final, so do not wait on it. */
    private final DefaultLoadErrorHandlingPolicy patience = new DefaultLoadErrorHandlingPolicy() {
        @Override public long getRetryDelayMsFor(@NonNull LoadErrorInfo info) {
            return !played && refusal(info.exception) != 0 ? C.TIME_UNSET : super.getRetryDelayMsFor(info);
        }
    };
    private static int refusal(Throwable t) {
        for (; t != null; t = t.getCause())
            if (t instanceof HttpDataSource.InvalidResponseCodeException) {
                int code = ((HttpDataSource.InvalidResponseCodeException) t).responseCode;
                return code >= 400 && code < 500 ? code : 0;
            }
        return 0;
    }

    private void failed(PlaybackException e) {
        if (!live) {
            long at = player.getCurrentPosition();
            if (at > 0) startAt = at;
            if (played && retries++ < 2) { status.setText("Reconnecting…"); App.ui.postDelayed(retry, 1500); return; }
        } else {
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && retries++ < 5) { load(); return; }
            if (!played && source + 1 < sources.size()) { source++; load(); return; }
            if ((played || refusal(e) == 0) && retries++ < 3) { if (!played) source = 0; status.setText("Reconnecting…"); App.ui.postDelayed(retry, 1500); return; }
        }
        status.setText(reason(e) + (live ? "\nUp or Down tries another channel. OK tries again." : "\nPress Back to return."));
        showBanner();
    }
    private static String reason(PlaybackException e) {
        for (Throwable t = e; t != null; t = t.getCause())
            if (t instanceof HttpDataSource.InvalidResponseCodeException) return "The provider answered with error " + ((HttpDataSource.InvalidResponseCodeException) t).responseCode + ".";
        if (e.errorCode >= 4000 && e.errorCode < 5000) return "This Fire TV cannot decode this format.";
        if (e.errorCode >= 3000 && e.errorCode < 4000) return "This stream's format was not recognised.";
        return "The provider is not responding.";
    }
    private void ended() {
        if (live) { if (retries++ < 5) App.ui.postDelayed(retry, 1000); else status.setText("The channel stopped. OK tries again."); return; }
        App.savePosition(this, item, 0, 0);
        keep(true);
        startAt = 0;
        if (App.who.next && App.index + 1 < App.queue.size()) play(App.queue.get(++App.index)); else finish();
    }

    /** Providers send old video first. Playing slightly fast works that off until close to live. */
    private void tick() {
        if (player == null) return;
        App.ui.postDelayed(tick, 500);
        // Ten seconds counts as watching, so flicking past channels does not fill the history.
        if (player.isPlaying() && ++seen == 20) App.watched(this, item.kind.equals(Item.EPISODE) && App.series != null ? App.series : item);
        if (!live) { if (player.isPlaying() && player.getCurrentPosition() / 500 % 20 == 0) remember(); return; }
        if (!player.isPlaying()) { spare.clear(); return; }
        if (Streams.hls(sources.get(source)) || !App.who.catchUp) return; // ExoPlayer manages the delay of HLS itself
        spare.add(player.getTotalBufferedDuration());
        if (spare.size() > 8) spare.poll();
        if (spare.size() < 8) return;
        long low = Collections.min(spare);
        float speed = player.getPlaybackParameters().speed;
        if (low > 4000 && speed == 1f) player.setPlaybackSpeed(1.08f);
        else if (low < 2500 && speed != 1f) player.setPlaybackSpeed(1f);
    }
    private void remember() {
        if (live || player == null || !played) return;
        long at = player.getCurrentPosition(), len = player.getDuration();
        startAt = at;
        boolean over = len > 0 && at > len * 0.95;
        App.savePosition(this, item, at < 10000 || over ? 0 : at, len);
        keep(over);
    }
    /** A series goes on with this episode, or with the one after it. */
    private void keep(boolean over) {
        if (App.series == null || !item.kind.equals(Item.EPISODE)) return;
        int at = App.queue.indexOf(item);
        App.saveEpisode(this, App.series, over && at >= 0 && at + 1 < App.queue.size() ? App.queue.get(at + 1) : item);
    }

    private void showBanner() {
        name.setText(item.kind.equals(Item.EPISODE) ? item.show + ", season " + item.season + ": " + item.name : Names.title(item));
        now.setText(""); next.setText("");
        for (View v : new View[]{now, next, logo}) v.setVisibility(live ? View.VISIBLE : View.GONE);
        track.setVisibility(View.INVISIBLE); bar.setVisibility(View.INVISIBLE);
        if (live && Art.usable(item.logo)) com.bumptech.glide.Glide.with(this).load(Art.sized(item.logo, "w342")).transform(new Ink()).into(logo);
        else { com.bumptech.glide.Glide.with(this).clear(logo); logo.setVisibility(View.GONE); }
        banner.setVisibility(View.VISIBLE);
        App.ui.removeCallbacks(hide);
        if (!live) { view.showController(); return; } // both come and go together
        App.ui.postDelayed(hide, 6000);
        int id = tune;
        Item i = item;
        Library p = App.library;
        App.run(() -> p.guide(i), (shows, error) -> {
            if (id != tune || isDestroyed()) return;
            if (error != null || shows.isEmpty()) { now.setText("No programme guide for this channel."); return; }
            java.text.DateFormat f = DateFormat.getTimeFormat(this);
            int k = 0;
            if (shows.get(0).start <= System.currentTimeMillis()) { Provider.Show s = shows.get(k++); 
                now.setText(s.title + "   until " + f.format(new Date(s.stop)));
                track.setVisibility(View.VISIBLE); bar.setVisibility(View.VISIBLE);
                bar.getLayoutParams().width = Math.round(Ui.dp(this, 360) * Math.min(1f, (float) (System.currentTimeMillis() - s.start) / Math.max(1, s.stop - s.start)));
                bar.requestLayout();
            }
            if (k < shows.size()) next.setText("Next: " + shows.get(k).title + "   " + f.format(new Date(shows.get(k).start)));
        });
    }

    /** Down is the next channel in the list, Up the one before. Past either end it goes round. */
    private void step(int by) {
        int n = App.queue.size();
        App.index = (App.index + by + n) % n;
        play(App.queue.get(App.index));
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (live && item != null) {
            int by = k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_CHANNEL_UP ? 1 : k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_CHANNEL_DOWN ? -1 : 0;
            boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER;
            boolean pause = k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE;
            if (by != 0 || ok || pause || k == KeyEvent.KEYCODE_MENU) {
                if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0 || player == null) return true;
                if (by != 0) step(by);
                else if (ok) {
                    if (player.getPlaybackState() == Player.STATE_IDLE) play(item);
                    else if (banner.getVisibility() == View.VISIBLE) hide.run(); else showBanner();
                } else if (pause) {
                    // Resuming reconnects, which returns to live.
                    if (player.getPlayWhenReady() && k != KeyEvent.KEYCODE_MEDIA_PLAY) { player.stop(); player.setPlayWhenReady(false); status.setText("Paused"); }
                    else if (!player.getPlayWhenReady()) play(item);
                } else Toast.makeText(this, App.toggleFavourite(this, item) ? "Added to My List" : "Removed from My List", Toast.LENGTH_SHORT).show();
                return true;
            }
        } else if (!live && view != null && k != KeyEvent.KEYCODE_BACK && view.dispatchKeyEvent(e)) return true;
        return super.dispatchKeyEvent(e);
    }
}
