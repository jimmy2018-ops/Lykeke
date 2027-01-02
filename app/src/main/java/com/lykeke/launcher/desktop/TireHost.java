package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.VehicleSignalSources;
import com.lykeke.launcher.tire.ITireModel;
import com.lykeke.launcher.tire.TireModel;
import com.lykeke.launcher.tire.TireSettings;
import com.lykeke.launcher.tire.TireSignalSource;
import com.lykeke.launcher.tire.TireUnitOrder;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面胎贴与胎压模块的接线点（UI 接入点，按 {@code HudHost} 的范式）。
 *
 * <p>两件事分开做，谁也不绑谁：
 * <ul>
 *   <li>{@link #bind} —— 把胎贴挂到 {@link TireModel} 上，磁贴从此只渲染模型快照，
 *       视图里不再有任何硬编码演示数据；</li>
 *   <li>{@link #startReading} —— 真正去连 OBD。两个消费方各有自己的需求记账：
 *       用户进「车辆」模式（{@code VehicleModeView}）与仪表皮肤上屏
 *       （{@link #setClusterSkinDemand(boolean)}）。<b>不进启动路径</b>：无消费方时
 *       一条链路都不起——大多数时候车上没有 OBD 适配器，为一张卡片在冷启动里起一次
 *       蓝牙连接不值得。</li>
 * </ul>
 *
 * <p>没配 OBD 地址时不碰蓝牙：编排层直接落演示态（四轮离线），界面照常显示。
 *
 * <p><b>皮肤需求期间链路不被掐断</b>：皮肤在副屏上一直显示胎压，它的需求比
 * 「用户待在车辆模式里」活得久。因此 {@link #stopReading()}（车辆模式退出时的停链入口）
 * 在 {@code clusterSkinDemand == true} 时不真停，只把车辆那一路的需求撤掉；
 * 需要强制重启的地方（{@link #restartForNewAddress()}、{@link #stopAll()}）走内部私有
 * 的 {@link #haltReading()}，绕开这道守卫。
 *
 * <p>线程：胎压模型的回调来自 OBD 轮询线程，本类统一 {@code post} 到主线程再改视图。
 * 模型是进程内单例（同一份读数给壁纸模式与车辆模式共用），卡片只是订阅者，
 * Activity 销毁时由 {@link #stopAll()} 一次性摘干净。
 *
 * 不能每张卡片各存一份——壁纸模式与车辆模式各有一张胎贴，各存一份就会出现
 * 「壁纸模式切了 psi、车辆模式还是 bar」。因此单位只在 {@link #unit} 一个字段里，
 * 写盘走 {@link TireSettings#setUnit}（{@code commit()} 同步写，熄火断电不丢），
 * 切档后由 {@link #applyUnit} 把新单位推给所有已挂的卡片。
 *
 * 盘上变了、内存里那份没变，靠 {@link #restartForNewAddress()} 与 {@link #applyThresholds()}
 * 把两者接上。两个方法都只调本类既有的起停与模型写入，<b>不 new 任何信号源</b>——
 * 选源规则仍然只有 {@code domain/VehicleSignalSources} 一处。
 * 为了让组合根（{@code PageEntries}）能调到它们，本类与这两个方法从包私有放宽为 public：
 * 编排点仍然只有这一个，没有另立第二个「谁能重启胎压」的入口。
 */
public final class TireHost implements ITireModel.TireListener {

    private static volatile TireHost instance;

    private final Context appContext;
    private final TireModel model;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<TireCardView> cards = new ArrayList<TireCardView>();

    /** 只读订阅者（皮肤等）；与 {@link #cards} 分开，卡片带单位与交互，订阅者只要读数。 */
    private final List<ITireListener> tireListeners = new ArrayList<ITireListener>();

    private TireSignalSource source;

    /** 当前显示单位（进程内唯一真值，见类注释末尾）。 */
    private int unit = CardStateMapper.UNIT_BAR;

    /**
     * 仪表皮肤是否正在显示胎压（皮肤上屏期间为 true）。
     *
     * <p>与「车辆模式是否开着」是两路独立需求：皮肤在副屏一直在，车辆模式只是用户偶尔
     * 进来看看。为 true 期间 {@link #stopReading()} 不断链，见类注释。
     */
    private volatile boolean clusterSkinDemand;

    /** 外部起停与需求记账的互斥（防两路同时起出两条信号源）。 */
    private final Object sourceLock = new Object();

    /**
     * 选源口：生产指向 {@link #defaultSource()}，单测可换成假实现。
     *
     * <p>有它才能验「起一次就只起一条」「皮肤需求期间不断链」这类行为——真选源要碰蓝牙与厂商 SDK，
     * 跑不进 JVM。换口只换「建哪个源」，起停编排仍只在本类。
     */
    private SourceFactory sourceFactory = new SourceFactory() {
        @Override
        public TireSignalSource create() {
            return defaultSource();
        }
    };

    /** 建信号源的口（单测注入点）。 */
    interface SourceFactory {
        TireSignalSource create();
    }

    /** 最近一次读到的四轮压力（bar），切单位时用它重画，不必等下一轮 OBD 回读。 */
    private float[] lastPressures;

    /** 最近一次读到的四轮分级，与 {@link #lastPressures} 同一次快照。 */
    private int[] lastLevels;

    /**
     *
     * <p>本类只负责「把模型推来的快照转一次手」：判浮不浮、浮哪一条、浮多久全部在
     * {@code domain/AlertAggregator}，这里一个阈值都不写。
     * 告警开关关着（默认）时它是空壳，{@link TireAlertWiring#refresh(long)} 第一次判断就返回，
     * 对现有行为的影响是 0。
     */
    private final TireAlertWiring alertWiring;

    private TireHost(Context context) {
        this.appContext = context == null ? null : context.getApplicationContext();
        if (appContext == null) {
            this.model = new TireModel(defaultThresholds());
            this.alertWiring = TireAlertWiring.attach(model, null, unit);
            this.lastPressures = model.pressures();
            this.lastLevels = model.levels();
            this.model.addListener(this);
            return;
        }
        this.model = new TireModel(TireSettings.thresholds(appContext));
        this.unit = TireSettings.unit(appContext);
        this.lastPressures = model.pressures();
        this.lastLevels = model.levels();
        this.alertWiring = TireAlertWiring.attach(model, CardTextSource.of(appContext.getResources()),
                unit);
        this.model.addListener(this);
    }

    /** 无 Context 时的阈值：与 {@code TireSettings} 读空盘时的默认值同源，不另写一份常数。 */
    private static TireSettings.Thresholds defaultThresholds() {
        return TireSettings.Thresholds.defaults();
    }

    /** 进程内单例：一份读数、一条 OBD 链路，壁纸与车辆模式共用。 */
    public static TireHost get(Context context) {
        if (instance == null) {
            synchronized (TireHost.class) {
                if (instance == null) {
                    instance = new TireHost(context);
                }
            }
        }
        return instance;
    }

    /** 把胎贴挂到模型上，并立刻回灌一次当前快照。可重复调用。 */
    void bind(TireCardView card) {
        if (card == null) {
            return;
        }
        synchronized (cards) {
            if (!cards.contains(card)) {
                cards.add(card);
            }
        }
        // 单位切换的出口在宿主这里：卡片只报「按了一下」，落盘与广播归一处
        card.setOnUnitSwitch(new Runnable() {
            @Override
            public void run() {
                cycleUnit();
            }
        });
        card.setTireData(lastPressures, lastLevels, unit);
    }

    /** 摘掉胎贴的订阅。卡片销毁或 Activity 销毁前必须调，否则视图被模型拖住。 */
    void unbind(TireCardView card) {
        if (card == null) {
            return;
        }
        synchronized (cards) {
            cards.remove(card);
        }
    }

    /**
     * 开始读胎压：车辆模式进屏或皮肤上屏时调用。没跑才起，重复调用无副作用。
     *
     * <p>从包私有放宽为 public：仪表皮肤在 {@code cluster/skin} 包，跨包要调到同一个起点，
     * 而选源规则只许有一处（{@link VehicleSignalSources}）。入口仍只有本类一个。
     */
    public void startReading() {
        synchronized (sourceLock) {
            TireSignalSource current = source;
            // 用 isActive()（含 CONNECTING 连接中）而非 isReading() 做守卫：
            // 连接中重复触发不能新建第二个信号源，否则旧 reader 悬挂导致并发竞争。
            if (current != null && current.isActive()) {
                return;
            }
            // 惰性选源：820A 车控能力就绪用原生胎压，否则 OBD 蓝牙（现有行为不变）
            source = sourceFactory.create();
            source.start();
        }
    }

    /**
     * 停止读胎压并断开链路；离开车辆模式时调用。
     *
     * <p><b>皮肤在屏时不停</b>：仪表皮肤还在显示四轮压力，断了它就得等下一轮才有数。
     * 这里只是撤掉「车辆模式」那一路需求，链路继续跑；皮肤撤窗时
     * {@link #setClusterSkinDemand(boolean)} 传 false，链路随后才可能被下一次
     * {@code stopReading()} 停掉。
     */
    public void stopReading() {
        synchronized (sourceLock) {
            if (clusterSkinDemand) {
                return;
            }
            haltReading();
        }
    }

    /** 真停链路（内部用，不受皮肤需求守卫）：起停裁决只有这一个落点。 */
    private void haltReading() {
        if (source != null) {
            source.stop();
        }
    }

    /**
     * 仪表皮肤的需求记账：皮肤上屏 → true，撤窗 → false。可重复调用。
     *
     * <p><b>置 true 时确保链路在跑</b>：复用 {@link #startReading()}（它自己有
     * {@code isActive()} 幂等守卫、也自己选源），这里一个选源分支都不写。
     *
     * <p><b>置 false 时只撤保护、不杀链路</b>：车辆模式可能正开着用同一份读数。
     * 链路该不该停，由下一次 {@link #stopReading()} 按当时的需求状态裁决。
     *
     * <p><b>线程</b>：OBD 源的 {@code start()} 只往内部会话线程派活、820A 源的
     * {@code start()} 注册广播接收器，都不碰 UI，也不要求主线程。但两路需求可能从不同线程来
     * （车辆模式在主线程、皮肤数据跟随在副屏窗口线程），所以这里用 {@link #sourceLock}
     * 把「读需求 + 起链」做成一步，不会起出两条信号源。
     *
     * @param on true 表示皮肤正在显示胎压
     */
    public void setClusterSkinDemand(boolean on) {
        synchronized (sourceLock) {
            clusterSkinDemand = on;
            if (!on) {
                return;
            }
            startReading();
        }
    }

    /** 仪表皮肤是否正在显示胎压（供排查与单测核对，不落盘）。 */
    public boolean hasClusterSkinDemand() {
        return clusterSkinDemand;
    }

    /**
     *
     * <p><b>为什么必须有这一步</b>：OBD 地址是<b>建信号源那一刻</b>读的
     * （{@code domain/VehicleSignalSources#tire} → {@code TireSettings#obdAddress}），
     * 已经在跑的链路攥着旧地址，不会自己换。不重连的话，用户在设置页改完地址、
     * 回到车辆模式看到的还是「连不上」——那正是本轮要修的那种「配置能存但不生效」。
     *
     * <p><b>为什么不是无脑重启</b>：没在跑的时候什么都不做。{@code TireHost} 的铁律是
     * 「不进启动路径、用户进车辆模式才连 OBD」，设置页保存地址不该在没有消费方的时候
     * 拉起一条蓝牙连接（车机上冷启动连蓝牙的代价很实在）。
     *
     * <p><b>复用现有接口，不 new 信号源</b>：内部先 {@link #haltReading()} 停掉旧的，
     * 再走原来那条 {@link #startReading()}（它自己经 {@code VehicleSignalSources} 选源、
     * 用新地址建源）。本方法只负责「停掉旧的」，选源规则一行没抄。
     *
     * <p><b>为什么走 haltReading 而不是 stopReading</b>：皮肤正在显示时 {@code stopReading()}
     * 会被需求守卫挡住，新地址就永远不生效。这里是用户刚刚改完配置、明确要重建链路，
     * 属于内部强制重启，必须绕过守卫。
     *
     * @return true 表示刚才有一条链路在跑、已按新地址重连；false 表示原本就没在跑
     */
    public boolean restartForNewAddress() {
        synchronized (sourceLock) {
            TireSignalSource current = source;
            if (current == null || !current.isActive()) {
                return false;                   // 没在跑：等下次进车辆模式再用新地址建源
            }
            haltReading();
            source = null;                      // 旧源已停；置空让 startReading 的守卫放行
            startReading();
            return true;
        }
    }

    /**
     *
     * <p>{@code TireModel} 的阈值是构造时定的终态值，改盘不会自动改内存里那份。
     * 不推的话，用户调完阈值要等进程重启才看到分档变化——设置页就成了摆设。
     *
     * <p>推完立刻用最近一次读数重算一次：{@code TireModel#applyReadings} 就是
     * 「拿当前阈值重新分级」，读到的压力值原样传回去，不改任何读数。
     */
    public void applyThresholds() {
        model.setThresholds(TireSettings.thresholds(appContext));
        float[] pressures = lastPressures;
        if (pressures != null && hasAnyReading(pressures)) {
            model.applyReadings(pressures, model.lastUpdate());
        }
    }

    /** 有没有至少一个有效读数（全 NaN 说明本来就没读到，别用空读数冲掉「从未读到」）。 */
    private static boolean hasAnyReading(float[] pressures) {
        for (int i = 0; i < pressures.length; i++) {
            if (!Float.isNaN(pressures[i])) {
                return true;
            }
        }
        return false;
    }

    /**
     * Activity 销毁时调用：摘掉全部卡片并断开链路。
     *
     * <p>这里走 {@link #haltReading()} 而不是 {@link #stopReading()}：桌面 Activity 都没了，
     * 皮肤的订阅者随之消失，皮肤需求也已经由它的 {@code stop()} 撤掉，此时没有任何消费方，
     * 该真的断链——被需求守卫挡下只会留下一条没人读的蓝牙连接。
     */
    void stopAll() {
        synchronized (cards) {
            cards.clear();
        }
        synchronized (sourceLock) {
            haltReading();
        }
    }

    /** 当前降级原因，供排查（不落盘、不外发）。 */
    String reason() {
        return source == null ? null : source.reason();
    }


    /** 当前显示单位，取值见 {@link CardStateMapper#UNIT_BAR} 等。 */
    int unit() {
        return unit;
    }

    /**
     * 最近一次读到的四轮压力（bar）快照。
     *
     * 设置页与桌面那张卡必须看<b>同一份</b>读数——
     * 各自去问模型就会出现「设置页显示 2.4、桌面显示 --」这种两份真相。
     *
     * <p>返回的是副本：调用方改不动模型内部那份。
     *
     * @return 四轮压力；还没有任何读数时是 {@code null}
     */
    public float[] pressures() {
        return lastPressures == null ? null : lastPressures.clone();
    }

    /**
     * 最近一次读到的四轮分级快照。
     *
     * @return 四轮分级；还没有任何读数时是 {@code null}
     */
    public int[] levels() {
        return lastLevels == null ? null : lastLevels.clone();
    }

    /**
     * 切到下一个单位（bar → psi → kPa → bar）并立即落盘。
     *
     * <p><b>为什么是「下一个」而不是「指定某一个」</b>：入口是一个方向键可达的按钮，
     * 按一下换一档最省按键；三种单位只有三档，循环一圈就回到原处，不存在走丢。
     *
     * <p><b>写盘失败就不换</b>：车机上 {@code commit()} 会因闪存写满等原因失败，
     * 界面先变了、盘上没变，下次启动单位会自己跳回去。写失败时保留原单位并返回 false，
     * 由调用方如实提示。
     *
     * @return true 表示已落盘并已推给所有胎贴
     */
    boolean cycleUnit() {
        int next = nextUnit(unit);
        if (!TireSettings.setUnit(appContext, next)) {
            return false;
        }
        unit = next;
        applyUnit();
        return true;
    }

    /**
     * 单位循环的纯函数（可单测，不碰 Context / 存储）。
     *
     * <p>规则本体在 domain 层的 {@link TireUnitOrder#nextUnit(int)}——本类只转发，
     * 不另写一份 switch：两处各写一遍，改其中一处就会分叉。
     *
     * @param current 当前单位
     * @return 下一档单位，永不为非法值
     */
    static int nextUnit(int current) {
        return TireUnitOrder.nextUnit(current);
    }

    /** 把当前单位推给所有已挂的胎贴，用最近一次读数重画（不等下一轮 OBD 回读）。 */
    private void applyUnit() {
        // 告警带上的数字与胎贴必须同一单位：卡换了、带上还是旧单位，就是两处说法。
        alertWiring.setUnit(unit);
        List<TireCardView> snapshot;
        synchronized (cards) {
            snapshot = new ArrayList<TireCardView>(cards);
        }
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).setUnit(unit);
        }
    }

    /**
     * 取信号源：选源规则（820A 原生胎压 / OBD 蓝牙）收在 domain 层的
     * {@link VehicleSignalSources}，本类不再 new 任何 data 实现。
     */
    private TireSignalSource defaultSource() {
        return VehicleSignalSources.getInstance(appContext).tire(model);
    }

    /**
     * 订阅胎压变化（皮肤、调试页这类「只要读数」的长生命周期消费方用）。
     *
     * <p><b>为什么不是 {@code ITireModel} 本身的 {@code addListener}</b>：模型只在
     * {@link #startReading()} 真的读了才推，而链路的起停归本类；消费方挂在本类上，
     * 读数到的时机与胎贴完全一致（同一份 {@code lastPressures / lastLevels}）。
     *
     * <p>回调在主线程触发，参数是副本，改不动模型内部那份。与本类既有的
     * {@link #restartForNewAddress()} / {@link #applyThresholds()} 同一口径：
     * 组合根只需要这一个入口，不另立第二个「谁能订阅胎压」。
     *
     * @param l 监听者；null 视为不注册
     */
    public void addTireListener(ITireListener l) {
        if (l == null) {
            return;
        }
        synchronized (tireListeners) {
            if (!tireListeners.contains(l)) {
                tireListeners.add(l);
            }
        }
    }

    /**
     * 注销 {@link #addTireListener(ITireListener)} 的订阅；不在册时无副作用。
     *
     * @param l 监听者；null 视为没有
     */
    public void removeTireListener(ITireListener l) {
        if (l == null) {
            return;
        }
        synchronized (tireListeners) {
            tireListeners.remove(l);
        }
    }

    /**
     * 只看当前实例（不创建）。用于注销路径：没被创建过就不必为一个「摘监听」拉起单例。
     *
     * @return 已存在的宿主；从未创建时返回 null
     */
    public static TireHost peek() {
        return instance;
    }

    /**
     * 单测入口：造一个不接系统、不建真信号源的宿主（不写入进程单例）。
     *
     * <p>{@code context} 可为 null：本构造不碰 {@code getApplicationContext()}，阈值与单位
     * 走 {@code tire/TireSettings}，该层内部已对空 Context 降级为默认值。
     *
     * <p>{@code factory} 决定 {@link #startReading()} 建哪个源；传假实现就能在 JVM 里验起停编排。
     *
     * @param context 任意 Context，可为 null
     * @param factory 建源口；null 时退回生产选源（测试里不要这么传）
     * @return 未登记到进程单例的宿主
     */
    static TireHost forTest(Context context, SourceFactory factory) {
        TireHost host = new TireHost(context);
        if (factory != null) {
            host.sourceFactory = factory;
        }
        return host;
    }

    /**
     * 只读订阅者的推送口。
     *
     * <p>用一个仅含回调的接口而不是直接暴露 {@code ITireModel}：模型带 {@code setConnected} /
     * {@code applyReadings} / {@code enterDemoState} 这些写入口，交出去就等于允许任何
     * 订阅者改胎压状态。这里只给「读到了一份新快照」这一个事实。
     */
    public interface ITireListener {
        /**
         * 读数或分级发生变化（主线程）。
         *
         * @param pressures 四轮压力（bar），无读数为 NaN
         * @param levels    四轮分级，取值见 {@link CardStateMapper}
         */
        void onTires(float[] pressures, int[] levels);
    }

    @Override
    public void onTireChanged(final float[] pressures, final int[] levels) {
        main.post(new Runnable() {
            @Override
            public void run() {
                renderAll(pressures, levels);
            }
        });
    }

    /** 把新快照推给只读订阅者（主线程，先复制名单再回调，避免回调里增删监听）。 */
    private void notifyTireListeners(float[] pressures, int[] levels) {
        List<ITireListener> snapshot;
        synchronized (tireListeners) {
            if (tireListeners.isEmpty()) {
                return;
            }
            snapshot = new ArrayList<ITireListener>(tireListeners);
        }
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).onTires(pressures, levels);
        }
    }

    private void renderAll(float[] pressures, int[] levels) {
        lastPressures = pressures;
        lastLevels = levels;
        // 告警采样挂在同一次推送回调上：不新增轮询，节拍就是胎压自己的 5s 一轮。
        // 开关关着时这一行是空调用（见 alertWiring 的说明）。
        alertWiring.refresh(System.currentTimeMillis());
        notifyTireListeners(pressures, levels);
        List<TireCardView> snapshot;
        synchronized (cards) {
            snapshot = new ArrayList<TireCardView>(cards);
        }
        for (int i = 0; i < snapshot.size(); i++) {
            snapshot.get(i).setTireData(pressures, levels, unit);
        }
    }
}
