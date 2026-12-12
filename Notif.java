package fr.renaud.routerdv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

final class Notif {
    private Notif() {}

    static final int ID_DEPART = 1;
    static final int ID_TRAFIC = 2;
    static final int ID_NAV = 3;
    static final int ID_ARRIVE = 4;
    static final int ID_DEST = 10;   // notification permanente « Prochaine destination »

    private static NotificationManager nm(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("depart", "Départs, arrivées et trafic",
                NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
        NotificationChannel dest = new NotificationChannel("dest", "Prochaine destination",
                NotificationManager.IMPORTANCE_LOW);
        dest.setShowBadge(false);
        nm.createNotificationChannel(dest);
        return nm;
    }

    private static PendingIntent navPi(Context c, int id, Intent nav) {
        return PendingIntent.getActivity(c, id, nav,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static PendingIntent donePi(Context c, int id, Rdv rdv) {
        Intent i = new Intent(c, ActionReceiver.class).setAction(ActionReceiver.DONE)
                .putExtra("key", rdv.key());
        return PendingIntent.getBroadcast(c, 100 + id, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void show(Context c, int id, String title, String text, Intent tap) {
        show(c, id, title, text, tap, null);
    }

    /** Notification avec « Y aller » et, si rdv est donné, « Fait → suivant ». */
    static void show(Context c, int id, String title, String text, Intent tap, Rdv doneFor) {
        NotificationManager nm = nm(c);
        Notification.Builder b = new Notification.Builder(c, "depart")
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setAutoCancel(true);
        if (tap != null) {
            PendingIntent pi = navPi(c, id, tap);
            b.setContentIntent(pi);
            b.addAction(new Notification.Action.Builder(null, "Y aller", pi).build());
        }
        if (doneFor != null) {
            b.addAction(new Notification.Action.Builder(null, "✓ Oui, c'est fait", donePi(c, id, doneFor)).build());
        }
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
        }
    }

    /** Notification permanente : prochaine destination + boutons. */
    static void destination(Context c, Rdv rdv, Intent nav, String extra) {
        NotificationManager nm = nm(c);
        if (rdv == null) {
            nm.cancel(ID_DEST);
            return;
        }
        String text = rdv.address + (extra == null ? "" : "\n" + extra);
        Notification.Builder b = new Notification.Builder(c, "dest")
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("📍 " + Rdv.rank(c, rdv) + " : " + rdv.title + " (" + rdv.hour() + ")")
                .setContentText(rdv.address)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(navPi(c, ID_DEST, nav))
                .addAction(new Notification.Action.Builder(null, "Y aller", navPi(c, ID_DEST, nav)).build())
                .addAction(new Notification.Action.Builder(null, "✓ Fait → suivant", donePi(c, ID_DEST, rdv)).build());
        try {
            nm.notify(ID_DEST, b.build());
        } catch (SecurityException ignored) {
        }
    }

    static void cancel(Context c, int id) {
        c.getSystemService(NotificationManager.class).cancel(id);
    }
}
