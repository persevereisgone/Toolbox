# 功能页左右推进转场

> 触发：从首页 / 我的 / 外部入口进入 `nav_function` 功能页
> 代码：`app/src/main/java/Yu/code/toolbox/ui/common/PageTransitions.java`
> 资源：`app/src/main/res/anim/nav_enter_right.xml`、`nav_exit_left.xml`、`nav_pop_enter_left.xml`、`nav_pop_exit_right.xml`

## 1. 目标

进入功能页时，让空间关系可读：新页面从右侧推进，旧页面向左退一小段并压暗；返回时反向。只改页面切换，不改功能页内部内容与业务逻辑。

- 方向：右侧进入、左侧退出，符合“深入一层”的心智。
- 层级：旧页面只退 18%，不整屏滑走；新页面盖上来，形成前后关系。
- 压暗：旧页面叠一层黑色 22% 遮罩，随退出一起出现，避免新旧页面同亮度糊在一起。
- 克制：总时长 300ms / 返回 280ms，不做弹簧、不做缩放，不抢功能内容。
- 可降级：系统关闭动画（`ValueAnimator.areAnimatorsEnabled() == false`）时不滑、不压暗，直接切换。

## 2. 动效规格

| 阶段 | 元素 | 参数 |
|---|---|---|
| push 进入 | 新页面 | `translateX 100% → 0`，300ms，`fast_out_slow_in` |
| push 退出 | 旧页面 | `translateX 0 → -18%`，300ms，`fast_out_slow_in` |
| push 压暗 | 旧页面 overlay | 黑色 alpha `0 → 56/255`（约 22%），300ms，`DecelerateInterpolator` |
| pop 进入 | 旧页面 | `translateX -18% → 0`，280ms，`fast_out_slow_in` |
| pop 退出 | 功能页 | `translateX 0 → 100%`，280ms，`fast_out_slow_in` |

时间 token：`motion_page=300`、`motion_page_pop=280`，与组件级 `motion_enter=200` / `motion_exit=120` 区分；页面转场需要更长的空间移动时间。

## 3. 实现

`PageTransitions.pushOptions()` 统一设置 enter / exit / popEnter / popExit 四个动画；`pushOptions(true)` 额外 `launchSingleTop`，供小组件直达路径使用。

`dimOutgoing(View)` 在当前 Fragment 根 View 的 `ViewOverlay` 上叠加 `ColorDrawable(BLACK)`，用 `ValueAnimator` 把 alpha 从 0 推到 56；动画结束或取消时移除遮罩。遮罩只覆盖 NavHost 内的页面内容，底部导航作为固定 chrome 保持全亮。

`dimCurrentPage(FragmentActivity)` 从 `R.id.nav_host_fragment_content_main` 取 `NavHostFragment`，再取 `getPrimaryNavigationFragment().getView()`，供 Activity 侧入口使用。

调用点：

- `HomeFragment.navigateToFunction()`
- `SlideshowFragment.openFunction()`
- `MainActivity.navigateToStatisticsWithFile()`
- `MainActivity.navigateToTimerPage()`
- `MainActivity.handleOpenFunctionIfNeeded()`

## 4. 无障碍与边界

- 系统动画关闭时 `pushOptions()` 设置四个动画为 0，`dimOutgoing()` 直接返回；不产生遮罩残留。
- 遮罩使用 `ViewOverlay`，不改变 Fragment 布局，不影响点击区域；跳过/快速连点时 `onAnimationCancel` 负责清理。
- 只覆盖进入 `nav_function` 的路径；底部三个 tab 之间的切换仍走 NavigationUI 默认行为。
- 深色模式下压暗层仍为黑色，页面底色本身较暗，压暗幅度视觉上更轻，但边界仍可辨。

## 5. 验证

- API 35 模拟器，1080×2280 / density 420：录制帧确认新页从右进入、旧页左移 18% 并压暗；返回时反向。
- 浅色、深色均验证；深色下旧页压暗后仍能看清页面边界。
- `animator_duration_scale=0`：直接进入功能页，无滑动、无残留遮罩。
- 底部导航保持固定全亮，作为全局 chrome 不参与页面退场。

## 6. 已知边界

- 未在 API 30 真机验证；Fragment 动画与 `ViewOverlay` 均为 API 21+ 能力，风险低。
- 功能页内部若再 navigate 到别的 destination，需要在对应调用点复用 `pushOptions()`，否则仍用 Navigation 默认转场。
- 旧页面快速连续跳转时，遮罩动画可能被取消；当前实现会在 cancel 时移除，若后续发现残影，优先检查 `dimOutgoing` 的 View 是否已 detach。
