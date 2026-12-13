package com.atakmap.android.hkdronemap.plugin.map;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Base64;

import com.atakmap.android.hkdronemap.plugin.model.AdsbAircraft;
import com.atakmap.coremap.maps.assets.Icon;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Generates crisp ATAK Icons backed by base64:// PNG bitmaps for HK Drone Map.
 * Uses Base64.NO_WRAP | Base64.URL_SAFE with adapt_marker_icon=false per ATAK 5.7 best practices.
 */
public final class DroneIconFactory {

    private final Map<String, Icon> cache = new HashMap<>();

    public Icon getHelipadIcon(boolean selected) {
        String key = selected ? "heli-sel" : "heli";
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = selected ? 58 : 44;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size / 2f;
        float cy = size / 2f;
        float r = size / 2f - 3f;

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(selected ? 0xFF0284C7 : 0xFF0F172A);
        c.drawCircle(cx, cy, r, bg);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(selected ? 4.0f : 3.2f);
        ring.setColor(selected ? 0xFFFFFFFF : 0xFF38BDF8);
        c.drawCircle(cx, cy, r - 1.5f, ring);

        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(size * 0.54f);
        Paint.FontMetrics fm = text.getFontMetrics();
        float ty = cy - (fm.ascent + fm.descent) / 2f;
        c.drawText("H", cx, ty, text);

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    public Icon getTowerIcon(boolean selected) {
        String key = selected ? "tower-sel" : "tower";
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = selected ? 44 : 34;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(selected ? 3.2f : 2.6f);
        stroke.setColor(selected ? Color.WHITE : 0xFFFACC15);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(selected ? 0xFFEA580C : 0xEE1C1917);

        float cx = size / 2f;
        float top = 4f;
        float bottom = size - 4f;
        float halfBase = size * 0.34f;

        Path pylon = new Path();
        pylon.moveTo(cx, top);
        pylon.lineTo(cx + halfBase, bottom);
        pylon.lineTo(cx - halfBase, bottom);
        pylon.close();

        c.drawPath(pylon, fill);
        c.drawPath(pylon, stroke);

        float armY1 = top + (bottom - top) * 0.30f;
        float armY2 = top + (bottom - top) * 0.56f;
        c.drawLine(cx - halfBase * 0.85f, armY1, cx + halfBase * 0.85f, armY1, stroke);
        c.drawLine(cx - halfBase * 1.0f, armY2, cx + halfBase * 1.0f, armY2, stroke);

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    public Icon getParaglidingBadgeIcon(String altLabel, boolean armed) {
        String key = "pg-" + (altLabel != null ? altLabel : "") + "-" + armed;
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = 54;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size / 2f;
        float cy = size / 2f;

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(armed ? 0xFF7C2D12 : 0xFF083344);
        c.drawCircle(cx, cy, 23f, bg);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3.2f);
        ring.setColor(armed ? 0xFFFB923C : 0xFF22D3EE);
        c.drawCircle(cx, cy, 22f, ring);

        Paint wing = new Paint(Paint.ANTI_ALIAS_FLAG);
        wing.setStyle(Paint.Style.FILL);
        wing.setColor(0xFF67E8F9);
        RectF arc = new RectF(cx - 14f, cy - 13f, cx + 14f, cy + 5f);
        c.drawArc(arc, 190f, 160f, true, wing);

        Paint lines = new Paint(Paint.ANTI_ALIAS_FLAG);
        lines.setColor(Color.WHITE);
        lines.setStrokeWidth(1.8f);
        c.drawLine(cx - 11f, cy - 4f, cx, cy + 10f, lines);
        c.drawLine(cx + 11f, cy - 4f, cx, cy + 10f, lines);
        c.drawCircle(cx, cy + 11f, 3f, lines);

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    public Icon getProhibitionCenterIcon(boolean armed) {
        String key = armed ? "prohib-armed" : "prohib";
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = 64;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size / 2f;
        float cy = size / 2f;
        float r = size / 2f - 4f;

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(armed ? 0xFF991B1B : 0xFF450A0A);
        c.drawCircle(cx, cy, r, bg);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(4.5f);
        ring.setColor(armed ? 0xFFFACC15 : 0xFFFF1744);
        c.drawCircle(cx, cy, r - 2f, ring);

        Paint slash = new Paint(Paint.ANTI_ALIAS_FLAG);
        slash.setColor(0xFFFF1744);
        slash.setStrokeWidth(4.0f);
        c.drawLine(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f, slash);

        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(14f);
        c.drawText("NO FLY", cx, cy + 5f, text);

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    /**
     * Hardware-rotated North-pointing (0 deg = up) ADS-B aircraft or helicopter icon.
     * Color-coded by altitude risk for drone operators:
     *   - Low or unknown airborne altitude (<= 3,000 ft / Unknown): Amber/Orange (#F97316)
     *   - Normal airborne (> 3,000 ft):                             Lime-Green (#A3E635)
     *   - On Ground:                                                Slate Gray (#94A3B8)
     */
    public Icon getAdsbAircraftIcon(boolean helicopter, boolean lowAltitude, boolean onGround) {
        String key = "adsb-" + (helicopter ? "h" : "p") + "-" + (onGround ? "g" : (lowAltitude ? "lo" : "hi"));
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = 56;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size / 2f;
        float cy = size / 2f;

        int fillColor = onGround ? 0xFF94A3B8 : (lowAltitude ? 0xFFF97316 : 0xFFA3E635);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(fillColor);

        Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2.4f);
        outline.setStrokeJoin(Paint.Join.ROUND);
        outline.setColor(0xEE0B1219);

        if (helicopter) {
            // Helicopter fuselage pointing North
            RectF body = new RectF(cx - 5.5f, cy - 12f, cx + 5.5f, cy + 5f);
            c.drawOval(body, fill);
            c.drawOval(body, outline);
            // Tail boom + tail rotor
            Paint boom = new Paint(Paint.ANTI_ALIAS_FLAG);
            boom.setColor(fillColor);
            boom.setStrokeWidth(3.2f);
            c.drawLine(cx, cy + 4f, cx, cy + 20f, boom);
            c.drawLine(cx - 5f, cy + 19f, cx + 5f, cy + 19f, boom);
            // Main rotor X-blades
            Paint rotor = new Paint(Paint.ANTI_ALIAS_FLAG);
            rotor.setColor(0xFFFFFFFF);
            rotor.setStrokeWidth(2.4f);
            c.drawLine(cx - 15f, cy - 15f, cx + 15f, cy + 9f, rotor);
            c.drawLine(cx + 15f, cy - 15f, cx - 15f, cy + 9f, rotor);
            c.drawCircle(cx, cy - 3f, 3.2f, outline);
        } else {
            // Swept-wing jet silhouette pointing North (0 deg = up)
            Path plane = new Path();
            plane.moveTo(cx, 5f);                  // nose
            plane.lineTo(cx + 3.8f, 16f);          // right fuselage
            plane.lineTo(cx + 22f, 29f);           // right wingtip
            plane.lineTo(cx + 22f, 34f);           // right wing trailing edge
            plane.lineTo(cx + 4f, 29f);            // right wing root
            plane.lineTo(cx + 3.2f, 41f);          // right aft fuselage
            plane.lineTo(cx + 11f, 47f);           // right tailplane
            plane.lineTo(cx + 11f, 50.5f);
            plane.lineTo(cx, 47.5f);               // tail center
            plane.lineTo(cx - 11f, 50.5f);
            plane.lineTo(cx - 11f, 47f);           // left tailplane
            plane.lineTo(cx - 3.2f, 41f);          // left aft fuselage
            plane.lineTo(cx - 4f, 29f);            // left wing root
            plane.lineTo(cx - 22f, 34f);           // left wing trailing edge
            plane.lineTo(cx - 22f, 29f);           // left wingtip
            plane.lineTo(cx - 3.8f, 16f);          // left fuselage
            plane.close();

            c.drawPath(plane, fill);
            c.drawPath(plane, outline);
        }

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    /**
     * Special high-visibility Hong Kong Government Flying Service (GFS) markers
     * rotated North-up (0 deg = up) in GFS SAR livery (Crimson Red + White + SAR Yellow halo).
     * Three distinct silhouettes for the GFS fleet:
     *   - HELICOPTER: Airbus H175 (B-LVD..B-LVJ)
     *   - JET:        Bombardier Challenger 605 (B-LVA, B-LVB)
     *   - PROP:       Diamond DA42 NG Twin Star (B-LVC)
     */
    public Icon getGfsAircraftIcon(AdsbAircraft.GfsAirframeType type, boolean onGround) {
        String key = "gfs-" + (type != null ? type.name() : "JET") + "-" + (onGround ? "g" : "air");
        Icon cached = cache.get(key);
        if (cached != null) return cached;

        int size = 68;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float cx = size / 2f;
        float cy = size / 2f;

        // Tactical SAR halo badge so GFS aircraft stand out from all civil traffic
        Paint haloBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        haloBg.setStyle(Paint.Style.FILL);
        haloBg.setColor(onGround ? 0xAA0F172A : 0xD40B1219);
        c.drawCircle(cx, cy, 30.5f, haloBg);

        Paint innerRedRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        innerRedRing.setStyle(Paint.Style.STROKE);
        innerRedRing.setStrokeWidth(3.2f);
        innerRedRing.setColor(onGround ? 0xFF991B1B : 0xFFDC2626);
        c.drawCircle(cx, cy, 27.0f, innerRedRing);

        Paint outerYellowRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        outerYellowRing.setStyle(Paint.Style.STROKE);
        outerYellowRing.setStrokeWidth(2.6f);
        outerYellowRing.setColor(onGround ? 0xB8F59E0B : 0xFFFACC15);
        c.drawCircle(cx, cy, 30.2f, outerYellowRing);

        int redFill = onGround ? 0xFFB91C1C : 0xFFEF4444;
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(redFill);

        Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2.0f);
        outline.setStrokeJoin(Paint.Join.ROUND);
        outline.setColor(Color.WHITE);

        Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
        accent.setStyle(Paint.Style.STROKE);
        accent.setStrokeCap(Paint.Cap.ROUND);
        accent.setColor(Color.WHITE);

        if (type == AdsbAircraft.GfsAirframeType.HELICOPTER) {
            // GFS Airbus H175 Helicopter pointing North
            RectF fuselage = new RectF(cx - 5.5f, cy - 13f, cx + 5.5f, cy + 5.5f);
            c.drawOval(fuselage, fill);
            c.drawOval(fuselage, outline);

            // White SAR nose stripe
            Paint nose = new Paint(Paint.ANTI_ALIAS_FLAG);
            nose.setColor(Color.WHITE);
            c.drawCircle(cx, cy - 8.5f, 2.2f, nose);

            // Tail boom & horizontal stabilizer
            Paint boom = new Paint(Paint.ANTI_ALIAS_FLAG);
            boom.setColor(redFill);
            boom.setStrokeWidth(3.4f);
            boom.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(cx, cy + 5f, cx, cy + 21f, boom);
            c.drawLine(cx - 6f, cy + 19.5f, cx + 6f, cy + 19.5f, boom);

            // Crisp white 4-blade X-rotor + SAR yellow rotor hub
            accent.setStrokeWidth(2.6f);
            c.drawLine(cx - 16f, cy - 16f, cx + 16f, cy + 10f, accent);
            c.drawLine(cx + 16f, cy - 16f, cx - 16f, cy + 10f, accent);

            Paint hub = new Paint(Paint.ANTI_ALIAS_FLAG);
            hub.setColor(0xFFFACC15);
            c.drawCircle(cx, cy - 3f, 3.4f, hub);
        } else if (type == AdsbAircraft.GfsAirframeType.PROP) {
            // GFS Diamond DA42 NG Twin-Prop Patrol Aircraft (high-aspect straight wing + twin nacelles + T-tail)
            Path prop = new Path();
            prop.moveTo(cx, 12f);                  // nose
            prop.lineTo(cx + 3.0f, 24f);           // right fuselage
            prop.lineTo(cx + 22.5f, 26f);          // right straight wingtip
            prop.lineTo(cx + 22.5f, 30.5f);        // right wing trailing edge
            prop.lineTo(cx + 3.0f, 31.5f);         // right wing root
            prop.lineTo(cx + 2.2f, 47.5f);         // right aft fuselage
            prop.lineTo(cx + 9.5f, 49.5f);         // right T-tail
            prop.lineTo(cx + 9.5f, 52.5f);
            prop.lineTo(cx, 51.0f);                // tail center
            prop.lineTo(cx - 9.5f, 52.5f);
            prop.lineTo(cx - 9.5f, 49.5f);         // left T-tail
            prop.lineTo(cx - 2.2f, 47.5f);         // left aft fuselage
            prop.lineTo(cx - 3.0f, 31.5f);         // left wing root
            prop.lineTo(cx - 22.5f, 30.5f);        // left wing trailing edge
            prop.lineTo(cx - 22.5f, 26f);          // left straight wingtip
            prop.lineTo(cx - 3.0f, 24f);           // left fuselage
            prop.close();
            c.drawPath(prop, fill);
            c.drawPath(prop, outline);

            // Twin wing-mounted engine nacelles + prop discs (SAR yellow)
            Paint nacelle = new Paint(Paint.ANTI_ALIAS_FLAG);
            nacelle.setColor(0xFFFACC15);
            c.drawRect(cx - 11.5f, 22.5f, cx - 8.0f, 31.0f, nacelle);
            c.drawRect(cx + 8.0f, 22.5f, cx + 11.5f, 31.0f, nacelle);
            accent.setStrokeWidth(2.0f);
            c.drawLine(cx - 13f, 22f, cx - 6.5f, 22f, accent);
            c.drawLine(cx + 6.5f, 22f, cx + 13f, 22f, accent);
        } else {
            // GFS Bombardier Challenger 605 SAR Jet (swept wings + aft engines + T-tail)
            Path jet = new Path();
            jet.moveTo(cx, 11f);                   // nose
            jet.lineTo(cx + 3.4f, 21f);            // right fuselage
            jet.lineTo(cx + 21f, 33f);             // right swept wingtip
            jet.lineTo(cx + 21f, 37.5f);           // right wing trailing edge
            jet.lineTo(cx + 3.6f, 33.5f);          // right wing root
            jet.lineTo(cx + 3.0f, 45.5f);          // right aft fuselage
            jet.lineTo(cx + 10.5f, 50.5f);         // right T-tail
            jet.lineTo(cx + 10.5f, 54.0f);
            jet.lineTo(cx, 51.0f);                 // tail center
            jet.lineTo(cx - 10.5f, 54.0f);
            jet.lineTo(cx - 10.5f, 50.5f);         // left T-tail
            jet.lineTo(cx - 3.0f, 45.5f);          // left aft fuselage
            jet.lineTo(cx - 3.6f, 33.5f);          // left wing root
            jet.lineTo(cx - 21f, 37.5f);           // left wing trailing edge
            jet.lineTo(cx - 21f, 33f);             // left swept wingtip
            jet.lineTo(cx - 3.4f, 21f);            // left fuselage
            jet.close();
            c.drawPath(jet, fill);
            c.drawPath(jet, outline);

            // SAR yellow fuselage stripe accent
            Paint stripe = new Paint(Paint.ANTI_ALIAS_FLAG);
            stripe.setColor(0xFFFACC15);
            stripe.setStrokeWidth(2.2f);
            c.drawLine(cx, 17f, cx, 47f, stripe);
        }

        Icon icon = buildIcon(bmp, size, size);
        bmp.recycle();
        cache.put(key, icon);
        return icon;
    }

    private static Icon buildIcon(Bitmap bmp, int widthPx, int heightPx) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos);
        String uri = "base64://" + Base64.encodeToString(
                baos.toByteArray(), Base64.NO_WRAP | Base64.URL_SAFE);
        return new Icon.Builder()
                .setImageUri(0, uri)
                .setSize(widthPx, heightPx)
                .setAnchor(widthPx / 2, heightPx / 2)
                .build();
    }
}
