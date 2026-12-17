# TailKite 界面设计

TailKite 使用 Jetpack Compose 和 Material 3。浅色与深色主题以灰阶为主，通过容器明度区分页面、卡片和内嵌控件。灰阶布局参考 [SynoHub](https://github.com/PIXY-Y/SynoHub)。

## 样式约定

- 配色与字号统一在 [Theme.kt](./app/src/main/java/com/tailkite/app/ui/theme/Theme.kt) 定义。绿色表示在线或局域网链路，蓝色表示直连，琥珀色表示 DERP，红色用于危险操作和异常提示。
- 页面左右边距采用 16dp，卡片通过底色和圆角分层。搜索栏、筛选项和分段选择器沿用全圆角样式。
- 页面标题使用 22sp，正文使用 14sp，辅助标签使用 11–12sp。长 IPv6 地址可在中间省略，复制操作保留完整地址。
- 新增可见文案时同步更新 [AppStrings.kt](./app/src/main/java/com/tailkite/app/ui/i18n/AppStrings.kt) 的中英文内容。

## 首页监控

- [路由图](./app/src/main/java/com/tailkite/app/ui/components/TrafficFlowDiagram.kt)按本机、传输路径、目标节点排列。流量光点走完两段连线后，空闲线路恢复灰色。
- [速率图](./app/src/main/java/com/tailkite/app/ui/components/RealtimeSpeedChart.kt)只展示选中节点的上传与下载。横轴使用采样时间，峰值按当前曲线计算，切换节点时清空旧曲线。
