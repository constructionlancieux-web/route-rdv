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

    static void setLastPlan(Context c, String txt) {
        get(c).edit().putString("lastPlan", txt).apply();
    }

    static String lastPlan(Context c) {
        return get(c).getString("lastPlan", "Pas encore de calcul.");
    }
}
