-- ============================================================
-- 多校区校园活动推荐与名额分配系统 - 初始化脚本
-- 反复执行可重置演示数据（DROP + CREATE）
-- ============================================================
DROP DATABASE IF EXISTS campus_activity;
CREATE DATABASE campus_activity DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE campus_activity;

-- 用户：学生 / 主办方 / 校区管理员
CREATE TABLE sys_user (
    id          VARCHAR(32) PRIMARY KEY,
    password    VARCHAR(64) NOT NULL,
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
    enrolled     INT NOT NULL DEFAULT 0 COMMENT '已报名人数（占用正式名额）',
    waiting      INT NOT NULL DEFAULT 0 COMMENT '候补人数',
    status       VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PENDING/PUBLISHED/ENDED/CANCELLED',
    version      INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本，报名/递补时条件更新',
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_status(status),
    INDEX idx_campus(campus)
);

-- 报名记录：一个学生对一个活动只有一条记录，state 表达报名/候补/取消/跳过
-- queue_no 是候补序号；skip_reason 记录递补时被跳过的理由（资格复核失败留痕）
CREATE TABLE enrollment (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    activity_id  VARCHAR(32) NOT NULL,
    student_id   VARCHAR(32) NOT NULL,
    state        VARCHAR(16) NOT NULL COMMENT 'ENROLLED/WAITLISTED/CANCELLED/SKIPPED',
    queue_no     INT NOT NULL DEFAULT 0 COMMENT '候补序号，越小优先级越高',
    skip_reason  VARCHAR(255) NOT NULL DEFAULT '',
    created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_act_stu(activity_id, student_id),
    INDEX idx_queue(activity_id, state, queue_no)
);

-- 推荐理由留痕：每次推荐计算写入三维得分和文字理由，便于展示"推荐与资格分离"
CREATE TABLE recommend_trace (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    student_id   VARCHAR(32) NOT NULL,
    activity_id  VARCHAR(32) NOT NULL,
    interest_score INT NOT NULL,
    campus_score   INT NOT NULL,
    time_score     INT NOT NULL,
    total_score    INT NOT NULL,
    reason         VARCHAR(255) NOT NULL,
    created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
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
INSERT INTO sys_user(id,password,name,role,campus) VALUES
    ('ADMIN','admin123','校区管理员','ADMIN','中心校区'),
    ('O001','123456','张老师','ORGANIZER','中心校区'),
    ('O002','123456','李老师','ORGANIZER','南校区'),
    ('S001','123456','陈一鸣','STUDENT','中心校区'),
    ('S002','123456','林晓','STUDENT','中心校区'),
    ('S003','123456','王梓','STUDENT','南校区'),
    ('S004','123456','赵可','STUDENT','北校区'),
    ('S005','123456','孙悦','STUDENT','中心校区'),
    ('S006','123456','周航','STUDENT','南校区');

INSERT INTO student_profile(student_id,interests,free_slots) VALUES
    ('S001','竞赛,编程,人工智能','SAT-AM,SUN-AFT'),
    ('S002','讲座,文学,音乐','SAT-AM,SAT-AFT'),
    ('S003','竞赛,编程','SAT-AM'),
    ('S004','文体,篮球,音乐','SUN-AFT'),
    ('S005','人工智能,编程,讲座','SAT-AM,SUN-AFT'),
    ('S006','文体,篮球','SUN-AFT');

-- 活动：AC001 用于并发抢名额演示（capacity=1）；AC002 用于候补递补演示（满员+候补）
INSERT INTO activity(id,organizer_id,title,category,campus,location,start_time,end_time,reg_deadline,capacity,description,eligibility_campus,eligibility_tag,enrolled,waiting,status,version) VALUES
    ('AC001','O001','人工智能前沿讲座','讲座','中心校区','图书馆报告厅','2027-01-10 09:00:00','2027-01-10 11:00:00','2027-01-08 23:59:59',1,'邀请人工智能方向教授分享前沿进展与行业应用。','','',0,0,'PUBLISHED',0),
    ('AC002','O001','校园程序设计竞赛','竞赛','中心校区','信息楼301','2027-01-11 09:00:00','2027-01-11 12:00:00','2027-01-09 23:59:59',2,'面向全校学生的个人程序设计竞赛，现场上机。','','',2,2,'PUBLISHED',0),
    ('AC003','O002','校园歌手大赛','文体','南校区','大学生活动中心','2027-01-12 14:00:00','2027-01-12 17:00:00','2027-01-10 23:59:59',30,'校园歌手大赛初赛，欢迎围观。','','',0,0,'PUBLISHED',0),
    ('AC004','O002','篮球技巧训练营','文体','南校区','体育馆','2027-01-13 09:00:00','2027-01-13 11:00:00','2027-01-11 23:59:59',20,'运球、投篮与对抗技巧集中训练，需对篮球感兴趣。','南校区','篮球',0,0,'PUBLISHED',0),
    ('AC005','O001','创新创业分享会','讲座','中心校区','教学楼A101','2027-01-14 15:00:00','2027-01-14 17:00:00','2027-01-12 23:59:59',15,'创业校友分享项目孵化经验，仅限中心校区学生。','中心校区','',0,0,'PENDING',0);

-- AC002 满员：S001、S002 已报名；候补队列 S003（时间冲突，应被跳过）、S004（有资格，应递补）
INSERT INTO enrollment(activity_id,student_id,state,queue_no,skip_reason) VALUES
    ('AC002','S001','ENROLLED',0,''),
    ('AC002','S002','ENROLLED',0,''),
    ('AC002','S003','WAITLISTED',1,''),
    ('AC002','S004','WAITLISTED',2,'');

-- S003 已报名另一场与 AC002 同时段的活动 AC003（南校区歌手大赛 01-12，不算冲突）
-- 为制造真实冲突：S003 同时段还有一场活动 AC006
INSERT INTO activity(id,organizer_id,title,category,campus,location,start_time,end_time,reg_deadline,capacity,description,eligibility_campus,eligibility_tag,enrolled,waiting,status,version) VALUES
    ('AC006','O002','数据结构专题赛','竞赛','南校区','信息楼205','2027-01-11 09:30:00','2027-01-11 11:30:00','2027-01-09 23:59:59',10,'数据结构与算法专题竞赛，个人赛。','','',1,0,'PUBLISHED',0);
INSERT INTO enrollment(activity_id,student_id,state,queue_no,skip_reason) VALUES
    ('AC006','S003','ENROLLED',0,'');
