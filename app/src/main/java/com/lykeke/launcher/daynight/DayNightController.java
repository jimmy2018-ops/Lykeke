package com.lykeke.launcher.daynight;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.Calendar;

/**
 * 日夜模式调度实现（domain 层，对应 docs/ARCHITECTURE.md 2.8 节）。
 *
 * <p>把「什么时候切日间 / 夜间」落到三件具体的事上：
 * <ol>
 *   <li><b>算</b>：窗口判定与下一次切换点交给 {@link DayNightWindow}（纯算术，可单测）；</li>
 *   <li><b>定</b>：用 {@link AlarmManager#setExact} 在下一个切换点叫醒自己（API 19 可用），
 *       闹钟只管「到点重算一次」，不常驻、不轮询；</li>
 *   <li><b>跟随</b>：高档车机的光感存在时按光照度跟随（{@link LightFollower}），
 *       没有光感就退回纯定时并明确告知，不静默失灵。</li>
 * </ol>
 *
 * <p>分层：本类在 domain 层，碰 AlarmManager / StorageRepository，不碰任何 View；
 * 界面只调 {@link #start} / {@link #stop} 与几个设置方法。所有设置变更都由
 * {@link DayNightSettings} 走 commit() 同步落盘，熄火断电不丢。
 *
 * <p>分档：是否具备跟随能力只问 {@link ICapabilityGate}（版本门槛）+ 本机是否真有光感
 * （运行时探测，按 ARCHITECTURE 4.5 节规则不进 {@code can()}），本类不判 SDK_INT。
 *
 * <p>可测性：时间源与存储都从构造注入，{@link Context} 允许为 null（单测态）。
 * 没有 Context 时不挂闹钟、不读光感，但时间判定、落盘、回调全部照常工作。
 */
public final class DayNightController implements IDayNightController {

    /** 到点切换广播 action，由 {@link DayNightReceiver} 接收。 */
    public static final String ACTION_SWITCH = "com.lykeke.launcher.action.DAYNIGHT_SWITCH";

    /** 切换闹钟的 PendingIntent 请求码，固定值才能被取消掉。 */
    public static final int REQUEST_CODE_SWITCH = 0x0D4E;

    private static final String REASON_BAD_MODE = "只能切换到日间或夜间";
    private static final String REASON_BAD_SCHEDULE = "没有这种切换方式";
    private static final String REASON_BAD_TIME = "切换时间不合法：小时 0-23、分钟 0-59，且日夜起点不能相同";
    private static final String REASON_NO_SENSOR = "本车机没有光感，已改为按时间切换";
    private static final String REASON_SAVE_FAILED = "设置未能保存，请重试";
    private static final String REASON_ALARM_FAILED = "定时切换未能登记，可能被系统限制";

    /** 生产时间源：只读系统墙钟，注入后单测可替换。 */
    private static final TimeSource SYSTEM_CLOCK = new TimeSource() {
        @Override
        public long nowMillis() {
            return System.currentTimeMillis();
        }
    };

    private static volatile DayNightController instance;

    private final Context appContext;
    private final DayNightSettings settings;
    private final DayNightApplier applier;
    private final ICapabilityGate gate;
    private final TimeSource clock;

    private volatile int currentMode;
    private volatile boolean active;
    private LightFollower lightFollower;

    /**
     * @param context 任意 Context，内部取 applicationContext；为 null 时不挂闹钟、不读光感
     * @param settings 设置源；为 null 时退化为纯内存
     * @param applier 应用端；为 null 时自建一个
     * @param gate 能力门；为 null 时取进程单例
     * @param clock 时间源；为 null 时用系统墙钟
     */
    public DayNightController(Context context, DayNightSettings settings, DayNightApplier applier,
                              ICapabilityGate gate, TimeSource clock) {
        this.appContext = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.settings = settings != null ? settings : new DayNightSettings(null);
        this.applier = applier != null ? applier : new DayNightApplier(this.appContext);
        this.gate = gate != null ? gate : CapabilityGate.getInstance();
        this.clock = clock != null ? clock : SYSTEM_CLOCK;
        this.currentMode = this.settings.lastMode();
    }

    /** 生产装配：存储、能力门、时间源全部走本机默认实现。 */
    public static DayNightController create(Context context) {
        StorageRepository storage = context != null ? StorageRepository.getInstance(context) : null;
        return new DayNightController(context, new DayNightSettings(storage),
                newApplier(context), CapabilityGate.getInstance(), SYSTEM_CLOCK);
    }

    /**
     * 否则传 null——非 820A / 模拟器上系统写通路不存在，应用内日夜切换不受影响。
     */
    private static DayNightApplier newApplier(Context context) {
        IDayNightSystemWriter writer = null;
        try {
            if (context != null
                    && CapabilityGate.getInstance().can(ICapabilityGate.FEATURE_CAR_CONTROL)) {
                writer = new com.lykeke.launcher.data.EcarxSystemSettingWriter(context);
            }
        } catch (Throwable ignored) {
            writer = null;   // 能力门或构造异常都不拦日夜切换
        }
        return new DayNightApplier(context, writer);
    }

    /** 进程内单例：Activity 与 {@link DayNightReceiver} 共用同一份调度状态。 */
    public static DayNightController getInstance(Context context) {
        if (instance == null) {
            synchronized (DayNightController.class) {
                if (instance == null) {
                    instance = create(context);
                }
            }
        }
        return instance;
    }

    /** 已存在的单例；没有就返回 null（广播接收器用，不主动拉起进程）。 */
    public static DayNightController peekInstance() {
        return instance;
    }

    /**
     *
     * <p><b>这条路径此前是断的，而且断得看不出来</b>：广播确实到了进程
     * （桌面经由 {@code AmapBridge} 的动态接收器，其余页面经由同一个桥），页面也确实换了档，
     * 但那一切都止步于 UI 层——{@code AmapBridge} 只把结果派发给
     * {@code IAmapBridge.GuideListener}，没有任何一方把它写进本控制器的状态，
     *
     * <p><b>为什么入口在本类而不是各个调用方</b>：档位是个状态，状态只该有一个写入口。
     * 桌面、单页、将来的任何消费方都只把「车机说是哪一档」交给这里，由 {@link #commitMode}
     * 统一去重、落盘、派发——三处各写一份就会出现「界面已经是夜间、落盘还是白天」。
     *
     * <p><b>只采纳，不自己判读系统信号</b>：本方法信调用方给的档（那是车机的结论），
     * 不回头看墙钟。守时的责任在 {@link #onAlarmFired()}：到点它会把越界的广播档按时间翻过去。
     *
     * <b>手动 &gt; 车机广播 &gt; 整点调度</b>，契约依据是
     * {@link IDayNightController#SCHEDULE_MANUAL} 那句「只认 {@code setManualMode(int)}」。
     * 理由不是形式上的先后：用户选手动的目的就是「别再自动翻」，一条广播能把它覆盖掉，
     * 这个开关就等于不存在。忽略必须是**整条**——不落盘、不改当前档、也不让上层派发给界面；
     * 只挡住落盘而界面照旧翻档，等于只修了一半。
     *
     * <p>所以本方法有返回值：收不收由控制器一处决定，调用方按这个布尔值决定要不要派发。
     *
     * @param mode {@code 0} 日 / {@code 1} 夜；其它值一律忽略（广播里出现脏值不许改现状）
     * @return true 表示这一档已被收下（已落盘、已派发）；false 表示拒收
     *         （手动档，或脏值），调用方不得再派发给界面
     */
    public boolean onVehicleModeReported(int mode) {
        if (!DayNightHelper.isValidMode(mode)) {
            return false;
        }
        if (settings.scheduleMode() == SCHEDULE_MANUAL) {
            return false;
        }
        commitMode(mode);
        return true;
    }

    // ---------------- 生命周期 ----------------

    @Override
    public void start(Listener l) {
        active = true;
        refreshMode();
        if (l != null) {
            applier.addListener(l);
        }
        followLightIfNeeded();
        armNextSwitch();
    }

    @Override
    public void stop() {
        active = false;
        cancelAlarm();
        stopLightFollow();
        applier.clearListeners();
    }

    /**
     * 开机重排：只重挂闹钟，不注册界面回调、不改当前模式。
     *
     * <p>由 {@link DayNightReceiver} 收到 ACTION_BOOT_COMPLETED 后调用，
     * 保证熄火断电期间错过的切换点在下次开机后仍按配置生效。
     */
    public void reschedule() {
        active = true;
        armNextSwitch();
    }

    /**
     * 闹钟到点：按时间翻档并排下一次。桌面没起来时什么也不做，不留僵尸闹钟。
     *
     * 本调度段里上一次决定（那是给「熄火重启」用的），可闹钟到点的语义恰恰相反——
     * 它<b>就是</b>那个新决定：18:00 到了就该是夜间，哪怕三分钟前车机还报着日间。
     * 两条路的差别只在这一句，所以拆成两个入口而不是在 {@code resolveMode} 里加分支参数。
     */
    public void onAlarmFired() {
        if (!active) {
            return;
        }
        commitMode(modeAt(clockHour(), clockMinute()));
        armNextSwitch();
    }

    // ---------------- 查询 ----------------

    @Override
    public int currentMode() {
        int mode = currentMode;
        if (!DayNightHelper.isValidMode(mode)) {
            mode = resolveMode();
            currentMode = mode;
        }
        return mode;
    }

    @Override
    public int scheduleMode() {
        return settings.scheduleMode();
    }

    /** 按配置的起止时间算某一时刻该用哪一档；日间窗口允许跨零点。 */
    public int modeAt(int hour, int minute) {
        return DayNightWindow.from(settings).modeAt(hour, minute);
    }

    /**
     * 严格晚于 {@code nowMillis} 的下一个切换点（日间起点或夜间起点里更近的那个）。
     *
     * @param nowMillis 当前时刻（墙钟毫秒）
     * @return 下一次该重算模式的时刻，恒大于入参且不超过 24 小时
     */
    public long nextSwitchAt(long nowMillis) {
        return DayNightWindow.from(settings).nextSwitchAt(nowMillis);
    }

    /** 本机能否真正跟随光感 / 系统日夜信号；不能就别让用户选传感器档。 */
    public boolean sensorFollowAvailable() {
        if (!gate.can(ICapabilityGate.FEATURE_BASE)) {
            return false;
        }
        return LightFollower.hasLightSensor(appContext) || applier.hasSystemUiMode();
    }

    /**
     * 日间起点小时（当前落盘值）。
     *
     * <p>给设置界面读回填用：界面不许碰 {@link DayNightSettings} 背后的存储，
     * 只经本类拿到当前配置。写入仍只走 {@link #setSwitchTime}。
     */
    public int dayStartHour() {
        return settings.dayHour();
    }

    /** 日间起点分钟（当前落盘值）。 */
    public int dayStartMinute() {
        return settings.dayMinute();
    }

    /** 夜间起点小时（当前落盘值）。 */
    public int nightStartHour() {
        return settings.nightHour();
    }

    /** 夜间起点分钟（当前落盘值）。 */
    public int nightStartMinute() {
        return settings.nightMinute();
    }

    // ---------------- 设置 ----------------

    @Override
    public void setManualMode(int mode) {
        if (!DayNightHelper.isValidMode(mode)) {
            applier.reportError(REASON_BAD_MODE);
            return;
        }
        commitMode(mode);
    }

    @Override
    public void setScheduleMode(int mode) {
        if (!DayNightSettings.isValidScheduleMode(mode)) {
            applier.reportError(REASON_BAD_SCHEDULE);
            return;
        }
        int effective = mode;
        if (mode == SCHEDULE_SENSOR && !sensorFollowAvailable()) {
            effective = SCHEDULE_TIMED;
            applier.reportError(REASON_NO_SENSOR);
        }
        if (!settings.saveScheduleMode(effective)) {
            applier.reportError(REASON_SAVE_FAILED);
            return;
        }
        applySchedule(effective);
    }

    @Override
    public void setSwitchTime(int dayHour, int dayMin, int nightHour, int nightMin) {
        if (!DayNightSettings.isValidTime(dayHour, dayMin, nightHour, nightMin)) {
            applier.reportError(REASON_BAD_TIME);
            return;
        }
        if (!settings.saveSwitchTime(dayHour, dayMin, nightHour, nightMin)) {
            applier.reportError(REASON_SAVE_FAILED);
            return;
        }
        if (active) {
            // 改配置就是重新定档：这时候不能沿用「上一个切换点之后的那次决定」，
            // 用户刚把窗口挪了，旧决定是按旧窗口做的，留着它等于「改完设置没反应」。
            commitMode(modeAt(clockHour(), clockMinute()));
            armNextSwitch();
        }
    }

    // ---------------- 模式解析 ----------------

    /**
     * 按当前调度模式重算一次并落地；结果与现值相同则不重复回调、不重复写盘。
     *
     * <p>走「段内沿用」那条判据（见 {@link #resolveMode()}）：启动、回前台、
     * 传感器档降级都该尊重本段内车机报过的档。
     */
    private void refreshMode() {
        int mode = resolveMode();
        if (DayNightHelper.isValidMode(mode)) {
            commitMode(mode);
        }
    }

    /**
     * 调度模式 → 当前该用的模式；传感器档拿不到读数时回落定时，绝不返回 -1 卡住界面。
     *
     *
     * <p>改前是按时间或落盘值二选一：手动档认落盘值，定时档一律按墙钟重算。
     * 于是高德广播把档推到夜间、用户熄火，下次上电时定时档按墙钟一算——如果此刻
     * 恰好落在日间窗口里，界面立刻翻回日间，而车机其实还是夜间（实测：广播报「日间」
     * 之后重启，界面回到夜间，正是这条的反向表现）。
     *
     * <p>改后的判据只有一句话：<b>上一个切换点之后有过决定，就沿用那个决定；
     * 没有，才按墙钟算</b>。它同时满足三件事——
     * <ol>
     *   <li>广播刚定的档在熄火重启后仍然成立（决定时刻落在本段内）；</li>
     *   <li>整点调度照旧到点翻档：闹钟一响，决定时刻就被这一次决定刷新，不会留在上一段；</li>
     *   <li>停机时间长到跨过了切换点，那一次决定自动失效，退回按时间算——
     *       车机的档位也在同一个切换点上翻，两条口径不会长期分叉。</li>
     * </ol>
     */
    private int resolveMode() {
        int schedule = settings.scheduleMode();
        if (schedule == SCHEDULE_MANUAL) {
            return manualFallback();
        }
        if (schedule == SCHEDULE_SENSOR) {
            int sensor = sensorMode();
            if (DayNightHelper.isValidMode(sensor)) {
                return sensor;
            }
        }
        return decidedOrTimed();
    }

    /**
     * 本调度段内有没有过一次决定；有就认它，没有就按墙钟算。
     *
     * <p>{@link DayNightSettings#modeDecidedAt()} 为 {@code 0}（老版本的包装上来、
     * 或者存储被清空）时同样退回按墙钟算——那条路是升级兼容，不是特例。
     */
    private int decidedOrTimed() {
        int saved = settings.lastMode();
        long decidedAt = settings.modeDecidedAt();
        if (DayNightHelper.isValidMode(saved) && decidedAt > 0) {
            long now = clock.nowMillis();
            if (decidedAt >= DayNightWindow.from(settings).previousSwitchAt(now)) {
                return saved;
            }
        }
        return modeAt(clockHour(), clockMinute());
    }

    /** 手动档：认最近一次落盘的模式；从没切过就按时间给一个，避免开屏没主题。 */
    private int manualFallback() {
        int saved = settings.lastMode();
        if (DayNightHelper.isValidMode(saved)) {
            return saved;
        }
        return modeAt(clockHour(), clockMinute());
    }

    /** 传感器档的读数：光感优先，没有光感就看系统 UiMode 有没有给出夜间位。 */
    private int sensorMode() {
        if (lightFollower != null && DayNightHelper.isValidMode(lightFollower.lastMode())) {
            return lightFollower.lastMode();
        }
        return applier.systemNightMode();
    }

    /** 落盘 + 派发；同一模式重复应用不写闪存也不回调。 */
    private void commitMode(int mode) {
        if (currentMode != mode) {
            currentMode = mode;
            settings.saveLastMode(mode);
        }
        // 无论档位变没变都重新记一次决定时刻：同一档再次被确认（车机每隔一会儿重发同一条广播）
        // 也意味着「此刻它仍是车机的结论」，记下这一下，开机才不会把它当成过期的旧值翻过去。
        // 这是「不变就不写」的唯一例外，而且只写一个 long。
        settings.saveModeDecidedAt(clock.nowMillis());
        applier.apply(mode);
    }

    /** 切换调度模式后的即时生效：只有运行中才重算与重排。 */
    private void applySchedule(int schedule) {
        if (!active) {
            return;
        }
        refreshMode();
        if (schedule == SCHEDULE_SENSOR) {
            followLightIfNeeded();
        } else {
            stopLightFollow();
        }
        armNextSwitch();
    }

    // ---------------- 时间 ----------------

    private int clockHour() {
        return fieldOf(clock.nowMillis(), Calendar.HOUR_OF_DAY);
    }

    private int clockMinute() {
        return fieldOf(clock.nowMillis(), Calendar.MINUTE);
    }

    private static int fieldOf(long millis, int field) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return c.get(field);
    }

    // ---------------- 闹钟（唯一碰 AlarmManager 的地方） ----------------

    /**
     * 挂上下一次切换闹钟。
     *
     * <p>传感器档也照挂：光感只是提前一步给出结论，到点闹钟仍会把「万一光感没上报」
     * 的情况按时间兜住，不会因为一个可选档位把定时能力弄丢。
     */
    private void armNextSwitch() {
        if (!active || settings.scheduleMode() == SCHEDULE_MANUAL) {
            cancelAlarm();
            return;
        }
        if (!setAlarm(nextSwitchAt(clock.nowMillis()))) {
            applier.reportError(REASON_ALARM_FAILED);
        }
    }

    private boolean setAlarm(long triggerAtMillis) {
        if (appContext == null) {
            // 单测 / 无 Context 演示态：不挂闹钟，按成功处理，别把测试搅成错误态
            return true;
        }
        AlarmManager am = alarmManager();
        PendingIntent pi = switchIntent(false);
        if (am == null || pi == null) {
            return false;
        }
        try {
            // API 19 起 setExact 可用，老车机 4.4.2 正好在这一档
            am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void cancelAlarm() {
        if (appContext == null) {
            return;
        }
        AlarmManager am = alarmManager();
        PendingIntent pi = switchIntent(true);
        if (am == null || pi == null) {
            return;
        }
        try {
            am.cancel(pi);
            pi.cancel();
        } catch (Exception ignored) {
            // 取消失败只会多一次空转，不影响功能，绝不因此崩
        }
    }

    private AlarmManager alarmManager() {
        try {
            return (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    /** 到点广播的 PendingIntent；取消时用 FLAG_NO_CREATE，避免取消反而造出一个新实例。 */
    private PendingIntent switchIntent(boolean forCancel) {
        Intent intent = new Intent(ACTION_SWITCH);
        intent.setClass(appContext, DayNightReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (forCancel) {
            flags |= PendingIntent.FLAG_NO_CREATE;
        }
        try {
            return PendingIntent.getBroadcast(appContext, REQUEST_CODE_SWITCH, intent, flags);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 光感跟随（可选档，没有就降级） ----------------

    private void followLightIfNeeded() {
        if (!active || settings.scheduleMode() != SCHEDULE_SENSOR) {
            stopLightFollow();
            return;
        }
        if (lightFollower == null) {
            lightFollower = new LightFollower(appContext, new LightFollower.Callback() {
                @Override
                public void onLightModeChanged(int mode) {
                    onLightChanged(mode);
                }
            });
        }
        if (!lightFollower.start()) {
            // 没有光感：闹钟继续挂着，纯定时兜底
            lightFollower = null;
        }
    }

    /** 光感翻转：只有仍在传感器档、进程还在运行时才采纳，避免后台被采样叫醒。 */
    private void onLightChanged(int mode) {
        if (!active || settings.scheduleMode() != SCHEDULE_SENSOR) {
            return;
        }
        if (DayNightHelper.isValidMode(mode)) {
            commitMode(mode);
        }
    }

    private void stopLightFollow() {
        if (lightFollower != null) {
            lightFollower.stop();
            lightFollower = null;
        }
    }

    /** 时间源：生产读系统墙钟，单测注入固定时刻。 */
    public interface TimeSource {
        /** @return 当前墙钟毫秒 */
        long nowMillis();
    }
}
