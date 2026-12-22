package com.lykeke.launcher.desktop;

import android.view.View;
import android.widget.TextView;

/**
 *
 * <p><b>补的是什么</b>：用户口径里的入口是「点状态栏时间」——壁纸模式那一屏的状态栏时间
 * 就是大字时钟（{@code tv_wallpaper_clock}）。本类把时钟与日期两行都接上同一个回调：
 * 只让第一行可点会让手指落在日期上时没反应，而两行本来就是同一件事。
 *
 * <p><b>为什么单独一个类</b>：{@link WallpaperModeView} 的纯代码行贴着 500 行上限
 * （加本功能之前 499 行）。这点逻辑虽然不大，但它自带「两行共用一份回调、注入前后都要
 * 重新挂、不抢焦点」三条规则，散回宿主就变成三处容易各写一遍的地方。
 *
 * <p>不建视图、不读配置、不认识屏保层：动作由宿主注入，本类只负责把它挂到两行上。
 */
final class ClockTapWiring {

    private final TextView clock;
    private final TextView date;

    /** 宿主注入的动作；null 时点了不做任何事。 */
    private View.OnClickListener action;

    /**
     * @param clock 大字时钟（壁纸模式唯一常驻的时间显示）
     * @param date  日期行；null 时只接时钟
     */
    ClockTapWiring(TextView clock, TextView date) {
        this.clock = clock;
        this.date = date;
    }

    /**
     * 注入动作并立刻挂到两行上（可重复调用：换动作就是换这一份）。
     *
     * @param listener 点下去要做的事；null 表示点时间不做任何事
     */
    void setAction(View.OnClickListener listener) {
        this.action = listener;
        apply();
    }

    /**
     * 按当前动作重新挂一遍。
     *
     * <p>可点但不获焦：方控路径本来就由 {@code LauncherInputRoute} 的确认键走，
     * 这里只补触摸与点击入口——把它设成可获焦会让焦点遍历多出两站。
     */
    private void apply() {
        bind(clock);
        bind(date);
    }

    /** 给一行挂上点击；null 行跳过。 */
    private void bind(TextView view) {
        if (view == null) {
            return;
        }
        view.setClickable(true);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (action != null) {
                    action.onClick(v);
                }
            }
        });
    }
}
