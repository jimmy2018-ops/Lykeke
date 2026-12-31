package com.lykeke.launcher.desktop;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.BackdropLuminance;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.EmptyStateBackdrop;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面小卡行里的快捷方式段（ui 层，P1-2）。
 *
 * <p>横排最多 {@link IDesktopShortcuts#MAX_SHORTCUTS} 个 {@link DockAppSlotView}，
 * 排在迷你时钟之后、占小卡行的格子尺寸（{@code IDesignerController.SIZE_SMALL} 那一档）。
 * 单格渲染<b>复用</b> {@link DockAppSlotView}（图标 + 名称 + 焦点 + 未装灰），
 * 不写第二套格子。
 *
 * <p><b>职责边界</b>：本类不落盘、不读存储、不判系统版本；清单只读
 * {@link IDesktopShortcuts}，图标经 {@link AppIcons} 现取（取不到回落占位），
 * 点击交给宿主（拉起应用 / 提示未安装）。
 *
 * <p><b>不进设计器白名单</b>：设计器管的是 4 个固定磁贴 token，快捷方式是用户数据，
 * 混进白名单会让「磁贴 token」这个概念失真（派单 §2 第 7 条）。
 *
 * <p><b>空表合法</b>：清单为空时整段 {@code GONE}——出厂就是空的，不留空白格，
 * 焦点遍历也不会停在一格看不见的地方。
 *
 * <p><b>无触摸屏</b>：格子按清单顺序即焦点遍历顺序，方向键在格子间移动、确认键触发。
 *
 * <p><b>触摸拖拽</b>：与底栏应用槽位同一套（{@link SlotDragReorder}）——长按起拖、过中线实时换位、
 * 抬手调一次 {@link IDesktopShortcuts#saveShortcuts}。拖拽中途不落盘；取消按
 * {@link IDesktopShortcuts#getShortcuts()} 重画。按键路径一字未改。
 */
final class DesktopShortcutRow extends LinearLayout
        implements IDesktopShortcuts.Listener, AdaptiveGlassCard {

    private final SlotDragReorder drag;
    /** 拖拽期间的工作副本：只在内存里改，抬手才落盘。 */
    private final List<AppItem> work = new ArrayList<AppItem>();
    private IDesktopShortcuts shortcuts;
    private DockAppSlotView.OnActivate activate;
    private Runnable contentListener;

    /**
     *
     * <p><b>为什么需要它</b>：出厂时快捷方式清单是空的，原来整段直接 {@code GONE}——
     * 桌面上一格都不出现，也没有任何一句话说「这里可以放东西、怎么放」。
     * 现在空表时出一格真能按的入口：点了就是应用选择弹层（与菜单里「桌面快捷方式」同一条路）。
     *
     * <p><b>为什么懒建</b>：绝大多数时候清单不空，这一格永远用不上；
     * 有内容时它会被 {@link #render} 先摘掉，不占子视图下标，也不会被当成槽位绑上应用。
     */
    private LinearLayout addCell;

    /**
     *
     * <p>卡片那条自适应链（{@code desktop/CardBackdropHost}）每次采样都会把
     * 「你这块压着的模糊壁纸」推过来；本类登记在同一张表里，
     * 于是这一格的玻璃底和桌面卡片是<b>同一块玻璃</b>——底下那层糊过的壁纸也在。
     * 没有模糊位图（视频 / 动态壁纸 / 还没解码完）时为 null，此时只有玻璃着色。
     */
    private android.graphics.drawable.Drawable plateBase;

    /** 最近一次贴到这一格上的底不透明度（去重：值没变就不重建 drawable）。 */
    private int plateAlpha = -1;

    /** 「按这里添加」的出口，由宿主注入（null 时不出这一格，行为回到改前）。 */
    private Runnable addListener;
    /**
     *
     * <p>本行直接压在壁纸上、没有深色底，不能沿用 Dock 那套白 44%
     * （{@code dock_text_tertiary}）——白猫壁纸这类亮底上那行字就看不见。
     * 默认取日间档的深色字（与卡片主文字同色），宿主换夜档时调
     * {@link #setDayNightMode(int)} 换成亮色字。
     */
    private int labelColor = NO_LABEL_COLOR;

    /**
     * 当前日夜档（{@link DayNightHelper#MODE_UNSET} = 宿主还没下发过）。
     *
     * <p>空位提示那一格的字色与底板必须同档：底是浅玻璃就配深字、深玻璃就配亮字。
     * 档位只由宿主 {@link #setDayNightMode(int)} 一处写，本类不自己判时钟。
     */
    private int dayNightMode = DayNightHelper.MODE_UNSET;

    /** 还没定过色：首次绑定或换档时才真正取一次资源。 */
    private static final int NO_LABEL_COLOR = 0;

    /** 换位：视图已由拖拽器移好，这里只跟着改工作副本。 */
    private final SlotDragReorder.Listener dragListener = new SlotDragReorder.Listener() {
        @Override
        public void onSwap(int from, int to) {
            SlotDragReorder.moveInPlace(work, from, to);
        }

        @Override
        public void onDragEnd(boolean committed) {
            render(committed ? new ArrayList<AppItem>(work) : rowsOf(shortcuts));
            if (contentListener != null) {
                contentListener.run();
            }
            if (committed && shortcuts != null) {
                shortcuts.saveShortcuts(new ArrayList<AppItem>(work));   // 抬手一次落盘
            }
        }
    };

    DesktopShortcutRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        setFocusable(false);            // 焦点只落在格子上，容器本身不抢
        setVisibility(GONE);
        drag = new SlotDragReorder(this, dragListener);
    }

    /**
     * 绑定数据来源：先摘旧监听再挂新的，注册即回调一次（格子在这里建好）。
     *
     * @param source 快捷方式数据来源，可为 null（整段收起）
     */
    void bind(IDesktopShortcuts source) {
        if (shortcuts != null) {
            shortcuts.removeListener(this);
        }
        shortcuts = source;
        if (source == null) {
            render(null);
            return;
        }
        source.addListener(this);
    }

    /** 格子点击 / 确认键回调，由宿主转发。 */
    void setOnActivate(DockAppSlotView.OnActivate l) {
        this.activate = l;
    }

    /**
     * 清单变化后的额外通知（宿主用它刷新小卡行显隐）。
     *
     * <p>不直接用 {@link #onShortcutsChanged} 当出口：那是契约回调，宿主不该去实现它。
     */
    void setOnContentChanged(Runnable l) {
        this.contentListener = l;
    }

    /**
     * 按当前数据来源重画一次（清单没变，变的是「该不该显示」）。
     *
     * <p><b>为什么刷显隐也要重画</b>：空表时这一行挂着的「按这里添加」那一格
     * 只在 {@link #render} 里决定挂不挂。显示开关关着时这一段不在屏上，
     * 开关打开后回来若不重画，那一格就停在上一轮的状态（比如入口刚接上、清单刚被清空）。
     * 重画是幂等的：多退少补，已挂着的不重复挂。
     */
    void refreshContent() {
        render(rowsOf(shortcuts));
    }

    /** 当前渲染出的格子数；未绑定时为 0。空表时挂着的「按这里添加」那一格不算槽位。 */
    int slotCount() {
        return getChildCount() - (hasAddCell() ? 1 : 0);
    }

    /**
     * 挂进小卡行时用的布局参数：宽度随内容、高度取小卡格子档，前面留一格间距。
     *
     * <p>尺寸只在 {@link TileLayoutHelper#SMALL_HEIGHT_DP} 与 {@code R.dimen.card_spacing}
     * 写一处，磁贴小卡与快捷方式段因此永远同高、同距。
     */
    static LinearLayout.LayoutParams rowParams(Context context) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                Math.round(TileLayoutHelper.SMALL_HEIGHT_DP
                        * context.getResources().getDisplayMetrics().density));
        params.leftMargin = context.getResources().getDimensionPixelSize(R.dimen.card_spacing);
        return params;
    }

    /**
     * 保留归位钩子：快捷方式行已移入独立容器 ll_wallpaper_shortcuts，单子视图下该方法为
     * no-op；若将来容器里再出现兄弟视图，仍保证快捷方式段在容器末位。
     */
    void moveToEnd() {
        ViewGroup parent = (ViewGroup) getParent();
        if (parent == null || parent.getChildCount() == 0) {
            return;
        }
        if (parent.getChildAt(parent.getChildCount() - 1) != this) {
            ViewGroup.LayoutParams lp = getLayoutParams();
            parent.removeView(this);
            parent.addView(this, lp);
        }
    }

    @Override
    public void onShortcutsChanged(List<AppItem> updated) {
        if (drag.isDragging()) {
            return;                     // 拖拽中宿主回推清单：格子正跟着手指，不许重画
        }
        render(updated);
        if (contentListener != null) {
            contentListener.run();
        }
    }

    /**
     * 起拖那一笔：把当前清单复制成工作副本。
     *
     * <p>「是否拖拽中」以拖拽器的 {@link SlotDragReorder#isDragging()} 为准，这里不另记一份标志——
     * 普通点击也会走到 DOWN，自记标志一旦置上而没起拖就再也回不来，整行会永远停止重画。
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            work.clear();
            work.addAll(rowsOf(shortcuts));
        }
        return drag.onIntercept(e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return drag.onTouch(e);
    }

    /** 数据来源的当前清单快照；来源缺失时为空表。 */
    private static List<AppItem> rowsOf(IDesktopShortcuts source) {
        return source == null ? new ArrayList<AppItem>() : source.getShortcuts();
    }

    /**
     * 按清单重画：多退少补，然后逐格绑图标与已装态。
     *
     * {@code desktop_shortcut_slot_width} 排，如果「格数 × 格宽 + 间距」超出本行可用宽度，
     * 就整排等比收窄到刚好放下——不裁字、不丢格。放不下时也不许让格子溢出父容器，
     * 溢出部分会被父容器裁掉，实拍里「APLDe…」那半截就是这么来的。
     */
    private void render(List<AppItem> updated) {
        int count = updated == null
                ? 0 : Math.min(updated.size(), IDesktopShortcuts.MAX_SHORTCUTS);
        detachAddCell();
        ensureViews(count);
        int slotWidth = slotWidthPx(count);
        for (int i = 0; i < count; i++) {
            AppItem item = updated.get(i);
            DockAppSlotView view = (DockAppSlotView) getChildAt(i);
            AppIcons.Slot icon = AppIcons.resolve(getContext(), item.getPackageName());
            // 先定宽度再 bind：标签预算按格子实际宽度算，顺序反了会先用 Dock 的窄预算截一次
            applySlotWidth(view, slotWidth);
            view.bind(item, icon.icon(), icon.installed());
            applyLabelColor(view);
        }
        // 没注入 addListener 的宿主（旧路径 / 单测）保持改前行为：空表就收起。
        boolean emptyWithEntry = count == 0 && addListener != null;
        if (emptyWithEntry) {
            attachAddCell();
        }
        setVisibility(count > 0 || emptyWithEntry ? VISIBLE : GONE);
    }

    /**
     *
     * @param l 点这一格要做什么（打开应用选择弹层）；null 表示不出这一格
     */
    void setOnAddRequested(Runnable l) {
        this.addListener = l;
        render(rowsOf(shortcuts));
        if (contentListener != null) {
            contentListener.run();
        }
    }

    /** 空表时把「按这里添加」那一格挂到行末（已挂着就不重复加）。 */
    private void attachAddCell() {
        if (addCell == null) {
            addCell = buildAddCell();
        }
        if (addCell.getParent() == null) {
            addView(addCell);
        }
    }

    /** 摘掉那一格（清单非空、或即将重画槽位时必须先摘，否则槽位下标会错位）。 */
    private void detachAddCell() {
        if (addCell != null && addCell.getParent() == this) {
            removeView(addCell);
        }
    }

    /**
     * 造「按这里添加」那一格：一个可聚焦的文本格 + 一句同样的操作提示。
     *
     * <p><b>为什么是可聚焦的 TextView 而不是普通文案</b>：这一格是入口，方向键必须能停上去、
     * 确认键必须能按下去；写成不可聚焦的说明文字就变成「说了却点不到」——
     */
    private LinearLayout buildAddCell() {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(HORIZONTAL);
        cell.setFocusable(true);
        cell.setClickable(true);
        cell.setGravity(android.view.Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(14), dp(8), dp(14), dp(8));
        cell.setBackground(hintBackdrop());
        // 读屏要一次说清「现在没有 + 按这里能加」，两句合起来才是完整的空状态
        cell.setContentDescription(getContext().getString(R.string.shortcut_row_empty)
                + "，" + getContext().getString(R.string.shortcut_row_empty_action));

        // 第一行：一枚 24dp 的占位图标（方框 + 加号），再接两行字。
        //
        // 一段提示横在壁纸上读不出「这里能放东西」。
        // 图标走 §5「桌面快捷入口 24dp 线性」与 §8.1「快捷行图标 24dp 线性」，
        // 形状是方框 + 加号（浮层空态的「加号圈」是另一处母题，不撞）。
        // 颜色不写死在资源里：下面 paintAddCellText 把它刷成与文字同一条色链。
        ImageView mark = new ImageView(getContext());
        mark.setImageResource(R.drawable.ic_shortcut_empty_add);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(
                dp(24), dp(24));
        cell.addView(mark, markParams);

        // 第二行：现状（桌面还没有快捷方式）
        //
        //
        // 改前是 12sp——那是 {@code 界面规范.md} §2 明写的红线以下：
        // 「正文不得小于 16sp；12~15sp 只允许承载**非关键辅助信息**」。
        // 这一句是<b>现状陈述</b>（「桌面还没有快捷方式」），
        // 说的是「现在是什么样、缺什么」，**不是**单位、时间戳那类辅助信息——
        // 按 §2 它必须走正文档；§8.11.4 的空态规格也是同一个口径
        // （「说明：第一行 16sp 弱文字档」）。
        //
        // 实拍（1280×768 @160dpi，1dp = 1px）：
        // 改前标题那一行只有 12sp（行高 17px），墨迹外接框 [32,625][140,642]，
        // 与下一行「按这里添加」（14sp，[32,644][102,663]）之间
        // **只剩 3px 空隙**——在车机远距离扫读时两行读作<b>压在一起的一团</b>。
        // 16sp 之后行高 22px，与下一行的行距给到 4dp（§3 的 XS 档），
        // 两行之间的墨迹空隙回到 <b>6px</b>。
        TextView title = new TextView(getContext());
        title.setText(R.string.shortcut_row_empty);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.leftMargin = dp(8);
        cell.addView(title, titleParams);

        TextView label = new TextView(getContext());
        label.setText(R.string.shortcut_row_empty_action);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.leftMargin = dp(10);
        cell.addView(label, labelParams);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        params.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        cell.setLayoutParams(params);
        cell.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (addListener != null) {
                    addListener.run();
                }
            }
        });
        paintAddCellText();
        return cell;
    }

    /**
     *
     * 日间深字、夜间亮字。那个写法成立的前提是「底厚到 95%，字压的其实是这块实底」。
     * 底收回到 {@code 0x1A}（10%）之后，那个前提<b>不成立了</b>：
     *
     * <p>所以这一格改走全工程既有的另一条链：{@link BackdropLuminance#inkOnGlass}
     * 先算「玻璃面合成亮度」，再在纯黑 / 纯白里挑对比度高的那个——
     * 与桌面时钟、卡片主文字同一个判定函数（{@code daynight/InkOnBackdrop}）。
     * 采不到壁纸（视频 / 动态壁纸 / 首帧未解码）时它按 {@link #hintIsNight()} 兜底，
     * 与改前完全一致。
     *
     * <p><b>仍然不许借用 {@link #labelColor}</b>：那是<b>槽位标签</b>的字色
     */
    private void paintAddCellText() {
        if (addCell == null || addCell.getChildCount() == 0) {
            return;
        }
        int color = inkOnAddCell();
        for (int i = 0; i < addCell.getChildCount(); i++) {
            View child = addCell.getChildAt(i);
            if (child instanceof TextView) {
                ((TextView) child).setTextColor(color);
            } else if (child instanceof ImageView) {
                // 它是「这一格有东西可放」的记号，不是另一套装饰色。
                // setColorFilter 在 API 19 就有，不用 ImageViewCompat。
                ((ImageView) child).setColorFilter(color);
            }
        }
    }

    /** 这一格此刻该用的字色（按玻璃面实测亮度挑，采不到按档兜底）。 */
    private int inkOnAddCell() {
        int dark = getResources().getColor(R.color.sg_text_primary_day);
        int light = getResources().getColor(R.color.sg_text_primary_night);
        if (addCell != null) {
            return BackdropLuminance.inkOnGlass(addCell, hintIsNight(), dark, light);
        }
        return hintIsNight() ? light : dark;
    }

    /**
     *
     * <p><b>改前</b>：柔和玻璃 档取 {@code bg_sg_shortcut_hint_day / _night}
     * （白 10% / 黑 10% + 发丝边）——那是<b>卡片</b>的近透明面，
     * 放在一行孤零零的提示文字上等于「没有底」。
     *
     * <p><b>改后</b>：柔和玻璃 档走 {@link #buildHintBackdrop(boolean)}——
     * 按档给一块<b>自带的不透明底</b>（日间白 / 夜间黑，95%）。
     * 非 柔和玻璃 档（既有浅 / 深选择器那一套）不动：那是本工程既有的另一套外观。
     *
     * @return 底板 drawable
     */
    /** 空位提示的底板：柔和玻璃 档走真玻璃三层，其余走既有选择器（见两个 drawable 的取值依据）。 */
    private android.graphics.drawable.Drawable hintBackdrop() {
        if (flyLook) {
            return buildHintBackdrop(hintIsNight());
        }
        return getResources().getDrawable(hintBackgroundRes());
    }

    /**
     *
     * <p><b>为什么要单独收这一句</b>：底与字必须<b>同一档</b>——
     * 夜间档的底是黑、字是白；日间档的底是白、字是深。
     * 两样各走各的判据就会出现「黑底白字」或「白底白字」这种读不出来的组合。
     *
     * <p><b>为什么不能只看 {@link #flyMode}</b>：这一格是<b>懒建</b>的
     * （清单为空时才建），建的时候 {@link #flyMode} 可能还是出厂默认的日间档——
     * 夜间档启动时就会先建成一块白底，再也没人把它刷成黑底。
     * 实拍（浅色壁纸·夜间档）量到那一格底是 (253,254,255)（纯白）、
     * 字也是白，等于<b>白底白字</b>，整行看不见。
     *
     * <p>因此底与字都按<b>当前生效档</b>取：
     * 柔和玻璃 档用 {@link #flyMode}，非 柔和玻璃 档用 {@link #dayNightMode}。
     *
     * @return true 表示当前是夜间档
     */
    private boolean hintIsNight() {
        return flyLook ? SoftGlassScheme.night(flyMode) : DayNightHelper.isNightMode(dayNightMode);
    }

    /** 空位提示的底板：固定玻璃面，不随壁纸亮度变（见两个 drawable 里的取值依据）。 */
    private int hintBackgroundRes() {
        if (flyLook) {
            // 旧底 bg_shortcut_hint_* 的填充是 glass_fill_day / glass_fill_night
            // 实拍在日间档量到这一格底 (231,233,234)，是一块明显偏白的实底，
            // 与 §7「近透明表面 fill alpha ≤ 10%」冲突。
            // 这一支现在只服务非 柔和玻璃 档的既有外观。
            return SoftGlassScheme.night(flyMode)
                    ? R.drawable.bg_sg_shortcut_hint_night : R.drawable.bg_sg_shortcut_hint_day;
        }
        return DayNightHelper.isDayMode(dayNightMode)
                ? R.drawable.bg_shortcut_hint_day : R.drawable.bg_shortcut_hint_night;
    }

    /**
     *
     * <p><b>为什么必须补</b>：这一段是桌面小卡行末尾的「桌面还没有快捷方式 /
     * 按这里添加」提示格。它自己的底板 {@code bg_shortcut_hint_day} 用的是
     * (231,233,234)（邻近壁纸是 (173,177,181)），一眼就是一块白板。
     *
     * @param mode 日夜档（未判定按日间）
     */
    void setSoftGlassLook(int mode) {
        this.flyLook = true;
        this.flyMode = mode;
        // 字色走 柔和玻璃 三档：这一段的**槽位标签**直接压在壁纸上（没有自己的底），
        // 所以必须是本档的主文字色——日间纯黑、夜间纯白。
        this.labelColor = SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        if (addCell != null) {
            addCell.setBackground(hintBackdrop());
        }
        // 空位提示那一格有**自己的底**，字色按那块底取（见 paintAddCellText），
        paintAddCellText();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child instanceof DockAppSlotView) {
                ((DockAppSlotView) child).setSoftGlassLook(
                        SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode),
                        SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_MUTED, mode),
                        mode);
            }
        }
    }

    private boolean flyLook;

    /** 柔和玻璃 档的日夜档（{@link #setSoftGlassLook} 写入）。 */
    private int flyMode = DayNightHelper.MODE_DAY;

    /** 这一格的上下留白（4dp 档，与行内其它间距同一量级）。 */
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     *
     * 实拍量到那一格内部是 {@code (243,243,244)}——几乎纯白、壁纸一点没透出来，
     * 而它正上方同 x 的壁纸是 {@code (47,64,58)} 这种深绿灰。一块白板贴在壁纸上。
     *
     * <p><b>两处一起改</b>：
     * <ol>
     *   <li><b>底厚回到规范</b>：{@code 界面规范.md} §7 alpha 上限表给「快捷方式空态格」
     *       定的是 {@code 0x1A}（10%）<b>硬上限</b>，取值唯一来源
     *       {@link EmptyStateBackdrop#alphaFor(boolean)}；</li>
     *   <li><b>补上材质三层</b>：改前这里只 {@code setColor + setCornerRadius + setStroke}，
     *       结构上就是「一块有边的色板」，缺的正是玻璃感该由什么表达——
     *       边缘折射带 / 上边一道短高光 / 内侧描边。现在走
     *       {@link CardGlassBackdrop#plate}，与桌面卡片、Dock 胶囊
     *       <b>同一套 {@link com.lykeke.launcher.ui.GlassSpecularDrawable}</b>，
     *       带宽与各层 alpha 全部由 {@code CardGlassSpecular} 的既有方法给，
     *       这里一个参数都不自己发明。</li>
     * </ol>
     *
     * <p><b>底色仍是那一支</b>：取 {@code sg_main_glass_day / _night}（白 / 黑），
     * 只换 alpha——<b>不新增色值</b>。
     *
     * @param night true 表示夜间档
     * @return 底板 drawable
     */
    private android.graphics.drawable.Drawable buildHintBackdrop(boolean night) {
        int glass = com.lykeke.launcher.ui.GlassArea.fillOf(
                getResources(), com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0);
        int fill = (glass & 0x00FFFFFF) | (EmptyStateBackdrop.alphaFor(night) << 24);
        return CardGlassBackdrop.plate(getResources(), night, fill, plateBase,
                com.lykeke.launcher.ui.GlassArea.MAIN);
    }

    /**
     *
     * <p><b>为什么这一格也要接采样</b>：底薄到 10% 之后，「这块面」几乎就是壁纸，
     * 明暗由用户那张图决定。卡片那边早有一条链（{@code desktop/CardBackdropHost}）：
     * 采样 → 取那块模糊壁纸当底 → 顺带按合成面亮度挑墨色。这一格现在
     * <b>与卡片登记在同一张表里</b>（本类实现 {@code AdaptiveGlassCard}），
     * 于是它也自动拿到同一块模糊底、同一个墨色判定，屏幕上不会出现
     * 「卡片是玻璃、空态格是一块白板」这种割裂。
     *
     * <p><b>alpha 取两者较小</b>：卡片那条自适应曲线给的是「这块壁纸要多厚的底」，
     * 而规范给这一格定的是 {@code 0x1A} 硬上限。两个数取小，
     * 既守住规范上限，也不在卡片曲线更保守时（比如花壁纸）反而被抬厚。
     *
     * @param alpha       卡片自适应的底不透明度（0~255）
     * @param blurredBase 这一格压着的那块模糊壁纸；没有时为 null
     */
    private void applyGlassPlate(int alpha, android.graphics.drawable.Drawable blurredBase) {
        if (addCell == null) {
            return;
        }
        int capped = Math.min(alpha, EmptyStateBackdrop.alphaFor(hintIsNight()));
        if (capped == plateAlpha && blurredBase == plateBase) {
            return;
        }
        plateAlpha = capped;
        plateBase = blurredBase;
        addCell.setBackground(buildHintBackdrop(hintIsNight()));
        paintAddCellText();
    }

    /**
     * 「按这里添加」那一格当前是否挂着（单测 / 诊断用）。
     */
    boolean hasAddCell() {
        return addCell != null && addCell.getParent() == this;
    }

    /**
     *
     * <p>为了让「桌面还没有快捷方式」那一格与同屏卡片是<b>同一种玻璃</b>
     * （同一块模糊底、同一条面亮度判定），本类实现
     * {@link com.lykeke.launcher.ui.AdaptiveGlassCard}，由
     * {@code desktop/CardBackdropHost} 与五张卡片一样登记、一样推采样。
     * 三件事里这一件只回答「要不要给我推」。
     *
     * @return true 表示当前是 柔和玻璃 外观
     */
    @Override
    public boolean isSoftGlassLook() {
        return flyLook;
    }

    /**
     *
     * <p><b>alpha 用不用</b>：卡片曲线算的是「这块壁纸要多厚的底」，
     * 而规范给这一格定的是 {@code 0x1A} 硬上限，两者取小（见 {@link #applyGlassPlate}）。
     * 真正让这一格与卡片对上的是 {@code blurredBase}——底下那层糊过的壁纸。
     *
     * @param alpha       卡片自适应的底不透明度（0~255）
     * @param blurredBase 这一格压着的那块模糊壁纸；没有时为 null
     */
    @Override
    public void setBackdrop(int alpha, android.graphics.drawable.Drawable blurredBase) {
        applyGlassPlate(alpha, blurredBase);
    }

    /**
     * 采样区域按这一格算（它压在壁纸上的哪一块）。
     *
     * <p>没有这一格（清单非空）时返回 {@code this}：本行自己此刻不画任何底，
     * 宿主按「取不到区域」处理即可，不会把本行的空白也算进卡片并集。
     *
     * @return 底所在的视图
     */
    @Override
    public View glassSurface() {
        return addCell != null && addCell.getParent() == this ? addCell : this;
    }

    /** 空表那一格贴着哪块模糊壁纸（单测 / 取证用）。 */
    android.graphics.drawable.Drawable plateBase() {
        return plateBase;
    }

    /**
     * 这一格底的不透明度（单测 / 取证用）。
     *
     * @return 0~255；还没贴过时为 −1
     */
    int plateAlpha() {
        return plateAlpha;
    }

    /**
     * 这一格当前挂的是不是真玻璃（三层都在）——**不看 alpha，只看结构**。
     *
     *
     * @return true 表示底是一个 {@code LayerDrawable}（≥3 层）
     */
    boolean addCellHasSpecularLayers() {
        android.graphics.drawable.Drawable base =
                addCell == null ? null : addCell.getBackground();
        if (!(base instanceof android.graphics.drawable.LayerDrawable)) {
            return false;
        }
        android.graphics.drawable.LayerDrawable layers =
                (android.graphics.drawable.LayerDrawable) base;
        boolean specular = false;
        for (int i = 0; i < layers.getNumberOfLayers(); i++) {
            if (layers.getDrawable(i) instanceof com.lykeke.launcher.ui.GlassSpecularDrawable) {
                specular = true;
            }
        }
        return specular && layers.getNumberOfLayers() >= 3;
    }

    /**
     *
     * <p>标签仍压壁纸，所以必须跟着档位走——日间档深字、夜间档亮字，不用 Dock 那套半透白。
     * <b>空位提示那一格不同</b>：它现在自带固定玻璃底（{@code bg_shortcut_hint_*}），
     * 字色必须与那块底同档，否则会出现「深字压深玻璃」这种换档后反而看不见的组合。
     * 已建好的格子立即换色，不等下一次清单回调。
     *
     * @param dayNightMode 宿主下发的档位（{@link com.lykeke.launcher.daynight.DayNightHelper}）
     */
    void setDayNightMode(int dayNightMode) {
        // 档位先落字段：空位提示的字色与底板都要按它取（见 hintBackdrop / textColorRes），
        // 放在早退之后会导致「只换了色、没换底」的半截状态。
        this.dayNightMode = dayNightMode;
        // 槽位标签压的是**壁纸**（它没有自己的底），字色走本档的主文字色；
        // 空位提示那一格有**自己的底**，字色走那块底对应的那一档（见 paintAddCellText）。
        int color = getResources().getColor(
                DayNightHelper.isNightMode(dayNightMode) ? R.color.fg_night : R.color.text_primary_light);
        if (color != labelColor) {
            labelColor = color;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child instanceof DockAppSlotView) {
                    applyLabelColor((DockAppSlotView) child);
                }
            }
        }
        // 空表那一格：底板与字色一起换，换档后仍然 ≥4.5:1（见 hintBackdrop 的注释）
        if (addCell != null) {
            addCell.setBackground(hintBackdrop());
        }
        paintAddCellText();
    }

    /** 把当前标签色写回一格；还没定过色（首次渲染前）就跳过，渲染时会补上。 */
    private void applyLabelColor(DockAppSlotView slot) {
        if (slot != null && labelColor != NO_LABEL_COLOR) {
            slot.setLabelColor(labelColor);
        }
    }

    /**
     * 本行每格的目标宽度（px）。
     *
     * <p>首选 {@code desktop_shortcut_slot_width}（比 Dock 槽位宽，常见应用名整词放得下）；
     * 格数多了就收到「刚好铺满可用宽度」，但不低于 Dock 槽位宽——再窄就把字挤成一条缝，
     * 那是另一种裁字。可用宽度拿不到（还没测量）时直接用首选档，首次布局后还会再画一次。
     */
    private int slotWidthPx(int count) {
        int preferred = getResources().getDimensionPixelSize(R.dimen.desktop_shortcut_slot_width);
        int gap = getResources().getDimensionPixelSize(R.dimen.nav_bar_slot_margin);
        int min = getResources().getDimensionPixelSize(R.dimen.dock_slot_width);
        int available = availableWidth();
        if (count <= 1 || available <= 0) {
            return preferred;
        }
        int even = (available - gap * (count - 1)) / count;
        return Math.max(min, Math.min(preferred, even));
    }

    /** 把算好的宽度写回一格；宽度没变就不动，避免每次回调都触发重新布局。 */
    private void applySlotWidth(View slot, int width) {
        ViewGroup.LayoutParams lp = slot.getLayoutParams();
        if (lp != null && lp.width != width) {
            lp.width = width;
            slot.setLayoutParams(lp);
        }
        // 标签预算跟着格子宽度走：本行格子比 Dock 槽位宽，沿用 Dock 预算会把整词截掉
        if (slot instanceof DockAppSlotView) {
            ((DockAppSlotView) slot).setLabelWidth(width);
        }
    }

    /** 本行可用宽度：父容器宽度减去它自己的左右内边距；拿不到时返回 0。 */
    private int availableWidth() {
        ViewGroup parent = (ViewGroup) getParent();
        if (parent == null || parent.getWidth() <= 0) {
            return 0;
        }
        return parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
    }

    /** 格子数量与清单对齐；多退少补，避免每次回调都 new。 */
    private void ensureViews(int count) {
        while (getChildCount() > count) {
            drag.detachFrom(getChildAt(getChildCount() - 1));
            removeViewAt(getChildCount() - 1);
        }
        while (getChildCount() < count) {
            addSlotView(getChildCount());
        }
    }

    /** 一格：尺寸取桌面快捷方式专用档（比 Dock 槽位宽，标签才不会被截成半截）。 */
    private void addSlotView(int index) {
        DockAppSlotView slot = new DockAppSlotView(getContext());
        LayoutParams lp = new LayoutParams(
                Math.round(getResources().getDimension(R.dimen.desktop_shortcut_slot_width)),
                ViewGroup.LayoutParams.MATCH_PARENT);
        lp.leftMargin = index == 0 ? 0
                : Math.round(getResources().getDimension(R.dimen.nav_bar_slot_margin));
        slot.setLayoutParams(lp);
        slot.setOnActivate(new DockAppSlotView.OnActivate() {
            @Override
            public void onActivate(AppItem item, boolean present) {
                if (activate != null) {
                    activate.onActivate(item, present);
                }
            }
        });
        drag.attachTo(slot);            // 触摸路径：长按起拖
        addView(slot);
    }
}
