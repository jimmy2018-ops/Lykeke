package com.lykeke.launcher.pip;

import android.util.Log;

import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 *
 * <p><b>它只做三件事</b>：判能不能嵌、建屏并装目标应用、注入触摸与释放。
 * 真正碰 {@code DisplayManager} / {@code Surface} / {@code InputManager} 的是平台层
 * {@link IVirtualDisplayHost}（生产实现 {@code pip/AndroidVirtualDisplayHost}），
 * 所以本类能在 JVM 单测里跑完整生命周期，不需要真屏幕。
 *
 * <p><b>版本分三档，不搞一刀切</b>：
 * {@link VirtualDisplayTier} 把 19~20 / 21~25 / 26+ 三档的路牌分开写，
 * 本类只问它一句「这一档能装别人吗」，不在自己身上再抄一遍版本数字
 * （{@code 项目约定.md} §4 的版本分档口径）。
 *
 * <p><b>释放是硬要求</b>：虚拟屏是系统级资源，忘了 {@code release()} 它不会自己消失，
 * 直到进程死。本类把三处出口（正常收、建屏失败、目标应用起不来）全部落到同一个
 * {@link #release()}，并且它是<b>幂等</b>的——服务被系统杀掉时 {@code onDestroy}
 * 会再调一次，那一次必须是安全的空操作。
 */
public final class VirtualDisplayController implements IVirtualDisplayController {

    private static final String TAG = "VirtualDisplay";

    /** 虚拟屏名：只用于系统 dumpsys 里辨认，不含任何用户信息。 */
    private static final String DISPLAY_NAME = "lykeke-embed";

    private final IVirtualDisplayHost host;
    /** 能力门：本项目「能不能建虚拟屏」的唯一判据（能力 105）。 */
    private final ICapabilityGate gate;
    /** 目标应用包名来源；null 表示没配。 */
    private final Target target;
    /** 已建屏时记下尺寸，注入触摸要按它换算；未建屏时为 0。 */
    private int displayWidth;
    private int displayHeight;
    /** 画面视图尺寸（宿主告诉我们的），注入时按它换算。 */
    private int viewWidth;
    private int viewHeight;
    /** 当前触摸点（按下后要跟着移动事件走）。 */
    private int touchX;
    private int touchY;
    private boolean pressing;

    /** 目标应用包名的出口。抽成接口是为了让单测不必碰落盘。 */
    public interface Target {
        /**
         * 当前目标应用包名。
         *
         * @return 包名；没配时为空串（不返回 null）
         */
        String packageName();
    }

    /**
     * @param host  平台出口；null 时一律判不能嵌（宁可置灰也不误放行）
     * @param gate  能力门；null 视同不注入，结论同上
     * @param target 目标包名来源；null 视同没配
     */
    public VirtualDisplayController(IVirtualDisplayHost host, ICapabilityGate gate, Target target) {
        this.host = host;
        this.gate = gate;
        this.target = target;
    }

    /**
     * 生产装配：走 {@code EffectiveGate}，用户在车型设置里改档时判定跟着变。
     *
     * @param host    平台出口
     * @param gate    能力门
     * @param packageName 当前目标包名，可为空串
     * @return 控制器，永不返回 null
     */
    public static VirtualDisplayController attach(IVirtualDisplayHost host, ICapabilityGate gate,
                                                  final String packageName) {
        return new VirtualDisplayController(host, gate, new Target() {
            @Override
            public String packageName() {
                return packageName == null ? "" : packageName;
            }
        });
    }

    // ---------------- 判定 ----------------

    /**
     * 能不能把目标应用嵌进来：业务功能点 1031 放行<b>且</b>这一档能装他 App<b>且</b>配了目标。
     *
     * <p>三道缺一不可，理由各不相同：
     * <ul>
     *   <li>业务功能点是台账入口——将来某平台版本够但不给用，改映射即可；</li>
     *   <li>档位回答「建得出屏 / 装得进别人」——那两条是平台事实，不是我们的选择；</li>
     *   <li>目标包名回答「装谁」——没配就没得嵌，此时不是能力不足而是还没选。</li>
     * </ul>
     */
    @Override
    public boolean canEmbed() {
        return reasonCode().isEmpty();
    }

    @Override
    public String reasonOf() {
        return reasonCode();
    }

    /**
     * 不能嵌的原因码（能嵌时为空串）；也是 {@link #canEmbed()} 的唯一判据。
     *
     * <p>顺序即优先级：先报「这台车不行」再说「还没选应用」——前者用户改不了，
     * 后者用户下一步就能改，先说改不了的那条才是诚实的。
     */
    private String reasonCode() {
        if (host == null || gate == null) {
            return REASON_NO_VIRTUAL_DISPLAY;
        }
        if (!FeatureAccess.canOpen(FeatureFlags.FEATURE_VIRTUAL_DISPLAY_EMBED, gate)) {
            return REASON_NO_VIRTUAL_DISPLAY;
        }
        if (!VirtualDisplayTier.canEmbedForeignApp(gate.sdkInt())) {
            return REASON_CANNOT_EMBED_APP;
        }
        if (targetPackage().isEmpty()) {
            return REASON_NO_TARGET;
        }
        return "";
    }

    /**
     * 这一档能把画面嵌到多深（三档，供界面文案与诊断用）。
     *
     * @return {@link VirtualDisplayTier} 的三档值；门不放行时为 {@code TIER_UNSUPPORTED}
     */
    public int tier() {
        if (gate == null) {
            return VirtualDisplayTier.TIER_UNSUPPORTED;
        }
        return VirtualDisplayTier.of(gate.sdkInt());
    }

    // ---------------- 建屏 ----------------

    /**
     * 建屏并把目标应用放上去。
     *
     * <p>三道关：能力门 / 尺寸 / 目标包名。任何一道不过都<b>不建屏</b>——
     * 建了再释放是最容易漏掉 release 的写法，不如压根不建。
     */
    @Override
    public boolean embed(int width, int height) {
        if (!canEmbed()) {
            Log.w(TAG, "embed refused: " + reasonCode());
            return false;
        }
        if (width <= 0 || height <= 0) {
            Log.w(TAG, "embed refused: bad size " + width + "x" + height);
            return false;
        }
        if (isActive()) {
            // 已经建过：只改尺寸，不重建——重建会让里头的应用回到桌面。
            return resize(width, height);
        }
        if (!host.create(DISPLAY_NAME, width, height)) {
            Log.w(TAG, "create failed: " + host.lastFailureReason());
            release();                     // 平台层承诺不留半成品，这里再兜一次
            return false;
        }
        displayWidth = width;
        displayHeight = height;
        if (!host.launchAppOnDisplay(targetPackage())) {
            Log.w(TAG, "launch on display failed: " + targetPackage());
            release();                     // 屏建出来了但没人用：必须收掉
            return false;
        }
        return true;
    }

    /**
     * 改虚拟屏尺寸（卡片随布局变宽变高时用）。
     *
     * @param width  新宽（像素）
     * @param height 新高（像素）
     * @return true 表示屏在且尺寸已更新
     */
    private boolean resize(int width, int height) {
        if (!host.isActive()) {
            return false;
        }
        // 平台层的 create 在「已建」时按 resize 处理（见 AndroidVirtualDisplayHost）
        if (!host.create(DISPLAY_NAME, width, height)) {
            return false;
        }
        displayWidth = width;
        displayHeight = height;
        return true;
    }

    // ---------------- 触摸注入 ----------------

    /**
     * 告诉控制器画面视图的尺寸：注入时按它把本地坐标换算到虚拟屏。
     *
     * @param width  画面视图宽（像素）
     * @param height 画面视图高（像素）
     */
    public void setViewSize(int width, int height) {
        this.viewWidth = width;
        this.viewHeight = height;
    }

    /**
     * 注入一次触摸。
     *
     * <p><b>坐标换算必须走 {@link TouchMapping}</b>：屏幕像素与虚拟屏像素不是 1:1，
     * 在这里手写一次加减乘除就等于把那份可单测的纯函数绕过去了。
     * 落在画面外（{@link TouchMapping#toVirtual} 返回 null）时<b>不注入</b>——
     * 夹进边界会变成「在卡片外滑一下 = 在对方界面右下角点一下」。
     *
     * <p><b>按下 / 移动 / 抬起三态</b>：移动事件没有坐标时沿用上一个点（手指没动），
     * 抬起事件也要带坐标（系统按坐标决定落在哪个控件上）。按下之前的移动一律丢弃。
     */
    @Override
    public boolean injectTouch(int action, float localX, float localY) {
        if (!isActive()) {
            return false;
        }
        if (action == ACTION_DOWN) {
            TouchMapping.Point point = map(localX, localY);
            if (point == null) {
                return false;              // 起手就在画面外：这一轮手势不是给虚拟屏的
            }
            touchX = point.x;
            touchY = point.y;
            pressing = true;
            return host.inject(ACTION_DOWN, touchX, touchY);
        }
        if (action == ACTION_UP) {
            if (!pressing) {
                return false;
            }
            pressing = false;
            // 抬手点也要换算：手指可能一路拖到画面外才松，此时沿用最后一次画面内的点
            TouchMapping.Point point = map(localX, localY);
            if (point != null) {
                touchX = point.x;
                touchY = point.y;
            }
            return host.inject(ACTION_UP, touchX, touchY);
        }
        if (action == ACTION_MOVE) {
            if (!pressing) {
                return false;
            }
            TouchMapping.Point point = map(localX, localY);
            if (point != null) {
                touchX = point.x;
                touchY = point.y;
            }
            return host.inject(ACTION_MOVE, touchX, touchY);
        }
        return false;
    }

    /** 一次换算；尺寸未知或点在画面外时返回 null。 */
    private TouchMapping.Point map(float localX, float localY) {
        return TouchMapping.toVirtual(Math.round(localX), Math.round(localY),
                viewWidth, viewHeight, displayWidth, displayHeight);
    }

    /**
     * 当前触摸点（虚拟屏坐标），诊断与单测用。
     *
     * @return {@code [x, y]}，未按下时为 {@code [0, 0]}
     */
    public int[] touchPoint() {
        return new int[]{touchX, touchY};
    }

    /** 是否在一次按下与抬起之间。 */
    public boolean isPressing() {
        return pressing;
    }

    // ---------------- 释放 ----------------

    @Override
    public boolean isActive() {
        return host != null && host.isActive();
    }

    /**
     * 释放虚拟屏。幂等：重复调用是安全空操作。
     *
     * <p>顺手把本类的坐标状态清掉——下次 {@link #embed(int, int)} 是全新的一轮，
     * 留着上一轮的 {@code pressing} 会让第一次注入被当成「移动」而不是「按下」。
     */
    @Override
    public void release() {
        if (host != null) {
            try {
                host.release();
            } catch (RuntimeException e) {
                Log.w(TAG, "release failed", e);
            }
        }
        displayWidth = 0;
        displayHeight = 0;
        touchX = 0;
        touchY = 0;
        pressing = false;
    }

    /**
     * 虚拟屏尺寸；未建屏时为 {@code [0, 0]}。
     *
     * @return {@code [width, height]}
     */
    public int[] displaySize() {
        return new int[]{displayWidth, displayHeight};
    }

    /** 目标包名（没配时为空串）。 */
    private String targetPackage() {
        if (target == null) {
            return "";
        }
        String name = target.packageName();
        return name == null ? "" : name.trim();
    }
}
