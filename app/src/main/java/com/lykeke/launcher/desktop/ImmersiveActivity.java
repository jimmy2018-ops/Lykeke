package com.lykeke.launcher.desktop;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 全站沉浸式基类：本应用的每一个 Activity 都继承它，系统栏（状态栏 + 导航栏）由它统一收起。
 *
 * 调一次 {@code applyImmersive}，工具箱（{@code MainActivity}）进不去这条路，屏幕上留着
 * 系统三键。把「谁该隐藏系统栏」写进基类，新增页面自然继承，不再靠每页各记一次。
 *
 * <p><b>只有一处实现</b>：真正的 {@code setSystemUiVisibility} 只写在
 * {@link DockBarWindowApplier}，本类只负责「什么时候再调一次」，一行窗口标志位都不写。
 *
 * <p><b>为什么焦点回来也要重贴</b>：API 19 上系统栏一旦被用户从边缘拉出、或切到别的应用
 * 再切回来，窗口标志位会被系统清掉，只靠 {@code onCreate} 一次是不够的。
 * {@link #onWindowFocusChanged} 是「窗口重新拿到焦点」的唯一回调，在那里重申最稳。
 *
 * <p><b>能力门照旧</b>：走 {@link DockBarController#applyImmersive}，
 * 由它判 {@code canImmersive()}；本类不判版本、不读系统服务、不绕过能力门。
 *
 * <p><b>为什么放 desktop/ 而不是 ui/</b>：沉浸式的域对象 {@link DockBarController} 与窗口实现
 * {@link DockBarWindowApplier} 都在 {@code desktop/}。基类贴着它们放，页面继承本类只需顺着
 * 同一层往下走，不必跨包去找「谁负责收系统栏」。
 *
 * 曾称「不会造出 {@code ui → desktop → ui} 的包循环」，<b>该说法已不成立</b>，如实记在这里：
 * <ul>
 *   <li>{@code desktop → ui} 不是新事——{@code AppDrawerHost} / {@code WidgetHost} /
 *       {@code LauncherPages} / 各 {@code *TileView} 等 14 个类一直 import {@code ui} 包
 *       （主要是 {@code PageOverlay} 与 {@code PagePanelStyle}）；</li>
 *       独立的 Dialog 窗口，要藏系统栏就得复用 {@link DockBarController#canHideSystemBars}
 *       与 {@link DockBarWindowApplier#applyToWindow}，不能自己抄一份标志位常量；</li>
 *   <li>所以 <b>包级本就双向</b>，理想态（包级无环）没有达成，也不该在这里宣称达成。</li>
 * </ul>
 *
 * <p><b>为什么双向仍不违反三层红线</b>：三层红线划的是<b>层</b>（UI 表现层 / 业务领域层 /
 * 数据与平台层，见 {@code docs/ARCHITECTURE.md} §1.1），不是包。{@code ui/} 与 {@code desktop/}
 * <b>同属 UI 表现层</b>，两者之间是同一层内部的对象协作，不存在 UI 越界去碰数据层的问题；
 * 真正的跨层边（UI → Domain → Data）与「{@code data} 不得 import UI 包」这条禁令一处都没动。
 * 抽第三个包收口当然更干净，但那是重构，不在本轮修复范围内。
 */
public abstract class ImmersiveActivity extends AppCompatActivity {

    /** 系统栏隐显的唯一出口；窗口标志位全部落在 {@link DockBarWindowApplier}。 */
    private DockBarController dockBarController;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dockBarController = new DockBarController(new DockBarWindowApplier());
    }

    /** 页面拿到前台：贴一次沉浸式（系统在切走应用时会清掉窗口标志位）。 */
    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
    }

    /**
     * 焦点回到本窗口：系统栏被拉出后会自动回缩，这里再贴一次让它立刻消失。
     *
     * <p>只看 {@code hasFocus} 为真的一侧：失焦时系统正在把栏还回来，此刻去怼一次
     * 没有意义，还会跟系统动画抢。
     */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersive();
        }
    }

    /**
     * 重申沉浸式：过能力门后交给窗口实现。
     *
     * <p>子类只调这个，不自己 {@code new DockBarController}——否则同一页会持有两份控制器，
     * 「只有一处实现」立刻失守。控制器在 {@code onCreate} 里建，生命周期内恒非 null。
     */
    protected final void applyImmersive() {
        if (dockBarController != null) {
            dockBarController.applyImmersive(this);
        }
    }
}
