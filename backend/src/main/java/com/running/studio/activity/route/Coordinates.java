package com.running.studio.activity.route;

/**
 * 坐标系转换。系统内轨迹统一存 WGS84，前端画高德地图时再转 GCJ-02。
 * 华为运动健康大陆记录的经纬度本身已是 GCJ-02（供应商 AMAP），
 * 入库前必须先反转回 WGS84，否则前端二次转换会偏移几百米（轨迹飘进水里）。
 * 境外坐标（华为境外记录为 WGS84）不做转换。
 */
public final class Coordinates {
    private Coordinates() {}

    /** GCJ-02 -> WGS84，迭代求逆，精度约 1e-7 度。返回 {lat, lng}。 */
    public static double[] gcj02ToWgs84(double lat, double lng) {
        if (outOfChina(lat, lng)) return new double[]{lat, lng};
        double wLat = lat, wLng = lng;
        for (int i = 0; i < 5; i++) {
            double[] gcj = wgs84ToGcj02(wLat, wLng);
            wLat += lat - gcj[0];
            wLng += lng - gcj[1];
        }
        return new double[]{wLat, wLng};
    }

    /** WGS84 -> GCJ-02，与前端 leaflet.ts 同公式。返回 {lat, lng}。 */
    public static double[] wgs84ToGcj02(double lat, double lng) {
        if (outOfChina(lat, lng)) return new double[]{lat, lng};
        double a = 6378245, ee = 0.006693421622965943, x = lng - 105, y = lat - 35;
        double dLat = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        double dLng = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        dLat += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3
            + (20 * Math.sin(y * Math.PI) + 40 * Math.sin(y / 3 * Math.PI)) * 2 / 3
            + (160 * Math.sin(y / 12 * Math.PI) + 320 * Math.sin(y * Math.PI / 30)) * 2 / 3;
        dLng += (20 * Math.sin(6 * x * Math.PI) + 20 * Math.sin(2 * x * Math.PI)) * 2 / 3
            + (20 * Math.sin(x * Math.PI) + 40 * Math.sin(x / 3 * Math.PI)) * 2 / 3
            + (150 * Math.sin(x / 12 * Math.PI) + 300 * Math.sin(x / 30 * Math.PI)) * 2 / 3;
        double radLat = lat / 180 * Math.PI, magic = 1 - ee * Math.pow(Math.sin(radLat), 2), sqrt = Math.sqrt(magic);
        return new double[]{
            lat + dLat * 180 / ((a * (1 - ee)) / (magic * sqrt) * Math.PI),
            lng + dLng * 180 / (a / sqrt * Math.cos(radLat) * Math.PI)};
    }

    private static boolean outOfChina(double lat, double lng) {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }
}
