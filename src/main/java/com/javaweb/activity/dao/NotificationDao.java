package com.javaweb.activity.dao;

import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 站内通知：审核结果、候补递补、活动取消等事件推送给相关用户。 */
public final class NotificationDao {

    private NotificationDao() {
    }

    public static void notify(String userId, String title, String content) throws SQLException {
        String sql = "INSERT INTO notification(user_id,title,content) VALUES(?,?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, userId);
            ps.setString(2, title);
            ps.setString(3, content == null ? "" : content);
            ps.executeUpdate();
        }
    }

    /** 批量推送（如发布公告）：同一连接内批量写入，减少连接开销 */
    public static void notifyUsers(List<String> userIds, String title, String content) throws SQLException {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO notification(user_id,title,content) VALUES(?,?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            for (String userId : userIds) {
                ps.setString(1, userId);
                ps.setString(2, title);
                ps.setString(3, content == null ? "" : content);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public static int unreadCount(String userId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM notification WHERE user_id=? AND read_flag=0";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static List<Map<String, Object>> listByUser(String userId, int limit) throws SQLException {
        String sql = "SELECT id,title,content,read_flag,created_at FROM notification "
                + "WHERE user_id=? ORDER BY id DESC LIMIT ?";
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, userId);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getInt("id"));
                    row.put("title", rs.getString("title"));
                    row.put("content", rs.getString("content"));
                    row.put("read", rs.getInt("read_flag") == 1);
                    row.put("createdAt", rs.getString("created_at"));
                    list.add(row);
                }
            }
        }
        return list;
    }

    public static void markAllRead(String userId) throws SQLException {
        String sql = "UPDATE notification SET read_flag=1 WHERE user_id=? AND read_flag=0";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, userId);
            ps.executeUpdate();
        }
    }
}
