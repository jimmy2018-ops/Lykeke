package com.lykeke.launcher.dockoverlay;

import android.content.Context;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.IClimateModel;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.motion.MotionSpec;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;

import java.util.Date;
import java.util.List;

/**
 * 悬浮 Dock 的窗口实现（UI 表现层）：唯一一处把本模块的 {@link View} 挂到屏幕上的地方。
 *
 * <p><b>一个窗口、两种形态</b>：收起态只有一条细横条那么高，展开态是整行。
 * 不用两个窗口是有意的——两个窗口切换时要一摘一挂，中间那一帧会闪，
 * 车机上看起来像「点了一下屏幕炸了一下」。
 *
 * <p><b>收起时旁边那一片不拦触摸</b>：窗口贴屏幕底边居中、宽高都只包住细横条，
 * 它两侧与上方压根不属于本窗口，点击自然落到下面的应用上。
 * 不靠 {@code FLAG_NOT_TOUCHABLE} 之类的开关去模拟「透传」。
 *
 * <p><b>标志位只有两项，而且两种形态完全相同</b>：{@code FLAG_NOT_FOCUSABLE}
 * （任何状态都不抢焦点，方向键始终归下面那个应用）与 {@code FLAG_NOT_TOUCH_MODAL}
 * （窗口外的触摸交给下面）。<b>展开态也不撤 {@code FLAG_NOT_FOCUSABLE}</b>：
 * 「应用启动 / 看时间 / 看播放」这三件事的方向键路径由桌面内既有底栏承担
 * （见 {@code PRODUCT.md} §1.1）。
 *
 * <p><b>本类不碰系统栏标志位</b>：窗口从不获焦，系统按下面的应用决定两条栏的可见性，
 * 在这里贴沉浸式标志位没有任何效果；{@code setSystemUiVisibility} 全工程仍只有
 * {@code desktop/DockBarWindowApplier} 一处。
 *
 * <p><b>启动应用不在本类</b>：本类只把「第几格被点了」报给宿主，
 * 由宿主调既有 {@code desktop/LauncherManager#launchApp}。
 */
final class DockOverlayWindow implements DockOverlayController.DockWindow {

    private static final String TAG = "DockOverlay";

    /** 宿主回调：展开 / 打开第几格 / 播放控制 / 有人在操作。 */
    interface Host {

        /** 点了收起态的细横条：要展开。 */
        void onExpandRequest();

        /** 点了第几个应用槽位。
         *
         * @param index 槽位下标，落在当前清单范围内
         */
        void onAppSlotActivate(int index);

        /** 点了车控读数段：宿主转既有空调面板（不新写面板）。 */
        void onClimateActivate();

        /**
         * 点了播放控制三键之一。
         *
         * <p>本窗口只转发：发哪个按键广播、之后要不要重置倒计时，都在服务那边
         * （它才持有既有 {@code domain/MediaKeys} 与控制器）。{@code dockoverlay} 包
         * 因此没有第二处写「上一首 / 播放暂停 / 下一首」的实现。
         *
         * @param action {@link DockOverlayMediaControls#ACTION_PREVIOUS} /
         *               {@link DockOverlayMediaControls#ACTION_PLAY_PAUSE} /
         *               {@link DockOverlayMediaControls#ACTION_NEXT}
         */
        void onMediaAction(int action);

        /** 展开态里发生了操作（焦点移到下一格）：重置自动收回倒计时。 */
        void onInteraction();

        /**
         * 长按收起态横条：用户要回桌面。
         *
         * <p>宿主（服务）通过 {@link com.lykeke.launcher.data.GlobalActionBridge} 或
         * {@link com.lykeke.launcher.desktop.QuickActions#goHome} 执行；
         * 本窗口只负责把手势路由出去，不自己调 startActivity。
         */
        void onHomeRequested();
    }

    private final WindowManager windowManager;
    private final Context context;
    private final DockOverlaySettings settings;
    private final DockOverlayPlate plate;
    private final DockOverlayRow row;
    private final View handle;
    private final LayoutParams params;
    private final Host host;

    /**
     * 车控读数用的空调状态机；由服务注入（本类与 {@link DockOverlayRow} 都不自取）。
     *
     * <p>为 null 时读数段恒定 {@code GONE}——没有数据源就当没有这一段的显示位置。
     */
    private final IClimateModel climateModel;

    private boolean added;

    /** 淡出过渡进行中（视图还在屏上，但逻辑上已经不算「挂着」）。 */
    private boolean hiding;

    /** 视图此刻是否真的挂在 WindowManager 上（淡出期间仍是 true，直到 {@link #finishDetach()}）。 */
    private boolean onScreen;

    /**
     * @param context       服务 Context（不持有任何 Activity）
     * @param windowManager 系统窗口管理器
     * @param settings      落盘配置；每次渲染前从这里重读样式与日夜档
     * @param climateModel  空调状态机，可为 null（读数段随之整段不显示）
     * @param host          点击回调，可为 null
     */
    DockOverlayWindow(Context context, WindowManager windowManager, DockOverlaySettings settings,
                      IClimateModel climateModel, Host host) {
        this.context = context;
        this.windowManager = windowManager;
        this.settings = settings;
        this.climateModel = climateModel;
        this.host = host;
        this.plate = new DockOverlayPlate(context);
        this.row = new DockOverlayRow(context);
        this.handle = handleOf(context);
        plate.addView(handle);
        plate.addView(row);
        // 车控读数：模型由本类注入给行视图，行视图自己不认识 ClimateModel 单例。
        // 点击整段 → 回调宿主的 onClimateActivate（宿主转既有 HvacPanelManager）。
        row.bindClimate(climateModel, climateActivate);
        row.bindHome(slotHost);
        // plate 自己**不**挂点击监听：挂了就会把落在格子上的点按也当成「点空白」吃掉，
        // 点应用变成收起。收起只由自动收回与前台回调触发，本窗口不靠点空白收起。
        this.params = params(context);
        // 派单 #345 A组：用户上次拖到的 Y 位置优先于默认底边距；没有记录时走默认。
        int savedY = settings != null ? settings.positionY() : DockOverlaySettings.POSITION_UNSET;
        if (savedY != DockOverlaySettings.POSITION_UNSET) {
            this.params.y = savedY;
        }
    }

    @Override
    public boolean attach() {
        if (added) {
            return true;
        }
        if (hiding) {
            // 正在淡出的那一轮还没收尾：先把旧视图立刻摘干净，否则新视图挂上去时
            // 旧视图的动画回调会把新视图一起 removeView 掉（表现为「第一条 Dock 永远闪一下就没」）。
            finishDetach();
        }
        applyCurrentStyle();    // 挂之前先按当前档位画好，避免第一帧用上一档闪一下
        try {
            plate.setAlpha(0f);
            windowManager.addView(plate, params);
            added = true;
            fadeIn();
            AppLog.w(TAG, "window attached");
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "addView failed: " + e.getClass().getSimpleName());
            return false;       // 没悬浮窗授权 / 厂商裁掉：降级为「没有这一条」，不崩
        }
    }

    @Override
    public void detach() {
        // 窗口摘挂即刻注销车控监听：视图离开窗口后再收回调就是打到已释放的树上。
        // unbind() 内部按布尔记账，摘两次与一次等价（幂等）。
        row.unbindClimate();
        if (!added) {
            return;
        }
        if (!MotionGate.canAnimate()) {
            finishDetach();     // 系统关掉动画：直接落终态，不播过渡（MotionGate 硬要求）
            return;
        }
        // 过渡期间必须不吃触摸：这一条与 FloatBallAutoHideController 同一口径。
        // 只把 alpha 调 0 会留下一个仍然吃掉下面应用点击的透明窗口。
        params.flags = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL
                | LayoutParams.FLAG_NOT_TOUCHABLE;
        try {
            windowManager.updateViewLayout(plate, params);
        } catch (RuntimeException ignored) {
            // 已被系统摘掉：下面照样走收尾，不留假的「在屏上」
        }
        hiding = true;
        added = false;
        plate.animate()
                .alpha(0f)
                .setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_FAST_MS))
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        finishDetach();
                    }
                })
                .start();
    }

    /** 真正把视图摘掉；淡出动画结束、动画关闭、以及 attach 撞上淡出时都会走到。 */
    private void finishDetach() {
        hiding = false;
        plate.animate().cancel();
        plate.setAlpha(1f);
        // 过渡期加的那个标志位按「整组重设」撤掉，不用 &= ~ 清位：
        // DockOverlayLayeringTest 明令本文件不许出现清位写法（清位很容易顺手清错别的位，
        // 而 FLAG_NOT_FOCUSABLE 一旦被误清就是「导航中抢焦点」，是安全问题）。
        params.flags = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL;
        if (!added && onScreen) {
            try {
                windowManager.removeView(plate);
                AppLog.w(TAG, "window detached");
            } catch (RuntimeException e) {
                // 已被系统摘掉：状态照样清，不留一个假的「在屏上」
                AppLog.w(TAG, "removeView failed: " + e.getClass().getSimpleName());
            }
        }
        onScreen = false;
    }

    /** 挂上屏幕后淡入；动画关闭时直接落 1.0。 */
    private void fadeIn() {
        if (!MotionGate.canAnimate()) {
            plate.setAlpha(1f);
            onScreen = true;
            return;
        }
        onScreen = true;
        plate.animate()
                .alpha(1f)
                .setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_FAST_MS))
                .start();
    }

    @Override
    public void render(boolean expanded) {
        handle.setVisibility(expanded ? View.GONE : View.VISIBLE);
        row.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (!added) {
            return;
        }
        // 渲染前重读一次档位：设置页改底样式 / 日夜档后，活窗口在下一次重画就换过来，
        // 不必等收起再展开、更不必重启服务。
        applyCurrentStyle();
        params.height = expanded ? LayoutParams.WRAP_CONTENT : stripHeight(context);
        params.width = LayoutParams.WRAP_CONTENT;
        // 两种形态都是这一组标志位：FLAG_NOT_FOCUSABLE 一次都不许摘（PM 裁决 #1）。
        params.flags |= LayoutParams.FLAG_NOT_FOCUSABLE;
        // 再把整组标志位重设一次，把淡出过渡留下的 FLAG_NOT_TOUCHABLE 撤掉——
        // 不用 &= ~ 清位（DockOverlayLayeringTest 明令本文件不许出现清位写法：
        // 清位很容易顺手清错别的位，而 FLAG_NOT_FOCUSABLE 一旦被误清就是
        // 「导航中抢焦点」，那是安全问题）。所以「置位」那一句保持原样在上，
        // 「复位」走整组赋值。
        params.flags = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL;
        try {
            windowManager.updateViewLayout(plate, params);
        } catch (RuntimeException ignored) {
            // 窗口已被系统摘掉：下一次状态变化会重新 attach
        }
    }

    /**
     * 按落盘配置重画一次：<b>样式与日夜档都现读</b>。
     *
     * <p>这是「换底样式不作用于活窗口」的修法：以前只在服务 {@code onCreate} 读一次，
     * 设置页换档后活窗口一直是旧底。现在每次挂窗 / 重画都从这里读，页面改完当场生效；
     * 日夜档同一条路径（{@code PageNightMode} 是进程内当前生效的那套色，随时读都是新的）。
     *
     * <p>字与底<b>同一次读档</b>：底由 {@code plate.applyStyle(...)} 换，字与分隔线由
     * {@code row.applyNight(...)} 换，读的都是这一个 {@code night} 局部变量——
     * 不会出现「底已是日间、字还是夜间」的半档状态。
     *
     * <p>窗口自己<b>不缓存</b>样式与日夜档，避免出现「缓存值」与「落盘值」两份各说各话。
     */
    private void applyCurrentStyle() {
        boolean night = PageNightMode.isNight();
        row.applyNight(night);
        applyHandleLook(night);
        if (settings == null) {
            plate.applyStyle(DockOverlayStyle.DEFAULT_STYLE, night);
            return;
        }
        plate.applyStyle(settings.style(), night);
    }

    /** 收起态细横条按日夜档刷成胶囊液态指示条（零新增色值，遵循 SoftGlassScheme）。 */
    private void applyHandleLook(boolean night) {
        if (handle == null) {
            return;
        }
        android.graphics.drawable.GradientDrawable pill =
                new android.graphics.drawable.GradientDrawable();
        pill.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        int ink = SoftGlassScheme.color(context.getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0);
        pill.setColor(DockOverlayPlate.withAlpha(ink, 0.75f));
        float h = context.getResources().getDimension(R.dimen.dock_overlay_handle_height);
        pill.setCornerRadius(h / 2f);
        handle.setBackground(pill);
    }

    /**
     * 刷新展开态里的内容。
     *
     * @param slots 最新应用槽位清单；null 表示不动
     * @param now   当前时刻；null 表示不动
     * @param media 媒体状态；null 表示不动
     */
    void bindContent(List<AppItem> slots, Date now, DockOverlayMediaState media) {
        if (slots != null) {
            row.bindSlots(slots, slotHost);
        }
        if (now != null) {
            row.bindClock(now);
        }
        if (media != null) {
            row.bindMedia(media, slotHost);
        }
    }

    /** 行内容只回调四件事：开应用、开空调面板、发媒体键、重置倒计时。 */
    private final DockOverlayRow.Host slotHost = new DockOverlayRow.Host() {
        @Override
        public void onAppSlotActivate(int index) {
            if (host != null) {
                host.onAppSlotActivate(index);
            }
        }

        /**
         * 播放三键 → 原样上报宿主（服务）。
         *
         * <p>本类<b>不</b>在这里补一句 {@code onInteraction()}：倒计时的重置是服务在
         * 「动作已发出」之后做的一步，放在窗口里会让同一个动作重置两次。
         */
        @Override
        public void onMediaAction(int action) {
            if (host != null) {
                host.onMediaAction(action);
            }
        }

        @Override
        public void onInteraction() {
            // 焦点移到下一个应用也算「有人在操作」，无操作倒计时重新起算
            if (host != null) {
                host.onInteraction();
            }
        }

        @Override
        public void onHomeRequested() {
            if (host != null) {
                host.onHomeRequested();
            }
        }
    };

    /**
     * 点读数段 → 转给宿主。
     *
     * <p>本类不自己去开面板：窗口动作全在 {@link Host}，服务那边才有「既有空调面板
     * 入口是哪一个」这份知识（本包零 {@code startActivity}，也零面板构造）。
     */
    private final Runnable climateActivate = new Runnable() {
        @Override
        public void run() {
            if (host != null) {
                host.onClimateActivate();
            }
        }
    };

    /** 收起态那条细横条：只有尺寸与底色，点一下展开。 */
    private View handleOf(Context context) {
        View view = new View(context);
        view.setBackgroundResource(R.drawable.dock_overlay_handle);
        view.setFocusable(false);
        view.setContentDescription(context.getString(R.string.dock_overlay_handle_desc));
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (host != null) {
                    host.onExpandRequest();
                }
            }
        });
        // 长按横条：回桌面（派单 #345 A组）。宿主决定走哪条路（无障碍 / HOME Intent）。
        view.setLongClickable(true);
        view.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (host != null) {
                    host.onHomeRequested();
                }
                return true;
            }
        });
        // 触摸拖拽：超过 touchSlop 才算拖，小于则放行给 onClick / onLongClick。
        view.setOnTouchListener(buildDragTouchListener(context));
        // 子视图一律用 LinearLayout 的布局参数。
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_handle_width),
                context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_handle_height));
        lp.gravity = Gravity.CENTER;
        view.setLayoutParams(lp);
        return view;
    }

    /**
     * 垂直拖拽触摸监听器：拖动横条改变 Dock 底边距位置（派单 #345 A组）。
     * 拖动超过 touchSlop 才接管事件，不遮挡点击与长按。
     */
    private View.OnTouchListener buildDragTouchListener(Context context) {
        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop() * 2;
        return new View.OnTouchListener() {
            private float startRawY;
            private int startParamsY;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startRawY = event.getRawY();
                        startParamsY = params.y;
                        dragging = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        return onMove(event.getRawY());
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return onUp();
                    default:
                        return false;
                }
            }

            private boolean onMove(float rawY) {
                float dy = rawY - startRawY;
                if (!dragging && Math.abs(dy) > touchSlop) {
                    dragging = true;
                }
                if (!dragging) {
                    return false;
                }
                // params.y 是底边距（BOTTOM gravity），往上拖 rawY 减小 → y 增大
                int newY = Math.max(0, (int) (startParamsY - dy));
                params.y = newY;
                try {
                    windowManager.updateViewLayout(plate, params);
                } catch (RuntimeException ignored) { /* 窗口已被系统摘掉 */ }
                return true;
            }

            private boolean onUp() {
                if (!dragging) {
                    return false;
                }
                dragging = false;
                if (settings != null) {
                    settings.setPositionY(params.y);
                }
                return true;    // 拖拽结束：消费事件，不触发 onClick
            }
        };
    }

    /** 窗口参数：贴屏幕底边居中，高度在渲染时按展开 / 收起改。 */
    private static LayoutParams params(Context context) {
        LayoutParams lp = new LayoutParams(
                LayoutParams.WRAP_CONTENT,
                stripHeight(context),
                windowType(),
                LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_bottom_gap);
        return lp;
    }

    private static int stripHeight(Context context) {
        return context.getResources().getDimensionPixelSize(R.dimen.dock_overlay_strip_height);
    }

    /**
     * 窗口类型：API 26+ 必须用 {@code TYPE_APPLICATION_OVERLAY}，更低版本用 {@code TYPE_SYSTEM_ALERT}。
     *
     * <p>分档逻辑只有一处（{@code domain/OverlayWindowType}）。这是平台适配层，
     * 也只是「调用方」，不再自己判版本。
     */
    private static int windowType() {
        return OverlayWindowType.ofCurrent();
    }
}
