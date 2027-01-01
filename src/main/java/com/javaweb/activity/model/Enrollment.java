package com.javaweb.activity.model;

/** 报名记录。state 表达生命周期，queueNo 为候补优先级。 */
public class Enrollment {
    public static final String ENROLLED = "ENROLLED";
    public static final String WAITLISTED = "WAITLISTED";
    /** 候补递补获得名额，等待学生在 offer_deadline 前确认 */
    public static final String OFFERED = "OFFERED";
    public static final String CANCELLED = "CANCELLED";
    public static final String SKIPPED = "SKIPPED";
    /** 递补确认超时，名额已顺延给下一位 */
    public static final String EXPIRED = "EXPIRED";

    public int id;
    public String activityId;
    public String studentId;
    public String state;
    public int queueNo;
    public String skipReason;
    public String offerDeadline;
    public boolean attended;
    public String checkinAt;
    public String createdAt;
    public String updatedAt;

    // 联表展示用
    public String activityTitle;
    public String startTime;
    public String endTime;
    public String campus;
    public String studentName;
    /** 活动是否开启签到（我的报名列表展示用） */
    public boolean checkinOpen;
}
