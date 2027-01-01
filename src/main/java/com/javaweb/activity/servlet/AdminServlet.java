package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.AnnouncementDao;
import com.javaweb.activity.dao.LogDao;
import com.javaweb.activity.dao.NotificationDao;
import com.javaweb.activity.dao.RecommendDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.User;
import com.javaweb.activity.service.AnnouncementService;
import com.javaweb.activity.service.EnrollmentService;
import com.javaweb.activity.util.Api;
import com.javaweb.activity.util.BizException;
import com.javaweb.activity.util.DbUtil;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 管理端：审核活动、统计、账号管理、日志、推荐留痕查询。 */
@WebServlet("/api/admin/*")
public class AdminServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String action = Api.action(request);
        try {
            switch (action) {
                case "overview":
                    Api.ok(response, overview());
                    break;
                case "activities":
                    String status = Api.param(request, "status");
                    Api.ok(response, status.isEmpty()
                            ? ActivityDao.listPublished()
                            : ActivityDao.listByStatus(status));
                    break;
                case "roster":
                    String activityId = Api.param(request, "activityId");
                    Map<String, Object> roster = new LinkedHashMap<>();
                    Activity a = ActivityDao.findById(activityId);
                    roster.put("activity", a);
                    roster.put("roster", EnrollmentService.roster(activityId));
                    Api.ok(response, roster);
                    break;
                case "stats":
                    Api.ok(response, stats());
                    break;
                case "logs":
                    Api.ok(response, LogDao.query(100));
                    break;
                case "traces":
                    Api.ok(response, traces());
                    break;
                case "users":
                    Api.ok(response, UserDao.listAll());
                    break;
                case "announcements":
                    Api.ok(response, AnnouncementDao.listAll(50));
                    break;
                case "export": {
                    String exportId = Api.param(request, "activityId");
                    Activity ea = ActivityDao.findById(exportId);
                    if (ea == null) {
                        Api.error(response, 404, "活动不存在。");
                        return;
                    }
                    OrganizerServlet.writeCsv(response, exportId);
                    return;
                }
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
        String action = Api.action(request);
        try {
            com.google.gson.JsonObject body = Api.body(request);
            if ("review".equals(action)) {
                String id = Api.str(body, "activityId");
                String decision = Api.str(body, "decision");
                String remark = Api.str(body, "remark");
                if (!"PUBLISHED".equals(decision) && !"REJECTED".equals(decision)) {
                    Api.error(response, 400, "审核结论无效。");
                    return;
                }
                if ("REJECTED".equals(decision) && remark.isEmpty()) {
                    Api.error(response, 400, "驳回活动必须填写驳回原因，便于主办方修改。");
                    return;
                }
                if (remark.length() > 200) {
                    Api.error(response, 400, "审核意见不超过 200 字。");
                    return;
                }
                Activity a = ActivityDao.findById(id);
                if (a == null || !"PENDING".equals(a.status)) {
                    Api.error(response, 409, "活动不存在或不处于待审核状态。");
                    return;
                }
                if (remark.isEmpty()) {
                    remark = "审核通过";
                }
                // 通过时生成 6 位现场签到码（已有则沿用），驳回也要记录驳回原因
                String code = a.checkinCode == null || a.checkinCode.isEmpty()
                        ? ActivityDao.newCheckinCode() : a.checkinCode;
                ActivityDao.setReviewed(id, decision, remark, code);
                NotificationDao.notify(a.organizerId,
                        "PUBLISHED".equals(decision) ? "活动审核通过" : "活动被驳回",
                        "PUBLISHED".equals(decision)
                                ? "你发布的活动「" + a.title + "」已通过审核，已对学生开放报名。"
                                : "你发布的活动「" + a.title + "」未通过审核，原因：" + remark);
                Api.ok(response, ActivityDao.findById(id));
                return;
            }
            if ("user".equals(action)) {
                String id = Api.str(body, "id");
                String password = Api.str(body, "password");
                String name = Api.str(body, "name");
                String role = Api.str(body, "role");
                String campus = Api.str(body, "campus");
                if (id.isEmpty() || password.isEmpty() || name.isEmpty()) {
                    Api.error(response, 400, "账号信息不完整。");
                    return;
                }
                if (!User.STUDENT.equals(role) && !User.ORGANIZER.equals(role)) {
                    Api.error(response, 400, "角色无效。");
                    return;
                }
                UserDao.create(id, password, name, role, campus);
                if (User.STUDENT.equals(role)) {
                    ensureProfile(id);
                }
                Api.created(response, UserDao.findById(id));
                return;
            }
            if ("announcement".equals(action)) {
                User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
                Map<String, Object> created = AnnouncementService.publish(
                        Api.str(body, "title"), Api.str(body, "content"), Api.str(body, "campus"), me.id);
                Api.created(response, created);
                return;
            }
            Api.error(response, 404, "接口不存在。");
        } catch (BizException e) {
            Api.error(response, e.getStatus(), e.getMessage());
        } catch (SQLException e) {
            Api.error(response, 500, "操作失败，请稍后重试。");
        }
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String action = Api.action(request);
        if ("toggle".equals(action)) {
            try {
                com.google.gson.JsonObject body = Api.body(request);
                String id = Api.str(body, "id");
                boolean enabled = Api.boolValue(body, "enabled");
                UserDao.setEnabled(id, enabled);
                Api.ok(response, "账号状态已更新。");
            } catch (BizException e) {
                Api.error(response, e.getStatus(), e.getMessage());
            } catch (SQLException e) {
                Api.error(response, 500, "操作失败，请稍后重试。");
            }
            return;
        }
        Api.error(response, 404, "接口不存在。");
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String action = Api.action(request);
        if ("announcement".equals(action)) {
            int id;
            try {
                id = Integer.parseInt(Api.param(request, "id"));
            } catch (NumberFormatException e) {
                Api.error(response, 400, "公告编号无效。");
                return;
            }
            try {
                if (!AnnouncementDao.delete(id)) {
                    Api.error(response, 404, "公告不存在或已删除。");
                    return;
                }
                Api.ok(response, "公告已删除。");
            } catch (SQLException e) {
                Api.error(response, 500, "操作失败，请稍后重试。");
            }
            return;
        }
        Api.error(response, 404, "接口不存在。");
    }

    private Map<String, Object> overview() throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        // 各指标分开统计，避免联表放大计数
        try (Connection c = DbUtil.getConnection()) {
            m.put("pending", scalar(c, "SELECT COUNT(*) FROM activity WHERE status='PENDING'"));
            m.put("published", scalar(c, "SELECT COUNT(*) FROM activity WHERE status='PUBLISHED'"));
            m.put("enrolled", scalar(c, "SELECT COUNT(*) FROM enrollment WHERE state='ENROLLED'"));
            m.put("waiting", scalar(c, "SELECT COUNT(*) FROM enrollment WHERE state='WAITLISTED'"));
            m.put("offered", scalar(c, "SELECT COUNT(*) FROM enrollment WHERE state='OFFERED'"));
            m.put("skipped", scalar(c, "SELECT COUNT(*) FROM enrollment WHERE state='SKIPPED'"));
            m.put("attended", scalar(c, "SELECT COUNT(*) FROM enrollment WHERE attended=1"));
            m.put("students", scalar(c, "SELECT COUNT(*) FROM sys_user WHERE role='STUDENT'"));
        }
        return m;
    }

    private Map<String, Object> stats() throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT a.id,a.title,a.campus,a.capacity,a.enrolled,a.waiting,a.status,"
                + "(SELECT COUNT(*) FROM enrollment e WHERE e.activity_id=a.id AND e.state='ENROLLED') AS real_enrolled,"
                + "(SELECT COUNT(*) FROM enrollment e WHERE e.activity_id=a.id AND e.attended=1) AS attended "
                + "FROM activity a ORDER BY a.start_time";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getString("id"));
                row.put("title", rs.getString("title"));
                row.put("campus", rs.getString("campus"));
                row.put("capacity", rs.getInt("capacity"));
                row.put("enrolled", rs.getInt("enrolled"));
                row.put("waiting", rs.getInt("waiting"));
                row.put("status", rs.getString("status"));
                row.put("realEnrolled", rs.getInt("real_enrolled"));
                row.put("attended", rs.getInt("attended"));
                rows.add(row);
            }
        }
        m.put("items", rows);

        // 按校区汇总参与情况：活动数、名额、已报名、候补、满员活动数
        List<Map<String, Object>> byCampus = new ArrayList<>();
        String campusSql = "SELECT campus, COUNT(*) AS activities, COALESCE(SUM(capacity),0) AS capacity, "
                + "COALESCE(SUM(enrolled),0) AS enrolled, COALESCE(SUM(waiting),0) AS waiting, "
                + "SUM(CASE WHEN enrolled>=capacity THEN 1 ELSE 0 END) AS full_count "
                + "FROM activity WHERE status IN ('PUBLISHED','ENDED') GROUP BY campus ORDER BY campus";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(campusSql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("campus", rs.getString("campus"));
                row.put("activities", rs.getInt("activities"));
                row.put("capacity", rs.getInt("capacity"));
                row.put("enrolled", rs.getInt("enrolled"));
                row.put("waiting", rs.getInt("waiting"));
                row.put("full", rs.getInt("full_count"));
                byCampus.add(row);
            }
        }
        m.put("byCampus", byCampus);
        return m;
    }

    private List<Map<String, Object>> traces() throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        String sql = "SELECT t.*,a.title AS activity_title FROM recommend_trace t "
                + "LEFT JOIN activity a ON a.id=t.activity_id ORDER BY t.id DESC LIMIT 50";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("studentId", rs.getString("student_id"));
                row.put("activityTitle", rs.getString("activity_title"));
                row.put("interestScore", rs.getInt("interest_score"));
                row.put("campusScore", rs.getInt("campus_score"));
                row.put("timeScore", rs.getInt("time_score"));
                row.put("totalScore", rs.getInt("total_score"));
                row.put("reason", rs.getString("reason"));
                row.put("createdAt", rs.getString("created_at"));
                list.add(row);
            }
        }
        return list;
    }

    private int scalar(Connection c, String sql) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private void ensureProfile(String studentId) throws SQLException {
        String sql = "INSERT IGNORE INTO student_profile(student_id,interests,free_slots) VALUES(?,'','')";
        try (Connection c = DbUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, studentId);
            ps.executeUpdate();
        }
    }
}
