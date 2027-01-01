package com.javaweb.activity.model;

/** 报名记录。state 表达生命周期，queueNo 为候补优先级。 */
public class Enrollment {
    public static final String ENROLLED = "ENROLLED";
    public static final String WAITLISTED = "WAITLISTED";
    public static final String CANCELLED = "CANCELLED";
    public static final String SKIPPED = "SKIPPED";

    public int id;
    public String activityId;
    public String studentId;
    public String state;
    public int queueNo;
    public String skipReason;
    public String createdAt;
    public String updatedAt;

    // 联表展示用
    public String activityTitle;
    public String startTime;
    public String endTime;
    public String campus;
}
