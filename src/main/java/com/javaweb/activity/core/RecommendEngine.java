package com.javaweb.activity.core;

import com.javaweb.activity.model.Activity;
import com.javaweb.activity.model.Profile;
import com.javaweb.activity.model.RecommendResult;
import com.javaweb.activity.util.TimeUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 推荐引擎：兴趣、校区、时间三维加权打分，并生成可解释理由。
 *
 * 设计要点——推荐阶段只计算"匹配程度"，不判断"能否报名"。
 * 报名资格（时间冲突、名额、报名条件）由 EnrollmentService 在报名动作时单独校验。
 * 这样避免"推荐靠前就被误认为有资格"，把排序与资格两条链路解耦。
 */
public final class RecommendEngine {

    private static final int W_INTEREST = 50;
    private static final int W_CAMPUS = 30;
    private static final int W_TIME = 20;

    private RecommendEngine() {
    }

    public static List<RecommendResult> rank(List<Activity> activities, Profile profile) {
        List<RecommendResult> results = new ArrayList<>();
        for (Activity activity : activities) {
            results.add(score(activity, profile));
        }
        results.sort((a, b) -> Integer.compare(b.totalScore, a.totalScore));
        return results;
    }

    public static RecommendResult score(Activity activity, Profile profile) {
        RecommendResult r = new RecommendResult();
        r.activity = activity;

        List<String> hitInterests = new ArrayList<>();
        for (String tag : profile.interestList()) {
            if (containsTag(activity.category, tag) || containsTag(activity.title, tag)) {
                hitInterests.add(tag);
            }
        }
        r.interestScore = hitInterests.isEmpty() ? 0 : W_INTEREST;

        boolean sameCampus = profile.campus != null && profile.campus.equals(activity.campus);
        r.campusScore = sameCampus ? W_CAMPUS : 0;

        String slot = TimeUtil.slotOf(activity.startTime);
        boolean timeFit = profile.slotList().contains(slot);
        r.timeScore = timeFit ? W_TIME : 0;

        r.totalScore = r.interestScore + r.campusScore + r.timeScore;

        StringBuilder reason = new StringBuilder("推荐依据：");
        if (!hitInterests.isEmpty()) {
            reason.append("匹配兴趣「").append(String.join("、", hitInterests)).append("」；");
        }
        if (sameCampus) {
            reason.append("同校区便利；");
        }
        if (timeFit) {
            reason.append("时间在空闲时段 ").append(slot).append("；");
        }
        if (hitInterests.isEmpty() && !sameCampus && !timeFit) {
            reason.append("暂无明显匹配，可按兴趣自行浏览");
        }
        r.reason = trimTail(reason.toString());
        return r;
    }

    private static boolean containsTag(String text, String tag) {
        return text != null && !tag.isEmpty() && text.contains(tag);
    }

    private static String trimTail(String text) {
        if (text.endsWith("；")) {
            return text.substring(0, text.length() - 1);
        }
        return text;
    }
}
