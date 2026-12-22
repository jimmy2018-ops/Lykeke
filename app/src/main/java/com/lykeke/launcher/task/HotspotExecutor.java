package com.lykeke.launcher.task;

import android.content.Context;
import android.util.Log;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 * WiFi 热点开关执行器（domain 层，P7 扩展）。
 *
 * <p>到点把热点切到任务要求的状态：{@link ScheduledTask#ACTION_ON} 打开、
 * {@link ScheduledTask#ACTION_OFF} 关闭。已经是目标状态时直接算成功（幂等），
 * 不重复调系统接口——老车机上重复开关热点会断网重连，很伤体验。
 *
 * <p>分档：是否具备热点能力只问 {@link ICapabilityGate#FEATURE_HOTSPOT_TETHER}，
 * 本类<b>不</b>判断 {@code Build.VERSION.SDK_INT}。能力不具备时返回 false 并把原因
 * 写进日志，由 {@link ScheduledTaskReceiver} 给用户「本车机不支持」的降级提示。
 *
 * <p>分层：只碰 {@link IHotspotSwitch}（平台实现 {@link PlatformHotspotSwitch}），
 * 不碰 View、不碰 SharedPreferences、不持有 Context。
 */
public class HotspotExecutor implements ITaskExecutor {

    private static final String TAG = "HotspotExecutor";

    private final IHotspotSwitch hotspot;
    private final ICapabilityGate gate;

    /** 生产装配：走系统 WifiManager 反射 + 进程能力门。 */
    public HotspotExecutor(Context context) {
        this(new PlatformHotspotSwitch(context), CapabilityGate.getInstance());
    }

    /** 测试装配：注入假 WifiManager 与假能力门。 */
    public HotspotExecutor(IHotspotSwitch hotspot, ICapabilityGate gate) {
        this.hotspot = hotspot;
        this.gate = gate != null ? gate : CapabilityGate.getInstance();
    }

    @Override
    public int type() {
        return ScheduledTask.TYPE_TOGGLE_HOTSPOT;
    }

    @Override
    public boolean execute(Context ctx, ScheduledTask task) {
        if (task == null || task.getType() != ScheduledTask.TYPE_TOGGLE_HOTSPOT) {
            return false;
        }
        if (hotspot == null || !gate.can(ICapabilityGate.FEATURE_HOTSPOT_TETHER)) {
            Log.w(TAG, "本车机不支持定时开关热点，已跳过");
            return false;
        }
        boolean turnOn = task.getAction() == ScheduledTask.ACTION_ON;
        if (hotspot.isEnabled() == turnOn) {
            // 已经是目标状态：视为执行成功，不重复调系统接口
            return true;
        }
        boolean ok = hotspot.setEnabled(turnOn);
        if (!ok) {
            Log.w(TAG, "系统未接受热点开关请求");
        }
        return ok;
    }
}
