package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.LatLon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Douglas-Peucker polygon ring simplifier so dense CAD RFZ polygons
 * (up to 13,321 vertices) render and geofence quickly in ATAK's SpatialCalculator.
 */
public final class PolygonSimplifier {

    private PolygonSimplifier() {}

    /**
     * Strips trailing duplicate closing vertex (if equal to first vertex) and
     * applies Douglas-Peucker simplification when vertex count exceeds maxVerticesBeforeSimplify.
     *
     * @param rawRing input ring in WGS84
     * @param toleranceDeg simplification tolerance in degrees (~0.00014 deg ≈ 15 m in HK)
     * @param maxVerticesBeforeSimplify rings at or below this size are kept exact
     * @return non-closed ring with >= 3 vertices (ATAK's ClosedShapeGeoFenceMonitor closes it)
     */
    public static List<LatLon> cleanAndSimplifyRing(
            List<LatLon> rawRing,
            double toleranceDeg,
            int maxVerticesBeforeSimplify) {
        if (rawRing == null || rawRing.size() < 3) {
            return new ArrayList<>();
        }
        List<LatLon> ring = new ArrayList<>(rawRing.size());
        for (LatLon pt : rawRing) {
            if (ring.isEmpty()) {
                ring.add(pt);
            } else {
                LatLon prev = ring.get(ring.size() - 1);
                if (Math.abs(pt.lat - prev.lat) > 1e-7 || Math.abs(pt.lon - prev.lon) > 1e-7) {
                    ring.add(pt);
                }
            }
        }
        if (ring.size() > 3) {
            LatLon first = ring.get(0);
            LatLon last = ring.get(ring.size() - 1);
            if (Math.abs(first.lat - last.lat) < 1e-7 && Math.abs(first.lon - last.lon) < 1e-7) {
                ring.remove(ring.size() - 1);
            }
        }
        if (ring.size() <= maxVerticesBeforeSimplify || ring.size() <= 4) {
            return ring;
        }
        List<LatLon> simplified = douglasPeucker(ring, toleranceDeg);
        return simplified.size() >= 3 ? simplified : ring;
    }

    private static List<LatLon> douglasPeucker(List<LatLon> pts, double tolDeg) {
        int n = pts.size();
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        double tolSq = tolDeg * tolDeg;

        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{0, n - 1});

        while (!stack.isEmpty()) {
            int[] seg = stack.pop();
            int start = seg[0];
            int end = seg[1];
            if (end - start <= 1) continue;

            LatLon a = pts.get(start);
            LatLon b = pts.get(end);
            double dx = b.lon - a.lon;
            double dy = b.lat - a.lat;
            double segLenSq = dx * dx + dy * dy;

            double maxDistSq = -1.0;
            int maxIdx = -1;
            for (int i = start + 1; i < end; i++) {
                LatLon p = pts.get(i);
                double distSq;
                if (segLenSq == 0.0) {
                    double px = p.lon - a.lon;
                    double py = p.lat - a.lat;
                    distSq = px * px + py * py;
                } else {
                    double t = ((p.lon - a.lon) * dx + (p.lat - a.lat) * dy) / segLenSq;
                    if (t < 0.0) t = 0.0;
                    else if (t > 1.0) t = 1.0;
                    double projX = a.lon + t * dx;
                    double projY = a.lat + t * dy;
                    double px = p.lon - projX;
                    double py = p.lat - projY;
                    distSq = px * px + py * py;
                }
                if (distSq > maxDistSq) {
                    maxDistSq = distSq;
                    maxIdx = i;
                }
            }

            if (maxDistSq > tolSq && maxIdx != -1) {
                keep[maxIdx] = true;
                stack.push(new int[]{start, maxIdx});
                stack.push(new int[]{maxIdx, end});
            }
        }

        List<LatLon> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (keep[i]) out.add(pts.get(i));
        }
        return out;
    }
}
