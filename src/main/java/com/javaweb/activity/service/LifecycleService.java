package com.javaweb.activity.service;

import com.javaweb.activity.dao.ActivityDao;

/**
 * 生命周期惰性驱动：在接口请求前把该发生的状态变化补上，避免依赖外部定时任务。
 * 1) 已到开始时间的 PUBLISHED 活动 → ENDED（不再展示/报名）；
 * 2) 超过确认时限的 OFFERED 递补名额 → EXPIRED 并顺延给下一位候补。
 */
public final class LifecycleService {

    private LifecycleService() {
    }

    public static void tick() {
        try {
            ActivityDao.endExpired();
        } catch (Exception ignored) {
        }
        try {
            EnrollmentService.processExpiredOffers();
        } catch (Exception ignored) {
        }
    }
}
