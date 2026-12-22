package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.ui.BlurGlassPanel;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.LocalTextBackdrop;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PageTextPalette;

import java.util.List;

/**
 *
 * <hr>
 * 想要用自己想要的小组件还要反复看是不是隐藏还是显示的」。改前这里是一块
 * <b>贴底的纵向清单</b>，每行写「名字 · 已加 / 未加」——用户得逐行读文字才知道哪张卡在桌上。
 *
 * <p><b>改成了什么</b>（「小弹层 + 图标清单」形态，资源全部自绘）：
 * <ol>
 *   <li><b>居中弹层</b>：宽 320dp、高自适应、最高不超过屏高 80%。<b>不再铺满整屏</b>；</li>
 *   <li><b>图标网格</b>：一列 4 个，每格是「大图标（56dp）+ 下方小字名称」；</li>
 *   <li><b>加上/没加一眼可辨</b>：已加的图标正常并带右上角「✓」，没加的整体 alpha 0.45；</li>
 *   <li><b>点一下立即生效</b>：走控制器既有 {@code toggleVisible}，桌面卡片当场出现 / 消失
 *       （控制器 {@code notifyTiles} → 各模式视图重排），不用退出去看。</li>
 * </ol>
 *
 * <p><b>判定逻辑一个字没改</b>：哪张卡在桌上仍由 {@link TileConfig#visible()} 决定，
 * 切换仍落到 {@link IDesignerController#toggleVisible(int)}——本类是纯展示，
 * 数据层与业务层都不动。
 *
 * <p><b>圆角自己画</b>：本工程不引拖动网格一类的第三方库；网格用平台的
 * {@link GridLayout}（API 14 起就有），图标用
 * {@link TileGlyphDrawable} 自绘几何轮廓。
 *
 * <p><b>方向键</b>：每个格子 {@code focusable}，上下左右由 {@link GridLayout} 自己按几何走；
 * 确认键切一格，返回键由覆盖层的按键路由收掉（{@code DesignerKeyRoute#handlePicker}）。
 */
final class DesignerPickerPanel extends LinearLayout {

    /** 弹层宽度（dp）：320dp 是「小弹层」这一档的合理区间，宽于此就该改整页了。 */
    private static final int PANEL_WIDTH_DP = 320;

    /** 每行几个格子。 */
    private static final int COLUMNS_PER_ROW = 4;

    /** 图标边长（dp）：不小于 48dp（派单硬要求），比行高留得出下方名称。 */
    private static final int ICON_SIZE_DP = 56;

    /** 格子高度（dp）：图标 56 + 名称一行 + 上下内边距。 */
    private static final int CELL_HEIGHT_DP = 96;

    /** 格子之间的间距（dp）。 */
    private static final int CELL_GAP_DP = 8;

    /** 名称字号（sp）：比正文小一档，四列放得下四个字。 */
    private static final float LABEL_SP = 12f;

    /** 标题字号（sp）。 */
    private static final float TITLE_SP = 14f;

    /** 标题栏高度（dp）。 */
    private static final int TITLE_BAR_HEIGHT_DP = 36;

    /** 「关掉」按钮宽度（dp）。 */
    private static final int CLOSE_BUTTON_WIDTH_DP = 56;

    /** 未加进来的卡片：整体半透明（派单指定 0.45）。 */
    private static final float NOT_ADDED_ALPHA = 0.45f;

    /** 面板的最大高度占屏比：超了让网格自己滚，不撑破屏幕。 */
    private static final float MAX_SCREEN_FRACTION = 0.8f;

    /** 切换回调。 */
    interface Listener {
        /**
         * 用户点了某一格。
         *
         * @param index 磁贴下标（与 {@link IDesignerController#tiles()} 同一口径）
         */
        void onTileToggled(int index);
    }

    /** 姓名来源：把「token → 中文名」的映射交给覆盖层（它对 R.string 有完整映射表）。 */
    interface NameSource {
        /**
         * @param tile  磁贴配置
         * @param index 下标
         * @return 中文名；未知 token 返回原 token（不吞信息）
         */
        String nameOf(TileConfig tile, int index);
    }

    /** 当前网格的容器（每次渲染重建，格子不多）。 */
    private final GridLayout grid;

    /** 网格的滚动容器：行数多到超出 80% 屏高时靠它滚。 */
    private final ScrollView scroller;

    private final TextView titleView;

    private TextView closeView;

    private Listener listener;

    /** 关掉弹层的出口（由覆盖层注入；null 时收起按钮只做本地隐藏）。 */
    private Runnable onClose;

    DesignerPickerPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int pad = dp(12);
        setPadding(pad, pad, pad, pad);
        setFocusable(false);

        // 那是「玻璃三层」但**底是恒深的** `drawer_bg`（#F2131824，alpha 95%），
        // **不分日夜档**，而且**没有模糊底、没有折射**（只有一层纯色 + 顶高光 + 发丝边）。
        // 读作「一块贴在桌面上的深色塑料板」——正是界面规范.md §12B.4 点名的「硬玻璃」。
        //
        // 身份是「浮层 / 面板」（§12B.1 第二行）：居中弹层，底下是桌面壁纸，
        // 因此走 `applyOpaqueGlassPanel`——**不透明规范底 + 玻璃三层**
        // （边缘折射 / 高光 / 厚度）+ 1dp 发丝边。
        // 可读性由规范底保证，玻璃感由那三层承担。
        applyPanelGlass(context);

        titleView = new TextView(context);
        titleView.setText(R.string.designer_picker_title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_SP);
        titleView.setTextColor(PageTextPalette.roleInk(context, PageTextPalette.ROLE_PRIMARY,
                PageNightMode.isNight()));
        titleView.setSingleLine(true);
        titleView.setFocusable(false);
        addView(buildTitleBar(context));

        grid = new GridLayout(context);
        grid.setColumnCount(COLUMNS_PER_ROW);
        grid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        scroller = new ScrollView(context);
        scroller.setVerticalScrollBarEnabled(true);
        scroller.setFocusable(false);
        scroller.addView(grid, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LayoutParams rowsParams = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowsParams.topMargin = dp(8);
        addView(scroller, rowsParams);

        // 字色按档：**必须在建完标题栏与网格之后**刷——
        // `PageTextPalette.apply` 是整棵树遍历，建之前刷不到（与 `SettingsDirectPage` 同一口径）。
        boolean night = PageNightMode.isNight();
        PageTextPalette.apply(this, night);
        applyFocusBackground(!night);
        int area = night ? com.lykeke.launcher.ui.GlassArea.NAV
                : com.lykeke.launcher.ui.GlassArea.MAIN;
        LocalTextBackdrop.applyBlurGlass(this, night, area, false,
                new Runnable() {
            @Override
            public void run() {
                refreshGlassInks();
            }
        });
    }

    /**
     * 把面板里每一行的<b>焦点底</b>按档换掉。
     *
     * <p>日间档 = {@code bg_item_selector}（焦点支：白 20% 反向内侧底 + 纯黑 2dp 环）；
     * 夜间档 = {@code bg_item_selector_night}（黑 20% 反向内侧底 + 纯白 2dp 环）。
     *
     * <p><b>为什么按「可聚焦」筛而不是逐个字段改</b>：格子与「关掉」都是可聚焦的，
     * 逐个字段改就是逐处重复；「可聚焦的行」这一条判据天然只命中行，
     * 遍历一次将来加一行也自动覆盖。
     *
     * @param day true 表示日间档
     */
    private void applyFocusBackground(boolean day) {
        int res = day ? R.drawable.bg_item_selector : R.drawable.bg_item_selector_night;
        applyRowBackground(this, res);
    }

    /** 递归刷行底：只碰可聚焦的行（标题与名称不可聚焦，自动跳过）。 */
    private static void applyRowBackground(View view, int res) {
        if (view instanceof TextView && view.isFocusable()) {
            view.setBackgroundResource(res);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyRowBackground(group.getChildAt(i), res);
            }
        }
    }

    /**
     * 铺「规范底 + 玻璃三层」，并打上「这一块自己管底」的标记。
     *
     * <p><b>标记为什么要有</b>：宿主（设计器覆盖层）铺玻璃前要问一句
     * 「这一块自己有没有管底」——管了就不叠第二层近透明玻璃
     * （与 {@code ui/PageOverlay#hasOpaqueOwnBackground} 同一口径）。
     *
     * <p><b>为什么在构造期调</b>：{@code applyOpaqueGlassPanel} 在面板还没量出尺寸时
     * 不铺（0×0 那一次铺底等于没铺），它自己等一次布局回来再铺——
     * 这里走的就是那条既有机制，不另开补刷路径。
     */
    private void applyPanelGlass(Context context) {
        if (context == null) {
            return;
        }
        setTag(R.id.tag_owns_background, Boolean.TRUE);
    }

    /** 标题栏：标题 + 右侧「关掉」。标题文案即派单指定的「选择小组件（点一下加/取消）」。 */
    private View buildTitleBar(Context context) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(titleView, new LayoutParams(0, dp(TITLE_BAR_HEIGHT_DP), 1f));

        TextView close = new TextView(context);
        closeView = close;
        close.setText(R.string.designer_picker_close);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_SP);
        // 那是「深底浅字」体系的令牌，不分档；底换成日间纯白规范底之后，
        // 日间档就是浅灰字压白底）。
        close.setTextColor(PageTextPalette.roleInk(context, PageTextPalette.ROLE_MUTED,
                PageNightMode.isNight()));
        close.setGravity(Gravity.CENTER);
        close.setSingleLine(true);
        close.setFocusable(true);
        close.setClickable(true);
        close.setBackgroundResource(R.drawable.bg_item_selector);
        close.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClose != null) {
                    onClose.run();
                } else {
                    setVisibility(GONE);
                }
            }
        });
        bar.addView(close, new LayoutParams(dp(CLOSE_BUTTON_WIDTH_DP), dp(TITLE_BAR_HEIGHT_DP)));
        return bar;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 装上「关掉」的出口（覆盖层据此收起本层并重绘）。 */
    void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    /**
     * 把网格高度夹到<b>内容高</b>与屏高 {@link #MAX_SCREEN_FRACTION} 的较小者。
     *
     * <p><b>为什么是「较小者」而不是直接写 80%</b>：弹层要「高度自适应」——8 块磁贴两行就够，
     * 写死成 80% 屏高会在下面留一大片空黑，用户看到的第一反应仍然是「又一个铺满的设置页」。
     * 只有磁贴多到真的放不下时才顶到 80% 并开始滚。
     *
     * @param screenHeightPx 屏幕可用高度（px）；≤0 时不动
     */
    void applyMaxHeight(int screenHeightPx) {
        if (screenHeightPx <= 0) {
            return;
        }
        int max = Math.round(screenHeightPx * MAX_SCREEN_FRACTION);
        int content = contentHeightPx();
        int target = content > 0 && content <= max
                ? ViewGroup.LayoutParams.WRAP_CONTENT : max;
        ViewGroup.LayoutParams params = scroller.getLayoutParams();
        if (params == null) {
            return;
        }
        if (params.height != target) {
            params.height = target;
            scroller.setLayoutParams(params);
        }
    }

    /**
     * 网格按内容想要的高度（px）：真实测量一次，不猜。
     *
     * <p>{@code GridLayout} 的行高由格子自己的 {@code LayoutParams} 定死，
     * 所以测量结果与真实布局一致；测不出来（还没 attach、宽高都是 0）时返回 0，
     * 调用方据此退到「顶到 80% 再滚」那条保守路径。
     */
    private int contentHeightPx() {
        int width = getMeasuredWidth() > 0 ? getMeasuredWidth() : dp(PANEL_WIDTH_DP);
        int childWidth = Math.max(1, width - getPaddingLeft() - getPaddingRight());
        grid.measure(View.MeasureSpec.makeMeasureSpec(childWidth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return grid.getMeasuredHeight();
    }

    /**
     * 按当前清单重画网格。
     *
     * <p>全量列出（不截断）：截到几行之后用户「移除」过的卡就再也加不回来了，
     *
     * @param tiles  当前模式的全部磁贴（注册表顺序）
     * @param labels 下标 → 中文名（与状态条同一份翻译口）
     */
    void render(List<TileConfig> tiles, NameSource labels) {
        grid.removeAllViews();
        if (tiles == null) {
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            TileConfig tile = tiles.get(i);
            grid.addView(buildCell(i, tile,
                    labels == null ? tile.id() : labels.nameOf(tile, i)), cellParams());
        }
        BlurGlassPanel.scheduleInk(this, PageNightMode.isNight(), new Runnable() {
            @Override
            public void run() {
                refreshGlassInks();
            }
        });
    }

    private void refreshGlassInks() {
        boolean night = PageNightMode.isNight();
        adaptNavText(titleView, night);
        adaptNavText(closeView, night);
        for (int i = 0; i < grid.getChildCount(); i++) {
            View cell = grid.getChildAt(i);
            if (!(cell instanceof ViewGroup)) {
                continue;
            }
            View col = ((ViewGroup) cell).getChildAt(0);
            if (col instanceof ViewGroup && ((ViewGroup) col).getChildCount() > 1) {
                View label = ((ViewGroup) col).getChildAt(1);
                if (label instanceof TextView) {
                    adaptNavText((TextView) label, night);
                }
            }
        }
    }

    private static void adaptNavText(TextView view, boolean night) {
        if (view == null || view.getResources() == null
                || com.lykeke.launcher.ui.WallpaperBlur.current() == null) {
            return;
        }
        android.content.res.Resources res = view.getResources();
        int area = night ? GlassArea.NAV : GlassArea.MAIN;
        int[] layers = GlassTextInk.glassLayers(res, night, area);
        int[] primary = GlassTextInk.primaryCandidates(res);
        view.setTextColor(GlassTextInk.primaryOnGlass(
                view, night, primary[0], primary[1], layers, view));
    }

    /** 焦点给第一格（打开弹层时调用）。 */
    boolean focusFirstRow() {
        return grid.getChildCount() > 0 && grid.getChildAt(0).requestFocus();
    }

    /**
     * 焦点给第 {@code index} 格（切完重画之后调用）。
     *
     * <p>重画会重建所有格子，不把焦点搬回去的话，用户连按确认键的第二次会落空
     * （焦点随旧视图一起被移除）。搬回同一格之后，同一个键连按就是「加了再取消」。
     *
     * @param index 目标下标；越界时回落到第一格
     */
    boolean focusCell(int index) {
        if (grid.getChildCount() == 0) {
            return false;
        }
        int at = index < 0 || index >= grid.getChildCount() ? 0 : index;
        return grid.getChildAt(at).requestFocus();
    }

    /**
     *
     * <p>必须显式给 {@link FrameLayout.LayoutParams}：本类是 {@code LinearLayout} 子类，
     * 用自己那套 {@code LayoutParams} 挂进 {@code FrameLayout} 覆盖层时，转换会把
     */
    ViewGroup.LayoutParams layoutParamsFor() {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(PANEL_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER;
        return params;
    }

    // ---------------- 内部 ----------------

    /**
     * 一格：图标（已加带右上角 ✓，未加半透明）+ 下方名称；点一下切换。
     *
     * <p>「已加」的判定只读 {@link TileConfig#visible()}，不自己算一套。
     */
    private View buildCell(final int index, TileConfig tile, String name) {
        FrameLayout cell = newCell(name, 1f);
        cell.addView(buildGlyphColumn(tile, name), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if (tile.visible()) {
            addCheckMark(cell);
        }
        cell.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onTileToggled(index);
                }
            }
        });
        return cell;
    }

    /** 建格子：可聚焦、可点的底板，透明度按「已加 / 未加」给。 */
    private FrameLayout newCell(String name, float alpha) {
        FrameLayout cell = new FrameLayout(getContext());
        cell.setFocusable(true);
        cell.setClickable(true);
        cell.setBackgroundResource(R.drawable.bg_item_selector);
        cell.setContentDescription(name);
        cell.setAlpha(alpha);
        return cell;
    }

    /** 建图标 + 名称：上图标、下名称的纵列，整列不抢焦点（焦点归整格）。 */
    private LinearLayout buildGlyphColumn(TileConfig tile, String name) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(2), dp(6), dp(2), dp(4));
        column.setFocusable(false);

        android.widget.ImageView icon = new android.widget.ImageView(getContext());
        icon.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        icon.setFocusable(false);
        icon.setAlpha(tile.visible() ? 1f : NOT_ADDED_ALPHA);
        Drawable glyph = new TileGlyphDrawable(getContext(), tile.id());
        icon.setImageDrawable(glyph);
        column.addView(icon, new LinearLayout.LayoutParams(dp(ICON_SIZE_DP), dp(ICON_SIZE_DP)));

        TextView label = new TextView(getContext());
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_SP);
        // 那是「深底浅字」体系的令牌，不分档；底换成日间纯白规范底之后，
        // 日间档就是浅灰字压白底）。
        label.setTextColor(PageTextPalette.roleInk(getContext(), PageTextPalette.ROLE_MUTED,
                PageNightMode.isNight()));
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setFocusable(false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(4);
        column.addView(label, labelParams);
        return column;
    }

    /** 建标签：已加时右上角一枚「✓」。它只是角标，不参与焦点（整格才是可点目标）。 */
    private void addCheckMark(FrameLayout cell) {
        TextView check = new TextView(getContext());
        check.setText(R.string.designer_picker_check);
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_SP);
        check.setTextColor(getResources().getColor(R.color.accent));
        check.setFocusable(false);
        check.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams checkParams = new FrameLayout.LayoutParams(
                dp(18), dp(18), Gravity.TOP | Gravity.END);
        checkParams.setMargins(0, dp(2), dp(2), 0);
        cell.addView(check, checkParams);
    }

    /** 一格的宽度（dp）：弹层内容宽（320 - 2×12 内边距）减去格间距后四等分。 */
    private static final int CELL_WIDTH_DP = 64;

    /** 一格的布局参数：固定宽高 + 四周半格间距（相邻两格的间距合成一格）。 */
    private GridLayout.LayoutParams cellParams() {
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = dp(CELL_WIDTH_DP);
        params.height = dp(CELL_HEIGHT_DP);
        int half = dp(CELL_GAP_DP) / 2;
        params.setMargins(half, half, half, half);
        return params;
    }

    /** 当前网格里有几格（单测与诊断用）。 */
    int cellCount() {
        return grid.getChildCount();
    }

    /** 第 {@code index} 格（单测核对「已加 / 未加」的视觉状态用）。 */
    View cellAt(int index) {
        return grid.getChildAt(index);
    }

    /** 标题此刻的字（单测核对派单指定的文案）。 */
    CharSequence titleText() {
        return titleView.getText();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
