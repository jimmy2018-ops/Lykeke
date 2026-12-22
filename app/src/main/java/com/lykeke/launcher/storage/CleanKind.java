package com.lykeke.launcher.storage;

import com.lykeke.launcher.R;

/**
 * 可清理对象的种类（storage 层，纯逻辑）。
 *
 * <p>只有五类，刻意不贪多：每多一类就多一段「什么算这类」的判定与一处误删风险。
 * 这五类都是<b>本应用自己的地盘</b>——应用缓存、缩略图、日志、空目录、大文件，
 * 不碰别的应用的数据目录（没权限，也不该做），不碰系统分区。
 */
public enum CleanKind {

    /** 应用缓存：本应用 {@code cacheDir} 下的临时文件。 */
    APP_CACHE(R.string.clean_kind_app_cache),

    /** 缩略图缓存：封面 / 图片解码留下的缓存图。 */
    THUMBNAIL(R.string.clean_kind_thumbnail),

    /** 日志：本应用自己落的 {@code log.txt} 一族。 */
    LOG(R.string.clean_kind_log),

    /** 空目录：扫完一层什么都没剩的目录。 */
    EMPTY_DIR(R.string.clean_kind_empty_dir),

    /** 大文件：超过阈值、由用户决定要不要留的文件。 */
    LARGE_FILE(R.string.clean_kind_large_file);

    private final int labelRes;

    CleanKind(int labelRes) {
        this.labelRes = labelRes;
    }

    /** 界面上给车主看的种类名。 */
    public int labelRes() {
        return labelRes;
    }
}
