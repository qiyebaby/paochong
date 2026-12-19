package com.running.studio.activity.route;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * TCX / GPX parser producing the same normalized {@link FitRouteParser.Route}
 * shape as FIT, so route / samples / laps persistence is shared.
 * Namespace-agnostic (matches local names) and XXE-hardened.
 */
public final class XmlRouteParser {
    private record RawPoint(Instant time, Double lat, Double lon, Double altitudeM,
                            Double distanceM, Integer heartRate, Integer cadence, Integer powerW, Double speedMps) {}

    public FitRouteParser.Route parseTcx(byte[] bytes) {
        return parseTcxActivities(bytes).get(0);
    }

    /** Multi-activity TCX files must become separate records, never one merged run. */
    public List<FitRouteParser.Route> parseTcxActivities(byte[] bytes) {
        Document doc = document(bytes, "TCX");
        List<Element> activities = descendants(doc.getDocumentElement(), "Activity");
        if (activities.isEmpty()) throw invalid("TCX", "缺少 Activity 节点");
        String creator = doc.getDocumentElement().getAttribute("creator");
        List<FitRouteParser.Route> routes = new ArrayList<>();
        for (Element activity : activities) routes.add(parseTcxActivity(activity, creator));
        return routes;
    }

    private FitRouteParser.Route parseTcxActivity(Element activity, String creator) {
        String sport = activity.getAttribute("Sport");
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        List<List<RawPoint>> lapPoints = new ArrayList<>();
        double calories = 0; boolean hasCalories = false;
        double activityCalories = 0; boolean hasActivityCalories = false;
        double hrWeighted = 0, hrSeconds = 0, totalSteps = 0, cadWeighted = 0, cadSeconds = 0;
        {
            // Mi Fitness puts a non-standard total <Calories> directly under
            // Activity (718) while Lap carries active calories (597).
            Double actCal = number(childText(activity, "Calories"));
            if (actCal != null) { activityCalories += actCal; hasActivityCalories = true; }
            for (Element lapEl : children(activity, "Lap")) {
                List<RawPoint> points = new ArrayList<>();
                for (Element tp : descendants(lapEl, "Trackpoint")) points.add(tcxPoint(tp));
                lapPoints.add(points);
                Double seconds = number(childText(lapEl, "TotalTimeSeconds"));
                Double distance = number(childText(lapEl, "DistanceMeters"));
                Double cal = number(childText(lapEl, "Calories"));
                if (cal != null) { calories += cal; hasCalories = true; }
                // Standard TCX: AverageHeartRateBpm/Value. Mi Fitness instead
                // writes a flat lap-level <HeartRateBpm>154</HeartRateBpm> summary
                // (trackpoints carry no heart rate at all).
                Integer avgHr = intNumber(descendantText(lapEl, "AverageHeartRateBpm", "Value"));
                if (avgHr == null) avgHr = intNumber(childText(lapEl, "HeartRateBpm"));
                Integer maxHr = intNumber(descendantText(lapEl, "MaximumHeartRateBpm", "Value"));
                Integer cadence = intNumber(childText(lapEl, "Cadence"));
                Double steps = number(childText(lapEl, "Steps"));
                if (steps != null && steps > 0) totalSteps += steps;
                if (cadence == null && steps != null && steps > 0 && seconds != null && seconds > 0)
                    cadence = (int) Math.round(steps / (seconds / 60.0));
                Double avgPower = firstNumber(descendantText(lapEl, "AvgWatts"), descendantText(lapEl, "Watts"));
                Instant start = instant(lapEl.getAttribute("StartTime"));
                if (start == null && !points.isEmpty()) start = points.get(0).time();
                Instant end = start != null && seconds != null ? start.plusMillis(Math.round(seconds * 1000))
                        : (!points.isEmpty() ? points.get(points.size() - 1).time() : null);
                if (distance == null) distance = spanDistance(points);
                if (seconds == null && start != null && end != null)
                    seconds = (double) Math.max(0, end.getEpochSecond() - start.getEpochSecond());
                if (avgHr != null && seconds != null && seconds > 0) { hrWeighted += avgHr * seconds; hrSeconds += seconds; }
                Integer lapCadence = cadence != null ? cadence : avgCadence(points);
                if (lapCadence != null && seconds != null && seconds > 0) { cadWeighted += lapCadence * seconds; cadSeconds += seconds; }
                laps.add(new FitRouteParser.Lap(laps.size() + 1, start, end, distance, seconds, 0,
                        avgHr != null ? avgHr : avgHr(points), maxHr != null ? maxHr : maxHr(points),
                        cadence != null ? cadence : avgCadence(points), avgPower,
                        ascent(points), descent(points)));
            }
        }
        List<RawPoint> all = lapPoints.stream().flatMap(List::stream).toList();
        if (all.isEmpty()) throw invalid("TCX", "缺少 Trackpoint 采样点");
        Map<String, Double> summary = new LinkedHashMap<>();
        double lapDistance = laps.stream().map(FitRouteParser.Lap::distanceM).filter(v -> v != null).mapToDouble(Double::doubleValue).sum();
        double lapSeconds = laps.stream().map(FitRouteParser.Lap::seconds).filter(v -> v != null).mapToDouble(Double::doubleValue).sum();
        if (lapDistance > 0) summary.put("distanceM", lapDistance);
        if (lapSeconds > 0) { summary.put("durationS", lapSeconds); summary.put("movingDurationS", lapSeconds); }
        if (hasCalories) summary.put("calories", calories);
        else if (hasActivityCalories) summary.put("calories", activityCalories);
        if (hrSeconds > 0) summary.put("averageHeartRate", Math.round(hrWeighted / hrSeconds) * 1.0);
        if (cadSeconds > 0) {
            double cad = cadWeighted / cadSeconds;
            summary.put("averageCadence", Math.round(cad < 120 ? cad * 2 : cad) * 1.0);
        }
        if (totalSteps > 0 && lapSeconds > 0) {
            summary.put("averageCadence", Math.round(totalSteps / (lapSeconds / 60.0)) * 1.0);
            if (lapDistance > 0) summary.put("averageStrideLengthM", lapDistance / totalSteps);
            summary.put("totalSteps", totalSteps);
        }
        if (creator != null && creator.toLowerCase(Locale.ROOT).contains("mi fitness"))
            summary.put("manufacturer", 575.0); // Xiaomi, for preview device label
        putSport(summary, sport);
        // Mi Fitness writes one whole-activity Lap; a single long lap gives no
        // per-kilometre splits, so derive kilometre laps from the trackpoints.
        boolean singleLongLap = laps.size() == 1 && lapDistance > 2000;
        return build(all, singleLongLap ? null : laps, summary, "TCX");
    }

    public FitRouteParser.Route parseGpx(byte[] bytes) {
        Document doc = document(bytes, "GPX");
        Element root = doc.getDocumentElement();
        if (!"gpx".equals(local(root))) throw invalid("GPX", "根节点不是 gpx");
        List<List<RawPoint>> segmentPoints = new ArrayList<>();
        List<Element> tracks = descendants(root, "trk");
        String sport = null;
        if (tracks.isEmpty()) throw invalid("GPX", "缺少 trk 轨迹");
        for (Element trk : tracks) {
            if (sport == null) sport = childText(trk, "type");
            List<Element> segs = children(trk, "trkseg");
            if (segs.isEmpty()) segs = List.of(trk);
            for (Element seg : segs) {
                List<RawPoint> points = new ArrayList<>();
                for (Element pt : descendants(seg, "trkpt")) points.add(gpxPoint(pt));
                if (!points.isEmpty()) segmentPoints.add(points);
            }
        }
        List<RawPoint> all = segmentPoints.stream().flatMap(List::stream).toList();
        if (all.isEmpty()) throw invalid("GPX", "缺少 trkpt 轨迹点");
        Map<String, Double> summary = new LinkedHashMap<>();
        // Mi Fitness GPX 1.0: trkpt carries only lat/lon/time (no ele/hr) and the
        // authoritative totals live in trk/extensions; GPS jitter inflates the
        // haversine track length well past totalDistance, so prefer the file totals.
        double extDistance = 0, extClimb = 0, extDecrease = 0;
        boolean hasClimb = false, hasDecrease = false;
        for (Element trk : tracks) {
            for (Element ext : children(trk, "extensions")) {
                Double d = number(childText(ext, "totalDistance"));
                if (d != null && d > 0) extDistance += d;
                Double climb = firstNumber(childText(ext, "cumulativeClimb"), childText(ext, "totalAscent"));
                if (climb != null && climb >= 0) { extClimb += climb; hasClimb = true; }
                Double decrease = firstNumber(childText(ext, "cumulativeDecrease"), childText(ext, "totalDescent"));
                if (decrease != null && decrease >= 0) { extDecrease += decrease; hasDecrease = true; }
            }
            if (sport == null) sport = childText(trk, "name");
        }
        if (sport == null) sport = childText(root, "name");
        if (extDistance > 0) summary.put("distanceM", extDistance);
        // Mi Fitness GPX declares cumulativeClimb/Decrease as 0.0 with no ele
        // samples at all: that is "not provided", not a measured flat course.
        boolean hasAltitude = all.stream().anyMatch(pt -> pt.altitudeM() != null);
        if (hasClimb && (extClimb > 0 || hasAltitude)) summary.put("totalAscent", extClimb);
        if (hasDecrease && (extDecrease > 0 || hasAltitude)) summary.put("totalDescentM", extDecrease);
        putSport(summary, sport);
        // Laps are derived per kilometre from cumulative distance in build().
        return build(all, null, summary, "GPX");
    }

    // ---- point extraction ----

    private RawPoint tcxPoint(Element tp) {
        Double lat = number(descendantText(tp, "Position", "LatitudeDegrees"));
        Double lon = number(descendantText(tp, "Position", "LongitudeDegrees"));
        Integer hr = intNumber(descendantText(tp, "HeartRateBpm", "Value"));
        Double speed = firstNumber(descendantText(tp, "Speed"), null);
        Integer power = intNumber(firstText(descendantText(tp, "Watts"), descendantText(tp, "Power")));
        return new RawPoint(instant(childText(tp, "Time")), validLat(lat), validLon(lon),
                number(childText(tp, "AltitudeMeters")), number(childText(tp, "DistanceMeters")),
                hr, intNumber(childText(tp, "Cadence")), power, speed);
    }

    private RawPoint gpxPoint(Element pt) {
        Double lat = number(pt.getAttribute("lat"));
        Double lon = number(pt.getAttribute("lon"));
        Integer hr = intNumber(firstText(descendantText(pt, "hr"), descendantText(pt, "heartRate"),
                descendantText(pt, "HeartRate")));
        Integer cadence = intNumber(firstText(descendantText(pt, "cad"), descendantText(pt, "cadence"),
                descendantText(pt, "Cadence")));
        Integer power = intNumber(firstText(descendantText(pt, "power"), descendantText(pt, "Power"),
                descendantText(pt, "watts")));
        Double speed = number(descendantText(pt, "speed"));
        return new RawPoint(instant(childText(pt, "time")), validLat(lat), validLon(lon),
                number(childText(pt, "ele")), null, hr, cadence, power, speed);
    }

    // ---- shared route assembly ----

    private FitRouteParser.Route build(List<RawPoint> raw, List<FitRouteParser.Lap> givenLaps,
                                       Map<String, Double> summary, String format) {
        List<RawPoint> points = new ArrayList<>(raw);
        points.removeIf(p -> p.time() == null);
        if (points.isEmpty()) throw invalid(format, "采样点缺少时间");
        points.sort((a, b) -> a.time().compareTo(b.time()));
        if (points.size() > 400_000) throw invalid(format, "采样记录过多");

        // Cumulative distance: file value when present (offset-corrected on reset),
        // otherwise haversine between consecutive GPS points.
        double[] cumulative = new double[points.size()];
        double haversineTotal = 0, offset = 0; Double prevFile = null; RawPoint prevGps = null;
        for (int i = 0; i < points.size(); i++) {
            RawPoint p = points.get(i);
            if (p.lat() != null && p.lon() != null) {
                if (prevGps != null) haversineTotal += haversine(prevGps, p);
                prevGps = p;
            }
            if (p.distanceM() != null && p.distanceM() >= 0) {
                if (prevFile != null && p.distanceM() < prevFile - 1) offset += prevFile;
                prevFile = p.distanceM();
                cumulative[i] = offset + p.distanceM();
            } else {
                cumulative[i] = Math.max(haversineTotal, i > 0 ? cumulative[i - 1] : 0);
            }
            if (i > 0 && cumulative[i] < cumulative[i - 1]) cumulative[i] = cumulative[i - 1];
        }
        // When the file declares an authoritative total (Mi Fitness totalDistance)
        // but points carry no distance, scale the GPS-derived cumulative curve to
        // it so laps / pace agree with the headline distance instead of jitter.
        Double declared = summary.get("distanceM");
        boolean pointsHaveDistance = points.stream().anyMatch(p -> p.distanceM() != null);
        if (declared != null && declared > 0 && !pointsHaveDistance
                && cumulative[cumulative.length - 1] > 0) {
            double ratio = declared / cumulative[cumulative.length - 1];
            if (ratio >= 0.5 && ratio <= 2.0)
                for (int i = 0; i < cumulative.length; i++) cumulative[i] *= ratio;
        }

        // Derived pace (no speed field): 10s window, then rolling-median
        // smoothing so 1s GPS jitter (Mi Fitness) cannot create 3'33"/km
        // spikes in a 6'55"/km run. Device speed values are kept as-is.
        Double[] paces = new Double[points.size()];
        for (int i = 0; i < points.size(); i++) {
            RawPoint p = points.get(i);
            if (p.speedMps() != null && p.speedMps() > 0.2) { paces[i] = 1000.0 / p.speedMps(); continue; }
            if (i == 0) continue;
            int j = i - 1;
            while (j > 0 && p.time().getEpochSecond() - points.get(j).time().getEpochSecond() < 10) j--;
            long dt = p.time().getEpochSecond() - points.get(j).time().getEpochSecond();
            double dd = cumulative[i] - cumulative[j];
            if (dt > 0 && dt <= 120 && dd > 0) paces[i] = 1000.0 / (dd / dt);
        }
        if (points.stream().noneMatch(p -> p.speedMps() != null && p.speedMps() > 0.2)) {
            Double[] smoothed = new Double[paces.length];
            for (int i = 0; i < paces.length; i++) {
                if (paces[i] == null) continue;
                List<Double> window = new ArrayList<>();
                for (int k = Math.max(0, i - 15); k <= Math.min(paces.length - 1, i + 15); k++)
                    if (paces[k] != null) window.add(paces[k]);
                window.sort(Double::compareTo);
                smoothed[i] = window.isEmpty() ? paces[i] : window.get(window.size() / 2);
            }
            paces = smoothed;
        }
        List<FitRouteParser.Sample> samples = new ArrayList<>();
        List<List<FitRouteParser.Point>> segments = new ArrayList<>();
        List<FitRouteParser.Point> segment = new ArrayList<>();
        int pointCount = 0;
        for (int i = 0; i < points.size(); i++) {
            RawPoint p = points.get(i);
            Double pace = paces[i];
            samples.add(new FitRouteParser.Sample(p.time(), cumulative[i], pace, p.heartRate(),
                    p.cadence(), p.altitudeM(), p.lat(), p.lon(), p.powerW(), null));
            if (p.lat() == null || p.lon() == null) {
                if (!segment.isEmpty()) { segments.add(segment); segment = new ArrayList<>(); }
                continue;
            }
            if (i > 0 && p.time().getEpochSecond() - points.get(i - 1).time().getEpochSecond() > 300
                    && !segment.isEmpty()) { segments.add(segment); segment = new ArrayList<>(); }
            segment.add(new FitRouteParser.Point(p.lat(), p.lon()));
            pointCount++;
        }
        if (!segment.isEmpty()) segments.add(segment);
        List<List<FitRouteParser.Point>> sampled = new ArrayList<>();
        for (List<FitRouteParser.Point> seg : segments) {
            int limit = Math.max(2, (int) Math.ceil(seg.size() * 1500.0 / Math.max(1, pointCount)));
            sampled.add(sample(seg, limit));
        }

        Instant startedAt = points.get(0).time();
        Instant endedAt = points.get(points.size() - 1).time();
        double totalDistance = cumulative[cumulative.length - 1];
        if (!summary.containsKey("distanceM") && totalDistance > 0) summary.put("distanceM", totalDistance);
        if (!summary.containsKey("durationS") && endedAt.isAfter(startedAt))
            summary.put("durationS", (double) (endedAt.getEpochSecond() - startedAt.getEpochSecond()));
        Integer avgHr = avgHr(points), maxHr = maxHr(points), avgCad = avgCadence(points);
        if (avgHr != null) summary.putIfAbsent("averageHeartRate", avgHr.doubleValue());
        if (maxHr != null) summary.putIfAbsent("maxHeartRate", maxHr.doubleValue());
        if (avgCad != null) summary.putIfAbsent("averageCadence", avgCad < 120 ? avgCad * 2.0 : avgCad.doubleValue());
        var powers = points.stream().map(RawPoint::powerW).filter(v -> v != null && v > 0).toList();
        if (!powers.isEmpty()) summary.putIfAbsent("averagePowerW",
                powers.stream().mapToInt(Integer::intValue).average().orElse(0));
        Double asc = ascent(points), desc = descent(points);
        if (asc != null) summary.putIfAbsent("totalAscent", asc);
        if (desc != null) summary.putIfAbsent("totalDescentM", desc);

        List<FitRouteParser.Lap> laps = givenLaps != null && !givenLaps.isEmpty()
                ? givenLaps : kilometreLaps(points, cumulative);
        return new FitRouteParser.Route(List.copyOf(sampled), pointCount, startedAt, endedAt,
                List.copyOf(samples), List.copyOf(laps), Map.copyOf(summary));
    }

    private List<FitRouteParser.Lap> kilometreLaps(List<RawPoint> points, double[] cumulative) {
        List<FitRouteParser.Lap> laps = new ArrayList<>();
        int start = 0; double boundary = 1000;
        for (int i = 1; i < points.size(); i++) {
            boolean last = i == points.size() - 1;
            if (cumulative[i] >= boundary || (last && cumulative[i] - cumulative[start] > 50)) {
                laps.add(lapSlice(laps.size() + 1, points, cumulative, start, i));
                start = i;
                while (boundary <= cumulative[i]) boundary += 1000;
                if (laps.size() >= 2000) break;
            }
        }
        return laps;
    }

    private FitRouteParser.Lap lapSlice(int index, List<RawPoint> points, double[] cumulative, int from, int to) {
        List<RawPoint> slice = points.subList(from, to + 1);
        double seconds = Math.max(0, points.get(to).time().getEpochSecond() - points.get(from).time().getEpochSecond());
        var powers = slice.stream().map(RawPoint::powerW).filter(v -> v != null && v > 0).toList();
        return new FitRouteParser.Lap(index, points.get(from).time(), points.get(to).time(),
                cumulative[to] - cumulative[from], seconds, 0, avgHr(slice), maxHr(slice),
                avgCadence(slice),
                powers.isEmpty() ? null : powers.stream().mapToInt(Integer::intValue).average().orElse(0),
                ascent(slice), descent(slice));
    }

    // ---- metrics helpers ----

    private static Integer avgHr(List<RawPoint> points) {
        var values = points.stream().map(RawPoint::heartRate).filter(v -> v != null && v > 0).toList();
        return values.isEmpty() ? null : (int) Math.round(values.stream().mapToInt(Integer::intValue).average().orElse(0));
    }
    private static Integer maxHr(List<RawPoint> points) {
        return points.stream().map(RawPoint::heartRate).filter(v -> v != null && v > 0)
                .max(Integer::compareTo).orElse(null);
    }
    private static Integer avgCadence(List<RawPoint> points) {
        var values = points.stream().map(RawPoint::cadence).filter(v -> v != null && v > 0).toList();
        return values.isEmpty() ? null : (int) Math.round(values.stream().mapToInt(Integer::intValue).average().orElse(0));
    }
    private static Double ascent(List<RawPoint> points) { return elevation(points, true); }
    private static Double descent(List<RawPoint> points) { return elevation(points, false); }
    private static Double elevation(List<RawPoint> points, boolean up) {
        // Hysteresis: only count once altitude moved >=1m from the reference,
        // so GPS jitter is ignored but gradual climbs still accumulate.
        double total = 0; Double reference = null; boolean any = false;
        for (RawPoint p : points) {
            if (p.altitudeM() == null) continue;
            any = true;
            if (reference == null) { reference = p.altitudeM(); continue; }
            double diff = p.altitudeM() - reference;
            if (up && diff >= 1) { total += diff; reference = p.altitudeM(); }
            else if (!up && diff <= -1) { total += -diff; reference = p.altitudeM(); }
            else if (up && diff <= -1 || !up && diff >= 1) reference = p.altitudeM();
        }
        return any ? total : null;
    }
    private static Double spanDistance(List<RawPoint> points) {
        double total = 0; RawPoint prev = null;
        for (RawPoint p : points) {
            if (p.lat() == null || p.lon() == null) continue;
            if (prev != null) total += haversine(prev, p);
            prev = p;
        }
        return total > 0 ? total : null;
    }
    private static double haversine(RawPoint a, RawPoint b) {
        double lat1 = Math.toRadians(a.lat()), lat2 = Math.toRadians(b.lat());
        double dLat = lat2 - lat1, dLon = Math.toRadians(b.lon() - a.lon());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371000.0 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }
    private static void putSport(Map<String, Double> summary, String sport) {
        if (sport == null) return;
        String value = sport.trim().toLowerCase(Locale.ROOT);
        if (value.contains("run") || value.contains("跑")) summary.put("sport", 1.0);
        else if (value.contains("bik") || value.contains("cycl") || value.contains("骑")) summary.put("sport", 2.0);
        else if (value.contains("walk") || value.contains("hik") || value.contains("步行")
                || value.contains("健走") || value.contains("徒步")) summary.put("sport", 11.0);
        else if (value.contains("swim") || value.contains("游泳")) summary.put("sport", 5.0);
    }

    // ---- XML helpers (XXE-hardened, local-name matching) ----

    private Document document(byte[] bytes, String format) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            throw invalid(format, "文件不是合法的 " + format + " XML");
        }
    }
    private static String local(Node node) {
        String name = node.getLocalName();
        if (name == null) {
            name = node.getNodeName();
            int colon = name.indexOf(':');
            if (colon >= 0) name = name.substring(colon + 1);
        }
        return name;
    }
    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++)
            if (nodes.item(i) instanceof Element el && local(el).equals(name)) result.add(el);
        return result;
    }
    private static List<Element> descendants(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        collect(parent, name, result);
        return result;
    }
    private static void collect(Element parent, String name, List<Element> result) {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element el) {
                if (local(el).equals(name)) result.add(el);
                collect(el, name, result);
            }
        }
    }
    private static String childText(Element parent, String name) {
        List<Element> found = children(parent, name);
        return found.isEmpty() ? null : text(found.get(0));
    }
    private static String descendantText(Element parent, String... path) {
        Element current = parent;
        for (int i = 0; i < path.length; i++) {
            List<Element> found = i == path.length - 1 && path.length > 1
                    ? children(current, path[i]) : descendants(current, path[i]);
            if (found.isEmpty()) return null;
            current = found.get(0);
        }
        return text(current);
    }
    private static String text(Element element) {
        String value = element.getTextContent();
        return value == null || value.isBlank() ? null : value.trim();
    }
    private static String firstText(String... values) {
        for (String value : values) if (value != null) return value;
        return null;
    }
    private static Double firstNumber(String... values) {
        for (String value : values) {
            Double parsed = number(value);
            if (parsed != null) return parsed;
        }
        return null;
    }
    private static Double number(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            double parsed = Double.parseDouble(value.trim());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException e) { return null; }
    }
    private static Integer intNumber(String value) {
        Double parsed = number(value);
        return parsed == null ? null : (int) Math.round(parsed);
    }
    private static Instant instant(String value) {
        if (value == null || value.isBlank()) return null;
        try { return Instant.parse(value.trim()); }
        catch (Exception e) {
            try { return java.time.OffsetDateTime.parse(value.trim()).toInstant(); }
            catch (Exception ignored) { return null; }
        }
    }
    private static Double validLat(Double value) { return value != null && Math.abs(value) <= 90 ? value : null; }
    private static Double validLon(Double value) { return value != null && Math.abs(value) <= 180 ? value : null; }
    private List<FitRouteParser.Point> sample(List<FitRouteParser.Point> points, int limit) {
        if (points.size() <= limit) return List.copyOf(points);
        List<FitRouteParser.Point> result = new ArrayList<>();
        for (int i = 0; i < limit; i++)
            result.add(points.get((int) Math.round(i * (points.size() - 1.0) / (limit - 1))));
        return List.copyOf(result);
    }
    private static IllegalArgumentException invalid(String format, String reason) {
        return new IllegalArgumentException("无法解析 " + format + "：" + reason);
    }
}
