package com.lykeke.launcher.widget;

import com.lykeke.launcher.domain.ISettingsStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 第三方桌面小部件宿主控制器（业务层）。
 *
 * <p><b>只做四件事</b>：分配并落盘稳定宿主号、按 {@link IAppWidgetPlatform} 绑定 / 解绑、
 * 维护「已挂载实例」清单并即时落盘、查询本机可挂提供方。
 * 本类<b>零 {@code android.view.View} 操作</b>——它连 {@code View} 都不 import；
 * 建视图在 UI 层 {@code desktop/WidgetTileView}。
 *
 * <p><b>宿主号必须落盘</b>：{@code AppWidgetHost} 的宿主号一变，系统里已绑定的实例
 * 就全归不上号，用户得重挂一遍。因此首次分配即 {@code commit()} 同步写闪存
 * （熄火即断电，不能攒着），此后每次读到的都是同一个号。
 *
 * <p><b>绑定结果两档</b>：API 21+ 的白名单机制与 API 19 的直绑语义不同，判定全部在
 * {@link WidgetBindPolicy}，本类只做「结果是 OK 就落盘、是 NEEDS_APPROVAL 就留着
 * 待确认号等系统授权页回来」。低版本上没有授权页时如实返回
 * {@link WidgetBindCode#CANNOT_BIND}，<b>不假装成功</b>。
 *
 * <p><b>坏数据只丢一条</b>：落盘串解析见 {@link WidgetBindingCodec}——熄火最容易写出半条
 * 记录，丢一条的代价是少一块小部件，丢整张的代价是用户重挂一遍，两者不对等。
 *
 * <p><b>零网络、零遥测、零定位</b>：本类只与存储和系统服务打交道，不写任何日志内容。
 */
public final class AppWidgetHostController implements IAppWidgetHostController {

    /** 宿主号落盘键。 */
    public static final String KEY_HOST_ID = "appwidget_host_id";

    /** 已挂载实例清单落盘键。 */
    public static final String KEY_BINDINGS = "appwidget_bindings";

    /**
     * 宿主号分配区间。
     *
     * <p>系统对宿主号没有强约束（只要同一台机器上不同桌面用不同的号）。
     * 这里取一个远离 0 与 1 的区间：系统自带的桌面一般用很小的号，
     * 本工程用 <b>固定基准 + 进程内派生</b>保证「同一台车机、同一个应用」恒定取到同一个号。
     */
    private static final int HOST_ID_BASE = 4700;

    /** 区间宽度：与 {@link #HOST_ID_BASE} 一起把号限定在 4700~4799，便于人工排查。 */
    private static final int HOST_ID_SPAN = 100;

    private static volatile AppWidgetHostController instance;

    /** 落盘出口；为 null 时退化为纯内存态（单测 / 无 Context 场景）。 */
    private final ISettingsStore store;

    /** 系统侧端口。 */
    private final IAppWidgetPlatform platform;

    /** 已挂载实例，顺序即挂载顺序。 */
    private final List<WidgetInstance> bound = new ArrayList<WidgetInstance>();

    /** 待授权的绑定号；API 21+ 的白名单流程用，-1 表示没有待办。 */
    private int pendingWidgetId = -1;

    /** 待授权的提供方身份；与 {@link #pendingWidgetId} 成对，避免绑定号被回收后张冠李戴。 */
    private WidgetProvider pendingProvider;

    /** 是否正在监听系统变化。 */
    private boolean listening;

    /**
     * 便于单测与替换依赖的构造。
     *
     * @param store    落盘出口，可为 null（纯内存）
     * @param platform 系统端口，可为 null（所有系统交互退化为「不可用」）
     */
    public AppWidgetHostController(ISettingsStore store, IAppWidgetPlatform platform) {
        this.store = store;
        this.platform = platform;
        restore(store == null ? null : store.getString(KEY_BINDINGS, null));
        if (platform != null) {
            platform.prepareHost(hostId());
        }
    }

    /**
     * 进程内单例：桌面视图与选择器必须看到同一份清单。
     *
     * @param store    落盘出口，可为 null（纯内存）
     * @param platform 系统端口，可为 null
     * @return 控制器
     */
    public static AppWidgetHostController getInstance(ISettingsStore store,
                                                      IAppWidgetPlatform platform) {
        if (instance == null) {
            synchronized (AppWidgetHostController.class) {
                if (instance == null) {
                    instance = new AppWidgetHostController(store, platform);
                }
            }
        }
        return instance;
    }

    /** 清掉进程单例（单测换依赖用；生产代码不调）。 */
    static void resetForTest() {
        synchronized (AppWidgetHostController.class) {
            instance = null;
        }
    }

    // ---------------- 宿主号 ----------------

    @Override
    public synchronized int hostId() {
        int saved = store == null ? -1 : store.getInt(KEY_HOST_ID, -1);
        if (saved >= 0) {
            return saved;
        }
        int assigned = assignHostId();
        if (store != null) {
            store.putInt(KEY_HOST_ID, assigned);        // commit() 同步落盘：熄火即断电
        }
        return assigned;
    }

    /**
     * 分配一个宿主号。
     *
     * <p>用「基准 + 应用包名哈希取模」而不是纯随机：同一台车机上永远是同一个号
     * （首次落盘之后更不会变），也不会与系统自带桌面的小号相撞。
     */
    private static int assignHostId() {
        String seed = AppWidgetHostController.class.getName();
        int offset = Math.abs(seed.hashCode() % HOST_ID_SPAN);
        return HOST_ID_BASE + offset;
    }

    // ---------------- 监听生命周期 ----------------

    @Override
    public synchronized void startListening() {
        if (listening || platform == null) {
            return;
        }
        listening = true;
        platform.startListening(new Runnable() {
            @Override
            public void run() {
                refreshFromSystem();
            }
        });
    }

    @Override
    public synchronized void stopListening() {
        if (!listening) {
            return;
        }
        listening = false;
        if (platform != null) {
            platform.stopListening();
        }
    }

    @Override
    public synchronized boolean isListening() {
        return listening;
    }

    /**
     * 系统侧发生变化（装了 / 卸了带小部件的 App）：把已经不存在的提供方从清单里摘掉。
     *
     * <p>只摘「系统里确实没有这个提供方」的条目；系统暂时读不到清单（包管理器忙）时
     * 什么都不做，不能因为一次读失败就把用户的挂载全清了。
     */
    private void refreshFromSystem() {
        if (platform == null) {
            return;
        }
        List<WidgetProvider> installed = platform.installedProviders();
        if (installed == null || installed.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (int i = bound.size() - 1; i >= 0; i--) {
            if (!containsProvider(installed, bound.get(i))) {
                platform.deleteAppWidgetId(bound.get(i).widgetId());
                bound.remove(i);
                changed = true;
            }
        }
        if (changed) {
            persist();
        }
    }

    private static boolean containsProvider(List<WidgetProvider> providers, WidgetInstance instance) {
        for (WidgetProvider provider : providers) {
            if (provider.key().equals(instance.providerKey())) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 查询 ----------------

    @Override
    public synchronized List<WidgetProvider> availableProviders() {
        if (platform == null) {
            return Collections.emptyList();
        }
        List<WidgetProvider> installed = platform.installedProviders();
        return installed == null ? Collections.<WidgetProvider>emptyList() : installed;
    }

    @Override
    public synchronized List<WidgetInstance> boundInstances() {
        return Collections.unmodifiableList(new ArrayList<WidgetInstance>(bound));
    }

    @Override
    public synchronized boolean isBound(WidgetProvider provider) {
        if (provider == null) {
            return false;
        }
        for (WidgetInstance instance : bound) {
            if (instance.providerKey().equals(provider.key())) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 绑定 / 解绑 ----------------

    @Override
    public synchronized int bind(WidgetProvider provider) {
        if (provider == null || provider.packageName().isEmpty()
                || provider.className().isEmpty() || platform == null) {
            return WidgetBindCode.INVALID;
        }
        if (isBound(provider)) {
            return WidgetBindCode.OK;         // 已经挂着：幂等，不重复占号
        }
        int widgetId = platform.allocateAppWidgetId();
        if (widgetId < 0) {
            return WidgetBindCode.CANNOT_BIND;
        }
        boolean allowed = platform.bindIfAllowed(widgetId, provider.packageName(),
                provider.className());
        int code = WidgetBindPolicy.outcomeOf(allowed, platform.sdkInt(),
                platform.approvalPageAvailable());
        if (WidgetBindCode.isBound(code)) {
            addInstance(new WidgetInstance(widgetId, provider.packageName(),
                    provider.className()));
            return WidgetBindCode.OK;
        }
        if (code == WidgetBindCode.NEEDS_APPROVAL) {
            pendingWidgetId = widgetId;
            pendingProvider = provider;
            return WidgetBindCode.NEEDS_APPROVAL;
        }
        // 绑不上就把号还回去，别在系统里留一个悬空绑定
        platform.deleteAppWidgetId(widgetId);
        pendingWidgetId = -1;
        pendingProvider = null;
        return WidgetBindCode.CANNOT_BIND;
    }

    /**
     * 系统授权页回来之后确认绑定。
     *
     * <p><b>为什么授权后不再调 {@code bindIfAllowed}</b>：用户在系统授权页点「允许」的那一刻，
     * <b>是系统设置替我们完成了绑定</b>。再调一次往往仍然返回 false（本应用没有
     * BIND_APPWIDGET 特权），据此判失败并把号删掉，等于把用户刚批准的那次绑定毁掉——
     */
    @Override
    public synchronized int confirmBind(boolean approved) {
        int widgetId = pendingWidgetId;
        WidgetProvider provider = pendingProvider;
        clearPending();
        if (widgetId < 0 || provider == null || platform == null) {
            return WidgetBindCode.INVALID;
        }
        if (!approved) {
            platform.deleteAppWidgetId(widgetId);
            return WidgetBindCode.CANNOT_BIND;
        }
        if (!platform.isBoundInSystem(widgetId)) {
            // 系统说没绑上（授权页被跳过 / 用户其实没点允许）：还号，不记悬空实例
            platform.deleteAppWidgetId(widgetId);
            return WidgetBindCode.CANNOT_BIND;
        }
        addInstance(new WidgetInstance(widgetId, provider.packageName(), provider.className()));
        return WidgetBindCode.OK;
    }

    @Override
    public synchronized boolean unbind(int widgetId) {
        for (int i = 0; i < bound.size(); i++) {
            if (bound.get(i).widgetId() == widgetId) {
                if (platform != null) {
                    platform.deleteAppWidgetId(widgetId);
                }
                bound.remove(i);
                persist();
                return true;
            }
        }
        return false;
    }

    @Override
    public synchronized void unbindAll() {
        if (platform != null) {
            for (WidgetInstance instance : bound) {
                platform.deleteAppWidgetId(instance.widgetId());
            }
        }
        bound.clear();
        persist();
    }

    /**
     * 待确认的绑定号；没有待办时返回 -1。
     *
     * <p>UI 层据此判断「刚才是需要授权」并去拉起系统授权页。
     */
    @Override
    public synchronized int pendingWidgetId() {
        return pendingWidgetId;
    }

    /** 待确认的提供方；没有待办时返回 null。 */
    @Override
    public synchronized WidgetProvider pendingProvider() {
        return pendingProvider;
    }

    // ---------------- 内部 ----------------

    /** 记一条新实例并立即落盘（车机熄火即断电，挂上那一刻就得记住）。 */
    private void addInstance(WidgetInstance instance) {
        if (!instance.isValid() || bound.contains(instance)) {
            return;
        }
        bound.add(instance);
        persist();
    }

    private void clearPending() {
        pendingWidgetId = -1;
        pendingProvider = null;
    }

    /** 同步写盘；没有存储源时只留在内存里（单测 / 纯内存模式）。 */
    private void persist() {
        if (store == null) {
            return;
        }
        String raw = WidgetBindingCodec.encode(bound);
        if (raw.isEmpty()) {
            store.remove(KEY_BINDINGS);
            return;
        }
        store.putString(KEY_BINDINGS, raw);
    }

    /** 启动时恢复已挂载清单；坏条目单条丢弃，不影响其余。 */
    private void restore(String raw) {
        bound.clear();
        bound.addAll(WidgetBindingCodec.decode(raw));
    }
}
