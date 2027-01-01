package com.javaweb.activity.dao;

import com.javaweb.activity.model.User;
import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class UserDao {

    private UserDao() {
    }

    public static User findById(String id) throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled FROM sys_user WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    /** 登录校验：返回带密码的用户，失败返回 null */
    public static User findForLogin(String id, String password) throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled FROM sys_user WHERE id=? AND password=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, password);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        }
    }

    public static List<User> listByRole(String role) throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled FROM sys_user WHERE role=? ORDER BY id";
        List<User> result = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, role);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
        }
        return result;
    }

    public static List<User> listAll() throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled FROM sys_user ORDER BY role,id";
        List<User> result = new ArrayList<>();
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(map(rs));
            }
        }
        return result;
    }

    public static boolean setEnabled(String id, boolean enabled) throws SQLException {
        String sql = "UPDATE sys_user SET enabled=? WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, enabled ? 1 : 0);
            ps.setString(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean changePassword(String id, String oldPwd, String newPwd) throws SQLException {
        String sql = "UPDATE sys_user SET password=? WHERE id=? AND password=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, newPwd);
            ps.setString(2, id);
            ps.setString(3, oldPwd);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean create(String id, String password, String name, String role, String campus) throws SQLException {
        String sql = "INSERT INTO sys_user(id,password,name,role,campus,enabled) VALUES(?,?,?,?,?,1)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, password);
            ps.setString(3, name);
            ps.setString(4, role);
            ps.setString(5, campus);
            return ps.executeUpdate() > 0;
        }
    }

    private static User map(ResultSet rs) throws SQLException {
        User u = new User();
        u.id = rs.getString("id");
        u.name = rs.getString("name");
        u.role = rs.getString("role");
        u.campus = rs.getString("campus");
        u.enabled = rs.getInt("enabled") == 1;
        return u;
    }
}
