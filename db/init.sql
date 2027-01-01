-- ============================================================
-- 多校区校园活动推荐与名额分配系统 - 初始化脚本
-- 反复执行可重置演示数据（DROP + CREATE）
-- 演示数据的时间均以「导入当天」为基准按天偏移，任何时候导入都能演示
--
-- 账号策略：主演示只需 3 个账号（学生 S001 / 主办方 O001 / 管理员 ADMIN），
--   S001 一个账号即可覆盖「已签到 · 已报名可签到 · 待确认名额 · 候补中 · 递补跳过 · 确认超时」六种状态；
--   S002–S008 为背景学生数据（密码均为 123456），用于填充候补队列与报名名单，演示时无需登录。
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

-- 站内通知：审核结果、候补递补、活动取消、公告等推送给相关用户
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

-- 校园公告：管理员发布，按目标校区展示（campus 为空表示全校）
CREATE TABLE announcement (
    id         INT AUTO_INCREMENT PRIMARY KEY,
    title      VARCHAR(100) NOT NULL,
    content    VARCHAR(1000) NOT NULL DEFAULT '',
    campus     VARCHAR(32) NOT NULL DEFAULT '' COMMENT '目标校区，空表示全校',
    created_by VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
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
-- 主演示账号（登录页展示）：学生 S001 / 主办方 O001 / 管理员 ADMIN
-- 背景学生 S002–S008（密码均为 123456）：仅用于填充候补队列、报名名单与统计，演示时无需登录
-- 密码哈希：ADMIN=admin123，其余账号=123456（库中存的是 salt:sha256 哈希）
INSERT INTO sys_user(id,password,name,role,campus,enabled) VALUES
    ('ADMIN','abc5896be9e427a0:99a3db76ef607ea631133af4c6d24341ce87927f461c994073cf295b986f0856','校区管理员','ADMIN','中心校区',1),
    ('O001','e4569c443fdb92fb:327d8f78c852c63b9887e438c5cd00427003f1cfbe10a8d43d765d377bd67611','张老师','ORGANIZER','中心校区',1),
    ('S001','fc5783fa2558beaf:95af20f20c6cb3bb0b1f5227cabf087b2c7efea2e2288ea66155acea8dcb7ca6','陈一鸣','STUDENT','中心校区',1),
    ('S002','efc2f3a0f57fa92e:48a2ae05ca969d15ba99968ce3e5c64f5a1005226f06cc743853f36a058b4a45','林晓','STUDENT','中心校区',1),
    ('S003','0ecc86fdc1dd6230:37ef892f9659aac81d1c8434950e7d11a44a5ec6beb56de1fa75a9ebaf657ae9','王梓','STUDENT','南校区',1),
    ('S004','d5ffa6dae1734195:0f4945515ba735f4d7ad7068f83bb3490b27b7ab290064a47fd4301ab2c9492d','赵可','STUDENT','北校区',1),
    ('S005','01026df032aa39ad:45dbf537fa559e08e4ba67849404996eeb7f02a37b2edffe778d8b5003ff12c7','孙悦','STUDENT','中心校区',1),
    ('S006','66c29f5ecb5b260a:65c76d1bf7743730a13781a838f947658bacec76a77f077c4416593469ba8786','周航','STUDENT','南校区',1),
    ('S007','78db925fbedcc29a:c8b84a5fa2d0349386177dfb1cccb88d448151286c77dadd43bd2763654d5f9c','吴桐','STUDENT','中心校区',1),
    ('S008','2d4b85bc6c0c47ba:4a08bb3fb5a918f3c6d2130557da70ec848d51cb5ddc15cb58b220a38f5b7793','郑好','STUDENT','中心校区',1);

-- 学生画像（S001 填了竞赛/编程/人工智能与周末空闲，推荐得分最丰富）
INSERT INTO student_profile(student_id,interests,free_slots) VALUES
    ('S001','竞赛,编程,人工智能','SAT-AM,SAT-AFT,SUN-AM,SUN-AFT'),
    ('S002','讲座,文学,音乐','SAT-AM,SAT-AFT,SUN-AFT'),
    ('S003','竞赛,编程,篮球','SAT-AM,MON-AFT'),
    ('S004','文体,篮球,音乐','SUN-AM,SUN-AFT'),
    ('S005','人工智能,编程,讲座','SAT-AM,SUN-AFT'),
    ('S006','文体,篮球','SUN-AFT'),
    ('S007','摄影,讲座,文学','SAT-AM,SAT-AFT'),
    ('S008','摄影,文体,讲座','SAT-AM,SUN-AFT');

-- 活动（时间以导入当天为基准偏移，主办方均为 O001）：
--   AC001 并发抢名额（1 个名额，初始无人报名，无报名条件）
--   AC002 满员 2/2 + 候补队列（S003 与 AC006 时间冲突，用于递补跳过）+ 已开启签到（签到码 572046）
--   AC003 文体活动（名额充裕，正常可报名；也已报名 2 人）
--   AC004 报名条件：限南校区 + 兴趣需含「篮球」
--   AC005 待审核（限中心校区）
--   AC006 竞赛（与 AC002 时间冲突，用于递补跳过）
--   AC007 已结束（6 人报名、4 人已签到，用于到场统计）
--   AC008 已取消（报名记录已清退为「已取消」）
--   AC009 已驳回（带驳回原因）
--   AC010 报名条件：限中心校区 + 兴趣需含「摄影」；满员 2/2；S001 递补时因条件不符被跳过（留痕）
--   AC011 满员 2/2 + 候补中：S001 持有待确认名额（OFFERED），S002 候补第 1，S006 因限校区被跳过
--   AC012 北校区社团招新市集（北校区活动）
--   AC013 职场礼仪讲座（满员 2/2，S001 候补第 1、S002 候补第 2）
--   AC014 迎新文艺晚会（名额充裕）
--   AC015 创意市集（报名已截止但活动未开始；学生推荐不再出现，主办方/管理端可见）
--   AC016 待审核（限北校区 + 兴趣需含「摄影」）
--   AC017 羽毛球双打友谊赛（满员 1/1；S001 曾获递补名额但确认超时，留痕 EXPIRED）
--   AC018 校园摄影大赛（限中心校区 + 兴趣需含「摄影」，尚有名额：S001 补画像后可直接报名）
INSERT INTO activity(id,organizer_id,title,category,campus,location,start_time,end_time,reg_deadline,capacity,
                     description,eligibility_campus,eligibility_tag,review_remark,checkin_code,checkin_open,
                     enrolled,waiting,status,version) VALUES
    ('AC001','O001','人工智能前沿讲座','讲座','中心校区','图书馆报告厅',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '23:59:59'),
        1,'邀请人工智能方向教授分享前沿进展与行业应用，现场设有交流答疑环节，名额仅 1 个。','','','','318492',0,0,0,'PUBLISHED',0),
    ('AC002','O001','校园程序设计竞赛','竞赛','中心校区','信息楼301',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '12:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '23:59:59'),
        2,'面向全校学生的个人程序设计竞赛，现场上机、限时答题，名额有限。','','','','572046',1,2,3,'PUBLISHED',0),
    ('AC003','O001','校园歌手大赛','文体','南校区','大学生活动中心',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '17:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '23:59:59'),
        30,'校园歌手大赛初赛，欢迎报名参赛或到场观赛。','','','','903517',0,2,0,'PUBLISHED',0),
    ('AC004','O001','篮球技巧训练营','文体','南校区','体育馆',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '23:59:59'),
        20,'运球、投篮与对抗技巧集中训练，由校篮球队教练带训，需对篮球感兴趣。','南校区','篮球','','246813',0,1,0,'PUBLISHED',0),
    ('AC005','O001','创新创业分享会','讲座','中心校区','教学楼A101',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '15:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '17:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '23:59:59'),
        15,'创业校友分享项目孵化经验与参赛心得，仅限中心校区学生。','中心校区','','','',0,0,0,'PENDING',0),
    ('AC006','O001','数据结构专题赛','竞赛','南校区','信息楼205',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '09:30:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '11:30:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 2 DAY), '23:59:59'),
        10,'数据结构与算法专题竞赛，个人赛，与程序设计竞赛时间部分重叠。','','','','468215',0,2,0,'PUBLISHED',0),
    ('AC007','O001','校园马拉松','文体','北校区','北校区田径场',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '08:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '12:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -2 DAY), '23:59:59'),
        50,'秋季校园马拉松，完赛发放纪念奖牌，已顺利结束并完成现场签到。','','','','135790',0,6,0,'ENDED',0),
    ('AC008','O001','露天电影夜','文体','南校区','南校区操场',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '19:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '21:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '23:59:59'),
        30,'露天电影放映，因天气原因活动已取消。','','','','',0,0,0,'CANCELLED',0),
    ('AC009','O001','电子竞技大赛','竞赛','中心校区','信息楼401',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 8 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 8 DAY), '18:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '23:59:59'),
        16,'校园电子竞技联赛，五人对战。','中心校区','','场地与中心校区期末考试安排冲突，请调整时间与场地后重新提交。','',0,0,0,'REJECTED',0),
    ('AC010','O001','校园摄影作品展','社团','中心校区','艺术楼展厅',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '16:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '23:59:59'),
        2,'校园摄影作品征集与展览，名额 2 个，需对摄影感兴趣。','中心校区','摄影','','802468',0,2,0,'PUBLISHED',0),
    ('AC011','O001','英语演讲比赛','竞赛','中心校区','外语楼语音室',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '16:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '23:59:59'),
        2,'英语演讲比赛决赛，限中心校区学生，名额 2 个。','中心校区','','','660318',0,2,1,'PUBLISHED',0),
    ('AC012','O001','北校区社团招新市集','社团','北校区','北校区学生活动中心',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 4 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 3 DAY), '23:59:59'),
        40,'各社团现场招新，欢迎北校区同学参加。','','','','204681',0,1,0,'PUBLISHED',0),
    ('AC013','O001','职场礼仪讲座','讲座','中心校区','学术报告厅',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '09:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '11:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 5 DAY), '23:59:59'),
        2,'职场沟通与礼仪规范分享，名额有限。','','','','771122',0,2,2,'PUBLISHED',0),
    ('AC014','O001','迎新文艺晚会','文体','中心校区','大学生活动中心',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 9 DAY), '19:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 9 DAY), '21:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 8 DAY), '23:59:59'),
        100,'迎新文艺晚会，歌舞、乐器、小品轮番上演，名额充裕。','','','','889911',0,1,0,'PUBLISHED',0),
    ('AC015','O001','创意市集','社团','南校区','南校区学生广场',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '10:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 1 DAY), '16:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '23:59:59'),
        20,'学生手作与创意摊位市集，报名已截止、活动尚未开始。','','','','556677',0,1,0,'PUBLISHED',0),
    ('AC016','O001','北校区摄影大赛','社团','北校区','北校区美术馆',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '14:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '16:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '23:59:59'),
        30,'北校区摄影作品评选与展出，需对摄影感兴趣。','北校区','摄影','','',0,0,0,'PENDING',0),
    ('AC017','O001','羽毛球双打友谊赛','文体','中心校区','体育馆',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '15:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '17:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 6 DAY), '23:59:59'),
        1,'双打友谊赛，名额 1 组（2 人组队报名），先到先得。','','','','731905',0,1,0,'PUBLISHED',0),
    ('AC018','O001','校园摄影大赛','社团','中心校区','艺术楼报告厅',
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 8 DAY), '10:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 8 DAY), '12:00:00'),
        TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL 7 DAY), '23:59:59'),
        20,'面向中心校区的摄影作品评比与分享，需对摄影感兴趣，尚有名额。','中心校区','摄影','','648203',0,0,0,'PUBLISHED',0);

-- ===================== 报名记录（覆盖全部 6 种状态；S001 一账号看全 6 种） =====================
-- 状态说明：ENROLLED 已报名 / WAITLISTED 候补中 / OFFERED 待确认名额 / SKIPPED 递补跳过 / EXPIRED 确认超时 / CANCELLED 已取消
INSERT INTO enrollment(activity_id,student_id,state,queue_no,skip_reason,offer_deadline,attended,checkin_at) VALUES
    -- AC002 满员 2/2：正式名额 S001、S002；候补队列 S003(1，与 AC006 时间冲突)、S004(2)、S005(3)
    ('AC002','S001','ENROLLED',0,'',NULL,0,NULL),
    ('AC002','S002','ENROLLED',0,'',NULL,0,NULL),
    ('AC002','S003','WAITLISTED',1,'',NULL,0,NULL),
    ('AC002','S004','WAITLISTED',2,'',NULL,0,NULL),
    ('AC002','S005','WAITLISTED',3,'',NULL,0,NULL),
    -- AC003 歌手大赛：普通报名（S004、S006）
    ('AC003','S004','ENROLLED',0,'',NULL,0,NULL),
    ('AC003','S006','ENROLLED',0,'',NULL,0,NULL),
    -- AC004 篮球训练营（限南校区 + 兴趣篮球）：S003 符合条件
    ('AC004','S003','ENROLLED',0,'',NULL,0,NULL),
    -- AC006 数据结构专题赛：S003、S005 已报名（S003 与 AC002 时间冲突，递补 AC002 时会被跳过）
    ('AC006','S003','ENROLLED',0,'',NULL,0,NULL),
    ('AC006','S005','ENROLLED',0,'',NULL,0,NULL),
    -- AC007 已结束的校园马拉松：6 人报名，4 人已现场签到
    ('AC007','S001','ENROLLED',0,'',NULL,1,TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '08:05:00')),
    ('AC007','S002','ENROLLED',0,'',NULL,1,TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '08:09:00')),
    ('AC007','S003','ENROLLED',0,'',NULL,0,NULL),
    ('AC007','S004','ENROLLED',0,'',NULL,1,TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '08:12:00')),
    ('AC007','S005','ENROLLED',0,'',NULL,1,TIMESTAMP(DATE_ADD(CURDATE(), INTERVAL -1 DAY), '08:20:00')),
    ('AC007','S006','ENROLLED',0,'',NULL,0,NULL),
    -- AC008 已取消的活动：原报名/候补记录全部转为「已取消」，并写明原因
    ('AC008','S001','CANCELLED',0,'主办方取消活动',NULL,0,NULL),
    ('AC008','S003','CANCELLED',0,'主办方取消活动',NULL,0,NULL),
    ('AC008','S004','CANCELLED',0,'主办方取消活动',NULL,0,NULL),
    ('AC008','S006','CANCELLED',0,'主办方取消活动',NULL,0,NULL),
    -- AC010 校园摄影作品展（限中心 + 摄影，2/2 满员）：S007、S008 已报名；S001 递补时因缺少「摄影」兴趣被跳过
    ('AC010','S001','SKIPPED',0,'不符合报名条件：本活动要求对「摄影」感兴趣，请先完善兴趣画像，跳过递补',NULL,0,NULL),
    ('AC010','S007','ENROLLED',0,'',NULL,0,NULL),
    ('AC010','S008','ENROLLED',0,'',NULL,0,NULL),
    -- AC011 英语演讲比赛（限中心，2/2）：S005 已报名；S001 持有待确认名额（OFFERED，8 小时内确认）；S002 候补第 1；S006 因限校区被跳过
    ('AC011','S001','OFFERED',0,'',DATE_ADD(NOW(), INTERVAL 8 HOUR),0,NULL),
    ('AC011','S002','WAITLISTED',1,'',NULL,0,NULL),
    ('AC011','S005','ENROLLED',0,'',NULL,0,NULL),
    ('AC011','S006','SKIPPED',0,'不符合报名条件：本活动仅限中心校区学生报名，跳过递补',NULL,0,NULL),
    -- AC012 北校区社团招新市集
    ('AC012','S004','ENROLLED',0,'',NULL,0,NULL),
    -- AC013 职场礼仪讲座（满员 2/2）：S007、S008 已报名；S001 候补第 1、S002 候补第 2
    ('AC013','S001','WAITLISTED',1,'',NULL,0,NULL),
    ('AC013','S002','WAITLISTED',2,'',NULL,0,NULL),
    ('AC013','S007','ENROLLED',0,'',NULL,0,NULL),
    ('AC013','S008','ENROLLED',0,'',NULL,0,NULL),
    -- AC014 迎新文艺晚会
    ('AC014','S008','ENROLLED',0,'',NULL,0,NULL),
    -- AC015 创意市集（报名已截止，活动未开始）
    ('AC015','S002','ENROLLED',0,'',NULL,0,NULL),
    -- AC017 羽毛球双打友谊赛（满员 1/1）：S001 曾获递补名额但超过 30 分钟未确认（EXPIRED），名额顺延给 S007
    ('AC017','S001','EXPIRED',0,'超过确认时限未确认，名额已顺延',NULL,0,NULL),
    ('AC017','S007','ENROLLED',0,'',NULL,0,NULL);

-- ===================== 校园公告（管理员发布，按校区展示） =====================
-- campus 为空表示全校可见；学生与主办方在公告栏按所属校区展示，同时推送到消息通知
INSERT INTO announcement(title,content,campus,created_by,created_at) VALUES
    ('2027 年春季学期校园活动统一线上报名通知',
     '本学期校园活动统一通过「校园活动服务平台」发布与报名。请同学们先完善兴趣画像与空闲时段，系统会按兴趣 50、校区 30、时间 20 加权推荐，推荐靠前不代表一定能报名，最终以报名时的资格校验为准。报名成功后请留意活动开始时间，活动开始前 2 小时内不可取消报名；每人同时最多持有 3 个未开始活动的正式名额。',
     '','ADMIN',DATE_SUB(NOW(), INTERVAL 1 DAY)),
    ('中心校区期末周活动场地调整',
     '期末复习周期间，中心校区图书馆报告厅与信息楼部分教室优先保障考试与复习使用。期间举办的活动请以主办方通知为准，如遇场地调整请留意活动详情更新，并提前 15 分钟到场签到。',
     '中心校区','ADMIN',DATE_SUB(NOW(), INTERVAL 5 HOUR)),
    ('南校区体育馆维修期间活动安排',
     '南校区体育馆将于本月进行灯光与地板维护，篮球技巧训练营等体育活动改在南校区田径场东侧临时场地集合，请报名同学提前 15 分钟到场，现场凭 6 位签到码签到。',
     '南校区','ADMIN',DATE_SUB(NOW(), INTERVAL 2 DAY));

-- ===================== 站内通知 =====================
-- 未读（read_flag=0）会在顶栏铃铛显示角标；已读=1
INSERT INTO notification(user_id,title,content,read_flag,created_at) VALUES
    ('S001','欢迎使用校园活动服务平台','完善兴趣画像与空闲时段后，「个性化推荐」会按你的兴趣、校区、空闲时间排序；推荐靠前不代表有资格，报名时仍会校验报名条件、时间冲突与名额。',0,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('S001','公告：2027 年春季学期校园活动统一线上报名通知','本学期校园活动统一通过「校园活动服务平台」发布与报名，请先完善兴趣画像与空闲时段，并在活动开始前完成签到。',0,DATE_SUB(NOW(), INTERVAL 1 DAY)),
    ('S001','候补递补待确认','你候补的活动「英语演讲比赛」已获得名额，请在 30 分钟内确认，逾期名额将顺延给下一位候补同学。',0,DATE_SUB(NOW(), INTERVAL 1 HOUR)),
    ('S001','名额确认超时','你获得的「羽毛球双打友谊赛」递补名额因超过 30 分钟未确认已失效，名额已顺延给下一位候补同学。',1,DATE_SUB(NOW(), INTERVAL 2 DAY)),
    ('S001','候补递补被跳过','你候补的活动「校园摄影作品展」在递补复核时被跳过：不符合报名条件：本活动要求对「摄影」感兴趣，请先完善兴趣画像，跳过递补。',1,DATE_SUB(NOW(), INTERVAL 2 DAY)),
    ('S001','活动取消通知','你报名/候补的活动「露天电影夜」已被主办方取消，无需到现场参加。',1,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('S002','欢迎使用校园活动服务平台','完善兴趣画像与空闲时段后，「个性化推荐」会按你的兴趣、校区、空闲时间排序。',1,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('S003','活动取消通知','你报名/候补的活动「露天电影夜」已被主办方取消，无需到现场参加。',0,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('S004','活动取消通知','你报名/候补的活动「露天电影夜」已被主办方取消，无需到现场参加。',1,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('S006','候补递补被跳过','你候补的活动「英语演讲比赛」在递补复核时被跳过：不符合报名条件：本活动仅限中心校区学生报名，跳过递补。',0,DATE_SUB(NOW(), INTERVAL 2 DAY)),
    ('S006','活动取消通知','你报名/候补的活动「露天电影夜」已被主办方取消，无需到现场参加。',1,DATE_SUB(NOW(), INTERVAL 3 DAY)),
    ('O001','活动审核通过','你发布的活动「校园程序设计竞赛」已通过审核，已对学生开放报名。',1,DATE_SUB(NOW(), INTERVAL 4 DAY)),
    ('O001','活动审核通过','你发布的活动「英语演讲比赛」已通过审核，已对学生开放报名。',1,DATE_SUB(NOW(), INTERVAL 4 DAY)),
    ('O001','活动被驳回','你发布的活动「电子竞技大赛」未通过审核，原因：场地与中心校区期末考试安排冲突，请调整时间与场地后重新提交。',0,DATE_SUB(NOW(), INTERVAL 1 DAY)),
    ('O001','公告：中心校区期末周活动场地调整','期末复习周期间，中心校区图书馆报告厅与信息楼部分教室优先保障考试与复习使用，期间活动请留意场地调整。',0,DATE_SUB(NOW(), INTERVAL 5 HOUR));

-- ===================== 推荐打分留痕（供管理端「推荐依据」查看） =====================
INSERT INTO recommend_trace(student_id,activity_id,interest_score,campus_score,time_score,total_score,reason) VALUES
    ('S001','AC001',50,30,20,100,'推荐依据：匹配兴趣「人工智能」；同校区便利；时间在空闲时段 SUN-AM'),
    ('S001','AC002',50,30,0,80,'推荐依据：匹配兴趣「竞赛」；同校区便利'),
    ('S001','AC011',50,30,0,80,'推荐依据：匹配兴趣「竞赛」；同校区便利'),
    ('S001','AC010',0,30,0,30,'推荐依据：同校区便利'),
    ('S002','AC002',0,30,20,50,'推荐依据：同校区便利；时间在空闲时段 SAT-AM'),
    ('S002','AC013',50,30,0,80,'推荐依据：匹配兴趣「讲座」；同校区便利'),
    ('S008','AC018',50,30,0,80,'推荐依据：匹配兴趣「摄影」；同校区便利');
