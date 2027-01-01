package app.tidecast.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.opengl.*;
import android.view.*;
import android.widget.*;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * The opening: the moon rises out of the water and lights up as the sound arrives, then waves wash up the screen and uncover the app.
 * While only the logo shows, the next screen opens below it: its activity takes the opening over with carry, at the same moment of the clock.
 * It follows the clock, not Android's animators: their speed is a system setting, and the picture would leave the sound behind.
 */
@SuppressLint("ViewConstructor")
final class Splash extends FrameLayout {
    static final int FULL = 0, SILENT = 1, OFF = 2;
    private static final float HIT = 0.86f, HAND = 1.42f, GO = 1.5f, FADE = 0.3f, PATIENCE = 2f, LONGEST = 6f; // seconds
    private static boolean played; // once each time the app starts
    private static boolean handed; // the next screen shows the rest
    private static long from; // when it began, 0 before
    private static MediaPlayer sound;
    private static Splash shown;

    static boolean due(Context c) {
        boolean now = !played && App.prefs(c).getInt("opening", FULL) != OFF;
        played = true;
        return now;
    }
    interface Wait { boolean still(); }
    /** Goes on above this screen if the one before it handed the opening over. The waves cover the screen for as long as it still fetches what it shows first. Gone is called when it has left. */
    static boolean carry(Activity a, Wait wait, Runnable gone) {
        if (!handed) return false;
        handed = false;
        Splash s = new Splash(a, null, gone);
        s.wait = wait;
        s.waves.follow = true;
        a.addContentView(s, new LayoutParams(Ui.FILL, Ui.FILL));
        a.overridePendingTransition(0, 0);
        return true;
    }
    static boolean handing() { return handed; }
    static boolean on(Activity a) { return shown != null && shown.getContext() == a; }
    /** Any key skips it, and does nothing else. */
    static boolean eats(Activity a, KeyEvent e) {
        if (!on(a)) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) shown.skip();
        return true;
    }

    private final Runnable next, gone;
    private final View glow;
    private final Moon moon;
    private final TextView name;
    private final Waves waves;
    private boolean told, mine = true, leaving, over;
    private float left;
    private int bare; // frames since the logo went, behind the waves
    private Wait wait;
    boolean busy; // the lists are on their way, so the waves wait a little for the next screen

    /** Next is called once, when the next screen may open below; that screen calls carry. Gone is called when nothing is left of it. */
    Splash(Context c, Runnable next, Runnable gone) {
        super(c);
        this.next = next; this.gone = gone;
        told = next == null;
        shown = this;
        setBackgroundColor(0xFF000000);
        setClickable(true);
        addView(glow = new View(c), new LayoutParams(Ui.dp(c, 760), Ui.dp(c, 760), Gravity.CENTER));
        GradientDrawable g = new GradientDrawable();
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(Ui.dp(c, 380));
        g.setColors(new int[]{0x8CFF6B55, 0x40C2255C, 0x00C2255C});
        glow.setBackground(g);
        glow.setAlpha(0);
        LayoutParams mp = new LayoutParams(Ui.dp(c, 195), Ui.dp(c, 195), Gravity.CENTER);
        mp.bottomMargin = Ui.dp(c, 25);
        addView(moon = new Moon(c), mp);
        name = Ui.display(c, "Tidecast", 40);
        name.setTextColor(0xFFFFFFFF);
        name.setAlpha(0);
        LayoutParams np = new LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER);
        np.topMargin = Ui.dp(c, 75);
        addView(name, np);
        addView(waves = new Waves(c), new LayoutParams(Ui.FILL, Ui.FILL));
        if (next == null) { draw(time()); postOnAnimation(this::frame); return; }
        from = 0; handed = false;
        if (App.prefs(c).getInt("opening", FULL) == FULL) prepare(c.getApplicationContext());
        App.ui.postDelayed(this::start, 1500); // some devices do not report it
    }
    /** Starts once the TV has finished switching to the app, or the beginning would be missed. */
    void start() {
        if (from != 0 || !isAttachedToWindow()) return;
        if (sound != null) sound.start();
        from = System.nanoTime();
        postOnAnimation(this::frame);
    }
    private static void prepare(Context c) {
        try {
            MediaPlayer p = MediaPlayer.create(c, R.raw.opening, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(), AudioManager.AUDIO_SESSION_ID_GENERATE);
            if (p == null) return;
            sound = p;
            p.setOnCompletionListener(x -> quiet());
        } catch (RuntimeException ignored) { } // without sound then
    }
    static void quiet() { if (sound == null) return; MediaPlayer p = sound; sound = null; p.release(); }

    /** The next screen opens now and goes on with it; this one only holds the picture until then. */
    void hand() { if (!leaving) { mine = false; handed = true; } }
    boolean rolling() { return waves.go; }
    void skip() {
        start();
        quiet();
        if (!told) { told = true; next.run(); }
        handed = false; // what opens now opens as usual
        wait = null;
        if (!mine) return;
        if (waves.go) waves.speed = 3; else leave();
    }
    private void leave() { if (!leaving) { leaving = true; left = time(); } }
    /** Takes it away at once. */
    void drop() {
        if (over) return;
        over = true;
        if (shown == this) shown = null;
        ViewGroup in = (ViewGroup) getParent();
        if (in != null) in.removeView(this);
        if (gone != null) gone.run();
    }
    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); over = true; if (shown == this) shown = null; }

    private static float time() { return from == 0 ? 0 : (System.nanoTime() - from) / 1e9f; }
    private static float ease(float t, float a, float b) { float x = Math.max(0, Math.min(1, (t - a) / (b - a))); return 1 - (1 - x) * (1 - x) * (1 - x); }

    private void frame() {
        if (over || !isAttachedToWindow()) return;
        float t = time();
        if (!told && t >= HAND) { told = true; next.run(); if (over) return; }
        if (bare == 0) draw(t);
        if (leaving) {
            float f = (t - left) / FADE;
            setAlpha(Math.max(0, 1 - f));
            if (f >= 1) { drop(); return; }
        } else if (mine && !waves.go) {
            if (next != null && waves.ready && t >= (busy ? GO + PATIENCE : GO)) waves.go = true; // above a screen that just opened they start by themselves
            else if (t > GO + PATIENCE + 1 && (wait == null || t >= LONGEST || !wait.still())) leave(); // no graphics for the waves
        } else if (waves.done) { drop(); return; }
        else if (waves.full && bare++ == 0) { // nothing but waves on the screen: the logo goes, the app is next
            setBackground(null);
            glow.setVisibility(GONE); moon.setVisibility(GONE); name.setVisibility(GONE);
        } else if (bare > 2 && (wait == null || t >= LONGEST || !wait.still())) waves.clear = true;
        postOnAnimation(this::frame);
    }
    /** The logo has come to rest when the next screen is built: that holds everything up for a moment, which shows only while something moves. */
    private void draw(float t) {
        t = Math.min(t, HAND);
        float hit = ease(t, HIT, HAND);
        moon.set(t, ease(t, 0, HIT), hit);
        float s = 0.86f + 0.06f * ease(t, 0, HIT) + 0.08f * hit;
        moon.setScaleX(s); moon.setScaleY(s);
        glow.setAlpha(0.18f * ease(t, 0.1f, HIT) + 0.82f * hit * (1 - 0.35f * ease(t, HIT + 0.1f, HAND)));
        float gs = 0.6f + 0.4f * hit + 0.05f * t;
        glow.setScaleX(gs); glow.setScaleY(gs);
        float n = ease(t, HIT + 0.06f, HAND);
        name.setAlpha(n); name.setTranslationY(Ui.dp(getContext(), 14) * (1 - n));
    }

    /** The logo without its square: the moon above the water and broken up in it. Drawn 100 wide, like public/icon.svg. */
    private static final class Moon extends View {
        private static final float[][] LINES = {{55, 3.2f}, {64.5f, 4.4f}, {74, 5.6f}};
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), gap = new Paint(Paint.ANTI_ALIAS_FLAG), dim = new Paint();
        private final Path line = new Path();
        private float time, rise, hit;
        Moon(Context c) {
            super(c);
            fill.setShader(new LinearGradient(0, 17, 0, 83, 0xFFFFD0A0, 0xFFF0321F, Shader.TileMode.CLAMP));
            gap.setStyle(Paint.Style.STROKE);
            gap.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        }
        void set(float time, float rise, float hit) {
            if (this.time >= HAND) return; // at rest
            this.time = time; this.rise = rise; this.hit = hit;
            invalidate();
        }
        private float water(float x, float y) { return y - (3.4f + 1.5f * (1 - hit)) * (float) Math.sin((x - 10) * 0.0766f + (1 - ease(time, 0, HAND)) * 7); }
        private void line(float y) { line.rewind(); for (int x = 8; x <= 92; x += 3) if (x == 8) line.moveTo(x, water(x, y)); else line.lineTo(x, water(x, y)); }
        @Override protected void onDraw(Canvas c) {
            c.scale(getWidth() / 100f, getWidth() / 100f);
            dim.setAlpha(Math.round(255 * (0.62f + 0.38f * hit)));
            c.saveLayer(0, 0, 100, 100, dim);
            line(55); line.lineTo(92, 0); line.lineTo(8, 0); line.close();
            c.save(); c.clipPath(line); c.drawCircle(50, 50 + 46 * (1 - rise), 33, fill); c.restore(); // it comes up from behind the water
            line(55); line.lineTo(92, 100); line.lineTo(8, 100); line.close();
            fill.setAlpha(Math.round(255 * rise));
            c.save(); c.clipPath(line); c.drawCircle(50, 50, 33, fill); c.restore();
            fill.setAlpha(255);
            for (float[] l : LINES) { line(l[0]); gap.setStrokeWidth(l[1]); c.drawPath(line, gap); }
            c.restore();
        }
    }

    /**
     * The stripes of the logo as wide as the screen. They wash upwards, each its own way, and the lines between them close.
     * Drawn by the graphics chip from its own thread, so lists and pictures that load meanwhile do not hold them up. What is above and below them stays clear.
     */
    private static final class Waves extends GLSurfaceView implements GLSurfaceView.Renderer {
        private static final int COLUMNS = 96, HIGH = 720;
        private static final float[] GAP = {0, .23f, .46f, .70f, .94f, 1.18f, 1.42f}, DRIFT = {0, -4.2f, 1.2f, -3.6f, 1.8f, -4f, .8f};
        private static final String VERTEX = "attribute vec2 p;uniform float top[7],turn[7],f[7];uniform float high,small,k;varying highp vec4 a;varying highp vec4 b;"
                + "float e(int i){float n=float(i);return top[i]+high*sin(6.2832*f[i]*p.x+turn[i])+small*sin(11.938*p.x-1.7*n-k*(2.6+.5*n));}"
                + "void main(){a=vec4(e(0),e(1),e(2),e(3));b=vec4(e(4),e(5),e(6),p.y);gl_Position=vec4(p.x*2.-1.,1.-p.y*2.,0.,1.);}";
        private static final String FRAGMENT = "precision highp float;varying highp vec4 a;varying highp vec4 b;uniform vec3 c[6];uniform float gap[7];"
                + "float u(float e){return clamp((b.w-e)*" + HIGH + ".*.8+.5,0.,1.);}"
                + "vec3 w(vec3 o,float e,float g,vec3 n){return mix(mix(o,vec3(0.),g>.002?u(e-g):0.),n,u(e));}"
                + "void main(){vec3 o=w(c[0],a.y,gap[1],c[1]);o=w(o,a.z,gap[2],c[2]);o=w(o,a.w,gap[3],c[3]);o=w(o,b.x,gap[4],c[4]);o=w(o,b.y,gap[5],c[5]);"
                + "if(gap[6]>.002)o*=1.-u(b.z-gap[6]);float s=u(a.x)*(1.-u(b.z));gl_FragColor=vec4(o*s,s);}";
        private static final float[] COLOURS = new float[18];
        static {
            int[] c = {0xFFFFD0A0, 0xFFFFAC7A, 0xFFFF8954, 0xFFF75E37, 0xFFF0321F, 0xFFB41420};
            for (int i = 0; i < 18; i++) COLOURS[i] = (c[i / 3] >> 16 - i % 3 * 8 & 255) / 255f;
        }
        volatile boolean follow; // starts on time without the main thread, which is busy building a screen
        volatile boolean ready, go, full, clear, done; // full: they cover the screen, and wait there until it is clear behind them
        volatile float speed = 1;
        private final float[] top = new float[7], turn = new float[7], f = new float[7], gap = new float[7];
        private int program;
        private long last, since;
        private float k, at, pace;

        Waves(Context c) {
            super(c);
            setEGLContextClientVersion(2);
            setEGLConfigChooser(8, 8, 8, 8, 0, 0);
            getHolder().setFormat(PixelFormat.TRANSLUCENT);
            getHolder().setFixedSize(HIGH * 16 / 9, HIGH);
            setZOrderOnTop(true);
            setFocusable(false);
            setRenderer(this);
        }
        private static int shader(int type, String code) { int s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, code); GLES20.glCompileShader(s); return s; }
        private int at(String name) { return GLES20.glGetUniformLocation(program, name); }
        @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
            GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
            GLES20.glBindAttribLocation(program, 0, "p");
            GLES20.glLinkProgram(program);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) { android.util.Log.w("Tidecast", "Waves: " + GLES20.glGetProgramInfoLog(program)); return; }
            FloatBuffer p = ByteBuffer.allocateDirect((COLUMNS + 1) * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
            for (int i = 0; i <= COLUMNS; i++) { float x = i / (float) COLUMNS; p.put(x).put(0).put(x).put(1); }
            p.position(0);
            GLES20.glUseProgram(program);
            int[] kept = new int[1]; // in the graphics memory: the chip reads it in every frame, and p may be gone by then
            GLES20.glGenBuffers(1, kept, 0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, kept[0]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, (COLUMNS + 1) * 16, p, GLES20.GL_STATIC_DRAW);
            GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0);
            GLES20.glEnableVertexAttribArray(0);
            GLES20.glUniform3fv(at("c"), 6, COLOURS, 0);
            ready = true;
            since = System.nanoTime();
        }
        @Override public void onSurfaceChanged(GL10 g, int w, int h) { GLES20.glViewport(0, 0, w, h); }
        @Override public void onDrawFrame(GL10 g) {
            GLES20.glClearColor(0, 0, 0, 0);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            long now = System.nanoTime();
            if (follow && ready && now - since > 100_000_000L && time() >= GO) go = true;
            if (!ready || !go || done) return;
            float step = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
            if (last == 0) at = 1.08f; // just below the screen
            last = now;
            k += step;
            boolean wait = full && !clear;
            pace += ((wait ? 0 : 2 * speed) - pace) * Math.min(1, step * (wait ? 25 : 6));
            at -= pace * step;
            float q = Math.max(0, Math.min(1, (k - 0.10f) / 0.70f));
            q = q * q * (3 - 2 * q);
            float high = 0.044f + 0.014f * q, small = 0.020f * q, reach = high + small + 0.016f * q;
            for (int i = 0; i < 7; i++) {
                int odd = i & 1;
                top[i] = at + GAP[i] * (0.80f + 0.20f * q) + 0.016f * q * (float) Math.sin(k * 3.2f + 1.1f * i);
                turn[i] = 0.6f + 2.2f * k + DRIFT[i] * k * k / (k + 0.35f) + 0.5f * q * i;
                f[i] = 1.05f - 0.10f * q - 0.22f * q * odd;
                gap[i] = (0.040f + 0.004f * i) * (1 - q);
            }
            if (at + reach < -0.01f) full = true;
            if (top[6] + reach < 0) done = true;
            GLES20.glUniform1fv(at("top"), 7, top, 0);
            GLES20.glUniform1fv(at("turn"), 7, turn, 0);
            GLES20.glUniform1fv(at("f"), 7, f, 0);
            GLES20.glUniform1fv(at("gap"), 7, gap, 0);
            GLES20.glUniform1f(at("high"), high);
            GLES20.glUniform1f(at("small"), small);
            GLES20.glUniform1f(at("k"), k);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, (COLUMNS + 1) * 2);
        }
    }
}
