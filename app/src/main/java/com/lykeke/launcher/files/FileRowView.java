package com.lykeke.launcher.files;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;

import androidx.appcompat.widget.AppCompatButton;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.ByteSize;

/**
 *
 * <p><b>为什么单列一个类</b>：一行有三件事——写文字（含「版本读不到」的兜底）、
 * 点按下发（多选态勾选 / 否则安装）、长按与菜单键出操作表。这三件事都只在行上发生，
 * 放进页面会与扫描 / 删除 / 权限三条主线纠缠，页面那份文件立刻顶到 500 行门槛。
 *
 * <p><b>为什么继承 {@link AppCompatButton}</b>：{@code Button} 在 API 19 上天然可聚焦、
 * 天然有 {@code Enter} 键点击行为（{@code View#performClick}），方向键可达性
 * 与全站其它清单行（{@code StorageCleanPage} / {@code MemoryCleanPage}）一致。
 * 自绘一个 {@code LinearLayout} 再补 {@code setOnKeyListener} 会把键盘可达性
 * 变成「要自己测过才算」的东西。基类用 AppCompat 那一版是为了让运行时着色 /
 * 兼容层与全站其它控件一致（本工程主题继承 {@code Theme.AppCompat}，
 * 直接用平台 {@code Button} 会跳过那层兼容处理）。
 */
final class FileRowView extends AppCompatButton {

    /** 一行的三种动作出口。 */
    interface Listener {
        /**
         * 点了一下（确认键 / 触摸）。
         *
         * @param entry 这一行对应的条目
         */
        void onActivate(ApkEntry entry);

        /**
         * 长按或菜单键：出操作表。
         *
         * @param entry 这一行对应的条目
         */
        void onMenu(ApkEntry entry);
    }

    private final ApkEntry entry;
    private final Listener listener;

    private FileRowView(Context context, ApkEntry entry, Listener listener) {
        super(context);
        this.entry = entry;
        this.listener = listener;
    }

    /**
     * 造一行。
     *
     * @param context  宿主 Context
     * @param entry    这一行对应的条目
     * @param listener 动作出口；null 时这一行只显示、不响应
     * @return 可聚焦的行视图
     */
    static FileRowView of(Context context, ApkEntry entry, Listener listener) {
        FileRowView row = new FileRowView(context, entry, listener);
        row.build();
        return row;
    }

    /** 版面与监听一次装完（构造期调，公开方法留给本类内部）。 */
    private void build() {
        setText(lineOf(getContext(), entry, false));
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        setMinHeight(dp(44));
        setMinWidth(0);
        setPadding(dp(12), dp(6), dp(12), dp(6));
        applyTheme(com.lykeke.launcher.ui.PageNightMode.isNight());
        setSingleLine(false);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onActivate(entry);
                }
            }
        });
        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (listener != null) {
                    listener.onMenu(entry);
                }
                return true;
            }
        });
        setOnKeyListener(new OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, android.view.KeyEvent event) {
                if (event == null || event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (keyCode != android.view.KeyEvent.KEYCODE_MENU || listener == null) {
                    return false;
                }
                listener.onMenu(entry);
                return true;
            }
        });
    }

    /** 统一切到近透明磨砂按钮（保留内边距与焦点描边）。 */
    void applyTheme(boolean night) {
        com.lykeke.launcher.ui.FrostedPageChrome.styleGlassButton(this, night, false);
    }

    /** 多选态变了：只改文字，不重建视图（重建会把焦点冲掉）。 */
    void setCheckedMark(boolean checked) {
        setText(lineOf(getContext(), entry, checked));
    }

    /**
     * 一行的文字：{@code 名字 / 大小 · 版本}；多选态前面多一个勾。
     *
     * <p><b>「版本读不到」必须显式说出来</b>：解析失败时不能显示 {@code v (0)}——
     * 那会被当成真的版本号。三种解析失败（包坏了 / ROM 裁了接口 / 没读权限）
     * 对用户来说是同一件事：这个包的信息看不到，装之前请谨慎。
     *
     * <p>包级可见 + 静态：单测直接喂条目验文字，不造 {@code View}。
     */
    static String lineOf(Context context, ApkEntry entry, boolean checked) {
        if (context == null || entry == null) {
            return "";
        }
        String size = ByteSize.of(entry.bytes());
        String version = entry.versionKnown()
                ? entry.versionLabel() : context.getString(R.string.file_browser_version_unknown);
        if (checked) {
            return context.getString(R.string.file_browser_row_multi,
                    "\u2713", entry.name(), size, version);
        }
        return context.getString(R.string.file_browser_row, entry.name(), size, version);
    }

    /** 条目（点按回调里要它）。 */
    ApkEntry entry() {
        return entry;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }
}
