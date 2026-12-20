# 功能页统一打磨

> 触发：从首页、我的或外部入口进入 `nav_function`
> 代码：`app/src/main/java/Yu/code/toolbox/ui/function/FunctionFragment.java`、`MainActivity.java`
> 布局：`app/src/main/res/layout/fragment_function.xml` 及各 `function_*.xml`

## 1. 目标

功能页原本各自实现标题、返回和配色，进入后缺少统一页面壳，返回入口也不一致。本次只做轻量打磨：保留品牌色、纸白卡片和 8dp 节奏，不重做业务，也不改数据模型。

- 统一顶部页面壳：56dp 高，左侧 48dp 返回，右侧 20sp 页面标题。
- 进入功能页时隐藏全局底部导航，避免与菜谱页内嵌 tab 形成双层导航。
- 去掉两个蓝紫渐变 hero，改用同一套 header + 一行简介。
- 提高小字和主按钮对比，缩小危险色面积。
- 各页只保留一个主行动；空态不显示无效的取消/清除按钮。

## 2. 页面壳

`fragment_function.xml` 从裸 `FrameLayout` 改为垂直 `LinearLayout`：

| 区域 | 规格 |
|---|---|
| header | 56dp 高，水平内边距 20dp |
| back | 48×48dp，图标 24dp，contentDescription=`返回` |
| title | 20sp，`sans-serif-medium`，`app_text_primary` |
| container | `0dp` + `weight=1`，承载具体功能布局 |

`FunctionFragment` 在 `showFunction` 后根据布局 id 绑定标题；返回统一走 `NavHostFragment.findNavController(this).navigateUp()`。

以下页面保留自己的头部和返回语义，`FunctionFragment` 隐藏统一 header：

- `function_schedule`：自带头部含 `‹`、`⋮`，返回宽度补到 48dp。
- `function_recorder_playlist`：返回需要先切回录音机。
- `function_lottery_manage`：返回需要先保存抽奖内容。

## 3. 逐页调整

| 页面 | 调整 |
|---|---|
| 计时器 | 去掉重复页内标题；无计时时隐藏「取消定时」；预设仍横向滚动 |
| 闹钟 | 去掉重复页内标题；无计时时隐藏「取消闹钟」；自定义分钟清除改为 48dp 图标；取消按钮统一 48dp |
| 菜谱 | 去掉重复页内标题；筛选/清除点击区补到 48dp；内嵌 tab 全部显示文字；选中 chip 改 `app_primary_dark` |
| 待办 | 去掉重复页内标题；已完成数量为 0 时隐藏「清除已完成」 |
| 物品统计 | 去掉重复页内标题；清空按钮右侧留 72dp，避开 FAB |
| 更新日志 | 删除渐变 hero 和大写胶囊；改为 header + 一行简介，正文保留 |
| 转盘抽奖 | 删除渐变 hero 和 hero 内返回；改为 header + 简介；文案收为「抽奖组 / 分组 / 管理奖项」；中奖结果不再用危险色 |
| 定时录屏 | 20/18/14/64/24/8dp 等硬编码改用现有 dimen token |
| 录音文件 | 自定义头部统一为 56dp、48dp 图标返回、20sp 标题 |
| 抽奖管理 | 同上，保留保存后返回行为 |
| 班表 | 保留业务头部，只把返回点击区补到 48dp |

## 4. 颜色与对比

- `app_danger` 从 `#E15A5A` 改为 `#C43D3D`：降低大面积警示感，提高浅色背景上的小字对比。
- 主按钮 fill/stroke 从 `app_primary` 改为 `app_primary_dark`；白字对比从 3.74:1 提到约 5.68:1。
- `Widget.Toolbox.Button.Text` 的文字色同步改 `app_primary_dark`。
- 菜谱内嵌 tab 的选中 chip 使用 `app_primary_dark`；其余品牌色不变。

## 5. 导航与返回

- `MainActivity` 监听 `NavController` destination：进入 `nav_function` 时隐藏 `bottom_nav_container`，回到 `nav_home` / `nav_slideshow` / `nav_settings` 时恢复。
- 功能页统一 header 返回、系统返回手势、系统返回键都走同一套 Navigation 返回栈。
- 保留自定义头部的三页仍使用原有返回逻辑，避免破坏保存/切回行为。

## 6. 验证

- `:app:assembleDebug` 构建成功，安装到 Xiaomi 24069RA21C / Android 16。
- 浅色验证：计时器、闹钟、待办、菜谱、物品统计、更新日志、转盘抽奖、录音文件、定时录屏。
- 深色验证：更新日志、菜谱；header、卡片、正文对比正常。
- 返回验证：计时器 header 返回可回到首页，底部导航恢复。
- 菜谱内嵌 tab 四个标签均显示，功能页全局底部导航不再出现。
- 更新日志、转盘抽奖已无渐变 hero；计时器/闹钟空态不再显示无效取消按钮。

## 7. 已知边界

- 班表需要账号权限，录音机/抽奖管理直连入口在当前测试环境不稳定，这三页以布局和静态检查为主。
- 录屏、抽奖管理使用自定义头部，后续改动返回行为时需同时检查统一 header 的隐藏分支。
- 设备系统字体为手写体，截图中的字重观感会跟随系统字体；App 只指定 `sans-serif-medium`。
- 版本仍为 1.4.6 / 129，本次未改版本号；更新日志已补录 1.4.4–1.4.6。
