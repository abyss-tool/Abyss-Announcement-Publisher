# 进度与决策记录

> 这份文件记录 Abyss Sovereign 的落地进度和关键决策，便于在沙箱 / 会话丢失后接续。
> 状态以「最近一次 CI 全绿的 main」为准。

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
