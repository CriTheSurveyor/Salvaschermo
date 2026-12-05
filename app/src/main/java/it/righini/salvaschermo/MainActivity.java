package it.righini.salvaschermo;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Schermata impostazioni minimale, costruita da codice (niente layout XML). */
public class MainActivity extends Activity {

    private TextView status;
    private Button install;
    private EditText timeout;
    private EditText moveSec;
    private Switch dim;
    private Switch keepOn;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(ScreensaverService.PREFS, MODE_PRIVATE);

        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(18);
        root.addView(status);

        install = new Button(this);
        install.setTextSize(18);
        install.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(install);

        TextView lbl = new TextView(this);
        lbl.setText("\nSecondi di inattività prima del salvaschermo:");
        root.addView(lbl);

        timeout = new EditText(this);
        timeout.setInputType(InputType.TYPE_CLASS_NUMBER);
        timeout.setText(String.valueOf(prefs.getInt(
                ScreensaverService.KEY_TIMEOUT_SEC, ScreensaverService.DEFAULT_TIMEOUT_SEC)));
        root.addView(timeout);

        TextView lbl2 = new TextView(this);
        lbl2.setText("\nOgni quanti secondi l'orologio si sposta (anti burn-in):");
        root.addView(lbl2);

        moveSec = new EditText(this);
        moveSec.setInputType(InputType.TYPE_CLASS_NUMBER);
        moveSec.setText(String.valueOf(prefs.getInt(
                ScreensaverService.KEY_MOVE_SEC, ScreensaverService.DEFAULT_MOVE_SEC)));
        root.addView(moveSec);

        dim = new Switch(this);
        dim.setText("Luminosità al minimo durante il salvaschermo (risparmia batteria)");
        dim.setChecked(prefs.getBoolean(ScreensaverService.KEY_DIM, true));
        root.addView(dim);

        keepOn = new Switch(this);
        keepOn.setText("Tieni lo schermo sempre acceso (niente spegnimento/blocco)");
        keepOn.setChecked(prefs.getBoolean(ScreensaverService.KEY_KEEP_ON, true));
        root.addView(keepOn);

        Button update = new Button(this);
        update.setText("Controlla aggiornamenti (v" + versionName() + ")");
        update.setOnClickListener(v -> Updater.checkAndInstall(this));
        root.addView(update);

        Button save = new Button(this);
        save.setText("Salva");
        save.setOnClickListener(v -> save());
        root.addView(save);

        Button test = new Button(this);
        test.setText("Prova ora");
        test.setOnClickListener(v -> {
            if (ScreensaverService.instance != null) {
                ScreensaverService.instance.showSaver();
            } else {
                Toast.makeText(this, "Prima attiva il servizio in Accessibilità", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(test);

        Button a11y = new Button(this);
        a11y.setText("Apri impostazioni Accessibilità");
        a11y.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(a11y);

        Button appInfo = new Button(this);
        appInfo.setText("Info app (per \"Consenti impostazioni con restrizioni\")");
        appInfo.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + getPackageName()))));
        root.addView(appInfo);

        TextView help = new TextView(this);
        help.setText("\nIl salvaschermo si chiude con: tocco sullo schermo, movimento del mouse, "
                + "pressione di un tasto o scansione, riconnessione dello scanner Bluetooth.\n"
                + "Il primo tocco chiude solo il salvaschermo e non preme nulla nel POS.");
        root.addView(help);

        ScrollView sv = new ScrollView(this);
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean active = ScreensaverService.instance != null;
        status.setText(active
                ? "✅ Servizio attivo"
                : "⚠️ Servizio NON attivo: tocca \"Installa e attiva servizio\", poi Accessibilità → App scaricate → Salvaschermo POS");
        install.setText(active ? "✅ Servizio installato e attivo" : "Installa e attiva servizio");
        install.setEnabled(!active);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void save() {
        int sec;
        try {
            sec = Integer.parseInt(timeout.getText().toString().trim());
        } catch (NumberFormatException e) {
            sec = ScreensaverService.DEFAULT_TIMEOUT_SEC;
        }
        if (sec < 5) sec = 5;
        int mv;
        try {
            mv = Integer.parseInt(moveSec.getText().toString().trim());
        } catch (NumberFormatException e) {
            mv = ScreensaverService.DEFAULT_MOVE_SEC;
        }
        if (mv < 5) mv = 5;
        moveSec.setText(String.valueOf(mv));
        prefs.edit()
                .putInt(ScreensaverService.KEY_MOVE_SEC, mv)
                .putInt(ScreensaverService.KEY_TIMEOUT_SEC, sec)
                .putBoolean(ScreensaverService.KEY_DIM, dim.isChecked())
                .putBoolean(ScreensaverService.KEY_KEEP_ON, keepOn.isChecked())
                .apply();
        if (ScreensaverService.instance != null) ScreensaverService.instance.applySettings();
        timeout.setText(String.valueOf(sec));
        Toast.makeText(this, "Salvato", Toast.LENGTH_SHORT).show();
    }
}
