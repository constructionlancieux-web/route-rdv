package fr.renaud.routerdv;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CalendarContract;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Un rendez-vous = un événement Google Agenda qui a une adresse (champ Lieu).
 * Les RDV du jour sont suivis DANS L'ORDRE de l'agenda : la destination est le premier
 * qui n'est pas encore « fait », quelle que soit l'heure. On passe au suivant quand
 * l'utilisateur appuie sur « Fait ».
 */
final class Rdv {
    final long eventId;
    final String title;
    final String address;
    final long begin;
    final long end;

    Rdv(long eventId, String title, String address, long begin, long end) {
        this.eventId = eventId;
        this.title = title == null || title.trim().isEmpty() ? "Rendez-vous" : title.trim();
        this.address = address.trim();
        this.begin = begin;
        this.end = end > begin ? end : begin + 3600_000L;
    }

    String key() {
        return eventId + "_" + begin;
    }

    String hour() {
        return new SimpleDateFormat("HH'h'mm", Locale.FRANCE).format(new Date(begin));
    }

    boolean done(Context c) {
        return Prefs.done(c, "fait_" + key());
    }

    void markDone(Context c) {
        Prefs.markDone(c, "fait_" + key());
    }

    private static long startOfDay(long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** Tous les RDV avec adresse de la journée, dans l'ordre des horaires. */
    static List<Rdv> today(Context c) {
        List<Rdv> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return out;
        }
        long day = startOfDay(System.currentTimeMillis());
        String[] proj = {
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.VISIBLE,
                CalendarContract.Instances.STATUS,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS
        };
        try (Cursor cur = CalendarContract.Instances.query(c.getContentResolver(), proj,
                day, day + 24 * 3600_000L)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String loc = cur.getString(2);
                if (loc == null || loc.trim().length() < 3) continue;   // pas d'adresse = simple note
                if (cur.getInt(5) == 1) continue;                       // journée entière
                if (cur.getInt(6) == 0) continue;                       // agenda masqué
                if (cur.getInt(7) == CalendarContract.Events.STATUS_CANCELED) continue;
                if (cur.getInt(8) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue;
                long begin = cur.getLong(3);
                if (begin < day) continue;                              // commencé la veille
                out.add(new Rdv(cur.getLong(0), cur.getString(1), loc, begin, cur.getLong(4)));
            }
        } catch (SecurityException e) {
            return out;
        }
        out.sort((a, b) -> Long.compare(a.begin, b.begin));
        return out;
    }

    /**
     * Destination en cours : le premier RDV du jour pas encore fait.
     * La première fois de la journée, les RDV déjà terminés à cette heure-là sont passés.
     */
    static Rdv current(Context c) {
        List<Rdv> list = today(c);
        long now = System.currentTimeMillis();
        String day = new SimpleDateFormat("yyyyMMdd", Locale.FRANCE).format(new Date(now));
        SharedPreferences p = Prefs.get(c);
        if (!day.equals(p.getString("day", ""))) {
            p.edit().putString("day", day).apply();
            for (Rdv r : list) {
                if (r.end < now && !r.done(c)) r.markDone(c);
            }
        }
        for (Rdv r : list) {
            if (!r.done(c)) return r;
        }
        return null;
    }

    /** Place du RDV dans la journée, ex. « RDV 2/4 ». */
    static String rank(Context c, Rdv rdv) {
        List<Rdv> list = today(c);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).key().equals(rdv.key())) return "RDV " + (i + 1) + "/" + list.size();
        }
        return "RDV";
    }
}
