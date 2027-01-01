# 作者公告发布器（Abyss-Announcement-Publisher）

深渊工具的**作者公告发布端**：手机上写公告（文字 + 配图 + 附件），一键发送到内容仓
[`abyss-tool/Abyss-Announcements`](https://github.com/abyss-tool/Abyss-Announcements)，单个原子 commit
触发主 App 在升级后首启展示。

```
本 App 写公告（+ 配图 + 附件）──发送──▶ 内容仓单个原子 commit：
  ├─ index.json（新条目插到最前：id / title / date / body / images / files / minAppVersion）
  ├─ media/<时间戳>-<slug>-<N>.jpg（配图，长边 ≤1600px，JPEG 82）
  └─ files/<时间戳>-<slug>-<N>-<原名>（附件原样）
        ▼
主 App（Abyss-Tools）读取 index.json → 升级后首启：作者公告 →「下一步」→ 更新日志 → 完成（每版一次）
设置 → 更新 可复看 / 清除已读
```

## 技术

Kotlin 2.5.0 · AGP 9.1.1 · Gradle 9.3.1 · JDK 17 · Compose BOM 2026.12.00 · Material 3（M3 精致）· OkHttp 4.12 · 单模块、零 DI。
发布走 GitHub Git Data API（blob → tree → commit → update ref），不依赖 git 命令行。

## 使用

1. 右上角钥匙图标填入对内容仓有写权限的 PAT（classic `repo` / fine-grained `Contents: Read and write`），
   仅保存在本机 **Android Keystore** 加密存储。
2. 填标题 / 正文 / 可选最低版本，添加配图（相册多选）与附件（文件选择器）。
3. 点「一键发布」→ 单 commit 推送 → 弹窗显示 commit 链接。

## CI / 自动发布

| 工作流 | 触发 | 作用 |
| --- | --- | --- |
| `ci.yml` | 非主干 push / PR | `assembleDebug` + version.json 模板守护 + 上传调试 APK |
| `release.yml` | push main | versionCode 自增 → 签名出包 → GitHub Release → 回写 version.json |

签名（可选）：在仓库 Secrets 配置 `ABYSS_PUB_KEYSTORE_B64`（jks 的 base64）、`ABYSS_PUB_KEYSTORE_PASSWORD`、
`ABYSS_PUB_KEY_ALIAS`、`ABYSS_PUB_KEY_PASSWORD`；缺省用 debug 签名出包（仅供侧载测试）。
