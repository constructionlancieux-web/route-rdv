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

    static void show(Context c, int id, String title, String text, Intent tap) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel("depart", "Départs et trafic",
                NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
        Notification.Builder b = new Notification.Builder(c, "depart")
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setAutoCancel(true);
        if (tap != null) {
            PendingIntent pi = PendingIntent.getActivity(c, id, tap,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.setContentIntent(pi);
            b.addAction(new Notification.Action.Builder(null, "Y aller", pi).build());
        }
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
        }
    }
}
