package com.lykeke.launcher.amap;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.util.Log;

import com.lykeke.launcher.daynight.DayNightController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 高德地图车机版广播协议转换总线。
 * 解析标准高德广播 (AUTONAVI_STANDARD_BROADCAST_SEND)，向表现层派发导航与日夜模式数据。
 *
 * 把 {@code Bundle} 拍平成 {@code Map}、把解析结果派发给监听者。所有字段名、容错规则、
 * 截断上限都在那个纯函数类里，<b>本类不再有自己的解析分支</b>。
 * 这样拆的理由很实在：{@code Bundle} 在 JVM 单测里是返回默认值的空实现桩，
 * 解包留在本类就等于「一条断言都写不出来，只能上真机看崩不崩」。
 */
public class AmapBridge implements IAmapBridge {

    private static final String TAG = "AmapBridge";

    public static final String ACTION_AMAP_SEND = "AUTONAVI_STANDARD_BROADCAST_SEND";
    public static final String ACTION_AMAP_RECV = "AUTONAVI_STANDARD_BROADCAST_RECV";

    public static final String EXTRA_KEY_TYPE = "KEY_TYPE";
    public static final String EXTRA_STATE = "EXTRA_STATE";
    public static final String EXTRA_DAY_NIGHT_MODE = "EXTRA_DAY_NIGHT_MODE";

    public static final int TYPE_STATE = 10019;
    public static final int TYPE_GUIDE_INFO = 12205;
    public static final int TYPE_HUD_EXTRAS = 10031;
    /** 高德 TMC 路况段广播类型（形态取自公开广播协议，语义未在真机验证）。 */
    public static final int TYPE_TMC = 13011;
    /** TMC 路况段载荷的 extra 名（唯一口径在 {@link AmapHudBridge#KEY_TMC_SEGMENT}）。 */
    public static final String EXTRA_TMC_SEGMENT = AmapHudBridge.KEY_TMC_SEGMENT;
    /** 单条广播最多接受的路况段数，超出截断（唯一口径在 {@link AmapHudBridge#MAX_TMC_SEGMENTS}）。 */
    public static final int MAX_TMC_SEGMENTS = AmapHudBridge.MAX_TMC_SEGMENTS;
    /** 车道载荷的 extra 名（唯一口径在 {@link AmapHudBridge#KEY_DRIVE_WAY}）。 */
    public static final String EXTRA_DRIVE_WAY = AmapHudBridge.KEY_DRIVE_WAY;

    public static final int STATE_DAY = 37;
    public static final int STATE_NIGHT = 38;

    private static volatile AmapBridge instance;
    private final Context context;
    private final List<GuideListener> listeners = new CopyOnWriteArrayList<GuideListener>();
    private final List<TmcListener> tmcListeners = new CopyOnWriteArrayList<TmcListener>();
    private AmapBroadcastReceiver receiver;
    private boolean isListening = false;

    private int currentDayNightMode = -1;
    private String lastCurRoad = "";
    private String lastNextRoad = "";
    private int lastIconType = 0;
    private int lastRemainDist = 0;
    private int lastRemainTime = 0;
    private int lastSegDist = 0;
    private int lastRouteDist = 0;

    public AmapBridge(Context context) {
        this.context = context != null ? context.getApplicationContext() : null;
    }

    public static AmapBridge getInstance(Context context) {
        if (instance == null) {
            synchronized (AmapBridge.class) {
                if (instance == null) {
                    instance = new AmapBridge(context);
                }
            }
        }
        return instance;
    }

    @Override
    public synchronized void startListening() {
        if (isListening || context == null) {
            return;
        }
        if (receiver == null) {
            receiver = new AmapBroadcastReceiver(this);
        }
        IntentFilter filter = new IntentFilter(ACTION_AMAP_SEND);
        context.registerReceiver(receiver, filter);
        isListening = true;
        requestGuideBroadcast();
    }

    /**
     * 摘掉系统接收器。
     *
     *
     * <p>改前是一句无条件的 {@code unregisterReceiver}。桌面销毁时
     * （{@code desktop/LauncherTeardown#releaseSignals}）会调到它，而那一刻
     * 工具箱页 / 它弹出的二级页<b>可能正开着</b>——它们各自登记了
     * {@link GuideListener}，回调链好好的，接收器却被摘了。
     * 于是车机的日夜广播进不来，那些页面冻在打开时的档位上，
     * 日/夜两张截图 SHA-256 一字不差。
     *
     * <p><b>为什么「有监听者就留着」是对的语义</b>：接收器存在的唯一理由是
     * 把广播喂给监听者。监听者没了它就该摘（省电、不空转），监听者还在它就该在。
     * 按这条判，不需要谁去记「有几个页面开过」——调用方只管自己的登记与注销。
     *
     * <p>请求方（桌面的 {@code stopListening()}）语义不变：它「不要再听了」这件事
     * 已经由它自己先 {@code unregisterGuideListener} 表达过；本方法只补一层
     * 「别人还在听」的保护。
     */
    @Override
    public synchronized void stopListening() {
        if (!isListening || context == null) {
            return;
        }
        if (hasAnyListener()) {
            return;   // 还有消费方，接收器必须继续供着（理由见方法注释）
        }
        if (receiver != null) {
            try {
                context.unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
        }
        isListening = false;
    }

    /**
     * 此刻还有没有消费方在听（引导 + 路况两张表一起看）。
     *
     * <p>抽成方法而不是在 {@link #stopListening()} 里写两个 {@code isEmpty()}：
     * 这条判据根本不存在（无条件摘），才让桌面退出时摘掉工具箱页正依赖的接收器。
     *
     * <p><b>为什么是包内可见而不是 private</b>：这条判据是本轮的根因所在，
     * 必须有单测直接钉住。JVM 单测拿不到真的 {@code registerReceiver}
     * （那个方法靠注入的 Context，测试里为 null），只能从判据这一层验；
     * 判据若是 private，就只剩「绕一大圈间接推断」这一条路，验不实。
     * 同包可见即可测，不必开成公开 API。
     *
     * @return true 表示至少还有一个引导监听者或路况监听者
     */
    boolean hasAnyListener() {
        return !listeners.isEmpty() || !tmcListeners.isEmpty();
    }

    @Override
    public void registerGuideListener(GuideListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
            if (lastIconType > 0 || !lastCurRoad.isEmpty()) {
                listener.onGuideUpdate(lastCurRoad, lastNextRoad, lastIconType,
                        lastRemainDist, lastRemainTime);
            }
            if (currentDayNightMode != -1) {
                listener.onDayNightModeChanged(currentDayNightMode);
            }
        }
    }

    public int getCurrentDayNightMode() {
        return currentDayNightMode;
    }

    /** 到下一引导点的距离（米），最近一次解析的原值；无数据返回 0。 */
    public int segRemainDist() {
        return lastSegDist;
    }

    /** 到终点的剩余距离（米），最近一次解析的原值；无数据返回 0。 */
    public int routeRemainDist() {
        return lastRouteDist;
    }

    @Override
    public void unregisterGuideListener(GuideListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    @Override
    public void registerTmcListener(TmcListener listener) {
        if (listener != null && !tmcListeners.contains(listener)) {
            tmcListeners.add(listener);
        }
    }

    @Override
    public void unregisterTmcListener(TmcListener listener) {
        if (listener != null) {
            tmcListeners.remove(listener);
        }
    }

    public void dispatchAmapIntent(Bundle extras) {
        if (extras == null) {
            return;
        }
        int keyType = extras.getInt(EXTRA_KEY_TYPE, -1);
        parseDayNightMode(extras, keyType);
        parseGuideInfo(extras);
        parseDriveWay(extras);
        parseTmc(extras);
    }

    private void parseDayNightMode(Bundle extras, int keyType) {
        int mode = -1;
        if (extras.containsKey(EXTRA_DAY_NIGHT_MODE)) {
            mode = extras.getInt(EXTRA_DAY_NIGHT_MODE, -1);
        } else if (keyType == TYPE_STATE && extras.containsKey(EXTRA_STATE)) {
            int state = extras.getInt(EXTRA_STATE, -1);
            if (state == STATE_DAY) {
                mode = 0;
            } else if (state == STATE_NIGHT) {
                mode = 1;
            }
        }
        if (mode != -1) {
            dispatchDayNightDirect(mode);
        }
    }

    /**
     * 车机报来的一档：先让调度器记住它（落盘），再派发给界面。
     *
     * {@link GuideListener}，页面确实换了档、落盘值却一动不动——
     *
     * <p><b>顺序不能反</b>：先落盘再派发。派发会去动 View，一旦那一步抛异常，
     * 反过来写就会留下「界面切了一半、档位没记住」的半截状态；先落盘则最坏是
     * 「记住了但这一帧没刷到」，下一次 {@code commitMode} 会补上。
     *
     * <p><b>去重只挡派发、不挡落盘</b>：车机会反复重发同一条广播，每次都刷一遍界面是白刷；
     * 但「此刻它仍是车机的结论」这件事每次都要刷新，否则开机时那个时刻看起来已经过期。
     * 因此去重判据只管监听者那一圈；记忆那一步同样经
     * {@code DayNightController#onVehicleModeReported}，拒收（手动档）时不记。
     *
     * 车机广播整条忽略——包括界面那一圈。改前这里只管落盘那一步要不要走，监听者照旧收到，
     * 于是「落盘没变、界面却翻了档」，用户看到的是一个不生效的手动开关。
     * 桥只拿一个布尔值当判据，调度策略仍在 {@code DayNightController} 里，本类不碰
     * {@code SCHEDULE_*} 常量、不读设置——分层边界不因为这条判据被穿透。
     */
    public void dispatchDayNightDirect(int mode) {
        if (mode == -1) {
            return;
        }
        DayNightController controller = DayNightController.peekInstance();
        // 没有调度器时（manifest 静态接收器先把进程拉起来那一刻）无从判定收不收，
        // 照旧派发给界面——宁可多刷一帧，也不能让页面收不到广播。
        if (controller != null && !controller.onVehicleModeReported(mode)) {
            return;
        }
        if (mode != currentDayNightMode) {
            currentDayNightMode = mode;
            for (GuideListener listener : listeners) {
                listener.onDayNightModeChanged(currentDayNightMode);
            }
        }
    }

    public void dispatchGuideDirect(String cur, String next, int icon, int segDist, int routeDist, int remainTime) {
        int remainDist = routeDist > 0 ? routeDist : segDist;
        lastCurRoad = cur != null ? cur : "";
        lastNextRoad = next != null ? next : "";
        lastIconType = icon;
        lastRemainDist = remainDist;
        lastRemainTime = remainTime;
        lastSegDist = segDist;
        lastRouteDist = routeDist;

        for (GuideListener listener : listeners) {
            listener.onGuideUpdate(lastCurRoad, lastNextRoad, lastIconType,
                    lastRemainDist, lastRemainTime);
        }
    }

    private void parseGuideInfo(Bundle extras) {
        boolean hasGuide = extras.containsKey("CUR_ROAD_NAME") || extras.containsKey("NEXT_ROAD_NAME")
                || extras.containsKey("ICON") || extras.containsKey("ROUTE_REMAIN_DIS");
        if (!hasGuide) {
            return;
        }
        String cur = extras.getString("CUR_ROAD_NAME", "");
        String next = extras.getString("NEXT_ROAD_NAME", "");
        int icon = extras.getInt("ICON", 0);
        int segDist = extras.getInt("SEG_REMAIN_DIS", 0);
        int routeDist = extras.getInt("ROUTE_REMAIN_DIS", 0);
        int remainTime = extras.getInt("ROUTE_REMAIN_TIME", 0);
        dispatchGuideDirect(cur, next, icon, segDist, routeDist, remainTime);
    }

    // ================================================================ 车道（#84 handleDriveWay）

    /** 车道一路：取值交给 {@link AmapHudBridge#handleDriveWay(Map)}，本方法只负责拍平与派发。 */
    private void parseDriveWay(Bundle extras) {
        AmapHudBridge.Lanes lanes = handleDriveWay(extras);
        if (lanes == null) {
            return;
        }
        notifyDriveWay(lanes.count, lanes.types, lanes.status);
    }

    /**
     * 车道载荷 → 结构化对象。
     *
     * <p>把 {@code Bundle} 里三个相关 key 拍成 {@code Map} 再交给纯函数解包，
     * 本方法不含任何解析分支 —— 单测直接打 {@link AmapHudBridge#handleDriveWay(Map)}。
     *
     * @param extras 广播 extras，可为 null
     * @return 车道结构；没有车道信息时返回 null
     */
    public static AmapHudBridge.Lanes handleDriveWay(Bundle extras) {
        if (extras == null) {
            return null;
        }
        if (!extras.containsKey(EXTRA_DRIVE_WAY)
                && !extras.containsKey(AmapHudBridge.KEY_LANE_COUNT)) {
            return null;
        }
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        copyIfPresent(extras, values, EXTRA_DRIVE_WAY);
        copyIfPresent(extras, values, AmapHudBridge.KEY_LANE_COUNT);
        copyIfPresent(extras, values, AmapHudBridge.KEY_LANE_TYPES);
        copyIfPresent(extras, values, AmapHudBridge.KEY_LANE_STATUS);
        return AmapHudBridge.handleDriveWay(values);
    }

    /** 保留原类型地取一个 extra（{@code Bundle.get} 对上 {@code int[]} / {@code byte[]} 最稳）。 */
    private static void copyIfPresent(Bundle extras, Map<String, Object> values, String key) {
        if (!extras.containsKey(key)) {
            return;
        }
        Object value = extras.get(key);
        if (value != null) {
            values.put(key, value);
        }
    }

    public void parseDriveWayBytes(byte[] bytes) {
        AmapHudBridge.Lanes lanes = AmapHudBridge.fromBytes(bytes);
        if (lanes != null) {
            notifyDriveWay(lanes.count, lanes.types, lanes.status);
        }
    }

    public void parseDriveWayJson(String jsonStr) {
        AmapHudBridge.Lanes lanes = AmapHudBridge.fromJson(jsonStr);
        if (lanes != null) {
            notifyDriveWay(lanes.count, lanes.types, lanes.status);
        }
    }

    private void notifyDriveWay(int count, int[] types, int[] status) {
        if (count <= 0) {
            return;
        }
        for (GuideListener listener : listeners) {
            listener.onDriveWayUpdate(count, types, status);
        }
    }

    // ================================================================ 路况（#84 handleTmc）

    /**
     * 路况段（TMC）解析。
     *
     * <p>触发判据只看 extra 是否存在，<b>不要求</b> {@code KEY_TYPE == TYPE_TMC}：
     * 真实高德广播是否随 TMC 一起带 keyType 未在真机验证，容错优先。
     * 段值按原样透传，等级语义与钳制由消费方（{@code hud/Tmc.normalize}）负责 ——
     * amap 包只做语法解析，不认识等级。
     */
    public void parseTmc(Bundle extras) {
        if (extras == null || !extras.containsKey(EXTRA_TMC_SEGMENT)) {
            return;
        }
        parseTmcPayload(extras.get(EXTRA_TMC_SEGMENT));
    }

    /**
     * 路况载荷 → 原始段值序列。
     *
     * <p>与 {@link #handleDriveWay(Bundle)} 同风格：把「取值」与「解包」拆开，
     * 好让 debug 探针与单测直接喂一种形态 —— {@code Bundle} 在 JVM 单测里是空实现桩，
     * 取不出值，只能从纯函数那一层验。
     *
     * @param raw extra 里的原始值；null 或切不出数字时返回 null
     */
    public static int[] handleTmc(Object raw) {
        return AmapHudBridge.handleTmc(raw);
    }

    /**
     * 按形态解析一份 TMC 载荷并派发（四种形态：{@code int[]} / {@code byte[]} /
     * 以 {@code [} 开头的 JSON 串 / 其它分隔串）。
     *
     * @param raw extra 里的原始值；null 或切不出数字时不派发
     */
    public void parseTmcPayload(Object raw) {
        int[] levels = handleTmc(raw);
        if (levels == null || levels.length == 0) {
            return;
        }
        notifyTmc(levels);
    }

    /** 供 debug 探针与单测直接注入，不经过广播。 */
    public void dispatchTmcDirect(int[] levels) {
        if (levels == null || levels.length == 0) {
            return;
        }
        notifyTmc(levels);
    }

    private void notifyTmc(int[] levels) {
        int[] payload = levels;
        if (payload.length > MAX_TMC_SEGMENTS) {
            int[] cut = new int[MAX_TMC_SEGMENTS];
            System.arraycopy(payload, 0, cut, 0, MAX_TMC_SEGMENTS);
            payload = cut;
        }
        int segCount = payload.length;
        // 只记段数：段值是路况，不涉及人车身份；有这一行才能把「广播收到了」与
        // 「下游没发出去」在日志里分开，真机排障第一眼要看的就是它。
        Log.i(TAG, "TMC 解析完成 段数=" + segCount);
        for (TmcListener listener : tmcListeners) {
            listener.onTmcUpdate(segCount, payload);
        }
    }

    /** 请求高德补齐引导与扩展项广播（一次广播，不订阅、不轮询、不联网）。 */
    private void requestGuideBroadcast() {
        if (context == null) {
            return;
        }
        try {
            Intent req = new Intent(ACTION_AMAP_RECV);
            req.putExtra(EXTRA_KEY_TYPE, TYPE_HUD_EXTRAS);
            context.sendBroadcast(req);
        } catch (Exception ignored) {
        }
    }
}
