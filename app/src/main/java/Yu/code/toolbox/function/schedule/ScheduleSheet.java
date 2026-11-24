package Yu.code.toolbox.function.schedule;

import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * 兼容入口：班表底部弹窗统一走 {@link Yu.code.toolbox.ui.common.ToolboxSheet} 的外观规则，
 * 见 docs/design/DESIGN_SYSTEM.md 3.2。
 */
final class ScheduleSheet {

    private ScheduleSheet() {
    }

    static void prepare(BottomSheetDialog dialog) {
        if (dialog == null) return;
        Yu.code.toolbox.ui.common.ToolboxSheet.prepare(dialog);
    }
}
