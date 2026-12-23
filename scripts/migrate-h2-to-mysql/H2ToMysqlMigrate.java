import java.sql.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * H2 -> MySQL 全量数据迁移工具（一次性使用，不进后端生产代码）。
 *
 * 自动枚举 H2 中全部用户表，逐表搬运全部行（保留原主键 ID），不按条数写死；
 * 搬完逐表核对行数并输出对照表，任一表不一致以非零码退出。
 * 目标表先清空再写入（master 种子会被你的真实数据覆盖）；MySQL 独有表
 * （如 schema_migration）不动；H2 独有表跳过并警告。
 *
 * 顺序：先执行 backend/src/main/resources/sql/mysql_master.sql 建库，再跑本工具。
 * 用法见同目录 README.md。
 */
public class H2ToMysqlMigrate {
    public static void main(String[] args) throws Exception {
        Map<String, String> opt = parseArgs(args);
        String h2Url = "jdbc:h2:file:" + required(opt, "h2-file") + ";IFEXISTS=TRUE;DB_CLOSE_ON_EXIT=FALSE";
        String mysqlUrl = opt.getOrDefault("mysql-url",
                "jdbc:mysql://127.0.0.1:3306/paochong?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true&maxAllowedPacket=67108864");
        try (Connection h2 = DriverManager.getConnection(h2Url,
                    opt.getOrDefault("h2-user", "running_studio"), opt.getOrDefault("h2-password", ""));
             Connection mysql = DriverManager.getConnection(mysqlUrl,
                    opt.getOrDefault("mysql-user", "paochong"), opt.getOrDefault("mysql-password", ""))) {
            migrate(h2, mysql);
        }
    }

    static void migrate(Connection h2, Connection mysql) throws Exception {
        List<String> h2Tables = tables(h2,
                "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_TYPE='BASE TABLE' ORDER BY TABLE_NAME");
        Set<String> mysqlTables = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        mysqlTables.addAll(tables(mysql,
                "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE'"));
        System.out.println("H2 表数量: " + h2Tables.size() + "，MySQL 表数量: " + mysqlTables.size());
        try (Statement st = mysql.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");
        }
        mysql.setAutoCommit(false);
        boolean allOk = true;
        long totalRows = 0;
        System.out.printf("%-36s %10s %10s  %s%n", "表", "H2行数", "MySQL行数", "结果");
        for (String table : h2Tables) {
            String target = table.toLowerCase(Locale.ROOT);
            if (!mysqlTables.contains(target)) {
                System.out.printf("%-36s %10s %10s  %s%n", target, "-", "-", "跳过（MySQL 无此表）");
                continue;
            }
            long copied = copyTable(h2, mysql, table, target);
            long mysqlCount = count(mysql, target);
            boolean ok = copied == mysqlCount;
            allOk &= ok;
            totalRows += copied;
            System.out.printf("%-36s %10d %10d  %s%n", target, copied, mysqlCount, ok ? "OK" : "不一致!");
        }
        mysql.commit();
        try (Statement st = mysql.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        System.out.println("合计搬运 " + totalRows + " 行。" + (allOk ? "全部表行数一致，迁移成功。" : "存在行数不一致，请检查上方输出，不要启动后端。"));
        if (!allOk) System.exit(1);
    }

    private static long copyTable(Connection h2, Connection mysql, String source, String target) throws Exception {
        List<String> sourceColumns = columns(h2,
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA='PUBLIC' AND TABLE_NAME=? ORDER BY ORDINAL_POSITION", source);
        Set<String> targetColumns = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        targetColumns.addAll(columns(mysql,
                "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?", target));
        List<String> common = sourceColumns.stream()
                .filter(c -> targetColumns.contains(c.toLowerCase(Locale.ROOT))).collect(Collectors.toList());
        if (common.isEmpty()) throw new IllegalStateException("表 " + target + " 两边无共同列");
        String columnList = String.join(",", common.stream().map(c -> "`" + c.toLowerCase(Locale.ROOT) + "`").collect(Collectors.toList()));
        String placeholders = String.join(",", Collections.nCopies(common.size(), "?"));
        try (Statement st = mysql.createStatement()) {
            st.execute("DELETE FROM `" + target + "`");
        }
        long copied = 0;
        String select = "SELECT " + String.join(",", common.stream().map(c -> "\"" + c + "\"").collect(Collectors.toList()))
                + " FROM \"" + source + "\"";
        try (Statement query = h2.createStatement();
             ResultSet rows = query.executeQuery(select);
             PreparedStatement insert = mysql.prepareStatement(
                     "INSERT INTO `" + target + "`(" + columnList + ") VALUES(" + placeholders + ")")) {
            int batch = 0;
            while (rows.next()) {
                for (int i = 1; i <= common.size(); i++) {
                    insert.setObject(i, convert(rows.getObject(i)));
                }
                insert.addBatch();
                copied++;
                if (++batch >= 500) {
                    insert.executeBatch();
                    batch = 0;
                }
            }
            if (batch > 0) insert.executeBatch();
        }
        resetAutoIncrement(mysql, target);
        return copied;
    }

    /** 自增列续号：搬入原 ID 后把 AUTO_INCREMENT 推到 max(id)+1，避免新数据撞主键。 */
    private static void resetAutoIncrement(Connection mysql, String table) throws Exception {
        String autoColumn = null;
        try (PreparedStatement query = mysql.prepareStatement(
                "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? AND extra LIKE '%auto_increment%'")) {
            query.setString(1, table);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next()) autoColumn = rows.getString(1);
            }
        }
        if (autoColumn == null) return;
        long next = 1;
        try (Statement st = mysql.createStatement();
             ResultSet rows = st.executeQuery("SELECT COALESCE(MAX(`" + autoColumn + "`),0)+1 FROM `" + table + "`")) {
            if (rows.next()) next = rows.getLong(1);
        }
        try (Statement st = mysql.createStatement()) {
            st.execute("ALTER TABLE `" + table + "` AUTO_INCREMENT=" + next);
        }
    }

    private static Object convert(Object value) throws Exception {
        if (value instanceof Clob) { Clob clob = (Clob) value; return clob.getSubString(1, (int) clob.length()); }
        if (value instanceof Blob) { Blob blob = (Blob) value; return blob.getBytes(1, (int) blob.length()); }
        return value;
    }

    private static List<String> tables(Connection connection, String sql) throws Exception {
        List<String> result = new ArrayList<>();
        try (Statement st = connection.createStatement(); ResultSet rows = st.executeQuery(sql)) {
            while (rows.next()) result.add(rows.getString(1));
        }
        return result;
    }

    private static List<String> columns(Connection connection, String sql, String table) throws Exception {
        List<String> result = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, table);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) result.add(rows.getString(1));
            }
        }
        return result;
    }

    private static long count(Connection connection, String table) throws Exception {
        try (Statement st = connection.createStatement();
             ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opt = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            if (!args[i].startsWith("--")) throw new IllegalArgumentException("参数格式: --key value，收到: " + args[i]);
            opt.put(args[i].substring(2), args[i + 1]);
        }
        return opt;
    }

    private static String required(Map<String, String> opt, String key) {
        String value = opt.get(key);
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("缺少必填参数 --" + key);
        return value;
    }
}
