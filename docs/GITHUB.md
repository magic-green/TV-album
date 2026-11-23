# GitHub 仓库配置（供人工操作）

目标：让搜索「局域网电视相册 / LAN TV photo browser / 电脑文件夹投屏到电视」的人能找到这个仓库。AI 不代跑需要账号权限的操作，以下直接复制粘贴即可。

## 1. 仓库名（Repository name）

建议改名：

```
lan-tv-photo-browser
```

理由：英文短词、包含 LAN / TV / photo / browser 四个检索词，比 `TV-album` 更具体。GitHub 改名后旧地址会自动重定向到新地址，本地 remote URL 建议同步更新：

```bash
git -C C:/Users/jason/WorkBuddy/2026-08-05-20-48-53/tvphoto remote set-url github https://github.com/magic-green/lan-tv-photo-browser.git
```

Gitee 仓库名保持不变。

改名后把 README 里的 Release 链接更新为新地址：

```
https://github.com/magic-green/lan-tv-photo-browser/releases
```

## 2. About（仓库简介）

直接粘贴：

```
LAN local network photo browser, browse computer folder photos on smart TV | 局域网相册浏览器，电视客户端直接读取电脑文件夹，无云、不上传、本地私有，家庭相册投屏
```

这一行同时覆盖英文搜索词（LAN / local network / photo browser / smart TV）和中文长尾词（局域网相册 / 电脑文件夹 / 家庭相册 / 投屏）。

## 3. Topics（主题标签）

⚠️ GitHub Topics 规则：只能用小写字母、数字、连字符，**不支持中文**。豆包建议里的「家庭相册 / 局域网 / 电视相册」无法作为 Topic 添加，中文关键词已经放进 About 和 README。

按顺序添加：

```
photo-browser
lan
local-network
tv-client
media-share
privacy-first
home-photo
family-photo
android-tv
smart-tv
self-hosted
photo-gallery
local-file
windows
python
```

## 4. Release（预编译包）

进入 Releases → Draft a new release：

- Tag：`v2.2.1`
- Title：`TV Album v2.2.1 — 局域网电视相册`
- 描述：直接粘贴 [release-notes-v2.2.1.md](release-notes-v2.2.1.md)
- 附件：`dist/TV-album-v2.2.1.apk`
- SHA256：`71ac39c3323183b3593be4253ab4763edabe01a4f6feb2287a633be4140bbddd`

## 5. 置顶 FAQ Issue

新建 Issue，标题：

```
【FAQ】局域网电视相册常见问题：搜不到 / 连不上 / 照片不显示 / 遥控器怎么按
```

正文：复制 [faq-issue.md](faq-issue.md) 的全部内容。发布后打开 Issue → 右上角 `...` → `Pin issue`，让它置顶在仓库首页。

## 6. 校验清单

- [ ] 仓库名包含 `lan` / `tv` / `photo` / `browser`
- [ ] About 同时有中英文长尾关键词
- [ ] Topics 已加 15 个英文标签（中文不能加）
- [ ] README 首屏有实景截图和 5 分钟快速开始
- [ ] README 覆盖：局域网、电视相册、文件夹映射、本地相册
- [ ] Release 上传 `TV-album-v2.2.1.apk`
- [ ] FAQ Issue 已置顶
