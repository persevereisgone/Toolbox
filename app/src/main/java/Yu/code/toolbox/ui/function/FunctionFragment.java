package Yu.code.toolbox.ui.function;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import Yu.code.toolbox.R;
import Yu.code.toolbox.function.changelog.ChangelogManager;
import Yu.code.toolbox.function.lottery.LotteryManageManager;
import Yu.code.toolbox.function.lottery.LotteryManager;
import Yu.code.toolbox.function.recorder_photo.RecordingPlaylistManager;
import Yu.code.toolbox.function.recorder_photo.ScreenRecorderManager;
import Yu.code.toolbox.function.statistics.StatisticsManager;
import Yu.code.toolbox.function.time.TimerManager;
import Yu.code.toolbox.function.alarm.AlarmFunctionManager;
import Yu.code.toolbox.ui.function.todo.TodoFunctionManager;
import Yu.code.toolbox.ui.function.RecorderManager;
import Yu.code.toolbox.ui.function.cookbook.CookBookFragment;
import Yu.code.toolbox.function.schedule.ScheduleManager;

public class FunctionFragment extends Fragment {

    private FrameLayout container;
    private View headerView;
    private TextView headerTitle;
    private int currentLayoutId = -1;
    private RecorderManager recorderManager;
    private StatisticsManager statisticsManager;
    private RecordingPlaylistManager recordingPlaylistManager;
    private TimerManager timerManager;
    private LotteryManager lotteryManager;
    private LotteryManageManager lotteryManageManager;
    private ScreenRecorderManager screenRecorderManager;
    private ChangelogManager changelogManager;
    private CookBookFragment cookBookFragment;
    private TodoFunctionManager todoFunctionManager;
    private AlarmFunctionManager alarmFunctionManager;
    private ScheduleManager scheduleManager;
    private ActivityResultLauncher<String[]> statisticsImportLauncher;
    private ActivityResultLauncher<Intent> exactAlarmSettingsLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        statisticsImportLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null && statisticsManager != null) {
                        statisticsManager.importFromFileUri(uri);
                    }
                });
        exactAlarmSettingsLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (alarmFunctionManager != null) {
                        alarmFunctionManager.onExactAlarmSettingsReturned();
                    }
                    if (timerManager != null) {
                        timerManager.onExactAlarmSettingsReturned();
                    }
                });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.fragment_function, container, false);
        this.container = root.findViewById(R.id.function_container);
        this.headerView = root.findViewById(R.id.function_header);
        this.headerTitle = root.findViewById(R.id.function_title);
        root.findViewById(R.id.function_back).setOnClickListener(v -> {
            if (isAdded()) {
                NavHostFragment.findNavController(this).navigateUp();
            }
        });

        if (getArguments() != null) {
            int functionId = getArguments().getInt("function_id", -1);
            if (functionId != -1) {
                showFunction(functionId);
                if (functionId == R.layout.function_alarm
                        && getArguments().getBoolean("auto_time_sheet", false)
                        && alarmFunctionManager != null) {
                    getArguments().remove("auto_time_sheet");
                    new android.os.Handler().postDelayed(() -> {
                        if (alarmFunctionManager != null) alarmFunctionManager.openTimeSheet();
                    }, 300);
                }
                if (functionId == R.layout.function_statistics) {
                    android.net.Uri importFileUri = getArguments().getParcelable("import_file_uri");
                    if (importFileUri != null && statisticsManager != null) {
                        new android.os.Handler().postDelayed(() -> {
                            if (statisticsManager != null) {
                                statisticsManager.importFromFileUri(importFileUri);
                            }
                        }, 300);
                    }
                }
            }
        }

        return root;
    }

    private void bindHeader(int layoutId) {
        if (headerView == null || headerTitle == null) return;
        boolean hasOwnHeader = layoutId == R.layout.function_schedule
                || layoutId == R.layout.function_recorder_playlist
                || layoutId == R.layout.function_lottery_manage;
        headerView.setVisibility(hasOwnHeader ? View.GONE : View.VISIBLE);
        if (!hasOwnHeader) {
            headerTitle.setText(titleForLayout(layoutId));
        }
    }

    private int titleForLayout(int layoutId) {
        if (layoutId == R.layout.function_timer) return R.string.function_title_timer;
        if (layoutId == R.layout.function_cookbook) return R.string.cookbook_library_title;
        if (layoutId == R.layout.function_todo) return R.string.function_title_todo;
        if (layoutId == R.layout.function_alarm) return R.string.alarm_page_title;
        if (layoutId == R.layout.function_statistics) return R.string.function_title_statistics;
        if (layoutId == R.layout.function_changelog) return R.string.function_title_changelog;
        if (layoutId == R.layout.function_lottery) return R.string.function_title_lottery;
        if (layoutId == R.layout.function_recorder) return R.string.function_title_recorder;
        if (layoutId == R.layout.function_screen_recorder) return R.string.function_title_screen_recorder;
        return R.string.app_name;
    }

    public void showFunction(int layoutId) {
        if (currentLayoutId == layoutId) {
            return;
        }
        container.removeAllViews();
        currentLayoutId = layoutId;
        bindHeader(layoutId);
        initFunctionManager(layoutId);
    }

    public void hideFunction() {
        cleanupCurrentManager();
        container.removeAllViews();
        currentLayoutId = -1;
    }

    public int getCurrentLayoutId() {
        return currentLayoutId;
    }

    private void initFunctionManager(int layoutId) {
        cleanupCurrentManager();

        if (layoutId == R.layout.function_recorder) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            recorderManager = new RecorderManager(this, functionView);
        } else if (layoutId == R.layout.function_statistics) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            statisticsManager = new StatisticsManager(requireContext(), functionView);
            statisticsManager.setFileImportLauncher(() -> statisticsImportLauncher.launch(
                    new String[]{"text/csv", "text/comma-separated-values", "text/plain"}));
        } else if (layoutId == R.layout.function_recorder_playlist) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            recordingPlaylistManager = new RecordingPlaylistManager(this, functionView);
        } else if (layoutId == R.layout.function_timer) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            timerManager = new TimerManager(requireContext(), functionView,
                    intent -> exactAlarmSettingsLauncher.launch(intent));
        } else if (layoutId == R.layout.function_lottery) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            lotteryManager = new LotteryManager(requireContext(), functionView);
        } else if (layoutId == R.layout.function_lottery_manage) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            lotteryManageManager = new LotteryManageManager(requireContext(), functionView);
            lotteryManageManager.setOnDataChangeListener(items -> {
                if (lotteryManager != null) {
                    Toast.makeText(requireContext(), "数据已更新", Toast.LENGTH_SHORT).show();
                }
            });
        } else if (layoutId == R.layout.function_screen_recorder) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            screenRecorderManager = new ScreenRecorderManager(this, functionView);
        } else if (layoutId == R.layout.function_changelog) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            changelogManager = new ChangelogManager(requireContext(), functionView);
        } else if (layoutId == R.layout.function_todo) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            todoFunctionManager = new TodoFunctionManager(requireContext(), functionView);
        } else if (layoutId == R.layout.function_alarm) {
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            alarmFunctionManager = new AlarmFunctionManager(requireContext(), functionView,
                    intent -> exactAlarmSettingsLauncher.launch(intent));
        } else if (layoutId == R.layout.function_cookbook) {
            cookBookFragment = new CookBookFragment();
            getChildFragmentManager()
                    .beginTransaction()
                    .replace(R.id.function_container, cookBookFragment)
                    .commitNowAllowingStateLoss();
        } else if (layoutId == R.layout.function_schedule) {
            Yu.code.toolbox.sync.CloudSession session = new Yu.code.toolbox.sync.CloudSession(requireContext());
            if (!session.hasSchedule() && !session.hasSharedSchedule()) {
                Toast.makeText(requireContext(), "当前账号没有班表访问权限", Toast.LENGTH_LONG).show();
                // 日程页没有通用标题栏（含返回键），无权限时直接退回上一页，避免停在空白页
                container.post(() -> {
                    if (isAdded() && container != null) {
                        NavHostFragment.findNavController(this).navigateUp();
                    }
                });
                return;
            }
            View functionView = LayoutInflater.from(requireContext()).inflate(layoutId, container, false);
            container.addView(functionView);
            scheduleManager = new ScheduleManager(this, functionView);
        }
    }

    private void cleanupCurrentManager() {
        if (recorderManager != null) {
            recorderManager.onDestroy();
            recorderManager = null;
        }
        if (statisticsManager != null) {
            statisticsManager.onDestroy();
            statisticsManager = null;
        }
        if (recordingPlaylistManager != null) {
            recordingPlaylistManager.onDestroy();
            recordingPlaylistManager = null;
        }
        if (timerManager != null) {
            timerManager.onDestroy();
            timerManager = null;
        }
        if (lotteryManager != null) {
            lotteryManager.onDestroy();
            lotteryManager = null;
        }
        lotteryManageManager = null;
        if (screenRecorderManager != null) {
            screenRecorderManager.onDestroy();
            screenRecorderManager = null;
        }
        changelogManager = null;
        if (scheduleManager != null) {
            scheduleManager.onDestroy();
            scheduleManager = null;
        }
        todoFunctionManager = null;
        if (alarmFunctionManager != null) {
            alarmFunctionManager.onDestroy();
            alarmFunctionManager = null;
        }
        if (cookBookFragment != null) {
            getChildFragmentManager().beginTransaction().remove(cookBookFragment).commitNowAllowingStateLoss();
            cookBookFragment = null;
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (recorderManager != null) {
            recorderManager.onPause();
        }
        if (recordingPlaylistManager != null) {
            recordingPlaylistManager.onPause();
        }
        if (screenRecorderManager != null) {
            screenRecorderManager.onPause();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        cleanupCurrentManager();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (recorderManager != null) {
            recorderManager.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
        if (screenRecorderManager != null) {
            screenRecorderManager.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (recorderManager != null) {
            recorderManager.onActivityResult(requestCode, resultCode, data);
        }
        if (screenRecorderManager != null) {
            screenRecorderManager.onActivityResult(requestCode, resultCode, data);
        }
    }
}
