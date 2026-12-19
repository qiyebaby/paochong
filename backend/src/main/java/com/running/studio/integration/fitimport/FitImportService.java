package com.running.studio.integration.fitimport;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.running.studio.activity.entity.RunningActivity;
import com.running.studio.activity.mapper.RunningActivityMapper;
import com.running.studio.activity.route.ActivityRouteService;
import com.running.studio.activity.route.FitRouteParser;
import com.running.studio.common.ApiException;
import com.running.studio.device.service.DeviceService;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Service;

/** FIT file import: preview staging, fingerprint de-duplication, then confirm. */
@Service
public class FitImportService {
    public record NamedBytes(String name, byte[] bytes) {}
    public record PreviewItem(int index, String fileName, boolean valid, String error, Instant startTime,
                              Double distanceM, Integer durationS, String device, String sportType,
                              boolean duplicate, String duplicateReason) {}
    public record Preview(String token, List<PreviewItem> items, int validCount, int duplicateCount, int invalidCount) {}
    public record ImportResult(int imported, int skippedDuplicates, int failed, List<String> messages, List<String> activityIds) {}
    private record Staged(Long user, Instant expiresAt, List<StagedItem> items) {}
    private record StagedItem(String fileName, byte[] bytes, FitRouteParser.Route route, PreviewItem preview) {}

    static final int MAX_FILES = 100;
    static final int MAX_FILE_BYTES = 25 * 1024 * 1024;
    static final long MAX_TOTAL_BYTES = 100L * 1024 * 1024;
    private static final Map<Integer, String> MANUFACTURERS = Map.ofEntries(
        Map.entry(1, "Garmin"), Map.entry(2, "Garmin FR405"), Map.entry(15, "Dynastream"),
        Map.entry(23, "Suunto"), Map.entry(32, "Wahoo"), Map.entry(51, "4iiii"),
        Map.entry(260, "Zwift"), Map.entry(265, "COROS"), Map.entry(294, "COROS"),
        Map.entry(310, "Huawei"), Map.entry(575, "Xiaomi"));

    private final RunningActivityMapper activities;
    private final ActivityRouteService routes;
    private final FitRouteParser parser = new FitRouteParser();
    private final Map<String, Staged> staging = new ConcurrentHashMap<>();

    public FitImportService(RunningActivityMapper activities, ActivityRouteService routes) {
        this.activities = activities; this.routes = routes;
    }

    public Preview preview(Long user, List<NamedBytes> uploads) {
        List<NamedBytes> fits = expand(uploads);
        if (fits.isEmpty()) throw new ApiException(400, "没有找到可导入的 FIT 文件（支持 .fit 与含 .fit 的 .zip）");
        if (fits.size() > MAX_FILES) throw new ApiException(400, "一次最多导入 " + MAX_FILES + " 条记录");
        List<StagedItem> items = new ArrayList<>();
        Set<String> batchFingerprints = new HashSet<>();
        int index = 0;
        for (NamedBytes file : fits) {
            index++;
            try {
                if (file.bytes().length > MAX_FILE_BYTES) throw new IllegalArgumentException("文件超过 25MB 上限");
                var route = parser.parse(file.bytes());
                if (route.startedAt() == null) throw new IllegalArgumentException("FIT 缺少开始时间");
                Double distance = distance(route);
                Integer duration = duration(route);
                if (distance == null || duration == null) throw new IllegalArgumentException("FIT 缺少距离或时长");
                String fingerprint = fingerprint(route.startedAt(), distance, duration);
                boolean duplicate = false; String reason = null;
                var prior = byFingerprint(user, fingerprint);
                if (!batchFingerprints.add(fingerprint)) { duplicate = true; reason = "与本次导入中的另一条记录重复"; }
                else if (prior != null && !Boolean.TRUE.equals(prior.getDeleted())) { duplicate = true; reason = "此前已导入过同一条记录"; }
                else if (prior != null) { reason = "此前已删除，导入将恢复原记录"; }
                else if (exists(user, route.startedAt(), distance, duration)) { duplicate = true; reason = "已有相同开始时间、距离与时长的记录"; }
                var item = new PreviewItem(index, file.name(), true, null, route.startedAt(), distance, duration,
                    device(route), sportType(route), duplicate, reason);
                items.add(new StagedItem(file.name(), file.bytes(), route, item));
            } catch (Exception e) {
                var item = new PreviewItem(index, file.name(), false, clean(e), null, null, null, null, null, false, null);
                items.add(new StagedItem(file.name(), null, null, item));
            }
        }
        staging.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(Instant.now()));
        String token = UUID.randomUUID().toString();
        staging.put(token, new Staged(user, Instant.now().plus(Duration.ofMinutes(30)), List.copyOf(items)));
        int valid = (int) items.stream().filter(i -> i.preview().valid()).count();
        int dup = (int) items.stream().filter(i -> i.preview().duplicate()).count();
        return new Preview(token, items.stream().map(StagedItem::preview).toList(), valid, dup, items.size() - valid);
    }

    public ImportResult confirm(Long user, String token, List<Integer> indexes) {
        Staged staged = staging.remove(token);
        if (staged == null || !staged.user().equals(user) || staged.expiresAt().isBefore(Instant.now()))
            throw new ApiException(400, "导入预览已过期，请重新上传");
        Set<Integer> selected = indexes == null || indexes.isEmpty() ? null : new HashSet<>(indexes);
        int imported = 0, skipped = 0, failed = 0;
        List<String> messages = new ArrayList<>(), ids = new ArrayList<>();
        for (StagedItem item : staged.items()) {
            if (selected != null && !selected.contains(item.preview().index())) continue;
            if (!item.preview().valid()) { failed++; messages.add(item.fileName() + "：" + item.preview().error()); continue; }
            if (item.preview().duplicate()) { skipped++; continue; }
            try {
                // Re-check at confirm time in case a duplicate landed after preview.
                String fingerprint = fingerprint(item.route().startedAt(), item.preview().distanceM(), item.preview().durationS());
                var prior = byFingerprint(user, fingerprint);
                if (prior != null && !Boolean.TRUE.equals(prior.getDeleted())) { skipped++; continue; }
                if (prior == null && exists(user, item.route().startedAt(), item.preview().distanceM(), item.preview().durationS())) { skipped++; continue; }
                Long id;
                if (prior != null) {
                    // Previously imported then soft-deleted: restore the same row
                    // (unique key still holds it) instead of inserting a colliding row.
                    restore(user, prior.getId(), item);
                    id = prior.getId();
                    messages.add(item.fileName() + "：已恢复此前删除的记录");
                } else {
                    id = insert(user, item);
                }
                routes.persistFit(user, id, item.bytes());
                imported++; ids.add(id.toString());
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // Concurrent import of the same file won the race: count as duplicate.
                skipped++;
            } catch (Exception e) {
                failed++; messages.add(item.fileName() + "：" + clean(e));
            }
        }
        return new ImportResult(imported, skipped, failed, List.copyOf(messages), List.copyOf(ids));
    }

    public Preview previewUrl(Long user, String url) {
        byte[] bytes = download(url);
        String name = "remote.fit";
        try {
            String path = URI.create(url.trim()).getPath();
            if (path != null && path.contains("/")) {
                String last = path.substring(path.lastIndexOf('/') + 1);
                if (!last.isBlank()) name = java.net.URLDecoder.decode(last, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        return preview(user, List.of(new NamedBytes(name, bytes)));
    }

    private Long insert(Long user, StagedItem item) {
        var route = item.route(); var summary = route.summary();
        var row = new RunningActivity();
        row.setUserId(user);
        row.setProviderCode("FIT_FILE");
        row.setExternalActivityId(fingerprint(route.startedAt(), item.preview().distanceM(), item.preview().durationS()));
        row.setSportType(item.preview().sportType());
        row.setActivityName(name(item));
        row.setStartTime(LocalDateTime.ofInstant(route.startedAt(), ZoneOffset.UTC));
        row.setDistanceM(BigDecimal.valueOf(item.preview().distanceM()).setScale(3, RoundingMode.HALF_UP));
        row.setDurationS(item.preview().durationS());
        row.setMovingDurationS(intValue(summary.get("movingDurationS")));
        row.setAverageHeartRate(firstInt(summary.get("averageHeartRate"), averageHr(route)));
        row.setMaxHeartRate(firstInt(summary.get("maxHeartRate"), maxHr(route)));
        row.setAverageCadence(firstInt(summary.get("averageCadence"), averageCadence(route)));
        row.setTotalAscent(decimal(summary.get("totalAscent")));
        row.setCalories(decimal(summary.get("calories")));
        row.setRouteStatus(route.pointCount() > 0 ? "AVAILABLE" : "NOT_FETCHED");
        row.setNotes("FIT 导入 · " + item.fileName());
        row.setVersion(0); row.setDeleted(false);
        row.setCreatedAt(DeviceService.now()); row.setUpdatedAt(row.getCreatedAt());
        activities.insert(row);
        return row.getId();
    }

    private String name(StagedItem item) {
        String base = item.fileName() == null ? "" : item.fileName().replaceAll("(?i)\\.fit$", "").trim();
        if (base.isBlank() || base.length() > 60) base = "FIT 导入记录";
        return base;
    }

    private boolean exists(Long user, Instant start, Double distance, Integer duration) {
        LocalDateTime at = LocalDateTime.ofInstant(start, ZoneOffset.UTC);
        var rows = activities.selectList(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("deleted", false)
            .between("start_time", at.minusSeconds(1), at.plusSeconds(1)));
        for (var row : rows) {
            if (row.getDistanceM() != null && row.getDurationS() != null
                && Math.abs(row.getDistanceM().doubleValue() - distance) <= 1.0
                && Math.abs(row.getDurationS() - duration) <= 1) return true;
        }
        return false;
    }

    private RunningActivity byFingerprint(Long user, String fingerprint) {
        // Includes soft-deleted rows: the unique key (user, provider, external id)
        // still covers them, so they must be seen to avoid insert collisions.
        return activities.selectOne(new QueryWrapper<RunningActivity>()
            .eq("user_id", user).eq("provider_code", "FIT_FILE")
            .eq("external_activity_id", fingerprint));
    }

    private void restore(Long user, Long id, StagedItem item) {
        var route = item.route(); var summary = route.summary();
        activities.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<RunningActivity>()
            .eq("id", id).eq("user_id", user)
            .set("deleted", false).set("deleted_at", null)
            .set("sport_type", item.preview().sportType()).set("activity_name", name(item))
            .set("distance_m", BigDecimal.valueOf(item.preview().distanceM()).setScale(3, RoundingMode.HALF_UP))
            .set("duration_s", item.preview().durationS())
            .set("moving_duration_s", intValue(summary.get("movingDurationS")))
            .set("average_heart_rate", firstInt(summary.get("averageHeartRate"), averageHr(route)))
            .set("max_heart_rate", firstInt(summary.get("maxHeartRate"), maxHr(route)))
            .set("average_cadence", firstInt(summary.get("averageCadence"), averageCadence(route)))
            .set("total_ascent", decimal(summary.get("totalAscent")))
            .set("calories", decimal(summary.get("calories")))
            .set("route_status", route.pointCount() > 0 ? "AVAILABLE" : "NOT_FETCHED")
            .set("notes", "FIT 导入 · " + item.fileName())
            .setSql("version=version+1").set("updated_at", DeviceService.now()));
    }

    static String fingerprint(Instant start, double distance, int duration) {
        try {
            String raw = start.getEpochSecond() + "|" + Math.round(distance) + "|" + duration;
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return "fit-" + HexFormat.of().formatHex(hash).substring(0, 40);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private List<NamedBytes> expand(List<NamedBytes> uploads) {
        List<NamedBytes> result = new ArrayList<>();
        long total = 0;
        for (NamedBytes upload : uploads) {
            total += upload.bytes().length;
            if (total > MAX_TOTAL_BYTES) throw new ApiException(400, "上传总大小超过 100MB 上限");
            String lower = upload.name() == null ? "" : upload.name().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".zip") || isZip(upload.bytes())) {
                try (var zip = new ZipInputStream(new ByteArrayInputStream(upload.bytes()))) {
                    ZipEntry entry; long zipTotal = 0;
                    while ((entry = zip.getNextEntry()) != null) {
                        if (entry.isDirectory() || !entry.getName().toLowerCase(Locale.ROOT).endsWith(".fit")) continue;
                        byte[] bytes = zip.readNBytes(MAX_FILE_BYTES + 1);
                        zipTotal += bytes.length;
                        if (zipTotal > MAX_TOTAL_BYTES) throw new ApiException(400, "压缩包解压后超过 100MB 上限");
                        String entryName = entry.getName();
                        result.add(new NamedBytes(entryName.substring(entryName.lastIndexOf('/') + 1), bytes));
                        if (result.size() > MAX_FILES) throw new ApiException(400, "一次最多导入 " + MAX_FILES + " 条记录");
                    }
                } catch (ApiException e) { throw e; }
                catch (Exception e) { throw new ApiException(400, "压缩包无法读取：" + upload.name()); }
            } else if (lower.endsWith(".fit") || isFit(upload.bytes())) {
                result.add(upload);
            } else {
                result.add(upload); // keep so preview reports it as invalid with a reason
            }
        }
        return result;
    }

    private static boolean isZip(byte[] b) { return b.length > 4 && b[0] == 'P' && b[1] == 'K'; }
    private static boolean isFit(byte[] b) {
        return b.length > 12 && new String(b, 8, 4, StandardCharsets.US_ASCII).equals(".FIT");
    }

    // ---- remote URL download with SSRF guard ----
    byte[] download(String url) {
        if (url == null || url.isBlank()) throw new ApiException(400, "请输入 FIT 文件链接");
        URI uri;
        try { uri = URI.create(url.trim()); } catch (Exception e) { throw new ApiException(400, "链接格式不合法"); }
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
        for (int hop = 0; hop <= 3; hop++) {
            requirePublic(uri);
            try {
                var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "Paochong FIT Import").GET().build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status >= 300 && status < 400) {
                    String location = response.headers().firstValue("location").orElse("");
                    response.body().close();
                    if (location.isBlank() || hop == 3) throw new ApiException(400, "链接重定向次数过多");
                    uri = uri.resolve(location);
                    continue;
                }
                if (status != 200) { response.body().close(); throw new ApiException(400, "链接下载失败，HTTP " + status); }
                try (var in = response.body()) {
                    byte[] bytes = in.readNBytes(MAX_FILE_BYTES + 1);
                    if (bytes.length > MAX_FILE_BYTES) throw new ApiException(400, "远程文件超过 25MB 上限");
                    if (!isFit(bytes) && !isZip(bytes)) throw new ApiException(400, "链接内容不是 FIT 文件或压缩包");
                    return bytes;
                }
            } catch (ApiException e) { throw e; }
            catch (Exception e) { throw new ApiException(400, "链接下载失败，请确认链接可公开访问"); }
        }
        throw new ApiException(400, "链接重定向次数过多");
    }

    static void requirePublic(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw new ApiException(400, "只支持 http/https 链接");
        String host = uri.getHost();
        if (host == null || host.isBlank()) throw new ApiException(400, "链接缺少主机名");
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                    || address.isMulticastAddress() || address.isAnyLocalAddress())
                    throw new ApiException(400, "链接指向内网地址，已拒绝");
            }
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(400, "链接域名无法解析"); }
    }

    // ---- metric extraction ----
    private Double distance(FitRouteParser.Route route) {
        Double value = route.summary().get("distanceM");
        if (value != null && value > 0) return value;
        return route.samples().stream().map(FitRouteParser.Sample::distanceM)
            .filter(Objects::nonNull).max(Double::compareTo).orElse(null);
    }
    private Integer duration(FitRouteParser.Route route) {
        Double value = route.summary().get("durationS");
        if (value != null && value > 0) return (int) Math.round(value);
        if (route.startedAt() != null && route.endedAt() != null)
            return (int) Math.max(0, route.endedAt().getEpochSecond() - route.startedAt().getEpochSecond());
        return null;
    }
    private String sportType(FitRouteParser.Route route) {
        Double sport = route.summary().get("sport");
        if (sport != null) {
            return switch (sport.intValue()) {
                case 1 -> route.pointCount() > 0 ? "OUTDOOR_RUN" : "INDOOR_RUN";
                case 2 -> "CYCLING";
                case 5 -> "SWIMMING";
                case 11 -> "WALKING";
                case 17 -> "WALKING";
                case 4 -> "STRENGTH";
                default -> "OTHER";
            };
        }
        return route.pointCount() > 0 ? "OUTDOOR_RUN" : "INDOOR_RUN";
    }
    private String device(FitRouteParser.Route route) {
        Double manufacturer = route.summary().get("manufacturer");
        if (manufacturer == null) return "FIT 设备";
        return MANUFACTURERS.getOrDefault(manufacturer.intValue(), "FIT 设备（厂商 " + manufacturer.intValue() + "）");
    }
    private Double averageHr(FitRouteParser.Route route) {
        var values = route.samples().stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull).toList();
        return values.isEmpty() ? null : values.stream().mapToInt(Integer::intValue).average().orElse(0);
    }
    private Double maxHr(FitRouteParser.Route route) {
        return route.samples().stream().map(FitRouteParser.Sample::heartRate).filter(Objects::nonNull)
            .max(Integer::compareTo).map(Integer::doubleValue).orElse(null);
    }
    private Double averageCadence(FitRouteParser.Route route) {
        var values = route.samples().stream().map(FitRouteParser.Sample::cadence).filter(v -> v != null && v > 0).toList();
        if (values.isEmpty()) return null;
        double avg = values.stream().mapToInt(Integer::intValue).average().orElse(0);
        return avg < 120 ? avg * 2 : avg; // FIT record cadence is single-foot rpm
    }
    private Integer intValue(Double value) { return value == null ? null : (int) Math.round(value); }
    private Integer firstInt(Double primary, Double fallback) {
        Double value = primary != null ? primary : fallback;
        return value == null ? null : (int) Math.round(value);
    }
    private BigDecimal decimal(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP);
    }
    private String clean(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) return "无法解析该 FIT 文件";
        // Never leak SQL / stack details to the user.
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("sql") || lower.contains("jdbc") || lower.contains("unique index")
            || lower.contains("constraint") || lower.contains("###") || message.length() > 200)
            return "导入失败，请稍后重试；若仍失败请反馈该文件";
        return message.replace("无法解析 GPS 轨迹：", "无法解析 FIT：");
    }
}
