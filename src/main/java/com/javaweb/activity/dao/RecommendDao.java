package com.javaweb.activity.dao;

import com.javaweb.activity.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/** 推荐理由留痕：把每次三维打分写入数据库，便于展示"可解释推荐"。 */
public final class RecommendDao {

    private RecommendDao() {
    }

    public static void trace(String studentId, String activityId, int interest, int campus,
                             int time, int total, String reason) {
        String sql = "INSERT INTO recommend_trace(student_id,activity_id,interest_score,campus_score,"
                + "time_score,total_score,reason) VALUES(?,?,?,?,?,?,?)";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            ps.setString(2, activityId);
            ps.setInt(3, interest);
            ps.setInt(4, campus);
            ps.setInt(5, time);
            ps.setInt(6, total);
            ps.setString(7, reason);
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // 留痕失败不影响推荐结果返回
        }
    }
}
