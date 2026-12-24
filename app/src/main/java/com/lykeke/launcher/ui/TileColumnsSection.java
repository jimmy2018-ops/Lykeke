package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.TileColumnGrid;
import com.lykeke.launcher.domain.ISettingsStore;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：桌面卡片区原先只有一种排列——一行一张宽卡。本段给用户一个
 * 两档的开关（出厂仍是 1 列，所以老用户升级后版面逐像素不变）。
 *
 * <p><b>不改布局 XML</b>：行与按钮在代码里按既有范式建（与 {@link SettingsDirectPage}
 * 动态建行同一做法），底与字全部取既有 {@code input} / {@code fg} / {@code muted_fg}。
 * 一个色值、一个新 drawable、一个新字号档都没有新增。
 *
 * <p><b>落盘只走一个键</b>：{@code desktop_tile_columns}，见
 * {@link com.lykeke.launcher.desktop.TileColumnSettings}。切档立即
 * {@code commit()} 同步落盘（车机熄火即断电），重启后回读同一个键。
 *
 * <p><b>为什么是「按一下换一档」而不是滑条 / 单选组</b>：只有两档，滑条是错的复杂度；
 * 单选组要多两个可聚焦控件，方向键路径反而更长。一个按钮读当前档、按下去换另一档，
 * 触摸与方向键两条路都是同一下。
 *
 * <p>分层：只 {@code android.*} + {@code R} + {@code desktop.TileColumnGrid}（纯算术）
 * 与 {@link ISettingsStore}（domain 契约），不碰 storage / data。
 */
final class TileColumnsSection {

    /** 换档之后要通知谁（宿主据此重排桌面）。 */
    interface OnChanged {
        /**
         * @param columns 新列数，见 {@link TileColumnGrid}
         */
        void onColumnsChanged(int columns);
    }

    private final View host;
    private final ISettingsStore settings;
    private final OnChanged onChanged;
    private final LinearLayout container;

    /** 档位按钮：文案读「现在是哪一档」，按下去换另一档。 */
    private final Button toggleButton;

    /**
     * @param host      宿主页面根（取 Context 与密度）
     * @param settings  设置存取口；null 时只在本段内切换、不落盘
     * @param onChanged 换档通知；null 时只落盘不通知
     * @param parent    段挂到哪儿
     */
    TileColumnsSection(View host, ISettingsStore settings, OnChanged onChanged,
                       LinearLayout parent) {
        this.host = host;
        this.settings = settings;
        this.onChanged = onChanged;
        this.container = new LinearLayout(contextOf(host));
        this.container.setOrientation(LinearLayout.VERTICAL);
        this.toggleButton = new Button(contextOf(host));
        build();
        if (parent != null) {
            parent.addView(container);
        }
        render();
    }

    /** 段落本身。 */
    View view() {
        return container;
    }

    /** 当前落盘的列数（供宿主与单测核对）。 */
    int columns() {
        return com.lykeke.launcher.desktop.TileColumnSettings.columns(settings);
    }

    /** 按钮上那一行字（与界面上逐字一致）。 */
    String valueText() {
        CharSequence text = toggleButton == null ? null : toggleButton.getText();
        return text == null ? "" : text.toString();
    }

    // ---------------- 版面 ----------------

    /**
     * 一行「标题 + 换档按钮」。
     *
     * <p>两段横排：左边标题占满剩余宽度，右边一个按钮。这一形态与
     * {@code page_daynight.xml} 的「背景模糊」那一行同族（同一页里的同类开关不该长得不一样）。
     */
    private void build() {
        LinearLayout row = new LinearLayout(contextOf(host));
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        row.addView(titleOf(), weightParams());
        row.addView(buttonOf());
        container.addView(row);
        container.addView(hintOf());
    }

    /** 左边那行标题（这一行是「每行卡片数」）。 */
    private TextView titleOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.tile_columns_title);
        view.setTextColor(colorOf(R.color.fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        view.setSingleLine(true);
        return view;
    }

    /** 换档按钮：文案读的是「现在是哪一档」，按下去换另一档。 */
    private Button buttonOf() {
        Button button = toggleButton;
        button.setId(R.id.btn_tile_columns_toggle);
        button.setTextColor(colorOf(R.color.fg));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setMinHeight(dp(44));
        button.setMinWidth(0);
        button.setBackgroundResource(R.drawable.input);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle();
            }
        });
        return button;
    }

    /** 一句说明：切档只重排坐标，不动卡片本身与顺序（这是用户最担心的事）。 */
    private TextView hintOf() {
        TextView view = new TextView(contextOf(host));
        view.setText(R.string.tile_columns_hint);
        view.setTextColor(colorOf(R.color.muted_fg));
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        view.setPadding(0, 0, 0, dp(6));
        return view;
    }

    // ---------------- 动作 ----------------

    /**
     * 换到另一档并立即落盘；落盘成功才通知宿主重排。
     *
     * <p><b>为什么「落盘成功才重排」</b>：写盘失败时若已经把界面重排了，用户看到的
     * 是一个重启就消失的版式。宁可让这一下看起来没反应（并如实报「没写进去」），
     * 也不给一个会自己变回去的绿灯。
     *
     * @return 切换后的列数
     */
    int toggle() {
        int next = com.lykeke.launcher.desktop.TileColumnGrid.next(columns());
        boolean saved = com.lykeke.launcher.desktop.TileColumnSettings.setColumns(settings, next);
        render();
        if (saved && onChanged != null) {
            onChanged.onColumnsChanged(next);
        }
        return next;
    }

    /** 把按钮文案刷成当前档。 */
    private void render() {
        int columns = columns();
        if (toggleButton != null) {
            toggleButton.setText(columns == TileColumnGrid.TWO
                    ? R.string.tile_columns_two : R.string.tile_columns_one);
        }
    }

    // ---------------- 工具 ----------------

    private static LinearLayout.LayoutParams weightParams() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private int colorOf(int resId) {
        Context context = contextOf(host);
        return context == null ? 0 : context.getResources().getColor(resId);
    }

    private int dp(int value) {
        Context context = contextOf(host);
        if (context == null) {
            return value;
        }
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static Context contextOf(View view) {
        return view == null ? null : view.getContext();
    }
}
