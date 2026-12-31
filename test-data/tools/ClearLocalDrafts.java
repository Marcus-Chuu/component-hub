import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;
import java.security.MessageDigest;

/** 本地维护工具，先持有与 clear.sql 相同的锁并备份目标行，再执行原始 PL/SQL 块。 */
public class ClearLocalDrafts {
    private static final String MARKER = "系统自动生成";
    private static final String FILTER = "STATUS='DRAFT' AND PUBLISHED_AT IS NULL AND MAINTAINER_NAME=?";

    /** JDBC 值按列类型保存为无损文本，完整保留 CLOB、数字和时间精度。 */
    private static Map<String,Object> rows(Connection connection, String sql, boolean bindMarker) throws Exception {
        try (var query = connection.prepareStatement(sql)) {
            if (bindMarker) query.setString(1, MARKER);
            try (var result = query.executeQuery()) {
                var meta = result.getMetaData();
                var columns = new ArrayList<Map<String,Object>>();
                for (int column = 1; column <= meta.getColumnCount(); column++)
                    columns.add(Map.of("name",meta.getColumnName(column),"jdbcType",meta.getColumnType(column),"type",meta.getColumnTypeName(column)));
                var values = new ArrayList<List<String>>();
                while (result.next()) {
                    var row = new ArrayList<String>();
                    for (int column = 1; column <= meta.getColumnCount(); column++) {
                        String value;
                        int type = meta.getColumnType(column);
                        if (type == Types.NUMERIC || type == Types.DECIMAL) {
                            var number = result.getBigDecimal(column);
                            value = number == null ? null : number.toPlainString();
                        } else if (type == Types.TIMESTAMP || type == Types.DATE) {
                            var time = result.getTimestamp(column);
                            value = time == null ? null : time.toString();
                        } else value = result.getString(column);
                        row.add(value);
                    }
                    values.add(row);
                }
                var table = new LinkedHashMap<String,Object>();
                table.put("columns",columns); table.put("rows",values);
                return table;
            }
        }
    }

    /** 只执行无参数的计数查询，用于保留数据的前后核对。 */
    private static long count(Connection connection, String sql) throws Exception {
        try (var query=connection.createStatement(); var result=query.executeQuery(sql)) {
            result.next(); return result.getLong(1);
        }
    }

    /** 对保留表只保存行数和摘要，避免将账号哈希或仓库凭据写入清理备份。 */
    private static Map<String,Object> fingerprint(Connection connection, String table) throws Exception {
        var data=rows(connection,"SELECT * FROM "+table+" ORDER BY ID",false);
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(new ObjectMapper().writeValueAsBytes(data));
        return Map.of("rows",((List<?>)data.get("rows")).size(),"sha256",HexFormat.of().formatHex(digest));
    }

    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]).toAbsolutePath().normalize();
        Path sqlFile=root.resolve("component-hub-server/db/oracle/clear.sql");
        String script=Files.readString(sqlFile,StandardCharsets.UTF_8).replace("\r\n","\n");
        var list=Pattern.compile("v_child_tables SYS\\.ODCIVARCHAR2LIST := SYS\\.ODCIVARCHAR2LIST\\((.*?)\\);",Pattern.DOTALL).matcher(script);
        if (!list.find()) throw new IllegalStateException("Missing child-table list");
        var tables=new ArrayList<String>(); tables.add("COMPONENT");
        Pattern.compile("'(COMPONENT_[A-Z_]+)'").matcher(list.group(1)).results().forEach(match -> tables.add(match.group(1)));
        if (tables.size()!=12) throw new IllegalStateException("Unexpected component table graph");
        String block=script.substring(script.indexOf("DECLARE\n"),script.lastIndexOf("\n/")).strip();
        String url=System.getenv("COMPONENT_HUB_LOCAL_DB_URL");
        if (url==null || !url.startsWith("jdbc:oracle:thin:@//localhost:")) throw new IllegalStateException("Expected localhost Oracle");
        try (Connection connection=DriverManager.getConnection(url,System.getenv("COMPONENT_HUB_LOCAL_DB_USER"),System.getenv("COMPONENT_HUB_LOCAL_DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                // NOWAIT 遇到任何活动写入立即失败，不等待或中断 IDE 调试进程。
                for (String table:tables) try (var lock=connection.createStatement()) {
                    lock.execute("LOCK TABLE "+table+" IN EXCLUSIVE MODE NOWAIT");
                }
                var backupTables=new LinkedHashMap<String,Object>();
                var beforeCounts=new LinkedHashMap<String,Long>();
                for (String table:tables) {
                    String sql=table.equals("COMPONENT") ? "SELECT * FROM COMPONENT WHERE "+FILTER+" ORDER BY ID"
                            : "SELECT * FROM "+table+" WHERE COMPONENT_ID IN (SELECT ID FROM COMPONENT WHERE "+FILTER+") ORDER BY ID";
                    var data=rows(connection,sql,true);
                    backupTables.put(table,data);
                    beforeCounts.put(table,(long)((List<?>)data.get("rows")).size());
                }
                var preserved=new LinkedHashMap<String,Object>();
                preserved.put("otherComponents",rows(connection,"SELECT ID,CODE,STATUS,DELETED FROM COMPONENT WHERE NOT ("+FILTER+") ORDER BY ID",true));
                for (String table:List.of("SYS_USER","SYS_DEPARTMENT","BIZ_SYSTEM","COMPONENT_CATEGORY","SYSTEM_REPOSITORY","COMPONENT_TAG","FILE_OBJECT","AUTO_DRAFT_LOG","AUTO_DRAFT_SETTING"))
                    preserved.put(table,fingerprint(connection,table));
                var backup=new LinkedHashMap<String,Object>();
                backup.put("target",url); backup.put("schema",connection.getSchema());
                backup.put("marker",MARKER); backup.put("tables",backupTables); backup.put("preserved",preserved);
                String name="clear-"+DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(ZonedDateTime.now(ZoneId.of("Asia/Shanghai")))+"-"+UUID.randomUUID().toString().substring(0,8);
                Path folder=root.resolve("test-data/backups").resolve(name);
                Files.createDirectories(folder);
                var json=new ObjectMapper().writerWithDefaultPrettyPrinter();
                json.writeValue(folder.resolve("before.json").toFile(),backup);
                System.out.println("BACKUP "+root.relativize(folder));
                System.out.println("TARGET_ROWS "+beforeCounts);
                try (var command=connection.createStatement()) {
                    command.execute("begin dbms_output.enable(null); end;");
                    command.execute(block);
                }
                try (var output=connection.prepareCall("begin dbms_output.get_line(?,?); end;")) {
                    output.registerOutParameter(1,Types.VARCHAR); output.registerOutParameter(2,Types.INTEGER);
                    while (true) { output.execute(); if (output.getInt(2)!=0) break; System.out.println(output.getString(1)); }
                }
                long remaining=count(connection,"SELECT COUNT(*) FROM COMPONENT WHERE STATUS='DRAFT' AND PUBLISHED_AT IS NULL AND MAINTAINER_NAME='系统自动生成'");
                if (remaining!=0) throw new IllegalStateException("Automatic drafts appeared again after clear");
                var after=new LinkedHashMap<String,Object>();
                after.put("otherComponents",rows(connection,"SELECT ID,CODE,STATUS,DELETED FROM COMPONENT WHERE NOT ("+FILTER+") ORDER BY ID",true));
                for (String table:List.of("SYS_USER","SYS_DEPARTMENT","BIZ_SYSTEM","COMPONENT_CATEGORY","SYSTEM_REPOSITORY","COMPONENT_TAG","FILE_OBJECT","AUTO_DRAFT_LOG","AUTO_DRAFT_SETTING"))
                    after.put(table,fingerprint(connection,table));
                json.writeValue(folder.resolve("after.json").toFile(),after);
                if (!preserved.equals(after)) throw new IllegalStateException("Preserved records changed; compare backup snapshots");
                json.writeValue(folder.resolve("result.json").toFile(),Map.of("removed",beforeCounts,"remainingAutomaticDrafts",remaining,"preservedDataMatches",true));
                connection.rollback(); // 结束核对查询；clear.sql 已经自行提交删除。
                System.out.println("VERIFIED remainingAutomaticDrafts=0 preservedDataMatches=true");
            } catch (Exception failure) { connection.rollback(); throw failure; }
        }
    }
}
