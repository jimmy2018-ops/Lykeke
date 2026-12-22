package com.lykeke.launcher.pet;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.floatball.FloatBallGlowDrawable;
import com.lykeke.launcher.floatball.FloatBallLook;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;

/**
 * 悬浮球里「小宠物」这一半外观的装配与生命周期（UI 表现层）。
 *
 * <p><b>为什么单独一个类</b>：{@code floatball/FloatBallService} 已经背着窗口生命周期、
 * 菜单交互、无障碍导航、智能显隐四件事。桌宠这半边的装配（建视图 / 接播放回调 /
 * 迁外观 / 拆干净）是<b>同一件事</b>——「让球长成宠物」——所以归到一个类里，
 * 服务那边只剩调用。
 *
 * <p><b>一个服务、两种外观</b>：不另起 Service。工具球与宠物共用同一个窗口、同一套拖拽、
 * 同一套吸附与边界夹取、同一个 6 项菜单。本类只负责把气泡那颗子视图换一身皮：
 * <ul>
 *   <li>工具球——保留 {@code bg_float_ball_selector} 那身半透明白点，尺寸取既有维度，
 *   <li>小宠物——清掉气泡背景，塞一块 {@link PetView}，尺寸放大到能容下柔光与扩散环。</li>
 * </ul>
 * 气泡的点击 / 拖动 / 长按全部沿用服务里既有的那几根线，本类<b>不接管触摸</b>：
 * 触摸语义只有一处（{@code FloatBallDragController}），两处各接一份必然打架。
 *
 * <p><b>关掉就什么都不建</b>：{@link PetAppearance#shouldShowPet} 为假时
 * <b>连 {@link PetView} 实例都不创建</b>，也不注册播放回调——「关掉后不占内存、不跑动画」
 * 这句靠这条分支兑现，不是靠把视图设成 {@code GONE}。
 *
 * <p><b>播放态从哪来</b>：{@link PlayingListener} 是框架实例化的通知监听，走它的静态回调表
 * （{@code 项目约定.md} §4 已豁免）。本类只注册一个回调，拿到新播放信息推给
 * {@link PetInputs}，再让视图重算一次状态。<b>回调只在真建了视图之后才注册</b>，
 * 与注销成对出现，不钉住已销毁的服务。
 */
public final class PetBubble {

    /**
     * 桌宠核心（那颗光球本体）相对工具球的放大倍数。
     *
     * 真因是<b>窗口装不下画的东西</b>——柔光画到核心半径的 2.6 倍、扩散环扩到 2.55 倍，
     * 而原先窗口只有核心直径的 1.7 倍，于是柔光与扩散环从第一帧起就在窗口外，
     * 屏幕上只剩一颗核心，动画压根没露过面。
     *
     * <p>现在窗口由「核心要多大」反算（见 {@link #baseSize}）：核心在屏幕上的观感
     * 被切掉的柔光与扩散环。
     */
    private static final float CORE_SCALE_VS_BALL = 1.7f;

    /**
     *
     * <p>这个数是「观感」，不是「几何」——几何在 {@link SelfDrawnPetSkin#CORE_SCALE}。
     * 两者相乘得到窗口尺寸，谁改了另一边自动跟着对。
     */
    private static final float CORE_OF_BALL = 0.34f;

    private final FrameLayout bubble;

    private PetView view;
    private PetInputs inputs;

    /** 播放回调：注册了就一定在 {@link #clearPet()} 里注销。 */
    private final PlayingListener.Callback playback = new PlayingListener.Callback() {
        @Override
        public void onPlaying(NowPlaying now) {
            if (inputs != null) {
                inputs.onPlayingChanged(now);
            }
            if (view != null) {
                view.refresh();
            }
        }
    };

    /**
     * @param bubble 气泡子视图（{@code R.id.float_ball_bubble}）
     */
    public PetBubble(FrameLayout bubble) {
        this.bubble = bubble;
    }

    /**
     * 按落盘档位把外观刷到位；需要宠物时才建视图。可重复调用。
     *
     * @param context 服务 Context；null 时什么都不做
     */
    public void apply(Context context) {
        if (bubble == null || context == null) {
            return;
        }
        if (PetAppearance.shouldShowPet(context)) {
            showPet(context);
        } else {
            clearPet();
            applyBallLook(context);
        }
    }

    /** 当前是不是宠物态。 */
    public boolean showing() {
        return view != null;
    }

    /** 宠物视图（可能为 null）；宿主用它调 {@code onUserTouched}。 */
    public PetView view() {
        return view;
    }

    /** 用户碰了一下球：重置空闲计时并点亮一次提醒（视图不在时是空操作）。 */
    public void onUserTouched() {
        if (inputs != null) {
            inputs.markUserAction();
        }
        if (view != null) {
            view.onUserTouched();
        }
    }

    /** 外部事实变了：让宠物重算一次状态；工具球档是空操作，不多建任何东西。 */
    public void refresh() {
        if (view != null) {
            view.refresh();
        }
    }

    /** 拆干净：停播回调、摘视图。服务 {@code onDestroy} 必须调。 */
    public void detach() {
        clearPet();
    }

    // ---------------- 内部 ----------------

    /** 建宠物视图并接上事实来源；已建过就只刷一次外观。 */
    private void showPet(Context context) {
        if (view == null) {
            view = new PetView(context);
            inputs = new PetInputs(PetInputs.SYSTEM, PetStateMachine.SLEEP_AFTER_MS);
            inputs.onPlayingChanged(PlayingListener.current());
            view.attach(inputs);
            // 只在真的建了视图之后才注册播放回调：关掉桌宠时一条回调都不挂
            PlayingListener.addCallback(playback);
            bubble.addView(view, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }
        // 工具球那颗「菜单图形」子视图必须随换皮一起摘掉。
        // 改前只有 clearPet() 摘它，而「工具球 → 小宠物」这条路上 clearPet() 根本不跑
        // （showPet 直接建视图），于是三根灰横条留在气泡里、压在宠物身上——
        // 实拍（API 19 / 1280×768）就是蓝色光球头顶挂着三条灰杠、还盖住它的眼睛。
        // 所以这两行摘图形的代码也一并删掉——留着就是摘一个永远不存在的对象。
        bubble.setBackground(null);
        bubble.setContentDescription(context.getString(R.string.pet_content_description));
        resizeBubble(baseSize(context, true));
    }

    /** 摘掉宠物视图、注销播放回调。 */
    private void clearPet() {
        if (view != null) {
            view.detach();
            if (bubble != null) {
                bubble.removeView(view);
            }
            view = null;
        }
        if (inputs != null) {
            inputs = null;
            PlayingListener.removeCallback(playback);
        }
    }

    /**
     *
     * 「悬浮球为什么里面一定要有条纹，不能只有圆形叠加吗」——
     * 他要的就是<b>纯圆形</b>。于是那个子视图整个删掉了
     * （{@code floatball/FloatBallMenuGlyphView.java` 已随本轮删除）。
     *
     * <p><b>「这颗球点得动」这件事并没有丢</b>：它改由<b>按压 / 聚焦时球心整体变亮一档</b>
     * 交代（{@code bg_float_ball_focused}：填充 40% 白 → 60% 白、
     * 描边 1dp → 2dp、点径 24dp → 28dp）。
     * 现在横条没了，它成了球心唯一的「我在响应你」的信号。
     *
     * <p><b>为什么不选「留一个极淡的圆形高光点」</b>（派单给的第二个选项）：
     * 在 22px 的球上，一个直径 6~7px 的高光点只剩 2~3 级亮度差，
     * 实拍（合成图，4 倍最近邻）里它读成「球上有个小点」而不是「球心亮了一点」，
     * 反而像一颗痣；而「按下去整颗球变亮」是<b>整个球面</b>的事，
     * 在暗环境里一眼就分得出来，且不引入任何新的绘制元素。
     *
     * （见 {@code floatball/FloatBallLook}）：默认档 classic 与今天逐像素相同，
     * 两个候选方向以构建期开关切出来。本方法只负责「按当前档把皮刷到位」，
     * 不判断当前是哪一档——那是 {@code FloatBallLook} 的事。
     */
    private void applyBallLook(Context context) {
        applyLookBackground(context, FloatBallLook.current());
        bubble.setContentDescription(context.getString(R.string.app_name));
    }

    /**
     *
     * <p><b>为什么方向二不用 selector drawable</b>：方向二要画<b>径向渐变</b>的光晕，
     * {@code <shape>} 的 {@code <gradient>} 只有线性一种，做不出来；
     * 所以那一支是自绘的 {@link FloatBallGlowDrawable}，
     * 按下 / 聚焦态由它自己切（见 {@link FloatBallGlowDrawable#setFocused}）。
     *
     * <p><b>方向一 / 默认档用 selector drawable</b>：那两档是纯形状，
     * {@code <shape>} + {@code <selector>} 就够，不必写 Java。
     *
     * @param context 任意 Context；null 时不动背景
     * @param look    造型档
     */
    private void applyLookBackground(Context context, int look) {
        if (bubble == null || context == null) {
            return;
        }
        if (FloatBallLook.isGlow(look)) {
            bubble.setBackground(FloatBallGlowDrawable.fromTokens(context));
            resizeBubble(lookSize(context, look));
            return;
        }
        bubble.setBackgroundResource(FloatBallLook.selectorRes(look));
        resizeBubble(lookSize(context, look));
    }

    /**
     * 当前造型档的气泡边长（像素）。
     *
     * <p><b>为什么方向二的气泡比其它两档大</b>：那一档要多画外环与柔边光晕，
     * 现状那颗 20.9dp 的框装不下这两样（见 {@code values/dimens.xml} 的
     * {@code float_ball_size_glow} 注释）。触摸热区仍由
     * {@code float_ball_touch_size}（48dp）兜底，与气泡尺寸无关。
     *
     * @param context 任意 Context
     * @param look    造型档
     * @return 边长（像素）
     */
    private int lookSize(Context context, int look) {
        if (FloatBallLook.isGlow(look)) {
            return context.getResources().getDimensionPixelSize(R.dimen.float_ball_size_glow);
        }
        return context.getResources().getDimensionPixelSize(R.dimen.float_ball_size);
    }

    /**
     * 气泡尺寸：工具球取既有维度；宠物态按「核心要多大」反算出窗口要多宽。
     *
     * <p>算式是 {@code 边长 = 核心半径 / CORE_SCALE}。核心半径 = 工具球 ×
     * 的实际半径，<b>一个像素都没改</b>）；{@code CORE_SCALE} 是「核心半径占视图短边的比例」，
     * 由 {@link SelfDrawnPetSkin} 按「最外层柔光要装得下」反算出来。
     *
     * <p><b>为什么不写一个固定的放大倍数</b>：上一版写的是 1.7，而柔光要 2.6 倍半径。
     * 两个数字各写一份，谁也不知道谁跟谁有关，结果就是「窗口比画的东西小一半」——
     * 外圈扩散动画整块被视图边界切掉，用户看到的就是「动画不完整」。
     * 现在窗口从「画到多大」推出来，改柔光半径时窗口自己跟着长。
     *
     * <p>数值对照（640dp 档，{@code float_ball_size} = 20.9dp，320dpi 下 42px）：
     * 窗口 = 24.3 / 0.1855 ≈ 131px。上一版窗口只有 42 × 1.7 ≈ 71px——
     * 比最外层柔光需要的 2 × 24.3 × 2.6 ≈ 126px 还小一半。
     */
    private int baseSize(Context context, boolean pet) {
        int base = context.getResources().getDimensionPixelSize(R.dimen.float_ball_size);
        if (!pet) {
            return base;
        }
        float coreRadius = base * CORE_SCALE_VS_BALL * CORE_OF_BALL;
        return Math.round(coreRadius / SelfDrawnPetSkin.CORE_SCALE);
    }

    /** 改气泡自身尺寸；布局参数类型必须跟着父容器（FrameLayout）。 */
    private void resizeBubble(int size) {
        if (!(bubble.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bubble.getLayoutParams();
        if (lp.width == size && lp.height == size) {
            return;
        }
        lp.width = size;
        lp.height = size;
        bubble.setLayoutParams(lp);
    }
}
