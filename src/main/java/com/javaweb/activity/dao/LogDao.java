package com.javaweb.activity.dao;

import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LogDao {

    private LogDao() {
    }

    public static void write(String operator, String role, String method, String path,
                             String ip, int status, long costMs) {
        String sql = "INSERT INTO operation_log(operator,role,method,path,ip,status,cost_ms,created_at) "
                + "VALUES(?,?,?,?,?,?,?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, operator == null ? "" : operator);
            ps.setString(2, role == null ? "" : role);
            ps.setString(3, method);
            ps.setString(4, path);
            ps.setString(5, ip == null ? "" : ip);
            ps.setInt(6, status);
            ps.setInt(7, (int) costMs);
            ps.setTimestamp(8, Timestamp.valueOf(LocalDateTime.now()));
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // 日志失败不影响主流程
        }
    }

    public static List<Map<String, Object>> query(int limit) throws SQLException {
        String sql = "SELECT * FROM operation_log ORDER BY id DESC LIMIT ?";
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getInt("id"));
                    row.put("operator", rs.getString("operator"));
                    row.put("role", rs.getString("role"));
                    row.put("method", rs.getString("method"));
                    row.put("path", rs.getString("path"));
                    row.put("ip", rs.getString("ip"));
                    row.put("status", rs.getInt("status"));
                    row.put("costMs", rs.getInt("cost_ms"));
                    row.put("createdAt", rs.getString("created_at"));
                    list.add(row);
                }
            }
        }
        return list;
    }
}
