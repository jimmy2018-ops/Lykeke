package com.lykeke.launcher.domain;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 「恢复出厂设置」的重置清单（domain 层，纯常量 + 纯判定）。
 *
 * <p><b>为什么要有这一份清单</b>：这一页要动的是整车机的用户配置。若把「删哪些键」
 * 散在跑批代码里，加一个新功能时没人会想起这里，于是出现两种事故——
 * 要么新功能的键永远不被重置（用户点了恢复出厂，版式回来了而那个开关没回来），
 * 要么有人图省事直接 {@code clear()}（云盘地址与密码一起没了，重填成本极高）。
 * 所以清单只有这一处，逐键写死；执行侧只认 {@link #resets(String)}。
 *
 * <p><b>明确不重置的两类</b>（见 {@link #protectedKeys()}）：
 * <ol>
 *   <li><b>云盘凭据</b>（{@code cloud_*}）：用户敏感数据，重填要先找回地址、账号、密码；</li>
 *   <li><b>音乐库索引缓存</b>（{@code LocalLibrary} 的曲目表与其落盘目录）：那是「扫出来的结果」，
 *       不是「用户设的配置」，删了下次扫盘还要重扫一遍整卷。</li>
 * </ol>
 * 另外三类是工程内部的记账，同样不算用户配置：安全模式计数（{@code safety_*}，
 * 重置它等于给崩溃循环开后门）、保活中断标记（{@code keepalive_*}）、
 * 更新检查回执（{@code update.*}，重置后会立刻再弹一次升级提示）与安装标识
 * （{@code diagnostic_install_id}，那是本机身份不是偏好）。
 *
 * <p><b>零 android 依赖</b>：只 import {@code R}（组标题是资源 id）与 {@code java.util}，
 * 不碰 {@code Context} / {@code SharedPreferences}，可在 JVM 单测里逐键断言。
 * 真正落盘在 {@code data/FactoryResetRunner}。
 */
public final class FactoryResetPlan {

    /** 执行期标记键：写下它之后才开始删，删完再清掉（断电重进据此判「上次没做完」）。 */
    public static final String MARKER_KEY = "factory_reset_marker";

    /**
     * 按前缀重置的键族：条数随用户操作增长（每配一个按键就多一个键），
     * 写死枚举不完，只能按前缀全量删。
     */
    private static final String[] PREFIXES = {
            "designer_tiles_",          // 设计器：磁贴显隐 / 顺序 / 尺寸主串（按模式一份）
            "designer_rows_",           // 设计器：起始行
            "designer_col_",            // 设计器：起始格
            "designer_span_",           // 设计器：格数
            "designer_style_",          // 设计器：文字样式
            "designer_align_",          // 设计器：老版对齐（末版兼容键）
            "custom_key_action_",       // 方控：键码 → 动作（每个键码一个）
            "overlay_window_",          // 浮窗：每类窗口的落点（每类一份 x / y）
    };

    /** 不重置的键（整键名）。先于前缀判定生效。 */
    private static final String[] PROTECTED = {
            // 云盘凭据：用户敏感数据，重填成本高
            "cloud_webdav_url",
            "cloud_webdav_user",
            "cloud_webdav_secret",
            "cloud_webdav_root",
            "cloud_webdav_http",
            "cloud_cache_limit_mb",
            // 内部记账：安全模式 / 保活 / 更新回执 / 安装标识
            "safety_crash_streak",
            "safety_last_crash_at",
            "safety_boot_at",
            "safety_safe_mode",
            "keepalive_in_flight",
            "keepalive_restart_count",
            "keepalive_last_seen",
            "update.installed_version",
            "update.installed_at",
            "update.dismissed_version",
            "update.last_check_ms",
            "update.last_auto_check_ms",
            "diagnostic_install_id",
    };

    /** 不重置的键前缀（云盘整族与音乐库索引整族，含以后新增的项）。 */
    private static final String[] PROTECTED_PREFIXES = {
            "cloud_",                   // 云盘整族：凭据与缓存上限都不动
            "music_library_",           // 音乐库索引整族：扫出来的结果，不是用户配置
            "safety_",                  // 安全模式计数
            "update.",                  // 更新检查回执
    };

    /** 出厂登记表（分组，顺序即界面上的列举顺序）。 */
    private static final List<Group> GROUPS = createGroups();

    /** 全部整键名（去重、只读）；不含前缀族里的键。 */
    private static final Set<String> EXACT = exactSet();

    private FactoryResetPlan() {
    }

    /**
     * 重置清单的一组。
     *
     * <p>分组不是为了执行（执行侧只认一份扁平清单），是为了<b>确认文案要逐项列清</b>：
     * 用户点「恢复出厂」之前必须看得见「版式 / 壁纸 / 任务计划 / 快捷键映射……」各自会怎样。
     */
    public static final class Group {

        /** 稳定标识（单测与日志用，不落盘）。 */
        public final String id;

        /** 组标题（界面上那一行）。 */
        public final int titleRes;

        private final String[] keys;
        private final String[] prefixes;

        Group(String id, int titleRes, String[] keys, String[] prefixes) {
            this.id = id;
            this.titleRes = titleRes;
            this.keys = keys;
            this.prefixes = prefixes;
        }

        /** 本组的整键名（只读副本）。 */
        public List<String> keys() {
            List<String> out = new ArrayList<String>(keys.length);
            Collections.addAll(out, keys);
            return out;
        }

        /** 本组的前缀族（只读副本）。 */
        public List<String> prefixes() {
            List<String> out = new ArrayList<String>(prefixes.length);
            Collections.addAll(out, prefixes);
            return out;
        }
    }

    /** 全部组，顺序即文案顺序；返回不可修改视图。 */
    public static List<Group> groups() {
        return GROUPS;
    }

    /** 全部整键名（升序去重），供单测逐键核对与诊断页展示。 */
    public static List<String> exactKeys() {
        List<String> out = new ArrayList<String>();
        for (Group group : GROUPS) {
            out.addAll(group.keys());
        }
        Collections.sort(out);
        return out;
    }

    /** 全部前缀族。 */
    public static List<String> prefixes() {
        List<String> out = new ArrayList<String>();
        Collections.addAll(out, PREFIXES);
        return out;
    }

    /** 不重置的整键名（含云盘凭据与音乐库索引）。 */
    public static List<String> protectedKeys() {
        List<String> out = new ArrayList<String>();
        Collections.addAll(out, PROTECTED);
        return out;
    }

    /** 不重置的键前缀。 */
    public static List<String> protectedPrefixes() {
        List<String> out = new ArrayList<String>();
        Collections.addAll(out, PROTECTED_PREFIXES);
        return out;
    }

    /**
     * 这个键属不属于重置范围——<b>执行侧唯一的判定入口</b>。
     *
     * <p>判定顺序：先看不重置清单（整键 + 前缀），命中即 false；再看重置清单
     * （整键 + 前缀）。都不命中也是 false——清单之外的东西一个都不许动。
     *
     * @param key 已落盘的键名；null 或空白返回 false
     * @return true 表示这个键会被恢复出厂重置
     */
    public static boolean resets(String key) {
        if (key == null || key.trim().isEmpty()) {
            return false;
        }
        return !isProtected(key) && isListed(key);
    }

    /** 在不重置清单里（含前缀族）。保护判定先做，保证「保护优先于一切规则」。 */
    private static boolean isProtected(String key) {
        for (String exact : PROTECTED) {
            if (exact.equals(key)) {
                return true;
            }
        }
        for (String prefix : PROTECTED_PREFIXES) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 在重置清单里（整键集合或任一前缀族）。 */
    private static boolean isListed(String key) {
        if (EXACT.contains(key)) {
            return true;
        }
        for (String prefix : PREFIXES) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 扁平化整键名成集合，避免每次判定都线性扫组。 */
    private static Set<String> exactSet() {
        Set<String> set = new HashSet<String>();
        for (Group group : GROUPS) {
            set.addAll(group.keys());
        }
        return Collections.unmodifiableSet(set);
    }

    /**
     * 出厂登记表：八组，顺序即确认文案的列举顺序。
     *
     * <p>拆成三段只为守住单函数 50 行门槛，三段首尾相接、拼出来的顺序与一次写完逐项一致。
     */
    private static List<Group> createGroups() {
        List<Group> list = new ArrayList<Group>();
        addLayout(list);
        addCabin(list);
        addIdentity(list);
        return Collections.unmodifiableList(list);
    }

    /** 前段：桌面版式（设计器）、底栏与 Dock、快捷方式与小部件。 */
    private static void addLayout(List<Group> list) {
        list.add(new Group("designer", R.string.factory_reset_group_designer,
                new String[]{"designer_tiles", "designer_palette_index"},
                new String[]{"designer_tiles_", "designer_rows_", "designer_col_",
                        "designer_span_", "designer_style_", "designer_align_"}));
        list.add(new Group("dock", R.string.factory_reset_group_dock,
                new String[]{"dock_app_slots", "nav_bar_slots", "nav_bar_height_tier",
                        "launcher_dock_apps", "dock_hide_enabled", "dock_hide_packages",
                        "dock_overlay_enabled", "dock_overlay_style",
                        "dock_overlay_auto_collapse_ms"},
                new String[0]));
        list.add(new Group("shortcuts", R.string.factory_reset_group_shortcuts,
                new String[]{"desktop_shortcuts", "appwidget_host_id", "appwidget_bindings",
                        "float_window_x", "float_window_y"},
                new String[]{"overlay_window_"}));
    }

    /** 中段：壁纸与主题、任务计划、快捷键映射。 */
    private static void addCabin(List<Group> list) {
        list.add(new Group("look", R.string.factory_reset_group_look,
                new String[]{"wallpaper_kind", "wallpaper_index", "wallpaper_video_path",
                        "wallpaper_custom_path", "wallpaper_dim_enabled", "wallpaper_dim_alpha",
                        "theme_palette_index", "blur_enabled", "lyric_stage_compact",
                        "float_ball_appearance", "advanced_color_enabled",
                        "advanced_color_value", "advanced_color_original"},
                new String[0]));
        list.add(new Group("tasks", R.string.factory_reset_group_tasks,
                new String[]{"scheduled_tasks", "scheduled_task_triggers"}, new String[0]));
        list.add(new Group("keys", R.string.factory_reset_group_keys,
                new String[]{"custom_key_global_enabled", "custom_key_immediate_single",
                        "steering_force_stop_enabled", "steering_force_stop_packages"},
                new String[]{"custom_key_action_"}));
    }

    /** 尾段：各业务页开关与启动偏好、别名与最近任务。 */
    private static void addIdentity(List<Group> list) {
        list.add(new Group("pages", R.string.factory_reset_group_pages,
                new String[]{"camera360_auto_trigger_enabled", "camera360_open_on_d",
                        "camera360_close_on_np", "camera360_open_on_radar",
                        "camera360_trigger_delay_ms", "camera360_open_on_turn_signal",
                        "hvac_blowing_mode", "hvac_park_exit_policy", "drive_mode_enabled",
                        "warn_speed_limit_kmh", "warn_door_enabled", "warn_battery_limit_percent",
                        "tire_obd_address", "tire_thresholds", "tire_unit",
                        "hud_spp_address", "hud_ble_address", "hud_brightness",
                        "hud_speed_adjust", "hud_extended", "hud_auto_connect",
                        "float_ball_enabled", "float_ball_smart_hide", "float_ball_anchor",
                        "pet_enabled", "keepalive_enabled", "lan_transfer_enabled",
                        "lan_transfer_port", "car_model_tier", "screen_brightness_percent"},
                new String[0]));
        list.add(new Group("startup", R.string.factory_reset_group_startup,
                new String[]{"launcher_mode", "default_launcher_mode", "first_run_guide_seen",
                        "embed_target_pkg", "app_aliases", "recent_apps"},
                new String[0]));
    }
}
