package fr.renaud.routerdv;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Le téléphone se connecte en Bluetooth à la voiture → navigation vers le prochain RDV. */
public class CarReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        BluetoothDevice dev = Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : legacyDevice(intent);
        if (dev == null) return;
        Context app = context.getApplicationContext();
        if (!Prefs.cars(app).contains(dev.getAddress())) return;
        PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                startNav(app);
            } finally {
                pr.finish();
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice legacyDevice(Intent i) {
        return i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    /** RDV qui commence dans les 12 h (ou commencé depuis moins de 15 min) → Waze / Maps. */
    static String startNav(Context c) {
        long now = System.currentTimeMillis();
        Rdv rdv = Rdv.next(c, now - 15 * 60_000L, 12);
        if (rdv == null) return "Aucun RDV avec adresse dans les 12 prochaines heures.";
        double[] dest = Routing.geocode(c, rdv.address);
        Intent nav = Nav.intent(c, rdv.address, dest);
        boolean ok = Nav.launch(c, nav);
        {
            Notif.show(c, Notif.ID_NAV, ok ? "Navigation lancée" : "Prêt à partir",
                    "RDV « " + rdv.title + " » à " + rdv.hour() + " — " + rdv.address
                            + (ok ? "" : "\nTouche pour lancer la navigation."), nav);
            new Thread(() -> Planner.plan(c)).start();
        }
        return (dest == null ? "Adresse non trouvée par Waze → Google Maps : " : "Waze → ")
                + rdv.title + " à " + rdv.hour() + "\n" + rdv.address;
    }
}
