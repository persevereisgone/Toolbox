# 开屏动画 A 版 · 落位 SNAP（含顶部圆洞退场）

> 选定：A 落位 SNAP（用户 2026-11-24 确认“用第一个吧”）
> 预览：`design-previews/toolbox_splash_preview.html`；中间帧 `design-previews/toolbox_splash_portal.png`、深色 `toolbox_splash_portal_dark.png`
> 范围：冷启动一次；不改首页布局、不引入新依赖；Android 12+ 系统开屏通过平台 `SplashScreen` 退出回调衔接，不引入 `core-splashscreen`。

## 1. 目标

开屏只做一件事：用 1.4 秒把 `ToolBox` 字标交给用户，再用 0.56 秒从首页顶部开一个圆洞，把真实首页交还出来。

- 首帧就是品牌：字标 + 工作台线，不先闪首页。
- 动作有因果：字母逐个“落”到基准线上，蓝色短线收尾，然后圆洞从顶部向下把字标收走。
- 可跳过：点按任意位置立即结束，不等待动画播完。
- 可降级：系统关闭动画（`ValueAnimator.areAnimatorsEnabled() == false`）时直接显示首页，不加遮罩。
- 不重播：旋转/重建（`savedInstanceState != null`）不重新播放；仅冷启动 `ACTION_MAIN` 播放。
- 外部文件分享/查看（`ACTION_SEND` / `ACTION_VIEW`）跳过开屏，避免导入对话框被遮罩压住。

## 2. 版式规格

参考画布 300×640（预览手机框），实装按屏幕宽度等比换算，并设上限。

| 元素 | 预览值（300 宽） | 实装换算 | 说明 |
|---|---|---|---|
| 字标 `ToolBox` | 52px / weight 800 / tracking -0.055em | `min(width × 0.1733, 72dp)`，`sans-serif-black`，tracking -0.055em | 混合大小写；逐字母绘制 |
| 字标中心 | 垂直 46% | `height × 0.46` | 与预览 `.a-glow` 中心一致 |
| 光晕 | 310px 圆 / accent 20% / 46% | 半径 `width × 0.516`，accent 20% | 只做氛围，不抢字 |
| 工作台线 | 218×1px / 字标下 8px | `min(width × 0.727, 280dp)` × 1dp | 两端透明，14%–86% 实色 |
| 蓝色短线 | 56×2px / 线上 17px | `min(width × 0.187, 72dp)` × 2dp | 圆角 2dp，`app_primary` |
| 副标 | 12px / tracking .13em / 线上 16px | `text_caption_lg` 13sp，tracking .13em | 文案“把常用工具，放回手边” |
| 颜色 | `#F3F7FC / #1A1C1E / #6A6A6A / #427DFF` | `app_bg / app_text_primary / app_text_tertiary / app_primary` | 深色自动走 `values-night` |

垂直顺序：字标 → 工作台线（8dp）→ 蓝线（17dp）→ 副标（16dp）。所有尺寸以屏幕宽度为基准，平板下字标与线宽封顶，不无限放大。

## 3. 动效时间线

总长 1780ms；入場 0–1220ms，圆洞 1220–1780ms。

| 时间 | 元素 | 参数 |
|---|---|---|
| 40–940ms | 光晕 | alpha 0→1，scale .72→1，900ms，ease-out |
| 50–510ms | 工作台线 | scaleX 0→1，460ms，`cubic-bezier(.2,.8,.2,1)` |
| 150ms + i×30ms | 第 i 个字母 | 时长 360ms；`translateY 26→0`、`scale .92→1`、alpha 0→1；ease-out-back |
| 500–780ms | 蓝色短线 | scaleX 0→1，280ms |
| 680–940ms | 副标 | alpha 0→1，translateY 4→0，260ms |
| 1220–1780ms | 圆洞 | 见第 4 节 |

字母 `i=0..6`（T/o/o/l/B/o/x），最后一个字母 150+180=330ms 开始，690ms 结束；690ms 时七个字母全部落位。蓝色短线在字母落位过程中开始，形成“落定—划线”的收束。

## 4. 圆洞退场

- 圆心：`(width × 0.5, height × 0.12)`，从首页顶部打开。
- 最终半径：`hypot(width/2, height × 0.88) + 2dp`，保证覆盖到屏幕最远角。
- 32% 关键帧半径：`width × 178/300`；1.4s 时洞沿在字标上方，字标完整留在洞外。
- 进度：0–32% 用 `cubic-bezier(.4,0,.2,1)` 从 0 扩到 32% 半径；32–100% 同曲线扩到最终半径。
- 洞沿：1dp `app_primary` 描边，外圈 6dp、alpha 30 的柔光；整体 alpha 在 70% 后淡出，100% 消失。
- 绘制方式：整层 splash（背景、光晕、字标、线、副标）画在一个 `canvas.save()` 里，用 `clipOutPath` 挖掉圆洞；首页已经在 `main_root` 下方，天然透出。不要画首页截图，也不要给首页加遮罩。

这样字标不会被首页内容穿过：洞从顶部向下扩，先露出顶栏/标题/搜索，字标始终在洞外，洞足够大后才把字标一起扫掉。

## 5. 原生实现

### 5.1 结构

新增 `app/src/main/java/Yu/code/toolbox/ui/splash/SplashOverlayView.java`：

- 一个 `View`，透明背景，覆盖 `main_root`；内部用 `Canvas` 绘制，不用 Lottie、不引入动画库。
- 单个 `ValueAnimator` 0→1780ms 线性驱动，`elapsed` 映射到各元素进度；避免多 Animator 同步问题。
- `onSizeChanged` 预计算字标字号、逐字母宽度/起点、各线位置、圆洞半径；`onDraw` 不分配对象。
- `start()`：挂载后由 `startSplashOverlay()` 调用；`dismiss()`：取消动画、120ms alpha 淡出后移除；点按 `performClick()` 走同一路径。
- `onDetachedFromWindow` 取消 Animator，避免泄漏。

### 5.2 接入 `MainActivity`

在 `onCreate` 末尾、现有 Intent 处理之后：

```java
if (savedInstanceState == null
        && Intent.ACTION_MAIN.equals(getIntent().getAction())
        && ValueAnimator.areAnimatorsEnabled()) {
    showSplashOverlay();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SplashScreen splashScreen = getSplashScreen();
        if (splashScreen != null) {
            splashScreen.setOnExitAnimationListener(provider -> {
                startSplashOverlay();
                provider.animate().alpha(0f).setDuration(120L)
                        .withEndAction(provider::remove).start();
            });
        }
    }
}
```

`showSplashOverlay()` 只创建 View；窗口获得焦点后先挂载遮罩，再延迟启动。系统开屏退出回调正常时立即启动，回调缺失时由 180ms 兜底启动：

```java
private void showSplashOverlay() {
    if (splashOverlay == null) {
        splashOverlay = new SplashOverlayView(this);
    }
    if (hasWindowFocus()) {
        scheduleSplashFallback();
    }
}

private void scheduleSplashFallback() {
    if (splashOverlay == null) {
        return;
    }
    attachSplashOverlay();
    binding.getRoot().postDelayed(this::startSplashOverlay, 180L);
}

private void attachSplashOverlay() {
    if (splashOverlay == null || splashOverlay.getParent() != null) {
        return;
    }
    ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
    lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID;
    lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
    lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
    binding.getRoot().addView(splashOverlay, lp);
}

private void startSplashOverlay() {
    if (splashOverlay == null) {
        return;
    }
    attachSplashOverlay();
    splashOverlay.post(splashOverlay::start);
}

@Override
public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (!hasFocus || splashOverlay == null) {
        return;
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        startSplashOverlay();
    } else {
        scheduleSplashFallback();
    }
}
```

- 为什么不再用 `post` 直接启动：API 31+ 的系统开屏是独立窗口，Activity 先拿到焦点时图标仍盖在最上层。监听系统开屏退出后再挂载自绘层，避免 1.78s 动画在图标背后播完；同时把系统图标 120ms 淡出，衔接到字标。
- 兜底：部分 OEM 不回调系统开屏退出（或系统未创建 starting window），焦点后先挂遮罩避免首页闪现，180ms 后启动自绘层；回调正常时立即启动，重复调用安全。
- 只有冷启动 `ACTION_MAIN` 播放；`ACTION_SEND` / `ACTION_VIEW` 直接进导入流程。
- 旋转时 `savedInstanceState != null`，不重播；若旋转发生在播放中，遮罩随 Activity 销毁，首页直接显示。
- 动画被系统关闭时，`SplashOverlayView.start()` 直接移除自身；没有窗口焦点时只创建对象、不挂载，不会在后台留下空白遮罩。
- 加在 `binding.getRoot()` 的最后，保证盖住 NavHost 与底部导航。
- 不加 `elevation`，靠子 View 顺序；不拦截返回键，返回键仍由 Activity 处理。

### 5.3 颜色与字体

- 背景 `app_bg`；字标 `app_text_primary`；工作台线 `app_text_primary` alpha 28%（深色 32%）；蓝线 `app_primary`；副标 `app_text_tertiary`；光晕 `app_primary` alpha 20%。
- 字标字体 `sans-serif-black`，失败回退 `sans-serif` + `Typeface.BOLD`；副标 `sans-serif`，`Paint.setLetterSpacing(0.13f)`。
- 不写死颜色值；深色模式全部走资源。

### 5.4 无障碍与降级

- `setContentDescription("ToolBox 开屏动画，点按跳过")`，可点击、可聚焦；动画结束后移除，焦点回到首页。
- `ValueAnimator.areAnimatorsEnabled() == false` 时不添加遮罩；系统“移除动画”用户直接看到首页。
- 动画总时长 1.78s，不阻塞 `onResume` 的业务初始化；网络/同步逻辑仍按原顺序执行。

## 6. 文件清单

新增：

- `app/src/main/java/Yu/code/toolbox/ui/splash/SplashOverlayView.java`

修改：

- `app/src/main/java/Yu/code/toolbox/MainActivity.java`：冷启动接入、系统开屏退出回调、`showSplashOverlay()` / `startSplashOverlay()`。
- `app/src/main/res/values/strings.xml`：`splash_tagline`、`splash_accessibility`。
- `app/src/main/res/values/themes.xml`：`android:windowSplashScreenBackground` 与 `app_bg` 对齐，避免系统开屏闪白。

不动：

- `activity_main.xml`、`fragment_home.xml`、Manifest、Gradle 依赖。
- 系统 Android 12+ 开屏图标仍用 APP 默认图标；不替换图标、不引入 `core-splashscreen`。

## 7. 验收

1. 冷启动：系统图标（约 120ms 淡出）→ 字标逐字母落位 → 蓝线 → 副标 → 1.22s 顶部开洞 → 1.78s 完整首页；无白屏、无先闪首页。
2. 连点/点按：任意时刻点按，120ms 内回到首页；不崩溃。
3. 旋转/重建：不重播；首页正常。
4. 深色：字标、线、副标、洞沿对比正常；背景 `#12161F`。
5. 关闭系统动画：直接进首页，无遮罩残留。
6. 冷启动分享 CSV/Excel：不播开屏，导入对话框正常。
7. 返回/手势：开屏期间返回键行为与未加开屏一致；不卡死。
8. 编译通过；`app/src/main` 只改上述两个 Java、一个 strings、一个 themes。

已实测（API 35 模拟器，1080×2280 / density 420）：浅色完整播放、点按跳过、深色字标与副标、关闭动画直接进首页、`ACTION_SEND` 不播开屏；系统开屏退出后自绘层从 t=0 开始。

## 8. 风险与取舍

- **系统开屏时长不可控**：Android 12+ 先显示系统图标，慢设备可能停留 1–2s；自绘动画等系统开屏退出后才开始，不会被吃掉，但冷启动总时长会变长。两者同底色、同品牌蓝，120ms 淡出衔接；不引入 `core-splashscreen` 以避免新依赖。
- **API 30 回退**：没有 `getSplashScreen()`，用 `onWindowFocusChanged` 启动；若厂商启动窗口异常，最多出现自绘层延迟/缺失，不会卡死。
- **字标绘制**：逐字母以各自槽位中心为原点绘制，`x = -letterWidth/2`；早期版本误用 `x = 0`，字母右移半格，字标重叠成 “TodBox”，已修复。
- **首页首帧未就绪**：圆洞 1.22s 才开始，首页有足够时间完成首帧；遮罩期间首页仍在后台布局，不会白洞。
- **性能**：单 View、单 Animator、每帧 7 次 `drawText`，无图片解码、无模糊层；`RadialGradient` 在 `onSizeChanged` 创建一次。
- **与首页字标一致性**：首页黑胶囊为全大写 `TOOLBOX`；开屏用 `ToolBox` 混合大小写。若后续要求统一，只改绘制字符串与字距，动画不变。
