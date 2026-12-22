package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

/**
 * 应用图标解析（ui 层，纯函数 + 一次 {@code PackageManager} 查询）。
 *
 * <p><b>为什么不把图标存起来</b>：图标是目标应用自带的运行时资产（C 类红线：本仓库不存
 * 任何外部图标位图）。落盘只存包名与名称，渲染时现取；取不到就返回 null，
 * 由 {@link AppIconPlate} 在浅色圆角板上画通用应用轮廓（不用本应用图标顶替——
 * 那是深色图标，贴在深色界面上同样看不见）。因此换图标、换主题、系统升级都不需要清缓存。
 *
 * <p><b>口径</b>（{@code docs/ARCHITECTURE.md} §2.2.1 的表格，逐行对应）：
 * <table>
 *   <tr><td>应用已安装且有图标</td><td>{@link Slot#icon()} 是该应用自己的图标</td></tr>
 *   <tr><td>应用已安装但无图标</td><td>{@code icon() == null}，界面回落占位</td></tr>
 *   <tr><td>应用已卸载</td><td>{@link Slot#installed()} 为 false，槽位置灰</td></tr>
 *   <tr><td>取图标抛异常</td><td>{@code icon() == null}、仍算已安装，不崩</td></tr>
 * </table>
 *
 * <p><b>不需要任何新权限</b>：{@code getApplicationInfo} / {@code loadIcon} 都是公开 API，
 * API 1 起就有，不碰 {@code QUERY_ALL_PACKAGES}。
 *
 * <p><b>可单测</b>：{@link Source} 是取图标的最小依赖面，生产实现包 {@code PackageManager}，
 * 单测喂桩即可覆盖「null / 抛异常 → 占位」两条回落路径，不必上真机。
 */
public final class AppIcons {

    private AppIcons() {
    }

    /**
     * 取图标的最小依赖面。
     *
     * <p>生产实现查 {@code PackageManager}；单测直接喂桩，JVM 上不碰真机。
     */
    public interface Source {

        /**
         * @param packageName 目标包名，调用方保证非空白
         * @return 该应用的图标；应用已安装但没有图标时返回 null
         * @throws PackageManager.NameNotFoundException 应用未安装
         * @throws Exception                            其它平台异常（ROM 裁剪、权限、包管理器异常）
         */
        Drawable load(String packageName) throws Exception;
    }

    /** 一个槽位要渲染的全部信息：图标（可能为 null）+ 是否已安装。 */
    public static final class Slot {

        private final Drawable icon;
        private final boolean installed;

        Slot(Drawable icon, boolean installed) {
            this.icon = icon;
            this.installed = installed;
        }

        /** 未安装：置灰 + 占位图标。 */
        static Slot missing() {
            return new Slot(null, false);
        }

        /** 应用自己的图标；已安装但无图标 / 取图标失败时为 null（界面回落占位）。 */
        public Drawable icon() {
            return icon;
        }

        /** 应用是否还装着；false 时槽位置灰、点击提示「应用未安装」。 */
        public boolean installed() {
            return installed;
        }
    }

    /**
     * 生产入口：查一次包管理器，异常全部在内部收口。
     *
     * @param context     任意 Context，为 null 时按未安装返回
     * @param packageName 目标包名，空白时按未安装返回
     * @return 永不为 null
     */
    public static Slot resolve(Context context, String packageName) {
        return resolve(sourceOf(context), packageName);
    }

    /**
     * 纯逻辑：把「可能 null / 可能抛」的取图标动作收成 {@link Slot}。
     *
     * @param source      取图标实现，可为 null（视为不可用）
     * @param packageName 目标包名
     * @return 永不为 null
     */
    static Slot resolve(Source source, String packageName) {
        if (source == null || isBlank(packageName)) {
            return Slot.missing();
        }
        Drawable icon;
        try {
            icon = source.load(packageName);
        } catch (PackageManager.NameNotFoundException e) {
            return Slot.missing();              // 明确未安装：槽位置灰
        } catch (Exception e) {
            // 其它异常（ROM 裁剪 / 权限 / 包管理器异常）：图标拿不到，但应用是否装着不该被误判
            return new Slot(null, true);
        }
        return new Slot(icon, true);
    }

    /** 生产取图标实现；Context 或包管理器不可用时返回 null（{@link #resolve} 会按未安装收口）。 */
    static Source sourceOf(final Context context) {
        if (context == null) {
            return null;
        }
        final PackageManager pm;
        try {
            pm = context.getPackageManager();
        } catch (RuntimeException e) {
            return null;
        }
        if (pm == null) {
            return null;
        }
        return new Source() {
            @Override
            public Drawable load(String packageName) throws Exception {
                ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
                return info != null ? info.loadIcon(pm) : null;
            }
        };
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
