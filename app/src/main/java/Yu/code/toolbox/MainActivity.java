package Yu.code.toolbox;

import android.animation.ValueAnimator;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import java.util.ArrayList;
import java.util.List;

import android.widget.Toast;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.appcompat.app.AppCompatActivity;

import Yu.code.toolbox.databinding.ActivityMainBinding;
import Yu.code.toolbox.ui.common.PageTransitions;
import Yu.code.toolbox.ui.splash.SplashOverlayView;
import Yu.code.toolbox.function.time.CountdownOverlayService;
import Yu.code.toolbox.function.time.LockAlarmReceiver;
import Yu.code.toolbox.ui.home.HomeFragment;
import Yu.code.toolbox.ui.function.FunctionConstants;
import Yu.code.toolbox.sync.AppUpdateManager;
import Yu.code.toolbox.sync.CloudSyncManager;
import Yu.code.toolbox.sync.NetworkSyncObserver;
import Yu.code.toolbox.sync.SyncJobService;
import Yu.code.toolbox.sync.UpdateCheckJobService;
import Yu.code.toolbox.sync.UpdateInstaller;
import Yu.code.toolbox.sync.UpdateNotifier;
import Yu.code.toolbox.ui.settings.SettingsPreferences;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import androidx.appcompat.app.AlertDialog;
import android.content.SharedPreferences;
import android.Manifest;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.window.SplashScreen;
import android.window.SplashScreenView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.widget.NumberPicker;
import android.os.Handler;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;


public class MainActivity extends AppCompatActivity {

    private AppBarConfiguration mAppBarConfiguration;
    private ActivityMainBinding binding;
    private SplashOverlayView splashOverlay;
    private static final long SPLASH_FALLBACK_DELAY_MS = 180L;
    private static final long SPLASH_EXIT_FALLBACK_MS = 160L;
    // 是否处于后台停止态：退后台后再执行系统开屏退出动画/挂载自绘开屏会留下透明触摸拦截层
    private boolean activityStopped;
    // 系统开屏（Android 12+）交给 App 的视图，需要在结束或退后台时可靠移除
    private View pendingSystemSplashView;
    private boolean pendingSystemSplashRemoved;

    // 悬浮面板相关变量
    // 已移除悬浮面板相关成员
    private static final String PREFS_NAME = "lock_prefs";
    private static final String KEY_TRIGGER_AT = "lock_trigger_at";
    private static final int REQ_CODE_LOCK = 1001;
    private static final int REQ_CODE_POST_NOTI = 3001;
    private static final int REQ_CODE_EXACT_ALARM = 3002;
    private static final String KEY_LAST_HOURS = "last_custom_hours";
    private static final String KEY_LAST_MINUTES = "last_custom_minutes";

    /**
     * Activity创建时的初始化方法
     * 设置UI界面、初始化FAB按钮、配置导航抽屉等
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SettingsPreferences.applyTheme(this);
        super.onCreate(savedInstanceState);

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        UpdateCheckJobService.schedule(this);
        SyncJobService.schedule(this);
        NetworkSyncObserver.start(this);
        ensureUpdateNotificationPermissionIfNeeded();

        // 顶栏/抽屉已移除:无 ActionBar,状态栏文字颜色跟随深浅模式
        boolean isNight = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
                // 设置状态栏文字颜色:浅色模式黑字,深色模式白字
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            int appearance = isNight ? 0 : android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(
                    appearance,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            );
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (isNight) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }

        // 绑定底部导航
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        com.google.android.material.bottomnavigation.BottomNavigationView bottomNav = findViewById(R.id.bottom_nav);
        if (bottomNav != null) {
            NavigationUI.setupWithNavController(bottomNav, navController);
            // 显式关闭图标着色与水波纹，避免被主题或库默认值覆盖
            bottomNav.setItemIconTintList(null);
            bottomNav.setItemRippleColor(null);

            View bottomNavContainer = findViewById(R.id.bottom_nav_container);
            navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
                if (bottomNavContainer != null) {
                    bottomNavContainer.setVisibility(
                            destination.getId() == R.id.nav_function ? View.GONE : View.VISIBLE);
                }
            });

            if (savedInstanceState == null
                    && Intent.ACTION_MAIN.equals(getIntent().getAction())
                    && SettingsPreferences.getStartPage(this) == SettingsPreferences.START_MINE) {
                bottomNav.setSelectedItemId(R.id.nav_slideshow);
            }
        }
        mAppBarConfiguration = new AppBarConfiguration.Builder(
                R.id.nav_home, R.id.nav_slideshow, R.id.nav_settings)
                .build();

        // 如从悬浮窗菜单带参跳回，自动弹出对话框
        handleOpenLockDialogIfNeeded(getIntent());

        // 小组件点击带 open_function 跳指定功能页
        handleOpenFunctionIfNeeded(getIntent());
        
        // 处理文件分享
        handleSharedFile(getIntent());

        // 通知栏点击“应用更新”进入时，强制刷新版本信息
        handleUpdateIntent(getIntent());

        // 冷启动播放一次开屏；旋转重建、分享/查看文件、系统关闭动画时都不播放
        if (savedInstanceState == null
                && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && ValueAnimator.areAnimatorsEnabled()) {
            showSplashOverlay();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Android 12+ 的系统开屏是独立窗口，Activity 拿到焦点时它可能仍在最上层。
                // 等系统开屏退出后再开始，避免 1.78s 动画被图标盖住。
                SplashScreen splashScreen = getSplashScreen();
                if (splashScreen != null) {
                    try {
                        splashScreen.setOnExitAnimationListener(provider -> {
                            pendingSystemSplashView = provider;
                            pendingSystemSplashRemoved = false;
                            // 退后台后系统才回调：停止态下不能再播动画（API 31-33 会崩），
                            // 直接移除系统开屏并放弃自绘开屏，避免残留透明层吞掉点击。
                            if (activityStopped || isFinishing() || isDestroyed()) {
                                removeSystemSplashView(provider);
                                finishSplashOverlay();
                                return;
                            }
                            startSplashOverlay();
                            // 系统图标淡出 120ms，避免从图标硬切到字标。
                            provider.animate()
                                    .alpha(0f)
                                    .setDuration(120L)
                                    .withEndAction(() -> removeSystemSplashView(provider))
                                    .start();
                            // 兜底：淡出期间若 Activity 退后台导致结束回调不执行，
                            // 也要摘掉系统开屏，否则它会一直拦截所有触摸。
                            binding.getRoot().postDelayed(
                                    () -> removeSystemSplashView(provider),
                                    SPLASH_EXIT_FALLBACK_MS);
                        });
                    } catch (IllegalStateException ignored) {
                        // 极少数启动路径下系统开屏已退出；此时直接挂载自绘层。
                        startSplashOverlay();
                    }
                }
            }
        }
    }

    /**
     * 创建开屏视图，但不立即挂载；等系统开屏退出或窗口获得焦点后再挂载并启动。
     */
    private void showSplashOverlay() {
        if (splashOverlay == null) {
            splashOverlay = new SplashOverlayView(this);
        }
        if (hasWindowFocus()) {
            scheduleSplashFallback();
        }
    }

    /**
     * 部分 OEM 不回调系统开屏退出（或系统未创建 starting window），
     * 先挂载遮罩避免首页闪现，再短暂等待后兜底启动；已启动时重复调用无副作用。
     */
    private void scheduleSplashFallback() {
        if (splashOverlay == null || !splashOverlay.canAttach()) {
            return;
        }
        attachSplashOverlay();
        binding.getRoot().postDelayed(this::startSplashOverlay, SPLASH_FALLBACK_DELAY_MS);
    }

    private void attachSplashOverlay() {
        if (splashOverlay == null || splashOverlay.getParent() != null
                || !splashOverlay.canAttach()) {
            return;
        }
        ConstraintLayout root = binding.getRoot();
        ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
        lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID;
        lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
        lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
        root.addView(splashOverlay, lp);
    }

    /**
     * 把开屏视图叠到 main_root 上并启动；重复调用安全。
     */
    private void startSplashOverlay() {
        if (splashOverlay == null || !splashOverlay.canAttach()) {
            return;
        }
        attachSplashOverlay();
        splashOverlay.post(splashOverlay::start);
    }

    /**
     * 移除系统开屏（Android 12+）视图；同一视图只处理一次，重复调用安全。
     */
    private void removeSystemSplashView(View view) {
        if (view == null || view != pendingSystemSplashView || pendingSystemSplashRemoved) {
            return;
        }
        pendingSystemSplashRemoved = true;
        pendingSystemSplashView = null;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        try {
            ((SplashScreenView) view).remove();
        } catch (RuntimeException ignored) {
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(view);
            }
        }
    }

    /**
     * 立即结束自绘开屏；退后台时也必须执行，不能等动画或淡出回调。
     */
    private void finishSplashOverlay() {
        if (splashOverlay != null) {
            splashOverlay.finishNow();
            splashOverlay = null;
        }
    }

    /**
     * 扫一遍窗口视图树，移除任何残留的系统开屏视图。
     * 仅用于非冷启动开屏阶段（开屏已结束或已放弃），避免干扰正常冷启动交接。
     */
    private void removeLeftoverSystemSplashViews() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        if (getWindow() == null) {
            return;
        }
        removeSplashViewsFrom(getWindow().getDecorView());
    }

    private void removeSplashViewsFrom(View view) {
        if (view == null) {
            return;
        }
        if (view instanceof SplashScreenView) {
            try {
                ((SplashScreenView) view).remove();
            } catch (RuntimeException ignored) {
                // 已不在窗口树时忽略
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                removeSplashViewsFrom(group.getChildAt(i));
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStopped = false;
    }

    @Override
    protected void onStop() {
        activityStopped = true;
        // 退后台立即清掉开屏残留：系统开屏、自绘开屏、转场触摸拦截层。
        // 它们不可见却仍可点击时，切回前台会表现为整页点不动。
        removeSystemSplashView(pendingSystemSplashView);
        finishSplashOverlay();
        PageTransitions.clearTouchBlocker();
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || splashOverlay == null) {
            return;
        }
        // 从后台切回、关闭系统弹窗/权限页等都会再次回调这里。开屏只允许播一次：
        // 播完（或点按跳过后）若还把遮罩挂回 main_root，它已画不出内容却仍然
        // 可点击，会变成一层看不见的全屏触摸拦截，表现为“切回前台后哪都点不动”。
        if (!splashOverlay.canAttach()) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            startSplashOverlay();
        } else {
            scheduleSplashFallback();
        }
    }

    /**
     * 处理新的Intent，用于处理从悬浮窗跳转回来的情况或文件分享
     * @param intent 新的Intent对象
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenLockDialogIfNeeded(intent);
        handleOpenFunctionIfNeeded(intent);
        handleSharedFile(intent);
        handleUpdateIntent(intent);
    }

    /**
     * Activity恢复时检查定时服务状态
     * 如果之前设置了定时但服务未运行，则重新启动服务
     */
    @Override
    protected void onResume() {
        super.onResume();
        // 兜底：转场触摸拦截层只能在转场期间存在，回到前台先清一次，防止残留后整页点不动
        PageTransitions.clearTouchBlocker();
        // 开屏已结束或已放弃时，扫掉窗口里残留的系统开屏视图（Android 12+ 会拦截所有触摸）
        if (splashOverlay == null || !splashOverlay.canAttach()) {
            removeLeftoverSystemSplashViews();
        }
        UpdateInstaller.retryPending(this);
        CloudSyncManager.autoSync(this);
        AppUpdateManager.check(this);
        // 若已设置定时但服务未展示，自动拉起服务（修复权限授权后未手动重设的场景）
        if (getRemainingMs() > 0) {
            ensureNotificationPermissionIfNeeded();
            Intent svc = new Intent(this, CountdownOverlayService.class);
            svc.setAction(CountdownOverlayService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        }
    }



    /**
     * 检查是否需要打开锁屏对话框或导航到定时器页面
     * 用于处理从悬浮窗跳转回来时的不同操作
     * @param intent 要检查的Intent对象
     */
    private void handleOpenLockDialogIfNeeded(Intent intent) {
        if (intent != null) {
            if (intent.getBooleanExtra("OPEN_LOCK_DIALOG", false)) {
                // #10 并入 timer 页:悬浮窗菜单调整时长直接跳回本页,不再弹八档 dialog
                navigateToTimerPage();
                intent.removeExtra("OPEN_LOCK_DIALOG");
            } else if (intent.getBooleanExtra("NAVIGATE_TO_TIMER", false)) {
                navigateToTimerPage();
                intent.removeExtra("NAVIGATE_TO_TIMER");
            }
        }
    }

    /**
     * 通知栏“应用更新”点击进入时，强制检查一次版本。
     */
    private void handleUpdateIntent(Intent intent) {
        if (intent != null
                && intent.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATE, false)) {
            intent.removeExtra(UpdateNotifier.EXTRA_OPEN_UPDATE);
            AppUpdateManager.check(this, true);
        }
    }

    /**
     * 处理从其他应用分享的文件
     * @param intent 包含分享文件的Intent
     */
    private void handleSharedFile(Intent intent) {
        if (intent == null) return;
        
        String action = intent.getAction();
        String type = intent.getType();
        
        // 检查是否是文件分享或查看操作
        if ((Intent.ACTION_SEND.equals(action) || Intent.ACTION_VIEW.equals(action)) && type != null) {
            // 检查是否是CSV或Excel文件
            if (type.startsWith("text/") || type.contains("csv") || type.contains("excel") || type.contains("spreadsheet")) {
                Uri fileUri = null;
                
                if (Intent.ACTION_SEND.equals(action)) {
                    fileUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                } else if (Intent.ACTION_VIEW.equals(action)) {
                    fileUri = intent.getData();
                }
                
                if (fileUri != null) {
                    final Uri finalUri = fileUri;
                    
                    // 显示确认对话框
                    new AlertDialog.Builder(this)
                            .setTitle("导入统计数据")
                            .setMessage("检测到 CSV/Excel 文件，是否导入到统计功能？")
                            .setPositiveButton("导入", (dialog, which) -> {
                                // 导航到统计页面并传递文件URI
                                navigateToStatisticsWithFile(finalUri);
                            })
                            .setNegativeButton("取消", null)
                            .show();
                    
                    // 清除Intent，避免重复处理
                    intent.setAction(null);
                }
            }
        }
    }

    /**
     * 导航到统计页面并导入文件
     * @param fileUri 要导入的文件URI
     */
    private void navigateToStatisticsWithFile(Uri fileUri) {
        // 先导航到统计页面
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        
        // 创建Bundle传递功能ID和文件URI
        Bundle args = new Bundle();
        args.putInt("function_id", FunctionConstants.FUNCTION_STATISTICS);
        args.putParcelable("import_file_uri", fileUri);

        PageTransitions.dimCurrentPage(this);
        PageTransitions.blockTouches(this);
        navController.navigate(R.id.nav_function, args, PageTransitions.pushOptions());
        
        Toast.makeText(this, "正在导入文件...", Toast.LENGTH_SHORT).show();
    }

    /**
     * 导航到定时器页面
     * 用于从悬浮窗直接跳转到定时器功能页面
     */
    private void navigateToTimerPage() {
        androidx.navigation.NavController navController = androidx.navigation.Navigation.findNavController(this, R.id.nav_host_fragment_content_main);

        // 创建Bundle传递功能ID
        android.os.Bundle args = new android.os.Bundle();
        args.putInt("function_id", Yu.code.toolbox.ui.function.FunctionConstants.FUNCTION_TIMER);

        PageTransitions.dimCurrentPage(this);
        PageTransitions.blockTouches(this);
        navController.navigate(R.id.nav_function, args, PageTransitions.pushOptions());
    }

    /**
     * 小组件跳转：open_function 为 layoutId，导航到 nav_function 对应页
     */
    private void handleOpenFunctionIfNeeded(Intent intent) {
        if (intent == null || !intent.hasExtra("open_function")) return;
        int functionId = intent.getIntExtra("open_function", -1);
        intent.removeExtra("open_function");
        if (functionId == -1) return;
        try {
            androidx.navigation.NavController navController = androidx.navigation.Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
            Bundle args = new Bundle();
            args.putInt("function_id", functionId);
            if (intent.getBooleanExtra("auto_time_sheet", false)) args.putBoolean("auto_time_sheet", true);
            PageTransitions.dimCurrentPage(this);
            PageTransitions.blockTouches(this);
            navController.navigate(R.id.nav_function, args, PageTransitions.pushOptions(true));
        } catch (Exception ignored) {}
    }

    /**
     * 创建选项菜单
     * @param menu 菜单对象
     * @return 返回true表示菜单创建成功
     */
    /**
     * 显示悬浮功能面板
     * 创建并显示包含各种功能按钮的悬浮面板
     * @param anchorView 锚点视图，用于确定面板显示位置
     */


    /**
     * 显示定时锁屏对话框
     * 提供预设时长选项和自定义时长功能
     */
    /**
     * 在Home页面显示录音机功能
     * 导航到Home Fragment并显示录音机界面
     */
    private void showRecorderInHome() {
        // 导航到Home Fragment
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        navController.navigate(R.id.nav_home);

        // 延迟执行，确保Fragment已经创建
        new Handler().postDelayed(() -> {
            // 使用静态方法显示录音机功能
            HomeFragment.showFunctionStatic(FunctionConstants.FUNCTION_RECORDER);
        }, 300);
    }

    /**
     * 在Home页面显示统计功能
     * 导航到Home Fragment并显示统计界面
     */
    private void showStatisticsInHome() {
        // 导航到Home Fragment
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        navController.navigate(R.id.nav_home);

        // 延迟执行，确保Fragment已经创建
        new Handler().postDelayed(() -> {
            // 使用静态方法显示统计功能
            HomeFragment.showFunctionStatic(FunctionConstants.FUNCTION_STATISTICS);
        }, 300);
    }

    /**
     * 确保悬浮窗权限已授予
     * 如果没有权限，会引导用户到设置页面
     * @return 返回true表示有权限，false表示需要用户手动授权
     */
    private boolean ensureOverlayPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        if (Settings.canDrawOverlays(this)) return true;
        Toast.makeText(this, "需要悬浮窗权限以显示倒计时", Toast.LENGTH_LONG).show();
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
        return false;
    }

    /**
     * 首次启动时为“发现新版本”通知请求一次通知权限。
     */
    private void ensureUpdateNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences("app_update", MODE_PRIVATE);
        if (prefs.getBoolean("notification_permission_asked", false)) return;
        prefs.edit().putBoolean("notification_permission_asked", true).apply();
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_CODE_POST_NOTI);
    }

    /**
     * 确保通知权限已授予（Android 13及以上版本需要）
     * 如果没有权限，会请求用户授权
     */
    private void ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_CODE_POST_NOTI);
            }
        }
    }

    /**
     * 确保精准闹钟权限已授予（Android 12及以上版本需要）
     * 如果没有权限，会引导用户到设置页面
     * @return 返回true表示有权限，false表示需要用户手动授权
     */
    private boolean ensureExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (am != null && am.canScheduleExactAlarms()) return true;
        Toast.makeText(this, "需要授予精准闹钟权限", Toast.LENGTH_LONG).show();
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            return false;
        }
        return true;
    }

    /**
     * 设置定时锁屏
     * 创建闹钟并启动倒计时服务
     * @param delayMillis 延迟时间（毫秒）
     */
    private void scheduleLock(long delayMillis) {
        long triggerAt = System.currentTimeMillis() + delayMillis;
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = buildLockPendingIntent();
        if (am != null) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.KITKAT) {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        }
        saveTriggerAt(triggerAt);
        // 启动前台服务，显示常驻通知与悬浮窗
        Intent svc = new Intent(this, CountdownOverlayService.class);
        svc.setAction(CountdownOverlayService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }
        Toast.makeText(this, "已设置：" + formatDuration(delayMillis) + "后回到主屏", Toast.LENGTH_LONG).show();
    }

    /**
     * 取消已设置的定时锁屏
     * 取消闹钟并停止倒计时服务
     */
    private void cancelScheduledLock() {
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = buildLockPendingIntent();
        if (am != null) {
            am.cancel(pi);
        }
        clearTriggerAt();
        // 停止前台服务
        Intent svc = new Intent(this, CountdownOverlayService.class);
        svc.setAction(CountdownOverlayService.ACTION_STOP);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }
        Toast.makeText(this, "已取消定时返回桌面", Toast.LENGTH_LONG).show();
    }

    /**
     * 构建锁屏的PendingIntent
     * 用于创建定时锁屏的广播接收器
     * @return 返回配置好的PendingIntent对象
     */
    private PendingIntent buildLockPendingIntent() {
        Intent intent = new Intent(this, LockAlarmReceiver.class);
        return PendingIntent.getBroadcast(
                this,
                REQ_CODE_LOCK,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    /**
     * 提示用户输入自定义时长
     * 显示NumberPicker对话框让用户选择小时和分钟
     */
    /**
     * 显示剩余时间
     * 显示当前定时锁屏的剩余时间
     */
    /**
     * 显示剩余时间:统一为对话框(与 timer 页 B-3 同语言)
     */
    private void showRemainingTime() {
        long remaining = getRemainingMs();
        if (remaining <= 0) {
            new AlertDialog.Builder(this, R.style.AppDialogStyle)
                    .setTitle("剩余时间")
                    .setMessage("当前没有正在进行的定时")
                    .setPositiveButton("知道了", null)
                    .show();
        } else {
            new AlertDialog.Builder(this, R.style.AppDialogStyle)
                    .setTitle("剩余时间")
                    .setMessage("剩余" + formatDuration(remaining) + "后回到主屏")
                    .setNegativeButton("取消定时", (d, w) -> cancelScheduledLock())
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    /**
     * 格式化时长显示
     * 将毫秒转换为可读的时间格式（小时、分钟、秒）
     * @param ms 毫秒数
     * @return 格式化后的时间字符串
     */
    private String formatDuration(long ms) {
        long totalSeconds = Math.max(0, ms / 1000);
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0) {
            if (minutes > 0) return hours + "小时" + minutes + "分钟";
            return hours + "小时";
        }
        if (minutes > 0) {
            if (seconds > 0) return minutes + "分钟" + seconds + "秒";
            return minutes + "分钟";
        }
        return seconds + "秒";
    }

    /**
     * 保存定时触发时间到SharedPreferences
     * @param triggerAt 触发时间戳（毫秒）
     */
    private void saveTriggerAt(long triggerAt) {
        SharedPreferences sp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        sp.edit().putLong(KEY_TRIGGER_AT, triggerAt).putBoolean("lock_restore_pending", false).apply();
    }

    /**
     * 清除定时触发时间
     * 从SharedPreferences中删除定时记录
     */
    private void clearTriggerAt() {
        SharedPreferences sp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        sp.edit().remove(KEY_TRIGGER_AT).putBoolean("lock_restore_pending", false).apply();
    }

    /**
     * 获取剩余时间
     * 计算当前时间到定时触发时间的剩余毫秒数
     * @return 剩余毫秒数，如果没有定时则返回-1
     */
    private long getRemainingMs() {
        SharedPreferences sp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        long triggerAt = sp.getLong(KEY_TRIGGER_AT, -1L);
        if (triggerAt <= 0) return -1L;
        return triggerAt - System.currentTimeMillis();
    }

    /**
     * 处理导航向上按钮点击事件
     * 用于处理ActionBar的返回按钮
     * @return 返回true表示事件已处理
     */
    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }
}
