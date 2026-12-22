package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.List;

/**
 * 地图模式视图：自绘路网底图 + 顶部导航条磁贴（高德）。
 *
 * <p>本轮底图是静态风格化路网（{@link MapBackdropView}），后续接入地图引擎时整体替换；
 * 导航数据仍由 {@link AmapGuideCardView} 的领域层刷新，这里只负责日夜与转发。</p>
 *
 * <p><b>三模式统一契约</b>：本类与 {@link WallpaperModeView} / {@link VehicleModeView}
 * 实现同一套宿主入口——{@link #setActive(boolean)} / {@link #bindDesigner(IDesignerController)} /
 * {@link #setDayNightMode(int)} / {@link #requestInitialFocus()}，
 * 并同样实现 {@link IDesignerController.Listener}。宿主因此可以一条分支走完三种模式，
 * 不必为地图单独排除。地图模式本身没有磁贴清单（只有一块导航卡，底图自绘），
 * 所以设计器相关入口是**有意的空实现**，不铺幽灵态、不重排、不落盘。</p>
 */
public class MapModeView extends FrameLayout implements IDesignerController.Listener {

    private final MapBackdropView backdrop;
    private final AmapGuideCardView amapCard;
    private final View waitingBlock;

    public MapModeView(Context context) {
        this(context, null);
    }

    public MapModeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        inflate(context, R.layout.view_mode_map, this);
        View contentRoot = getChildAt(0);          // 内层根：不设背景，自绘底图铺满
        backdrop = (MapBackdropView) contentRoot.findViewById(R.id.map_backdrop);
        amapCard = (AmapGuideCardView) contentRoot.findViewById(R.id.card_amap_map);
        waitingBlock = contentRoot.findViewById(R.id.ll_map_waiting);
    }

    // ---------------- 宿主转发的统一入口 ----------------

    /**
     * 模式切换时调用。
     *
     * <p>地图模式没有需要起停的后台信号：底图是自绘的，导航数据来自进程级的高德广播总线，
     * 与「哪一页可见」无关。因此这里只记状态、不启停任何链路——空实现是刻意设计，
     * 不是漏写。保留方法与另两个模式同名，宿主才能一条分支走完三模式。</p>
     */
    public void setActive(boolean active) {
        // 无后台信号需要起停：见方法注释
    }

    /**
     * 绑定磁贴配置来源。
     *
     * <p>地图模式只有一块导航卡且底图自绘，没有可编排的磁贴清单，
     * {@link IDesignerController#setMode(int)} 也明确拒绝切到本模式。
     * 这里接住入参但不注册监听、不重排，保持与另两个模式同名同签名。
     *
     * @param controller 设计器控制器；本模式不使用，允许为 null
     */
    public void bindDesigner(IDesignerController controller) {
        // 地图模式不支持设计器：接住入参即可，不注册监听
    }

    /** 日夜切换：底图换配色，导航条换卡片主题。 */
    public void setDayNightMode(int dayNightMode) {
        backdrop.setDayNightMode(dayNightMode);
        amapCard.setDayNightMode(dayNightMode);
        applyWaitingTier(dayNightMode);
    }

    /**
     *
     * <p><b>为什么它必须跟档</b>：等待提示块（{@code ll_map_waiting}）在布局里写死了
     * {@code bg_map_waiting}（填充 {@code glass_fill_day} = 白 70%）与
     * {@code text_primary_light}（深字）。夜间档下它就是<b>一块白板压在黑底图上</b>——
     * 实拍量到该块底为 (222,222,224)，整块读作「白」，与「黑夜模式就是黑」直接冲突。
     *
     * <p><b>为什么是近透明而不是页根底</b>：§8.3 明写「等待提示：走近透明底，
     * 不压底图」。它压的是<b>自绘路网</b>——垫一块不透明底就把路网糊掉了，
     * 而路网正是这一屏的信息本体。因此走与桌面卡片同一档：
     * fill ≤ 10% + 1dp 发丝边，可读性交给文字档。
     *
     * 改前这一段是<b>手工拼的纯色 + 描边</b>（{@code GradientDrawable} +
     * {@code GlassArea} 那一支）：有底、有边，**没有模糊底、没有折射、没有顶高光**——
     * 看着像玻璃，却不是那套液态玻璃，正是用户实报的「纯硬玻璃质感」。
     * 现在改用 {@link com.lykeke.launcher.ui.EmptyStateInk#applyGlassSurface}：
     * 底 + 液态玻璃三层 + 顶高光 + 1dp 发丝边，与桌面卡片、空态卡<b>同材同构</b>。
     *
     * <p><b>底厚不动</b>：仍是 MAIN 区 10.2%（§7 硬上限）——它压着自绘路网，
     * 加厚就把路网糊掉了（§8.3「不压底图」那条）。
     *
     * @param mode 日夜档（未判定按日间）
     */
    private void applyWaitingTier(int mode) {
        if (waitingBlock == null) {
            return;
        }
        boolean night = mode == 1;
        // 底：近透明（白 10% / 黑 10%）+ 液态玻璃三层 + 1dp 发丝边
        // ——与桌面卡片、空态卡同一套材质。
        com.lykeke.launcher.ui.EmptyStateInk.applyGlassSurface(waitingBlock, night);
        TextView titleView = waitingBlock.findViewById(R.id.tv_map_waiting_title);
        if (titleView != null) {
            titleView.setTextColor(
                    SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        }
        TextView hintView = waitingBlock.findViewById(R.id.tv_map_waiting_hint);
        if (hintView != null) {
            hintView.setTextColor(
                    SoftGlassScheme.color(getResources(), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /**
     *
     * <p><b>底图不换</b>：地图模式的路网底图是自绘的（{@link MapBackdropView}），
     * 它的配色属于「地图底图」这一层，不在卡片那一层的视觉路线里——
     * 换卡片不换底图，两层各管各的。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        if (amapCard != null) {
            amapCard.setSoftGlassLook(mode);
        }
    }

    /**
     * 首块可见磁贴拿焦点，保证旋钮一进本模式就有落点。
     *
     * <p>判空 + 查可见性：高德卡没 inflate 出来、或当前被隐藏时不能直接 {@code requestFocus()}，
     * 否则焦点请求落空，无触摸屏车机上表现为「方向键无响应」。
     * 两处兜底都走不到时把焦点交给本视图自己，至少让焦点停在本模式页内，不掉回 Dock。
     */
    public void requestInitialFocus() {
        if (amapCard != null && amapCard.getVisibility() == View.VISIBLE) {
            amapCard.requestFocus();
            return;
        }
        requestFocus();
    }

    // ---------------- 设计器回调（本模式不支持，空实现） ----------------

    @Override
    public void onEnterEditMode() {
        // 地图模式不进编辑态
    }

    @Override
    public void onExitEditMode(boolean saved) {
        // 地图模式不进编辑态
    }

    @Override
    public void onTileChanged(List<TileConfig> tiles) {
        // 地图模式没有磁贴清单
    }

    // ---------------- 高德广播转发 ----------------

    /** 高德广播回调转发给导航条磁贴。 */
    public void updateGuide(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime) {
        amapCard.updateGuide(curRoad, nextRoad, iconType, remainDist, remainTime);
        // 真收到导航数据就收起底图提示：等待语只在没联动时出现
        if (waitingBlock != null) {
            boolean hasRoute = nextRoad != null && !nextRoad.isEmpty();
            waitingBlock.setVisibility(hasRoute ? View.GONE : View.VISIBLE);
        }
    }

    /** 高德广播回调：车道级路况。 */
    public void updateDriveWay(int laneCount, int[] laneTypes, int[] laneStatus) {
        amapCard.updateDriveWay(laneCount, laneTypes, laneStatus);
    }

    // ---------------- 底图裁剪形态（差距表 #12） ----------------

    /**
     * 菜单键在「圆角矩形」与「正圆」之间切换底图形态，并给一句人话确认。
     *
     * <p><b>为什么按键归本容器而不是底图自己</b>：焦点落在导航卡上（
     * {@link #requestInitialFocus()}），按键从卡往上冒泡到本容器；底图是<b>同级兄弟</b>，
     * 永远收不到这条按键。所以容器接住菜单键、转手给底图，底图只管切换与重绘。
     *
     * <p>切完立刻用 Toast 报一句当前形态：整块底图换形状是明显变化，但如果用户是想
     * 「切回圆角」却按了菜单键两下，没有回执他会以为按坏了。
     *
     * @return true 表示本次按键被消费
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            toggleBackdropShape();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** 切换底图裁剪形态（触摸路径也走这里：不接菜单键时，这是唯一入口的单点）。 */
    void toggleBackdropShape() {
        backdrop.toggleShape();
        int shape = backdrop.shape();
        Toast.makeText(getContext(), shape == RoundMapGeometry.SHAPE_CIRCLE
                ? R.string.map_shape_circle : R.string.map_shape_round_rect,
                Toast.LENGTH_SHORT).show();
    }

    /** 当前底图裁剪形态，取值见 {@link RoundMapGeometry}；供宿主与单测核对。 */
    int backdropShape() {
        return backdrop.shape();
    }
}
