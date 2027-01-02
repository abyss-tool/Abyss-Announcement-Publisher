# Abyss Sovereign

**深渊工具（abyss-tool）组织控制台** —— 一枚 GitHub 令牌掌管整个组织。
仓库前身是「作者公告发布器」（Abyss-Announcement-Publisher），公告发布现在是其中一个页面；
其余页面覆盖组织总览、工作流、合并请求、议题、发布通道、用户反馈与模块注册表。

```
                    ┌──────────── Android App（Compose M3 + 液态玻璃导航栏）────────────┐
                    │ 总览 │ 公告 │ 运维（运行 / PR / 议题 / 发布 / 反馈 / 模块）│ 设置 │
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
| **总览** | 令牌身份与配额、组织脉搏（仓库 / 开放 PR / 开放 Issue / 24h 失败运行）、发布通道现状、最新公告、快捷操作（重签注册表 / 重建组织主页 / 同步插件索引 / 刷新仓库指标）、仓库清单（点进去直达该仓的运行列表） |
| **公告** | 仓库前身的全部职责：写公告（标题 / 正文 / 最低版本 / 配图 ≤9 / 附件 ≤20MB）→ 效果预览 → **单个原子 commit** 推送到内容仓；新增已发布公告的查看与删除、本机历史 |
| **运维 · 运行** | 全组织最近的工作流运行（逐仓并发聚合），按状态 / 仓库过滤；详情看作业与每一步，失败作业可就地查看日志尾部；重跑 / 重跑失败作业 / 取消；进行中的运行每 15 秒自动刷新 |
| **运维 · 合并请求** | 全组织开放 PR（Search API）→ 可合并性与检查汇总（check-runs + combined status）→ 评论 / 关闭 / **合并（squash）**。合并按钮只在「可合并 + 检查全绿」时可用，请求携带打开详情时的 head sha |
| **运维 · 议题** | 全组织开放 Issue（默认隐藏依赖更新噪音）→ 正文与评论 → 回复 / 关闭 / 重开 / 标签 |
| **运维 · 发布** | 深渊工具发布通道摘要（version.json / channel-health.json / patches.json / changelog.json）+ 全组织最近 Release 与资产 + 手动发布入口（Release / 插件 Patch Release） |
| **运维 · 反馈** | Abyss-Feedback 收件箱：按段阅读用户反馈（描述 / 环境 / 诊断日志 / 崩溃），回复、标记 bug / 建议、回复并关闭 |
| **运维 · 模块** | anurjs 注册表总览（模块 / 官方 / 内置 / 风险）、**一键重签索引并回写**（见下）、投稿 PR / Issue |
| **运维 · 触发工作流** | 通用表单：选仓库 → 选可手动触发的工作流 → 按 YAML 的 `workflow_dispatch.inputs` 动态渲染（choice / boolean / 文本）→ 确认触发 |
| **设置** | 令牌与组织（Keystore 加密；粘贴 / 显示 / 测试连接）、背景与玻璃、软件更新（增量补丁优先）、令牌权限指引、快捷入口 |

### 一键重签索引并回写（跨仓链路）

签名钥只在 Abyss-Tools 的 Actions secret 里，Abyss-Modules 没有。模块页把手工链路收成一步：
触发 `Sign Anur Registry` → 轮询运行直到结束 → 下载产物 `anur-registry-signature` → 取出 `registry.json.minisig`
→ 与 Abyss-Modules main 上的现有签名比对 → 不同则以单个原子 commit 回写。流程自带作用域，切页不中断。

## 液态玻璃（UI）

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
- **公告索引一致性**：读取索引与父提交钉在同一个 head（`expectedHead`），head 漂移即重读重算，杜绝丢更新；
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
