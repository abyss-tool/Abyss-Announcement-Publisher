# Abyss Sovereign

**深渊工具（abyss-tool）组织控制台** —— 一枚 GitHub 令牌掌管整个组织。
仓库前身是「作者公告发布器」（Abyss-Announcement-Publisher），公告发布现在是其中一个页面；
其余页面覆盖组织总览、工作流、合并请求、议题、发布通道、用户反馈与模块注册表。

```
                    ┌──────────── Android App（Compose M3 + 液态玻璃导航栏）────────────┐
                    │ 总览 │ 发布（作者公告 / 更新日志）│ 运维（运行 / PR / 议题 / 发布 / 反馈 / 模块）│ 设置 │
                    └───────────────────────────────┬─────────────────────────────────┘
                                                    │ GitHub REST（令牌只存本机 Keystore）
   ┌──────────────┬──────────────┬─────────────────┼──────────────┬──────────────┬──────────────┐
   ▼              ▼              ▼                 ▼              ▼              ▼              ▼
Abyss-Announcements  Abyss-Tools   Actions（全组织）  Pulls / Issues   Abyss-Tools-Release  Abyss-Feedback  Abyss-Modules
  作者公告内容仓      主仓 / 签名钥   触发 / 重跑 / 日志  搜索 / 合并 / 评论  version / patches.json  反馈收件箱      anurjs 注册表
```

## 页面

| 页面 | 做什么 |
| --- | --- |
| **总览** | 组织脉搏（仓库 / 开放 PR / 开放 Issue / 失败运行 + 近 7 天成败条形）、深渊工具（线上版本 / 下版预告 / 通道健康 + 直达「写更新日志」「写作者公告」）、最新公告、快捷操作（重签注册表 / 组织主页 / 同步插件索引 / 仓库指标）、仓库卡（前 6 个，点开可看全部）；任一仓库可进入**仓库中枢**（信息 / Secrets 名单 / 最近运行 / 文件浏览 / 在线编辑 → 直推或新分支 + PR） |
| **发布 · 作者公告** | 写公告（标题 / 正文 / 配图 ≤9 / 附件 ≤20MB）并选择**向哪些版本展示**：全部版本 / 线上最新版起 / 下一版起 / 自定义最低版本（映射到内容仓的 `minAppVersion`，「下一版」与发版流水线同一套算版规则）；已发布公告可查看、编辑、删除；两步效果预览（① 作者公告 → ② 更新日志） |
| **发布 · 更新日志** | 对齐 apex 的「发布版本选择」：共享一张**版本定位**卡（线上最新 / 主干 AppInfo / 下版预告）。按条目写 `docs/release-notes/v<版本>.md`（3～12 条，发送前按发版校验器实时体检）；目标可选「下一版 · 发送即发版」（直推 Abyss-Tools 主干，Auto Release 读取该文件并发版）或「自定义未来版 · 缓发布」（带 `[skip release]` 只落文件，等版本追上再展示）；已有的说明文件可载入编辑 / 删除未发版的草稿 |
| **运维 · 运行** | 全组织最近的工作流运行（逐仓并发聚合），按状态 / 仓库过滤；详情看作业与每一步，失败作业可就地查看日志尾部；重跑 / 重跑失败作业 / 取消；进行中的运行每 15 秒自动刷新 |
| **运维 · 合并请求** | 全组织开放 PR（Search API）→ 可合并性与检查汇总（check-runs + combined status）→ 评论 / 关闭 / **合并（squash）**。合并按钮只在「可合并 + 检查全绿」时可用，请求携带打开详情时的 head sha |
| **运维 · 议题** | 全组织开放 Issue（默认隐藏依赖更新噪音）→ 正文与评论 → 回复 / 关闭 / 重开 / 标签 |
| **运维 · 发布** | 深渊工具发布通道（版本 / 健康 / 差分腿）+ **补发差分**（Delta Repair）+ **手动交付**（Auto Release：auto / patch / full）+ **安装最新版**（下载 → SHA-256 对账 → 拉起系统安装器）+ 手动发布入口（Release / 插件 Patch Release）+ 全组织最近 Release（说明可就地编辑，资产可下载） |
| **运维 · 反馈** | Abyss-Feedback 收件箱：按段阅读用户反馈（描述 / 环境 / 诊断日志 / 崩溃），回复、标记 bug / 建议、回复并关闭 |
| **运维 · 模块** | anurjs 注册表总览（模块 / 官方 / 内置 / 风险）、**一键重签索引并回写**（见下）、投稿 PR / Issue |
| **运维 · 触发工作流** | 通用表单：选仓库 → 选可手动触发的工作流 → 按 YAML 的 `workflow_dispatch.inputs` 动态渲染（choice / boolean / 文本）→ 确认触发 |
| **设置** | 令牌与组织（Keystore 加密；组织可从令牌可见的组织里选；粘贴 / 显示 / 测试连接）、**启动锁定**（冷启动先验证设备锁屏凭据）、**权限体检**（9 项只读探测逐项打勾）、软件更新（增量补丁优先）、背景与玻璃、令牌权限指引、快捷入口 |

### 更新日志 → 自动发版（ abyss-tool/Abyss-Tools ）

`Abyss-Tools` 的 Auto Release 在每次主干推送时决定下一版（`AppInfo.VERSION_NAME` 高于通道版本就用它，否则通道补丁号 +1），
并且**优先读取 `docs/release-notes/v<版本>.md`** 作为发布说明（没有才自动生成）。Sovereign 据此提供两条路：

- **下一版 · 发送即发版**：按流水线算出的「下版预告」写文件，直推主干（不带 `[skip release]`）→ Auto Release 立即构建、签名、发版；
- **自定义未来版 · 缓发布**：写给更远的版本，提交带 `[skip release]`，只落文件不触发；等主干 `AppInfo` 追上该版本时自然随版发布。

条目规则与仓库里的 `validate_release_notes.py` 一致：3～12 条、单条 20～4000 字符、无占位词、无合并噪音、BREAKING 必须在第一条。

### 一键重签索引并回写（跨仓链路）

签名钥只在 Abyss-Tools 的 Actions secret 里，Abyss-Modules 没有。模块页把手工链路收成一步：
触发 `Sign Anur Registry` → 轮询运行直到结束 → 下载产物 `anur-registry-signature` → 取出 `registry.json.minisig`
→ 与 Abyss-Modules main 上的现有签名比对 → 不同则以单个原子 commit 回写。流程自带作用域，切页不中断。

## 液态玻璃（UI）

设计规则（`ui/Common.kt` 文件头有完整版）：

- **少而大的玻璃面**：一屏只放 2～4 张玻璃卡；页签、选项、选择字段都是「一条玻璃胶囊里的分段 / 一行字段」，不再用一面墙的小玻璃芯片
  （每个 `drawBackdrop` 都是一层 RenderEffect，芯片墙既糊又掉帧）；
- **可读的层级**：页标题 headlineSmall、卡标题 titleMedium、正文 bodyMedium、说明 bodySmall（M3 默认字号，不再出现 11sp）；
  列表行固定两行、行内边距 10dp；
- **浮层也是玻璃**：详情 / 编辑 / 选择 / 确认全部是同一窗口内的玻璃浮层（能采样真实壁纸），不再是割裂的 M3 底部弹层；
- **导航栏是唯一的折射英雄面**：其余玻璃面只做模糊 + 流光。
- 底材：**Kyant0 Backdrop 2.0.1**（折射 lens + 模糊 + 色彩提升 + 高光描边 + 内外阴影）；
- **恒深色玻璃导航栏**：四个页面项（总览 / 公告 / 运维 / 设置），全 App 唯一保留 lens 折射的英雄面；
- 背景可换：深渊（默认）/ 深海 / 落日 / 兰紫 / 石墨 五套漂移预设 + 相册图片（Ken Burns 缓推）；
  玻璃的表面色 / 流光色 / 折射强度由背景派生（`GlassTuning` 经 CompositionLocal 注入全部玻璃面）；
- 流光扫掠：全部玻璃面共享一个 9 秒周期的时钟（24fps，退后台冻结）；
- 性能分级：卡片 / 按钮 / 输入框只做 blur + 流光，不做 lens；长列表放在一张玻璃卡内而不是每行一张；
- API 分级降级由库内置：`< 31` 无模糊、`< 33` 无折射 → 纯半透明面。

## 安全口径

- **令牌**：Android Keystore AES-GCM 加密后落私有 prefs（`allowBackup=false`），仅驻留内存；不进日志、不进任何提交；
- **写操作只发一次**：触发 / 合并 / 评论 / 删除 / 关闭全部经确认对话框，没有自动重试；唯一例外是 Git Data
  提交在「分支被并发推进（422 non-fast-forward）」这一种可证明安全的情形下整体重来一次；
- **合并闸门**：可合并 + 非草稿 + 检查全绿才放开按钮，并携带 head sha（GitHub 侧拒绝已漂移的 PR）；
- **索引一致性**：公告索引与父提交钉在同一个 head（`expectedHead`），head 漂移即重读重算，杜绝丢更新；
- **缓发布安全**：`[skip release]` 只在「自定义未来版」路径附加，发送前确认对话框会写明目标版本与是否触发发版；
- **日志下载**：302 到签名 URL 后由 OkHttp 跨主机重定向并自动剥离 Authorization 头。

## 令牌权限

完整体验推荐 classic 令牌勾选 `repo` + `workflow`（`admin:org` 仅用于成员 / Secrets 名单）。
fine-grained 需 Organization permissions：Actions Read & write、Members Read（可选）；Repository permissions：
Contents / Issues / Pull requests / Workflows 读写 + Metadata 只读。设置页里有逐步指引。

## 自更新（单仓库补丁）

```
PR 合并 / 直推 main ──▶ build.yml（串行）
    ① 版本自增（versionCode = max(main version.json, 最新 Release 资产, 地板) + 1）
    ② 签名出包（ABYSS_PUB_KEYSTORE_* Secrets；缺任一项回退 debug 签名）
    ③ xdelta3 增量补丁（上一版 Sovereign APK → 本版，-S lzma）
    ④ version.json（版本 / 下载 / SHA-256 / 补丁 / 证书指纹）── Release 资产 + 提交 main（[skip ci]）
App「设置 → 软件更新」读取 main 的 version.json → 本机 == 补丁基底 → 设备上 VCDIFF 合成 → SHA-256 对账 → 安装
```

## CI / CD

| 工作流 | 触发 | 行为 |
| --- | --- | --- |
| `ci.yml` | PR / 非主干 push / 手动 | compileReleaseKotlin + lintRelease + 版本地板守护 + 调试 APK 产物 |
| `build.yml` | push main / 手动 | 版本自增 → 签名出包 → xdelta3 补丁 → version.json 双落点 → Release |

## 技术栈

Kotlin 2.4.21 · AGP 9.1.0（R8 9.4.24 固定）· Gradle 9.3.1 · Compose BOM 2026.09.00（compileSdk 37）· Material 3 ·
Kyant0 Backdrop 2.0.1 · OkHttp 4.12 · kotlinx-serialization（自更新清单）· org.json（组织控制层）· 单模块、零 DI。

## 内容仓契约（公告）

`abyss-tool/Abyss-Announcements`：`index.json`（`abyss-announcements-v1`，新条目插到最前）+ `media/<id>-<N>.jpg`
（长边 ≤1600px，JPEG 85，EXIF 摆正）+ `files/<id>-<N>-<原名>`。主 App 读取 index.json，升级后首启展示。
