package Yu.code.toolbox.ui.common;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import Yu.code.toolbox.R;

/**
 * 功能页的左右推进转场：新页从右侧进入，旧页左移并压暗。
 */
public final class PageTransitions {

    private static final int DIM_ALPHA = 56;
    private static final long TOUCH_GUARD_MS = 500L;
    private static View touchBlocker;

    private PageTransitions() {
    }

    public static NavOptions pushOptions() {
        return pushOptions(false);
    }

    public static NavOptions pushOptions(boolean singleTop) {
        NavOptions.Builder builder = new NavOptions.Builder();
        if (ValueAnimator.areAnimatorsEnabled()) {
            builder.setEnterAnim(R.anim.nav_enter_right)
                    .setExitAnim(R.anim.nav_exit_left)
                    .setPopEnterAnim(R.anim.nav_pop_enter_left)
                    .setPopExitAnim(R.anim.nav_pop_exit_right);
        } else {
            builder.setEnterAnim(0)
                    .setExitAnim(0)
                    .setPopEnterAnim(0)
                    .setPopExitAnim(0);
        }
        if (singleTop) {
            builder.setLaunchSingleTop(true);
        }
        return builder.build();
    }

    /**
     * 在旧的 Fragment 根 View 上叠加一层黑色遮罩，让它随退出动画一起压暗。
     */
    public static void dimOutgoing(View view) {
        if (view == null || !view.isAttachedToWindow()
                || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        final Drawable scrim = new ColorDrawable(Color.BLACK);
        scrim.setAlpha(0);
        view.getOverlay().add(scrim);

        final ValueAnimator animator = ValueAnimator.ofInt(0, DIM_ALPHA);
        animator.setDuration(view.getResources().getInteger(R.integer.motion_page));
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation ->
                scrim.setAlpha((int) animation.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                view.getOverlay().remove(scrim);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                view.getOverlay().remove(scrim);
            }
        });
        animator.start();
    }

    /**
     * 转场期间挡住整页触摸，避免第二次点击落到正在进入的新页面上，
     * 误触新页面的按钮或弹窗。
     */
    public static void blockTouches(FragmentActivity activity) {
        if (activity == null || !ValueAnimator.areAnimatorsEnabled()) {
            return;
        }
        final ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) {
            return;
        }
        removeTouchBlocker(touchBlocker);
        final View blocker = new View(activity);
        blocker.setClickable(true);
        blocker.setFocusable(false);
        blocker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        blocker.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                removeTouchBlocker(blocker);
            }
            return true;
        });
        touchBlocker = blocker;
        root.addView(blocker, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        float animatorScale = Settings.Global.getFloat(activity.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        final long timeout = Math.max(
                TOUCH_GUARD_MS,
                (long) ((activity.getResources().getInteger(R.integer.motion_page) + 80L)
                        * Math.max(0.1f, animatorScale)));
        root.postDelayed(() -> removeTouchBlocker(blocker), timeout);
    }

    private static void removeTouchBlocker(View blocker) {
        if (blocker == null) {
            return;
        }
        ViewGroup parent = (ViewGroup) blocker.getParent();
        if (parent != null) {
            parent.removeView(blocker);
        }
        if (touchBlocker == blocker) {
            touchBlocker = null;
        }
    }

    /**
     * 兜底清理：Activity 回到前台时调用，确保转场用的全屏触摸拦截层不会残留。
     * 残留的拦截层会吃掉所有点击，表现为页面“点不动”。
     */
    public static void clearTouchBlocker() {
        removeTouchBlocker(touchBlocker);
        touchBlocker = null;
    }

    /**
     * 从 Activity 侧触发时，取当前 NavHost 中正在显示的 Fragment 根 View。
     */
    public static void dimCurrentPage(FragmentActivity activity) {
        if (activity == null) {
            return;
        }
        Fragment host = activity.getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment_content_main);
        if (!(host instanceof NavHostFragment)) {
            return;
        }
        Fragment current = ((NavHostFragment) host).getChildFragmentManager()
                .getPrimaryNavigationFragment();
        if (current != null) {
            dimOutgoing(current.getView());
        }
    }
}
