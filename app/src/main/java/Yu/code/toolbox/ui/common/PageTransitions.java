package Yu.code.toolbox.ui.common;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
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
