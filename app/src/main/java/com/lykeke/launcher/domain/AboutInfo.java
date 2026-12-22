package com.lykeke.launcher.domain;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.util.Log;

import com.lykeke.launcher.update.UpdateChecker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 关于页数据（业务领域层，P2-3）。
 *
 * <p>只回答两件事：本机版本是多少、用了哪些开源组件。
 * <b>不做</b>检查更新（在 {@code UpdatePageView}）、不做使用统计、不做评分反馈外链，
 * 也不发任何网络请求、不读设备标识。
 *
 * <p><b>许可清单的唯一真相</b>就是这里的 {@link #BUILT_IN}：界面只渲染它，
 * 不内联任何许可证名；README 的第三方表格与 {@code third_party/} 的全文必须与之一致。
 * 新增依赖时只改这一处，再把许可证全文补进 {@code third_party/} 与
 * {@code app/src/main/assets/licenses/}（两份必须逐字节一致）。
 *
 * <p><b>清单范围</b>：只收「有许可证的代码组件」。README 表里的 Open-Meteo、
 * Nominatim、BigDataCloud、高德广播协议、GitHub Releases API 是公开服务与协议，
 * 不是随包分发的组件，也没有许可证标识与全文，因此不进本清单——
 * 它们的登记口径在已存档的接口实读记录第 2 节，关于页底部只给一句指引。
 *
 * <p><b>版本号不硬编码</b>：版本名复用 {@link UpdateChecker#currentVersionName(Context)}，
 * 版本号读 {@link android.content.pm.PackageManager}；硬编码必然与
 * {@code app/build.gradle} 漂移。两者读不到时分别回落空串与 -1，界面据此显示「读不到」。
 */
public final class AboutInfo implements IAboutInfo {

    private static final String TAG = "LykekeAbout";

    /** 许可证全文在 assets 里的目录；与 {@code app/src/main/assets/licenses/} 一一对应。 */
    public static final String LICENSE_DIR = "licenses/";

    /**
     * 内置许可清单（唯一真相来源，顺序即展示顺序）。
     *
     * <p>组件名带上版本号：{@link LicenseEntry} 没有单独的版本字段，
     * 而「哪个版本的许可证」对使用者是有用信息，故与 README 表格同写法。
     */
    public static final List<LicenseEntry> BUILT_IN = createLicenses();

    private static volatile AboutInfo instance;

    private final String versionName;
    private final int versionCode;

    /**
     * @param versionName 版本名；null 当空串
     * @param versionCode 版本号；小于 1 视作读不到，记为 -1
     */
    public AboutInfo(String versionName, int versionCode) {
        this.versionName = versionName == null ? "" : versionName.trim();
        this.versionCode = versionCode < 1 ? -1 : versionCode;
    }

    /**
     * 进程级实例：版本信息在进程存活期内不会变（升级会重启进程），读一次即可。
     *
     * @param context 任意 Context，只用来读本机包信息
     */
    public static AboutInfo getInstance(Context context) {
        AboutInfo cached = instance;
        if (cached != null) {
            return cached;
        }
        synchronized (AboutInfo.class) {
            if (instance == null) {
                instance = from(new PackageVersionSource(context));
            }
            return instance;
        }
    }

    /**
     * 单测入口：注入版本信息桩，不碰 PackageManager。
     *
     * @param source 版本信息取材口；null 视作两项都读不到
     */
    public static AboutInfo from(VersionSource source) {
        if (source == null) {
            return new AboutInfo("", -1);
        }
        return new AboutInfo(source.versionName(), source.versionCode());
    }

    @Override
    public String versionName() {
        return versionName;
    }

    @Override
    public int versionCode() {
        return versionCode;
    }

    @Override
    public List<LicenseEntry> licenses() {
        return BUILT_IN;
    }

    // ---------------- 清单（唯一真相） ----------------

    private static List<LicenseEntry> createLicenses() {
        List<LicenseEntry> entries = new ArrayList<LicenseEntry>();
        entries.add(apache("OkHttp 3.12.13", "https://github.com/square/okhttp"));
        entries.add(apache("Gson 2.10.1", "https://github.com/google/gson"));
        entries.add(apache("AndroidX Core 1.12.0 / AppCompat 1.6.1",
                "https://android.googlesource.com/platform/frameworks/support"));
        entries.add(apache("AndroidX MultiDex 2.0.1",
                "https://android.googlesource.com/platform/frameworks/support"));
        // JUnit 只在 testImplementation，不随 APK 分发；开源项目的许可说明照通行做法
        // 覆盖开发期依赖，故仍然列出
        entries.add(new LicenseEntry("JUnit 4.13.2", "EPL-1.0",
                "https://github.com/junit-team/junit4", LICENSE_DIR + "LICENSE-EPL-1.0.txt"));
        entries.add(new LicenseEntry("CarHelper", "MIT",
                "https://github.com/jessehoo89/carhelper", LICENSE_DIR + "LICENSE-carhelper.txt"));
        return Collections.unmodifiableList(entries);
    }

    /** Apache-2.0 组件共用一份官方全文，路径只写一处。 */
    private static LicenseEntry apache(String name, String url) {
        return new LicenseEntry(name, "Apache-2.0", url,
                LICENSE_DIR + "LICENSE-Apache-2.0.txt");
    }

    // ---------------- 版本读取 ----------------

    /**
     * 版本信息取材口：生产走 {@link android.content.pm.PackageManager}，单测注入桩。
     *
     * <p>抽这一层是为了让「读不到时回落空串 / -1」这条规则能被单测钉住，
     * 不必在 JVM 上伪造一个 PackageManager。
     */
    public interface VersionSource {
        /** @return 版本名；读不到返回空串或 null */
        String versionName();

        /** @return 版本号；读不到返回 -1 */
        int versionCode();
    }

    /** 生产实现：版本名复用 {@link UpdateChecker}，版本号读本机包信息。 */
    private static final class PackageVersionSource implements VersionSource {

        private final Context context;

        PackageVersionSource(Context context) {
            this.context = context;
        }

        @Override
        public String versionName() {
            return UpdateChecker.currentVersionName(context);
        }

        @Override
        public int versionCode() {
            return readVersionCode(context);
        }
    }

    /**
     * 读本机版本号。
     *
     * <p>{@code versionCode} 在 API 28 起标了废弃（推荐 {@code getLongVersionCode}），
     * 但后者要 API 28+，而本工程要跑到 API 19：两套分支不值得，统一读 int 字段。
     * 任何异常都收敛成 -1，由界面显示「读不到」，不让关于页因为读版本崩掉。
     */
    private static int readVersionCode(Context context) {
        if (context == null) {
            return -1;
        }
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info == null ? -1 : info.versionCode;
        } catch (Exception e) {
            Log.w(TAG, "读取本机版本号失败: " + e.getClass().getSimpleName());
            return -1;
        }
    }
}
