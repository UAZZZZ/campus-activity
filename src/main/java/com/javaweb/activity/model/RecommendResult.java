package com.javaweb.activity.model;

/** 推荐结果：三维得分 + 总分 + 文字理由，推荐阶段不判断报名资格。 */
public class RecommendResult {
    public Activity activity;
    public int interestScore;
    public int campusScore;
    public int timeScore;
    public int totalScore;
    public String reason;
    public boolean eligible;
    public String eligibilityNote;
}
