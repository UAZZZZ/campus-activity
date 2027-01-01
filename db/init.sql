-- ============================================================
-- 多校区校园活动推荐与名额分配系统 - 初始化脚本
-- 反复执行可重置演示数据（DROP + CREATE）
-- 演示数据的时间均以「导入当天」为基准按天偏移，任何时候导入都能演示
-- ============================================================
DROP DATABASE IF EXISTS campus_activity;
CREATE DATABASE campus_activity DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE campus_activity;

-- 用户：学生 / 主办方 / 校区管理员
-- 密码不存明文：password = salt:sha256(salt + ':' + 明文)，校验在 PasswordUtil 中完成
CREATE TABLE sys_user (
    id          VARCHAR(32) PRIMARY KEY,
    password    VARCHAR(128) NOT NULL COMMENT '加盐哈希 salt:sha256(salt:明文)',
    name        VARCHAR(64) NOT NULL,
    role        VARCHAR(16) NOT NULL COMMENT 'STUDENT/ORGANIZER/ADMIN',
    campus      VARCHAR(32) NOT NULL COMMENT '所属校区',
    enabled     TINYINT NOT NULL DEFAULT 1,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 登录令牌（Cookie 令牌，支持无会话客户端）
CREATE TABLE login_token (
    token       VARCHAR(64) PRIMARY KEY,
    user_id     VARCHAR(32) NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user(user_id)
);

-- 学生画像：兴趣标签 + 空闲时段（用于推荐打分）
CREATE TABLE student_profile (
    student_id  VARCHAR(32) PRIMARY KEY,
    interests   VARCHAR(255) NOT NULL DEFAULT '' COMMENT '逗号分隔的兴趣标签',
    free_slots  VARCHAR(255) NOT NULL DEFAULT '' COMMENT '逗号分隔的空闲时段，如 MON-EVE,SAT-AFT'
);

-- 活动：名额与候补分开计数字段，状态驱动生命周期
CREATE TABLE activity (
    id           VARCHAR(32) PRIMARY KEY,
    organizer_id VARCHAR(32) NOT NULL,
    title        VARCHAR(128) NOT NULL,
    category     VARCHAR(32) NOT NULL COMMENT '讲座/竞赛/文体/社团',
    campus       VARCHAR(32) NOT NULL,
    location     VARCHAR(128) NOT NULL DEFAULT '',
    start_time   DATETIME NOT NULL,
    end_time     DATETIME NOT NULL,
    reg_deadline DATETIME NOT NULL COMMENT '报名截止时间',
    capacity     INT NOT NULL,
    description  VARCHAR(500) NOT NULL DEFAULT '' COMMENT '活动介绍',
    eligibility_campus VARCHAR(32) NOT NULL DEFAULT '' COMMENT '报名条件：限校区，空表示不限',
    eligibility_tag    VARCHAR(32) NOT NULL DEFAULT '' COMMENT '报名条件：兴趣标签要求，空表示不限',
    review_remark      VARCHAR(255) NOT NULL DEFAULT '' COMMENT '审核意见/驳回原因',
    checkin_code       VARCHAR(8) NOT NULL DEFAULT '' COMMENT '现场签到码（6 位数字），审核通过时生成',
    checkin_open       TINYINT NOT NULL DEFAULT 0 COMMENT '是否开启签到 0/1',
    enrolled     INT NOT NULL DEFAULT 0 COMMENT '已占用的正式名额（含待确认的 offer）',
    waiting      INT NOT NULL DEFAULT 0 COMMENT '候补人数',
    status       VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PENDING/PUBLISHED/ENDED/CANCELLED/REJECTED',
    version      INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，报名/递补时条件更新',
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_status(status),
    INDEX idx_campus(campus)
);

-- 报名记录：一个学生对一个活动只有一条记录，state 表达生命周期
-- queue_no 是候补序号；skip_reason 记录递补跳过/失效原因（留痕）
-- OFFERED：候补被选中获得名额，需在 offer_deadline 前确认，逾期转 EXPIRED 并顺延下一位
CREATE TABLE enrollment (
    id             INT AUTO_INCREMENT PRIMARY KEY,
    activity_id    VARCHAR(32) NOT NULL,
    student_id     VARCHAR(32) NOT NULL,
    state          VARCHAR(16) NOT NULL COMMENT 'ENROLLED/WAITLISTED/OFFERED/CANCELLED/SKIPPED/EXPIRED',
    queue_no       INT NOT NULL DEFAULT 0 COMMENT '候补序号，越小优先级越高',
    skip_reason    VARCHAR(255) NOT NULL DEFAULT '',
    offer_deadline DATETIME NULL COMMENT '候补转正（OFFERED）确认截止时间',
    attended       TINYINT NOT NULL DEFAULT 0 COMMENT '是否已现场签到 0/1',
    checkin_at     DATETIME NULL COMMENT '签到时间',
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_act_stu(activity_id, student_id),
    INDEX idx_queue(activity_id, state, queue_no),
    INDEX idx_offer(state, offer_deadline)
);

-- 站内通知：审核结果、候补递补、活动取消等推送给相关用户
CREATE TABLE notification (
    id         INT AUTO_INCREMENT PRIMARY KEY,
    user_id    VARCHAR(32) NOT NULL,
    title      VARCHAR(100) NOT NULL,
    content    VARCHAR(500) NOT NULL DEFAULT '',
    read_flag  TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_user(user_id, read_flag),
    INDEX idx_time(created_at)
);

-- 推荐理由留痕：每次推荐计算写入三维得分和文字理由，便于展示"推荐与资格分离"
CREATE TABLE recommend_trace (
    id             INT AUTO_INCREMENT PRIMARY KEY,
    student_id     VARCHAR(32) NOT NULL,
    activity_id    VARCHAR(32) NOT NULL,
    interest_score INT NOT NULL,
    campus_score   INT NOT NULL,
    time_score     INT NOT NULL,
    total_score    INT NOT NULL,
    reason         VARCHAR(255) NOT NULL,
    created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 操作日志：过滤器统一记录
CREATE TABLE operation_log (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    operator     VARCHAR(64) NOT NULL DEFAULT '',
    role         VARCHAR(16) NOT NULL DEFAULT '',
    method       VARCHAR(8)  NOT NULL,
    path         VARCHAR(255) NOT NULL,
    ip           VARCHAR(64) NOT NULL DEFAULT '',
    status       INT NOT NULL DEFAULT 0,
    cost_ms      INT NOT NULL DEFAULT 0,
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_time(created_at)
);

-- ===================== 演示数据 =====================
-- 演示密码：ADMIN=admin123，其余账号=123456（库中存的是 salt:sha256 哈希）
INSERT INTO sys_user(id,password,name,role,campus) VALUES
    ('ADMIN','abc5896be9e427a0:99a3db76ef607ea631133af4c6d24341ce87927f461c994073cf295b986f0856','校区管理员','ADMIN','中心校区'),
    ('O001','e4569c443fdb92fb:327d8f78c852c63b9887e438c5cd00427003f1cfbe10a8d43d765d377bd67611','张老师','ORGANIZER','中心校区'),
    ('O002','4da163006587f840:f07b35bfa513c826fd0cc4835ab8f0738996cc82cb0d4ebd52bdb878b4aa90f3','李老师','ORGANIZER','南校区'),
    ('S001','fc5783fa2558beaf:95af20f20c6cb3bb0b1f5227cabf087b2c7efea2e2288ea66155acea8dcb7ca6','陈一鸣','STUDENT','中心校区'),
    ('S002','efc2f3a0f57fa92e:48a2ae05ca969d15ba99968ce3e5c64f5a1005226f06cc743853f36a058b4a45','林晓','STUDENT','中心校区'),
    ('S003','0ecc86fdc1dd6230:37ef892f9659aac81d1c8434950e7d11a44a5ec6beb56de1fa75a9ebaf657ae9','王梓','STUDENT','南校区'),
    ('S004','d5ffa6dae1734195:0f4945515ba735f4d7ad7068f83bb3490b27b7ab290064a47fd4301ab2c9492d','赵可','STUDENT','北校区'),
    ('S005','01026df032aa39ad:45dbf537fa559e08e4ba67849404996eeb7f02a37b2edffe778d8b5003ff12c7','孙悦','STUDENT','中心校区'),
    ('S006','66c29f5ecb5b260a:65c76d1bf7743730a13781a838f947658bacec76a77f077c4416593469ba8786','周航','STUDENT','南校区');

INSERT INTO student_profile(student_id,interests,free_slots) VALUES
    ('S001','竞赛,编程,人工智能','SAT-AM,SUN-AFT'),
    ('S002','讲座,文学,音乐','SAT-AM,SAT-AFT'),
    ('S003','竞赛,编程','SAT-AM'),
    ('S004','文体,篮球,音乐','SUN-AFT'),
    ('S005','人工智能,编程,讲座','SAT-AM,SUN-AFT'),
    ('S006','文体,篮球','SUN-AFT');

-- 活动时间以导入当天为基准偏移：AC001 用于并发抢名额；AC002 用于候补递补 + 签到；
-- AC003 普通活动；AC004 带报名条件；AC005 待审核；AC006 与 AC002 时间冲突（用于演示递补跳过）
INSERT INTO activity(id,organizer_id,title,category,campus,location,start_time,end_time,reg_deadline,capacity,description,eligibility_campus,eligibility_tag,checkin_code,checkin_open,enrolled,waiting,status,version) VALUES
    ('AC001','O001','人工智能前沿讲座','讲座','中心校区','图书馆报告厅',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '23:59:59'),
        1,'邀请人工智能方向教授分享前沿进展与行业应用。','','','318492',0,0,0,'PUBLISHED',0),
    ('AC002','O001','校园程序设计竞赛','竞赛','中心校区','信息楼301',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '12:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '23:59:59'),
        2,'面向全校学生的个人程序设计竞赛，现场上机。','','','572046',1,2,2,'PUBLISHED',0),
    ('AC003','O002','校园歌手大赛','文体','南校区','大学生活动中心',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '17:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '23:59:59'),
        30,'校园歌手大赛初赛，欢迎围观。','','','903517',0,0,0,'PUBLISHED',0),
    ('AC004','O002','篮球技巧训练营','文体','南校区','体育馆',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '23:59:59'),
        20,'运球、投篮与对抗技巧集中训练，需对篮球感兴趣。','南校区','篮球','246813',0,0,0,'PUBLISHED',0),
    ('AC005','O001','创新创业分享会','讲座','中心校区','教学楼A101',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '15:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '17:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '23:59:59'),
        15,'创业校友分享项目孵化经验，仅限中心校区学生。','中心校区','','759130',0,0,0,'PENDING',0),
    ('AC006','O002','数据结构专题赛','竞赛','南校区','信息楼205',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '09:30:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '11:30:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '23:59:59'),
        10,'数据结构与算法专题竞赛，个人赛。','','','468215',1,1,0,'PUBLISHED',0);

-- AC002 满员：S001、S002 已报名；候补队列 S003（与 AC006 时间冲突，递补时被跳过）、S004（有资格，递补时获得待确认名额）
INSERT INTO enrollment(activity_id,student_id,state,queue_no,skip_reason) VALUES
    ('AC002','S001','ENROLLED',0,''),
    ('AC002','S002','ENROLLED',0,''),
    ('AC002','S003','WAITLISTED',1,''),
    ('AC002','S004','WAITLISTED',2,''),
    ('AC006','S003','ENROLLED',0,'');

-- 一条演示通知：学生端顶栏铃铛有未读角标
INSERT INTO notification(user_id,title,content) VALUES
    ('S001','欢迎使用校园活动服务平台','完善兴趣画像与空闲时段后，「个性化推荐」会按你的兴趣、校区、空闲时间排序；推荐靠前不代表有资格，报名时仍会校验报名条件、时间冲突与名额。');
