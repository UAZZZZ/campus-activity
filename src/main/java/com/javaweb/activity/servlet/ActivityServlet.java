package com.javaweb.activity.servlet;

import com.javaweb.activity.core.RecommendEngine;
import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.EnrollmentDao;
import com.javaweb.activity.dao.UserDao;
import com.javaweb.activity.filter.AuthFilter;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Enrollment;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.model.RecommendResult;
import com.javaweb.activity.model.User;
import com.javaweb.activity.service.EnrollmentService;
import com.javaweb.activity.service.RecommendService;
import com.javaweb.activity.util.Api;

import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 活动详情：三种角色共用的只读接口，按角色返回不同视角的信息。
 * 学生：报名条件是否满足 + 我的报名状态 + 推荐三维得分与理由；
 * 主办方（仅本人活动）/ 管理员：签到码、到场人数、名单各状态计数；审核意见。
 */
@WebServlet("/api/activity")
public class ActivityServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User me = (User) request.getSession(false).getAttribute(AuthFilter.SESSION_USER);
        String id = Api.param(request, "id");
        try {
            Activity a = ActivityDao.findById(id);
            if (a == null) {
                Api.error(response, 404, "活动不存在。");
                return;
            }
            boolean admin = User.ADMIN.equals(me.role);
            boolean owner = me.id.equals(a.organizerId);
            if (User.STUDENT.equals(me.role)) {
                // 学生只能查看已发布 / 已结束的活动（草稿、待审核、已驳回、已取消不对外）
                if (!Activity.PUBLISHED.equals(a.status) && !Activity.ENDED.equals(a.status)) {
                    Api.error(response, 404, "活动不存在或暂不可见。");
                    return;
                }
            } else if (User.ORGANIZER.equals(me.role) && !owner) {
                Api.error(response, 403, "只能查看自己发布活动的详情。");
                return;
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", a.id);
            out.put("title", a.title);
            out.put("category", a.category);
            out.put("campus", a.campus);
            out.put("location", a.location);
            out.put("description", a.description);
            out.put("startTime", a.startTime);
            out.put("endTime", a.endTime);
            out.put("regDeadline", a.regDeadline);
            out.put("capacity", a.capacity);
            out.put("enrolled", a.enrolled);
            out.put("waiting", a.waiting);
            out.put("full", a.isFull());
            out.put("status", a.status);
            out.put("organizerId", a.organizerId);
            User org = UserDao.findById(a.organizerId);
            out.put("organizerName", org == null ? a.organizerId : org.name);
            out.put("eligibility", a.eligibilityText());
            out.put("hot", RecommendService.hotScore(a));

            if (owner || admin) {
                out.put("reviewRemark", a.reviewRemark);
                out.put("checkinCode", a.checkinCode);
                out.put("checkinOpen", a.checkinOpen);
                out.put("attended", a.attended);
                out.put("rosterStats", rosterStats(a.id));
            }

            if (User.STUDENT.equals(me.role)) {
                Profile profile = ActivityDao.profileOf(me.id);
                RecommendResult r = RecommendEngine.score(a, profile);
                out.put("interestScore", r.interestScore);
                out.put("campusScore", r.campusScore);
                out.put("timeScore", r.timeScore);
                out.put("totalScore", r.totalScore);
                out.put("reason", r.reason);
                String condition = EnrollmentService.checkCondition(a, profile);
                out.put("eligible", condition == null);
                out.put("ineligibleReason", condition == null ? "" : condition);
                Enrollment mine = null;
                for (Enrollment e : EnrollmentDao.listByStudent(me.id)) {
                    if (e.activityId.equals(a.id)) {
                        mine = e;
                        break;
                    }
                }
                out.put("myState", mine == null ? "" : mine.state);
                out.put("myQueueNo", mine == null ? 0 : mine.queueNo);
                out.put("mySkipReason", mine == null ? "" : mine.skipReason);
                out.put("myOfferDeadline", mine == null || mine.offerDeadline == null ? "" : mine.offerDeadline);
                out.put("myAttended", mine != null && mine.attended);
            }
            Api.ok(response, out);
        } catch (SQLException e) {
            Api.error(response, 500, "查询失败，请稍后重试。");
        }
    }

    /** 名单各状态计数（供详情弹窗展示报名结构） */
    private Map<String, Integer> rosterStats(String activityId) throws SQLException {
        Map<String, Integer> stats = new LinkedHashMap<>();
        stats.put("enrolled", 0);
        stats.put("offered", 0);
        stats.put("waitlisted", 0);
        stats.put("skipped", 0);
        stats.put("expired", 0);
        stats.put("cancelled", 0);
        stats.put("attended", 0);
        for (Map<String, Object> row : EnrollmentService.roster(activityId)) {
            String state = String.valueOf(row.get("state"));
            switch (state) {
                case Enrollment.ENROLLED: stats.merge("enrolled", 1, Integer::sum); break;
                case Enrollment.OFFERED: stats.merge("offered", 1, Integer::sum); break;
                case Enrollment.WAITLISTED: stats.merge("waitlisted", 1, Integer::sum); break;
                case Enrollment.SKIPPED: stats.merge("skipped", 1, Integer::sum); break;
                case Enrollment.EXPIRED: stats.merge("expired", 1, Integer::sum); break;
                case Enrollment.CANCELLED: stats.merge("cancelled", 1, Integer::sum); break;
                default: break;
            }
            if (Boolean.TRUE.equals(row.get("attended"))) {
                stats.merge("attended", 1, Integer::sum);
            }
        }
        return stats;
    }
}
