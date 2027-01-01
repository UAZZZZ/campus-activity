package com.javaweb.activity.servlet;

import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.User;
import com.javaweb.activity.service.EnrollmentService;
import com.javaweb.activity.util.Api;
import com.javaweb.activity.util.BizException;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/**
 * 主办方端：创建活动、取消活动、开启现场签到、查看/导出自己活动的报名名单。
 * 数据归属限定在本人活动。
 */
@WebServlet("/api/organizer/*")
public class OrganizerServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String action = Api.action(request);
        try {
            if ("activities".equals(action)) {
                Api.ok(response, ActivityDao.listByOrganizer(me.id));
                return;
            }
            if ("roster".equals(action)) {
                String activityId = Api.param(request, "activityId");
                Activity a = ActivityDao.findById(activityId);
                if (a == null || !me.id.equals(a.organizerId)) {
                    Api.error(response, 403, "只能查看自己发布活动的报名名单。");
                    return;
                }
                Map<String, Object> data = new HashMap<>();
                data.put("activity", a);
                data.put("roster", EnrollmentService.roster(activityId));
                Api.ok(response, data);
                return;
            }
            if ("export".equals(action)) {
                String activityId = Api.param(request, "activityId");
                Activity a = ActivityDao.findById(activityId);
                if (a == null || !me.id.equals(a.organizerId)) {
                    Api.error(response, 403, "只能导出自己发布活动的报名名单。");
                    return;
                }
                writeCsv(response, activityId);
                return;
            }
            Api.error(response, 404, "接口不存在。");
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
            if ("create".equals(action)) {
                create(request, response, me);
                return;
            }
            if ("cancel".equals(action)) {
                String activityId = Api.str(Api.body(request), "activityId");
                EnrollmentService.cancelActivity(activityId, me.id);
                Api.ok(response, "活动已取消，已通知所有已报名与候补的学生。");
                return;
            }
            if ("checkin".equals(action)) {
                com.google.gson.JsonObject body = Api.body(request);
                String activityId = Api.str(body, "activityId");
                boolean open = Api.boolValue(body, "open");
                Activity a = ActivityDao.findById(activityId);
                if (a == null) {
                    Api.error(response, 404, "活动不存在。");
                    return;
                }
                if (!me.id.equals(a.organizerId)) {
                    Api.error(response, 403, "只能操作自己发布的活动。");
                    return;
                }
                if (!Activity.PUBLISHED.equals(a.status) && !Activity.ENDED.equals(a.status)) {
                    Api.error(response, 409, "仅已发布（或已结束）的活动可以开启现场签到。");
                    return;
                }
                String code = a.checkinCode == null || a.checkinCode.isEmpty()
                        ? ActivityDao.newCheckinCode() : a.checkinCode;
                ActivityDao.setCheckin(activityId, open, code);
                Api.ok(response, ActivityDao.findById(activityId));
                return;
            }
            Api.error(response, 404, "接口不存在。");
        } catch (BizException e) {
            Api.error(response, e.getStatus(), e.getMessage());
        } catch (SQLException e) {
            Api.error(response, 500, "操作失败，请稍后重试。");
        }
    }

    private void create(HttpServletRequest request, HttpServletResponse response, User me)
            throws IOException, SQLException, BizException {
        com.google.gson.JsonObject body = Api.body(request);
        String title = Api.str(body, "title");
        String category = Api.str(body, "category");
        String campus = Api.str(body, "campus");
        String location = Api.str(body, "location");
        String start = Api.str(body, "startTime");
        String end = Api.str(body, "endTime");
        String deadline = Api.str(body, "regDeadline");
        int capacity = Api.intValue(body, "capacity", 10);
        String description = Api.str(body, "description");
        String eligibilityCampus = Api.str(body, "eligibilityCampus");
        String eligibilityTag = Api.str(body, "eligibilityTag");
        if (title.isEmpty() || campus.isEmpty() || start.isEmpty() || end.isEmpty()) {
            Api.error(response, 400, "请完整填写活动信息。");
            return;
        }
        if (capacity < 1 || start.compareTo(end) >= 0) {
            Api.error(response, 400, "名额需大于 0，且开始时间早于结束时间。");
            return;
        }
        if (!eligibilityCampus.isEmpty() && !"中心校区".equals(eligibilityCampus)
                && !"南校区".equals(eligibilityCampus) && !"北校区".equals(eligibilityCampus)) {
            Api.error(response, 400, "报名条件中的校区无效。");
            return;
        }
        if (eligibilityTag.length() > 20 || description.length() > 500) {
            Api.error(response, 400, "活动介绍不超过 500 字，报名条件标签不超过 20 字。");
            return;
        }
        String id = nextId();
        ActivityDao.create(id, me.id, title, category, campus, location, description,
                start, end, deadline.isEmpty() ? end : deadline, capacity,
                eligibilityCampus, eligibilityTag);
        Api.created(response, ActivityDao.findById(id));
    }

    /** 输出 CSV（加 UTF-8 BOM，Excel 直接打开不乱码） */
    static void writeCsv(HttpServletResponse response, String activityId) throws IOException, SQLException {
        String csv = EnrollmentService.rosterCsv(activityId);
        response.setContentType("text/csv;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition",
                "attachment; filename=\"roster-" + activityId + ".csv\"");
        response.getWriter().write("\uFEFF" + csv);
    }

    private String nextId() throws SQLException {
        String sql = "SELECT COUNT(*) FROM activity";
        int n;
        try (java.sql.Connection c = com.javaweb.activity.util.DbUtil.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(sql);
             java.sql.ResultSet rs = ps.executeQuery()) {
            n = rs.next() ? rs.getInt(1) : 0;
        }
        return String.format("AC%04d", 100 + n + (int) (System.currentTimeMillis() % 1000));
    }
}
