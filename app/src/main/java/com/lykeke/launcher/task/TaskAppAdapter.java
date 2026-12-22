package com.lykeke.launcher.task;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.FrostedPageChrome;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.List;

/**
 * 定时任务编辑器的「目标应用」网格适配器。
 *
 * <p>从 {@link TaskEditorView} 抽出来单独一份：它只负责把一个 {@link AppItem} 画成一张
 * 纯文字磁贴并把选中态刷上，与编辑器的业务编排（选类型、拼任务、落盘）没有关系，
 * 留在页面类里会让那一份本来就接近门槛的类继续变长。
 *
 * <p>纯文字：不在主线程逐个解码应用图标。选中态由本类直接换背景，
 * 方控只看焦点框就能分清当前选中的是哪一个。
 */
final class TaskAppAdapter extends BaseAdapter {

    /** 磁贴被点（或方控确认键按下）时回调行号；由页面把行号翻成具体应用。 */
    interface Listener {
        void onAppPicked(int position);
    }

    private final Context context;
    private final List<AppItem> apps;
    private final Listener listener;

    TaskAppAdapter(Context context, List<AppItem> apps, Listener listener) {
        this.context = context;
        this.apps = apps;
        this.listener = listener;
    }

    @Override
    public int getCount() {
        return apps.size();
    }

    @Override
    public AppItem getItem(int position) {
        return (position >= 0 && position < apps.size()) ? apps.get(position) : null;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(final int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(context)
                    .inflate(R.layout.item_task_app, parent, false);
        }
        AppItem app = getItem(position);
        boolean selected = position == selectedPosition;
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.styleGlassButton(convertView, night, selected);
        TextView label = (TextView) convertView.findViewById(R.id.tv_task_app_label);
        TextView pkg = (TextView) convertView.findViewById(R.id.tv_task_app_pkg);
        label.setText(app == null ? "" : app.getLabel());
        pkg.setText(app == null ? "" : app.getPackageName());
        int mode = night ? 1 : 0;
        label.setTextColor(SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        label.setTypeface(selected ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        pkg.setTextColor(SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        convertView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listener.onAppPicked(position);
            }
        });
        return convertView;
    }

    /** 当前选中的行号；-1 表示还没选。选中态在 {@link #getView} 里按它刷。 */
    private int selectedPosition = -1;

    /** 改选中行并重刷；行号越界时忽略，页面不用自己再判一遍。 */
    void select(int position) {
        if (position < 0 || position >= apps.size()) {
            return;
        }
        selectedPosition = position;
        notifyDataSetChanged();
    }

    /** 按包名找行号；找不到返回 -1（回填任务时用）。 */
    int indexOfPackage(String pkg) {
        if (pkg == null) {
            return -1;
        }
        for (int i = 0; i < apps.size(); i++) {
            AppItem item = apps.get(i);
            if (item != null && pkg.equals(item.getPackageName())) {
                return i;
            }
        }
        return -1;
    }

    int selectedPosition() {
        return selectedPosition;
    }
}
