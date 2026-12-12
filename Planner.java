package fr.renaud.routerdv;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Cœur de l'appli. La destination est toujours le premier RDV du jour pas encore « fait ».
 * - Notification permanente « Prochaine destination » avec « Y aller » et « Fait → suivant ».
 * - Sur place (moins de 150 m), demande « Tu es arrivé ? » : l'utilisateur valide.
 * - Calcule l'heure de départ avec le trafic, prévient des bouchons et envoie « Il est temps de partir ».
 */
final class Planner {
    private Planner() {}

    private static final int ALERT_H = 5;        // alertes de départ si le RDV est dans moins de 5 h
    private static final float ARRIVED_M = 150;  // « sur place »
    private static final long MIN = 60_000L;

    static void scheduleJob(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(1) != null) return;
        js.schedule(new JobInfo.Builder(1, new ComponentName(c, CheckJob.class))
                .setPeriodic(15 * MIN)
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build());
    }

    static String hhmm(long t) {
        return new SimpleDateFormat("HH'h'mm", Locale.FRANCE).format(new Date(t));
    }

    static String plan(Context c) {
        return refresh(c, false);
    }

    /**
     * Recalcule tout. {@code announceNext} : on vient d'appuyer sur « Fait »,
     * on annonce le RDV suivant avec son temps de route. Hors du fil principal (réseau).
     */
    static synchronized String refresh(Context c, boolean announceNext) {
        long now = System.currentTimeMillis();
        Rdv rdv = Rdv.current(c);
        if (rdv == null) {
            cancelAlarm(c);
            Notif.destination(c, null, null, null);
            if (announceNext) Notif.show(c, Notif.ID_NAV, "✅ Journée terminée",
                    "Plus d'autre RDV avec adresse aujourd'hui.", null);
            String s = "Aucun RDV avec adresse restant aujourd'hui.";
            Prefs.setLastPlan(c, s + "\n(calculé à " + hhmm(now) + ")");
            return s;
        }

        Location here = Routing.here(c);
        double[] dest = Routing.geocode(c, rdv.address);
        Intent nav = Nav.intent(c, rdv.address, dest);

        // Sur place ? On demande confirmation (une seule fois par RDV).
        if (here != null && dest != null && !Prefs.done(c, "demande_" + rdv.key())) {
            float[] dist = new float[1];
            Location.distanceBetween(here.getLatitude(), here.getLongitude(), dest[0], dest[1], dist);
            if (dist[0] <= ARRIVED_M) {
                Prefs.markDone(c, "demande_" + rdv.key());
                Prefs.log(c, "Sur place à « " + rdv.title + " » → demande de confirmation");
                Notif.show(c, Notif.ID_ARRIVE, "📍 Tu es arrivé à « " + rdv.title + " » ?",
                        "Appuie sur « Oui, c'est fait » pour passer au RDV suivant.", null, rdv);
            }
        }

        Routing.Route route = null;
        if (dest != null && here != null) {
            route = Routing.route(c, here.getLatitude(), here.getLongitude(), dest[0], dest[1]);
        }
        long travel = route != null ? route.seconds * 1000L : 60 * MIN;   // inconnu → 1 h par prudence
        long departure = rdv.begin - travel - Prefs.margin(c) * MIN;
        int travelMin = Math.round(travel / 60_000f);

        StringBuilder road = new StringBuilder();
        if (route == null) {
            road.append(dest == null ? "Adresse non localisée (Google Maps prendra le relais)"
                    : "Position ou itinéraire indisponible");
        } else {
            road.append(travelMin).append(" min de route");
            if (route.liveTraffic && route.delaySeconds >= 60) {
                road.append(", dont ").append(Math.round(route.delaySeconds / 60f)).append(" min de bouchons");
            }
            if (!route.liveTraffic) road.append(" (sans trafic en direct)");
            if (!route.jams.isEmpty()) road.append("\nBouchons : ").append(String.join(", ", route.jams));
        }
        String depart = rdv.begin > now
                ? (departure > now ? "Départ conseillé : " + hhmm(departure) : "Il faut partir maintenant")
                : "RDV de " + rdv.hour() + " (heure passée)";
        String extra = road + "\n" + depart;

        Notif.destination(c, rdv, nav, extra);
        if (announceNext) {
            Notif.show(c, Notif.ID_NAV, "➡️ Suivant : " + rdv.title + " (" + rdv.hour() + ")",
                    rdv.address + "\n" + extra, nav);
        }

        String summary = Rdv.rank(c, rdv) + " : « " + rdv.title + " » à " + rdv.hour() + "\n"
                + rdv.address + "\n" + extra + "\n(calculé à " + hhmm(now) + ")";
        Prefs.setLastPlan(c, summary);

        // Alertes de départ : seulement pour un RDV à venir dans les prochaines heures.
        if (rdv.begin <= now || rdv.begin - now > ALERT_H * 3600_000L) {
            cancelAlarm(c);
            return summary;
        }

        if (route != null && route.liveTraffic && route.delaySeconds >= 10 * 60
                && departure - now < 90 * MIN && departure > now
                && !Prefs.done(c, "trafic_" + rdv.key())) {
            Prefs.markDone(c, "trafic_" + rdv.key());
            String where = route.jams.isEmpty() ? "" : " (" + String.join(", ", route.jams) + ")";
            Notif.show(c, Notif.ID_TRAFIC, "⚠️ Bouchons : pars plus tôt",
                    "Il faudra partir à " + hhmm(departure) + " pour ton RDV de " + rdv.hour()
                            + " : " + Math.round(route.delaySeconds / 60f) + " min de bouchons" + where + ".",
                    nav);
        }

        if (departure <= now + MIN) {
            if (!Prefs.done(c, "depart_" + rdv.key())) {
                Prefs.markDone(c, "depart_" + rdv.key());
                Prefs.log(c, "Alerte « Il est temps de partir » pour « " + rdv.title + " »");
                String late = departure < now - 5 * MIN
                        ? "Tu es déjà en retard de " + Math.round((now - departure) / 60_000f) + " min. "
                        : "";
                Notif.show(c, Notif.ID_DEPART, "🚗 Il est temps de partir",
                        late + "« " + rdv.title + " » à " + rdv.hour() + " · " + rdv.address + " · "
                                + road.toString().replace("\n", " · "), nav);
            }
            cancelAlarm(c);
        } else {
            long at = departure - 20 * MIN > now + MIN ? departure - 20 * MIN : departure;
            setAlarm(c, at);
        }
        return summary;
    }

    private static PendingIntent alarmIntent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, AlarmReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(Context c, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = alarmIntent(c);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    private static void cancelAlarm(Context c) {
        c.getSystemService(AlarmManager.class).cancel(alarmIntent(c));
    }
}
