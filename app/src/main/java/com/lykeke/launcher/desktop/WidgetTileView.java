package com.lykeke.launcher.desktop;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardGlassBackdrop;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;
import com.lykeke.launcher.ui.WidgetFit;

/**
 *
 * <p><b>它是什么</b>：一块桌面磁贴，里面嵌着**别的 App 提供的**标准
 * {@code android.appwidget} 视图（{@link AppWidgetHostView}）。与既有八块自绘卡片
 * （{@code MusicCardView} / {@code WeatherCardView} / {@code TireCardView} …）不同：
 * 那些卡片的内容全部由本工程自绘，这块磁贴的内容来自系统里另一个进程。
 *
 * <p><b>只做表现</b>：本类不绑定、不解绑、不落盘、不查本机有哪些提供方。这些全在业务层
 * {@code widget/IAppWidgetHostController}；本类只负责「把别人给我的视图嵌进来」
 * 与「没有可显示内容时给一句人话」。
 *
 * <p><b>空状态是常态，不是异常</b>：CS11 这类车机上一个第三方小部件都没有，
 * 因此三种空状态都画得出来（{@link #showNoProvider()} / {@link #showUnmounted()} /
 * {@link #showFailed(int)}），<b>不白屏、不崩</b>。磁贴本身永远可获焦：
 * 空状态下按确认键就是「去挂一个」，不会出现一块按了没反应的死格子。
 *
 * <p><b>焦点</b>：磁贴本体是焦点落点（与里程 / 能量小卡同一口径），
 * 内部的系统小部件视图会被摘掉焦点——否则方向键会掉进别人的视图树里出不来。
 */
public class WidgetTileView extends LinearLayout implements AdaptiveGlassCard {

    /** 标题行字号档与主体一致，取既有 dimens，不新增尺寸。 */
    private static final int PADDING_DP = 10;

    /** 标题行（始终显示，说明这块卡是什么）。 */
    private boolean flyLook;

    private final TextView titleView;

    /** 系统小部件视图的落点；空状态下装着提示文字。 */
    private final FrameLayout slot;

    /** 空状态提示文字；有内容时 {@code GONE}。 */

    private final TextView emptyView;

    /** 当前嵌进来的系统视图；没有时为 null。 */
    private AppWidgetHostView hostView;

    /** 上一次告诉提供方的宽（dp）；-1 表示还没告诉过。 */
    private int declaredWidthDp = -1;

    /** 上一次告诉提供方的高（dp）；-1 表示还没告诉过。 */
    private int declaredHeightDp = -1;

    /** 日志标签。 */
    private static final String TAG = "WidgetTile";

    /** 当前是否日间档，默认与桌面出厂浅色档一致。 */
    private boolean day = true;

    /** 确认键 / 点按回调：由宿主接到「打开选择器」。 */
    private OnClickListener activateListener;

    public WidgetTileView(Context context) {
        this(context, null);
    }

    public WidgetTileView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        int pad = Math.round(PADDING_DP * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        // 磁贴是焦点落点：旋钮要能停上来，确认键进选择器
        setFocusable(true);
        // （下面 setOnClickListener 会让 View 自己置 clickable）。
        // 设了 touchFocus 之后手指第一下只抢焦点、performClick() 被跳过
        // （framework：View.onTouchEvent 的 focusTaken 分支），点小部件磁贴没反应。
        // 方控不受影响：focusable=true 就足以进焦点遍历。
        titleView = newText(R.dimen.text_card_body, false);
        titleView.setText(R.string.tile_widget_title);
        slot = new FrameLayout(context);
        // 挂载常常发生在布局跑完之前（磁贴刚被设计器打开），那时台面宽高还是 0，
        // 量不到可用空间，只能先按自然尺寸摆；这一回调是「量到了再收一次」的时机。
        slot.addOnLayoutChangeListener(new OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (right - left == oldRight - oldLeft && bottom - top == oldBottom - oldTop) {
                    return;                 // 尺寸没变，不必重摆
                }
                refitWidget();
            }
        });
        emptyView = newText(R.dimen.text_card_body, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setSingleLine(false);
        slot.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        addView(titleView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(slot, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        setOnClickListener(forwarding());
        setDayNightMode(DayNightHelper.MODE_DAY);
        showUnmounted();
    }

    // ---------------- 内容 ----------------

    /**
     * 嵌入系统小部件视图。
     *
     * <p>旧视图会被摘掉，但<b>不负责回收</b>——{@code AppWidgetHost} 自己记着
     * 每个绑定号对应的视图，宿主换卡时由它接管。
     *
     * {@code MATCH_PARENT × MATCH_PARENT} 塞进台面，违反
     * {@code 界面规范.md} §8.10.3「小部件不拉伸规则（硬规则）」——
     * 2×2 的数字时钟被拉成 344×380dp，分钟位与日期行被裁掉
     * （实测：DeskClock 自然 335×207dp 被拉到 332×422px，1.54× 高）。
     * 现在按 {@link WidgetFit#fitInside} 的口径：<b>放得下就按自然尺寸原样摆</b>，
     * <b>放不下就等比缩小</b>，绝不横向纵向各拉一次。
     *
     * @param view 已建好的系统小部件视图；null 等同 {@link #showUnmounted()}
     */
    public void showWidget(AppWidgetHostView view) {
        if (view == null) {
            showUnmounted();
            return;
        }
        clearHostView();
        hostView = view;
        // 别人的视图树不参与我们的方向键遍历：焦点必须留在磁贴本体上
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        // 台面此刻可能还没量出尺寸（首次挂载常在 measure 之前），此时先按自然尺寸摆，
        // 台面量出尺寸后由 onSlotLaidOut 收一次。
        refitWidget();
        emptyView.setVisibility(GONE);
    }

    /**
     * 重摆系统视图：按台面实际尺寸算该摆多大，摆好，并把尺寸<b>告诉提供方</b>。
     *
     * <p><b>为什么要有这一步</b>：台面（{@link #slot}）的宽高在
     * {@code showWidget} 被调用时<b>常常还是 0</b>——磁贴刚被设计器放上桌面，
     * 布局还没跑过 measure。这时量不到可用空间，就只能按自然尺寸先摆；
     * 台面布局完之后必须再收一次，否则小部件要么按 0 尺寸缩成一个点，
     * 要么按自然尺寸摆出磁贴外。
     *
     * <p><b>为什么要把尺寸告诉提供方</b>（{@link #declareSizeToProvider}）：
     * 小部件是<b>别人画的 {@code RemoteViews}</b>，它的字号与排版是按
     * 「宿主给多大地方」排的。系统框架提供了这条契约：
     * {@code AppWidgetHostView#updateAppWidgetSize} 会把尺寸写进小部件的
     * options 并触发 {@code onAppWidgetOptionsChanged}，提供方据此
     * <b>把自己的字号缩到放得下</b>（本机 DeskClock 就是这么做的：
     * {@code WidgetUtils#getScaleRatio} 按宿主给的宽高算缩放比）。
     * 宿主不告诉它，它就按自己的自然字号画——那在小部件被缩到比自然尺寸小的时候
     * 必然放不下，文字被裁掉。<b>这正是本缺陷的另一半根因</b>：
     * 修好摆放只是把「拉伸」变成「裁切」，不告诉提供方尺寸仍然是裁切。
     *
     * <p><b>为什么是「按自然尺寸」而不是「按台面」</b>：见
     * {@link WidgetFit#fitInside} 的说明——小部件是别人画的
     * {@code RemoteViews}，放大只会让字相对变小、四周留死边。
     */
    private void refitWidget() {
        AppWidgetHostView view = hostView;
        if (view == null) {
            return;
        }
        int[] natural = naturalSizeOf(view);
        int[] frame = frameSizeOf(view, natural);
        int[] available = new int[]{slot.getWidth() - slot.getPaddingLeft() - slot.getPaddingRight(),
                slot.getHeight() - slot.getPaddingTop() - slot.getPaddingBottom()};
        int[] display = WidgetFit.fitInside(frame[0], frame[1], available[0], available[1]);
        // 量不到可用空间（available 有一项 ≤ 0）时按自然尺寸摆；连自然尺寸都不知道
        // （老提供方没声明 minWidth/minHeight）时退回 WRAP_CONTENT——那至少不会被人为拉伸。
        int width = display[0] > 0 ? display[0] : ViewGroup.LayoutParams.WRAP_CONTENT;
        int height = display[1] > 0 ? display[1] : ViewGroup.LayoutParams.WRAP_CONTENT;
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
        if (view.getParent() != slot) {
            slot.addView(view, params);
        } else {
            ViewGroup.LayoutParams current = view.getLayoutParams();
            if (current instanceof FrameLayout.LayoutParams
                    && ((FrameLayout.LayoutParams) current).width == width
                    && ((FrameLayout.LayoutParams) current).height == height) {
                return;                       // 尺寸没变就不重摆：否则会反复触发布局
            }
            view.setLayoutParams(params);
            requestLayout();
        }
        declareSizeToProvider(view, width, height);
    }

    /**
     * 把「这块小部件实际占多大地方」告诉提供方（单位 dp）。
     *
     * <p><b>为什么这一步不能省</b>：提供方是<b>别的进程</b>，它看不见我们磁贴的尺寸。
     * 系统给的契约就是这条：{@code AppWidgetHostView#updateAppWidgetSize}
     * 把尺寸写进该绑定号的 options，系统再广播
     * {@code ACTION_APPWIDGET_OPTIONS_CHANGED} 给提供方，
     * 提供方据此重排（DeskClock 会把自己的大钟字号按这个比例缩小）。
     * 宿主不报尺寸，提供方只能按自然字号画——文字就会超出它自己的盒子被裁掉。
     *
     * <p><b>为什么用 dp 而不是 px</b>：这个 API 的参数单位是 dp。
     *
     * <p><b>报上去的数是「外框」，提供方实得的是「内容」——这中间是框架扣的，
     * 不是提供方扣的</b>。{@code updateAppWidgetSize} 内部会拿
     * {@code getDefaultPaddingForWidget} 算出的那圈内边距（单位换算成 dp 后）
     * 从我们报的宽高里减掉，再把减完的结果写进该绑定号的 options。
     * 也就是说：<b>我们报外框（含内边距），框架减掉内边距，提供方拿到内容尺寸</b>——
     * 减法发生在框架里，不在提供方进程里。
     *
     * <p><b>依据（本机 API 19 framework dex 逐字核对）</b>：
     * {@code updateAppWidgetSize(Bundle,IIII,boolean)} 里逐字是
     * {@code newMinWidth = minWidth - (ignorePadding ? 0 : xPaddingDips)}，
     * 其中 {@code xPaddingDips = (padding.left + padding.right) / density}，
     * 而 {@code padding} 来自 {@code getDefaultPaddingForWidget}——
     * 与 {@code setAppWidget} 里给宿主视图 {@code setPadding} 的是同一圈。
     * 本地 SDK（android-34 源码）的同名方法是同一套减法。
     *
     * <p><b>所以本类报的是外框尺寸（内容 ＋ 内边距）</b>：
     * 框架减完那圈内边距之后，提供方实得的正好是它自己声明的内容尺寸
     * （本轮实测：{@code com.android.settings} 声明 280×40dp，提供方实得 280×40dp）。
     *
     * <p><b>为什么只在尺寸真的变了时才报</b>：这个调用会走一次 binder 广播，
     * 提供方收到后会重画一次。每次布局都报一次等于让小部件反复重画。
     */
    private void declareSizeToProvider(AppWidgetHostView view, int widthPx, int heightPx) {
        if (widthPx <= 0 || heightPx <= 0) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        if (density <= 0) {
            return;
        }
        int widthDp = Math.round(widthPx / density);
        int heightDp = Math.round(heightPx / density);
        if (widthDp == declaredWidthDp && heightDp == declaredHeightDp) {
            return;
        }
        declaredWidthDp = widthDp;
        declaredHeightDp = heightDp;
        try {
            view.updateAppWidgetSize(new Bundle(), widthDp, heightDp, widthDp, heightDp);
        } catch (RuntimeException e) {
            // 报告尺寸是「锦上添花」：报不了也不许让桌面崩（本缺陷的摆放已经修好了）。
            AppLog.w(TAG, "updateAppWidgetSize failed: " + e.getMessage());
        }
    }

    /**
     * 小部件的自然尺寸（px）。
     *
     * <p><b>为什么读 {@code minWidth/minHeight} 而不是量视图</b>：这是提供方
     * <b>声明</b>的尺寸档——它的 {@code RemoteViews} 就是按这个宽高排版的。
     * 量出来的那一帧是被容器拉过之后的尺寸，正是要避免的变形。
     *
     * <p><b>为什么不再乘 density</b>：{@code AppWidgetProviderInfo#minWidth/minHeight}
     * 运行期<b>已经是像素</b>——框架在 {@code AppWidgetManager#getAppWidgetInfo}
     * 里按当前显示密度换算过（设备实测：本机 API 19 的 framework dex 里
     * {@code getAppWidgetInfo} 逐字调 {@code TypedValue#complexToDimensionPixelSize}）。
     * 再乘一次 density 会在 2x 屏上放大一倍。
     */
    private int[] naturalSizeOf(AppWidgetHostView view) {
        if (view == null || view.getAppWidgetInfo() == null) {
            return new int[]{0, 0};
        }
        return new int[]{view.getAppWidgetInfo().minWidth, view.getAppWidgetInfo().minHeight};
    }

    /**
     * 宿主视图的<b>外框</b>尺寸（px）＝提供方内容尺寸 ＋ 框架自动内边距。
     *
     * <p><b>为什么不能直接拿自然尺寸当外框</b>：框架在
     * {@code AppWidgetHostView#setAppWidget} 里给宿主视图加了一圈内边距
     * （{@code getDefaultPaddingForWidget}，读系统资源的
     * {@code default_app_widget_padding_*}），而 <b>框架把这圈尺寸报给提供方时
     * 会自己减掉</b>（{@code updateAppWidgetSize} 内部逐字是
     * {@code newMinWidth = minWidth - xPaddingDips}）——减法在框架里，
     * 提供方拿到的就是<b>扣掉这圈内边距之后</b>的盒子。
     * 而 {@code minWidth/minHeight} 描述的正是<b>内容</b>该占多大。
     * 所以外框 = 内容 + 内边距；外框若直接按自然尺寸给，提供方就被少给了
     * {@code paddingTop + paddingBottom} 的高度，它自己的内容被裁。
     *
     * <p><b>实测（本轮真机复现的第二个缺陷）</b>：API 19 模拟器 160dpi，
     * 框架内边距为 左12 / 上4 / 右12 / 下20 px。Settings 小部件声明
     * {@code min = 325×50dp}，其布局要 {@code paddingTop 12dp + 图标 32dp = 44dp}
     * 才放得下图标。外框按 325×50dp 给 → 提供方实得
     * {@code 301×26dp}（<b>26 < 44</b>）→ 图标被裁掉下半截
     * （修前实拍：wifi 弧线只剩上半圈）。补回内边距后提供方实得 325×50dp，
     * 图标完整。
     *
     * <p><b>为什么内边距取自视图自己</b>：{@code AppWidgetHostView} 已经把这圈
     * 内边距算好并 {@code setPadding} 到自己身上了，直接读 {@code getPaddingLeft()}
     * 等即可——不必再读系统资源，也不必猜机型差异。
     *
     * @param view    系统小部件视图
     * @param natural 提供方声明的内容尺寸（px）
     * @return 外框尺寸 {@code [宽, 高]}（px）
     */
    private int[] frameSizeOf(AppWidgetHostView view, int[] natural) {
        if (view == null) {
            return natural;
        }
        return WidgetFit.frameAround(natural[0], natural[1],
                view.getPaddingLeft(), view.getPaddingTop(),
                view.getPaddingRight(), view.getPaddingBottom());
    }

    /** 本机一个第三方小部件都没有（车机常态）：给出明确空状态。 */
    public void showNoProvider() {
        showEmpty(R.string.tile_widget_no_provider);
    }

    /** 本机有小部件，但用户还没挂：引导按确认键去选。 */
    public void showUnmounted() {
        showEmpty(R.string.tile_widget_unmounted);
    }

    /**
     *
     * <p>{@code AppWidgetHost} 的规矩是同一个 provider 只允许一份 host view，
     * 两块磁贴各建一份会崩。所以两块磁贴里只有一块显示真身，另一块如实说明
     * 「已挂在另一块卡片上」——比白屏或重复内容都更接近事实，用户也不会以为小部件丢了。
     */
    public void showMountedElsewhere() {
        showEmpty(R.string.tile_widget_mounted_elsewhere);
    }

    /**
     * 挂载失败 / 权限不足：给出「没挂上 + 为什么」，不给白屏。
     *
     * @param reason 失败原因（已本地化的人话），可为 null（只显示通用提示）
     */
    public void showFailed(CharSequence reason) {
        CharSequence text = reason == null || reason.length() == 0
                ? getResources().getString(R.string.tile_widget_failed)
                : reason;
        showEmptyText(text);
    }

    /** 当前是否嵌着系统小部件视图。 */
    public boolean hasWidget() {
        return hostView != null;
    }

    /** 已嵌入的系统视图；没有时返回 null（宿主解绑时用它去注销）。 */
    public AppWidgetHostView hostView() {
        return hostView;
    }

    /** 确认键 / 点按回调：宿主接到「打开小部件选择器」。 */
    public void setOnActivate(OnClickListener listener) {
        this.activateListener = listener;
    }

    /**
     * 日夜主题切换：日间档浅色底 + 深字，夜间档深色底 + 浅字。
     *
     * <p>只换本磁贴自己的底与标题字色，<b>不碰系统小部件视图</b>——
     * 那是别人的进程画的，我们没有权力也不该给它换色。
     */
    public void setDayNightMode(int dayNightMode) {
        day = DayNightHelper.isDayMode(dayNightMode);
        if (flyLook) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        titleView.setTextColor(getResources().getColor(
                day ? R.color.text_secondary_light : R.color.fg_secondary_night));
        emptyView.setTextColor(getResources().getColor(
                day ? R.color.text_muted_light : R.color.muted_fg_night));
        setBackgroundResource(day
                ? R.drawable.bg_tile_light_selector : R.drawable.bg_tile_night_selector);
        PagePanelStyle.applyGlassBackground(this, !day);
    }

    // ---------------- 内部 ----------------

    /**
     *
     * <p><b>不碰系统小部件视图</b>：那是别的进程画的，我们没有权力也不该给它换色。
     * <b>只改壳</b>——用户口径说的「小组件透明底」指的是我们给它的那块壳。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        flyLook = true;
        setBackgroundResource(SoftGlassScheme.cardGlassRes(mode));
        PagePanelStyle.markSoftGlassSurface(this);
        Resources res = getResources();
        titleView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        emptyView.setTextColor(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
    }

    /**
     *
     * <p>小部件壳的底就刷在它自己身上（没有内容根），因此返回 {@code this}。
     *
     * @return 卡片底所在的视图
     */
    public View glassSurface() {
        return this;
    }

    /**
     *
     * @return 标题视图
     */
    public TextView primaryText() {
        return titleView;
    }

    private int backdropAlpha = CardBackdropOpacity.ALPHA_PLAIN;

    private Drawable blurredBase;

    @Override
    public boolean isSoftGlassLook() {
        return flyLook;
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (!flyLook) {
            return;   // 非 柔和玻璃 外观的底是既有浅 / 深选择器，本轮的自适应不碰它
        }
        if (this.backdropAlpha == alpha && java.util.Objects.equals(this.blurredBase, blurredBase)) {
            return;
        }
        this.backdropAlpha = alpha;
        this.blurredBase = blurredBase;
        setBackground(CardGlassBackdrop.build(getResources(), !day, alpha, blurredBase));
    }

    /** 换一段空状态文字：先把旧的系统视图摘掉（留着会盖住文字）。 */
    private void showEmpty(int textRes) {
        showEmptyText(getResources().getString(textRes));
    }

    private void showEmptyText(CharSequence text) {
        clearHostView();
        emptyView.setText(text);
        emptyView.setVisibility(VISIBLE);
    }

    /** 摘掉系统视图并把引用清空；没有时静默。 */
    private void clearHostView() {
        if (hostView == null) {
            return;
        }
        slot.removeView(hostView);
        hostView = null;
    }

    /** 点按 / 确认键统一走一个出口：磁贴自己不认识选择器。 */
    private OnClickListener forwarding() {
        return new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (activateListener != null) {
                    activateListener.onClick(v);
                }
            }
        };
    }

    /** 建文本行：字号取 dimens 字号档，颜色统一交给 {@link #setDayNightMode(int)}。 */
    private TextView newText(int textSizeDimen, boolean bold) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(textSizeDimen));
        view.setGravity(Gravity.CENTER);
        if (bold) {
            view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return view;
    }
}
