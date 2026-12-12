package fr.renaud.routerdv;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CalendarContract;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Un rendez-vous = un événement Google Agenda qui a une adresse (champ Lieu). */
final class Rdv {
    final long eventId;
    final String title;
    final String address;
    final long begin;

    Rdv(long eventId, String title, String address, long begin) {
        this.eventId = eventId;
        this.title = title == null || title.trim().isEmpty() ? "Rendez-vous" : title.trim();
        this.address = address.trim();
        this.begin = begin;
    }

    String key() {
        return eventId + "_" + begin;
    }

    String hour() {
        return new SimpleDateFormat("HH'h'mm", Locale.FRANCE).format(new Date(begin));
    }

    /**
     * Prochain RDV avec adresse qui commence après {@code from}, dans les {@code hours} heures.
     * Les événements sans lieu, sur la journée entière, annulés ou refusés sont ignorés.
     */
    static Rdv next(Context c, long from, int hours) {
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        String[] proj = {
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.VISIBLE,
                CalendarContract.Instances.STATUS,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS
        };
        Rdv best = null;
        try (Cursor cur = CalendarContract.Instances.query(c.getContentResolver(), proj,
                from, from + hours * 3600_000L)) {
            if (cur == null) return null;
            while (cur.moveToNext()) {
                String loc = cur.getString(2);
                long begin = cur.getLong(3);
                if (loc == null || loc.trim().length() < 3) continue;   // pas d'adresse = simple note
                if (cur.getInt(4) == 1) continue;                       // journée entière
                if (cur.getInt(5) == 0) continue;                       // agenda masqué
                if (cur.getInt(6) == CalendarContract.Events.STATUS_CANCELED) continue;
                if (cur.getInt(7) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue;
                if (begin < from) continue;
                if (best == null || begin < best.begin) {
                    best = new Rdv(cur.getLong(0), cur.getString(1), loc, begin);
                }
            }
        } catch (SecurityException e) {
            return null;
        }
        return best;
    }
}
