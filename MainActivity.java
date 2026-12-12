package fr.renaud.routerdv;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Écran de réglage (à faire une seule fois), puis l'appli travaille seule. */
public class MainActivity extends Activity {
    private LinearLayout root;
    private TextView planView;
    private TextView dayView;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("Route RDV");
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, ex) -> {
            Prefs.get(getApplicationContext()).edit().putString("crash", trace(ex)).commit();
            if (prev != null) prev.uncaughtException(th, ex);
        });
    }

    private static String trace(Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }

    /** Affiche l'erreur à l'écran au lieu de fermer l'appli. */
    private void showError(String title, String txt) {
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(16), dp(16), dp(16), dp(16));
        tv.setText(title + "\n\nFais une capture d'écran et envoie-la à Claude.\n\n" + txt);
        sv.addView(tv);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String crash = Prefs.get(this).getString("crash", null);
        if (crash != null) {
            Prefs.get(this).edit().remove("crash").apply();
            showError("L'appli a planté la dernière fois :", crash);
            return;
        }
        try {
            Planner.scheduleJob(this);
        } catch (Throwable t) {
            toast("Tâche de fond non lancée : " + t.getMessage());
        }
        try {
            build();
            refreshPlan();
        } catch (Throwable t) {
            showError("Erreur à l'affichage :", trace(t));
        }
    }

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void build() {
        ScrollView sv = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);
        setContentView(sv);

        header("1. Autorisations");
        boolean base = has(Manifest.permission.READ_CALENDAR) && has(Manifest.permission.ACCESS_FINE_LOCATION)
                && (Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS))
                && (Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_CONNECT));
        step(base, "Agenda, position, notifications, Bluetooth", v -> {
            List<String> p = new ArrayList<>();
            p.add(Manifest.permission.READ_CALENDAR);
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
            p.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.POST_NOTIFICATIONS);
            if (Build.VERSION.SDK_INT >= 31) p.add(Manifest.permission.BLUETOOTH_CONNECT);
            requestPermissions(p.toArray(new String[0]), 1);
        });
        step(has(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                "Position : choisir « Toujours autoriser »", v -> {
                    if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        toast("Fais d'abord l'étape du dessus.");
                        return;
                    }
                    requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2);
                });
        step(Settings.canDrawOverlays(this),
                "Lancer Waze tout seul : activer « Afficher par-dessus les autres applis »",
                v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))));
        if (Build.VERSION.SDK_INT >= 31) {
            step(getSystemService(AlarmManager.class).canScheduleExactAlarms(),
                    "Alertes à l'heure pile : autoriser « Alarmes et rappels »",
                    v -> startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName()))));
        }
        step(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()),
                "Ne pas mettre l'appli en veille (batterie : « Non restreinte »)",
                v -> startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()))));

        header("2. Ma voiture (coche ta voiture)");
        Set<String> cars = Prefs.cars(this);
        try {
            BluetoothManager bm = getSystemService(BluetoothManager.class);
            Set<BluetoothDevice> bonded = bm.getAdapter() == null ? null : bm.getAdapter().getBondedDevices();
            if (bonded == null || bonded.isEmpty()) {
                text("Aucun appareil Bluetooth appairé (ou Bluetooth éteint).");
            } else {
                for (BluetoothDevice d : bonded) {
                    CheckBox cb = new CheckBox(this);
                    String name = d.getName() == null ? d.getAddress() : d.getName();
                    cb.setText(name);
                    cb.setChecked(cars.contains(d.getAddress()));
                    cb.setOnCheckedChangeListener((btn, on) -> {
                        Set<String> s = Prefs.cars(this);
                        if (on) s.add(d.getAddress()); else s.remove(d.getAddress());
                        Prefs.setCars(this, s);
                    });
                    root.addView(cb);
                }
            }
        } catch (SecurityException e) {
            text("Accorde d'abord l'autorisation Bluetooth (étape 1).");
        }

        header("3. Trafic en temps réel");
        text("Clé gratuite TomTom (developer.tomtom.com). Sans clé : temps de trajet sans bouchons.");
        EditText key = new EditText(this);
        key.setHint("Clé API TomTom");
        key.setSingleLine(true);
        key.setText(Prefs.tomtomKey(this));
        root.addView(key);

        text("Marge de sécurité (minutes) :");
        EditText margin = new EditText(this);
        margin.setInputType(InputType.TYPE_CLASS_NUMBER);
        margin.setText(String.valueOf(Prefs.margin(this)));
        root.addView(margin);

        button("Enregistrer", v -> {
            int m;
            try {
                m = Integer.parseInt(margin.getText().toString().trim());
            } catch (NumberFormatException e) {
                m = 10;
            }
            Prefs.get(this).edit().putString("tomtom", key.getText().toString().trim())
                    .putInt("margin", m).apply();
            toast("Enregistré");
            recompute();
        });

        header("4. Prochain départ");
        planView = new TextView(this);
        planView.setTextSize(16);
        root.addView(planView);
        button("Recalculer maintenant", v -> recompute());
        header("Mes RDV du jour (dans l'ordre)");
        dayView = new TextView(this);
        dayView.setTextSize(15);
        dayView.setText("Lecture de l'agenda…");
        root.addView(dayView);
        new Thread(() -> {
            java.util.List<Rdv> list = Rdv.today(getApplicationContext());
            Rdv cur = Rdv.current(getApplicationContext());
            StringBuilder sb = new StringBuilder();
            for (Rdv r : list) {
                sb.append(r.done(getApplicationContext()) ? "✅ " : (cur != null && cur.key().equals(r.key()) ? "➡️ " : "⬜ "))
                        .append(r.hour()).append("  ").append(r.title).append("\n     ").append(r.address).append("\n");
            }
            String txt = list.isEmpty() ? "Aucun RDV avec adresse aujourd'hui dans l'agenda du téléphone." : sb.toString();
            runOnUiThread(() -> { if (dayView != null) dayView.setText(txt); });
        }).start();
        button("✓ RDV en cours fait → passer au suivant", v -> new Thread(() -> {
            Rdv cur = Rdv.current(getApplicationContext());
            if (cur != null) {
                cur.markDone(getApplicationContext());
                Prefs.log(getApplicationContext(), "« " + cur.title + " » fait (depuis l'appli)");
            }
            Planner.refresh(getApplicationContext(), true);
            runOnUiThread(() -> { build(); refreshPlan(); });
        }).start());
        button("Recommencer la journée (tout remettre à faire)", v -> {
            android.content.SharedPreferences.Editor ed = Prefs.get(this).edit();
            for (String k : Prefs.get(this).getAll().keySet()) {
                if (k.startsWith("done_fait_") || k.startsWith("done_demande_") || k.equals("day")) ed.remove(k);
            }
            ed.putString("day", new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.FRANCE)
                    .format(new java.util.Date())).commit();
            Prefs.log(this, "Journée remise à zéro");
            build();
            recompute();
        });
        header("5. Journal (ce qui s'est passé)");
        text("Fuseau du téléphone : " + java.util.TimeZone.getDefault().getID()
                + " — heure : " + Rdv.fmt(System.currentTimeMillis()) + " (Paris)");
        TextView jv = new TextView(this);
        jv.setTextSize(13);
        jv.setTextIsSelectable(true);
        jv.setText(Prefs.journal(this));
        root.addView(jv);
        button("Tester : lancer la navigation vers la prochaine destination", v ->
                new Thread(() -> {
                    String s = CarReceiver.startNav(getApplicationContext());
                    Prefs.log(getApplicationContext(), "Test : " + s);
                    runOnUiThread(() -> toast(s));
                }).start());
    }

    private void refreshPlan() {
        if (planView != null) planView.setText(Prefs.lastPlan(this));
    }

    private void recompute() {
        planView.setText("Calcul en cours…");
        new Thread(() -> {
            String s = Planner.plan(getApplicationContext());
            runOnUiThread(() -> planView.setText(s));
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        try {
            build();
            refreshPlan();
        } catch (Throwable t) {
            showError("Erreur après les autorisations :", trace(t));
        }
    }

    private void header(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(19);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(0xFF1565C0);
        tv.setPadding(0, dp(18), 0, dp(6));
        root.addView(tv);
    }

    private void text(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(15);
        root.addView(tv);
    }

    private void step(boolean ok, String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText((ok ? "✅ " : "⬜ ") + label);
        b.setAllCaps(false);
        b.setEnabled(!ok);
        b.setOnClickListener(l);
        root.addView(b);
    }

    private void button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        root.addView(b);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
