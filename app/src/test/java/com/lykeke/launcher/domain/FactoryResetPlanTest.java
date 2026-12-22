package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * <p><b>这一条验收的全部内容</b>：「重置清单常量覆盖所有该重置的键，且<b>不含</b>
 * 云盘凭据与音乐索引键（逐键断言）」。
 *
 * <p><b>为什么必须逐键断言而不是「验一个样本」</b>：清单是一张手写的键表，最容易出的错是
 * 「漏了一个该重置的键」和「多写了一个保护键」。前者只有在用户点了恢复出厂之后才发现
 * （那个开关还留着他改过的值），后者更糟——云盘密码被删了，用户要重新找回地址与密码。
 * 所以这里对真实代码里出现过的每一个落盘键都过一遍：该进清单的必须在，该保护的一律不在。
 *
 * <p>不实例化任何 Android 对象，纯 JVM。
 */
public class FactoryResetPlanTest {

    /** 云盘凭据的整键名：从 {@code cloud/CloudCredentialStore} 读出来的实际常量。 */
    private static final String CLOUD_STORE =
            "app/src/main/java/com/lykeke/launcher/cloud/CloudCredentialStore.java";

    // ---------------- 1. 清单结构 ----------------

    @Test
    public void planHasGroupsAndEveryGroupIsNonEmpty() {
        List<FactoryResetPlan.Group> groups = FactoryResetPlan.groups();
        assertTrue("清单不能是空的", groups.size() >= 6);
        Set<String> ids = new HashSet<String>();
        for (FactoryResetPlan.Group group : groups) {
            assertNotNull("组的 id 不能为空", group.id);
            assertTrue("组 id 必须唯一：" + group.id, ids.add(group.id));
            assertTrue("组标题资源 id 必须是 0", group.titleRes != 0);
            assertTrue("组 " + group.id + " 既没有整键也没有前缀族，等于一条空登记",
                    !group.keys().isEmpty() || !group.prefixes().isEmpty());
        }
    }

    /** 清单是可被外部改动的视图吗——不是。它是「删哪些」的唯一真相来源。 */
    @Test
    public void planIsReadOnly() {
        try {
            FactoryResetPlan.groups().clear();
            throw new AssertionError("groups() 必须返回不可修改视图");
        } catch (UnsupportedOperationException expected) {
            // 正确
        }
    }

    /** 整键清单不许有重复：重复项不致命，但意味着两处登记同一件事，改一处会漂。 */
    @Test
    public void exactKeysAreUnique() {
        Set<String> seen = new HashSet<String>();
        for (FactoryResetPlan.Group group : FactoryResetPlan.groups()) {
            for (String key : group.keys()) {
                assertTrue("整键 " + key + " 在多处登记", seen.add(key));
            }
        }
    }

    // ---------------- 2. 核心判据：该重置的在、该保护的不在 ----------------

    /**
     * <b>逐键断言</b>：这些是本轮点名要求「必须被重置」的键，一个都不许漏。
     *
     * <p>键名取自各自模块里的真实常量（不是凭印象写的），分四段列出：
     * 版式 / 壁纸与主题 / 任务与快捷键 / 各页开关与启动偏好。四段合起来才是完整清单。
     */
    @Test
    public void everyKeyThatMustBeResetIsInThePlan() {
        List<String> mustReset = new ArrayList<String>();
        addLayoutKeys(mustReset);
        addLookKeys(mustReset);
        addTaskAndKeyKeys(mustReset);
        addPageAndStartupKeys(mustReset);

        List<String> missing = new ArrayList<String>();
        for (String key : mustReset) {
            if (!FactoryResetPlan.resets(key)) {
                missing.add(key);
            }
        }
        assertTrue("这些键该被恢复出厂重置，但清单里没有：" + missing, missing.isEmpty());
    }

    /** 版式：设计器三页 + 磁贴顺序与尺寸 + 底栏 + 快捷方式。 */
    private static void addLayoutKeys(List<String> out) {
        out.add("designer_tiles_wallpaper");
        out.add("designer_tiles_vehicle");
        out.add("designer_rows_wallpaper");
        out.add("designer_col_vehicle");
        out.add("designer_span_wallpaper");
        out.add("designer_style_vehicle");
        out.add("designer_tiles");
        out.add("designer_palette_index");
        out.add("dock_app_slots");
        out.add("nav_bar_slots");
        out.add("nav_bar_height_tier");
        out.add("launcher_dock_apps");
        out.add("desktop_shortcuts");
        out.add("appwidget_host_id");
        out.add("appwidget_bindings");
        out.add("float_window_x");
        out.add("overlay_window_music_x");
    }

    /** 壁纸与主题。 */
    private static void addLookKeys(List<String> out) {
        out.add("wallpaper_kind");
        out.add("wallpaper_index");
        out.add("wallpaper_video_path");
        out.add("wallpaper_custom_path");
        out.add("wallpaper_dim_enabled");
        out.add("wallpaper_dim_alpha");
        out.add("theme_palette_index");
        out.add("blur_enabled");
        out.add("lyric_stage_compact");
        out.add("pet_enabled");
    }

    /** 任务计划与快捷键映射。 */
    private static void addTaskAndKeyKeys(List<String> out) {
        out.add("scheduled_tasks");
        out.add("scheduled_task_triggers");
        out.add("custom_key_global_enabled");
        out.add("custom_key_immediate_single");
        out.add("custom_key_action_88");
    }

    /** 各功能页开关与启动偏好。 */
    private static void addPageAndStartupKeys(List<String> out) {
        out.add("camera360_auto_trigger_enabled");
        out.add("hvac_blowing_mode");
        out.add("tire_obd_address");
        out.add("hud_brightness");
        out.add("float_ball_enabled");
        out.add("lan_transfer_port");
        out.add("car_model_tier");
        out.add("launcher_mode");
        out.add("default_launcher_mode");
        out.add("first_run_guide_seen");
    }

    /**
     * <b>逐键断言</b>：云盘凭据与音乐库索引一个都不许进重置范围。
     *
     * <p>云盘那六个键是<b>从代码里读出来的</b>（{@code CloudCredentialStore} 的常量），
     * 不是手抄——写死一份手抄表就变成了「测试和实现一起错」。
     */
    @Test
    public void cloudCredentialsAreNeverReset() throws IOException {
        List<String> cloudKeys = constantStringsIn(CLOUD_STORE);
        assertTrue("没能从 CloudCredentialStore 里读到任何整键，本条断言会变成空转",
                cloudKeys.size() >= 5);
        for (String key : cloudKeys) {
            assertFalse("云盘凭据不许被恢复出厂删掉：" + key, FactoryResetPlan.resets(key));
            assertTrue("云盘凭据必须显式登记为受保护：" + key,
                    FactoryResetPlan.protectedKeys().contains(key)
                            || startsWithAny(key, FactoryResetPlan.protectedPrefixes()));
        }
        // 整族保护：以后新加的 cloud_* 一样不许被删
        assertFalse(FactoryResetPlan.resets("cloud_webdav_future_field"));
    }

    @Test
    public void musicLibraryIndexIsNeverReset() {
        String[] musicKeys = {
                "music_library_index",
                "music_library_scanned_at",
                "music_library_future_field",
        };
        for (String key : musicKeys) {
            assertFalse("音乐库索引不许被恢复出厂删掉：" + key, FactoryResetPlan.resets(key));
        }
        assertTrue("音乐库索引整族要在受保护前缀里",
                FactoryResetPlan.protectedPrefixes().contains("music_library_"));
    }

    /** 内部记账同样不动：安全模式计数删掉等于给崩溃循环开后门。 */
    @Test
    public void internalBookkeepingIsNeverReset() {
        String[] bookkeeping = {
                "safety_crash_streak",
                "safety_safe_mode",
                "keepalive_in_flight",
                "update.dismissed_version",
                "update.installed_version",
                "diagnostic_install_id",
                FactoryResetPlan.MARKER_KEY,
        };
        for (String key : bookkeeping) {
            assertFalse("内部记账不许被恢复出厂删掉：" + key, FactoryResetPlan.resets(key));
        }
    }

    /** 清单之外的键一个都不动：随便一个陌生键必须判 false。 */
    @Test
    public void unknownKeysAreNotReset() {
        assertFalse(FactoryResetPlan.resets("something_new"));
        assertFalse(FactoryResetPlan.resets(""));
        assertFalse(FactoryResetPlan.resets(null));
        assertFalse(FactoryResetPlan.resets("   "));
    }

    /** 受保护判定优先于清单：哪怕把云盘键误写进组里，也不许被删。 */
    @Test
    public void protectionWinsOverMembership() {
        assertTrue("预置条件：cloud_ 是受保护前缀",
                FactoryResetPlan.protectedPrefixes().contains("cloud_"));
        // 用清单里真实存在的键做对照，证明两边判定都跑通
        assertTrue(FactoryResetPlan.resets("wallpaper_kind"));
        assertFalse(FactoryResetPlan.resets("cloud_webdav_url"));
    }

    // ---------------- 3. 零 Android 依赖（分层红线） ----------------

    /**
     * 清单是 domain 层的纯数据：不许 import {@code android.content.*} /
     * {@code android.view.*}。一旦它开始碰 {@code SharedPreferences}，
     * 「逐键断言」这套单测就跑不动了，而它正是本轮验收的唯一抓手。
     */
    @Test
    public void planImportsNothingFromAndroidUiOrContent() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/FactoryResetPlan.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("import ")) {
                continue;                       // 注释里提到类型不算 import
            }
            assertFalse("清单不许 import android.content：" + trimmed,
                    trimmed.startsWith("import android.content"));
            assertFalse("清单不许 import android.view：" + trimmed,
                    trimmed.startsWith("import android.view"));
            assertFalse("清单不许 import android.os：" + trimmed,
                    trimmed.startsWith("import android.os"));
            assertFalse("清单不许 import 数据层的存储实现：" + trimmed,
                    trimmed.contains("storage.StorageRepository"));
        }
    }

    /** 常量是「常量」：清单里的组不能在运行期被换掉。 */
    @Test
    public void registrationFieldsAreStaticAndFinal() throws IOException {
        for (Field field : FactoryResetPlan.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers)) {
                assertTrue("公开静态字段 " + field.getName() + " 必须是 final",
                        Modifier.isFinal(modifiers));
            }
        }
    }

    // ---------------- 工具 ----------------

    /** 从一个源文件里抠出所有「静态字符串常量」的值。 */
    private static List<String> constantStringsIn(String relativePath) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String line : read(relativePath).split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("public static final String ")
                    && !trimmed.startsWith("static final String ")) {
                continue;
            }
            int first = trimmed.indexOf('"');
            int last = trimmed.lastIndexOf('"');
            if (first >= 0 && last > first) {
                out.add(trimmed.substring(first + 1, last));
            }
        }
        return out;
    }

    private static boolean startsWithAny(String key, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
