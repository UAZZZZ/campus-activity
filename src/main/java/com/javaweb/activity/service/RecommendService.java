package com.javaweb.activity.service;

import com.javaweb.activity.core.RecommendEngine;
import com.javaweb.activity.dao.ActivityDao;
import com.javaweb.activity.dao.EnrollmentDao;
import com.javaweb.activity.dao.RecommendDao;
import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Enrollment;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.model.RecommendResult;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 推荐服务：读取学生画像与已发布活动，交给引擎打分排序。
 *
 * 推荐结果里附带 eligible 字段只是"提示"报名资格（报名条件/冲突/名额），
 * 真正的资格判定仍发生在报名动作时（EnrollmentService），二者 data 同源、职责分离。
 *
 * 冷启动兜底：学生完全没有填写画像（兴趣与空闲时段都为空）时，按报名热度排序，
 * 避免所有活动同分导致推荐列表乱序——这是真实推荐系统的常见兜底策略。
 */
public final class RecommendService {

    private RecommendService() {
    }

    public static Map<String, Object> recommend(String studentId) throws SQLException {
        Profile profile = ActivityDao.profileOf(studentId);
        List<Activity> activities = ActivityDao.listPublished();
        List<RecommendResult> ranked = RecommendEngine.rank(activities, profile);
        boolean coldStart = profile.interestList().isEmpty() && profile.slotList().isEmpty();
        if (coldStart) {
            ranked.sort((x, y) -> Integer.compare(hotScore(y.activity), hotScore(x.activity)));
        }

        // 本学生已有的报名状态（已报名/候补/待确认/被跳过），仅用于页面按钮展示，服务端仍会二次校验
        Map<String, Enrollment> mine = new HashMap<>();
        for (Enrollment e : EnrollmentDao.listByStudent(studentId)) {
            mine.put(e.activityId, e);
        }

        List<Map<String, Object>> list = new ArrayList<>();
        for (RecommendResult r : ranked) {
            Map<String, Object> row = new LinkedHashMap<>();
            Activity a = r.activity;
            row.put("id", a.id);
            row.put("title", a.title);
            row.put("category", a.category);
            row.put("campus", a.campus);
            row.put("location", a.location);
            row.put("description", a.description);
            row.put("startTime", a.startTime);
            row.put("endTime", a.endTime);
            row.put("regDeadline", a.regDeadline);
            row.put("capacity", a.capacity);
            row.put("enrolled", a.enrolled);
            row.put("waiting", a.waiting);
            row.put("full", a.isFull());
            row.put("interestScore", r.interestScore);
            row.put("campusScore", r.campusScore);
            row.put("timeScore", r.timeScore);
            row.put("totalScore", r.totalScore);
            row.put("hot", hotScore(a));
            String reason = r.reason;
            if (coldStart) {
                reason = "你还没有完善兴趣画像，先按报名热度推荐（热度 " + hotScore(a)
                        + "%）；完善兴趣与空闲时段后将按兴趣 / 校区 / 时间个性化排序";
            }
            row.put("reason", reason);
            // 报名条件提示：推荐排序只算匹配度，这里仅展示"能否报名"的资格提示，真正校验在报名事务里
            String condition = EnrollmentService.checkCondition(a, profile);
            row.put("eligibility", a.eligibilityText());
            row.put("eligible", condition == null);
            row.put("ineligibleReason", condition == null ? "" : condition);
            Enrollment my = mine.get(a.id);
            row.put("myState", my == null ? "" : my.state);
            row.put("myOfferDeadline", my == null || my.offerDeadline == null ? "" : my.offerDeadline);
            list.add(row);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("coldStart", coldStart);
        out.put("items", list);
        return out;
    }

    /** 报名热度：已占名额 + 候补 相对容量的百分比（封顶 100） */
    public static int hotScore(Activity a) {
        if (a.capacity <= 0) {
            return 0;
        }
        int ratio = (int) Math.round((a.enrolled + a.waiting) * 100.0 / a.capacity);
        return Math.min(100, Math.max(0, ratio));
    }

    /** 推荐时把三维得分留痕，方便管理员查看推荐依据 */
    public static void saveTrace(String studentId, String activityId) throws SQLException {
        Profile profile = ActivityDao.profileOf(studentId);
        Activity a = ActivityDao.findById(activityId);
        if (a == null) {
            return;
        }
        RecommendResult r = RecommendEngine.score(a, profile);
        RecommendDao.trace(studentId, activityId, r.interestScore, r.campusScore,
                r.timeScore, r.totalScore, r.reason);
    }
}
