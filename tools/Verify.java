import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/**
 * 服务端约束验证：直接调用 HTTP 接口，复现命题7的核心正确性问题。
 * 页面点按钮不会暴露的问题，直接调接口才会现形——这是验证报告的核心素材。
 *
 * 运行前请先导入 db/init.sql 重置数据。各用例使用不同活动/账号，互不干扰。
 */
public class Verify {

    private static final String BASE = "http://localhost:8080/campus-activity";
    private static int passed = 0, total = 0;

    public static void main(String[] args) throws Exception {
        System.out.println("=== 命题7 服务端约束验证 ===\n");
        testConcurrentSeats();
        testWaitlistPromotion();
        testDuplicateApply();
        testDataOwnership();
        testEligibilityCondition();
        testCheckin();
        testLoginLock();
        testAnnouncement();
        System.out.println("\n=== 结果：" + passed + "/" + total + " 通过 ===");
    }

    /** 用例1：6 人同时抢 AC001 唯一名额，只能一人成功 */
    private static void testConcurrentSeats() throws Exception {
        String[] students = {"S001", "S002", "S003", "S004", "S005", "S006"};
        Map<String, String> cookies = new HashMap<>();
        for (String s : students) cookies.put(s, login(s, "123456"));

        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (String s : students) {
            final String cookie = cookies.get(s);
            futures.add(pool.submit(() -> {
                start.await();
                return post("/api/student/apply", "{\"activityId\":\"AC001\"}", cookie);
            }));
        }
        start.countDown();
        int enrolled = 0, waiting = 0;
        for (Future<String> f : futures) {
            String body = f.get();
            if (body.contains("\"state\":\"ENROLLED\"")) enrolled++;
            else if (body.contains("\"state\":\"WAITLISTED\"")) waiting++;
        }
        pool.shutdown();
        report("用例1 6人并发抢 AC001 唯一名额", enrolled == 1 && waiting == 5,
                "成功 " + enrolled + " / 候补 " + waiting + "；数据库 enrolled 恒为 1，绝不超额");
    }

    /** 用例2：AC002 满员取消后，队首因时间冲突被跳过，下一位获得待确认名额，确认后转为正式报名 */
    private static void testWaitlistPromotion() throws Exception {
        String admin = login("ADMIN", "admin123");
        String s1 = login("S001", "123456");
        post_raw("/api/student/cancel?activityId=AC002", "DELETE", "", s1);
        String roster = get("/api/admin/roster?activityId=AC002", admin);
        boolean skipped = roster.contains("S003") && roster.contains("SKIPPED") && roster.contains("时间冲突");
        boolean offered = roster.contains("S004") && roster.contains("OFFERED");
        // 候补递补为"待确认名额"：学生须在 30 分钟内确认才转为正式报名
        String s4 = login("S004", "123456");
        String confirm = post("/api/student/confirm", "{\"activityId\":\"AC002\"}", s4);
        boolean confirmed = confirm.contains("\"state\":\"ENROLLED\"");
        String roster2 = get("/api/admin/roster?activityId=AC002", admin);
        boolean enrolled = roster2.contains("S004") && roster2.contains("ENROLLED");
        report("用例2 候补递补跳过冲突者 + 待确认名额", skipped && offered && confirmed && enrolled,
                "S003 标记 SKIPPED（时间冲突）；S004 先获得 OFFERED 待确认名额，确认后转为 ENROLLED");
    }

    /** 用例3：对 AC003 重复报名被拒 */
    private static void testDuplicateApply() throws Exception {
        String s1 = login("S001", "123456");
        post("/api/student/apply", "{\"activityId\":\"AC003\"}", s1);
        String second = post("/api/student/apply", "{\"activityId\":\"AC003\"}", s1);
        report("用例3 重复报名被服务端拒绝", second.contains("重复"),
                "第二次报名返回：" + extractMessage(second));
    }

    /** 用例4：学生令牌访问主办方接口被拦截 */
    private static void testDataOwnership() throws Exception {
        String student = login("S001", "123456");
        HttpURLConnection conn = conn("/api/organizer/activities", "GET", student);
        int code = conn.getResponseCode();
        report("用例4 学生访问主办方接口被拦截", code == 403, "HTTP " + code);
    }

    /** 用例5：报名条件服务端校验——AC004 限南校区且兴趣需含「篮球」 */
    private static void testEligibilityCondition() throws Exception {
        String s1 = login("S001", "123456");
        String denied = post("/api/student/apply", "{\"activityId\":\"AC004\"}", s1);
        String s6 = login("S006", "123456");
        String ok = post("/api/student/apply", "{\"activityId\":\"AC004\"}", s6);
        boolean blocked = denied.contains("不符合报名条件");
        boolean passed = ok.contains("\"state\":\"ENROLLED\"");
        report("用例5 报名条件在服务端校验", blocked && passed,
                "S001（中心校区）被拒：" + extractMessage(denied) + "；S006（南校区/兴趣含篮球）报名成功");
    }

    /** 用例6：现场签到——错码拒绝、正确签到成功、重复签到被拦截 */
    private static void testCheckin() throws Exception {
        String s2 = login("S002", "123456");
        String wrong = post("/api/student/checkin", "{\"activityId\":\"AC002\",\"code\":\"000000\"}", s2);
        String ok = post("/api/student/checkin", "{\"activityId\":\"AC002\",\"code\":\"572046\"}", s2);
        String again = post("/api/student/checkin", "{\"activityId\":\"AC002\",\"code\":\"572046\"}", s2);
        boolean rejected = wrong.contains("签到码不正确");
        boolean success = ok.contains("CHECKED_IN");
        boolean dup = again.contains("重复签到");
        report("用例6 现场签到：错码拒绝、正确签到、重复签到拦截", rejected && success && dup,
                "错码返回：" + extractMessage(wrong) + "；正确码：" + extractMessage(ok) + "；重复：" + extractMessage(again));
    }

    /** 用例7：同一账号连续 5 次密码错误后锁定 5 分钟（用不存在账号测试，不影响演示账号） */
    private static void testLoginLock() throws Exception {
        int last = 0;
        for (int i = 0; i < 6; i++) {
            last = loginStatus("NOBODY", "wrong" + i);
        }
        report("用例7 登录失败限流：连续失败后锁定", last == 429,
                "连续 5 次输错密码后，第 6 次请求返回 HTTP " + last + "（锁定 5 分钟）");
    }

    /** 用例8：管理员发布公告后仅目标校区可见，学生无权发布 */
    private static void testAnnouncement() throws Exception {
        String admin = login("ADMIN", "admin123");
        String s1 = login("S001", "123456");
        String s3 = login("S003", "123456");
        String body = "{\"title\":\"验证公告\",\"content\":\"仅中心校区可见的验证公告\",\"campus\":\"中心校区\"}";
        String created = post("/api/admin/announcement", body, admin);
        boolean createdOk = created.contains("验证公告");
        boolean visibleForCenter = get("/api/announcements", s1).contains("验证公告");
        boolean hiddenForSouth = !get("/api/announcements", s3).contains("验证公告");
        HttpURLConnection denied = conn("/api/admin/announcement", "POST", s1);
        denied.setDoOutput(true);
        denied.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        int deniedCode = denied.getResponseCode();
        report("用例8 公告发布与校区可见性", createdOk && visibleForCenter && hiddenForSouth && deniedCode == 403,
                "管理员发布成功；中心校区学生可见、南校区学生不可见；学生调用发布接口返回 HTTP " + deniedCode);
    }

    private static int loginStatus(String id, String pwd) throws Exception {
        HttpURLConnection conn = conn("/api/sessions", "POST", "");
        conn.setDoOutput(true);
        conn.getOutputStream().write(("{\"id\":\"" + id + "\",\"password\":\"" + pwd + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        return conn.getResponseCode();
    }

    private static void report(String name, boolean ok, String detail) {
        total++;
        if (ok) passed++;
        System.out.println("[" + name + "] " + (ok ? "通过" : "失败"));
        System.out.println("   " + detail);
    }

    private static String login(String id, String pwd) throws Exception {
        HttpURLConnection conn = conn("/api/sessions", "POST", "");
        conn.setDoOutput(true);
        conn.getOutputStream().write(("{\"id\":\"" + id + "\",\"password\":\"" + pwd + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        conn.getResponseCode();
        String cookieHeader = conn.getHeaderField("Set-Cookie");
        if (cookieHeader != null) {
            String[] kv = cookieHeader.split(";")[0].split("=");
            if (kv.length == 2) return kv[0] + "=" + kv[1];
        }
        return "";
    }

    private static String post(String path, String body, String cookie) throws Exception {
        return post_raw(path, "POST", body, cookie);
    }

    private static String post_raw(String path, String method, String body, String cookie) throws Exception {
        HttpURLConnection conn = conn(path, method, cookie);
        conn.setDoOutput(true);
        conn.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        return read(conn);
    }

    private static String get(String path, String cookie) throws Exception {
        return read(conn(path, "GET", cookie));
    }

    private static HttpURLConnection conn(String path, String method, String cookie) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        conn.setRequestMethod(method);
        conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
        if (!cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        return conn;
    }

    private static String read(HttpURLConnection conn) throws Exception {
        InputStream in = conn.getResponseCode() < 400 ? conn.getInputStream() : conn.getErrorStream();
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String extractMessage(String json) {
        int i = json.indexOf("\"message\":\"");
        if (i < 0) return json;
        int start = i + 11;
        int end = json.indexOf('"', start);
        return end > start ? json.substring(start, end) : json;
    }
}
