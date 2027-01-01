package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.EnrollmentDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.User;
import com.javaweb.activity.service.EnrollmentService;
import com.javaweb.activity.service.RecommendService;
import com.javaweb.activity.util.Api;
import com.javaweb.activity.util.BizException;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 学生端：推荐、报名、取消候补、我的报名、画像。 */
@WebServlet("/api/student/*")
public class StudentServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        try {
            switch (action) {
                case "recommend":
                    Api.ok(response, RecommendService.recommend(me.id));
                    break;
                case "enrollments":
                    Api.ok(response, EnrollmentDao.listByStudent(me.id));
                    break;
                case "profile":
                    Api.ok(response, ActivityDao.profileOf(me.id));
                    break;
                case "me":
                    Api.ok(response, UserDao.findById(me.id));
                    break;
                default:
                    Api.error(response, 404, "接口不存在。");
            }
        } catch (SQLException e) {
            Api.error(response, 500, "查询失败，请稍后重试。");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        try {
            com.google.gson.JsonObject body = Api.body(request);
            if ("apply".equals(action)) {
                String activityId = Api.str(body, "activityId");
                if (activityId.isEmpty()) {
                    Api.error(response, 400, "缺少活动编号。");
                    return;
                }
                RecommendService.saveTrace(me.id, activityId);
                EnrollmentService.ApplyResult result = EnrollmentService.apply(activityId, me.id);
                Api.ok(response, result);
            } else if ("confirm".equals(action)) {
                String activityId = Api.str(body, "activityId");
                if (activityId.isEmpty()) {
                    Api.error(response, 400, "缺少活动编号。");
                    return;
                }
                Api.ok(response, EnrollmentService.confirmOffer(activityId, me.id));
            } else if ("checkin".equals(action)) {
                String activityId = Api.str(body, "activityId");
                String code = Api.str(body, "code");
                if (activityId.isEmpty()) {
                    Api.error(response, 400, "缺少活动编号。");
                    return;
                }
                Api.ok(response, EnrollmentService.checkin(activityId, me.id, code));
            } else {
                Api.error(response, 404, "接口不存在。");
            }
        } catch (BizException e) {
            Api.error(response, e.getStatus(), e.getMessage());
        } catch (SQLException e) {
            Api.error(response, 500, "操作失败，请稍后重试。");
        }
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        if ("profile".equals(action)) {
            try {
                com.google.gson.JsonObject body = Api.body(request);
                String interests = Api.str(body, "interests");
                String slots = Api.str(body, "freeSlots");
                saveProfile(me.id, interests, slots);
                Api.ok(response, "画像已更新。");
            } catch (BizException e) {
                Api.error(response, e.getStatus(), e.getMessage());
            } catch (SQLException e) {
                Api.error(response, 500, "保存失败，请稍后重试。");
            }
            return;
        }
        Api.error(response, 404, "接口不存在。");
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        if ("cancel".equals(action)) {
            String activityId = Api.param(request, "activityId");
            if (activityId.isEmpty()) {
                Api.error(response, 400, "缺少活动编号。");
                return;
            }
            try {
                EnrollmentService.ApplyResult result = EnrollmentService.cancel(activityId, me.id);
                Api.ok(response, result);
            } catch (BizException e) {
                Api.error(response, e.getStatus(), e.getMessage());
            } catch (SQLException e) {
                Api.error(response, 500, "取消失败，请稍后重试。");
            }
            return;
        }
        Api.error(response, 404, "接口不存在。");
    }

    private void saveProfile(String studentId, String interests, String slots) throws SQLException {
        String check = "SELECT COUNT(*) FROM student_profile WHERE student_id=?";
        boolean exists;
        try (java.sql.Connection c = com.javaweb.activity.util.DbUtil.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(check)) {
            ps.setString(1, studentId);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                exists = rs.next() && rs.getInt(1) > 0;
            }
        }
        String sql = exists
                ? "UPDATE student_profile SET interests=?, free_slots=? WHERE student_id=?"
                : "INSERT INTO student_profile(student_id,interests,free_slots) VALUES(?,?,?)";
        try (java.sql.Connection c = com.javaweb.activity.util.DbUtil.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql)) {
            if (exists) {
                ps.setString(1, interests);
                ps.setString(2, slots);
                ps.setString(3, studentId);
            } else {
                ps.setString(1, studentId);
                ps.setString(2, interests);
                ps.setString(3, slots);
            }
            ps.executeUpdate();
        }
    }
}
