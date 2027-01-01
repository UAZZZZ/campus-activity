package com.javaweb.activity.dao;

import com.javaweb.activity.model.User;
import com.javaweb.activity.util.DbUtil;
import com.javaweb.activity.util.PasswordUtil;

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

    /** 登录校验：按账号取回加盐散列再常量时间比对，失败返回 null（不区分账号不存在/密码错误） */
    public static User findForLogin(String id, String password) throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled,password FROM sys_user WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                if (!PasswordUtil.verify(password, rs.getString("password"))) {
                    return null;
                }
                return map(rs);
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

    /** 全部启用账号（发布公告时筛选通知对象） */
    public static List<User> listEnabled() throws SQLException {
        String sql = "SELECT id,name,role,campus,enabled FROM sys_user WHERE enabled=1 ORDER BY id";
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

    /** 修改密码：先校验旧密码散列，再写入新密码散列 */
    public static boolean changePassword(String id, String oldPwd, String newPwd) throws SQLException {
        String stored;
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT password FROM sys_user WHERE id=?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                stored = rs.getString(1);
            }
        }
        if (!PasswordUtil.verify(oldPwd, stored)) {
            return false;
        }
        String sql = "UPDATE sys_user SET password=? WHERE id=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, PasswordUtil.hash(newPwd));
            ps.setString(2, id);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean create(String id, String password, String name, String role, String campus) throws SQLException {
        String sql = "INSERT INTO sys_user(id,password,name,role,campus,enabled) VALUES(?,?,?,?,?,1)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, PasswordUtil.hash(password));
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
