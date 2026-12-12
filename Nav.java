package fr.renaud.routerdv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

/** Ouverture de Waze (ou Google Maps en secours). */
final class Nav {
    private Nav() {}

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Adresse trouvée (coordonnées) → Waze guidage direct.
     * Adresse introuvable ou pas de Waze → Google Maps sur le texte de l'adresse.
     */
    static Intent intent(Context c, String address, double[] dest) {
        Intent i;
        if (dest != null && installed(c, "com.waze")) {
            i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://waze.com/ul?ll=" + dest[0] + "," + dest[1] + "&navigate=yes"));
            i.setPackage("com.waze");
        } else {
            i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("google.navigation:q=" + Uri.encode(address) + "&mode=d"));
            if (installed(c, "com.google.android.apps.maps")) i.setPackage("com.google.android.apps.maps");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Lance la navigation. En arrière-plan, Android l'autorise si « Afficher par-dessus » est accordé. */
    static boolean launch(Context c, Intent i) {
        try {
            if (Settings.canDrawOverlays(c) || c instanceof android.app.Activity) {
                c.startActivity(i);
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
