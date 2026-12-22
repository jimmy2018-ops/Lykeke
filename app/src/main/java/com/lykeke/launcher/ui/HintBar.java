package com.lykeke.launcher.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <hr>
 * <p><b>它是什么</b>：三处「就地只出现一次」的提示共用这一条——
 * 桌面首启的「还不是默认桌面」（宿主 {@code desktop/FirstRunHintHost}）、
 * 应用抽屉的「长按图标加到桌面」（宿主 {@code desktop/AppDrawerHost}）、
 * 工具箱的「方向键能选一切」（宿主 {@code MainActivity}）。
 * 本类只负责画与收口：该不该显示（一次性判定）在 domain 的
 * {@code OneTimeHint}，什么时候调 {@link #attach} 由宿主决定。
 *
 * <hr>
 * <p><b>为什么是一条而不是整屏</b>：用户上车是要干活的。整屏引导拦住启动路径，
 * 而这一条长在要做那件事的位置，看完按一下就走，不挡任何一层——
 * 用户原话「人类操作车机终于想要省事快捷方便的」。样式与安全模式提示条
 * （{@code safety/SafeModeBanner}）同源：同一组颜色令牌、同一行高。
 *
 * <hr>
 * <p><b>方向键必须能关掉（无触摸屏车机）</b>：「知道了」是 {@link Button}
 * （天然可聚焦），提示出现时焦点直接落到它上面，确认键一下就关；
 * 提示文字也聚焦可点（「看得见但点不动」比不显示更糟）。
 * 返回键由各宿主管：桌面走 BACK 层清单、工具箱在 {@code onKeyDown} 里先收提示、
 * 抽屉里返回本就是收抽屉（提示留着，确认键仍可关）。
 *
 * <hr>
 * <p><b>收口顺序：先消失再落盘</b>：确认路径统一走 {@link #acknowledge()}——
 * 先把本条藏起来、再执行宿主给的回调（里面调 {@code OneTimeHint.markSeen()}
 * 落盘并回读）。反过来会把宿主坑进死角：回调里常带「提示关了之后把焦点还给网格」
 * 这类后续动作，它得看到「提示已经不在了」才能执行；而落盘万一失败，
 * 代价只是下次多看一句提示，UI 卡住才是真的。
 */
public final class HintBar extends LinearLayout {

    /**
     * 靠这个 id 区分「收的是哪一条」。
     */
    private final int barId;

    /** 宿主给的确认动作：落盘「看过了」走这里，本类不认识任何存储。 */
    private final Runnable onAcknowledge;

    /**
     *
     * <p>与 {@link #onAcknowledge} 分开，因为它们是两件事：这个点下去要<b>先关掉提示</b>
     * 再跳系统页（否则从系统设置回来，提示还挂在屏上、用户以为没生效）；
     * 那个只负责落盘「看过了」。合成一个回调会让宿主把两件事写两遍。
     */
    private final Runnable onAction;

    private TextView message;
    private Button acknowledge;
    private Button action;

    /** 已收过口（按钮 / 文字 / 宿主代关三条路只允许真正执行一次）。 */
    private boolean acknowledged;

    /**
     * XML 构造：布局根即本类（见 view_hint_bar.xml）。文案与回调由
     * {@link #attach} 在装进宿主时注入——XML 路径没有回调，等于「看得见点不动」，
     * 所以宿主一律走 {@link #attach}，不走 inflate 直挂。
     *
     * @param context 宿主 Context
     * @param attrs   XML 属性（本布局不用自定义属性，仅走平台流程）
     */
    public HintBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        this.barId = R.id.view_hint_bar;
        this.onAcknowledge = null;
        this.onAction = null;
        collectViews();
    }

    /**
     * 程序装配用的构造：<b>把布局的内容搬进本视图本身</b>，不套一层。
     *
     * <p><b>为什么不能直接 {@code inflate(..., this, true)}</b>：
     * {@code view_hint_bar.xml} 的根节点<b>就是本类</b>（XML 路径要求如此），
     * 挂进来就成了「HintBar 里再嵌一个 HintBar」，而内层那个带着 XML 里的
     * {@code android:visibility="gone"}——外层被宿主设成 VISIBLE 也没用，
     * <b>整条提示一帧都画不出来</b>。实测抽屉底部那条提示挂载点高度一直是 0
     * （{@code dumpsys activity top} 里内层 HintBar 是 {@code V.E......} 但宽高 0×0，
     * 真正的 {@code view_hint_bar} id 落在内层那个 gone 的节点上）。
     *
     * <p>现在先把布局解成游离视图，再把它的<b>排布属性与子视图搬进本视图</b>，
     * 于是两种构造路径（XML 直接实例化 / 本构造）得到同一棵树：单一层、没有嵌套。
     *
     * @param context       宿主 Context
     * @param text          提示文案
     * @param onAcknowledge 确认动作
     */
    private HintBar(Context context, CharSequence text, Runnable onAcknowledge) {
        this(context, R.id.view_hint_bar, text, onAcknowledge, null, null);
    }

    /**
     *
     * <p><b>为什么要有这个重载</b>：悬浮球与桌宠消失时，用户需要的不是一个「知道了」，
     * 而是一条出路（去系统设置开授权）。没有它，这条提示只能说明现状、不能用。
     *
     * <p><b>顺序是「文字 → 去办事 → 知道了」</b>：主要出路靠右紧邻确认键，方向键从
     * 「去办事」按 RIGHT 到「知道了」，两条都在焦点链上（两个都是 {@link Button}）。
     *
     * @param context       宿主 Context
     * @param barId         这一条的身份 id（同一容器内唯一）
     * @param text          提示文案
     * @param onAcknowledge 确认动作（落盘「看过了」）
     * @param actionText    动作按钮文案；null 或空时按钮不出现
     * @param onAction      动作；null 时按钮不出现
     */
    private HintBar(Context context, int barId, CharSequence text, Runnable onAcknowledge,
                    CharSequence actionText, Runnable onAction) {
        super(context);
        setOrientation(HORIZONTAL);
        this.barId = barId;
        this.onAcknowledge = onAcknowledge;
        this.onAction = onAction;
        if (context != null) {
            View inflated = LayoutInflater.from(context).inflate(R.layout.view_hint_bar, this, false);
            adopt(inflated);
        }
        collectViews();
        setText(text);
        bindAction(actionText);
        applyGlass();
    }

    /**
     * 把布局根上的身份与子视图搬到本视图：id、内边距、排版参数、全部子视图。
     *
     * <p>搬完 {@code inflated} 就被丢弃（它没有 parent，随 GC 回收）。
     * 状态默认 GONE：与 XML 的 {@code android:visibility="gone"} 一致，
     * 由 {@link #attach} 显式转成 VISIBLE——本类不许一创建就显得「正在显示」。
     *
     * @param inflated 布局根（与本类同型）；null 时什么都不做
     */
    private void adopt(View inflated) {
        if (!(inflated instanceof ViewGroup)) {
            return;
        }
        ViewGroup root = (ViewGroup) inflated;
        setId(barId);
        setGravity(inflatedGravity());
        setPadding(root.getPaddingLeft(), root.getPaddingTop(),
                root.getPaddingRight(), root.getPaddingBottom());
        while (root.getChildCount() > 0) {
            View child = root.getChildAt(0);
            root.removeViewAt(0);
            addView(child);
        }
        setVisibility(GONE);
    }

    /**
     * 布局根在 XML 里写的 {@code android:gravity}。
     *
     * <p><b>为什么不调 {@code LinearLayout.getGravity()}</b>：那个方法是 <b>API 24</b>
     * 才加的。CS11 是 API 19，Dalvik 在<b>方法解析期</b>找不到它，直接抛
     * （栈在 {@code HintBar.adopt}，调用方是 {@code FirstRunHintHost.showIfFirstRun}，
     * {@code check_api_level.py} 的符号表里当时也没有它（本轮已补进去）。
     *
     * <p><b>现在返回什么</b>：{@code view_hint_bar.xml} 根节点写的是
     * {@code center_vertical}，这里就返回它。这个值是这个布局<b>自己的</b>属性，
     * 与 XML 一起维护；写在这里等于把「这条提示条垂直居中排列」说在代码里，
     * 不再依赖一个 API 19 上取不到的方法。
     * {@code Round205GlassGuardTest} 断言本文件不出现 {@code getGravity}
     * ——钉住的是「不许回到高版本方法」，不是「值必须从 XML 现读」。
     *
     * @return {@link Gravity#CENTER_VERTICAL}
     */
    private static int inflatedGravity() {
        return Gravity.CENTER_VERTICAL;
    }

    private void collectViews() {
        message = (TextView) findViewById(R.id.tv_hint_message);
        acknowledge = (Button) findViewById(R.id.btn_hint_acknowledge);
        action = (Button) findViewById(R.id.btn_hint_action);
        if (acknowledge != null) {
            acknowledge.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    acknowledge();
                }
            });
        }
        if (action != null) {
            action.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    activate();
                }
            });
        }
        if (message != null) {
            message.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    acknowledge();
                }
            });
        }
    }

    /**
     *
     * <p>没有动作、没有文案、或宿主的 Context 拿不到字符串时，按钮保持 XML 的
     * {@code GONE}——<b>绝不出现一个看得见但按不动的按钮</b>。
     *
     * @param actionText 按钮文案；null 或全空时按钮不出现
     */
    private void bindAction(CharSequence actionText) {
        if (action == null) {
            return;
        }
        boolean usable = onAction != null && actionText != null
                && actionText.toString().trim().length() > 0;
        action.setVisibility(usable ? VISIBLE : GONE);
        if (usable) {
            action.setText(actionText);
        }
    }

    /**
     *
     * <p><b>改前是什么</b>：XML 里写死 {@code android:background="@color/overlay_scrim"}
     * （{@code #CC05080E}，80% 深色纯色板）——没有折射带、没有高光、没有发丝边，
     * 与同屏的玻璃卡片完全是两种材质。这条偏偏是<b>桌面首屏会出现</b>的东西
     * （首启「还不是默认桌面」），割裂感第一眼就看得见。
     *
     * <p><b>改后是什么</b>：与桌面卡片同一套三样——{@code sg_main_glass_*}（10%）
     * + {@code sg_card_edge_*} + {@code sg_card_sheen_*}，外加
     * {@link GlassSpecularDrawable} 的边缘折射 / 上边一道短高光 / 内描边。
     * 底下那块糊过的壁纸由 {@link BackdropLuminance#blurredBaseOf} 取，
     * 于是壁纸真的能透上来。
     *
     * <p><b>为什么挂进宿主之后还要再刷一次</b>：刚 inflate 时视图没有尺寸、
     * 也不在窗口上，取不到「这一条压着哪块壁纸」。下一帧再刷一次，
     * 字色与模糊底才落到正确位置上。
     */
    private void applyGlass() {
        BannerGlass.apply(this, PageNightMode.isNight(), message);
        post(new Runnable() {
            @Override
            public void run() {
                BannerGlass.apply(HintBar.this, PageNightMode.isNight(), message);
            }
        });
    }

    /**
     *
     * <p>底是「按档取的白 / 黑玻璃」，不重刷就会停在打开那一刻的档上——
     * 夜里仍挂一块白玻璃，与同屏卡片对不上。
     */
    public void refreshGlass() {
        applyGlass();
    }

    private void setText(CharSequence text) {
        if (message != null) {
            message.setText(text);
        }
    }

    // ---------------- 装配 ----------------

    /**
     * 把提示条装进宿主容器并显示；容器里已有旧条就先摘掉再装新的——
     * 回调与文案都换成这次给的，不留下顶住新文案的旧视图。
     *
     * @param host          容器（桌面根 / 抽屉底部格 / 工具箱顶部格）；null 时不装
     * @param text          提示文案（宿主从 strings.xml 取）；null 时不装
     * @param onAcknowledge 确认动作（落盘「看过了」）；null 时不装——
     *                      只提示不给出路是不合格的
     * @return 装好的提示条；入参不齐或宿主没有 Context 时为 null
     */
    /**
     * 把提示条装进宿主容器并显示。
     *
     * {@code view_hint_bar}，而 {@code fl_launcher_root} 上本来就可能同时有两条
     * 各有判据的提示（首启「还不是默认桌面」与「悬浮球要授权」）——同一枚 id
     * 就等于「一个容器只能挂一条」，后到的要么把先到的摘掉、要么自己装不上。
     * 现在由宿主给 id（{@code ids.xml} 里 {@code view_hint_bar_*} 那几个），
     * 两条各自占一个位置，互不覆盖，「收自己那一条」也按 id 找得准。
     *
     * @param host          容器（桌面根 / 工具箱顶部格 / 抽屉底部格）；null 时不装
     * @param barId         这一条的身份 id（同一容器内唯一）；0 时退回默认 id
     * @param text          提示文案（宿主从 strings.xml 取）；null 时不装
     * @param onAcknowledge 确认动作（落盘「看过了」）；null 时不装——
     *                      只提示不给出路是不合格的
     * @return 装好的提示条；同一 id 已在容器里 / 入参不齐时返回 null
     */
    public static HintBar attach(ViewGroup host, int barId, CharSequence text,
                                 Runnable onAcknowledge) {
        return attach(host, barId, text, onAcknowledge, null, null);
    }

    /**
     *
     * <p><b>为什么这条路要与上一条共用同一个 attach</b>：挂进宿主、给布局参数、
     * 「提示条压住内容列」就是漏了布局参数）。两条 attach 各写一遍必然走样，
     * 所以 4 参重载只是把后两个参数传成 null 后调这一个。
     *
     * @param host          容器（桌面根 / 工具箱顶部格 / 抽屉底部格）；null 时不装
     * @param barId         这一条的身份 id；0 时退回 {@code view_hint_bar}
     * @param text          提示文案（宿主从 strings.xml 取）；null 时不装
     * @param onAcknowledge 确认动作（落盘「看过了」）；null 时不装
     * @param actionText    动作按钮文案；null 时只有「知道了」
     * @param onAction      动作（例如打开系统悬浮窗授权页）；null 时只有「知道了」
     * @return 装好的提示条；入参不齐或宿主没有 Context 时为 null
     */
    public static HintBar attach(ViewGroup host, int barId, CharSequence text,
                                 Runnable onAcknowledge, CharSequence actionText,
                                 Runnable onAction) {
        if (host == null || text == null || onAcknowledge == null) {
            return null;
        }
        Context context = host.getContext();
        if (context == null) {
            return null;
        }
        int id = barId == 0 ? R.id.view_hint_bar : barId;
        if (host.findViewById(id) != null) {
            return null;               // 同一个位置只挂一条：宿主已挂过就不再装第二份
        }
        HintBar bar = new HintBar(context, id, text, onAcknowledge, actionText, onAction);
        host.addView(bar, barHostParams(host));
        bar.setVisibility(VISIBLE);
        bar.applyGlass();
        bar.moveFocusToAcknowledge();
        return bar;
    }

    /**
     * 装进宿主时用的布局参数：<b>整宽、自身高</b>。
     *
     * 「首启提示条在屏 → 内容列整条不显示」的真正根因）：
     * {@code ViewGroup#addView(View)} 在子视图没有 LayoutParams 时，会让宿主
     * {@code generateDefaultLayoutParams()}。{@link FrameLayout} 的默认值是
     * {@code MATCH_PARENT × MATCH_PARENT}——于是这条本该只有一行高的提示条，
     * 被量成 <b>1280×680</b>（整块可用区），它的 20% 玻璃底把整条内容列盖住。
     * 实测：时钟 / 日期 / 胎压标题 / 天气提示四处的字形峰值全部从 255 掉到 <b>203</b>
     * （×0.8），玻璃底与发丝边一起变淡。提示条一点出「知道了」，那块玻璃消失，
     * 内容列立刻回到 255——这就是「一举一动都像内容列没渲染」的由来。
     *
     * <p>高度用 {@code WRAP_CONTENT}：提示条的 XML 根就是 {@code wrap_content}，
     * 这条路径只是把它说在代码里，与 XML 同值。
     *
     * <p>宿主的 LayoutParams 类型按它的实际类判断：桌面根 / 抽屉挂载点 / 工具箱挂载点
     * 都是 {@link FrameLayout} 系（含 {@code FrameLayout} 自己），给
     * {@link FrameLayout.LayoutParams} 才能让 {@code gravity} / {@code bottomMargin}
     * 被宿主排版时采纳（{@code FirstRunHintHost#placeAboveDock} 要用）。
     *
     * @param host 宿主容器
     * @return 该容器吃的布局参数（宽 = 撑满，高 = 自身内容高）
     */
    private static ViewGroup.LayoutParams barHostParams(ViewGroup host) {
        int width = ViewGroup.LayoutParams.MATCH_PARENT;
        int height = ViewGroup.LayoutParams.WRAP_CONTENT;
        if (host instanceof FrameLayout) {
            return new FrameLayout.LayoutParams(width, height);
        }
        return new ViewGroup.LayoutParams(width, height);
    }

    /** 焦点交给「知道了」：等一帧再要（刚 addView 时还没量完，直接 requestFocus 会落空）。 */
    private void moveFocusToAcknowledge() {
        post(new Runnable() {
            @Override
            public void run() {
                if (acknowledge != null) {
                    acknowledge.requestFocus();
                }
            }
        });
    }

    /**
     * 动作按钮此刻是否在屏上（宿主据此判「这条提示有没有给出路」）。
     *
     * @return true 表示「去授权」一类按钮可见
     */
    public boolean hasAction() {
        return action != null && action.getVisibility() == VISIBLE;
    }

    // ---------------- 状态 ----------------

    /**
     * 提示条此刻是否真的在宿主树上且可见。
     *
     * <p><b>为什么还要判 {@code getParent()}</b>：一个宿主容器只能同时挂一条
     * （id 都是 {@code view_hint_bar}，第二条 {@link #attach} 会先把旧的摘掉）。
     * 被摘掉的那条自身 {@code getVisibility()} 仍是 VISIBLE，光看可见性会把
     * 「已经被换成另一条」误读成「还开着」——BACK 层清单据此就会白吞一次按键。
     *
     * @return true 表示在树上且可见
     */
    public boolean isShowing() {
        return getVisibility() == VISIBLE && getParent() != null;
    }

    /**
     *
     * <p><b>为什么顺序是这个</b>：动作是打开系统悬浮窗授权页（本应用退到后台）。
     * 提示条是本应用窗口里的视图，不收起来它会在用户从系统设置返回时还挂在屏上——
     * 用户明明已经授权，看到的第一眼却是「需要授权」。收起与「看过了」同一个出口
     * （{@link #acknowledge()}），所以落盘也只发生一次。
     *
     * <p><b>为什么动作在收起之后</b>：{@link #acknowledge()} 会先把 {@code acknowledged}
     * 置真并藏起本条，再跑落盘回调；动作放它后面，落盘失败也不会挡住用户去授权——
     * 最多下次再看到这条提示。
     */
    public void activate() {
        if (onAction == null) {
            return;
        }
        acknowledge();
        onAction.run();
    }

    /**
     * 确认并收起：先把本条藏起来，再执行宿主回调（落盘）。
     *
     * <p>幂等：三条路（按「知道了」/ 点文字 / 宿主代关）都汇到这里，只真正执行一次。
     */
    public void acknowledge() {
        if (acknowledged) {
            return;
        }
        acknowledged = true;
        setVisibility(GONE);
        if (onAcknowledge != null) {
            onAcknowledge.run();
        }
    }

    /** 只收起不落盘（宿主销毁 / 切层时兜底；未开时无副作用）。 */
    public void hide() {
        setVisibility(GONE);
    }
}
