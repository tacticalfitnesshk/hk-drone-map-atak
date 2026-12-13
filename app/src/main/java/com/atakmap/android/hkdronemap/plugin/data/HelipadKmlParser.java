package com.atakmap.android.hkdronemap.plugin.data;

import com.atakmap.android.hkdronemap.plugin.model.HelipadItem;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Parses the user-supplied Helipads.kml into HelipadItem records.
 * Uses standard JDK DOM (javax.xml.parsers) so it runs identically on Android and JVM unit tests.
 */
public final class HelipadKmlParser {

    private HelipadKmlParser() {}

    public static List<HelipadItem> parse(InputStream inputStream) throws Exception {
        List<HelipadItem> items = new ArrayList<>();
        if (inputStream == null) return items;

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(new InputSource(new InputStreamReader(inputStream, StandardCharsets.UTF_8)));

        NodeList placemarks = doc.getElementsByTagNameNS("*", "Placemark");
        if (placemarks.getLength() == 0) {
            placemarks = doc.getElementsByTagName("Placemark");
        }

        for (int i = 0; i < placemarks.getLength(); i++) {
            Node node = placemarks.item(i);
            if (!(node instanceof Element)) continue;
            Element pm = (Element) node;

            String pmId = pm.getAttribute("id");
            String name = getFirstChildText(pm, "name");
            if (name == null || name.trim().isEmpty()) {
                name = "Helipad #" + (i + 1);
            } else {
                name = name.trim();
            }

            Map<String, String> simpleData = new HashMap<>();
            NodeList sdList = pm.getElementsByTagNameNS("*", "SimpleData");
            if (sdList.getLength() == 0) {
                sdList = pm.getElementsByTagName("SimpleData");
            }
            for (int j = 0; j < sdList.getLength(); j++) {
                Node sdNode = sdList.item(j);
                if (sdNode instanceof Element) {
                    Element sdEl = (Element) sdNode;
                    String key = sdEl.getAttribute("name");
                    String val = sdEl.getTextContent();
                    if (key != null && !key.isEmpty() && val != null) {
                        simpleData.put(key, val.trim());
                    }
                }
            }

            double lat = parseDoubleOrNaN(simpleData.get("latitude_deg"));
            double lon = parseDoubleOrNaN(simpleData.get("longitude_deg"));

            if (Double.isNaN(lat) || Double.isNaN(lon)) {
                String coordsText = getDescendantText(pm, "coordinates");
                if (coordsText != null && !coordsText.isEmpty()) {
                    String[] parts = coordsText.trim().split("[,\\s]+");
                    if (parts.length >= 2) {
                        lon = parseDoubleOrNaN(parts[0]);
                        lat = parseDoubleOrNaN(parts[1]);
                    }
                }
            }

            if (Double.isNaN(lat) || Double.isNaN(lon)) continue;

            int elevFt = Integer.MIN_VALUE;
            String elevStr = simpleData.get("elevation_ft");
            if (elevStr != null && !elevStr.isEmpty()) {
                try {
                    elevFt = (int) Math.round(Double.parseDouble(elevStr));
                } catch (NumberFormatException ignored) {}
            }

            String localCode = simpleData.getOrDefault("local_code", "");
            String type = simpleData.getOrDefault("type", "heliport");
            String rawId = simpleData.get("id");
            String uid = "hkdm-heli-" + (rawId != null && !rawId.isEmpty()
                    ? rawId
                    : (pmId != null && !pmId.isEmpty() ? pmId : String.valueOf(i + 1)));

            items.add(new HelipadItem(uid, name, localCode, type, lat, lon, elevFt));
        }

        return items;
    }

    private static String getFirstChildText(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n instanceof Element) {
                String ln = n.getLocalName() != null ? n.getLocalName() : n.getNodeName();
                if (localName.equals(ln)) {
                    return n.getTextContent();
                }
            }
        }
        return null;
    }

    private static String getDescendantText(Element parent, String localName) {
        NodeList list = parent.getElementsByTagNameNS("*", localName);
        if (list.getLength() == 0) {
            list = parent.getElementsByTagName(localName);
        }
        return list.getLength() > 0 ? list.item(0).getTextContent() : null;
    }

    private static double parseDoubleOrNaN(String s) {
        if (s == null || s.trim().isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
