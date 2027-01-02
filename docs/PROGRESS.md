# 进度与决策记录

> 这份文件记录 Abyss Sovereign 的落地进度和关键决策，便于在沙箱 / 会话丢失后接续。
> 状态以「最近一次 CI 全绿的 main」为准。

## 2027-01-03 · v2.1 —— 发布版本选择 + UI 重做

### 起因（用户对 v2.0.0.5 的反馈）

- 功能太少；公告没法自己选版本；
- UI / 液态玻璃没有理解怎么设计，布局大小问题很大；
- 没有抄到 apex-Administrator 的补丁更新、发布版本选择等核心流程。

### 已完成

- [x] **发布页重做**（`PublishScreen`，替代 `AnnounceScreen`）：作者公告 | 更新日志 双模式，共享「版本定位」卡
- [x] 公告**版本定向**：全部 / 线上最新版起 / 下一版起 / 自定义 → `minAppVersion`（主 App 的 `WhatsNewStore` 只对 `currentVersion >= minAppVersion` 展示）
- [x] **更新日志通道**（`ReleaseNotesRepository`）：读 / 写 `Abyss-Tools` 的 `docs/release-notes/v<版本>.md`，
      发送前按 `validate_release_notes.py` 同规则体检；「下一版 · 发送即发版」/「自定义未来版 · 缓发布（[skip release]）」
- [x] **发布通道操作**（`ChannelRepository`）：通道健康 / 差分腿索引、补发差分（`delta_repair.yml`）、
      手动交付 auto / patch / full（`auto-release.yml`）、手动发布（`release.yml`）、安装最新版（下载 → 对账 → 安装器）
- [x] 公告可编辑（`AnnouncementRepository.edit`）、删除走确认
- [x] **仓库中枢**（`RepoHubSheet`）：信息 / Secrets 名单 / 最近运行 / 文件浏览 / 在线编辑 → 直推默认分支 或 新分支 + PR
- [x] 设置：组织选择器（`user/orgs`）、启动锁定（KeyguardManager 设备凭据）、权限体检（`DiagnosticsRepository` 9 项只读探测）、令牌指引浮层
- [x] 总览：组织脉搏 + 近 7 天成败条形、深渊工具卡（线上版本 / 下版预告 / 通道健康）、快捷操作 2×2
- [x] **UI 设计规则落地**（`Common.kt`）：少而大的玻璃面、一条胶囊分段条 / 选择字段替代芯片墙、M3 默认字号层级、
      同窗口玻璃浮层 `GlassSheet` / `PickerSheet` / `ConfirmDialog` 替代 M3 底部弹层、列表两行制
- [x] `GitHubClient` 新增：`listDir` / `createBranch` / `createPull` / `createIssue` / `editRelease` / `orgMembers` / `orgSecretNames` / `repoSecretNames` / `myOrgs`

### 决策

| # | 决策 | 理由 |
| --- | --- | --- |
| 9 | 公告的「目标版本」用 `minAppVersion` 表达 | 主 App 的展示逻辑就是 `currentVersion >= minAppVersion`，不需要改内容仓契约 |
| 10 | 「下一版」用流水线同规则计算（AppInfo > 通道则取 AppInfo，否则通道补丁号 +1） | 和 Auto Release 算出的版本一致，公告 / 日志不会写错版本 |
| 11 | 更新日志写进 `docs/release-notes/v<版本>.md` 而不是新接口 | Auto Release 已优先读取该路径；零改动复用发布流水线 |
| 12 | 缓发布用 `[skip release]` | 流水线已有的跳过标记；「下一版」路径不带，发送即发版 |
| 13 | 浮层改为同窗口玻璃面 | M3 弹层是独立窗口，采不到壁纸，是上一版「玻璃没理解」的主要来源之一 |
| 14 | 写操作继续「确认一次、只发一次」 | 组织级令牌权限大；新增的 dispatch / commit / PR 全部走 `ConfirmDialog` |

### 待办 / 未验证

- [ ] 真机验收：新布局在窄屏（360dp 宽）下的分段条文字是否截断；玻璃浮层在低 API 的降级表现
- [ ] 真机验证：启动锁定在无锁屏设备上直接放行（符合预期，但需要看一眼提示文案）
- [ ] 更新日志「发送即发版」的端到端：需要一次真实的 Auto Release 闭环观察

## 2027-01-02 · v2.0.0 —— 从公告发布器到组织控制台

### 起因

- 仓库前身 `Abyss-Announcement-Publisher` v1.0.3：单屏表单，只能发公告；
- 用户要求：页面重做（M3 + 液态玻璃导航栏），功能对齐 `Ultra-Guru/apex-Administrator`，
  改名为 **Abyss Sovereign**，用令牌掌管整个 abyss-tool 组织。

### 已完成

- [x] 仓库改名 `abyss-tool/Abyss-Sovereign`（历史 / Release / 4 个签名 Secrets 全部保留，旧地址自动跳转）
- [x] 液态玻璃 UI 移植：`ui/glass/`（LiquidGlass / NavBar / GlassTuning / Backgrounds），导航栏改为 4 项竖排布局
- [x] 背景默认预设改为「深渊」配色；M3 色案 `SovereignTheme`
- [x] 数据层：`GitHubClient`（协程 OkHttp / 错误翻译 / 配额 / 大文件回退 blob / Git Data 原子提交含删除与 `expectedHead` 守卫）
- [x] 总览页：身份 / 组织脉搏 / 发布通道 / 最新公告 / 快捷操作 / 仓库清单
- [x] 公告页：发布（文字 / 配图 / 附件）+ 已发布公告查看 / 删除 + 效果预览 + 本机历史
- [x] 运维页：运行（聚合 / 过滤 / 作业步骤 / 日志尾部 / 重跑 / 取消）、合并请求（闸门合并 / 评论 / 关闭）、
      议题（回复 / 关闭 / 重开 / 标签）、发布（通道摘要 / Release / 手动入口）、反馈（收件箱）、模块（注册表 / 一键重签回写）
- [x] 通用「触发工作流」弹层（按 YAML inputs 动态渲染表单）
- [x] 设置：令牌（Keystore）/ 组织 / 背景 / 软件更新（xdelta3 补丁，VcdiffDecoder 设备端合成）
- [x] CI（编译 + Lint + 版本地板守护 + 调试 APK）与发版流水线（版本自增 / 签名 / 补丁 / version.json 双落点）

### 决策

| # | 决策 | 理由 |
| --- | --- | --- |
| 1 | 改名仓库而不是新建 | 保留历史、Release 与已配置的 `ABYSS_PUB_*` 签名 Secrets；GitHub 自动跳转旧地址 |
| 2 | `applicationId` 改为 `com.abyss.sovereign` | 产品已不是发布器；旧包名会误导。旧版可并存或卸载 |
| 3 | 工具链沿用 apex 的已验证矩阵（Kotlin 2.4.21 / AGP 9.1.0 / BOM 2026.09.00） | 不能本地编译，CI 一轮 10～15 分钟，必须把首轮风险压到最低 |
| 4 | 组织控制层用 `org.json` 而非 kotlinx-serialization | 十几个端点、字段多且可变；`opt*` 宽容解析比逐字段 DTO 更不容易在运行期踩空 |
| 5 | 写操作零自动重试；合并只在检查全绿且可合并时放开 | 组织级令牌权限很大，一次误操作代价高 |
| 6 | 公告索引与父提交钉在同一 head（`expectedHead`） | 前身 #1 修过「读旧索引写新树」的丢更新，这次从客户端层面杜绝 |
| 7 | 重签注册表做成「触发 → 等待 → 回写」一步式 | 这是记忆里明确记录的跨仓手工痛点（签名钥只在 Abyss-Tools） |
| 8 | 弹层 / 对话框内用 Material 3 原生组件 | 它们是独立窗口，玻璃底材采样不到背后壁纸 |

### 待办 / 未验证

- [ ] 真机验收：液态玻璃在低 API（26～30）的降级表现、底部导航栏 4 项在不同宽度的排版
- [ ] 发布流水线的签名：`ABYSS_PUB_KEYSTORE_*` 是否齐备只能由首轮 Release 验证（缺项会回退 debug 签名并在日志里告警）
- [ ] 首版无补丁（上一版不是 Sovereign 产物）；第二版起才有增量更新
- [ ] 可选：组织 `.github` 主页加上 Sovereign 的入口；`Abyss-Announcements` 仓描述更新为「由 Abyss Sovereign 发布」
