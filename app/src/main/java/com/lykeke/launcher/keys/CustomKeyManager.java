package com.lykeke.launcher.keys;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.view.KeyEvent;

import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.camera360.ICamera360Controller;
import com.lykeke.launcher.domain.INaviCastSwitch;
import com.lykeke.launcher.domain.MediaKeys;
import com.lykeke.launcher.drive.DriveModeController;
import com.lykeke.launcher.domain.IFloatBallMenu;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.storage.StorageRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 方向盘按键拦截与动作派发管理器。
 * 实现物理按键拦截、映射规则即时落盘与动作执行。
 *
 * 「这个键用户没配过」和「用户明确把它设成了不动作」。旧实现把两者都当 0，
 * 于是构造时 {@code initDefaultMappings} 会给「刚被用户清空的键」重新装回出厂动作——
 * 用户点了「清除」，重启后映射又回来了，等于清除没生效。现在用落盘值的<b>存在性</b>
 * 区分：键不存在（{@link #ABSENT}）才装默认值，键存在且为 0 就保持 0。
 *
 * 分支把驾驶模式 / 熄屏 / 导航投屏当「未接线」放过，理由写的是「依赖厂商私有接口」——
 * 那句话没有查过代码，驾驶模式在本工程里早就只写本机设置、不碰任何厂商接口。
 * 现在两个动作各有真执行路径：
 * <ul>
 *   <li>驾驶模式 → {@link DriveModeController}（写本机设置并落盘）；</li>
 *   <li>导航投屏 → {@link INaviCastSwitch}（走仪表投屏的开关出口）。</li>
 * </ul>
 * 两者都由「能不能执行」的探测先行裁决：探测失败的不会出现在设置页的可选清单里
 * （见 {@code KeyActionCatalog}），所以这里执行不到「假可用」的动作。
 *
 * 切到导航 / 音乐就自动恢复，既解决不了「整车熄火断电」（系统自己会关），也解决不了
 * 「夜间停车要整块屏黑」——它做的是「桌面窗口变暗，一碰就亮」，不是用户要的那个东西。
 * 用户一句「车机桌面为什么要息屏」把这个需求本身否掉了，于是：
 * <ul>
 *   <li>8 号动作常量删除，<b>编号永久烧掉不复用</b>（见
 *       {@link ICustomKeyManager#RETIRED_ACTIONS}）；</li>
 *   <li>窗口压暗的执行器与注入口一并删除；</li>
 *   <li>老设备落盘在 8 上的映射，读盘时<b>迁移成 {@link #ACTION_NONE}</b>，
 *       不装出厂默认（见 {@link #persistedAction(int)}）。</li>
 * </ul>
 */
public class CustomKeyManager implements ICustomKeyManager {

    private static final String TAG = "CustomKeyManager";
    private static final String PREF_KEY_PREFIX = "custom_key_action_";

    /**
     *
     * <p>脱敏口径：日志只带动作名，不带车架号 / 定位 / 账号。为什么用字符串而不是
     * {@link #ACTION_NAVI_CAST} 的整数：日志里出现裸数字，排查时得回头翻常量表；
     * 而常量表本身已经是契约（由项目经理维护），这里只做一次名字映射。
     */
    private static final String ACTION_NAVI_CAST_NAME = "ACTION_NAVI_CAST";

    private static final String ACTION_FLOATBALL_MENU_NAME = "ACTION_TOGGLE_FLOATBALL_MENU";

    /**
     * 「这个键一次都没配过」的哨兵值。
     *
     * <p>合法动作恒在 {@code 0..ACTION_MAX}，负数不可能与之相撞，所以拿它当
     * 「键不存在」的返回值是安全的，也不必给存储层再加一个 {@code contains()}。
     */
    private static final int ABSENT = -1;

    private static volatile CustomKeyManager instance;

    private final Context context;
    private final StorageRepository storage;
    private final ICamera360Controller camera360Controller;
    private final Map<Integer, Integer> keyActionCache = new ConcurrentHashMap<Integer, Integer>();

    private final KeyTriggerSettings.Store triggers;

    /** 分档调度处是否已接线（进程级一次，见 {@link #dispatcher()}）。 */
    private boolean installed;

    /**
     *
     * <p>可为 null：本机没有投屏出口时不执行。探测侧判 {@code NAVI_CAST_SWITCHABLE}
     * 才会把它列进可选清单。
     */
    private volatile INaviCastSwitch naviCastSwitch;

    /**
     *
     * <p>可为 null：桌面没起来 / 还没装配完 / 用户关掉了球。那三种情形都该是
     * 「按下去什么都不发生」，而不是「按钮消失了」——所以本动作在
     * {@code KeyActionCatalog} 里恒可用，只在执行时安静跳过。
     */
    private volatile IFloatBallMenu floatBallMenu;

    public CustomKeyManager(Context context, StorageRepository storage, ICamera360Controller camera360) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.storage = storage != null ? storage : (context != null ? StorageRepository.getInstance(context) : null);
        this.camera360Controller = camera360 != null ? camera360
                : (context != null ? Camera360Controller.getInstance(context) : null);
        this.triggers = KeyTriggerSettings.real(adapt(this.storage));
        initDefaultMappings();
    }

    /**
     * 把数据层的存储仓储包成领域层的设置接口。
     *
     * <p>本类历史上直接持有 {@code StorageRepository}（数据层），这是既有口径；
     * 三档触发方式这份<b>新</b>配置走 {@link KeyTriggerSettings}，它只认
     * {@link com.lykeke.launcher.domain.ISettingsStore}，所以在这里做一次适配。
     * 适配用的是 {@code SettingsStores.adapt}——全工程唯一那处「仓储 → 接口」的绑定，
     * 不另写第二份。
     */
    private static com.lykeke.launcher.domain.ISettingsStore adapt(StorageRepository repository) {
        return repository == null ? null
                : com.lykeke.launcher.domain.SettingsStores.adapt(repository);
    }

    /** 三档触发方式的落盘口。 */
    private KeyTriggerSettings.Store triggers() {
        return triggers;
    }

    public static CustomKeyManager getInstance(Context context) {
        if (instance == null) {
            synchronized (CustomKeyManager.class) {
                if (instance == null) {
                    instance = new CustomKeyManager(context, null, null);
                }
            }
        }
        return instance;
    }

    /**
     *
     * <p>由持有投屏编排的一方调一次；不注入时该动作执行不到（探测也会判它不可用）。
     */
    public void bindNaviCastSwitch(INaviCastSwitch castSwitch) {
        this.naviCastSwitch = castSwitch;
    }

    /**
     *
     * <p>由持有 UI 的一方调一次（生产实现见 {@code desktop/KeyActionHost}）；不注入时
     * {@link ICustomKeyManager#ACTION_TOGGLE_FLOATBALL_MENU} 执行不到，但<b>仍出现在可选清单里</b>
     * ——它没有外部前置条件，而且「球被关掉就按不动」是安全的空操作，不是「这台机器做不到」。
     *
     * @param menu 菜单出口；null 表示撤销
     */
    public void bindFloatBallMenu(IFloatBallMenu menu) {
        this.floatBallMenu = menu;
    }

    private void initDefaultMappings() {
        setDefaultIfNotSet(KeyEvent.KEYCODE_VOLUME_MUTE, ACTION_MUTE);
        setDefaultIfNotSet(KeyEvent.KEYCODE_MEDIA_NEXT, ACTION_NEXT_TRACK);
        setDefaultIfNotSet(KeyEvent.KEYCODE_MEDIA_PREVIOUS, ACTION_PREV_TRACK);
        setDefaultIfNotSet(KeyEvent.KEYCODE_CAMERA, ACTION_TOGGLE_360);
    }

    /**
     * 出厂默认只在「从没落过盘」时生效。
     *
     * <p>已落盘的 0 是用户明确设的「不动作」，不能被默认值盖回去。
     */
    private void setDefaultIfNotSet(int keyCode, int defaultAction) {
        int saved = persistedAction(keyCode);
        keyActionCache.put(keyCode, saved == ABSENT ? defaultAction : saved);
    }

    @Override
    public boolean handleKeyEvent(int keyCode, int eventAction) {
        int actionId = getKeyAction(keyCode);
        if (actionId <= 0) {
            return false;
        }
        if (eventAction == KeyEvent.ACTION_UP) {
            executeAction(actionId);
        }
        return true;
    }


    /**
     *
     * <p><b>单击沿用老 key</b>（{@link KeyTriggerSettings#SINGLE_PREFIX}），所以老存档里
     * 「这个键做这个动作」那条记录读回来仍然是单击动作，一个字节都不改。
     * 双击与长按落在各自的新 key 上，没配过就是「这一档没有动作」。
     *
     * @param keyCode  键码
     * @param event    触发方式；{@code SINGLE} / {@code DOUBLE} / {@code LONG}
     * @param actionId 动作号，必须已被 {@link #isValidAction(int)} 认可
     * @return 是否写入成功
     */
    public boolean setTriggerAction(int keyCode, KeyGestureGate.Event event, int actionId) {
        if (!isValidAction(actionId) || event == null || event == KeyGestureGate.Event.NONE) {
            AppLog.w(TAG, "拒绝越界触发动作: keyCode=" + keyCode
                    + " trigger=" + event + " actionId=" + actionId);
            return false;
        }
        boolean written = triggers().setAction(keyCode, event, actionId);
        if (written && event == KeyGestureGate.Event.SINGLE) {
            keyActionCache.put(Integer.valueOf(keyCode), Integer.valueOf(actionId));
        }
        KeyGestureHub.forget(keyCode);          // 这一档变了：把挂着的半个手势丢掉
        return written;
    }

    /**
     * 某个键在某种触发方式下绑的动作。
     *
     * @param keyCode 键码
     * @param event   触发方式
     * @return 动作号；没配过返回 {@link #ACTION_NONE}
     */
    public int getTriggerAction(int keyCode, KeyGestureGate.Event event) {
        if (event == KeyGestureGate.Event.SINGLE) {
            return getKeyAction(keyCode);       // 单击走既有缓存与出厂默认那条路
        }
        return event == null || event == KeyGestureGate.Event.NONE
                ? ACTION_NONE : triggers().actionOf(keyCode, event);
    }

    /** 这个键配了哪几档触发方式（位掩码），由三档动作的存在性推导。 */
    public int triggerModes(int keyCode) {
        int mode = 0;
        for (int bit : KeyTriggerSettings.bits()) {
            if (getTriggerAction(keyCode, KeyTriggerSettings.eventOfBit(bit)) != ACTION_NONE) {
                mode |= bit;
            }
        }
        return mode;
    }

    /** 是否「单击立即响应」。 */
    public boolean immediateSingle() {
        return triggers().immediateSingle();
    }

    /**
     * 写「单击立即响应」并落盘。
     *
     * @param on 目标状态
     * @return 是否写入成功
     */
    public boolean setImmediateSingle(boolean on) {
        boolean written = triggers().setImmediateSingle(on);
        if (written) {
            KeyGestureHub.forgetAll();
        }
        return written;
    }

    /**
     *
     * <p><b>与 {@link #handleKeyEvent} 的分工</b>：那个是「一次抬起 = 一个动作」的老口径，
     * 留给老的调用点；本方法把事件交给 {@code KeyGestureDispatcher}，由它按用户给这个键
     * 配的「单击 / 双击 / 长按」决定执行哪一档的动作。只有<b>定案</b>才执行，
     * 所以一次按键不会执行两个动作。
     *
     * <p><b>返回值只说「吞不吞」</b>：只要这个键配了任何一档动作，按下与抬起都要吞，
     * 否则按键会漏给系统。等窗口期间虽然还没执行动作，也照样吞——这是分档成立的前提。
     *
     * @param keyCode 物理键码
     * @param down    true 表示按下
     * @param channel 来源通道，见 {@code KeyGestureDispatcher.CHANNEL_*}
     * @param nowMs   单调时刻
     * @return true 表示本应用要吞掉这个事件
     */
    public boolean handleGestureEvent(int keyCode, boolean down, int channel, long nowMs) {
        if (triggerModes(keyCode) == 0) {
            return false;
        }
        dispatcher().onKey(keyCode, down, channel, nowMs);
        return true;
    }

    /**
     * 分档调度处：全进程一个，本类是它唯一的定案出口。
     *
     * <p>{@code listener} 直接指回 {@link #dispatchGesture}——手势定案后该执行哪个动作
     * 只有映射表知道。这层装配放在本类而不是 {@code KeyGestureHub}，
     * 是为了让 hub 不 import 本类（否则两个类互相引用）。
     */
    private KeyGestureDispatcher dispatcher() {
        KeyGestureDispatcher target = KeyGestureHub.dispatcher();
        if (!installed) {
            synchronized (this) {
                if (!installed) {
                    KeyGestureHub.install(context, new KeyGestureDispatcher.Listener() {
                        @Override
                        public void onGesture(int keyCode, KeyGestureGate.Event event) {
                            dispatchGesture(keyCode, event);
                        }
                    });
                    installed = true;
                }
            }
        }
        return target;
    }

    /** 手势定案的唯一落点：按<b>这一档</b>绑的动作执行，不是「都执行同一个动作」。 */
    private void dispatchGesture(int keyCode, KeyGestureGate.Event event) {
        int actionId = getTriggerAction(keyCode, event);
        if (actionId <= 0) {
            return;      // 这一档没配动作：手势成立但无事可做，安静跳过
        }
        // 脱敏：只记键码、手势名、动作号，不带任何车辆信息
        AppLog.w(TAG, "手势定案 keyCode=" + keyCode + " gesture="
                + KeyGestureDispatcher.eventName(event) + " actionId=" + actionId);
        executeAction(actionId);
    }

    @Override
    public void setKeyAction(int keyCode, int actionId) {
        // 契约外的值一个字节都不写：写进去只会在派发时落到 default，用户还以为配上了
        if (!isValidAction(actionId)) {
            AppLog.w(TAG, "拒绝越界动作: keyCode=" + keyCode + " actionId=" + actionId);
            return;
        }
        keyActionCache.put(keyCode, actionId);
        if (storage != null) {
            storage.putInt(PREF_KEY_PREFIX + keyCode, actionId);
        }
    }

    @Override
    public int getKeyAction(int keyCode) {
        Integer cached = keyActionCache.get(keyCode);
        if (cached != null) {
            return cached;
        }
        int saved = persistedAction(keyCode);
        int value = saved == ABSENT ? ACTION_NONE : saved;
        keyActionCache.put(keyCode, value);
        return value;
    }

    /**
     * 落盘值；键不存在返回 {@link #ABSENT}，存在则原样返回（含 0）。
     *
     * {@code custom_key_action_<keyCode> = 8}（熄屏，已退役）。三个选择里只有第三个是对的：
     * <ol>
     *   <li>原样返回 8 → 设置页显示一个不存在的动作，派发时落到 default，用户看不懂也改不动；</li>
     *   <li>当成 {@link #ABSENT} → 构造时被装回<b>出厂默认</b>，等于「用户配过的键」
     *       被系统悄悄改成另一个动作；</li>
     *   <li><b>迁移成 {@link #ACTION_NONE}</b> → 语义是「这个键配过，但那个功能没了，
     *       需要你重配」。它仍是「有过配置记录」的键，{@link #configuredKeyCodes()} 照样返回，
     *       页面上显示成「不动作 · 未映射」，用户随时能改回去。</li>
     * </ol>
     * 这就是与 {@link #ABSENT} 的关键区别：{@code ABSENT} 是「从没配过」，
     * 退役号是「配过、功能没了」，两者绝不能混成同一个分支。
     *
     * <p><b>迁移要落盘</b>：只在内存里替换的话，盘上那个 8 会一直留着，
     * 每次开机都要重新迁移一遍、每次都写一条日志，而且一旦将来有人误把 8 重新启用，
     * 这些老设备就会「自己动起来」。所以读到退役号就地 {@code commit()} 成 0
     * （与 {@link #setKeyAction} 同一条 {@code putInt} 通路，同步写闪存，熄火不丢）。
     * 写失败也无所谓：下次读盘会再试一次，结果仍然正确。
     *
     * <p>日志脱敏：只带 keyCode 与动作号，不带任何车辆信息。
     */
    private int persistedAction(int keyCode) {
        if (storage == null) {
            return ABSENT;
        }
        int saved = storage.getInt(PREF_KEY_PREFIX + keyCode, ABSENT);
        if (!isRetired(saved)) {
            return saved;
        }
        storage.putInt(PREF_KEY_PREFIX + keyCode, ACTION_NONE);
        AppLog.w(TAG, "退役动作已迁移: keyCode=" + keyCode + " retiredActionId=" + saved);
        return ACTION_NONE;
    }

    /**
     * 动作是否已退役（编号烧掉、语义永久失效）。
     *
     * <p>退役号落在合法范围内（8 ≤ {@link #ACTION_MAX}），所以范围判断放它过去，
     * 必须在这里显式排掉。集合很小且是编译期常量，逐个比即可，不必建 Set。
     */
    private static boolean isRetired(int actionId) {
        for (int retired : RETIRED_ACTIONS) {
            if (actionId == retired) {
                return true;
            }
        }
        return false;
    }

    /**
     * 动作是否合法：<b>范围内</b>且<b>不是退役号</b>。
     *
     * <p>只判范围会放过 8（它在 {@code 0..ACTION_MAX} 里却早已不是动作）。
     * 两道判断分开放，任何一道都不能省。
     */
    @Override
    public boolean isValidAction(int actionId) {
        if (actionId < ACTION_NONE || actionId > ACTION_MAX) {
            return false;
        }
        return !isRetired(actionId);
    }

    /**
     * 已配置过的键码清单（升序、不可修改）。
     *
     * <p>来源是两处的并集，因为出厂默认值<b>不落盘</b>（只在内存缓存里）：
     * <ol>
     *   <li>落盘前缀下的全部键——用户改过 / 清过的键都在这里；</li>
     *   <li>内存缓存里的键——出厂默认值走这条。</li>
     * </ol>
     *
     * <p><b>值为「无」的键照样返回</b>：那是用户明确配成「不动作」的记录，
     * 不是「没配过」。把它滤掉会让设置页里那个键彻底消失，用户再也改不回来——
     * 「清除」于是成了单向操作。要区分两者的是界面（单列「未映射」一段），不是这里。
     */
    @Override
    public List<Integer> configuredKeyCodes() {
        List<Integer> codes = new ArrayList<Integer>();
        addPersistedCodes(codes);
        addCachedCodes(codes);
        Collections.sort(codes);
        return Collections.unmodifiableList(codes);
    }

    /** 落盘前缀下的键：解析出键码收下（含动作值为 0 的）。 */
    private void addPersistedCodes(List<Integer> codes) {
        if (storage == null) {
            return;
        }
        for (String key : storage.keysWithPrefix(PREF_KEY_PREFIX)) {
            Integer code = parseKeyCode(key);
            if (code != null && !codes.contains(code)) {
                codes.add(code);
            }
        }
    }

    /** 内存缓存里的键（出厂默认值不落盘，只能从这里拿）。 */
    private void addCachedCodes(List<Integer> codes) {
        for (Integer code : keyActionCache.keySet()) {
            if (code != null && !codes.contains(code)) {
                codes.add(code);
            }
        }
    }

    /** {@code custom_key_action_87} → 87；后缀不是整数（历史脏数据）返回 null，跳过不猜。 */
    private static Integer parseKeyCode(String prefKey) {
        if (prefKey == null || !prefKey.startsWith(PREF_KEY_PREFIX)) {
            return null;
        }
        String suffix = prefKey.substring(PREF_KEY_PREFIX.length());
        if (suffix.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(Integer.parseInt(suffix));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 执行按键动作。
     *
     * <p>已定义的十个动作（8 号已退役）<b>全部</b>有执行路径。哪些能出现在设置页仍由探测裁决
     * （{@code KeyActionCatalog}），本方法只负责「执行」，不负责「能不能选」——
     * 两件事分开，才不会又变成一张写死的表。
     *
     * <p>编号 8（原熄屏）已退役：它既进不来（{@link #setKeyAction} 会拒），
     * 也已经被读盘迁移成 {@link #ACTION_NONE}，所以这里没有它的分支。
     */
    public void executeAction(int actionId) {
        switch (actionId) {
            case ACTION_MUTE:
                toggleMute();
                break;
            case ACTION_NEXT_TRACK:
                sendMediaKeyEvent(KeyEvent.KEYCODE_MEDIA_NEXT);
                break;
            case ACTION_PREV_TRACK:
                sendMediaKeyEvent(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                break;
            case ACTION_TOGGLE_360:
                toggleCamera360();
                break;
            case ACTION_HOME:
                goHome();
                break;
            case ACTION_VOICE:
                launchVoiceAssistant();
                break;
            case ACTION_DRIVE_MODE:
                toggleDriveMode();
                break;
            case ACTION_NAVI_CAST:
                toggleNaviCast();
                break;
            case ACTION_TOGGLE_FLOATBALL_MENU:
                toggleFloatballMenu();
                break;
            default:
                // ACTION_NONE / 退役号 / 越界值：不动作。记一条只带动作号的日志（不含任何车辆信息）
                AppLog.w(TAG, "动作无可执行路径: actionId=" + actionId);
                break;
        }
    }

    /**
     *
     * <p>{@link DriveModeController#enable()} 内部只写本机设置并 {@code commit()} 落盘，
     * 不碰厂商接口，因此这里不需要任何前置判定。
     */
    private void toggleDriveMode() {
        if (context == null) {
            return;
        }
        DriveModeController controller = DriveModeController.getInstance(context);
        if (controller == null) {
            return;
        }
        boolean now = driveModeStateOf(controller);
        if (now) {
            controller.disable();
        } else {
            controller.enable();
        }
    }

    /** 读驾驶模式当前态：控制器不对外暴露 getter，按落盘值取（与它自己的初始化同源）。 */
    private boolean driveModeStateOf(DriveModeController controller) {
        if (storage == null) {
            return false;
        }
        return storage.getBoolean(DriveModeController.KEY_DRIVE_MODE, false);
    }

    /**
     *
     * <p>走 {@link INaviCastSwitch}：它落到的 {@code DashboardCastHost} 现在调的是
     * 仪表投屏的<b>开关出口</b>（{@code setPresentation}），不再是「进入逐向导航态」。
     *
     * <p><b>怎么分辨「做成」与「没拨动」</b>：{@link INaviCastSwitch#toggle()} 返回的是
     * 「执行后的开态」，一个布尔装不下三态（开成功 / 关成功 / 没做成）——不过后两者可以用
     * 「状态有没有变」分开：{@code DashboardCastHost} 只在开关<b>真的成功</b>后才翻
     * {@code casting}，所以「调完状态没变」就等价于「这一下没做成」。
     * 那种情况记一条脱敏日志（只带动作名），<b>不做成功处理</b>。
     */
    private void toggleNaviCast() {
        INaviCastSwitch castSwitch = naviCastSwitch;
        if (castSwitch == null || !castSwitch.isAvailable()) {
            AppLog.w(TAG, "投屏开关不可用，跳过 action=" + ACTION_NAVI_CAST_NAME);
            return;
        }
        boolean castingBefore = castSwitch.isCasting();
        boolean castingAfter = castSwitch.toggle();
        if (castingAfter == castingBefore) {
            AppLog.w(TAG, "投屏开关未生效 action=" + ACTION_NAVI_CAST_NAME
                    + " casting=" + castingBefore);
        }
    }

    /**
     *
     * <p><b>它解决什么</b>：悬浮球常驻窗口带 {@code FLAG_NOT_FOCUSABLE}，一个按键都收不到；
     * 而菜单里的「切换成小宠物」是外观切换在没有触摸屏时的唯一入口。
     * 于是「工具球档 + 没有触摸屏」会出现死锁：叫不出菜单 → 切不到宠物 → 更叫不出菜单。
     * 这个动作把「叫菜单」从窗口焦点上摘下来，改由方控按键触发。
     *
     * <p><b>为什么走注入而不是直接调 {@code FloatBallService.showMenu}</b>：{@code keys/}
     * 属业务领域层，{@code floatball/} 属 UI 表现层，直接 import 会破
     * {@code ARCHITECTURE.md} §1.2 的跨层红线。所以与 {@link #bindNaviCastSwitch} 同一范式：
     * 谁持有 UI 就由谁注入，本类只认 {@link IFloatBallMenu}。
     *
     * <p><b>没注入时安静跳过</b>：桌面还没装配完（冷启动早期）或用户根本没开过桌面时，
     * 按键落到这里等于「球不在屏」，记一条脱敏日志即可，不抛、不拉起服务。
     */
    private void toggleFloatballMenu() {
        IFloatBallMenu menu = floatBallMenu;
        if (menu == null) {
            AppLog.w(TAG, "悬浮球菜单未注入，跳过 action=" + ACTION_FLOATBALL_MENU_NAME);
            return;
        }
        if (!menu.toggleMenu()) {
            // 球不在屏：不崩、不拉起服务。只记动作名与结论，不带任何车辆信息
            AppLog.w(TAG, "悬浮球不在屏，跳过 action=" + ACTION_FLOATBALL_MENU_NAME);
        }
    }

    private void toggleMute() {
        if (context == null) {
            return;
        }
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return;
        }
        try {
            am.setStreamMute(AudioManager.STREAM_MUSIC, !am.isMusicActive());
        } catch (Exception ignored) {
            // 部分固件禁用了 STREAM_MUSIC 的静音开关，失败不抛到 UI 层
        }
    }

    /**
     * 发一次媒体键（上一首 / 下一首动作的执行体）。
     *
     * {@code ACTION_MEDIA_BUTTON} 广播，与 {@code MusicCardView}、{@code MediaKeys}
     * 共三份逐字相同的实现。三份里只要有一份漏了「自身标记」，新增的全局方控接收器
     * 就会接住本应用自己发的键——点一次「下一首」变成无限循环。
     * 现在全工程只有 {@link MediaKeys} 一处拼这条广播。
     */
    private void sendMediaKeyEvent(int mediaKeyCode) {
        MediaKeys.sendKey(context, mediaKeyCode);
    }

    private void toggleCamera360() {
        if (camera360Controller == null) {
            return;
        }
        if (camera360Controller instanceof Camera360Controller) {
            Camera360Controller ctrl = (Camera360Controller) camera360Controller;
            if (ctrl.isCameraOpen()) {
                ctrl.closeAvmCamera(context);
                return;
            }
        }
        camera360Controller.launchAvmCamera(context);
    }

    private void goHome() {
        if (context == null) {
            return;
        }
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(home);
        } catch (Exception ignored) {
            // 没有 HOME 应用（极端裁剪固件）时无法回到桌面，失败不抛到 UI 层
        }
    }

    /**
     * 唤起系统语音助手。
     *
     * <p>走 AOSP 公开的 {@link Intent#ACTION_VOICE_COMMAND}。不硬编码任何厂商包名，
     * 也不自带语音识别——本应用只负责「把这一下按键转交给系统里已经装好的那一个」。
     * 目标不存在时抛 {@code ActivityNotFoundException}，此处吞掉并记一条：
     * 该动作的<b>可选性</b>由探测侧（{@code canVoiceCommand()}）先行裁决，
     * 走不到这里（宁可列表里少一项，也不给一个按下去没反应的选项）。
     */
    private void launchVoiceAssistant() {
        if (context == null) {
            return;
        }
        try {
            Intent voice = new Intent(Intent.ACTION_VOICE_COMMAND);
            voice.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(voice);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "语音助手不可用: " + e.getClass().getSimpleName());
        }
    }
}
