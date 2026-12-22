package com.lykeke.launcher.floatball;

import android.content.Context;
import android.content.res.Resources;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.pip.VirtualDisplayView;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <hr>
 * 用户直接否掉：「我始终不明白这个悬浮窗有什么必要性，又不是挂载第三方小部件，
 * 只是选在那里一个图标而已，我需要点图标切换程序不会在桌面自己点吗」。
 * 他说得对：一个和桌面图标重复的东西没有存在价值。<b>窗里必须是那个应用的真实画面。</b>
 *
 * <p><b>画面怎么来</b>：<b>不新建任何建屏或注入逻辑</b>——画面控件用既有的
 * {@link VirtualDisplayView}（带圆角遮挡的 {@code SurfaceView}），建屏 / 装 App / 注触摸
 * 全部由 {@code pip/VirtualDisplayController} 的现成实现负责。本类只管三件事：
 * <ol>
 *   <li>把画面控件摆进窗里；</li>
 *   <li>在画面之外叠一层「状态层」——加载中 / 打不开 / 系统版本太低 / 没平台签名；</li>
 *   <li>在标题栏右侧显示「只能看」小徽标（拿不到注入权限时）。</li>
 * </ol>
 *
 * <p><b>为什么状态层是叠在画面上而不是替换画面</b>：{@code SurfaceView} 的内容由合成端
 * 单独贴，一旦把控件从树上摘下再插回，surface 会被销毁重建，虚拟屏就得跟着重建一次
 * （里头的应用会回到它自己的桌面）。所以四件事都在同一棵树上切换显隐：
 * 画面控件始终在，只是被状态层盖住；状态层 {@code GONE} 时露出的就是真画面。
 *
 * <p><b>「只能看」不许假装</b>：注入通道（{@code INJECT_EVENTS}）拿不到时，本类
 * 在标题栏右侧挂一枚小徽标并把整块的 {@code contentDescription} 改成一句人话。
 * 用户点画面不会有任何反应——但界面上写着为什么，这比「点了没反应」诚实。
 *
 * {@link SoftGlassScheme#ROLE_PAGE_BG}，与正文台面同色——台面与状态层之间不再出现一条
 * 明显色差（那正是「像一块黑板」的另一半原因）。圆角遮挡弧也跟着换色。
 */
final class LiveScreenPane extends FrameLayout {

    /** 画面与状态层之间的圆角半径（dp）：与 {@link VirtualDisplayView} 默认档一致。 */
    private static final int CORNER_DP = 12;

    /** 状态层的内边距（dp）。 */
    private static final int STATE_PADDING_DP = 16;

    /** 「只能看」徽标的横向内边距（dp）。 */
    private static final int BADGE_PADDING_H_DP = 8;

    /** 状态层那句话最多几行：窗高只有 480dp，给画面留出空间，超出靠换行仍能读全。 */
    private static final int STATE_MAX_LINES = 5;

    /** 画面区控制器出口（装配层实现；本类不碰虚拟屏）。 */
    interface Listener {

        /**
         * Surface 就绪：把这块 surface 交给虚拟屏。
         *
         * @param holder 画面控件的 SurfaceHolder
         */
        void onSurfaceReady(android.view.SurfaceHolder holder);

        /** Surface 没了（窗口被摘 / 控件被回收）：调用方必须释放虚拟屏。 */
        void onSurfaceGone();

        /**
         * 画面上的触摸（已经由画面控件换算成「相对画面左上角」的像素）。
         *
         * @param action 三档动作（{@code IVirtualDisplayController#ACTION_*}）
         * @param localX 画面内 x
         * @param localY 画面内 y
         */
        void onTouch(int action, float localX, float localY);

        /** 用户在状态层点了「整屏打开」。 */
        void onOpenFullScreenRequested();

        /**
         *
         * <p>外壳靠它显隐正文台面上的焦点框：焦点停在画面里时必须看得出
         * 「现在在画面里」（无触摸屏车机上方向键是唯一入口）。
         *
         * @param focused 是否已获得焦点
         */
        void onContentFocusChanged(boolean focused);
    }

    private final VirtualDisplayView screen;
    private final LinearLayout stateBox;
    private final TextView stateText;
    private final TextView fullScreenButton;
    private final TextView viewOnlyBadge;
    private Listener listener;

    LiveScreenPane(Context context) {
        super(context);
        setClipToPadding(false);

        screen = new VirtualDisplayView(context);
        screen.setFocusable(false);
        // 圆角遮挡弧的颜色必须与台面同色，否则四角会露出一圈异色。
        // 立刻调 applyTextColors 按当档重刷一次——与浮窗外壳同一套口径
        // （「未判定按日间」，冷启动第一帧不许先黑再闪白）。
        screen.setCornerColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_PAGE_BG, 0));
        addView(screen, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        screen.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (listener != null) {
                    listener.onContentFocusChanged(hasFocus);
                }
            }
        });

        stateBox = buildStateBox(context);
        addView(stateBox, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));

        viewOnlyBadge = buildViewOnlyBadge(context);
        // 徽标压在画面右上角，不占布局位（窗本来就窄，再多一行会把画面挤没）
        LayoutParams badgeParams = new LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        badgeParams.rightMargin = dp(STATE_PADDING_DP);
        badgeParams.topMargin = dp(STATE_PADDING_DP);
        addView(viewOnlyBadge, badgeParams);
        viewOnlyBadge.setVisibility(GONE);

        stateText = (TextView) stateBox.getChildAt(0);
        fullScreenButton = (TextView) stateBox.getChildAt(1);
    }

    /** 状态层：一句人话 + 一枚「整屏打开」退路。 */
    private LinearLayout buildStateBox(Context context) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(STATE_PADDING_DP), dp(STATE_PADDING_DP),
                dp(STATE_PADDING_DP), dp(STATE_PADDING_DP));
        // 底层是 SurfaceView，它会在这块窗口上「打个洞」让合成端自己贴帧；
        // 洞没被填上时窗口外的桌面内容会透进来（本环境实测：降级文案底下透出桌面的天气卡）。
        // 状态层必须自带一块**不透明**的底把洞盖住，否则提示看起来像浮在半透明玻璃上。
        box.setBackgroundColor(SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_PAGE_BG, 0));

        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        text.setGravity(Gravity.CENTER);
        // 一句人话要能换行：窗口只有 360dp 宽，单行会把「…can't fit」截成半句
        text.setSingleLine(false);
        text.setMaxLines(STATE_MAX_LINES);
        text.setFocusable(false);
        box.addView(text, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView open = new TextView(context);
        open.setText(R.string.overlay_window_open_fullscreen);
        open.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        open.setGravity(Gravity.CENTER);
        open.setSingleLine(true);
        open.setBackgroundResource(R.drawable.bg_chip_normal);
        open.setFocusable(true);
        // setOnClickListener，是「可点条目」。设了它之后手指第一下只会把触摸态焦点抢过来、
        // performClick() 被跳过（framework：View.onTouchEvent 的 focusTaken 分支），
        // 点「整屏打开」没反应。方控不受影响：focusable=true 就足以进焦点遍历。
        open.setClickable(true);
        open.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) {
                    listener.onOpenFullScreenRequested();
                }
            }
        });
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        openParams.topMargin = dp(STATE_PADDING_DP);
        open.setVisibility(GONE);
        box.addView(open, openParams);
        return box;
    }

    /** 「只能看」小徽标：一枚窄胶囊，压在画面右上角。 */
    private TextView buildViewOnlyBadge(Context context) {
        TextView badge = new TextView(context);
        badge.setText(R.string.overlay_window_view_only);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        badge.setSingleLine(true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(BADGE_PADDING_H_DP), 0, dp(BADGE_PADDING_H_DP), 0);
        badge.setBackgroundResource(R.drawable.bg_chip_normal);
        badge.setFocusable(false);
        badge.setClickable(false);
        return badge;
    }

    /** 装配出口。 */
    void setListener(Listener listener) {
        this.listener = listener;
        screen.setListener(listener == null ? null : new VirtualDisplayView.Listener() {
            @Override
            public void onSurfaceReady(android.view.SurfaceHolder holder) {
                LiveScreenPane.this.listener.onSurfaceReady(holder);
            }

            @Override
            public void onSurfaceGone() {
                LiveScreenPane.this.listener.onSurfaceGone();
            }

            @Override
            public void onTouch(int action, float localX, float localY) {
                LiveScreenPane.this.listener.onTouch(action, localX, localY);
            }
        });
    }

    /**
     * 显示「画面正在跑」：状态层收起，露出底下的真画面。
     *
     * <p><b>状态层必须整块 {@code GONE}</b>（不是 {@code INVISIBLE}）：它是 {@code SurfaceView}
     * 之上的一个 {@code LinearLayout}，留着占位会把画面盖住——用户就只看得到底色。
     *
     * @param touchable 能不能点。为 false 时标题栏右侧亮出「只能看」徽标
     */
    void showLive(boolean touchable) {
        stateBox.setVisibility(GONE);
        viewOnlyBadge.setVisibility(touchable ? GONE : VISIBLE);
        setContentDescription(touchable ? null : getResources()
                .getString(R.string.overlay_window_view_only_hint));
        // 能点时画面控件要吃触摸；不能点时把它置为不可点，事件自然落到外层窗口上
        screen.setFocusable(touchable);
        screen.setClickable(touchable);
    }

    /**
     * 显示一句「为什么看不到画面」并亮出「整屏打开」这条退路。
     *
     * @param reason  人话原因（来自 {@code LiveScreenTier} 对应的资源串或平台层）
     * @param retryable 是否给「整屏打开」按钮（只在确实选了应用时才给）
     */
    void showUnavailable(CharSequence reason, boolean retryable) {
        stateBox.setVisibility(VISIBLE);
        stateText.setText(reason == null ? "" : reason);
        fullScreenButton.setVisibility(retryable ? VISIBLE : GONE);
        viewOnlyBadge.setVisibility(GONE);
        setContentDescription(reason);
        screen.setFocusable(false);
        screen.setClickable(false);
    }

    /** 画面已经建好、但还没画出第一帧（或正在换应用）。 */
    void showLoading() {
        showUnavailable(getResources().getString(R.string.overlay_window_live_loading), false);
        viewOnlyBadge.setVisibility(GONE);
    }

    /** 画面此刻是不是处于「能看」状态（诊断与单测核对用）。 */
    boolean isLive() {
        return stateBox.getVisibility() != VISIBLE;
    }

    /** 「只能看」徽标此刻是否亮着。 */
    boolean viewOnlyShown() {
        return viewOnlyBadge.getVisibility() == VISIBLE;
    }

    /** 状态层此刻那句话。 */
    CharSequence stateText() {
        return stateText.getText();
    }

    /** 把焦点交给画面（方向键进来时按确认键就等同点它）。 */
    void focusScreen() {
        screen.requestFocus();
    }

    /**
     * 底与字色统一取既有令牌（按档）。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * 原来 {@code buildStateBox} 把它的底<b>写死成日间档</b>（mode 0），
     * 而状态层是 {@code MATCH_PARENT}——它<b>整个盖住正文</b>。
     * 于是夜间档下这一块是**白底 + 浅字**（字走 {@link #applyTextColors} 的夜间档），
     * 白字压白底＝看不见；日档下又是白底 + 深字，看得见。
     * 也就是说：**夜间档的浮窗正文读不出来**。
     * 现在这层的底跟着 {@code applyTextColors} 的档位一起换。
     *
     * @param mode 日夜档（未判定按日间）
     */
    void applyTextColors(Resources res, int mode) {
        int color = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        stateText.setTextColor(color);
        fullScreenButton.setTextColor(color);
        viewOnlyBadge.setTextColor(color);
        screen.setCornerColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_PAGE_BG, mode));
        stateBox.setBackgroundColor(SoftGlassScheme.color(res, SoftGlassScheme.ROLE_PAGE_BG, mode));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
