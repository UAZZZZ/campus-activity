package com.javaweb.activity.util;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录失败限流：同一账号连续失败 5 次锁定 5 分钟，防止口令暴力破解。
 * 单机内存实现（课程环境足够）；生产环境可换成 Redis 计数以支持集群部署。
 */
public final class LoginGuard {

    private static final int MAX_FAILS = 5;
    private static final long LOCK_MILLIS = 5 * 60 * 1000L;

    private static final ConcurrentHashMap<String, Attempt> ATTEMPTS = new ConcurrentHashMap<>();

    private LoginGuard() {
    }

    private static final class Attempt {
        int fails;
        long lockUntil;
    }

    /** 锁定中返回剩余秒数，未锁定返回 0 */
    public static long lockRemainingSeconds(String userId) {
        Attempt a = ATTEMPTS.get(userId);
        if (a == null) {
            return 0;
        }
        long left = a.lockUntil - System.currentTimeMillis();
        if (left <= 0) {
            if (a.lockUntil > 0) {
                ATTEMPTS.remove(userId, a);
            }
            return 0;
        }
        return (left + 999) / 1000;
    }

    /** 记录一次失败；达到上限后开始锁定，并清零计数 */
    public static void fail(String userId) {
        ATTEMPTS.compute(userId, (k, a) -> {
            if (a == null) {
                a = new Attempt();
            }
            a.fails++;
            if (a.fails >= MAX_FAILS) {
                a.lockUntil = System.currentTimeMillis() + LOCK_MILLIS;
                a.fails = 0;
            }
            return a;
        });
    }

    /** 登录成功清除失败记录 */
    public static void success(String userId) {
        ATTEMPTS.remove(userId);
    }
}
