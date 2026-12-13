package com.atakmap.android.hkdronemap.plugin.model;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Hong Kong Observatory (HKO) Sunrise / Sunset daylight evaluation for SUA operations.
 *
 * Per Hong Kong CAD Cap. 448G & user specification:
 *  - GREEN_DAYLIGHT: Within legal daylight window [Sunrise - 30 min, Sunset + 30 min].
 *  - YELLOW_NIGHT_WARNING: More than 30 min before sunrise OR more than 30 min after sunset.
 */
public final class DaylightStatus {

    public static final TimeZone HKT_ZONE = TimeZone.getTimeZone("Asia/Hong_Kong");
    public static final int LEGAL_BUFFER_MINUTES = 30;

    public enum LightState {
        GREEN_DAYLIGHT,
        YELLOW_NIGHT_WARNING
    }

    public static final class Evaluation {
        public final LightState state;
        public final boolean inTwilightBuffer;
        public final String headline;
        public final String detail;
        public final String currentHktTime;
        public final String legalWindowText;
        public final int minutesToNextTransition;

        public Evaluation(
                LightState state,
                boolean inTwilightBuffer,
                String headline,
                String detail,
                String currentHktTime,
                String legalWindowText,
                int minutesToNextTransition) {
            this.state = state;
            this.inTwilightBuffer = inTwilightBuffer;
            this.headline = headline;
            this.detail = detail;
            this.currentHktTime = currentHktTime;
            this.legalWindowText = legalWindowText;
            this.minutesToNextTransition = minutesToNextTransition;
        }
    }

    public final String dateStr;         // YYYY-MM-DD (HKT)
    public final int sunriseMinutes;     // minutes since 00:00 HKT
    public final int transitMinutes;     // minutes since 00:00 HKT
    public final int sunsetMinutes;      // minutes since 00:00 HKT
    public final boolean fromLiveHko;
    public final String sourceLabel;

    public DaylightStatus(
            String dateStr,
            int sunriseMinutes,
            int transitMinutes,
            int sunsetMinutes,
            boolean fromLiveHko,
            String sourceLabel) {
        this.dateStr = dateStr;
        this.sunriseMinutes = sunriseMinutes;
        this.transitMinutes = transitMinutes;
        this.sunsetMinutes = sunsetMinutes;
        this.fromLiveHko = fromLiveHko;
        this.sourceLabel = sourceLabel;
    }

    public int getLegalStartMinutes() {
        return Math.max(0, sunriseMinutes - LEGAL_BUFFER_MINUTES);
    }

    public int getLegalEndMinutes() {
        return Math.min(24 * 60 - 1, sunsetMinutes + LEGAL_BUFFER_MINUTES);
    }

    public String getSunriseText() {
        return formatMinutes(sunriseMinutes);
    }

    public String getTransitText() {
        return formatMinutes(transitMinutes);
    }

    public String getSunsetText() {
        return formatMinutes(sunsetMinutes);
    }

    public String getLegalWindowText() {
        return formatMinutes(getLegalStartMinutes()) + " – " + formatMinutes(getLegalEndMinutes()) + " HKT";
    }

    public Evaluation evaluateNow() {
        Calendar now = Calendar.getInstance(HKT_ZONE);
        return evaluateAtMinutes(now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE));
    }

    public Evaluation evaluateAtMinutes(int nowMinutes) {
        int clamped = ((nowMinutes % 1440) + 1440) % 1440;
        int legalStart = getLegalStartMinutes();
        int legalEnd = getLegalEndMinutes();
        String nowStr = formatMinutes(clamped) + " HKT";
        String windowStr = getLegalWindowText();

        if (clamped >= legalStart && clamped <= legalEnd) {
            boolean inDawnBuffer = clamped < sunriseMinutes;
            boolean inDuskBuffer = clamped > sunsetMinutes;
            boolean inBuffer = inDawnBuffer || inDuskBuffer;
            int minsLeft = legalEnd - clamped;
            String headline = inBuffer
                    ? "GREENLIGHT · DAYLIGHT (TWILIGHT BUFFER)"
                    : "GREENLIGHT · DAYLIGHT FLYING HOURS";
            String detail;
            if (inDawnBuffer) {
                detail = String.format(Locale.US,
                        "Within 30m pre-sunrise legal window · Sunrise at %s · %s remaining",
                        getSunriseText(), formatDuration(minsLeft));
            } else if (inDuskBuffer) {
                detail = String.format(Locale.US,
                        "Within 30m post-sunset buffer · Legal daylight ends at %s (%dm left)",
                        formatMinutes(legalEnd), minsLeft);
            } else {
                detail = String.format(Locale.US,
                        "Daylight OK (Cap. 448G) · Sunset %s · %s left in legal window",
                        getSunsetText(), formatDuration(minsLeft));
            }
            return new Evaluation(
                    LightState.GREEN_DAYLIGHT,
                    inBuffer,
                    headline,
                    detail,
                    nowStr,
                    windowStr,
                    minsLeft);
        }

        // Yellow warning: > 30 mins before sunrise OR > 30 mins after sunset
        int minsUntilStart = clamped < legalStart
                ? (legalStart - clamped)
                : (1440 - clamped + legalStart);
        String reason = clamped < legalStart
                ? "More than 30 min before sunrise (" + getSunriseText() + ")"
                : "More than 30 min after sunset (" + getSunsetText() + ")";
        String detail = String.format(Locale.US,
                "%s · Outside Cap. 448G daylight · Next daylight in %s (%s)",
                reason, formatDuration(minsUntilStart), formatMinutes(legalStart));
        return new Evaluation(
                LightState.YELLOW_NIGHT_WARNING,
                false,
                "YELLOW WARNING · NIGHT / OUTSIDE DAYLIGHT",
                detail,
                nowStr,
                windowStr,
                minsUntilStart);
    }

    public static String formatMinutes(int totalMinutes) {
        int m = ((totalMinutes % 1440) + 1440) % 1440;
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    public static String formatDuration(int mins) {
        if (mins < 60) return mins + "m";
        int h = mins / 60;
        int m = mins % 60;
        return h + "h " + m + "m";
    }

    /**
     * Offline NOAA solar calculation fallback for Hong Kong Observatory (22.3027 N, 114.1772 E, UTC+8).
     * Accurate to within ~1-2 minutes when offline.
     */
    public static DaylightStatus computeOfflineHongKongFallback(int year, int month, int day) {
        final double lat = 22.3027;
        final double lon = 114.1772;
        final double tzOffsetHours = 8.0;

        Calendar cal = Calendar.getInstance(HKT_ZONE);
        cal.set(year, month - 1, day, 12, 0, 0);
        int dayOfYear = cal.get(Calendar.DAY_OF_YEAR);

        double gamma = 2.0 * Math.PI / 365.0 * (dayOfYear - 1);
        double eqTime = 229.18 * (0.000075
                + 0.001868 * Math.cos(gamma)
                - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2 * gamma)
                - 0.040849 * Math.sin(2 * gamma));
        double decl = 0.006918
                - 0.399912 * Math.cos(gamma)
                + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2 * gamma)
                + 0.000907 * Math.sin(2 * gamma)
                - 0.002697 * Math.cos(3 * gamma)
                + 0.00148 * Math.sin(3 * gamma);

        double latRad = Math.toRadians(lat);
        double zenithRad = Math.toRadians(90.833);
        double cosHa = (Math.cos(zenithRad) / (Math.cos(latRad) * Math.cos(decl)))
                - Math.tan(latRad) * Math.tan(decl);
        cosHa = Math.max(-1.0, Math.min(1.0, cosHa));
        double haDeg = Math.toDegrees(Math.acos(cosHa));

        double solarNoonMin = 720.0 - 4.0 * lon - eqTime + tzOffsetHours * 60.0;
        int riseMin = (int) Math.round(solarNoonMin - haDeg * 4.0);
        int setMin = (int) Math.round(solarNoonMin + haDeg * 4.0);
        int tranMin = (int) Math.round(solarNoonMin);

        String dateStr = String.format(Locale.US, "%04d-%02d-%02d", year, month, day);
        return new DaylightStatus(
                dateStr,
                riseMin,
                tranMin,
                setMin,
                false,
                "Offline Astronomical Fallback (HKO coords)");
    }
}
