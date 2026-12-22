package com.lykeke.launcher.data;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.camera360.AvmEntryResolver;
import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.domain.IPlatformProbe;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：{@link PlatformProbeImpl} 回答的是「厂商车控 / 仪表 / 导航 binder
 * 这些平台接口在不在」，本类回答的是「四个方控动作<b>此刻真能不能执行</b>」。
 * 两件事判据完全不同，塞在一起会让那个类越过 500 行门槛，而且下次加动作又要动它。
 *
 * <p><b>判据与执行路径逐条对齐</b>——这是本项目最重要的一条纪律：
 * 探测与执行<b>调的是同一个方法</b> {@link AvmEntryResolver#resolveFor(Context)}，
 * 而不是「各自查一遍、但愿结论一致」。
 *
 * <p><b>一次算全、之后只读</b>：字段全 final，由 {@link #create(Context)} 算一次，
 * 之后只有 getter。设置页打开时不重新探测——那是拖慢页面的做法。
 *
 * <p><b>每个探测都兜底</b>：部分固件裁掉 {@code PackageManager} 的解析能力，或对反射调用抛
 * {@code SecurityException}；任何一条失败只让那一个动作置灰，不崩进程。
 */
public final class KeyActionProbes {

    private final boolean camera360;
    private final boolean voiceCommand;
    private final boolean driveMode;
    private final int naviCastOutlet;

    private KeyActionProbes(boolean camera360, boolean voiceCommand, boolean driveMode,
                            int naviCastOutlet) {
        this.camera360 = camera360;
        this.voiceCommand = voiceCommand;
        this.driveMode = driveMode;
        this.naviCastOutlet = naviCastOutlet;
    }

    /**
     * 算一遍全部四个动作的外部条件。
     *
     * @param context 任意 Context；null 时四个动作全部判不可用（宁可置灰）
     */
    public static KeyActionProbes create(Context context) {
        if (context == null) {
            return unsupported();
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new KeyActionProbes(
                camera360Ready(app),
                voiceReady(app),
                driveModeReady(app),
                naviCastOutlet(app));
    }

    /** 没有上下文时的空结果：与「探测不到就置灰」同口径。 */
    public static KeyActionProbes unsupported() {
        return new KeyActionProbes(false, false, false, IPlatformProbe.NAVI_CAST_NONE);
    }

    // ---------------- 只读 getter ----------------

    /** 360 环视能否真的拉起。 */
    public boolean canToggle360Camera() {
        return camera360;
    }

    /** 语音助手有没有接收方。 */
    public boolean canVoiceCommand() {
        return voiceCommand;
    }

    /** 驾驶模式开关能否生效（它只需要应用私有存储）。 */
    public boolean canDriveMode() {
        return driveMode;
    }

    /** 导航投屏出口等级，取值与 {@link IPlatformProbe#NAVI_CAST_NONE} 等同族常量一一对应。 */
    public int naviCastOutlet() {
        return naviCastOutlet;
    }

    // ---------------- 探测 ----------------

    /**
     *
     * <p>改之前这里是一个「遍历 AVM_PACKAGES 找启动 Intent」的循环，与执行侧那个循环各写一遍，
     * 而且把包名当主判据——包名是「猜谁会实现」，换一台车就漏。现在整条判据只剩
     * {@link AvmEntryResolver#resolveFor(Context)} 一处，本方法只把结论转成布尔：
     * <ul>
     *   <li><b>协议层（主判据）</b>：{@code com.ecarx.action.OPEN_AVM} 有没有
     *       <b>本应用以外</b>的接收方。不写死任何包名，任何厂商实现了协议就能被认出来；</li>
     *   <li><b>线索层（附加线索）</b>：{@link Camera360Controller#AVM_PACKAGES} 里有没有包
     *       能直接拉起。只在固件不发/不接广播时才是唯一的路。</li>
     * </ul>
     *
     * <p><b>「探测说能用」＝「按下去会有反应」</b>：执行侧拿到的是同一个
     * {@link AvmEntry}，走的就是这里判出来的那条路，不存在探测宽、执行窄。
     *
     * @param context 任意 Context
     * @return 两条路至少有一条此刻走得通
     */
    private static boolean camera360Ready(Context context) {
        return AvmEntryResolver.resolveFor(context).isOpenable();
    }

    /**
     * 语音助手：问系统「谁来接 {@code ACTION_VOICE_COMMAND}」。
     *
     * <p>不写死厂商包名：语音助手装在哪个包由车厂决定，写死一个包名在别的车型上必然失效。
     */
    private static boolean voiceReady(Context context) {
        PackageManager pm = packageManager(context);
        if (pm == null) {
            return false;
        }
        try {
            Intent voice = new Intent(Intent.ACTION_VOICE_COMMAND);
            voice.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return pm.resolveActivity(voice, 0) != null;
        } catch (Throwable ignored) {
            // 部分固件裁掉了 PackageManager 的解析能力，按不可用处理
            return false;
        }
    }

    /**
     * 驾驶模式：「能读写本机应用私有配置」就是全部前置条件。
     *
     * <p>{@code drive/DriveModeController.enable()/disable()} 只做三件事——改一个 boolean、
     * 经 {@code StorageRepository} 同步写一次盘、通知监听者。全程不调任何厂商 SDK、
     * 不发车辆总线指令，所以判据只能是存储可用性：拿到了应用上下文就有。
     *
     * 是本轮被用户指出并纠正的错误结论。这里如实探测一次，不再凭印象判定。
     */
    private static boolean driveModeReady(Context context) {
        if (context == null) {
            return false;
        }
        try {
            // getSharedPreferences 是应用私有存储的入口：能拿到就是能落盘。
            // 文件名与 StorageRepository.PREF_NAME 一致（刻意留旧名，理由见那里）。
            return context.getSharedPreferences("lynkco_tool_prefs", Context.MODE_PRIVATE) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     *
     * <p><b>为什么必须分两问</b>：这里原来只问 {@link DimCastClient#isSupported()}——
     * 那回答的是「能不能把数据推进仪表」，而 {@code ACTION_NAVI_CAST} 要执行的是
     * 被误报成「能开关」，页面说能用、按下去没反应。
     *
     * <p><b>三档判准</b>：
     * <ol>
     *   <li>{@link DimCastClient#canSetPresentation()} 为真 → {@link IPlatformProbe#NAVI_CAST_SWITCHABLE}；</li>
     *   <li>否则 {@link DimCastClient#isSupported()} 为真（能推、开不了）→
     *       {@link IPlatformProbe#NAVI_CAST_READ_ONLY}；</li>
     *   <li>都不行 → 看有没有高德广播接收方：有 ⇒ 只读，无 ⇒ 都没有。</li>
     * </ol>
     *
     * <p>同一个客户端实例问两次：一次构造要连 binder，问两遍就是连两遍。
     *
     * <p><b>为什么可以先问开关</b>：开关判据是「出口一或出口二在类层面存在」，
     * 不依赖 {@code getNaviInteraction()}（两条出口都不用那个对象），
     * 因此「能开关但不能推」在本机上是合法的组合，不是矛盾。
     */
    private static int naviCastOutlet(Context context) {
        if (context == null) {
            return IPlatformProbe.NAVI_CAST_NONE;
        }
        DimCastClient client = new DimCastClient(context);
        boolean canSwitch = client.canSetPresentation();
        boolean canPush = client.isSupported();
        // 前两条任一成立就不必再查广播（那是一次 PackageManager 查询，能不查就不查）；
        // && 短路保证只有「两样都不行」才真的去查
        boolean hasReceiver = !canSwitch && !canPush
                && hasExternalReceiverFor(context, AmapBridge.ACTION_AMAP_SEND);
        return outletOf(canSwitch, canPush, hasReceiver);
    }

    /**
     * 三档判准的<b>唯一实现</b>（纯函数，不碰系统，单测入口）。
     *
     * <p>抽出来是为了让判据能被 JVM 单测逐格钉住：{@link DimCastClient} 的构造要连 binder，
     * 在单测里造不出「能开不能推」这种真实组合；而这三个布尔一摆出来，四格全部可测。
     * 生产路径只调这一个方法，页面拿到的档位与单测验的是同一段逻辑。
     *
     * @param canSwitch        {@link DimCastClient#canSetPresentation()} 的结果
     * @param canPush          {@link DimCastClient#isSupported()} 的结果
     * @param hasAmapReceiver  高德导航广播有没有<b>本应用以外</b>的接收方
     *                         （只有前两条都不成立时才需要，由调用方短路求值）
     * @return {@link IPlatformProbe#NAVI_CAST_SWITCHABLE} /
     *         {@link IPlatformProbe#NAVI_CAST_READ_ONLY} / {@link IPlatformProbe#NAVI_CAST_NONE}
     */
    static int outletOf(boolean canSwitch, boolean canPush, boolean hasAmapReceiver) {
        if (canSwitch) {
            return IPlatformProbe.NAVI_CAST_SWITCHABLE;
        }
        if (canPush) {
            // 能推数据但开不了画面：动作要的是「开关」，所以这里只能是只读
            return IPlatformProbe.NAVI_CAST_READ_ONLY;
        }
        return hasAmapReceiver ? IPlatformProbe.NAVI_CAST_READ_ONLY : IPlatformProbe.NAVI_CAST_NONE;
    }

    /**
     * 指定 action 在本应用<b>之外</b>有没有接收方。
     *
     * {@code AndroidManifest} 里静态声明了 {@code amap/AmapBroadcastReceiver}，它接的正是
     * {@code AUTONAVI_STANDARD_BROADCAST_SEND}。不排除自己的话，{@code queryBroadcastReceivers}
     * 在任何一台机器上都会命中<b>我们自己</b>，于是「本机能收到高德导航广播」永远为真——
     * 那不是探测，那是自问自答。第一版就是这么写的，实测发现后改成现在这样。
     *
     * {@link AvmEntryResolver#hasExternalReceiver}——360 环视的主判据用的是同一条规则，
     * 两份各写一遍迟早出现「这边排除、那边没排除」。
     */
    private static boolean hasExternalReceiverFor(Context context, String action) {
        return AvmEntryResolver.hasExternalReceiver(resolveAll(context, action),
                selfPackage(context));
    }

    /**
     * 列出 action 的全部接收方。
     *
     * @return 接收方清单，查询失败时为空列表
     */
    private static List<ResolveInfo> resolveAll(Context context, String action) {
        List<ResolveInfo> found = new ArrayList<ResolveInfo>();
        PackageManager pm = packageManager(context);
        if (pm == null) {
            return found;
        }
        try {
            List<ResolveInfo> raw = pm.queryBroadcastReceivers(new Intent(action), 0);
            if (raw != null) {
                found.addAll(raw);
            }
            return found;
        } catch (Throwable ignored) {
            return found;
        }
    }

    /** 本应用包名；取不到时返回空串（此时排除逻辑退化，不影响主判据）。 */
    private static String selfPackage(Context context) {
        return context != null && context.getPackageName() != null
                ? context.getPackageName() : "";
    }

    /** 取 PackageManager；null Context 或服务缺失返回 null，由调用方判不可用。 */
    private static PackageManager packageManager(Context context) {
        return context == null ? null : context.getPackageManager();
    }
}
