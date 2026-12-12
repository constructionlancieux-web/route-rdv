package fr.renaud.routerdv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Réveil programmé avant le départ : recalcule avec le trafic du moment et prévient. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pr = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                Planner.plan(app);
            } finally {
                pr.finish();
            }
        }).start();
    }
}
