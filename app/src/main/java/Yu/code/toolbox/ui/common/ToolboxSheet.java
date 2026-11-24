package Yu.code.toolbox.ui.common;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import Yu.code.toolbox.R;

/**
 * 底部弹窗统一外观，见 docs/design/DESIGN_SYSTEM.md 3.2。
 *
 * <p>圆角与背景只由 sheet 容器绘制：内容层不要再设置自己的背景，否则会出现
 * “圆角内容 + 方角底”的错位阴影。内容根布局需使用 NestedScrollView 以支持长内容滚动。
 */
public final class ToolboxSheet {

    private static final float SCRIM = 0.32f;

    private ToolboxSheet() {
    }

    public static void prepare(BottomSheetDialog dialog) {
        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            sheet.setBackgroundResource(R.drawable.bg_toolbox_sheet);
            sheet.setClipToOutline(true);
            sheet.setElevation(0f);
        }
        Window window = dialog.getWindow();
        if (window != null) {
            window.setDimAmount(SCRIM);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }
}
