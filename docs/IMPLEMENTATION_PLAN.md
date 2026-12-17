# TailKite 实现说明

TailKite 是单模块 Kotlin Android 应用。Compose 页面通过 `AppViewModel` 订阅 `StateFlow`，业务操作由 `HybridTailscaleEngine` 调度。

| 入口 | 职责 |
| --- | --- |
| [AppViewModel](../app/src/main/java/com/tailkite/app/ui/AppViewModel.kt) | 汇总界面状态并处理账号、连接和监控目标切换 |
| [HybridTailscaleEngine](../app/src/main/java/com/tailkite/app/core/engine/HybridTailscaleEngine.kt) | 合并节点信息，采集链路与流量数据，协调 VPN 和账号操作 |
| [LocalApiClient](../app/src/main/java/com/tailkite/app/core/engine/LocalApiClient.kt) | 通过进程内 LocalAPI 查询状态、发起 Disco Ping 和管理登录配置 |
| [TailkiteVpnService](../app/src/main/java/com/tailkite/app/core/vpn/TailkiteVpnService.kt) | 建立 Android VPN 隧道，并向 Go 内核同步物理网络与 DNS |
| [TailscaleApiClient](../app/src/main/java/com/tailkite/app/core/api/TailscaleApiClient.kt) | 使用当前账号的控制面凭证查询设备、批准接入或移除设备 |
| [NetworkProbe](../app/src/main/java/com/tailkite/app/core/network/NetworkProbe.kt) | 探测本机网络、公网 IP 与 STUN 映射 |
| [账号与设置存储](../app/src/main/java/com/tailkite/app/core/storage/) | 加密保存账号和 API 凭证，保存主题、语言及监控偏好 |

## 链路策略和流量

- **直连优先**沿用内核默认路径选择。**中继优先**启用内核的 DERP 优先策略。切换策略后内核执行 `DebugRebind()`。
- **强制直连**双向拦截经 DERP 转发的 WireGuard 数据，保留用于 NAT 打洞的 Disco 发现信令。用于链路诊断的 Disco Ping 跳过 DERP。
- 速率从 LocalAPI 的目标 Peer `RxBytes` 和 `TxBytes` 计数差得出，按单调时钟记录的实际采样间隔换算为 B/s。切换目标后重新建立基准。

## 重编译 Go 内核

日常 Android 构建直接使用随附的 AAR。修改 [内核补丁](../kernel-patch/)后，使用 Go 1.27.4+ 和 Android NDK 重新生成。先设置 `ANDROID_HOME` 和 `ANDROID_NDK_HOME`，并确保 `gomobile` 与 `gobind` 位于 `PATH`。

在 TailKite 根目录运行以下命令。Android 上游固定为 `896ea73`，Go 内核依赖取自该版本的 `go.mod`。

```sh
go install golang.org/x/mobile/cmd/gomobile@latest
go install golang.org/x/mobile/cmd/gobind@latest

tailkite_root="$PWD"
tailkite_build="$(mktemp -d)"
git clone https://github.com/tailscale/tailscale-android.git "$tailkite_build/android"
cd "$tailkite_build/android"
git checkout 896ea73
cp "$tailkite_root/kernel-patch/routepolicy.go" libtailscale/
git apply "$tailkite_root/kernel-patch/tailscale-globalapp.patch"

tailscale_version="$(go list -m -f '{{.Version}}' tailscale.com)"
go mod download "tailscale.com@$tailscale_version"
cp -R "$(go env GOMODCACHE)/tailscale.com@$tailscale_version" "$tailkite_build/core"
chmod -R u+w "$tailkite_build/core"
git -C "$tailkite_build/core" apply "$tailkite_root/kernel-patch/tailscale-no-derp-fallback.patch"
go mod edit "-replace=tailscale.com=$tailkite_build/core"

(cd "$tailkite_build/core" && go test ./wgengine/magicsock -run '^TestTailkiteForceDirectBlocksDERPData$')
gomobile bind -target android/arm64 -androidapi 26 \
  -tags ts_omit_cachenetmap \
  -ldflags '-s -w -linkmode=external -extldflags=-Wl,-z,max-page-size=16384' \
  -o "$tailkite_root/app/libs/libtailscale.aar" ./libtailscale
cd "$tailkite_root"
./gradlew testDebugUnitTest assembleDebug
```

## GitHub Releases

推送到 `main` 或创建 Pull Request 时，Actions 运行单元测试并上传 Debug APK。推送与 `versionName` 一致的标签（如 `v1.0.0`）时，测试和构建通过后，工作流将 ARM64 APK 上传到同名 Release。

配置以下仓库 Actions secrets 后，工作流会用同一密钥签署 Release APK，供后续版本覆盖升级。

| Secret | 值 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布 keystore 文件的 Base64 内容 |
| `ANDROID_STORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | 签名密钥别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥密码 |

四项均未配置时，Release 提供文件名带 `-debug` 的 APK。Runner 的调试签名可能随构建变化，这些 APK 适合试装。部分配置会使发布失败。已有 Release 资产保留原样。
