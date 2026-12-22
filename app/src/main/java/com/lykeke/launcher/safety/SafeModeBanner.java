package com.lykeke.launcher.safety;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ModeContentInset;
import com.lykeke.launcher.ui.BannerGlass;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * <p><b>出口选「启动页一行提示 + 继续启动按钮」</b>，理由三条：目标车机是常驻桌面，
 * 用户一上车第一眼就是启动页，通知要下拉才看得见；通知在 API 26+ 还要渠道，
 * 为低频状态多养一条通路不划算；提示条常态 {@code GONE}，正常启动一行都不多，
 * 不占冷启动预算。
 *
 * <p><b>只做展示与一个回调</b>：本类不判「该不该进安全模式」（那是
 * {@link SafeModeGate} 的事），也不自己拉起任何东西——按钮按下只调注入的
 * {@link Runnable}，由宿主决定跑什么。这样单测能在纯 JVM 上验「什么时候显示」，
 * 不必有真 Activity。
 *
 * <p><b>无触摸屏</b>：提示文字与按钮都可聚焦，方向键在两者之间来回、确认键点按钮。
 * 提示行本身也接了点击——车机上「看得见但点不动」比不显示更糟。
 */
public final class SafeModeBanner {

    private SafeModeBanner() {
    }

    /**
     * 按当前状态刷新提示条。
     *
     * @param host       宿主页；null 时什么都不做
     * @param rootId     提示条要挂进去的容器 id
     * @param onContinue 「继续启动」的动作；null 时按钮置灰（只提示不提供出口是不合格的，
     *                   所以调用方必须给）
     * @return true 表示提示条可见（即当前处于安全模式）
     */
    public static boolean attach(Activity host, int rootId, final Runnable onContinue) {
        if (host == null) {
            return false;
        }
        View container = host.findViewById(rootId);
        if (!(container instanceof ViewGroup)) {
            return false;
        }
        ViewGroup root = (ViewGroup) container;
        View banner = root.findViewById(R.id.view_safe_mode_banner);
        if (banner == null) {
            banner = LayoutInflater.from(host).inflate(R.layout.view_safe_mode_banner,
                    root, false);
            root.addView(banner);
        }
        applyGlass(banner);
        boolean safe = SafeMode.getInstance(host).gate().isSafeMode();
        banner.setVisibility(safe ? View.VISIBLE : View.GONE);
        // 提示条是 top-gravity 的浮层，而桌面时钟就在左上角，安全模式下两者必然重叠。
        // 这里在提示条可见时给模式容器补同样的上内边距，内容整体下移。
        applyContentInset(host, safe);
        if (!safe) {
            return false;
        }
        bind(banner, onContinue);
        return true;
    }

    /**
     * 提示条可见时把内容整体让开。
     *
     * <p><b>为什么不能直接读 {@code banner.getLayoutParams().height}</b>：
     * 布局里是 {@code wrap_content}，取到的是 {@code -2}（MATCH_PARENT 是 {@code -1}），
     * 永远不大于 0，于是内边距一次都没设上——实测时钟照样被压住
     * 正确做法是<b>自己量一次</b>：按容器宽度、高度不限，`measure` 完拿 `getMeasuredHeight`。
     *
     * {@code fl_mode_container} 的 padding 上，而<b>壁纸底座也是它的子视图</b>——
     * 加内边距等于把壁纸一起往下推，屏幕顶部露出来的是<b>主题根背景</b>
     * （日间 {@code #FFF2F3F5}）而不是壁纸。提示条换成 10% 玻璃之后，
     * 底下压着的就是那块纯色，实拍量到横幅内部一整片 {@code (243,244,246)}，
     * 玻璃做了却仍像白板。<b>底下没东西可透，怎么调透明度都是假玻璃。</b>
     *
     * <p>现在让位量下发给内容层（见 {@link ModeContentInset}），壁纸保持全屏满铺。
     *
     * @param host 宿主 Activity
     * @param visible 提示条是否可见
     */
    private static void applyContentInset(final Activity host, boolean visible) {
        final View container = host.findViewById(R.id.fl_mode_container);
        final View banner = host.findViewById(R.id.view_safe_mode_banner);
        if (!(container instanceof android.view.ViewGroup)) {
            return;
        }
        final android.view.ViewGroup modes = (android.view.ViewGroup) container;
        if (!visible || banner == null) {
            ModeContentInset.apply(modes, 0);
            return;
        }
        banner.post(new Runnable() {
            @Override
            public void run() {
                int width = container.getWidth() > 0 ? container.getWidth()
                        : host.getResources().getDisplayMetrics().widthPixels;
                banner.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                // 让位量 = 提示条自身高度。加在内容层，壁纸原地满铺。
                ModeContentInset.apply(modes, banner.getMeasuredHeight());
            }
        });
    }

    /**
     *
     * <p><b>改前是什么</b>：布局里写死 {@code android:background="@color/overlay_scrim"}
     * （{@code #CC05080E}，80% 深色纯色板）——没有折射带、没有高光、没有发丝边。
     * 它偏偏是<b>安全模式下的首屏第一眼</b>，与同一屏的玻璃卡片割裂得很明显。
     *
     * <p><b>改后是什么</b>：与桌面卡片同一套材质（见 {@link BannerGlass}）——
     * 10% 玻璃底 + 液态玻璃三层 + 顶高光 + 1dp 发丝边，底下的模糊壁纸真的透上来。
     * 字色按「玻璃面实测亮度」挑纯黑 / 纯白，不再假设「深底配亮字」。
     *
     * <p><b>为什么挂进去之后还要再刷一次</b>：刚 inflate 时还没有尺寸、也不在窗口上，
     * 取不到「这一条压着哪块壁纸」。下一帧再刷一次才落到正确位置——
     * 与 {@link #applyContentInset} 用的是同一个时机。
     *
     * @param banner 提示条根视图
     */
    private static void applyGlass(final View banner) {
        TextView line = banner.findViewById(R.id.tv_safe_mode_line);
        BannerGlass.apply(banner, PageNightMode.isNight(), line);
        banner.post(new Runnable() {
            @Override
            public void run() {
                BannerGlass.apply(banner, PageNightMode.isNight(),
                        banner.findViewById(R.id.tv_safe_mode_line));
            }
        });
    }

    /**
     *
     * <p>安全模式条与首启「还不是默认桌面」提示条都是「10% 玻璃」，底色按档取
     * （日间白玻璃 / 夜间黑玻璃）。不重刷就会停在打开那一刻的档上——切到夜里
     * 还挂着一块白玻璃，与同一屏的卡片 / Dock 对不上。
     *
     * <p><b>为什么两条一起刷</b>：它们同处一个窗口、同一套材质、同一个切档时机，
     * 各开一个入口就会出现「只刷了一条」的漏刷。刷法都在
     * {@link BannerGlass} 与 {@code ui/HintBar} 自己身上，本类只做派发。
     *
     * @param host 宿主页；null 时什么都不做
     */
    public static void refreshGlass(Activity host) {
        if (host == null) {
            return;
        }
        View banner = host.findViewById(R.id.view_safe_mode_banner);
        if (banner != null) {
            applyGlass(banner);
        }
        View hint = host.findViewById(R.id.view_hint_bar);
        if (hint instanceof com.lykeke.launcher.ui.HintBar) {
            ((com.lykeke.launcher.ui.HintBar) hint).refreshGlass();
        }
    }

    private static void bind(View banner, final Runnable onContinue) {
        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onContinue != null) {
                    onContinue.run();
                }
            }
        };
        Button button = banner.findViewById(R.id.btn_safe_mode_continue);
        if (button != null) {
            button.setEnabled(onContinue != null);
            button.setFocusable(onContinue != null);
            button.setOnClickListener(listener);
        }
        TextView line = banner.findViewById(R.id.tv_safe_mode_line);
        if (line != null && onContinue != null) {
            line.setFocusable(true);
            line.setOnClickListener(listener);
        }
    }

    /**
     * 隐藏提示条（车主点过「继续启动」之后调）。
     *
     * @param host   宿主页；null 时什么都不做
     * @param rootId 容器 id
     */
    public static void hide(Activity host, int rootId) {
        if (host == null) {
            return;
        }
        View container = host.findViewById(rootId);
        if (container == null) {
            return;
        }
        View banner = container.findViewById(R.id.view_safe_mode_banner);
        if (banner != null) {
            banner.setVisibility(View.GONE);
        }
    }

    /**
     * 提示条该不该显示（纯判定，便于宿主在别处复用同一口径）。
     *
     * @param context 任意 Context
     * @return true 表示处于安全模式
     */
    public static boolean shouldShow(Context context) {
        return context != null && SafeMode.getInstance(context).gate().isSafeMode();
    }
}
