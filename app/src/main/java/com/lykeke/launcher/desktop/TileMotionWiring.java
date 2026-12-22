package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.motion.CardEnterMotion;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.motion.PressFeedbackMotion;
import java.util.Collection;
import java.util.Collections;

/**
 * 桌面磁贴的动效接线（UI 层）：只干两件事——把焦点呼吸与按压反馈挂到磁贴上，
 * 以及首次露脸时播一次错峰入场。参数全在 {@link com.lykeke.launcher.motion.MotionSpec}，
 * 本类不定义任何时长、位移或比例。
 *
 * <p><b>磁贴清单由调用方整份交进来</b>：{@link WallpaperModeView} 把
 * {@link WallpaperTileRegistry#all()} 一次传进来，新增磁贴因此不需要改本类——
 * 大卡小卡一视同仁，两块新小磁贴拿到同样的入场动效与焦点反馈。
 * 别处不再重复挂，免得同一张卡被两处各挂一遍；两者都是幂等的，重复调用无副作用。
 *
 * <p><b>入场只播一次</b>：首次露脸播过就置位，切模式回来不再重播——每次回桌面都重放一遍，
 * 在车机上就是无谓的闪。判定归页面生命周期，动效层自己不存这个状态。
 *
 * <p><b>错峰序号按真实挂载顺序数</b>：只数可见磁贴，隐藏的磁贴不占延迟档，
 * 否则三张卡之间会等出一段空白。
 *
 * <p><b>动效红线不变</b>（见 {@code docs/动效层架构.md}）：单次 ≤280ms、位移 ≤16dp、
 * 缩放 0.97~1.0、不用回弹、不许常驻循环——全部由 {@code MotionSpec} 给定，本类不另设参数。
 * 本类不 import {@code domain} / {@code data} / {@code net}。
 */
final class TileMotionWiring {

    /** 磁贴容器，按上排大卡 → 下排 → 小卡行的真实挂载顺序。 */
    private final ViewGroup[] containers;
    /** 本视图直接持有的磁贴，用来判定某个子视图算不算磁贴。 */
    private final Collection<View> tiles;

    /** 首屏入场是否已经播过。 */
    private boolean enterPlayed;

    /**
     * @param topRow   上排大卡容器
     * @param tilesRow 下排大卡容器
     * @param smallRow 小卡行容器
     * @param tiles    本视图持有的全部磁贴（顺序即出厂顺序）；null 视为空表
     */
    TileMotionWiring(ViewGroup topRow, ViewGroup tilesRow, ViewGroup smallRow,
                     ViewGroup gridBand, Collection<View> tiles) {
        this.containers = gridBand == null
                ? new ViewGroup[]{topRow, tilesRow, smallRow}
                : new ViewGroup[]{topRow, tilesRow, smallRow, gridBand};
        this.tiles = tiles == null ? Collections.<View>emptyList() : tiles;
    }

    /**
     * 挂焦点呼吸与按压反馈。
     *
     * 之前环按 {@code RADIUS_DP}=8dp 画，而 {@code bg_card_*} 与 {@code bg_tile_*}
     * 的 {@code <corners>} 都是 20dp——环的角比背景更方，四个角就压到背景外面，
     * 屏幕上看着是一圈发虚的毛边（用户说的「边缘那么模糊」）。
     * 不在这里读背景 Drawable：读圆角要 {@code GradientDrawable.getCornerRadius()}，
     * 那是 API 24 的方法，本工程下限 API 19，运行时会 {@code NoSuchMethodError}。</p>
     */
    void bindFocusAndPress() {
        if (tiles.isEmpty()) {
            return;
        }
        // 圆角只取一次：所有磁贴的底用的是同一个 card_radius
        float radius = tiles.iterator().next().getResources()
                .getDimension(com.lykeke.launcher.R.dimen.card_radius);
        for (View tile : tiles) {
            FocusBreathMotion.bind(tile, radius);
            PressFeedbackMotion.attach(tile);
        }
    }

    /**
     *
     * <p><b>为什么要有这一步</b>：焦点呼吸环（{@link FocusBreathMotion}）在
     * 绑定时取一次 {@code R.color.focus_border}（{@code #38BDF8} 蓝），
     * 之后再也不换色。派单 §2.4 明写「焦点、选中、当前项、进度条一律黑或白」，
     * 于是日间档的卡片边框是蓝的、夜间档也是蓝的——两头都不是本档的墨色。
     *
     * <p><b>为什么颜色由本类算而不是 {@code motion} 包自己取</b>：取色的唯一真相
     * 在 {@code ui/SoftGlassScheme}（角色 × 档 → 资源 id）。让 {@code motion} 反向依赖
     * {@code ui} 会把「动效层只做动效」的边界弄脏，因此颜色在这里算好递进去。
     *
     * @param mode 日夜档（未判定按日间）
     */
    void applyFocusColor(int mode) {
        if (tiles.isEmpty()) {
            return;
        }
        int ring = com.lykeke.launcher.ui.SoftGlassScheme.color(
                tiles.iterator().next().getResources(),
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_RING, mode);
        for (View tile : tiles) {
            FocusBreathMotion.setFocusColor(tile, ring);
        }
    }

    /**
     * 首次露脸时播一次错峰入场；重复调用不再播。
     *
     * <p><b>为什么播的时机在本类而不是调用方</b>：调用方是模式激活
     * （{@code LauncherModeSwitcher.apply()} 在 {@code onCreate} 里），那时整棵视图树
     * 还没测量——每张卡宽高都是 0。入场的第一步是 alpha=0，这个 0 会在首帧录制之前
     * 落进显示列表，而 alpha 的后续回写走硬件加速的属性路径（只改 RenderNode，
     * 不重录父级），于是内容列可能永远停在「状态全对、屏幕全空」的坏态
     *
     * <p>所以真正的播放入口是 {@link #playEnterOnce(View)}：先等到「布局算完、
     * 这一帧还没画」那一刻再播——那时宽高量得出来，alpha=0 与首帧在同一帧落地，
     * 用户只看见淡入，不会先看见整屏卡片再灭掉重淡进来。这条判定用的是
     * {@link AfterFirstFrame#runOnFirstLayout} 那个确定信号，<b>不猜时间</b>。
     *
     * <p><b>「播过没」由真播出去的那一次决定</b>：置位放在播放之后。尺寸没量出来的
     * 一次既不置位、也不留半透明卡片，下一帧到来时还能补上；先置位则会白白用掉
     * 这一屏唯一的入场名额。
     *
     * @param anchor 首帧判定用的锚点视图（本视图）；null 时忽略
     */
    void playEnterOnce(View anchor) {
        if (enterPlayed) {
            return;
        }
        AfterFirstFrame.runOnFirstLayout(anchor, this::playAll);
    }

    /** 真正播一屏：按时真实挂载顺序数错峰序号，全部落地后才算播过。 */
    private void playAll() {
        if (enterPlayed) {
            return;
        }
        int index = 0;
        for (ViewGroup container : containers) {
            if (container == null) {
                continue;
            }
            for (int i = 0; i < container.getChildCount(); i++) {
                View child = container.getChildAt(i);
                if (isTile(child) && child.getVisibility() == View.VISIBLE) {
                    CardEnterMotion.play(child, index++);
                }
            }
        }
        enterPlayed = true;
    }

    /** 是否为本视图管的磁贴；时钟文本块不算。 */
    private boolean isTile(View child) {
        for (View tile : tiles) {
            if (child == tile) {
                return true;
            }
        }
        return false;
    }
}
