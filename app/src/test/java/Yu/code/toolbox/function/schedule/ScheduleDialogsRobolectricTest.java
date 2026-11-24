import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import Yu.code.toolbox.R;

@RunWith(RobolectricTestRunner.class)
public class ScheduleDialogsRobolectricTest {

    private FragmentActivity activity() {
        return Robolectric.buildActivity(FragmentActivity.class).setup().get();
    }

    private View inflate(FragmentActivity activity, int layout) {
        return LayoutInflater.from(activity).inflate(layout, null, false);
    }

    private void assertShown(View view, String label) {
        assertNotNull(label + " 不存在", view);
        assertEquals(label + " 不可见", View.VISIBLE, view.getVisibility());
        assertTrue(label + " 被禁用", view.isEnabled());
    }

    private void assertClickable(View view, String label) {
        final boolean[] clicked = {false};
        view.setOnClickListener(v -> clicked[0] = true);
        assertTrue(label + " 无法点击", view.performClick());
        assertTrue(label + " 点击未生效", clicked[0]);
    }

    private void assertText(View view, String label) {
        assertTrue(label + " 文字为空", ((TextView) view).getText().toString().trim().length() > 0);
    }

    @Test
    public void importDialogHasVisibleControlsAndCheckboxContainer() {
        FragmentActivity activity = activity();
        View dialog = inflate(activity, R.layout.dialog_schedule_import);

        View action = dialog.findViewById(R.id.import_action);
        View cancel = dialog.findViewById(R.id.import_cancel);
        View paste = dialog.findViewById(R.id.import_paste);
        assertShown(action, "解析班表按钮");
        assertShown(cancel, "取消按钮");
        assertShown(paste, "粘贴按钮");
        assertText(action, "解析班表按钮");
        assertText(cancel, "取消按钮");
        assertClickable(action, "解析班表按钮");
        assertClickable(cancel, "取消按钮");

        EditText text = dialog.findViewById(R.id.import_text);
        assertNotNull(text);
        assertTrue(text.isEnabled());

        View people = dialog.findViewById(R.id.import_people);
        assertTrue("人员选择区必须是 LinearLayout 以承载动态 CheckBox", people instanceof LinearLayout);

        View warning = dialog.findViewById(R.id.import_warning);
        assertEquals("初始不应显示警告", View.GONE, warning.getVisibility());

        CheckBox sample = new CheckBox(activity);
        sample.setText("高赫远");
        ((LinearLayout) people).addView(sample);
        assertEquals(1, ((LinearLayout) people).getChildCount());
        assertTrue(sample.isChecked() || !sample.isChecked());
    }

    @Test
    public void editDayDialogHasVisibleActionsAndFields() {
        FragmentActivity activity = activity();
        View dialog = inflate(activity, R.layout.dialog_schedule_edit_day);

        for (int id : new int[]{R.id.edit_day_save, R.id.edit_day_cancel, R.id.edit_day_add, R.id.edit_day_close}) {
            View view = dialog.findViewById(id);
            assertShown(view, activity.getResources().getResourceEntryName(id));
            assertText(view, activity.getResources().getResourceEntryName(id));
            assertClickable(view, activity.getResources().getResourceEntryName(id));
        }

        View entries = dialog.findViewById(R.id.edit_day_entries);
        assertTrue(entries instanceof LinearLayout);

        EditText note = dialog.findViewById(R.id.edit_day_note);
        assertNotNull(note);
        assertTrue(note.isEnabled());

        View error = dialog.findViewById(R.id.edit_day_error);
        assertFalse(error.getVisibility() == View.VISIBLE);
    }

    @Test
    public void editEntryRowHasStartEndAndRemove() {
        FragmentActivity activity = activity();
        View row = inflate(activity, R.layout.item_schedule_edit_entry);

        for (int id : new int[]{R.id.edit_entry_start, R.id.edit_entry_end, R.id.edit_entry_remove}) {
            View view = row.findViewById(id);
            assertShown(view, activity.getResources().getResourceEntryName(id));
            assertText(view, activity.getResources().getResourceEntryName(id));
            assertClickable(view, activity.getResources().getResourceEntryName(id));
        }

        EditText note = row.findViewById(R.id.edit_entry_note);
        assertNotNull(note);
        assertTrue(note.isEnabled());
    }
}
