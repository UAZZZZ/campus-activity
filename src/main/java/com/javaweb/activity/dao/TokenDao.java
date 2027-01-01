package com.javaweb.activity.dao;

import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public final class TokenDao {

    public static final String COOKIE_NAME = "ca_token";

    private TokenDao() {
    }

    public static String issue(String userId) throws SQLException {
        String token = UUID.randomUUID().toString().replace("-", "");
        String sql = "INSERT INTO login_token(token,user_id) VALUES(?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, token);
            ps.setString(2, userId);
            ps.executeUpdate();
        }
        return token;
    }

    public static String resolve(String token) throws SQLException {
        String sql = "SELECT user_id FROM login_token WHERE token=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public static void revoke(String token) throws SQLException {
        String sql = "DELETE FROM login_token WHERE token=?";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, token);
            ps.executeUpdate();
        }
    }
}
