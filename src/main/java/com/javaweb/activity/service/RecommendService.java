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
 * 推荐结果里附带 eligible 字段只是"提示"报名资格（时间冲突/名额），
 * 真正的资格判定仍发生在报名动作时（EnrollmentService），二者 data 同源、职责分离。
 */
public final class RecommendService {

    private RecommendService() {
    }

    public static List<Map<String, Object>> recommend(String studentId) throws SQLException {
        Profile profile = ActivityDao.profileOf(studentId);
        List<Activity> activities = ActivityDao.listPublished();
        List<RecommendResult> ranked = RecommendEngine.rank(activities, profile);

        // 本学生已有的报名状态（已报名/候补中/被跳过），仅用于页面按钮展示，服务端仍会二次校验
        Map<String, String> myStates = new HashMap<>();
        for (Enrollment e : EnrollmentDao.listByStudent(studentId)) {
            myStates.put(e.activityId, e.state);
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
            row.put("reason", r.reason);
            // 报名条件提示：推荐排序只算匹配度，这里仅展示"能否报名"的资格提示，真正校验在报名事务里
            String condition = EnrollmentService.checkCondition(a, profile);
            row.put("eligibility", a.eligibilityText());
            row.put("eligible", condition == null);
            row.put("ineligibleReason", condition == null ? "" : condition);
            row.put("myState", myStates.getOrDefault(a.id, ""));
            list.add(row);
        }
        return list;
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
