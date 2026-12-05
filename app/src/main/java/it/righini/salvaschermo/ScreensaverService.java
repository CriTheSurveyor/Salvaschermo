package it.righini.salvaschermo;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.Looper;
import android.util.TypedValue;
import android.view.animation.LinearInterpolator;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.TextClock;

import java.util.Random;

/**
 * Salvaschermo che gira sopra qualsiasi app (es. Shopify POS) senza bloccare il tablet.
 *
 * Rileva attività tramite:
 *  - tocchi ovunque sullo schermo (finestra 1x1 con FLAG_WATCH_OUTSIDE_TOUCH)
 *  - eventi di accessibilità (click, scroll, testo digitato...)
 *  - tasti fisici / scanner HID (onKeyEvent)
 *  - collegamento/ricollegamento di dispositivi di input (scanner BT, mouse, tastiera)
 *
 * Il salvaschermo si chiude a: tocco, movimento mouse, tasto, riconnessione scanner.
 */
public class ScreensaverService extends AccessibilityService
        implements InputManager.InputDeviceListener {

    static final String PREFS = "settings";
    static final String KEY_TIMEOUT_SEC = "timeout_sec";
    static final String KEY_DIM = "dim";
    static final String KEY_KEEP_ON = "keep_on";
    static final String KEY_MOVE_SEC = "move_sec";
    static final int DEFAULT_MOVE_SEC = 30;
    static final int DEFAULT_TIMEOUT_SEC = 120;

    /** Riferimento per i pulsanti "Prova ora" / "Applica" della schermata impostazioni. */
    static ScreensaverService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private WindowManager wm;
    private InputManager inputManager;
    private SharedPreferences prefs;

    private View watcher;           // finestra 1x1 invisibile che "sente" i tocchi
    private FrameLayout saver;      // schermo nero
    private TextClock clock;
    private View movable;       // orologio + scritta, si sposta insieme
    private boolean showing = false;
    private PowerManager.WakeLock wakeLock;

    private final Runnable idleRunnable = this::showSaver;

    /** Durata di ogni spostamento dell'orologio: lento e continuo, così nessun pixel resta acceso fisso. */
    private long driftMs() {
        return Math.max(5, prefs.getInt(KEY_MOVE_SEC, DEFAULT_MOVE_SEC)) * 1000L;
    }

    private final Runnable moveClock = new Runnable() {
        @Override
        public void run() {
            if (!showing || saver == null || movable == null) return;
            int w = saver.getWidth() - movable.getWidth();
            int h = saver.getHeight() - movable.getHeight();
            if (w > 0 && h > 0) {
                movable.animate().cancel();
                movable.animate()
                        .x(random.nextInt(w))
                        .y(random.nextInt(h))
                        .setDuration(driftMs())
                        .setInterpolator(new LinearInterpolator())
                        .start();
                handler.postDelayed(this, driftMs());
            } else {
                handler.postDelayed(this, 500); // layout non ancora pronto
            }
        }
    };

    // ---------------------------------------------------------------- ciclo di vita

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        inputManager = (InputManager) getSystemService(INPUT_SERVICE);
        inputManager.registerInputDeviceListener(this, handler);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP, "salvaschermo:scan");
        wakeLock.setReferenceCounted(false);
        addWatcher();
        resetIdle();
    }

    @Override
    public void onDestroy() {
        instance = null;
        handler.removeCallbacksAndMessages(null);
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        removeSaver();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (watcher != null) {
            try { wm.removeView(watcher); } catch (Exception ignored) { }
            watcher = null;
        }
        super.onDestroy();
    }

    @Override
    public void onInterrupt() { }

    // ---------------------------------------------------------------- rilevamento attività

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!showing) resetIdle();
    }

    /** Tasti fisici e scanner barcode (che si presentano come tastiera HID). */
    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        wake();
        return false; // non consumare il tasto: il codice scansionato arriva comunque a Shopify POS
    }

    @Override
    public void onInputDeviceAdded(int deviceId) { wake(); }

    @Override
    public void onInputDeviceChanged(int deviceId) { wake(); }

    @Override
    public void onInputDeviceRemoved(int deviceId) { }

    /**
     * Risveglio da scansione/tasto/dispositivo: riaccende il display anche se si fosse spento
     * (con "schermo sempre acceso" disattivato) e chiude il salvaschermo.
     */
    private void wake() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (wakeLock != null && pm != null && !pm.isInteractive()) {
            wakeLock.acquire(5_000);
        }
        if (showing) hideSaver(); else resetIdle();
    }

    private void resetIdle() {
        handler.removeCallbacks(idleRunnable);
        int sec = prefs.getInt(KEY_TIMEOUT_SEC, DEFAULT_TIMEOUT_SEC);
        if (sec < 5) sec = 5;
        handler.postDelayed(idleRunnable, sec * 1000L);
    }

    // ---------------------------------------------------------------- finestra "sentinella"

    private void addWatcher() {
        if (watcher != null) {
            try { wm.removeView(watcher); } catch (Exception ignored) { }
        }
        watcher = new View(this);
        watcher.setOnTouchListener((v, e) -> {
            if (!showing) resetIdle();
            return false;
        });

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        if (prefs.getBoolean(KEY_KEEP_ON, true)) {
            flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        wm.addView(watcher, lp);
    }

    // ---------------------------------------------------------------- salvaschermo

    void showSaver() {
        if (showing || wm == null) return;
        handler.removeCallbacks(idleRunnable);

        saver = new FrameLayout(this);
        saver.setBackgroundColor(Color.BLACK);

        clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm");
        clock.setFormat12Hour("HH:mm");
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 48);
        clock.setTextColor(Color.rgb(130, 130, 130));
        android.widget.TextView hint = new android.widget.TextView(this);
        hint.setText("Schermo attivo · tocca per riprendere");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setTextColor(Color.rgb(90, 90, 90));
        hint.setGravity(Gravity.CENTER);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(clock);
        box.addView(hint);
        movable = box;
        saver.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        // Qualsiasi tocco: chiude e viene "mangiato", così non preme per sbaglio un tasto del POS.
        saver.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) hideSaver();
            return true;
        });
        // Movimento mouse / rotellina.
        saver.setOnHoverListener((v, e) -> { hideSaver(); return true; });
        saver.setOnGenericMotionListener((v, e) -> { hideSaver(); return true; });

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (prefs.getBoolean(KEY_KEEP_ON, true)) {
            flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.OPAQUE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        if (prefs.getBoolean(KEY_DIM, true)) {
            lp.screenBrightness = 0.01f; // retroilluminazione al minimo: è questo che fa risparmiare su LCD
        }

        try {
            wm.addView(saver, lp);
            showing = true;
            handler.post(() -> {
                // Parte da una posizione casuale, poi deriva lentamente per tutto lo schermo.
                if (saver == null || movable == null) return;
                int w = saver.getWidth() - movable.getWidth();
                int h = saver.getHeight() - movable.getHeight();
                if (w > 0 && h > 0) {
                    movable.setX(random.nextInt(w));
                    movable.setY(random.nextInt(h));
                }
            });
            handler.postDelayed(moveClock, 500);
        } catch (Exception e) {
            saver = null;
            clock = null;
            movable = null;
            resetIdle();
        }
    }

    void hideSaver() {
        removeSaver();
        resetIdle();
    }

    private void removeSaver() {
        handler.removeCallbacks(moveClock);
        if (movable != null) movable.animate().cancel();
        if (saver != null) {
            try { wm.removeView(saver); } catch (Exception ignored) { }
        }
        saver = null;
        clock = null;
        movable = null;
        showing = false;
    }

    /** Chiamato dalla schermata impostazioni dopo "Salva". */
    void applySettings() {
        addWatcher();
        if (!showing) resetIdle();
    }
}
