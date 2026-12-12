package fr.renaud.routerdv;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CalendarContract;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Un rendez-vous = un événement Google Agenda qui a une adresse (champ Lieu). */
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

    /** RDV marqué « fait » : on y est allé (détecté par la position). */
    boolean visited(Context c) {
        return Prefs.done(c, "arrived_" + key());
    }

    /**
     * RDV avec adresse pas encore terminés, du plus tôt au plus tard, jusqu'à {@code hours} heures.
     * Les événements sans lieu, sur la journée entière, annulés ou refusés sont ignorés.
     */
    static List<Rdv> upcoming(Context c, long now, int hours) {
        List<Rdv> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return out;
        }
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
                now - 12 * 3600_000L, now + hours * 3600_000L)) {
            if (cur == null) return out;
            while (cur.moveToNext()) {
                String loc = cur.getString(2);
                if (loc == null || loc.trim().length() < 3) continue;   // pas d'adresse = simple note
                if (cur.getInt(5) == 1) continue;                       // journée entière
                if (cur.getInt(6) == 0) continue;                       // agenda masqué
                if (cur.getInt(7) == CalendarContract.Events.STATUS_CANCELED) continue;
                if (cur.getInt(8) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue;
                Rdv r = new Rdv(cur.getLong(0), cur.getString(1), loc, cur.getLong(3), cur.getLong(4));
                if (r.end <= now) continue;                             // déjà terminé
                out.add(r);
            }
        } catch (SecurityException e) {
            return out;
        }
        out.sort((a, b) -> Long.compare(a.begin, b.begin));
        return out;
    }

    /** Prochaine destination : premier RDV pas terminé où on n'est pas encore allé, quelle que soit l'heure. */
    static Rdv current(Context c, long now, int hours) {
        for (Rdv r : upcoming(c, now, hours)) {
            if (!r.visited(c)) return r;
        }
        return null;
    }
}
