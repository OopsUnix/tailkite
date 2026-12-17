# TailKite

[English](./README.md)

TailKite 是一款非官方的 Tailscale Android 客户端，通过 Android VPN 服务和 Tailscale Go 内核连接 Tailnet。随项目提供的构建适用于 Android 8.0 及以上的 ARM64 设备。

## 界面预览

![TailKite 首页，显示 VPN、本机网络、直连路径和速率曲线](./docs/screenshots/home.png)

首页使用虚构的网络与流量数据。

## 主要功能

- **首页** · 连接 VPN，查看本机和公网 IP、STUN 探测结果，以及选中节点的路径、延迟、丢包和流量。
- **组网** · 按状态或角色筛选设备，识别子网路由器和出口节点，处理待审批设备。
- **设置** · 在内置浏览器中登录、切换账号，以及选择浅色、深色或跟随系统主题。界面支持简体中文和英语。

在 **设置 → 添加账号** 登录后，回到 **首页** 打开 **Tailscale VPN**。设备审批需要为当前账号配置 Tailscale API Access Token 或 OAuth Client 凭证。拒绝待审批设备会将其从 Tailnet 移除。

## 构建和安装

使用 JDK 17+、Android SDK Platform 35 和 Build Tools 35.0.0。项目使用随附的 `app/libs/libtailscale.aar`。

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

代码入口和内核重编译步骤见[实现说明](./docs/IMPLEMENTATION_PLAN.md)，界面约定见[设计规范](./DESIGN.md)。

[Android 工作流](./.github/workflows/android.yml)会在 GitHub Actions 中构建 APK。推送与应用版本一致的标签，例如 `v1.0.0`，即可发布到 GitHub Releases。支持覆盖升级的 APK 需要[配置发布签名](./docs/IMPLEMENTATION_PLAN.md#github-releases)。

## 许可证

TailKite 采用 [GPL-3.0](./LICENSE)。依赖许可与商标说明见[第三方许可与声明](./THIRD_PARTY_LICENSES.md)。
