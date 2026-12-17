# Pleiades（昴宿星团）

面向高校学生的**纯本地原生 Android 校园效率助手**（Kotlin + Jetpack Compose + Material 3），零第三方中转服务器、零广告、零会员限制，采用 **AGPL-3.0** 协议开源。

## 核心特性

### 1. 学习通课程签到与寝室协作
- 支持多账号统一管理（主账号 + 室友账号）、常用教室 BD-09 坐标库、按课程绑定签到规则
- 支持普通/拍照、位置、二维码扫码、手势、签到码、人脸照签到及本地 ONNX 滑块验证码推理
- 支持前台值守服务与基于课表时间窗口的智能监控

### 2. 统一 DDL 管理与日历提醒
- 自动聚合学习通**作业、考试、随堂测验**以及**图书馆在借图书应还日期**
- WorkManager 后台定期同步、多档位提前通知提醒、一键导入系统日历

### 3. 校园教务与图书馆（纯客户端直连）
- **统一身份认证（CAS SSO）**：本地 AES-128-CBC 认证、动态跟踪重定向、图形验证码弹窗降级、异地登录/过期静默换票自愈；密码通过 **Android Keystore (AES-256-GCM)** 加密存储
- **周课表与教学周历**：7×6 网格课表（单双周/多段周次/同格多课）、离线缓存秒开、一键同步教务权威课表至自动签到监控
- **成绩与本地 AI 分析**：按学期自动精确统计加权均分与算术均分；支持填写个人 OpenAI 兼容 API Key 纯本地直连大模型生成学业分析报告
- **空教室查询**：默认锁定当前教学周 + 今日 + 当前/下一大节秒查可用自习室，支持查看占用详情
- **培养方案 / 全校课表 / 学生评教**：学分修读进度条、按班级/教师/课程检索全校排课、免登录注入 Cookie 的内置评教 WebView
- **超星 LibSP 图书馆**：免登录关键词/ISBN 扫码检索馆藏与实时架位，登录后查看当前借阅、借阅历史、一键续借，并自动把还书日同步到 DDL 系统
- **桌面今日课表小组件**：原生轻量 `AppWidgetProvider`，在手机桌面直接展示今日课程与待办 DDL

---

## 技术栈与架构

- **UI**：Kotlin 2.1 + Jetpack Compose (Material 3 / Material You 动态取色)
- **网络与解析**：OkHttp 4.12（连接池复用 + 域隔离 `CookieJar`）+ Jsoup 1.18 DOM 解析 + `kotlinx.serialization`
- **持久化**：单 JSON 本地缓存（`AppStore`）+ Android Keystore 敏感凭据加密
- **扩展其他高校**：学校地址与作息配置已解耦至 `data/CampusModels.kt` 的 `CampusSchoolConfig` 及 `core/campus/CampusProvider.kt`，同类「金智 CAS + 强智教务 + 超星 LibSP」高校可直接通过新增配置与适配实现接入。

---

## 本地构建说明

1. 确保已安装 JDK 17/21 与 Android SDK（`compileSdk = 35`、`minSdk = 26`）。
2. 在项目根目录 `local.properties` 中配置 Android SDK 路径；如需 Release 正式签名，请**不要把 `.jks` 提交到 Git**，而是在 `local.properties` 或环境变量中配置：
   ```properties
   sdk.dir=你的Android_SDK路径
   PLEIADES_STORE_FILE=你的keystore绝对路径
   PLEIADES_STORE_PASSWORD=keystore密码
   PLEIADES_KEY_ALIAS=key别名
   PLEIADES_KEY_PASSWORD=key密码
   ```
3. 执行构建：
   ```bash
   ./gradlew :app:assembleDebug
   ```

---

## 开源协议与致谢

本项目基于 **[GNU Affero General Public License v3.0 (AGPL-3.0)](./LICENSE)** 开源发布。上游项目致谢与免责声明请参见 [NOTICE.md](./NOTICE.md)。
