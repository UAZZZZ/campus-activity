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

/** 主办方端：创建活动、查看自己发布的活动与报名名单。数据归属限定在本人活动。 */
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
        if (!"create".equals(action)) {
            Api.error(response, 404, "接口不存在。");
            return;
        }
        try {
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
        } catch (BizException e) {
            Api.error(response, e.getStatus(), e.getMessage());
        } catch (SQLException e) {
            Api.error(response, 500, "创建失败，请稍后重试。");
        }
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
