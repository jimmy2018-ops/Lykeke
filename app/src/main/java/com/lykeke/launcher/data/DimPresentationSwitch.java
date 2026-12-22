package com.lykeke.launcher.data;

import com.lykeke.launcher.log.AppLog;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 *
 * <p><b>为什么单独立一个文件</b>：{@link DimCastClient} 管的是「把数据推给仪表」，
 * 开关走的是完全不同的一套 OEM 接口（{@code setPresentationToDimSwitch} 与
 * {@code DimSupportManager}）。原先那条「只读投屏」的契约刻意没有写出口，
 * 而 450 行的 {@code DimCastClient} 再加一节开关就破 500 行门槛——按职责切开，
 * 一个文件只管一件事。
 *
 * <p><b>两条出口，按 OEM 接口的既有调用链走</b>（取证见 {@code .gbtmp/evidence/}，
 * 接口形态已存档在接口实读记录的仪表投屏条目里）：
 * <ol>
 *   <li><b>出口一</b> {@code setPresentationSwitch}：
 *       {@code dim.setPresentationToDimSwitch(1, AMAP_PKG, AMAP_CLS, on)}；</li>
 *   <li><b>出口二</b> {@code updateNavigationAppState}：
 *       {@code DimSupportManager.getNavigationManager().updateNavigationAppState(on)}。</li>
 * </ol>
 * 组合规则：<b>任一成功即 true，两条都失败才 false</b>；
 * 关的时候有一句短路 {@code if (!on && !active) return true}（本来就没开，关也算成功）。
 * 没有另发明第三条路。
 *
 * <p><b>OEM 专有标识全部收敛在本文件</b>：两个类名、五个方法名、高德包名与主 Activity、
 * {@code setPresentationToDimSwitch} 的 int 参数 {@code 1}，一律 {@code private static final}。
 * 本类<b>不 import 任何 {@code com.ecarx.*} 与 {@code android.cevt.*} 类</b>，
 * 也不允许这些字符串散到 {@code desktop/} / {@code domain/} / {@code ui/}。
 *
 * <p><b>逐出口各自兜底</b>：两条出口各自进 try，一条失败不影响另一条；
 * 失败只记脱敏日志（只带方法名与异常类型名），永不向调用方抛。
 *
 * <p><b>线程</b>：只在主线程调用，内部不加锁；不做 IO、不开线程、不落盘。
 */
final class DimPresentationSwitch {

    private static final String TAG = "DimCast";

    /** 出口一：{@code DimInteraction.setPresentationToDimSwitch} 的投屏槽位参数（实机读到的值）。 */
    private static final int PRESENTATION_SLOT_NAVI = 1;

    /** 高德车机版包名：仪表要跟随的是它。 */
    private static final String AMAP_PKG = "com.autonavi.amapauto";

    /** 高德车机版主 Activity 全名：投屏切换时按「包名 + 主 Activity」定位。 */
    private static final String AMAP_CLS = "com.autonavi.amapauto.MainMapActivity";

    /** 出口一方法名（查在 {@code DimInteraction} 实例的类上）。 */
    private static final String M_SET_PRESENTATION = "setPresentationToDimSwitch";

    /** 出口二入口类：{@code android.cevt.dimsupportservice.DimSupportManager}。 */
    private static final String CLS_DIM_SUPPORT = "android.cevt.dimsupportservice.DimSupportManager";

    /**
     * 出口二入口类名的<b>包内只读副本</b>，供同包的 {@link DimCastClient} 与单测引用。
     *
     * <p>为什么留这个别名而不是把上面那个改成包内可见：类名要在一处维护
     * （{@link #CLS_DIM_SUPPORT} 是唯一真相），别名只是「同一个值的另一个出口」。
     * 生产代码走 {@link #CLS_DIM_SUPPORT}，编译期由 javac 校验两者必然同值。
     */
    static final String SUPPORT_CLASS = CLS_DIM_SUPPORT;

    /** 出口二：{@code DimSupportManager.getNavigationManager()}（静态方法）。 */
    private static final String M_GET_NAV_MANAGER = "getNavigationManager";

    /** 出口二：{@code navigationManager.updateNavigationAppState(boolean)}。 */
    private static final String M_UPDATE_NAV_STATE = "updateNavigationAppState";

    /** {@code DimInteraction} 实例；null 表示本机拿不到投屏入口，出口一整条不存在。 */
    private final Object dim;

    /** 出口一方法句柄；null 表示本机没有该方法。 */
    private final Method setPresentation;

    /** 出口二入口类；null 表示本机没有 {@code DimSupportManager}。 */
    private final Class<?> supportClass;

    /**
     * 当前开态：只记「本类真的改成功过一次」的状态，用于关闭时的短路。
     *
     * <p>没有从仪表回读的接口（调研未见 getter），所以这里的值只能靠「自己发出去的
     * 那次调用成功了」推出来。进程重启后是 false——此时关闭走正常出口而不是短路，
     * 结果仍然正确（多一次调用，不会误报成功）。
     */
    private boolean active;

    /**
     * @param dim {@code DimInteraction} 实例；null 时出口一整条不可用
     */
    DimPresentationSwitch(Object dim) {
        this(dim, CLS_DIM_SUPPORT);
    }

    /** 类名可注入的构造器：生产走 {@link #CLS_DIM_SUPPORT}，单测传假类名验证出口二。 */
    DimPresentationSwitch(Object dim, String supportClassName) {
        this.dim = dim;
        this.setPresentation = dim != null ? findSetPresentation(dim.getClass()) : null;
        this.supportClass = loadClass(supportClassName);
    }

    /**
     * 本机有没有一条可能生效的开关出口。
     *
     * <p>判据是「至少有一个出口在类层面拿得到」，<b>不是</b>「调一下试试」——
     * 后者会在查询能力时真把仪表投屏拨一次，那是不能接受的副作用
     * （{@code KeyActionProbes} 每次启动都会问这句话）。
     * 真到调用那一刻，出口可能因权限缺失而失败，那时由 {@link #set(boolean)} 返回 false。
     *
     * @return 出口一或出口二至少有一个在类层面存在
     */
    boolean canSet() {
        return setPresentation != null || supportClass != null;
    }

    /**
     * 开 / 关一次仪表投屏。
     *
     * <p>组合规则（两个出口互相兜底）：
     * <ol>
     *   <li>关且本来没开 → 直接 true（不做无谓的 binder 调用，也不把它当失败）；</li>
     *   <li>两条出口各自独立执行，<b>一条失败不影响另一条</b>；</li>
     *   <li>任一成功即 true，两条都失败才 false。</li>
     * </ol>
     *
     * @param on true=让仪表显示导航画面，false=退出
     * @return 真的做成返回 true；两条出口都失败返回 false
     */
    boolean set(boolean on) {
        if (!on && !active) {
            // 短路：本来就没开，关也算成功
            return true;
        }
        boolean dimOk = switchPresentation(on);
        boolean adaptOk = updateNavigationAppState(on);
        if (!dimOk && !adaptOk) {
            AppLog.w(TAG, "投屏开关两条出口都失败 on=" + on);
            return false;
        }
        active = on;
        return true;
    }

    /**
     * 出口一：{@code dim.setPresentationToDimSwitch(1, 高德包名, 高德主 Activity, on)}。
     *
     * @return 调用成功返回 true；本机无 {@code dim} 实例、无该方法、或调用抛异常返回 false
     */
    private boolean switchPresentation(boolean on) {
        if (setPresentation == null) {
            return false;
        }
        try {
            setPresentation.invoke(dim, Integer.valueOf(PRESENTATION_SLOT_NAVI), AMAP_PKG, AMAP_CLS,
                    Boolean.valueOf(on));
            return true;
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "投屏出口一类缺失: " + M_SET_PRESENTATION);
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏出口一方法缺失: " + M_SET_PRESENTATION);
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏出口一失败: " + M_SET_PRESENTATION + " / " + typeOf(t));
        }
        return false;
    }

    /**
     * 出口二：{@code DimSupportManager.getNavigationManager().updateNavigationAppState(on)}。
     *
     * <p>两个方法都按名反射查：{@code getNavigationManager} 是静态的，查出来 invoke 传
     * null 接收者；{@code updateNavigationAppState} 查在返回实例的类上
     * （因为拿不到那个 manager 的公开接口类）。
     *
     * @return 调用成功返回 true；拿不到 manager 或调用抛异常返回 false
     */
    private boolean updateNavigationAppState(boolean on) {
        if (supportClass == null) {
            return false;
        }
        try {
            Object navManager = supportClass.getMethod(M_GET_NAV_MANAGER).invoke(null);
            if (navManager == null) {
                AppLog.w(TAG, "投屏出口二拿不到导航管理器");
                return false;
            }
            Method update = navManager.getClass().getMethod(M_UPDATE_NAV_STATE, Boolean.TYPE);
            update.invoke(navManager, Boolean.valueOf(on));
            return true;
        } catch (NoClassDefFoundError e) {
            AppLog.w(TAG, "投屏出口二类缺失: " + CLS_DIM_SUPPORT);
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏出口二方法缺失: " + M_UPDATE_NAV_STATE);
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏出口二失败: " + M_UPDATE_NAV_STATE + " / " + typeOf(t));
        }
        return false;
    }

    /**
     * 加载出口二的入口类；本机没有这个类（非 820A 固件、模拟器）时返回 null。
     *
     * <p>「类不存在」是常态，不算故障，因此不记错误日志——真去拨开关失败时
     * {@link #updateNavigationAppState(boolean)} 才记一条。
     */
    private static Class<?> loadClass(String className) {
        try {
            return Class.forName(className);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 在 {@code DimInteraction} 实例的类上查出口一方法。
     *
     * <p>查不到就把这条出口置为不可用（{@link #canSet()} 少一条腿），不抛、不重试。
     */
    private static Method findSetPresentation(Class<?> owner) {
        try {
            return owner.getMethod(M_SET_PRESENTATION, Integer.TYPE, String.class, String.class,
                    Boolean.TYPE);
        } catch (NoSuchMethodError e) {
            AppLog.w(TAG, "投屏出口一方法缺失: " + M_SET_PRESENTATION);
        } catch (Throwable t) {
            AppLog.w(TAG, "投屏出口一不可用: " + M_SET_PRESENTATION + " / " + typeOf(t));
        }
        return null;
    }

    /**
     * 异常类型名：{@link InvocationTargetException} 的真实原因在 {@code getCause()} 里
     * （如 {@code SecurityException}），日志只记类型名，不带任何车辆信息。
     */
    private static String typeOf(Throwable t) {
        Throwable cause = t instanceof InvocationTargetException
                ? ((InvocationTargetException) t).getCause() : t;
        return cause != null ? cause.getClass().getSimpleName() : t.getClass().getSimpleName();
    }
}
