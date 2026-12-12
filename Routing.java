package fr.renaud.routerdv;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Géocodage, position actuelle et calcul d'itinéraire avec trafic. */
final class Routing {
    private Routing() {}

    /** Résultat d'un calcul d'itinéraire. */
    static final class Route {
        int seconds;            // durée du trajet, trafic compris
        int delaySeconds;       // retard dû au trafic
        boolean liveTraffic;    // true si le trafic en temps réel a été pris en compte
        final List<String> jams = new ArrayList<>();  // ex. « Barrage de la Rance (+8 min) »
    }

    /** Adresse texte → coordonnées {lat, lon}, ou null si introuvable. */
    static double[] geocode(Context c, String address) {
        String cached = Prefs.get(c).getString("geo_" + address, null);
        if (cached != null) {
            String[] p = cached.split(",");
            return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
        }
        if (!Geocoder.isPresent()) return null;
        String q = address;
        if (!q.toLowerCase(Locale.FRANCE).contains("france")) q = q + ", France";
        try {
            @SuppressWarnings("deprecation")
            List<Address> res = new Geocoder(c, Locale.FRANCE).getFromLocationName(q, 1);
            if (res != null && !res.isEmpty()) {
                double lat = res.get(0).getLatitude(), lon = res.get(0).getLongitude();
                Prefs.get(c).edit().putString("geo_" + address,
                        String.format(Locale.US, "%.6f,%.6f", lat, lon)).apply();
                return new double[]{lat, lon};
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Nom lisible d'un point (route ou commune). */
    static String placeName(Context c, double lat, double lon) {
        try {
            @SuppressWarnings("deprecation")
            List<Address> res = new Geocoder(c, Locale.FRANCE).getFromLocation(lat, lon, 1);
            if (res != null && !res.isEmpty()) {
                Address a = res.get(0);
                String road = a.getThoroughfare();
                String town = a.getLocality();
                if (road != null && town != null) return road + " (" + town + ")";
                if (town != null) return town;
                if (road != null) return road;
            }
        } catch (Exception ignored) {
        }
        return String.format(Locale.FRANCE, "%.3f, %.3f", lat, lon);
    }

    /** Position actuelle du téléphone (récente si possible), ou null. */
    static Location here(Context c) {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        Location best = null;
        try {
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            boolean stale = best == null || System.currentTimeMillis() - best.getTime() > 10 * 60_000L;
            if (stale && Build.VERSION.SDK_INT >= 30) {
                String provider = lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)
                        ? LocationManager.FUSED_PROVIDER
                        : (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                        ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER);
                final Location[] out = new Location[1];
                CountDownLatch latch = new CountDownLatch(1);
                lm.getCurrentLocation(provider, null, Executors.newSingleThreadExecutor(), l -> {
                    out[0] = l;
                    latch.countDown();
                });
                latch.await(15, TimeUnit.SECONDS);
                if (out[0] != null) best = out[0];
            }
        } catch (Exception ignored) {
        }
        return best;
    }

    /** Itinéraire voiture. Avec une clé TomTom : trafic en temps réel et bouchons nommés. */
    static Route route(Context c, double fromLat, double fromLon, double toLat, double toLon) {
        String key = Prefs.tomtomKey(c);
        if (!key.isEmpty()) {
            Route r = tomtom(c, key, fromLat, fromLon, toLat, toLon);
            if (r != null) return r;
        }
        return osrm(fromLat, fromLon, toLat, toLon);
    }

    private static Route tomtom(Context c, String key, double fLat, double fLon, double tLat, double tLon) {
        try {
            String url = String.format(Locale.US,
                    "https://api.tomtom.com/routing/1/calculateRoute/%.6f,%.6f:%.6f,%.6f/json"
                            + "?key=%s&traffic=true&travelMode=car&routeType=fastest"
                            + "&sectionType=traffic&departAt=now",
                    fLat, fLon, tLat, tLon, key);
            JSONObject route = new JSONObject(get(url)).getJSONArray("routes").getJSONObject(0);
            JSONObject sum = route.getJSONObject("summary");
            Route r = new Route();
            r.seconds = sum.getInt("travelTimeInSeconds");
            r.delaySeconds = sum.optInt("trafficDelayInSeconds", 0);
            r.liveTraffic = true;
            JSONArray points = route.getJSONArray("legs").getJSONObject(0).optJSONArray("points");
            JSONArray sections = route.optJSONArray("sections");
            if (points != null && sections != null) {
                for (int i = 0; i < sections.length(); i++) {
                    JSONObject s = sections.getJSONObject(i);
                    if (!"TRAFFIC".equals(s.optString("sectionType"))) continue;
                    int delay = s.optInt("delayInSeconds", 0);
                    if (delay < 120) continue;   // on ne signale que les ralentissements de 2 min et plus
                    int idx = Math.min(s.optInt("startPointIndex", 0), points.length() - 1);
                    JSONObject p = points.getJSONObject(idx);
                    String name = placeName(c, p.getDouble("latitude"), p.getDouble("longitude"));
                    r.jams.add(name + " (+" + Math.round(delay / 60f) + " min)");
                    if (r.jams.size() >= 3) break;
                }
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    /** Sans clé : temps de trajet sans trafic (OSRM), majoré de 20 %. */
    private static Route osrm(double fLat, double fLon, double tLat, double tLon) {
        try {
            String url = String.format(Locale.US,
                    "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=false",
                    fLon, fLat, tLon, tLat);
            JSONObject o = new JSONObject(get(url));
            Route r = new Route();
            r.seconds = (int) (o.getJSONArray("routes").getJSONObject(0).getDouble("duration") * 1.2);
            r.liveTraffic = false;
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10_000);
        con.setReadTimeout(15_000);
        con.setRequestProperty("User-Agent", "RouteRDV/1.0 (Android)");
        try (BufferedReader br = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            con.disconnect();
        }
    }
}
