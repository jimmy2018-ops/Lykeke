package com.lykeke.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.ClusterLyricOverlay;
import com.lykeke.launcher.cluster.ClusterPositionReset;
import com.lykeke.launcher.cluster.skin.ClusterSkinOverlay;
import com.lykeke.launcher.cluster.skin.ClusterSkinSettings;

/**
 *
 * <hr>
 * <p><b>仪表调试这件事可以是一整块</b>（位置复位 / 字体 / 宽度 / 动效），
 * 本轮只取其中<b>最小的一项</b>：位置复位入口。理由：另外三项要么需要仪表侧配合
 * （本工程拿不到那条通道），要么与既有视觉令牌体系冲突，做了也只是摆一个空开关。
 *
 * <p><b>走既有 {@code cluster/} 逻辑，不新造一套</b>：执行口是
 * {@link ClusterLyricOverlay#resetPosition()}，判定在 {@link ClusterPositionReset}（纯函数）。
 * 本页<b>不持有任何存储</b>、不认识任何落盘键——理由见 {@link ClusterPositionReset} 类头：
 * {@code cluster/} 下本来就没有落盘键，位置是运行时按「投屏中？歌词在显示？」现算的。
 *
 * <hr>
 * <p><b>二次确认是这一页的设计核心</b>：
 * <ol>
 *   <li><b>第一步——说清会重置什么</b>：正文常驻可见（{@code cluster_position_what_body}），
 *       同时说清<b>不会动什么</b>（主题 / 壁纸 / 按键映射 / 定时任务 / Dock 槽位）；</li>
 *   <li><b>第二步——再问一次</b>：点「重置位置」不直接执行，先弹系统 {@code AlertDialog}，
 *       取消是默认焦点，误触代价落在「什么都没发生」那一侧。</li>
 * </ol>
 * 没有「一键静默重置」这条路。
 *
 * <p><b>为什么把确认框做成注入点</b>：本工程没有 Robolectric，{@code AlertDialog} 在 JVM 上
 * 造不出来。抽成 {@link Runnable} 之后，「未确认 → 零改动」这条要求能在 JVM 上直接断言
 * （与 {@code FactoryResetPage} 同一手法）。
 */
public class ClusterPositionPage extends LinearLayout {

    private final Runnable confirmDialog;
    private final Confirmable resetAction;

    private TextView stateText;
    private TextView statusText;
    private Button resetButton;

    private Button skinSwitchButton;
    private TextView skinStatusText;
    private Button skinPreviewButton;
    private SkinSwitchPort skinPort;
    private boolean skinEnabled;
    private ClusterSkinPreviewDialog skinPreviewDialog;
    /**
     *
     * <p>改前这一页只调 {@code applyPageInset}——那一条铺的是不透明实底，
     * 壁纸一点都透不出来，玻璃的模糊底 / 折射 / 发丝边一样也没有，
     */
    private PageGlassBinder glass;

    /**
     * 铺整页玻璃（页根 + 布局根两层），并跟日夜档重铺。
     *
     * <p><b>为什么是 {@link PageGlassBinder} 而不是自己调 {@code PageGlassSurface}</b>：
     * 那一支自带「布局跑完再补刷一次模糊底」与「切档重铺」——
     * 构造期页根宽高是 0，模糊底恒为 null，只自己调一次的话
     */
    private void bindGlass() {
        if (glass == null) {
            glass = new PageGlassBinder(this, R.id.cluster_position_root)
                    .withFrostedGlass()
                    .withAfterApply(new Runnable() {
                        @Override
                        public void run() {
                            applyChromeTheme();
                        }
                    });
        }
        glass.bind();
    }

    private void applyChromeTheme() {
        boolean night = PageNightMode.isNight();
        FrostedPageChrome.refreshFrostedTree(this, night);
        FrostedPageChrome.styleGlassButtons(this, night,
                R.id.btn_cluster_position_close, R.id.btn_cluster_skin_preview);
        FrostedPageChrome.styleGlassButton(resetButton, night, true);
        renderSkinSwitch(skinEnabled);
    }

    /**
     * 三带式皮肤开关执行口（可注入）：页面只认这四个动作，存储与副屏窗口细节全在实现里。
     */
    interface SkinSwitchPort {

        /** 当前落盘的开关状态。 */
        boolean isEnabled();

        /** 写入开关落盘；false 表示写失败。 */
        boolean setEnabled(boolean enabled);

        /** 在副屏上显示皮肤叠加层。 */
        void showOverlay();

        /** 撤掉副屏上的皮肤叠加层。 */
        void hideOverlay();
    }

    /**
     * 复位执行口（可注入）。
     *
     * <p>生产实现只有 {@link ClusterLyricOverlay#resetPosition()} 一处；
     * 单测注入假实现来验「确认之后调了几次」。
     */
    public interface Confirmable {

        /**
         * 执行一次复位。
         *
         * @return 取值见 {@link ClusterPositionReset} 的三个 {@code RESULT_*} 常量
         */
        int reset();
    }

    /**
     * 生产构造：状态与执行都走 {@code cluster/} 既有实现。
     *
     * @param context 宿主 Context
     * @param onClose 关闭回调；null 时页内「返回」隐藏，由弹层右上角兜底
     */
    public ClusterPositionPage(Context context, View.OnClickListener onClose) {
        this(context, onClose, null, new Confirmable() {
            @Override
            public int reset() {
                return ClusterLyricOverlay.resetPosition();
            }
        });
            bindGlass();
    }

    /**
     * 便于单测注入的构造。
     *
     * @param context       宿主 Context；null 时不加载布局（纯 JVM 单测路径）
     * @param onClose       关闭回调
     * @param confirmDialog 二次确认的弹出动作；null 时用系统 {@code AlertDialog}（生产路径）
     * @param resetAction   复位执行口；null 时点了只说「不可用」，不崩
     */
    ClusterPositionPage(Context context, View.OnClickListener onClose,
                        Runnable confirmDialog, Confirmable resetAction) {
        super(context);
        setOrientation(VERTICAL);
        this.confirmDialog = confirmDialog;
        this.resetAction = resetAction;
        if (context != null) {
            LayoutInflater.from(context).inflate(R.layout.page_cluster_position, this, true);
        }
        collectViews();
        PagePanelStyle.applyPageInset(this);
        bindClose(onClose);
        bindReset();
        bindSkin();
        FocusChain.link(this, findViewById(R.id.btn_cluster_position_close), resetButton);
        renderState();
    }

    // ---------------- 版面 ----------------

    private void collectViews() {
        stateText = findViewById(R.id.tv_cluster_position_state);
        statusText = findViewById(R.id.tv_cluster_position_status);
        resetButton = findViewById(R.id.btn_cluster_position_reset);
        skinSwitchButton = (Button) findViewById(R.id.btn_cluster_skin_switch);
        skinStatusText = (TextView) findViewById(R.id.tv_cluster_skin_status);
        skinPreviewButton = (Button) findViewById(R.id.btn_cluster_skin_preview);
    }

    // ---------------- 三带式皮肤开关与主屏预览 ----------------

    private void bindSkin() {
        skinPort = defaultSkinPort();
        renderSkinSwitch(skinPort.isEnabled());
        if (skinSwitchButton != null) {
            skinSwitchButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleSkinSwitch();
                }
            });
        }
        if (skinPreviewButton != null) {
            skinPreviewButton.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSkinPreview();
                }
            });
        }
    }

    private SkinSwitchPort defaultSkinPort() {
        return new SkinSwitchPort() {
            @Override
            public boolean isEnabled() {
                return getContext() != null && ClusterSkinSettings.isEnabled(getContext());
            }

            @Override
            public boolean setEnabled(boolean enabled) {
                return getContext() != null && ClusterSkinSettings.setEnabled(getContext(), enabled);
            }

            @Override
            public void showOverlay() {
                if (getContext() != null) {
                    ClusterSkinOverlay.show(getContext());
                }
            }

            @Override
            public void hideOverlay() {
                ClusterSkinOverlay.hide();
            }
        };
    }

    /**
     * 切换协议（纯逻辑，JVM 可直接单测）：先写落盘，写成功才 show / hide。
     *
     * <p>打开：{@code setEnabled(true)} → {@code showOverlay()}；
     * 关闭：{@code setEnabled(false)} → {@code hideOverlay()}。
     * 写失败不动副屏叠加窗，并如实回读实际开关状态，不把「写失败」显示成「已开启」。
     *
     * @return 界面应当呈现的开关状态
     */
    static boolean applySkinToggle(SkinSwitchPort port, boolean targetEnabled) {
        if (port == null) {
            return false;
        }
        boolean written = port.setEnabled(targetEnabled);
        if (!written) {
            return port.isEnabled();
        }
        if (targetEnabled) {
            port.showOverlay();
        } else {
            port.hideOverlay();
        }
        return targetEnabled;
    }

    /** 点开关：只改两处文案与玻璃样式，不重建控件，焦点留在同一枚按钮上。 */
    void toggleSkinSwitch() {
        SkinSwitchPort port = skinPort != null ? skinPort : defaultSkinPort();
        boolean shown = applySkinToggle(port, !skinEnabled);
        renderSkinSwitch(shown);
    }

    void renderSkinSwitch(boolean enabled) {
        skinEnabled = enabled;
        if (skinStatusText != null) {
            skinStatusText.setText(skinStatusRes(enabled));
        }
        if (skinSwitchButton != null) {
            skinSwitchButton.setText(skinActionRes(enabled));
            FrostedPageChrome.styleGlassButton(skinSwitchButton, PageNightMode.isNight(), false);
        }
    }

    /** 开关下方 12sp 单行状态文案资源 id（默认关 → 已关闭）。 */
    static int skinStatusRes(boolean enabled) {
        return enabled ? R.string.cluster_skin_status_on : R.string.cluster_skin_status_off;
    }

    /** 开关按钮上的动作文案资源 id：当前开 → 关闭；当前关 → 开启。 */
    static int skinActionRes(boolean enabled) {
        return enabled ? R.string.cluster_skin_action_off : R.string.cluster_skin_action_on;
    }

    /** 主屏预览：只叠在主屏弹层之上，不动副屏数据；关闭后焦点回到「预览样式」钮。 */
    void openSkinPreview() {
        Activity host = asActivity(getContext());
        if (host == null || host.isFinishing()) {
            return;
        }
        if (skinPreviewDialog != null && skinPreviewDialog.isShowing()) {
            return;
        }
        skinPreviewDialog = new ClusterSkinPreviewDialog(host, new Runnable() {
            @Override
            public void run() {
                skinPreviewDialog = null;
                focusPreviewButtonAgain();
            }
        });
        skinPreviewDialog.show();
    }

    private void focusPreviewButtonAgain() {
        final Button anchor = skinPreviewButton;
        if (anchor == null) {
            return;
        }
        anchor.post(new Runnable() {
            @Override
            public void run() {
                if (anchor.getWindowToken() == null) {
                    return;
                }
                if (!anchor.requestFocusFromTouch()) {
                    anchor.requestFocus();
                }
            }
        });
    }

    private void bindClose(View.OnClickListener onClose) {
        View close = findViewById(R.id.btn_cluster_position_close);
        if (close == null) {
            return;
        }
        if (onClose == null) {
            close.setVisibility(GONE);
            return;
        }
        close.setOnClickListener(onClose);
    }

    /**
     * 状态段：副屏在不在、当前是不是「投屏中」那种把歌词压到下方的摆放。
     *
     * <p>没有副屏时按钮<b>仍然显示</b>但点了只给一句「没有副屏」——
     * 藏掉按钮会让用户以为这页坏了。
     */
    private void renderState() {
        if (stateText == null) {
            return;
        }
        stateText.setText(stateLabel());
    }

    /** 三句话分三种情况，不合成一句「状态未知」。 */
    int stateLabel() {
        if (!ClusterLyricOverlay.isShowing()) {
            return R.string.cluster_position_state_absent;
        }
        return ClusterLyricOverlay.naviCasting()
                ? R.string.cluster_position_state_casting
                : R.string.cluster_position_state_showing;
    }

    // ---------------- 两步确认 ----------------

    private void bindReset() {
        if (resetButton == null) {
            return;
        }
        resetButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestReset();
            }
        });
    }

    /**
     * 第一步的点按：<b>只弹二次确认，不动运行时摆放</b>。
     *
     * <p>包内可见：单测直接调它，注入一个什么都不做的确认动作，
     * 然后断言复位一次都没执行（「未确认 → 零改动」）。
     */
    void requestReset() {
        Runnable action = confirmDialog != null ? confirmDialog : defaultConfirm();
        action.run();
    }

    /**
     *
     * <p><b>为什么换</b>：系统对话框是<b>系统窗口</b>，底是系统主题画的实色板，
     * 跟本工程的玻璃材质没有关系——屏幕上会同时出现「玻璃卡片 / 玻璃页面 / 实色系统板」
     * 三种东西（{@code ui/GlassDialog} 类注释里写的就是这条）。
     * 现在走 {@link GlassDialog}：与桌面卡片、与 Dock 同一块玻璃。
     *
     * <p><b>三条口径一条没动</b>：
     * <ol>
     *   <li><b>安全的那一枚在左边</b>（{@code GlassDialog} 的类注释里钉死的那条）——
     *       复位不可撤销，安全的那个必须是默认落点；</li>
     *   <li><b>BACK 等同取消</b>（{@code GlassDialog} 自己处理）；</li>
     *   <li><b>焦点链</b>：两枚按钮各自可获焦、方向键上下走（{@code GlassDialog} 自己钉）。</li>
     * </ol>
     */
    private Runnable defaultConfirm() {
        return new Runnable() {
            @Override
            public void run() {
                Activity activity = asActivity(getContext());
                if (activity == null) {
                    return;
                }
                new GlassDialog(activity).show(
                        activity.getString(R.string.cluster_position_confirm_title),
                        activity.getString(R.string.cluster_position_confirm_body),
                        activity.getString(R.string.cluster_position_confirm_cancel),
                        activity.getString(R.string.cluster_position_confirm_ok),
                        new Runnable() {
                            @Override
                            public void run() {
                                executeReset();
                            }
                        });
            }
        };
    }

    /**
     * 顺着 {@link ContextWrapper} 往上找宿主 Activity（{@code GlassDialog} 的宿主）。
     *
     * <p>与 {@code music/RecentClearAction}、{@code music/LyricShareEntry} 同一做法：
     * 页面拿到的 {@code getContext()} 可能是 {@code ContextThemeWrapper}，
     * 而 {@code GlassDialog} 需要一个真正的 {@code Activity} 才能起窗口。
     *
     * @param context 任意 Context；null 时返回 null
     * @return Activity；找不到返回 null
     */
    private static Activity asActivity(Context context) {
        if (context instanceof Activity) {
            return (Activity) context;
        }
        Context current = context;
        while (current instanceof ContextWrapper) {
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == current) {
                break;
            }
            if (base instanceof Activity) {
                return (Activity) base;
            }
            current = base;
        }
        return null;
    }

    /**
     * 第二步：用户已确认，真正执行一次复位。
     *
     * <p>包内可见：单测直接调它验「确认之后真的执行、结果文案对不对」。
     *
     * @return 结果码；执行口不可用时返回 {@link ClusterPositionReset#RESULT_NO_DISPLAY}
     */
    int executeReset() {
        int result = resetAction == null
                ? ClusterPositionReset.RESULT_NO_DISPLAY : resetAction.reset();
        if (statusText != null) {
            statusText.setText(textOf(result));
        }
        renderState();
        return result;
    }

    /** 结果码 → 该显示的那句话（资源 id）。 */
    static int labelOf(int result) {
        switch (result) {
            case ClusterPositionReset.RESULT_DONE:
                return R.string.cluster_position_state_showing;
            case ClusterPositionReset.RESULT_ALREADY_DEFAULT:
                return R.string.cluster_position_state_showing;
            default:
                return R.string.cluster_position_state_absent;
        }
    }

    private String textOf(int result) {
        return getContext() == null ? "" : getContext().getString(labelOf(result));
    }

    /**
     *
     * <p><b>不摘会怎样</b>：{@code ThemeApplier} 是进程单例，回调会一直指向已释放的页面——
     * 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
     */
    @Override
    protected void onDetachedFromWindow() {
        if (skinPreviewDialog != null) {
            ClusterSkinPreviewDialog preview = skinPreviewDialog;
            skinPreviewDialog = null;
            preview.dismiss();
        }
        if (glass != null) {
            glass.unbind();
        }
        super.onDetachedFromWindow();
    }

}
