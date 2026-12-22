package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.dashboard.IDashboardCast;
import com.lykeke.launcher.dashboard.LaneCastInfo;
import com.lykeke.launcher.dashboard.NaviCastInfo;
import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 820A 仪表投屏实现（data 层）：纯反射调 {@code DimInteraction}，把本工程的导航信息
 * 单向推到仪表盘。
 *
 * <p><b>OEM 专有标识全部收敛在本文件</b>：4 个类名与全部方法名都是 {@code private static final
 * String}，本类<b>不 import 任何 {@code com.ecarx.*} 类</b>、不打包厂商 SDK、不申请平台签名。
 * 类名属已存档的接口实读记录中登记的 API 形态观察，不是代码复制。
 *
 * <p><b>推数据方向</b>：只调 {@code updateNavigationInfo} / {@code updateLaneInfo} /
 * {@code notifyTurnByTurnStarted} / {@code notifyTurnByTurnStopped} 四个入口；
 * 不注册 {@code INavigationInteractionCallback}（不实现 {@code onDoInteractionAction}），
 * 不做 {@code updateAddresses} 之类的地址簿写操作。
 *
 * <ul>
 *   <li>本类：连上去 + 调方法（推数据、起停逐向导航态）；</li>
 *   <li>{@link DimPresentationSwitch}：开关画面（两条 OEM 出口 + 短路 + 组合规则）；</li>
 *   <li>{@link DimCastCarriers}：把值对象包成仪表接口要求的动态代理载体。</li>
 * </ul>
 * 拆的原因是原注释写着「不做 {@code setPresentationToDimSwitch} 等写操作」——那是当时契约只读
 * 的结果，不是事实：实机探测证明这个能力真实存在。加上开关后 450 行的本类会破 500 行门槛，
 * 于是按职责切开，而不是删注释压行数。OEM 标识仍然<b>只在这三个 data 层投屏文件里</b>。
 *
 * <p><b>降级</b>：{@code create(context)} 返回 null（无 {@code DIM_MESSAGING} 权限时的常态）
 * 或 {@code getNaviInteraction()} 返回 null / 抛异常 → {@link #isSupported()} 为 false，
 * 所有 {@code updateXxx} 首行返回，<b>不崩、不提示、不重试</b>。<b>注意</b>：
 * {@code connect()} 调不通<b>不</b>影响 {@link #isSupported()}——它只是少一条开关出口，
 * 与「能不能推数据」是两件事（见 {@link #canSetPresentation()}）。
 *
 * <p><b>逐方法兜底</b>：每次反射调用各自进 try，catch 顺序
 * {@link NoClassDefFoundError} → {@link NoSuchMethodError} → {@link Throwable}
 * （不同固件的 {@code DimInteraction} 方法集不一致，一处失败不能拖停整条链路）。
 * 方法句柄构造后查一次并缓存，不每次调用都做 {@code getMethod}。
 *
 * <p><b>线程</b>：只在主线程调用，内部不加锁；不做 IO、不开线程、不落盘。
 *
 * <p><b>已知限制（不编造）</b>：{@code ILaneInfo} 调研只观察到 {@code getLaneNumber} /
 * {@code getLaneBackIconId} / {@code getLaneBackIcon} 三个 getter，没有车道类型/状态的
 * 出口，因此 {@link LaneCastInfo#laneType} 与 {@link LaneCastInfo#laneStatus} 目前
 * <b>只承载不推送</b>；{@code getLaneBackIconId()} 恒返 0、{@code getLaneBackIcon()} 恒返
 * null（本工程不自造厂商图标资源 id），{@code getDrivingDirection()} 恒返 0、
 * {@code getNavigationTurnSVG()} 恒返 null（方向与箭头无公开映射依据）。
 */
public final class DimCastClient implements IDashboardCast {

    private static final String TAG = "DimCast";

    /** 厂商投屏入口类（反射持有，不 import）。 */
    private static final String CLS_DIM_INTERACTION =
            "com.ecarx.xui.adaptapi.diminteraction.DimInteraction";

    /** 导航交互接口：方法一律在这个公开接口类上查，避免对包私有的实现类 invoke 抛 IllegalAccessException。 */
    private static final String CLS_NAVI_INTERACTION =
            "com.ecarx.xui.adaptapi.diminteraction.INaviInteraction";

    /** 整包导航信息载体接口，用动态代理实现。 */
    private static final String CLS_NAVIGATION_INFO =
            "com.ecarx.xui.adaptapi.diminteraction.INaviInteraction$INavigationInfo";

    /** 车道信息载体接口，用动态代理实现。 */
    private static final String CLS_LANE_INFO =
            "com.ecarx.xui.adaptapi.diminteraction.INaviInteraction$ILaneInfo";

    /** 入口方法：{@code DimInteraction.create(Context)}。 */
    private static final String M_CREATE = "create";

    /** 入口方法：{@code DimInteraction.getNaviInteraction()}。 */
    private static final String M_GET_NAVI = "getNaviInteraction";

    /**
     * 连接方法：{@code IConnectable.connect()}，{@code create()} 之后立刻调一次。
     *
     * <p>取证：`.gbtmp/evidence/20261031-223132-dim.log` 里 {@code dim(Context)}：
     * {@code if (dim instanceof IConnectable) dim.connect();}
     */
    private static final String M_CONNECT = "connect";

    /** 推整包导航信息。 */
    private static final String M_UPDATE_NAVI = "updateNavigationInfo";

    /** 推车道信息。 */
    private static final String M_UPDATE_LANE = "updateLaneInfo";

    /** 进入逐向导航态。 */
    private static final String M_STARTED = "notifyTurnByTurnStarted";

    /** 退出逐向导航态。 */
    private static final String M_STOPPED = "notifyTurnByTurnStopped";

    /** 无参反射调用的实参数组。 */
    private static final Object[] NO_ARGS = new Object[0];

    /** {@code INaviInteraction} 实例；null 表示本机不支持投屏。 */
    private final Object navi;

    /** {@code INaviInteraction} 公开接口类；为 null 时 {@link #isSupported()} 必为 false。 */
    private final Class<?> naviClass;

    /** {@code ILaneInfo[]} 数组类型，用于查找 {@code updateLaneInfo} 的方法签名。 */
    private final Class<?> laneArrayClass;

    private final DimCastCarriers carriers;

    private final DimPresentationSwitch presentation;

    private Method updateNaviMethod;
    private Method updateLaneMethod;
    private Method startedMethod;
    private Method stoppedMethod;
    private boolean methodsResolved;

    /**
     * 连接仪表投屏服务；连接失败不抛异常，{@link #isSupported()} 返回 false。
     *
     * <p>能力门由调用方（desktop 层）先判，本类只负责「连得上就用」。
     *
     * @param context 任意 Context，内部只在 {@code create()} 时用一次
     */
    public DimCastClient(Context context) {
        this(context, CLS_DIM_INTERACTION, CLS_NAVI_INTERACTION, CLS_NAVIGATION_INFO, CLS_LANE_INFO,
                DimPresentationSwitch.SUPPORT_CLASS);
    }

    /** 类名可注入的构造器：生产走上面四个常量，单测传假类名验证反射与代理。 */
    DimCastClient(Context context, String dimName, String naviName, String infoName, String laneName) {
        this(context, dimName, naviName, infoName, laneName, DimPresentationSwitch.SUPPORT_CLASS);
    }

    /**
     * 四参构造 + 出口二入口类名也可注入（单测验证开关两条出口时用）。
     *
     * @param supportName {@code DimSupportManager} 的类名；单测传本包内的假类
     */
    DimCastClient(Context context, String dimName, String naviName, String infoName, String laneName,
                  String supportName) {
        Handles handles = connect(context, dimName, naviName, infoName, laneName);
        this.navi = handles != null ? handles.navi : null;
        this.naviClass = handles != null ? handles.naviClass : null;
        this.laneArrayClass = handles != null
                ? Array.newInstance(handles.laneClass, 0).getClass() : null;
        this.carriers = new DimCastCarriers(handles != null ? handles.infoClass : null,
                handles != null ? handles.laneClass : null);
        this.presentation = new DimPresentationSwitch(handles != null ? handles.dim : null, supportName);
    }

    @Override
    public boolean isSupported() {
        return navi != null;
    }

    @Override
    public void updateNavigationInfo(NaviCastInfo info) {
        if (!isSupported()) {
            return;
        }
        ensureMethods();
        NaviCastInfo payload = info != null ? info : NaviCastInfo.idle();
        call(updateNaviMethod, new Object[]{carriers.naviInfo(payload)});
    }

    @Override
    public void updateLaneInfo(LaneCastInfo[] lanes) {
        if (!isSupported()) {
            return;
        }
        ensureMethods();
        call(updateLaneMethod, new Object[]{carriers.laneArray(lanes)});
    }

    @Override
    public void notifyStarted() {
        if (!isSupported()) {
            return;
        }
        ensureMethods();
        call(startedMethod, NO_ARGS);
    }

    @Override
    public void notifyStopped() {
        if (!isSupported()) {
            return;
        }
        ensureMethods();
        call(stoppedMethod, NO_ARGS);
    }

    @Override
    public void clear() {
        if (!isSupported()) {
            return;
        }
        ensureMethods();
        // 三件事各自兜底：状态置 0 → 车道清空 → 退出逐向导航
        call(updateNaviMethod, new Object[]{carriers.naviInfo(NaviCastInfo.idle())});
        call(updateLaneMethod, new Object[]{null});
        call(stoppedMethod, NO_ARGS);
    }

    /**
     *
     * <p>返回值必须真的透出去：调用方（{@code DashboardCastHost}）要靠它区分
     * 「真拨了」与「两条出口都失败」，不许吞成成功。
     *
     * @param on true=让仪表显示导航画面，false=退出
     * @return 真的做成返回 true；两条出口都失败返回 false
     */
    @Override
    public boolean setPresentation(boolean on) {
        return presentation != null && presentation.set(on);
    }

    /**
     * 本机能不能开关投屏——与 {@link #isSupported()}（能不能推数据）是两件不同的事。
     *
     * <p>判据是「出口一或出口二至少有一个在类层面存在」，不做试探调用（那有副作用）。
     *
     * @return 存在至少一条开关出口
     */
    @Override
    public boolean canSetPresentation() {
        return presentation != null && presentation.canSet();
    }

    // ---------------- 连接 ----------------

    /** 连接结果：反射拿到的东西一次装好，避免构造器里出现一堆 try。 */
    private static final class Handles {

        final Object dim;
        final Object navi;
        final Class<?> naviClass;
        final Class<?> infoClass;
        final Class<?> laneClass;

        Handles(Object dim, Object navi, Class<?> naviClass, Class<?> infoClass, Class<?> laneClass) {
            this.dim = dim;
            this.navi = navi;
            this.naviClass = naviClass;
            this.infoClass = infoClass;
            this.laneClass = laneClass;
        }
    }

    /**
     * {@code DimInteraction.create(context)} → {@code connect()} → {@code getNaviInteraction()}。
     *
     * <p>入口只走一次：无签名设备上 {@code create()} 会返回 null 或抛
     * {@link SecurityException}（包在 {@link InvocationTargetException} 里），两种情况都
     * 归为「不支持」，不重试、不退避。
     */
    private static Handles connect(Context context, String dimName, String naviName,
                                   String infoName, String laneName) {
        try {
            Class<?> dimClass = Class.forName(dimName);
            Object dim = dimClass.getMethod(M_CREATE, Context.class).invoke(null, context);
            if (dim == null) {
                AppLog.w(TAG, "投屏入口不可用，本机按不支持处理");
                return null;
            }
            connectDim(dim);
            // getNaviInteraction 是 DimInteraction 自己的方法，不在 INaviInteraction 上，
            // 因此这一步只能对着 create() 返回实例的类查
            Object navi = dimClass.getMethod(M_GET_NAVI).invoke(dim);
            if (navi == null) {
                AppLog.w(TAG, "投屏导航接口不可用，本机按不支持处理");
                return null;
            }
            Class<?> naviClass = Class.forName(naviName);
            return new Handles(dim, navi, naviClass, Class.forName(infoName), Class.forName(laneName));
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "投屏类缺失: " + typeOf(e));
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏连接失败: " + typeOf(t));
        }
        return null;
    }

    /**
     * 连一次仪表投屏服务：{@code create()} 之后若有 {@code connect()} 就调一次。
     *
     * <p><b>为什么必须补这一句</b>：{@code dim(Context)} 在 {@code create()} 成功后立刻
     * {@code if (dim instanceof IConnectable) dim.connect();}。本工程此前漏了这一句——
     * 投屏服务没被连上，后面那些 {@code updateXxx} / 开关都可能落空。
     *
     * <p><b>调不通不算故障</b>：它是「少一条出口」，不是「推不了数据」。所以这里
     * <b>不</b>影响 {@link #isSupported()}，只在日志里记一条（脱敏：只带方法名与异常类型名）。
     *
     * @param dim {@code create()} 返回的实例
     */
    private static void connectDim(Object dim) {
        try {
            Method connect = dim.getClass().getMethod(M_CONNECT);
            connect.invoke(dim);
            AppLog.w(TAG, "投屏服务已连接");
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏无连接方法，跳过: " + M_CONNECT);
        } catch (Throwable t) {
            // 含 NoSuchMethodException / SecurityException：连接失败只少一条出口，不拖垮推数据
            AppLog.w(TAG, "投屏连接失败: " + M_CONNECT + " / " + typeOf(t));
        }
    }

    /** 方法句柄查一次并缓存；查不到的那一项置 null，后续调用跳过。 */
    private void ensureMethods() {
        if (methodsResolved) {
            return;
        }
        methodsResolved = true;
        updateNaviMethod = find(naviClass, M_UPDATE_NAVI, carriers.infoClass());
        updateLaneMethod = find(naviClass, M_UPDATE_LANE, laneArrayClass);
        startedMethod = find(naviClass, M_STARTED);
        stoppedMethod = find(naviClass, M_STOPPED);
    }

    /** 在公开接口类上按名查方法；固件没有该方法时返回 null（不抛）。 */
    private static Method find(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏方法缺失: " + name);
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏方法不可用: " + name + " / " + typeOf(t));
        }
        return null;
    }

    // ---------------- 反射调用 ----------------

    /**
     * 一次反射调用，各自兜底：一个分项失败不影响其它分项，也绝不向调用方抛。
     *
     * @param method 已缓存的方法句柄；null 表示本机没有该方法，直接跳过
     * @param args   实参；无参方法传 {@link #NO_ARGS}
     */
    private void call(Method method, Object[] args) {
        if (method == null) {
            return;
        }
        try {
            method.invoke(navi, args);
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "投屏类缺失: " + method.getName());
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏方法缺失: " + method.getName());
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏调用失败: " + method.getName() + " / " + typeOf(t));
        }
    }

    /**
     * 异常类型名：{@link InvocationTargetException} 的真实原因在 {@code getCause()} 里
     * （如 {@code SecurityException}），日志只记类型名，不记路名、距离、坐标。
     */
    private static String typeOf(Throwable t) {
        Throwable cause = t instanceof InvocationTargetException
                ? ((InvocationTargetException) t).getCause() : t;
        return cause != null ? cause.getClass().getSimpleName() : t.getClass().getSimpleName();
    }
}
