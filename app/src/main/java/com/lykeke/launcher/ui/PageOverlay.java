package com.lykeke.launcher.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.desktop.DockBarController;
import com.lykeke.launcher.desktop.DockBarWindowApplier;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 * 全屏页面弹层（UI 层）。
 *
 * <p>五个座舱页面（空调面板 / 桌面壁纸 / 音乐全屏 / 驾驶模式 / 定时任务）
 * 都从这里进出，不再各自新增 Activity：弹层是一个铺满屏幕的 Dialog，
 * 返回键天然关闭它，不需要每个宿主 Activity 抄一遍 onBackPressed。
 *
 * <p>硬性规则：任何入口在打开页面前都必须过 {@link FeatureAccess}（能力门）。
 * 能力缺失时打开 {@code view_feature_disabled}：界面保留、控件置灰、给出人话说明。
 * 入口按钮本身也会置灰，但仍然可点——点下去要告诉用户为什么不行，不能静默失灵。
 */
public final class PageOverlay {

    /** 页面工厂：用 {@code inflate(context, layoutId, null)} 造出整页视图，布局宽高由 XML 决定。 */
    public interface PageFactory {
        View create();
    }

    /**
     * 需要自己看按键的页面实现的旁路接口（F13 方控诊断）。
     *
     * <p>Dialog 是独立窗口，按键不会回到宿主 Activity，所以抓键只能挂在 Dialog 上：
     * {@code Dialog.dispatchKeyEvent} 第一步就调 {@code mOnKeyListener}，
     * 不依赖焦点、不依赖 ROM 是否给页面内视图焦点。
     *
     * <p>为什么不用 {@code setFocusable + requestFocus}：各家固件给 Dialog 内视图的焦点
     * 策略不一致，两套并存没有意义，只留 AOSP 保证的那一套。
     *
     * <p>不实现本接口的页面零影响：{@link #show} 只对实现了的页面挂监听。
     */
    public interface KeySink {
        /**
         * @param keyCode {@code KeyEvent} 键码
         * @param event   原始事件（含 action / repeat）
         * @return true 表示本页已消费，Dialog 不再走默认处理；返回 false 交还 Dialog
         *         （BACK 必须返回 false，否则弹层关不掉）
         */
        boolean onKeyFromOverlay(int keyCode, KeyEvent event);
    }

    /**
     *
     * <p>顶栏关闭、系统 BACK、Dialog dismiss、被新弹层替换、宿主销毁及准入撤销
     * 均会触发一次幂等通知，确保会话资源不泄漏。
     */
    public interface OverlayLifecycle {
        /** 弹层关闭时回调（主线程调用，幂等）。 */
        void onOverlayClosed();
    }

    /**
     */
    public interface ResumeCheck {
        /**
         * 宿主回到前台时复核准入。
         *
         * @return true 继续保持显示；false 表示准入已撤销，由弹层立即关闭
         */
        boolean onHostResumeCheck();
    }

    /** 页面自带关闭按钮时为 false；面板类页面由弹层统一在右上角补一个「返回」。 */
    private static final int CLOSE_BUTTON_HEIGHT_DP = 44;

    private final Activity host;
    private final ICapabilityGate gate;
    private Dialog dialog;
    private View activePage;
    private int activeFeature = -1;

    public PageOverlay(Activity host) {
        this(host, EffectiveGate.get());
    }

    /** 便于单测与替换能力门实现。 */
    public PageOverlay(Activity host, ICapabilityGate gate) {
        this.host = host;
        this.gate = gate;
    }

    /**
     * 绑定入口：置灰但不静默。
     *
     * @param entry           入口视图（按钮 / 卡片）
     * @param businessFeature {@link com.lykeke.launcher.domain.FeatureFlags} 业务功能点
     * @param hostClose       页面自身没有关闭按钮时传 true，由弹层补「返回」
     * @param factory         页面工厂
     */
    public void bind(View entry, final int businessFeature, final boolean hostClose,
                     final PageFactory factory) {
        if (entry == null) {
            return;
        }
        entry.setAlpha(FeatureAccess.canOpen(businessFeature, gate) ? 1f : FeatureAccess.DISABLED_ALPHA);
        entry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(businessFeature, factory, hostClose);
            }
        });
    }

    /**
     * 打开页面；能力不足时打开不可用占位页。
     *
     * @return 弹层是否显示了出来
     */
    public boolean open(int businessFeature, PageFactory factory, boolean hostClose) {
        if (host == null || host.isFinishing()) {
            return false;
        }
        // 替换已有弹层前先走统一关闭，确保旧页会话立刻释放且不与新页叠加
        close();
        View page;
        boolean closable;
        boolean authorized = FeatureAccess.canOpen(businessFeature, gate);
        if (authorized) {
            page = factory == null ? null : factory.create();
            closable = hostClose;
        } else {
            page = disabledPage(businessFeature);
            closable = false;
        }
        if (page == null) {
            return false;
        }
        show(page, closable, authorized ? businessFeature : -1);
        return true;
    }

    public boolean isOpen() {
        return dialog != null && dialog.isShowing();
    }

    public void close() {
        Dialog current = dialog;
        View page = activePage;
        dialog = null;
        activePage = null;
        activeFeature = -1;
        notifyPageClosed(page);
        if (current != null) {
            try {
                current.dismiss();
            } catch (RuntimeException ignored) {
                // 宿主销毁或窗口已摘除时忽略 dismiss 异常，生命周期通知已在前完成
            }
        }
    }

    /** 供宿主精简调用的空安全恢复复核入口。 */
    public static void resume(PageOverlay overlay) {
        if (overlay != null) {
            overlay.onHostResume();
        }
    }

    /** 供宿主精简调用的空安全关闭入口。 */
    public static void close(PageOverlay overlay) {
        if (overlay != null) {
            overlay.close();
        }
    }

    /**
     *
     * @return true 表示继续保持或无页面打开；false 表示准入已撤销并已关闭弹层
     */
    public boolean onHostResume() {
        if (dialog == null && activePage == null) {
            return true;
        }
        if (activeFeature != -1 && !FeatureAccess.canOpen(activeFeature, gate)) {
            close();
            return false;
        }
        if (activePage instanceof ResumeCheck && !((ResumeCheck) activePage).onHostResumeCheck()) {
            close();
            return false;
        }
        return true;
    }

    /** 供同包单测注入当前活跃状态，验证旧 Dialog 回调不会误关新页。 */
    void bindActiveForTest(Dialog currentDialog, View page, int feature) {
        this.dialog = currentDialog;
        this.activePage = page;
        this.activeFeature = feature;
    }

    /** 供同包单测与 Dialog 监听共同调用的结束处理：仅当身份匹配当前 dialog 时才关闭。 */
    boolean handleDialogEnded(DialogInterface source) {
        if (source == null || dialog != source) {
            return false;
        }
        View page = activePage;
        dialog = null;
        activePage = null;
        activeFeature = -1;
        notifyPageClosed(page);
        return true;
    }

    private static void notifyPageClosed(View page) {
        if (page instanceof OverlayLifecycle) {
            ((OverlayLifecycle) page).onOverlayClosed();
        }
    }

    // ---------------- 内部 ----------------

    /** 能力缺失占位页：文案来自能力门，「了解详情」= 收起本层，回到上一层。 */
    private View disabledPage(int businessFeature) {
        View view = LayoutInflater.from(host).inflate(R.layout.view_feature_disabled, null);
        TextView reason = (TextView) view.findViewById(R.id.tvFeatureReason);
        if (reason != null) {
            reason.setText(FeatureAccess.reasonOf(businessFeature, gate));
        }
        view.setAlpha(0.62f);
        View detail = view.findViewById(R.id.btnFeatureDetail);
        if (detail != null) {
            detail.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                }
            });
        }
        return view;
    }

    /**
     *
     * <p><b>改前的结构</b>：{@code shell} 自己带一层 {@code overlay_scrim}
     * （80% 不透明深色），铺满整屏；页面坐在那层深色遮罩上面。
     * 于是整屏被压成一片深色，页面读作「一块贴在深色板上的东西」——
     * 跟桌面卡片（近透明玻璃）完全不是一种材质。
     *
     * <p><b>现在的结构</b>（三层）：
     * <ol>
     *   <li><b>shell</b>：透明，不带任何底；</li>
     *   <li><b>scrim</b>：一块<b>与页面同尺寸同位置</b>的遮罩——
     *       它只压<b>页面背后那一层</b>（壁纸 / 桌面卡片），页面以外的桌面原样透出；</li>
     *   <li><b>page</b>：页面本体，底是<b>玻璃</b>（与桌面卡片、Dock 同一套材质）。</li>
     * </ol>
     *
     * <p><b>为什么遮罩要缩到页面那么大</b>：遮罩的作用是「把页面后面那层压暗，
     * 让页面浮起来」；铺满整屏则把整块桌面都压暗了——
     * 那是「另开一层深色板」，不是「浮层」。用户点名的第 2 条就是这一条。
     */
    private void show(View page, boolean withCloseButton, int feature) {
        FrameLayout shell = new FrameLayout(host);
        // shell 本身透明：遮罩另有其位（只压页面背后那一层）
        shell.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        boolean glass = applyGlass(page);
        shell.addView(scrimBehind(page), scrimParams(page));
        shell.addView(page, shellParams(page));
        if (withCloseButton) {
            shell.addView(closeButton());
        }
        final Dialog created = new Dialog(host);
        dialog = created;
        activePage = page;
        activeFeature = feature;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(shell);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(DialogInterface d) {
                handleDialogEnded(created);
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                handleDialogEnded(created);
            }
        });
        bindKeySink(page);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            // Dialog 窗口默认带一层不透明的 {@code windowBackground}（主题里的 @color/bg），
            // 它会把整个弹层窗口填成一块实色板——于是「玻璃页面」读作「一块深色板」，
            // 页面以外的那层桌面也被这一层盖住了。��这里清成透明，
            // 玻璃与遮罩才看得见，页面以外的桌面也原样透出。
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            //
            // 改前是 0.55：整个桌面（连同页面以外的壁纸）都被系统再压一层暗，
            // 于是「二级窗口」读作「另开了一个暗场」，跟桌面卡片完全不是一套。
            // 现在遮罩已经缩到页面那么大、页面本体又是玻璃，
            // 窗口这一层只需极轻的一点点（0.18）把「背后还有东西」这件事交代清楚。
            window.setDimAmount(glass ? 0.18f : 0.30f);
            keepSystemBarsHidden(window);
            // 详见 KeyboardCompensation 的类注释。
            KeyboardCompensation.bind(shell, page);
        }
        dialog.show();
        // 要单独订阅一次全局焦点回调，液态玻璃的移动高光才跟着弹层里的焦点走。
        if (window != null) {
            GlassFocusGlow.watch(window.getDecorView());
            GlassFocusGlow.refresh(window.getDecorView());
        }
    }

    /**
     * 页面背后那一层的遮罩：一块与页面同尺寸的半透明深色。
     *
     * <p><b>颜色与 alpha</b>：取既有 {@code overlay_scrim} 令牌（{@code #CC05080E}），
     * 但<b>只取它的色相、alpha 减半</b>——铺满整屏时 80% 压得住，
     * 缩到页面那么大之后 80% 会把页面底下那一块壁纸压成死黑，
     * 玻璃的通透感又没了。减半之后仍压得住底，又留得住壁纸的细节。
     *
     * <p><b>为什么可以自己改 alpha</b>：遮罩的 alpha 是<b>这一层自己的强度</b>，
     * 不是色板里的一个语义色；色相与色相一致，RGB 一个字节不动。
     */
    private View scrimBehind(View page) {
        View scrim = new View(host);
        int base = host.getResources().getColor(R.color.overlay_scrim);
        int alpha = (base >>> 24) / 2;
        scrim.setBackgroundColor(CardGlassBackdrop.withAlpha(base, alpha));
        scrim.setFocusable(false);
        scrim.setFocusableInTouchMode(false);
        scrim.setClickable(false);
        return scrim;
    }

    /** 遮罩与页面同尺寸同位置（因此只压页面背后那一层）。 */
    private FrameLayout.LayoutParams scrimParams(View page) {
        ViewGroup.LayoutParams lp = page.getLayoutParams();
        int width = lp != null ? lp.width : ViewGroup.LayoutParams.MATCH_PARENT;
        int height = lp != null ? lp.height : ViewGroup.LayoutParams.MATCH_PARENT;
        return new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
    }

    /**
     *
     * <p><b>为什么走 {@link PageGlassSurface}</b>：那是页面级玻璃底的唯一入口，
     * 与桌面卡片、与 Dock 走<b>同一套材质</b>（近透明底 + 模糊底 + 1dp 发丝边
     *
     *
     * <p><b>为什么（根因）</b>：页面自己那层玻璃是 {@link PageGlassBinder} 铺的，
     * 它带着「布局跑完再补刷一次模糊底」；本方法在 {@code show()} 里又铺一遍——
     * 那一刻页面刚被 {@code addView} 进弹层、<b>还没量过尺寸</b>，
     * 于是这一次铺的是<b>没有模糊底</b>的玻璃（{@code blurredBaseFor} 量不到宽高），
     * 正好把页面自己那层<b>带模糊底</b>的玻璃整个盖掉。
     *
     * 边缘能量只有基线的 2.5~5.8 倍（该糊平的地方没糊平）；
     * 而关于页（同一批改的）底下是<b>糊的</b>——差别就在这一层有没有被覆掉。
     *
     * <p><b>判据</b>：页面自己的背景**已经是玻璃**（{@code LayerDrawable}，
     * 由 {@link PageGlassSurface#build} 造的）就不覆。
     * 判据落在「底是谁铺的」上，与 {@link #hasOpaqueOwnBackground} 同一口径：
     * 由**铺底的那一处**自己打标记，弹层只认标记。
     *
     * @param page 页面本体
     * @return true 表示玻璃底真的铺上去了
     */
    private boolean applyGlass(View page) {
        if (page == null) {
            return false;
        }
        int mode = PageNightMode.mode();
        boolean night = mode == 1;
        View contentRoot = page instanceof android.view.ViewGroup
                ? ((android.view.ViewGroup) page).getChildAt(0) : null;
        //
        // 「系统设置直达」那一屏自己铺了**规范页根底**（`sg_page_bg_*`）——
        // 它的说明行不许直接压在壁纸上（§1.2 / §1.3）。改前本方法无条件
        // `setBackground` 把那一层换成近透明玻璃，于是壁纸又从底下透出来，
        // 那一行字又压回橙色车头上（实测：说明行所在区均值从 (44.7,47.3,61.3)
        // 变成透出车身的颜色）。
        //
        // **判据**：页面自带一个**不透明**的背景（`getBackground()` 非 null 且
        // 那个背景是纯色底），就说明这一页自己管底——不覆。
        // 页面没有底（大多数弹层页）时照旧铺玻璃。
        if (hasOpaqueOwnBackground(page)) {
            return false;
        }
        // 否则这一次铺的（无模糊底的）玻璃会把页面自己那层带模糊底的盖掉。
        if (ownsGlassBackground(page)) {
            return true;
        }
        //
        // 改前是本类自己 build + blurredBaseFor + 手铺两层：那一刻页刚 inflate 完、
        // 宽高还是 0，模糊底恒为 null，于是弹层页面同样停在「无模糊底」那一档
        // （音乐页那个缺陷的同一个根因，只是这里一直没人量过）。
        // 两层都铺的理由照旧：布局根在 XML 里自带 @color/sg_page_bg_day（白），
        // 只铺一层会被那层整个盖住（实测：白底变深底）。
        return PageGlassSurface.apply(page, contentRoot, night);
    }

    /**
     *
     * <p><b>为什么要有这一条</b>：页面自己那层玻璃是 {@link PageGlassBinder} 铺的，
     * 它带着「布局跑完再补刷一次模糊底」；弹层在 {@code show()} 里若再铺一遍，
     * 那一刻页面还没量过尺寸 → 这一次铺的是<b>没有模糊底</b>的玻璃，
     * 正好把带模糊底的那层整个盖掉（实测：存储清理页玻璃底下是清晰的车身）。
     *
     * <p><b>判据落在「谁铺的底」上</b>（与 {@link #hasOpaqueOwnBackground} 同一口径）：
     * 由**铺底的那一处**自己打标记（{@code ui/PageGlassSurface} 铺完就打），
     * 弹层只认标记——不靠「底长什么样」去猜。
     *
     * @param page 页面本体
     * @return true 表示页面自带玻璃底，弹层不该覆它
     */
    private static boolean ownsGlassBackground(View page) {
        Object tag = page.getTag(R.id.tag_owns_glass);
        return tag instanceof Boolean && (Boolean) tag;
    }

    /**
     * 页面自己有没有铺一块<b>不透明</b>的底。
     *
     * <p><b>为什么只看「不透明」</b>：页面自己铺的底有两种可能——
     * ① **规范页根底 / 规范底 + 玻璃**（`sg_page_bg_*` 或
     *    `PagePanelStyle#applyOpaqueGlassPanel` 那种 LayerDrawable）——
     *    那一页自己管底，弹层不该覆它；
     * ② **近透明玻璃**——那还是弹层该管的（弹层的职责就是给页面铺玻璃）。
     *
     * <p><b>怎么判「不透明」</b>：
     * <ul>
     *   <li>{@code ColorDrawable} → 看它的 alpha 是不是 255；</li>
     *   <li>{@code LayerDrawable} → 看**第一层**（底那一层）是不是不透明
     *       （`applyOpaqueGlassPanel` 铺的就是「规范底 + 玻璃三层 + 顶高光」，
     *       规范底在最底下）；</li>
     *   <li>其它 → 视为「页面没自己管底」，弹层照旧铺玻璃。</li>
     * </ul>
     *
     * @param page 页面本体
     * @return true 表示页面自带不透明底，弹层不该覆它
     */
    private static boolean hasOpaqueOwnBackground(View page) {
        // 主判据：**铺底的那一处自己打的标记**（`PagePanelStyle#applyOpaqueGlassPanel`
        // 铺完就 `setTag(R.id.tag_owns_background, TRUE)`）。
        // 判据落在「谁铺的底」上，而不是「底长什么样」——
        // 规范底是 ColorDrawable、「规范底 + 玻璃」是 LayerDrawable，
        // 靠类型认要认两种（漏一种就漏一块面板，实测踩过）。
        Object tag = page.getTag(R.id.tag_owns_background);
        if (tag instanceof Boolean) {
            return (Boolean) tag;
        }
        // 兜底：没打标记但背景是已知的不透明底（老页面直接 setBackgroundColor 铺的）
        android.graphics.drawable.Drawable bg = page.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable) {
            return ((android.graphics.drawable.ColorDrawable) bg).getAlpha() == 255;
        }
        return false;
    }

    /**
     *
     * <p><b>为什么必须单独贴一遍</b>：弹层是 {@code new Dialog(host)}，它拿到的是一块
     * <b>独立的 Window</b>，不是宿主 Activity 视图树的一部分。宿主的
     * {@code ImmersiveActivity} 只把标志位写在自己的 decorView 上，管不到这块新窗口；
     * 弹层一获得焦点，系统就按<b>弹层</b>的标志位（没有）重新评估，底部三键原样回来。
     * 修法因此只有一条：把同一组标志位也写给弹层的 decorView。
     *
     * <p><b>只写这一处、只用一套常量</b>：标志位组合与能力门判定全部复用既有实现——
     * {@link DockBarWindowApplier#applyToWindow} 与
     * {@link DockBarController#canHideSystemBars}，本类不复制常量、不判断系统版本。
     *
     * <p><b>为什么选「先问能力门再贴」而不是给能力门加 Window 重载</b>：能力门
     * {@link DockBarController} 的 {@code WindowApplier} 契约以 {@code Activity} 为参数，
     * 给它加 {@code Window} 重载等于让 domain 层认识 {@code android.view.Window}，
     * 依赖方向会从「ui → domain」翻成「domain → android.view 的窗口细节」，与
     * {@link com.lykeke.launcher.desktop.IDockBarController} 的既有契约语义冲突。因此把判定开成纯函数
     * {@link DockBarController#canHideSystemBars} 由本类复用，窗口写入仍走
     * {@link DockBarWindowApplier}，两侧各归各层。
     *
     * <p><b>关闭时不留副作用</b>：标志位挂在弹层自己的窗口上，弹层销毁即随之消失；
     * 宿主窗口一个字节都没被改过，所以不需要（也不允许）在这里调 {@code showSystemBars}——
     * 那会把宿主的沉浸式一起拆掉。
     *
     * @param window 弹层窗口；调用点已判非 null
     */
    private void keepSystemBarsHidden(Window window) {
        if (DockBarController.canHideSystemBars(gate)) {
            DockBarWindowApplier.applyToWindow(window);
        }
    }

    /**
     * 页面要自己看按键才挂监听；其余页面（空调 / 驾驶模式 / 定时任务…）零影响。 */
    private void bindKeySink(View page) {
        if (!(page instanceof KeySink)) {
            return;
        }
        final KeySink sink = (KeySink) page;
        dialog.setOnKeyListener(new DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(DialogInterface d, int keyCode, KeyEvent event) {
                return sink.onKeyFromOverlay(keyCode, event);
            }
        });
    }

    /**
     *
     * <p><b>实现与实测依据全在 {@link KeyboardCompensation}</b>，本类只负责调用它。
     *
     * <p><b>为什么补偿点落在弹层这一层</b>：本工程带 {@code EditText} 的页面
     * （音乐服务器表单 / 编辑标签 / 云盘设置 / 时钟设置 / 胎压设置 / 应用改名 /
     * 接口侦察过滤框 / 音乐搜索框 / 任务 URL）<b>全部</b>由本弹层承载
     * （{@code PageOverlay#open}），没有第二个出口。
     * 补偿写在<b>弹层这一层</b>，而不是每个表单页各写一遍——
     * 每页各写一遍的话，键盘弹起时十页有十种行为，且新加页面的人不会记得补。
     *
     * 弹层是<b>沉浸式</b>窗口，而 AOSP 的
     * {@code ViewRootImpl#adjustLayoutParamsForCompatibility} 里，
     * 带<b>「布局时隐藏导航栏」那一位系统栏标志位</b>时
     * {@code types &= ~Type.systemBars()}，
     * 于是紧跟着那个 {@code types |= Type.ime()} 的条件<b>永远不成立</b>——
     * 键盘那条 inset 压根不会发给视图树。
     * 实测：{@code sim} 从 {@code #20}（adjustPan）变成 {@code #11}（adjustResize），
     * 但输入框仍在键盘底下，{@code et_music_sources_name} 实测
     * {@code [24,310]-[1256,358]}，与改前逐像素同位）。
     * 真正的补偿必须由弹层自己量键盘上沿并让页面让位，见 {@link KeyboardCompensation}。
     */

    /** 保留页面 XML 里声明的宽高（面板 480dp、整页 match_parent），统一居中显示。 */
    private FrameLayout.LayoutParams shellParams(View page) {
        ViewGroup.LayoutParams lp = page.getLayoutParams();
        int width = lp != null ? lp.width : ViewGroup.LayoutParams.MATCH_PARENT;
        int height = lp != null ? lp.height : ViewGroup.LayoutParams.MATCH_PARENT;
        return new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
    }

    private Button closeButton() {
        Button button = new Button(host);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(CLOSE_BUTTON_HEIGHT_DP), Gravity.TOP | Gravity.END);
        int margin = dp(12);
        lp.setMargins(margin, margin, margin, margin);
        button.setLayoutParams(lp);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setPadding(dp(14), 0, dp(14), 0);
        FrostedPageChrome.styleGlassButton(button, PageNightMode.isNight(), false);
        button.setText(host.getString(R.string.page_back));
        bindCloseButtonTheme(button);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        return button;
    }

    private static void bindCloseButtonTheme(final Button button) {
        final com.lykeke.launcher.theme.IThemeApplier.Listener listener =
                new com.lykeke.launcher.theme.IThemeApplier.Listener() {
                    @Override
                    public void onThemeChanged(com.lykeke.launcher.theme.ThemeColors colors) {
                        FrostedPageChrome.styleGlassButton(button, PageNightMode.isNight(), false);
                    }
                };
        button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                com.lykeke.launcher.theme.ThemeApplier.getInstance().addListener(listener);
                FrostedPageChrome.styleGlassButton(button, PageNightMode.isNight(), false);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                com.lykeke.launcher.theme.ThemeApplier.getInstance().removeListener(listener);
            }
        });
    }

    private int dp(int value) {
        float density = host.getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }
}
