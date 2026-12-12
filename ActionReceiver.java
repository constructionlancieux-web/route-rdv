package fr.renaud.routerdv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Bouton « Fait → suivant » des notifications. */
public class ActionReceiver extends BroadcastReceiver {
    static final String DONE = "fr.renaud.routerdv.DONE";

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        String key = intent.getStringExtra("key");
        PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                Rdv cur = Rdv.current(app);
                if (cur != null && (key == null || key.equals(cur.key()))) {
                    cur.markDone(app);
                    Prefs.log(app, "« " + cur.title + " » fait → RDV suivant");
                }
                Notif.cancel(app, Notif.ID_ARRIVE);
                Planner.refresh(app, true);
            } catch (Throwable t) {
                Prefs.log(app, "ERREUR bouton Fait : " + t);
            } finally {
                pr.finish();
            }
        }).start();
    }
}
