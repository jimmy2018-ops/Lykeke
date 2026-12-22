package com.lykeke.launcher.domain;

/**
 * 关于页契约（P2-3）。
 *
 * <p>本契约照 {@code docs/ARCHITECTURE.md} §2.12 逐字实现：关于页只回答
 * 「本机版本是多少」与「用了哪些开源组件、各自什么许可证」，
 * 不做检查更新、不做使用统计、不做评分反馈外链。
 *
 * <p>唯一实现是 {@link AboutInfo}；清单只在那一处的静态表里维护，
 * 界面只负责渲染，不内联任何许可证名。
 */
public interface IAboutInfo {

    /** 应用版本名（如 "0.1.0"），读不到时返回空串。 */
    String versionName();

    /** 应用版本号（versionCode），读不到时返回 -1。 */
    int versionCode();

    /**
     * 开源许可清单（顺序即展示顺序）。
     *
     * <p>清单由 {@link #BUILT_IN} 一处维护，界面只负责渲染，不内联任何许可证名。
     *
     * @return 不可变清单，永不返回 null
     */
    java.util.List<LicenseEntry> licenses();

    /** 一条许可记录：组件名 + 许可证标识 + 可选主页。 */
    final class LicenseEntry {
        /** 组件名，如 "OkHttp"。 */
        public final String name;
        /** 许可证标识，如 "Apache-2.0" / "MIT" / "EPL-1.0"。 */
        public final String license;
        /** 主页或仓库地址；空串表示没有。 */
        public final String url;
        /** 该项目在仓库内的许可证全文路径；空串表示只有标识没有全文。 */
        public final String licenseAsset;

        /**
         * @param name         组件名
         * @param license      许可证标识
         * @param url          主页或仓库地址，null 当空串
         * @param licenseAsset 仓库内许可证全文路径（相对 {@code app/src/main/assets/}），
         *                     null 当空串
         */
        public LicenseEntry(String name, String license, String url, String licenseAsset) {
            this.name = normalize(name);
            this.license = normalize(license);
            this.url = normalize(url);
            this.licenseAsset = normalize(licenseAsset);
        }

        /** 是否有可看的许可证全文。 */
        public boolean hasFullText() {
            return !licenseAsset.isEmpty();
        }

        private static String normalize(String value) {
            return value == null ? "" : value.trim();
        }
    }
}
