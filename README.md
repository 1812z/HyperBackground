<div align="center">

<img src="docs/icon.png" width="120" alt="HyperBackground 图标" />

# HyperBackground

**为澎湃 OS 3 / 4 打造的系统应用背景与玻璃材质定制模块**

[![GitHub Release](https://img.shields.io/github/v/release/1812z/HyperBackground?style=flat-square&logo=github&color=black)](https://github.com/1812z/HyperBackground/releases)
[![Downloads](https://img.shields.io/github/downloads/1812z/HyperBackground/total?style=flat-square)](https://github.com/1812z/HyperBackground/releases)
[![License](https://img.shields.io/badge/License-MIT-orange?style=flat-square)](LICENSE)
![Android](https://img.shields.io/badge/Android-13%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
[![LSPosed](https://img.shields.io/badge/Framework-LSPosed-blueviolet?style=flat-square)](https://github.com/LSPosed/LSPosed)
![HyperOS](https://img.shields.io/badge/HyperOS-3%20%2F%204-orange?style=flat-square)

**[下载正式版](https://github.com/1812z/HyperBackground/releases/latest) · [更新日志](CHANGELOG.md) · [反馈问题](https://github.com/1812z/HyperBackground/issues)**

</div>

## 📱 效果预览

同一张壁纸，在设置里对比三种材质，再看看液态玻璃在日历月视图和日程卡片上的效果。点击截图可查看原图。

<table>
<tr>
<th width="25%">设置 · 液态玻璃</th>
<th width="25%">设置 · 柔光玻璃</th>
<th width="25%">设置 · 磨砂</th>
<th width="25%">日历 · 液态玻璃</th>
</tr>
<tr>
<td><a href="docs/screenshots/settings-liquid.jpg"><img src="docs/screenshots/settings-liquid.jpg" width="100%" alt="设置分组卡片与搜索框的边缘折射" /></a></td>
<td><a href="docs/screenshots/settings-soft.jpg"><img src="docs/screenshots/settings-soft.jpg" width="100%" alt="设置卡片的柔光高光与模糊" /></a></td>
<td><a href="docs/screenshots/settings-frost.jpg"><img src="docs/screenshots/settings-frost.jpg" width="100%" alt="磨砂效果下的设置列表" /></a></td>
<td><a href="docs/screenshots/calendar-liquid.jpg"><img src="docs/screenshots/calendar-liquid.jpg" width="100%" alt="日历月视图与日程卡片" /></a></td>
</tr>
</table>

## ✨ 功能介绍

<table>
<tr>
<td width="25%" valign="top">

**🖼️ 自定义背景**

为设置、我的设备、通讯录与拨号、短信分别选图，也可共用一张。透明度与模糊独立调节。

</td>
<td width="25%" valign="top">

**🧊 卡片与玻璃材质**

自定义颜色、磨砂、柔光玻璃、液态玻璃四种材质。深浅色分别配置，可按应用与组件生效。

</td>
<td width="25%" valign="top">

**🎲 随机背景**

从本地图库或自定义图片 API 抽取。可限定参与轮换的页面，关闭后恢复手动选图。

</td>
<td width="25%" valign="top">

**🌫️ 顶栏与底栏**

顶栏随列表滚动渐变模糊。支持透明顶栏、底部渐变，以及弹窗和底部面板材质。

</td>
</tr>
<tr>
<td valign="top">

**📲 我的设备**

支持图片、GIF、动态 WebP、MP4 与 WebM。机型、处理器、内存等显示信息可自定义。

</td>
<td valign="top">

**📞 通讯录与拨号**

拨号盘可单独选图，支持缩放、定位与圆角裁切，与联系人整页背景叠加共存。

</td>
<td valign="top">

**📅 日历与系统应用**

日历月视图与日程卡片、手机管家首页的体检球与常用功能区均可应用玻璃材质。

</td>
<td valign="top">

**🔐 敏感界面保护**

登录、授权、锁屏凭据、支付、紧急呼叫等界面保持系统原样，不注入背景。

</td>
</tr>
</table>

## 🚀 安装与使用

1. 确认设备运行 HyperOS 3 或 4，Android 版本至少为 13，并已安装支持现代 Xposed API 的 LSPosed 框架。
2. 从 [GitHub Releases](https://github.com/1812z/HyperBackground/releases) 下载 APK，安装后在 LSPosed 中启用 **HyperBackground**（`com.ciallo.hyperbackground`）。
3. 在作用域里勾选要修改的应用。首次体验建议先勾选 **设置**，然后结束设置进程并重新打开。
4. 打开 **HyperBG**，为设置主页选一张背景，再选择卡片材质。壁纸细节较多时，可以先用磨砂，调高模糊强度以便阅读文字。

> **兼容性**　不同系统和应用版本的界面结构可能不同。[推荐作用域](app/src/main/resources/META-INF/xposed/scope.list) 中的应用不一定支持全部效果。手动添加其他应用后，只有能识别的组件才会应用材质。
>
> **从其他分支迁移**　同包名但签名不同的 APK 无法直接覆盖安装。卸载会清除应用数据，请先备份配置和原始素材。

## 项目文档

- [材质、壁纸与作用域设置](docs/dynamic-adaptation-guide.md)
- [适配开发规范](docs/development-guidelines.md) · [组件职责与适配入口](docs/miuix-component-adaptations.md)
- [柔光玻璃 API](docs/soft-glass-api.md)

## 🔄 检查更新

默认在打开模块时检查 [最新正式版](https://github.com/1812z/HyperBackground/releases/latest)。选择「更新」会打开发布页，下载 APK 后手动安装。选择「取消」会忽略该版本的自动提醒，仍可在更新日志页手动检查。

## 🔨 本地构建

准备 JDK 21 和 Android SDK 37.2，使用仓库自带的 Gradle Wrapper。在 Windows PowerShell 中运行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

发布前按[签名说明](docs/signing.md)配置密钥，再运行 `.\gradlew.bat :app:assembleRelease`（Bash 下使用 `bash gradlew :app:assembleRelease`）。生成的 APK 位于 `app/build/outputs/apk/release/`，上传时建议命名为 `HyperBackground-v<versionName>.apk`。

## 🙏 作者与反馈

本分支由 [芥子（@1812z）](https://github.com/1812z) 维护，基于[苍簇](https://www.coolapk.com/u/18795532)的 [HyperBackground](https://github.com/Solomonstery/HyperBackground) 开发。

遇到问题请在[本仓库 Issues](https://github.com/1812z/HyperBackground/issues) 提交机型、HyperOS 版本、模块与目标应用版本、复现步骤。附上截图或日志前请先遮盖个人信息。

## 📄 许可证

本项目采用 [MIT 许可证](LICENSE)。第三方组件及其授权说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
