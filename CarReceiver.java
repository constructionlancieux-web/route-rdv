package fr.renaud.routerdv;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Connexion Bluetooth à la voiture → navigation vers la prochaine destination.
 * Déconnexion (moteur coupé) → vérifie si on est arrivé et annonce le RDV suivant avec son temps de route.
 */
public class CarReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        BluetoothDevice dev = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : legacyDevice(intent);
        Context app = context.getApplicationContext();
        boolean connected = BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction());
        if (dev == null) {
            Prefs.log(app, "Bluetooth " + (connected ? "connecté" : "déconnecté") + " : appareil inconnu");
            return;
        }
        String name;
        try {
            name = dev.getName() == null ? dev.getAddress() : dev.getName();
        } catch (SecurityException e) {
            name = dev.getAddress() + " (autorisation Bluetooth manquante)";
        }
        boolean isCar = Prefs.cars(app).contains(dev.getAddress());
        Prefs.log(app, "Bluetooth " + (connected ? "connecté" : "déconnecté") + " : " + name
                + (isCar ? " = ma voiture" : " (pas coché comme voiture → ignoré)"));
        if (!isCar) return;
        PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                if (connected) Prefs.log(app, startNav(app));
                else Planner.plan(app);
            } catch (Throwable t) {
                Prefs.log(app, "ERREUR : " + t);
            } finally {
                pr.finish();
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice legacyDevice(Intent i) {
        return i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    /** Prochaine destination pas encore faite (même si ce n'est pas encore l'heure) → Waze / Maps. */
    static String startNav(Context c) {
        Planner.checkArrival(c, Routing.here(c));   // déjà sur place ? → on passe au RDV suivant
        Rdv rdv = Rdv.current(c, System.currentTimeMillis(), Planner.DAY_H);
        if (rdv == null) return "Aucun RDV avec adresse à venir dans les 14 h → rien à lancer.";
        double[] dest = Routing.geocode(c, rdv.address);
        Intent nav = Nav.intent(c, rdv.address, dest);
        boolean ok = Nav.launch(c, nav);
        Notif.show(c, Notif.ID_NAV, ok ? "Navigation lancée" : "Prêt à partir",
                "RDV « " + rdv.title + " » à " + rdv.hour() + " — " + rdv.address
                        + (ok ? "" : "\nTouche pour lancer la navigation."), nav);
        new Thread(() -> Planner.plan(c)).start();
        return (ok ? "Navigation lancée" : "Navigation NON lancée (autorisation « Afficher par-dessus » manquante) → notification")
                + (dest == null ? " via Google Maps (adresse non localisée) : " : " via Waze : ")
                + rdv.title + " à " + rdv.hour() + " — " + rdv.address;
    }
}
