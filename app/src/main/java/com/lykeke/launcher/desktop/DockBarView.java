package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.CardGlassSpecular;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassSpecularDrawable;
import com.lykeke.launcher.climate.ClimateState;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.climate.IHvacController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * Dock 栏容器（ui 层）：「一格一值」的一行，共 8 格。
 *
 * <p><b>格子清单</b>（一份 = {@code R.dimen.dock_cell_width}）：
 * <pre>
 *   快捷 ×3      360 / 主页 / 应用抽屉             1 份
 *   应用槽 ×2    底栏清单的前 2 个应用              1 份
 *   空调组合 ×2  主驾温度 / 风量（显示数值）         2 份
 *   媒体宽格 ×1  封面 + 歌名                       吃剩余
 * </pre>
 * 固定项合计 9 份，媒体宽格拿走剩下的全部——宽度不再是「谁挤谁」，而是「有几格、每格几份」。
 * 排布算法本体在自写的 {@link DockRowLayout}（一格吃剩余 + 固定项等比收缩），
 * 本类只负责装格子、灌数据、转按键。
 *
 * <p><b>职责边界</b>：只做「装配 + 解释按键 + 把媒体 / 空调数据交给展示格」，
 * 不落盘、不读存储、不判系统版本。空调格只读快照；写入口统一走 {@code IHvacController}（空调条与整屏面板同一批写方法）。
 *
 * <p><b>无触摸屏</b>：快捷格与应用格按创建顺序即焦点遍历顺序；重排模式下左右键换位、
 * 上下键换类型、确认键保存、返回键取消（返回键路由在宿主），键在 {@link #dispatchKeyEvent} 统一截住。
 * 媒体宽格只读展示，不参与焦点遍历。
 *
 * <p><b>空表合法</b>：应用槽位清单为空时那两格整段 {@code GONE}，省下的宽度自动回到媒体宽格，
 * 不留空白格、不留看不见的焦点落点。
 */
public class DockBarView extends DockRowLayout {

    /** 快捷按钮动作回调，由宿主实现（360 / 回家 / 应用的实际动作）。 */
    public interface OnQuickAction {
        /** @param action {@link INavBarController#ACTION_360} 等动作 token */
        void onQuickAction(String action);
    }

    /** 重排模式开关变化回调，供宿主提示用户（进入 / 保存各提示一次）。 */
    public interface OnReorderModeChanged {

        /** @param reorder true 进入重排模式；false 退出（确认或取消） */
        void onReorderModeChanged(boolean reorder);
    }

    /** 应用槽位点击 / 确认键回调。 */
    public interface OnAppSlotActivate {

        /**
         * @param item    被激活的槽位应用
         * @param present 该应用是否还装着；false 时宿主应提示「应用未安装」并给移除入口
         */
        void onAppSlotActivate(AppItem item, boolean present);
    }

    /** 应用槽位格数：一格一份宽，横向只排得下 2 格。 */
    static final int APP_CELLS = 2;

    private final DockQuickSlotRow quickRow;
    /** 应用槽位段：前 {@value #APP_CELLS} 个 dock 应用。 */
    private DockAppSlotRow appRow;
    private final DockClimateCell tempCell;
    private final DockClimateCell fanCell;
    private final DockMediaInfo mediaInfo;

    private INavBarController controller;
    private OnQuickAction listener;
    private OnReorderModeChanged reorderListener;
    /** 应用槽位点击回调，由宿主决定拉起 / 提示未安装。 */
    private OnAppSlotActivate appSlotListener;

    /**
     *
     * <p>为 null 表示还没切到 SmartBar 外观（仍是旧底栏）。
     */
    private android.graphics.drawable.LayerDrawable smartBarShape;

    /**
     * 胶囊底里的<b>液态玻璃三层</b>（边缘折射 + 高光 + 厚度）。
     *
     * 卡片那边有这三层（{@link com.lykeke.launcher.ui.GlassSpecularDrawable}），
     * Dock 这边原先只有 fill + 发丝边——于是屏幕上是「有折射的卡」与「没折射的条」，
     * 观感是两种材质。这一层把两者收成同一种。
     */
    private GlassSpecularDrawable smartBarSpecular;

    private com.lykeke.launcher.ui.EdgeStrokeDrawable smartBarEdge;

    /**
     *
     * {@code smartBarShape.getDrawable(0)} 拿填充层——那在**没有折射层**时成立，
     * 但桌面一旦有了真位移折射，第 0 层变成**模糊底 {@code smartBarBackdrop}**，
     * 填充层退到第 2 层。于是 {@code getDrawable(0)} 拿到的是模糊底（不是
     * {@code GradientDrawable}），{@code setCornerRadius} 一次都没跑过，
     * 填充层停在构造时的 0 圆角——**屏幕上是方角矩形**，只有发丝边是圆的。
     */
    private GradientDrawable smartBarFill;

    /**
     *
     * <p>它构造时同样按 {@code capsuleRadius()} 算，那时高度还是 0，圆角是 0；
     * 不同步的话，折角会与胶囊底对不上，右端看起来仍是直角。
     */
    private com.lykeke.launcher.ui.GlassRefractionDrawable smartBarRefraction;

    /**
     *
     * <p>为 null 表示没有（视频 / 动态壁纸、还没解码，或宿主没推过来），
     */
    private android.graphics.drawable.Drawable smartBarBackdrop;

    /**
     *
     * <p>为 -1 表示「按默认档算」——由 {@link #applySmartBarBackground(int)} 填。
     */
    private int smartBarAlpha = -1;

    /** 重排界面态（是否吞方向键 / 是否高亮）；数据态以控制器为准。 */
    private boolean reorderUi;

    public DockBarView(Context context) {
        this(context, null);
    }

    public DockBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        quickRow = new DockQuickSlotRow(context);
        quickRow.setOnActivate(this::onButtonActivate);
        quickRow.setOnChanged(this::setSelectedSlot);
        // 触摸拖拽抬手即确认退出重排（触摸用户没有确认键），取消则整段回滚
        quickRow.setOnDragExit(() -> endReorder(true), () -> endReorder(false));
        appRow = new DockAppSlotRow(getContext(), null);
        tempCell = new DockClimateCell(context, DockClimateCell.KIND_TEMP_DRIVER);
        fanCell = new DockClimateCell(context, DockClimateCell.KIND_FAN);
        mediaInfo = new DockMediaInfo(context);
        assemble();
    }

    /**
     * 装出 8 格。
     *
     * <p>宽度全部走 {@link DockRowLayout.Lp}：快捷格 / 应用格各一份，组合格两份，
     * 媒体宽格权重 1（唯一吃剩余的那一格）。顺序即焦点遍历顺序。
     *
     * <p>应用段初始宽为 0（没绑清单时本来就没格），绑上之后由 {@link #refreshWidths()} 按
     */
    private void assemble() {
        removeAllViews();
        addFixed(quickRow, quickCells());
        addView(appRow, new Lp(0, 0, 0f));
        addView(tempCell, new Lp(comboWidth(), 0, 0f));
        addView(fanCell, new Lp(comboWidth(), 0, 0f));
        // 媒体宽格：唯一权重 > 0 的子项，拿走全部剩余宽度；下限一格，绝不缩没
        addView(mediaInfo, new Lp(0, cellWidth(), 1f));
    }


    /**
     *
     * <p><b>SmartBar 是什么</b>：柔和玻璃 的 Dock 不是一条贴底的黑条，
     * 而是<b>一颗悬浮的胶囊</b>——底是<b>近透明</b>的（fill alpha ≤ 10%，
     * 用户口径「透明底或者透明度非常低」），边是 1dp 发丝线，
     * 里面的图标比原底栏大一档。
     *
     * <p><b>为什么底与卡片共用一档</b>：全站只有一种表面质感
     * （界面规范.md §7「质感分层」）。Dock 用另一套底会立刻看出是两套设计。
     *
     * 并把图标 / 文字色一起刷掉——Dock 全链路此前<b>没有日夜档</b>，
     * 于是夜间档下 Dock 仍是白字压白底。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        applySmartBarNight(SoftGlassScheme.night(mode));
        applySmartBarBackground(mode);
        // 「按档定字色」不再够，字必须跟着**实测面亮度**走（同卡片那条链）。详见 refreshInk()。
        refreshInk();
    }

    /**
     * SmartBar 底：近透明胶囊（fill + 发丝边），圆角 = 实际高度的一半。
     *
     * <p><b>为什么在代码里造而不是用 drawable</b>：Dock 高度有三档
     * （紧凑 / 标准 / 宽松，用户可调），胶囊圆角必须跟着实际高度走。
     * drawable 里的圆角是写死的，三档里有一档就会变成「切角胶囊」而不是胶囊。
     *
     *
     * @param mode 日夜档（未判定按日间）
     */
    private void applySmartBarBackground(int mode) {
        Resources res = getResources();
        // 共用同一支 `sg_card_glass_*`（0x1A / 10%），于是 Dock 看着跟卡片一样「平」，
        // 「主区 / 导航 / 顶栏 / 底栏各一档」的区域化质感做不出来。现在 Dock 的底与
        // 边各取 DOCK 区那一档（0x40 / 0x3A），**比任何一张卡片都沉**——这不是审美偏好，是可
        // 断言的硬要求：`仓库校验闸门` 与 `ui/GlassAreaTest` 都守着它。
        // 下面那道钳**必须按区**：用卡片那档的钳（≤51）会把 0x40 压回 0x33，Dock 于是又变平。
        int fill = com.lykeke.launcher.ui.GlassArea.fillOf(res, com.lykeke.launcher.ui.GlassArea.DOCK, mode);
        int edge = CardGlassBackdrop.adaptiveEdgeColor(
                res, mode != 0, com.lykeke.launcher.ui.GlassArea.DOCK, smartBarBackdrop);
        int sheen = com.lykeke.launcher.ui.GlassArea.sheenColor(res, mode);
        int edgeWidth = Math.round(res.getDimension(R.dimen.glass_edge_width));
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        // （`GlassArea.maxFillAlpha`）。两条钳都保留：Dock 那条保证它不会厚过「一条实色带」
        shape.setColor(CardGlassBackdrop.withAlpha(fill,
                CardGlassSpecular.clampFillForArea(smartBarAlphaOf(mode),
                        com.lykeke.launcher.ui.GlassArea.DOCK)));
        // 一圈同色描边在夜间档只有 1.07:1（门槛 1.5:1），整圈加亮又是「白带」。
        //
        // 边要读作「玻璃的边」，就得让**折射带压着它**；叠在最上面时
        //
        // 会把绘制矩形内缩半个线宽——边界那一列画的是「半填充 + 半描边」。
        // 「满填充」，**变亮** → 边/内对比掉（G2 日间 1.75 → 1.28）。
        // 这里给填充层补一支**透明描边**，把那半像素内缩原样找回来
        // （AOSP 判的是「有没有描边画笔」，与描边什么颜色无关），
        shape.setStroke(edgeWidth, 0x00000000);
        // 构造时视图还没量出高度，`capsuleRadius()` 算出来是 0，不同步就画成方角。
        smartBarEdge = (com.lykeke.launcher.ui.EdgeStrokeDrawable)
                CardGlassBackdrop.directionalEdge(edge, capsuleRadius(), edgeWidth,
                        com.lykeke.launcher.ui.GlassArea.DOCK);
        android.graphics.drawable.Drawable dockEdge = smartBarEdge;
        GlassSpecularDrawable specular =
                new GlassSpecularDrawable(0f, edge, sheen, edgeWidth, 1);
        specular.setCapsule(true);
        smartBarSpecular = specular;
        // 由宿主经 applySmartBarBackdrop 推过来；没有它时这一层返回 null，
        android.graphics.drawable.Drawable refraction =
                CardGlassBackdrop.refraction(capsuleRadius(), smartBarBackdrop);
        smartBarRefraction = refraction instanceof com.lykeke.launcher.ui.GlassRefractionDrawable
                ? (com.lykeke.launcher.ui.GlassRefractionDrawable) refraction
                : null;
        smartBarFill = shape;
        if (refraction != null) {
            smartBarShape = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{
                            smartBarBackdrop, refraction, shape, dockEdge, specular});
        } else {
            smartBarShape = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{shape, dockEdge, specular});
        }
        applySmartBarRadius();
        setBackground(smartBarShape);
    }

    /**
     * 胶囊形态的圆角半径（px）：恒为实际高度的一半。
     *
     * <p>Dock 高度有三档（紧凑 / 标准 / 宽松），圆角必须跟着实际高度走；
     * 真折射那一层也要用同一个值，否则它的折角会与胶囊底对不上。
     *
     * @return 高度 ÷ 2
     */
    private float capsuleRadius() {
        int height = getHeight() > 0 ? getHeight() : dockHeightPx();
        return height / 2f;
    }

    /**
     *
     * <p><b>为什么 Dock 自己不去裁这块底</b>：Dock 在窗口里的位置只有宿主知道
     * （它可能贴在 {@code Activity} 底部，也可能是独立浮层窗口），
     * 坐标换算与「只有一张模糊位图」的约束都在宿主那边。
     *
     * @param backdrop Dock 压着的那块模糊壁纸；null 表示没有（退回渐变模拟）
     */
    void applySmartBarBackdrop(android.graphics.drawable.Drawable backdrop) {
        if (smartBarBackdrop == backdrop) {
            return;
        }
        smartBarBackdrop = backdrop;
        if (smartBarShape != null) {
            applySmartBarBackground(smartBarNight ? 1 : 0);
        }
    }

    /**
     *
     * <p><b>为什么 Dock 也要按档算</b>：Dock 胶囊是<b>整条屏宽</b>的一根，
     * 它压着壁纸的一整条——日间档下它若还是 10% 白，
     * 深色照片壁纸上整条 Dock 就是一道<b>深灰带</b>，
     * 里面的「未播放」实测只有 <b>1.37:1</b>（等于看不见），
     * 与「日间档必须是浅色界面」直接冲突。
     *
     * Dock 只算「档定亮度目标」，卡片算「档定亮度目标 ∨ 照片压纹下限」。
     * 两条曲线在花壁纸上分叉，屏幕上就是两种玻璃。
     * 现在这个值<b>由卡片侧算好后原样推过来</b>（见 {@link #applyBackdropAlpha(int)}），
     * 本方法只在「还没接到采样」时给纯色壁纸那一档兜底。
     *
     * @param mode 日夜档
     * @return 胶囊底 alpha（0~255）
     */
    private int smartBarAlphaOf(int mode) {
        if (smartBarAlpha >= 0) {
            return smartBarAlpha;
        }
        return CardBackdropOpacity.ALPHA_PLAIN;
    }

    /**
     *
     * <p>由 {@code desktop/CardBackdropHost} 在算完卡片 alpha 后<b>原样</b>推过来。
     *
     * 只算「档定亮度目标」（{@link DayNightSurface#dayAlphaFor} / {@link DayNightSurface#nightAlphaFor}），
     * 而桌面卡片走的是「亮度目标 <b>∨</b> 照片压纹下限」
     * （{@link CardBackdropOpacity#adaptiveAlphaFor}）。
     * 两条曲线在<b>花壁纸</b>上必然分叉：照片压纹下限是 51%，Dock 那条没有这一项——
     * 于是同一张壁纸上 Dock 薄、卡片厚，屏幕上是<b>两种玻璃</b>。
     *
     * <p><b>为什么是「传同一个值」而不是「Dock 再算一遍」</b>：再算一遍就是两份算法，
     * 早晚又会分叉。**由一处算出、双方共用同一个数**，是「同一种玻璃」的唯一保证。
     *
     * <p><b>本轮只改取值来源，不改 Dock 的任何外观参数</b>（圆角 / 边宽 / 无投影 / 无 sheen）——
     * <b>基准是 Dock，不许把 Dock 改成向卡片看齐</b>；改的是「Dock 与卡片用同一个数」。
     *
     * Dock 上「未播放」等黑字实测只有 <b>4.41:1</b>，低于 4.5:1 正文门槛
     * 壁纸<b>偏暗的底部</b>，同样 alpha 在 Dock 上就不够亮。
     * 因此这里给一个<b>可读性下限</b>：不低于 {@link #SMART_BAR_ALPHA_FLOOR}——
     * 这是「同一种玻璃」与「Dock 自己读得清」之间的最小让步，且下限只抬高、不压低。
     *
     * @param alpha 胶囊底不透明度（0~255）
     */
    void applyBackdropAlpha(int alpha) {
        int clamped = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        int next = Math.max(clamped, SMART_BAR_ALPHA_FLOOR);
        if (next == smartBarAlpha) {
            return;
        }
        smartBarAlpha = next;
        if (smartBarShape != null) {
            applySmartBarBackground(smartBarNight ? 1 : 0);
        }
        // 按实测面亮度挑的墨色（InkOnBackdrop 那条链）必须重算一遍。
        refreshInk();
    }

    /**
     *
     * <p>{@code 0x52} = 82 = <b>32%</b>。低于它时，Dock 那条带压在偏暗的底部壁纸上，
     * 黑字对比度会掉到 4.5:1 以下（实测 4.41:1 @ 卡片同款 alpha）。
     * 32% 实测可把「未播放」抬到 4.9:1 以上。
     */
    private static final int SMART_BAR_ALPHA_FLOOR = 0x52;

    /** 胶囊底当前是夜间档（重算底时要按同一支白 / 黑取色）。 */
    private boolean smartBarNight;

    /**
     * 记住胶囊底当前那一档——重算底厚时要用同一支色（白底 / 黑底）。
     *
     * @param night true 表示夜间档
     */
    void applySmartBarNight(boolean night) {
        smartBarNight = night;
    }

    /**
     * 胶囊圆角 = 当前实际高度的一半；高度还没量出来时按 dimens 那档算。
     *
     * <p>高度会变（用户换 Dock 高度档），所以圆角跟着 {@link #applyDockHeight()} 一起重算。
     *
     * 圆角要设在<b>最里面那层 fill</b> 上——第 0 层是 {@code GradientDrawable}。
     */
    private void applySmartBarRadius() {
        if (smartBarShape == null) {
            return;
        }
        int height = getHeight() > 0 ? getHeight() : dockHeightPx();
        float radius = height / 2f;
        // 按层号取的那一版在有折射层时会拿到模糊底，填充层永远停在 0 圆角（方角）。
        if (smartBarFill != null) {
            smartBarFill.setCornerRadius(radius);
        }
        // `capsuleRadius()` 那时是 0——不同步就画成**方角**，整条胶囊看上去「方了」。
        if (smartBarEdge != null) {
            smartBarEdge.setRadius(radius);
        }
        if (smartBarRefraction != null) {
            smartBarRefraction.setRadius(radius);
        }
    }

    /**
     * 快捷段占几格宽。
     *
     * 否则加的第 4、5 格没有宽度可分（会被压成 0 宽、看不见）。没有控制器时按兜底 3 格。
     */
    private int quickCells() {
        return controller == null
                ? DockQuickSlotRow.MAX_CELLS : controller.slotCount();
    }

    /**
     *
     * <p><b>为什么不再固定 {@link #APP_CELLS}</b>：未安装的应用整格隐藏之后，
     * 剩下的格要自动收拢。若这里仍按 2 格给宽，隐藏掉两格就会在 Dock 中间留一块空白，
     * 媒体宽格也拿不到省下来的宽度——正是派单 §2.2 要防的。
     *
     * @return 可见格数（0 ~ {@link #APP_CELLS}）
     */
    private int appCells() {
        return appRow == null ? 0 : appRow.visibleCells();
    }

    /**
     * 按当前槽位数量与应用段可见格数重排宽度（槽位增删 / 装应用后由宿主调用）。
     *
     * <p>只重装 {@link DockQuickSlotRow} 与应用段那两份 {@link Lp}，不重建任何子视图——
     */
    public void refreshWidths() {
        ViewGroup.LayoutParams quickParams = quickRow.getLayoutParams();
        int wantedQuick = cellWidth() * quickCells();
        if (!(quickParams instanceof Lp) || ((Lp) quickParams).baseWidth != wantedQuick) {
            quickRow.setLayoutParams(new Lp(wantedQuick, 0, 0f));
        }
        applyAppWidth();
        requestLayout();
    }

    /**
     * 应用段宽度 = 一格宽 × 可见格数；可见格数为 0 时整段不占宽。
     *
     * <p>没有可显示的应用时 Dock 只剩「快捷槽 + 空调 + 媒体」，
     * 省下的宽度按 {@link DockRowLayout} 的规则回到媒体宽格，不留空壳（派单 §3 第 5 条）。
     */
    private void applyAppWidth() {
        if (appRow == null) {
            return;
        }
        int wanted = DockAppSlotLayout.rowWidthPx(cellWidth(), appCells(), APP_CELLS);
        ViewGroup.LayoutParams params = appRow.getLayoutParams();
        if (!(params instanceof Lp) || ((Lp) params).baseWidth != wanted) {
            appRow.setLayoutParams(new Lp(wanted, 0, 0f));
        }
    }

    /**
     * 按当前高度档取 Dock 高度（px）。
     *
     * 分别给（{@code nav_bar_height} / {@code nav_bar_height_compact} / {@code nav_bar_height_roomy}），
     * 本方法只负责「按档取哪一条」，不在这里写死任何 dp。
     *
     * @return 该档的高度像素值；无资源时退回 {@code nav_bar_height}
     */
    public int dockHeightPx() {
        int tier = controller instanceof NavBarController
                ? ((NavBarController) controller).heightTier() : DockLayoutSettings.DEFAULT_HEIGHT;
        int resId = tier == DockLayoutSettings.HEIGHT_COMPACT
                ? R.dimen.nav_bar_height_compact
                : (tier == DockLayoutSettings.HEIGHT_ROOMY
                        ? R.dimen.nav_bar_height_roomy : R.dimen.nav_bar_height);
        return Math.round(getResources().getDimension(resId));
    }

    /**
     * 把 Dock 高度按当前档位落实到自己的布局参数上（宿主在换档后调用）。
     *
     * <p>只改高度，不改别的位置参数；父容器是 {@code Activity} 的 XML 布局，
     * 高度由这里覆盖是唯一可行路径（XML 里的 {@code @dimen/nav_bar_height} 是出厂档）。
     */
    public void applyDockHeight() {
        ViewGroup.LayoutParams params = getLayoutParams();
        int height = dockHeightPx();
        if (params != null && params.height != height) {
            params.height = height;
            setLayoutParams(params);
        }
        applySmartBarRadius();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applySmartBarRadius();
    }

    /** 一格宽（px）：读 {@code dock_cell_width}，按屏幕档位自动取值。 */
    private int cellWidth() {
        return Math.round(getResources().getDimension(R.dimen.dock_cell_width));
    }

    /** 组合格宽（px）：读 {@code dock_cell_combo_width}，恒为一格的两倍。 */
    private int comboWidth() {
        return Math.round(getResources().getDimension(R.dimen.dock_cell_combo_width));
    }

    /**
     * 「几格一份宽」的固定宽容器：基础宽 = 格数 × 一格宽。
     *
     * @param child 目标子项
     * @param cells 占几格
     */
    private void addFixed(View child, int cells) {
        addView(child, new Lp(cellWidth() * cells, 0, 0f));
    }

    // ---------------- 快捷槽位段 ----------------

    /**
     * 绑定槽位控制器并渲染。可重复调用，同类型槽位视图复用不重建。
     *
     * @param controller 槽位数据来源，为 null 时清空
     */
    public void setQuickActions(INavBarController controller) {
        this.controller = controller;
        quickRow.bind(controller);
        refreshWidths();
        applyDockHeight();
    }

    public void setOnQuickAction(OnQuickAction l) {
        this.listener = l;
    }

    /** 重排模式开关回调；只在模式真正翻转时触发一次。 */
    public void setOnReorderModeChanged(OnReorderModeChanged l) {
        this.reorderListener = l;
    }

    /** 控制器里的槽位总数；控制器缺失时为 0。 */
    public int slotCount() {
        return controller == null ? 0 : controller.slotCount();
    }

    /**
     *
     * <p>给 Dock 编辑层当「槽位视图容器」用：它按 {@link TileTag} 上的槽位 token 在自己的
     * 子视图里找几何。取的是行而不是整个 Dock 栏——槽位只在这一行里，按整栏找会把空调格、
     * 媒体宽格也扫一遍，白白多一层遍历。
     *
     * @return 快捷行视图，恒不为 null
     */
    public DockQuickSlotRow quickSlotRow() {
        return quickRow;
    }

    /** 当前选中槽位下标；非重排模式返回 -1。 */
    public int selectedSlot() {
        return quickRow.selectedIndex();
    }

    /**
     * 重排界面态开关：槽位据此高亮并让出方向键。只改界面，不动数据；数据态入口是
     * {@link #beginReorder()} / {@link #endReorder(boolean)}。状态真正翻转时提示宿主。
     */
    public void setReorderMode(boolean reorder) {
        if (reorderUi == reorder) {
            return;
        }
        reorderUi = reorder;
        quickRow.setReorderUi(reorder, selectedSlot());
        if (reorderListener != null) {
            reorderListener.onReorderModeChanged(reorder);
        }
    }

    /**
     * 把当前曲目推给歌词槽与媒体槽；没有这类槽时静默忽略（曲目会记住，槽位建出来时补绑）。
     *
     * @param nowPlaying 当前播放信息，可为 null
     */
    public void bindTrack(NowPlaying nowPlaying) {
        quickRow.bindTrack(nowPlaying);
    }

    // ---------------- 应用槽位段 ----------------

    /**
     * 绑定应用槽位数据来源并渲染。可重复调用：先摘掉上一次的整段再挂新的，避免重复回调；
     * 传入 null 时该段保持 {@code GONE}。
     *
     * 段宽必须按可见格数给（{@link #refreshWidths()}），否则隐藏掉两格会在 Dock 中间留白。
     *
     * @param slots 应用槽位数据来源，可为 null
     */
    public void bindAppSlots(IDockAppSlots slots) {
        int index = indexOfChild(appRow);
        appRow.release();
        removeView(appRow);
        appRow = new DockAppSlotRow(getContext(), slots);
        appRow.setOnAppSlotActivate(this::onAppSlotActivated);
        // 可见格数一变就重算本段宽度：装 / 卸应用后 Dock 自动收拢或撑开
        appRow.setOnVisibleCountChanged(this::refreshWidths);
        // 同一视图只能有一份 LayoutParams：插入时参数必须与构造函数里同口径，
        // 否则后插入的 appRow 会带着默认参数挤掉别的格
        addView(appRow, Math.max(0, index), new Lp(0, 0, 0f));
        refreshWidths();
    }

    /**
     *
     * <p>安装 / 卸载不会改配置清单，但会改「哪一格该上屏」，所以必须有一条不依赖
     * 清单变化事件的刷新入口。触发点见 {@link DockBarView} 的宿主接线：
     * 包变化广播、回到桌面、重排页返回。
     *
     * <p><b>幂等</b>：内容没变时应用段不重建视图、宽度也不算变化，
     * 连续切页不会闪（派单 §3 第 6 条）。
     */
    public void refreshAppSlots() {
        appRow.refresh();
        applyAppWidth();
    }

    /** 应用槽位点击 / 确认键回调；未设置时点击无动作（槽位仍可聚焦）。 */
    public void setOnAppSlotActivate(OnAppSlotActivate l) {
        appSlotListener = l;
        appRow.setOnAppSlotActivate(l);
    }

    /** 应用槽位激活：重排模式下先保存退出，其余透传宿主。 */
    private void onAppSlotActivated(AppItem item, boolean present) {
        if (isReordering()) {
            endReorder(true);
            return;
        }
        if (appSlotListener != null) {
            appSlotListener.onAppSlotActivate(item, present);
        }
    }

    // ---------------- 媒体 / 空调格 ----------------

    /**
     * 刷新媒体宽格。
     *
     * @param nowPlaying 当前播放信息，可为 null（显示「未播放」占位图标，不留空块）
     */
    public void bindMedia(NowPlaying nowPlaying) {
        mediaInfo.update(nowPlaying);
    }

    /**
     * 绑定两个空调组合格：只读快照，点格子打开既有空调面板。
     *
     * 各建一条取数路径迟早出现「组合格 22.5°、温度槽 22.0°」的分叉。
     *
     * @param model      空调状态机（只读），可为 null
     * @param controller 空调同步框架，只用于问能力分档；可为 null（整格压暗显示占位）
     */
    public void bindClimate(IClimateModel model, IHvacController controller) {
        tempCell.bind(model, controller);
        fanCell.bind(model, controller);
        quickRow.bindClimateSource(model, controller);
    }

    /** 模型变更后刷新两个组合格与温度槽的数值；绑定后由宿主在状态变化时调用。 */
    public void refreshClimate() {
        tempCell.refresh();
        fanCell.refresh();
        quickRow.refreshClimate();
    }

    /**
     *
     * <p>由宿主注入它已有的 {@code openMusicPage}，本类不判断「有没有歌」——
     * 空曲库该给什么提示是音乐页自己的事，Dock 只负责把点击送过去。
     * 不接时格子仍可聚焦，按下去不做事（与 {@link #setOnAppSlotActivate} 同一口径）。
     *
     * @param listener 出口；null 表示不响应
     */
    public void setOnMediaActivate(DockMediaInfo.OnActivate listener) {
        mediaInfo.setActivateListener(listener);
    }

    /**
     * 组合格数值映射的公开入口，便于宿主按同一口径取文本。
     *
     * @param kind  {@link DockClimateCell#KIND_TEMP_DRIVER} / {@link DockClimateCell#KIND_FAN}
     * @param state 空调快照，可为 null
     */
    public static String climateText(int kind, ClimateState state) {
        return DockClimateCell.valueText(kind, state);
    }

    // ---------------- 重排模式 ----------------

    /** 进入重排模式：选中首个槽位并让方向键改为换位 / 换类型。 */
    public boolean beginReorder() {
        if (controller == null || controller.slotCount() <= 0) {
            return false;
        }
        controller.enterReorderMode();
        if (!controller.isReorderMode()) {
            return false;
        }
        setReorderMode(true);
        setSelectedSlot(0);
        return true;
    }

    /**
     * 退出重排模式。
     *
     * @param save true 确认并落盘；false 回滚到进入重排前的顺序与类型
     */
    public void endReorder(boolean save) {
        if (controller == null || !controller.isReorderMode()) {
            return;
        }
        controller.exitReorderMode(save);
        setSelectedSlot(-1);
        setReorderMode(false);
        quickRow.refresh();
    }

    /** 当前是否重排模式。 */
    public boolean isReordering() {
        return controller != null && controller.isReorderMode();
    }

    /**
     * 重排期间在分发到子视图之前截住方向键与确认键：焦点在槽位子视图上时，
     * {@code ViewGroup.dispatchKeyEvent} 不回调本容器的 {@code onKeyDown}，而重排语义归容器。
     *
     * 「上下键 = 换类型」不变，新增的增删走 {@code 菜单键 / 音量键}——这两个键在无触摸屏车机上
     * 也是实体键，且不占用方向键。具体：{@code MENU} 加一格、{@code DEL} 减一格。
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!isReordering() || event.getAction() != KeyEvent.ACTION_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return moveSelected(-1);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return moveSelected(1);
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return quickRow.cycleTypeAt(selectedSlot());
            case KeyEvent.KEYCODE_MENU:
                return addSlotByKey();
            case KeyEvent.KEYCODE_DEL:
                return removeSlotByKey();
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                endReorder(true);
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    /**
     * 重排模式下加一格（菜单键）。
     *
     * <p>加完把焦点留在原位；新格是「空位」，用户按上下键就能改成想要的类型。
     *
     * @return true 表示真的加了
     */
    private boolean addSlotByKey() {
        if (!(controller instanceof NavBarController)) {
            return false;
        }
        NavBarController nav = (NavBarController) controller;
        if (!nav.addSlot()) {
            return false;
        }
        refreshWidths();
        quickRow.refresh();
        setSelectedSlot(Math.min(selectedSlot(), quickRow.getChildCount() - 1));
        return true;
    }

    /**
     * 重排模式下减一格（删除键）。删的是末尾，语义见 {@code NavBarController#removeSlot()}。
     *
     * @return true 表示真的删了
     */
    private boolean removeSlotByKey() {
        if (!(controller instanceof NavBarController)) {
            return false;
        }
        NavBarController nav = (NavBarController) controller;
        if (!nav.removeSlot()) {
            return false;
        }
        refreshWidths();
        quickRow.refresh();
        setSelectedSlot(Math.min(selectedSlot(), quickRow.getChildCount() - 1));
        return true;
    }

    // ---------------- 内部 ----------------

    /** 动作槽被按下：重排模式由容器解释为保存，非重排模式透传动作。 */
    private void onButtonActivate(String action) {
        if (isReordering()) {
            endReorder(true);
            return;
        }
        if (listener != null) {
            listener.onQuickAction(action);
        }
    }

    /** 重排模式下与相邻快捷格换位；越界返回 false 交还系统。 */
    private boolean moveSelected(int direction) {
        int from = selectedSlot();
        if (controller == null || from < 0) {
            return false;
        }
        int target = from + direction;
        if (target < 0 || target >= quickRow.getChildCount()) {
            return false;
        }
        // 视图下标经快捷段翻回控制器槽位下标：隐藏的槽位不在这一行里，不能按下标硬算
        controller.moveSlot(quickRow.controllerIndexOf(from), quickRow.controllerIndexOf(target));
        quickRow.refresh();
        setSelectedSlot(target);
        return true;
    }

    /** 选中态下发给快捷段，同时把系统焦点移过去，方向键才有落点。 */
    private void setSelectedSlot(int index) {
        quickRow.setReorderUi(reorderUi, index);
    }

    /**
     *
     * 比卡片厚三档。底厚了，合成面就更亮（日间）/ 更暗（夜间），
     * <b>「按档定字色」在 Dock 上不再够</b>——字必须跟着<b>实测面亮度</b>走。
     *
     * <p><b>这与桌面卡片是同一条链</b>（{@code daynight/InkOnBackdrop}）：
     * 「底要真玻璃」与「字要读得清」各归各的判据，
     * 不用「把玻璃加厚到不透」去换可读性。
     * 弱文字够不着 3.0 时<b>升级到主文字那一档</b>（纯黑 / 纯白里更清楚的那个），
     * 与 {@code desktop/CardBackdropHost#applySecondaryFallback} 同一口径。
     *
     * <p><b>为什么单独一个方法</b>：字色的输入有两个——<b>档</b>（切日夜时变）
     * 与<b>底厚 / 壁纸</b>（换壁纸时变）。两处都会变，于是重挑这件事
     * 有两个触发点；写在一处、由两个触发点各调一次，
     * 才不会出现「换壁纸时忘了挑、切档时挑了」。
     *
     * <p>采不到实测（视频壁纸 / 位图还没解码完）时按档兜底，**绝不编一个数**。
     */
    private void refreshInk() {
        int mode = smartBarNight ? 1 : 0;
        int dark = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        int light = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        int mutedDark = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, 0);
        int mutedLight = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, 1);
        int inkPrimary = com.lykeke.launcher.ui.BackdropLuminance.inkOnGlass(
                this, smartBarNight, dark, light, com.lykeke.launcher.ui.GlassArea.DOCK);
        int inkMuted = com.lykeke.launcher.ui.BackdropLuminance.mutedInkOnGlass(
                this, smartBarNight, mutedDark, mutedLight, dark, light,
                com.lykeke.launcher.ui.GlassArea.DOCK);
        quickRow.setSoftGlassLook(inkPrimary, inkMuted, mode);
        appRow.setSoftGlassLook(inkPrimary, inkMuted, mode);
        tempCell.setSoftGlassLook(inkPrimary, inkMuted, mode);
        fanCell.setSoftGlassLook(inkPrimary, inkMuted, mode);
        mediaInfo.setSoftGlassLook(inkPrimary, inkMuted, mode);
    }
}
