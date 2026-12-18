# Pleiades（昴宿星团）

面向高校学生的**纯本地原生 Android 校园效率助手**（Kotlin + Jetpack Compose + Material 3），零第三方中转服务器、零广告、零统计 SDK，采用 **GNU AGPL-3.0** 协议开源。

## 写在前面

> 本项目最初是为了方便自己日常校园生活「手搓」出来的个人效率工具——借助 AI 辅助开发，将社区里几个非常实用的开源轮子重新整合到了一套现代原生客户端中，并顺手加入了不少自己高频使用的功能。
>
> 现在将项目完整开源，一方面方便自己长期维护，另一方面也希望能帮到有同样需求的同学。如果你也想为自己的学校开发一款专属的教务 / 校园辅助应用，非常欢迎直接参考或 Fork 本项目进行二次适配（同类「金智 CAS + 强智教务 + 超星 LibSP」体系的高校仅需替换学校配置与解析规则即可快速迁移）。

---

## 核心特性

### 1. 学习通课程签到与寝室协作
- 支持多账号统一管理（主账号 + 室友账号）、常用教室 BD-09 坐标库、按课程绑定签到规则
- 支持普通/拍照、位置、二维码扫码、手势、签到码、人脸照签到及端侧 ONNX 滑块验证码推理
- 内置多人脸照片池轮换与实时防相似度变换机制，降低重复底照触发环境异常的概率
- 支持前台值守服务与基于课表时间窗口的智能轮询监控

### 2. 统一 DDL 管理与日历提醒
- 自动聚合学习通**作业、考试、随堂测验**以及**图书馆在借图书应还日期**
- WorkManager 后台定期同步、多档位提前通知提醒、一键导入系统日历

### 3. 校园教务与图书馆（纯客户端直连）
- **统一身份认证（CAS SSO）**：本地 AES-128-CBC 认证、动态跟踪重定向、图形验证码弹窗降级、异地登录/过期静默换票自愈；敏感凭据通过 **Android Keystore (AES-256-GCM)** 本地加密存储
- **周课表与教学周历**：7×6 网格课表（单双周/多段周次/同格多课）、离线缓存秒开、一键同步教务权威课表至自动签到监控
- **成绩与本地 AI 分析**：按学期自动精确统计加权均分与算术均分；支持填写个人 OpenAI 兼容 API Key 纯本地直连大模型生成学业分析报告
- **空教室查询**：默认锁定当前教学周 + 今日 + 当前/下一大节秒查可用自习室，支持查看占用详情
- **培养方案 / 全校课表 / 学生评教**：学分修读进度条、按班级/教师/课程检索全校排课、免登录注入 Cookie 的内置评教 WebView
- **超星 LibSP 图书馆**：免登录关键词/ISBN 扫码检索馆藏与实时架位，登录后查看当前借阅、借阅历史、一键续借，并自动把还书日同步到 DDL 系统
- **桌面今日课表小组件**：原生轻量 `AppWidgetProvider`，在手机桌面直接展示今日课程与待办 DDL

### 4. 双视觉主题系统
- 默认提供**黑白线条解构**极简视觉风格（纯白/纯黑画布、锐几何切角、1dp 结构线框、等宽数字排版）
- 同时保留 **Material You 动态取色**风格，支持在设置页随时切换主题及明暗模式（跟随系统 / 浅色 / 暗黑）

---

## 技术栈与架构

- **UI**：Kotlin 2.1 + Jetpack Compose (Material 3)
- **网络与解析**：OkHttp 4.12（连接池复用 + 域隔离 `CookieJar`）+ Jsoup 1.18 DOM 解析 + `kotlinx.serialization`
- **端侧能力**：Google ML Kit 条码扫描 + 精简版 ONNX Runtime 离线滑块推理
- **持久化**：单 JSON 本地缓存（`AppStore`）+ Android Keystore 敏感凭据加密
- **扩展其他高校**：学校地址与作息配置已解耦至 `data/CampusModels.kt` 的 `CampusSchoolConfig` 及 `core/campus/CampusProvider.kt`，其他高校可直接通过新增学校配置与适配器快速接入。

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

## 开源协议、致谢与免责声明

- **开源协议**：本项目基于 **[GNU Affero General Public License v3.0 (AGPL-3.0)](./LICENSE)** 开源发布。
- **上游项目与致谢**：详见 [NOTICE.md](./NOTICE.md)，诚挚感谢 `ChaoxingSignFaker (@aquamarine5)` 与贝壳小盒子系列开源库（`@Airmole`）。
- **免责声明**：本项目仅作为技术交流与学习研究使用，请勿用作任何商业用途或违法违规用途；所有请求均由用户设备本地直接访问对应官方服务，作者不对因使用本项目引发的任何后果承担责任。

## 作者与联系

- **Author**：[Glennado](https://github.com/Glennado)
- **Email**：`imissyou1001nights@gmail.com`
