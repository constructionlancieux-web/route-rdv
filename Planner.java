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
import java.util.List;
import java.util.Locale;

/**
 * Cœur de l'appli :
 * - détecte l'arrivée à un RDV (position à moins de 400 m) et passe au suivant,
 *   en donnant tout de suite le temps de route jusqu'au prochain RDV ;
 * - calcule l'heure de départ avec le trafic, prévient s'il y a des bouchons,
 *   et envoie « Il est temps de partir ».
 * Relancé toutes les 15 min, à la déconnexion de la voiture, 20 min avant le départ et à l'heure du départ.
 */
final class Planner {
    private Planner() {}

    private static final int ALERT_H = 5;       // alertes de départ pour les RDV des 5 prochaines heures
    static final int DAY_H = 14;                // enchaînement des destinations sur 14 h
    private static final float ARRIVED_M = 400; // rayon d'arrivée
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

    /**
     * Si on est sur place à la destination en cours, elle est marquée faite et on passe à la suivante
     * (notification avec le temps de route jusqu'au prochain RDV). Hors du fil principal.
     */
    static synchronized void checkArrival(Context c, Location here) {
        if (here == null) return;
        long now = System.currentTimeMillis();
        List<Rdv> list = Rdv.upcoming(c, now, DAY_H);
        Rdv arrived = null;
        for (Rdv r : list) {
            if (r.visited(c)) continue;
            double[] d = Routing.geocode(c, r.address);
            if (d == null) break;
            float[] dist = new float[1];
            Location.distanceBetween(here.getLatitude(), here.getLongitude(), d[0], d[1], dist);
            if (dist[0] <= ARRIVED_M) {
                Prefs.log(c, "Arrivé à « " + r.title + " » → passage au RDV suivant");
                Prefs.markDone(c, "arrived_" + r.key());
                arrived = r;
            }
            break;   // on ne regarde que la destination en cours
        }
        if (arrived == null) return;

        Rdv next = Rdv.current(c, now, DAY_H);
        if (next == null) {
            Notif.show(c, Notif.ID_NAV, "📍 Arrivé : " + arrived.title,
                    "Plus d'autre RDV avec adresse aujourd'hui.", null);
            return;
        }
        double[] dest = Routing.geocode(c, next.address);
        Routing.Route route = dest == null ? null
                : Routing.route(c, here.getLatitude(), here.getLongitude(), dest[0], dest[1]);
        StringBuilder sb = new StringBuilder();
        sb.append("Prochain RDV : « ").append(next.title).append(" » à ").append(next.hour())
                .append(" — ").append(next.address);
        if (route != null) {
            long travel = route.seconds * 1000L;
            sb.append("\n").append(Math.round(travel / 60_000f)).append(" min de route");
            if (route.liveTraffic && route.delaySeconds >= 60) {
                sb.append(" (dont ").append(Math.round(route.delaySeconds / 60f)).append(" min de bouchons)");
            }
            long dep = next.begin - travel - Prefs.margin(c) * MIN;
            sb.append(dep > now ? "\nDépart conseillé : " + hhmm(dep) : "\nIl faut partir maintenant.");
            if (!route.jams.isEmpty()) sb.append("\nBouchons : ").append(String.join(", ", route.jams));
        }
        Notif.show(c, Notif.ID_NAV, "📍 Arrivé : " + arrived.title, sb.toString(),
                Nav.intent(c, next.address, dest));
    }

    /** À appeler hors du fil principal (réseau). Renvoie un résumé lisible. */
    static synchronized String plan(Context c) {
        long now = System.currentTimeMillis();
        Location here = Routing.here(c);
        checkArrival(c, here);

        Rdv rdv = null;
        for (Rdv r : Rdv.upcoming(c, now, ALERT_H)) {
            if (r.begin > now && !r.visited(c)) {
                rdv = r;
                break;
            }
        }
        if (rdv == null) {
            cancelAlarm(c);
            Rdv cur = Rdv.current(c, now, DAY_H);
            String s = cur == null
                    ? "Aucun RDV avec adresse à venir aujourd'hui."
                    : "Prochaine destination : « " + cur.title + " » à " + cur.hour() + "\n" + cur.address;
            Prefs.setLastPlan(c, s + "\n(calculé à " + hhmm(now) + ")");
            return s;
        }

        double[] dest = Routing.geocode(c, rdv.address);
        Routing.Route route = null;
        if (dest != null && here != null) {
            route = Routing.route(c, here.getLatitude(), here.getLongitude(), dest[0], dest[1]);
        }

        long travel = route != null ? route.seconds * 1000L : 60 * MIN;   // inconnu → 1 h par prudence
        long departure = rdv.begin - travel - Prefs.margin(c) * MIN;
        int travelMin = Math.round(travel / 60_000f);

        StringBuilder detail = new StringBuilder();
        detail.append("RDV « ").append(rdv.title).append(" » à ").append(rdv.hour())
                .append("\n").append(rdv.address).append("\n");
        if (route == null) {
            detail.append(dest == null ? "Adresse non localisée" : "Position ou itinéraire indisponible")
                    .append(" : départ prévu 1 h avant (+ marge).");
        } else {
            detail.append(travelMin).append(" min de route");
            if (route.liveTraffic && route.delaySeconds >= 60) {
                detail.append(", dont ").append(Math.round(route.delaySeconds / 60f)).append(" min de bouchons");
            }
            if (!route.liveTraffic) detail.append(" (sans trafic en direct)");
            detail.append(".");
            if (!route.jams.isEmpty()) {
                detail.append("\nBouchons : ").append(String.join(", ", route.jams));
            }
        }
        String summary = "Départ conseillé : " + hhmm(departure) + "\n" + detail
                + "\n(calculé à " + hhmm(now) + ")";
        Prefs.setLastPlan(c, summary);

        Intent nav = Nav.intent(c, rdv.address, dest);

        // Alerte anticipée : gros bouchons et départ dans moins de 1 h 30.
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
                        late + detail.toString().replace("\n", " · "), nav);
            }
            cancelAlarm(c);
        } else {
            // Revérifie 20 min avant le départ (trafic frais), puis à l'heure du départ.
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
