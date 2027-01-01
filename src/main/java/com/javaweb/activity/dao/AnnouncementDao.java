package com.javaweb.activity.dao;

import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 校园公告：管理员发布，按目标校区展示（campus 为空表示全校）。 */
public final class AnnouncementDao {

    private AnnouncementDao() {
    }

    public static int publish(String title, String content, String campus, String createdBy)
            throws SQLException {
        String sql = "INSERT INTO announcement(title,content,campus,created_by) VALUES(?,?,?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, title);
            ps.setString(2, content);
            ps.setString(3, campus);
            ps.setString(4, createdBy);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static Map<String, Object> findById(int id) throws SQLException {
        String sql = "SELECT a.*, u.name AS author_name FROM announcement a "
                + "LEFT JOIN sys_user u ON u.id=a.created_by WHERE a.id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /** 某校区用户可见的公告：全校公告 + 本校区公告，按发布时间倒序 */
    public static List<Map<String, Object>> listForCampus(String campus, int limit) throws SQLException {
        String sql = "SELECT a.*, u.name AS author_name FROM announcement a "
                + "LEFT JOIN sys_user u ON u.id=a.created_by "
                + "WHERE a.campus='' OR a.campus=? ORDER BY a.created_at DESC, a.id DESC LIMIT ?";
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, campus == null ? "" : campus);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    public static List<Map<String, Object>> listAll(int limit) throws SQLException {
        String sql = "SELECT a.*, u.name AS author_name FROM announcement a "
                + "LEFT JOIN sys_user u ON u.id=a.created_by ORDER BY a.created_at DESC, a.id DESC LIMIT ?";
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        }
        return list;
    }

    public static boolean delete(int id) throws SQLException {
        String sql = "DELETE FROM announcement WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            return ps.executeUpdate() > 0;
        }
    }

    private static Map<String, Object> map(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getInt("id"));
        row.put("title", rs.getString("title"));
        row.put("content", rs.getString("content"));
        row.put("campus", rs.getString("campus"));
        row.put("createdBy", rs.getString("created_by"));
        row.put("authorName", rs.getString("author_name"));
        row.put("createdAt", rs.getString("created_at"));
        return row;
    }
}
