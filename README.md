# 在线考试系统（exam-system）

一套面向高校课程考核的在线考试平台，覆盖题库建设、组卷发布、考场编排、在线作答、自动判分、人工阅卷、成绩发布与学情分析的完整流程。教师与学生通过浏览器使用，无需安装客户端。

## 功能概览

| 角色 | 功能 |
|---|---|
| 管理员 | 系统概览、账号管理（增删改查 / 重置密码 / 解锁）、系统参数、数据备份（JSON / SQL）、操作日志 |
| 出题教师 | 录入题目、随机或手动组卷、生成试卷打印 / 导出 PDF |
| 一般教师 | 主观题批改、成绩管理、复核调整、发布成绩、导出 Excel、统计报表、AI 班级学情分析 |
| 学生 | 查看考试与准考证、在线作答（倒计时、自动保存）、我的成绩与个人学情分析 |

主要特性：

- 客观题（单选 / 多选 / 判断）交卷时自动判分，主观题（填空 / 简答）人工阅卷
- 考试发布即完成排座，随机生成座位号与考号，可打印准考证
- 考试过程中切屏、失焦、重复进入或关闭浏览器，服务端判定中断并终止考试，且不可再次进入
- 学情分析双通道：配置大模型密钥时调用 OpenAI 兼容接口，未配置时使用内置规则引擎离线生成同结构报告
- 并发控制采用「按考生维度的细粒度锁 + 数据库唯一约束」双层方案

## 技术栈

- Spring Boot 3.2.5、Java 17、Maven
- Spring Data JPA / Hibernate、MySQL 8.0
- spring-security-crypto（BCrypt 密码哈希）
- EasyExcel 3.3.2（成绩导出）
- springdoc-openapi 2.5.0（Swagger UI）
- 前端：原生 HTML / CSS / JavaScript，位于 `src/main/resources/static`

## 快速开始

### 1. 环境要求

- JDK 17 及以上（`java -version` 可验证）
- MySQL 8.0，已启动服务
- 默认端口 8080

### 2. 数据库配置

`src/main/resources/application.yml` 中数据源部分如下，连接串已带 `createDatabaseIfNotExist=true`，数据库不存在时会自动创建：

```yaml
spring:
  config:
    import: optional:file:./application-local.yml
  datasource:
    url: jdbc:mysql://localhost:3306/exam_system?useUnicode=true&characterEncoding=utf-8&serverTimezone=Asia/Shanghai&createDatabaseIfNotExist=true
    username: ${DB_USERNAME:root}
    password: ${DB_PASSWORD:}
```

仓库中不保存真实密码。本地运行时在**项目根目录**新建 `application-local.yml`（该文件已被 `.gitignore` 排除，不会提交）：

```yaml
spring:
  datasource:
    username: root
    password: 你的密码
```

不建这个文件时，也可以通过环境变量注入：

```powershell
$env:DB_USERNAME="root"
$env:DB_PASSWORD="你的密码"
```

表结构由 `ddl-auto: update` 维护，无需手工执行建表语句。

### 3. 启动

用 IntelliJ IDEA 打开项目根目录，等待 Maven 依赖下载完成，运行主类 `org.example.ExamSystemApplication`。或在命令行执行：

```bash
mvn spring-boot:run
```

控制台出现 `Tomcat started on port 8080` 即启动成功。

### 4. 访问

- 系统入口：http://localhost:8080/
- 接口文档：http://localhost:8080/swagger-ui.html

首次启动会自动建表并写入一套演示数据（1 名管理员、2 名教师、3 名学生、1 门课程、6 道题目）。

### 5. 旧库升级

如果数据库是从早期版本升级而来（已存在作答记录与成绩记录），先执行：

```bash
mysql -u root -p exam_system < db-migration-concurrency.sql
```

该脚本会清理历史重复数据，并为 `answer_record(exam_id, student_id, question_id)` 与 `score_record(exam_id, student_id)` 补上唯一约束——这是并发控制的数据库层防线。全新库由 JPA 直接建表，无需执行。

## 默认账号

初始密码统一为 `123456`，正式使用前请由管理员重置。

| 账号 | 姓名 | 角色 |
|---|---|---|
| admin | 系统管理员 | 管理员 |
| teacher | 张老师 | 出题教师 |
| teacher2 | 王老师 | 一般教师 |
| student1 | 李小明 | 学生（软件1班） |
| student2 | 王小红 | 学生（软件1班） |
| student3 | 赵小刚 | 学生（软件2班） |

登录页提供演示账号快捷入口，点击可自动填入账号与图形验证码。

## 目录结构

```
ycl/
├── src/main/java/org/example/
│   ├── config/          # 初始化数据、密码编码器、跨域等配置
│   ├── controller/      # 6 个控制器，共 40 个 REST 接口
│   ├── entity/          # 13 个实体，对应业务表
│   ├── repository/      # Spring Data JPA 数据访问
│   └── service/         # 业务逻辑（考试、成绩、AI 分析、系统配置等）
├── src/main/resources/
│   ├── static/          # index / student / teacher / admin 四个页面
│   └── application.yml
├── db-migration-concurrency.sql   # 并发约束迁移脚本
├── init.sql                       # 初始化表结构参考
├── API.md                         # 接口速查
└── pom.xml
```

## 配置项

关键行为参数保存在 `system_config` 表中，可在「管理员 → 系统参数」页面在线修改，保存即生效，无需重启：

| 分组 | 参数 | 默认值 |
|---|---|---|
| 基础设置 | system.name / notice.content | 在线考试系统 / 欢迎语 |
| 安全设置 | login.max.fail.count / login.lock.minutes | 5 次 / 10 分钟 |
| 考试设置 | exam.default.duration.minutes | 120 |
| 成绩设置 | student.see.unpublished.score | false |
| 备份设置 | backup.retention.days | 30 |
| AI 设置 | llm.enabled / llm.base-url / llm.api-key / llm.model | false / DeepSeek / 空 / deepseek-chat |

启用大模型分析：在 AI 设置中填入 `llm.api-key`，并把 `llm.enabled` 置为 `true`。密钥为空时系统自动降级为本地规则分析，页面标注「本地智能分析」。

## 注意事项

- 及格线当前按绝对分值 60 分计算，与试卷总分无关
- 接口以参数识别操作对象，未接入服务端令牌鉴权，适合受控的教学内网环境；对外开放前建议补充 JWT 或会话鉴权
- JVM 内锁只在单实例内有效，多实例部署需改用分布式锁，数据库唯一约束作为兜底
