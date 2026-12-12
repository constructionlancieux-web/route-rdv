package fr.renaud.routerdv;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Set;

/** Réglages de l'appli. */
final class Prefs {
    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** Adresses Bluetooth des appareils considérés comme « la voiture ». */
    static Set<String> cars(Context c) {
        return new HashSet<>(get(c).getStringSet("cars", new HashSet<>()));
    }

    static void setCars(Context c, Set<String> s) {
        get(c).edit().putStringSet("cars", new HashSet<>(s)).apply();
    }

    /** Marge de sécurité en minutes ajoutée au temps de trajet. */
    static int margin(Context c) {
        return get(c).getInt("margin", 10);
    }

    static String tomtomKey(Context c) {
        return get(c).getString("tomtom", "").trim();
    }

    static boolean done(Context c, String key) {
        return get(c).getBoolean("done_" + key, false);
    }

    static void markDone(Context c, String key) {
        get(c).edit().putBoolean("done_" + key, true).apply();
    }

    /** Journal des derniers événements (pour comprendre ce qui s'est passé dans la voiture). */
    static synchronized void log(Context c, String msg) {
        String t = new java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.FRANCE)
                .format(new java.util.Date());
        String old = get(c).getString("journal", "");
        String all = t + "  " + msg + "\n" + old;
        String[] lines = all.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(40, lines.length); i++) sb.append(lines[i]).append("\n");
        get(c).edit().putString("journal", sb.toString()).commit();
    }

    /** N'écrit qu'une seule fois un message donné dans le journal. */
    static void logOnce(Context c, String key, String msg) {
        if (done(c, "log_" + key)) return;
        markDone(c, "log_" + key);
        log(c, msg);
    }

    static String journal(Context c) {
        String j = get(c).getString("journal", "");
        return j.isEmpty() ? "Rien pour l'instant." : j;
    }

    static void setLastPlan(Context c, String txt) {
        get(c).edit().putString("lastPlan", txt).apply();
    }

    static String lastPlan(Context c) {
        return get(c).getString("lastPlan", "Pas encore de calcul.");
    }
}
