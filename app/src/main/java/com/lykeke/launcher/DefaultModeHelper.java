package com.lykeke.launcher;

import android.app.Activity;
import android.widget.Spinner;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.ThemedSpinner;

import java.util.ArrayList;
import java.util.List;

/**
 * 默认启动模式 Spinner 接线助手（ui 层）。
 *
 * <p>把「壁纸 / 车辆 / 地图」三选一 Spinner 的装配从 {@link MainActivity} 抽出来，
 * 避免工具箱主页贴着单文件行数上限。读写落盘走 {@link LauncherManager}，本类只装配视图。
 *
 * {@code android.R.layout.simple_spinner_item} 换成 {@link ThemedSpinner}——
 * 下拉行与收起格都按本工程日夜令牌自绘，不再「装完再补刷一次字色」。
 */
final class DefaultModeHelper {

    private DefaultModeHelper() {
    }

    /** 装配默认启动模式 Spinner：初始化选项、回显当前值、选变即落盘。 */
    static void bind(Activity activity, Spinner spinner) {
        if (activity == null || spinner == null) {
            return;
        }
        List<String> names = new ArrayList<String>();
        names.add(activity.getString(R.string.default_launcher_mode_wallpaper));
        names.add(activity.getString(R.string.default_launcher_mode_vehicle));
        names.add(activity.getString(R.string.default_launcher_mode_map));
        final ThemedSpinner.Adapter adapter = ThemedSpinner.adapter(activity,
                ThemedSpinner.ofLabels(names), PageNightMode.mode());
        spinner.setAdapter(adapter);
        final LauncherManager lm = LauncherManager.getInstance(activity);
        spinner.setSelection(lm.getDefaultLauncherMode(), false);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> p, android.view.View v, int pos, long id) {
                lm.setDefaultLauncherMode(pos);
                // 显示格已由按档自绘的 adapter 建好；这里只补一次换档（日夜切换后进页时用）
                adapter.applyMode(PageNightMode.mode());
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> p) {
            }
        });
    }
}
