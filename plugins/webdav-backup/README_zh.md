---
turboismReadmeSchema: 1
pluginId: dev.turboism.plugin.webdav
version: 0.68.13
kind: feature
status: preview
delivery: store-candidate
category: workflow
tags: backup, webdav, automation
turboismApi: "[0.70.19,)"
requiresCubism: true
interface: swing
---

# WebDAV 自动备份同步插件

> **Turboism 官方插件** · **状态：预览版**

将 Cubism 备份构件上传至用户配置的 WebDAV 端点。

| 详情 | 值 |
|---|---|
| 版本 | `0.68.13` |
| 插件 ID | `dev.turboism.plugin.webdav` |
| 类别 | `workflow` |
| 标签 | backup, webdav, automation |
| 需要 Cubism | 是 |
| 界面 | `swing` |
| 许可证 | 项目许可证 |

## 功能概述

- 将端点控件贡献到共享的**插件设置**窗口，不再添加 Turboism 菜单项。
- 可在保存触发或主机自动备份时上传 `.cmo3` 构件，并采用有边界的重试。
- 使用 JDK `HttpClient`；凭据不会显示在设置窗口中，也不会出现在诊断信息里。

## 要求与兼容性

- **SDK API 范围：**`[0.70.19,)`。
- **Cubism：**需要 Cubism。Turboism 当前仅接受下方兼容性说明中列出的经过审查的精确 Editor 构件；本插件仅在其声明的服务和能力可用时公开相应的面向主机功能。
- **界面模式：**`swing`（插件自有的 WebDAV 备份窗口）。
- **插件依赖项：**未声明。

<!-- compatibility:begin -->
**Cubism Editor 版本支持（自动生成）：** 全部审核版本（5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05，共 21 个精确版本）.
完整功能（审核版本）：5.0.00–5.0.06, 5.1.00–5.1.03, 5.2.00–5.2.03, 5.3.00–5.3.05。
完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md)
<!-- compatibility:end -->

## 安装与启用

此官方插件随 Turboism 捆绑发布，也可通过**插件市场**获取。在**插件管理**中启用、禁用或卸载已安装的插件。

## 使用方法

1. 打开**插件设置**并选择 **WebDAV 备份**选项卡（也可在**插件管理**中该插件的条目里打开同一页面）。
2. 输入 HTTP(S) 端点、远程路径、可选用户名和密码、触发模式、超时、TLS 及重试设置。已保存的密码只显示占位符；输入新值即可替换。
3. 启用同步并点击**确定**保存，保存后同步目标立即重建。
4. 运行 **测试 WebDAV 连接**命令（例如在命令面板中）探测已保存的端点，结果显示在运行时对话框中。

## 功能能力

插件清单中未声明任何能力。

## 权限

| 权限 | 范围 | 请求原因 |
|---|---|---|
| `turboism.config.plugin.read` | `application` | 读取 backup/webdav.cfg 端点配置。 |
| `turboism.event.subscribe` | `application` | 订阅 BackupCompletedEvent 以便上传新的备份构件。 |
| `turboism.cubism.backup.observe` | `application` | 观察备份完成事实，并通过受权限控制的 `BackupArtifactHandle` 读取运行时签发的构件字节；临时构件也经由同一柄删除。 |
| `turboism.config.plugin.write` | `application` | 通过 backup/webdav.cfg 的类型化键持久保存插件设置中编辑的 WebDAV 端点设置。 |
| `turboism.action.register` | `application` | 注册用于探测已保存端点的 backup.webdav.test-connection 命令。 |
| `turboism.ui.settings.contribute` | `application` | 将 WebDAV 端点控件贡献到共享的插件设置窗口。 |
| `turboism.ui.dialog.contribute` | `application` | 通过运行时渲染的对话框报告连接测试结果。 |
| `turboism.ui.status.notify` | `application` | 当 WebDAV 备份或上传失败时，在主机状态栏中通知用户。 |
| `turboism.cubism.model.observe` | `application` | 观察模型和动画的保存生命周期，以触发由保存触发的备份。 |
| `turboism.network.fetch` | `application` | 通过 JDK HttpClient（MKCOL/PROPFIND/PUT/GET/DELETE）在用户配置的 WebDAV 端点上传、列出和下载备份构件；绝不跟随重定向。 |
| `turboism.file.write` | `application` | 通过临时文件将下载的远程备份副本非破坏性地写入插件数据存储，避免覆盖现有本地文件。 |

## 隐私与数据

### 网络

连接到用户配置的 WebDAV HTTP(S) 端点，并使用 `MKCOL`、`PROPFIND` 和 `PUT`。可选的 Basic 身份验证会将配置的用户名和密码发送至该端点。配置的保存或自动备份触发器触发后，传输可以自动运行。禁用 TLS 验证会使客户端接受任意证书，网络攻击者可借此拦截备份流量（中间人攻击）；除受信任的私有端点外请保持启用。

### 本地数据

将端点设置和凭据存储在 `backup/webdav.cfg` 的插件配置中。密码以明文存储——配置存储没有凭据保险箱机制——其保护依赖所有者专属文件权限；插件设置不会显示密码（以占位符代替已保存的值），日志和对象渲染中也会删改。插件为上传目的读取符合条件的备份文件。

### 遥测

本插件不会发送遥测数据。

插件生命周期和故障记录可显示在 Turboism 的会话日志和 Cubism 的主机日志中，并附有插件 ID。

## 状态与限制

- **状态：**预览版。
- 需要可访问的 WebDAV 服务器以及 Cubism 保存/备份生命周期事件。
- 无效文件、端点失败、被中断的请求和耗尽重试次数均会以失败关闭的方式处理；在服务器接受上传前，不会假定远程备份成功。

## 故障排除

| 症状 | 检查项 |
|---|---|
| 端点测试失败 | 运行 **测试 WebDAV 连接**，并验证 URL、远程路径、凭据、TLS 设置以及服务器的 WebDAV 支持。 |
| 未上传备份 | 确认同步已启用、触发模式与事件相符，并检查插件范围内的日志记录。 |
| 重复出现服务器错误 | 检查 HTTP 状态和重试设置；插件仅重试有边界的瞬态失败。 |
| 升级后出现两个 WebDAV 条目 | 插件已改名为 `plugins/webdav-backup.jar`；托管升级会按内嵌插件 id 删除改名前的 `backup.jar`，旧 id `dev.turboism.plugin.backup` 会被运行时拒绝。只有在安装器无法删除被占用的文件时才需要手动删除残留的 `backup.jar`。 |

## 更新日志

### 0.68.13

- 通过共享设置绑定暴露类型化配置键的默认值，使行内重置和页面重置控件可以恢复插件默认设置。
- 将 `BackupPlugin` 拆分为职责清晰的协作类，并更新内置 `:plugins:shared:settings-binding` 辅助组件。

### 0.68.12

- 修复本地化 README 并使 Cubism 兼容性文档与自动生成的兼容性矩阵保持一致。

### 0.1.0

- 初始版本发布。

## 支持与许可证

- **项目网站：**[https://turboism.dev](https://turboism.dev)
- **发布者：**Turboism Contributors
- **许可证：**项目许可证
- **插件 ID：**`dev.turboism.plugin.webdav`
