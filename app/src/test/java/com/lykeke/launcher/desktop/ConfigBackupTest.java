package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 *
 * <p><b>为什么必须单测</b>：这三条正是「导出来能不能导回去」「旧备份会不会把新版配置写坏」
 * 「两份配置到底是不是同一份」三个用户可见后果，而它们全在纯逻辑层，
 * 不需要 Android 就能逐条钉死。
 *
 * <p><b>不测的部分</b>：文件读写（{@link ConfigBackupFiles}）要真实 {@code filesDir}，
 * 属 Robolectric 范畴，本工程不引。IO 那一段的正确性由「写穿 + 失败删半截文件」
 * 的代码路径与实机验收覆盖。
 */
public class ConfigBackupTest {

    private static Map<String, String> sample() {
        Map<String, String> values = new LinkedHashMap<String, String>();
        values.put("desktop_tile_columns", "2");
        values.put("wallpaper_kind", "static");
        values.put("wallpaper_index", "3");
        values.put("nav_bar_height_tier", "1");
        values.put("daynight_day_hour", "6");
        return values;
    }

    // ---------------- 往返 ----------------

    @Test
    public void serializeThenParseRoundTripsEveryValue() {
        Map<String, String> before = sample();
        String json = ConfigBackup.serialize(before);

        ConfigBackup.Result parsed = ConfigBackup.parse(json);

        assertTrue("同一份数据必须能原样读回来", parsed.ok());
        assertEquals(before, parsed.settings());
    }

    @Test
    public void roundTripSurvivesSpecialCharacters() {
        Map<String, String> before = new TreeMap<String, String>();
        before.put("desktop_shortcuts", "[\"com.a\",\"com.b\"]");
        before.put("tire_obd_address", "00:11:22:33:44:55");
        before.put("wallpaper_custom_path", "/sdcard/壁纸 1.jpg");

        ConfigBackup.Result parsed = ConfigBackup.parse(ConfigBackup.serialize(before));

        assertTrue(parsed.ok());
        assertEquals("引号、冒号、空格、中文都要一字不差", before, parsed.settings());
    }

    @Test
    public void emptyMapStillProducesAParsableFile() {
        ConfigBackup.Result parsed = ConfigBackup.parse(
                ConfigBackup.serialize(new TreeMap<String, String>()));
        assertTrue("零项也是一份合法文件（只是没东西可导）", parsed.ok());
        assertTrue(parsed.settings().isEmpty());
    }

    // ---------------- 版本 ----------------

    @Test
    public void versionMismatchFailsInsteadOfOverwriting() {
        String json = ConfigBackup.serialize(sample());
        String bumped = json.replace("\"version\":" + ConfigBackup.FORMAT_VERSION,
                "\"version\":" + (ConfigBackup.FORMAT_VERSION + 1));

        ConfigBackup.Result newer = ConfigBackup.parse(bumped);
        assertFalse("比本机新的文件不许导入", newer.ok());
        assertEquals(ConfigBackup.Reason.VERSION_TOO_NEW, newer.reason());

        String older = json.replace("\"version\":" + ConfigBackup.FORMAT_VERSION,
                "\"version\":" + (ConfigBackup.FORMAT_VERSION - 1));
        ConfigBackup.Result tooOld = ConfigBackup.parse(older);
        assertFalse("比本机旧的文件不许导入", tooOld.ok());
        assertEquals(ConfigBackup.Reason.VERSION_TOO_OLD, tooOld.reason());
    }

    /** 版本不匹配时<b>一个键都不返回</b>：调用方据此连试都不该试写入。 */
    @Test
    public void failedParseReturnsNoSettingsAtAll() {
        String json = ConfigBackup.serialize(sample())
                .replace("\"version\":" + ConfigBackup.FORMAT_VERSION, "\"version\":999");
        assertTrue("失败时不给任何键，防止半截导入", ConfigBackup.parse(json).settings().isEmpty());
    }

    @Test
    public void missingVersionIsRejected() {
        assertEquals(ConfigBackup.Reason.NOT_A_CONFIG_FILE,
                ConfigBackup.parse("{").reason());
        assertEquals(ConfigBackup.Reason.NOT_A_CONFIG_FILE,
                ConfigBackup.parse("not json at all").reason());
        assertEquals(ConfigBackup.Reason.NOT_A_CONFIG_FILE,
                ConfigBackup.parse("[1,2,3]").reason());
        assertEquals("空文件单独一档原因", ConfigBackup.Reason.EMPTY_FILE,
                ConfigBackup.parse("   ").reason());
        assertEquals("没有版本字段也不收", ConfigBackup.Reason.NO_VERSION,
                ConfigBackup.parse("{\"settings\":{}}").reason());
    }

    // ---------------- 短码 ----------------

    @Test
    public void shareCodeIsEightUppercaseHexDigits() {
        String code = ConfigBackup.shareCodeOf(sample());
        assertEquals(ConfigBackup.SHARE_CODE_LENGTH, code.length());
        assertTrue("只允许 0-9A-F：" + code, code.matches("[0-9A-F]{8}"));
    }

    @Test
    public void sameInputGivesTheSameCode() {
        assertEquals("同输入同码", ConfigBackup.shareCodeOf(sample()),
                ConfigBackup.shareCodeOf(sample()));
        assertTrue("空表也有码（空串的 SHA-256 前 8 位）",
                ConfigBackup.shareCodeOf(new TreeMap<String, String>()).length() == 8);
    }

    @Test
    public void differentValuesGiveDifferentCodes() {
        Map<String, String> changed = new TreeMap<String, String>(sample());
        changed.put("wallpaper_index", "4");
        assertFalse("改一个值码就该变", ConfigBackup.shareCodeOf(sample())
                .equals(ConfigBackup.shareCodeOf(changed)));
    }

    @Test
    public void insertionOrderDoesNotChangeTheCode() {
        Map<String, String> forward = new LinkedHashMap<String, String>();
        forward.put("wallpaper_kind", "static");
        forward.put("wallpaper_index", "3");

        Map<String, String> backward = new LinkedHashMap<String, String>();
        backward.put("wallpaper_index", "3");
        backward.put("wallpaper_kind", "static");

        assertEquals("顺序不同、内容相同 → 同一个码（否则人工核对会失真）",
                ConfigBackup.shareCodeOf(forward), ConfigBackup.shareCodeOf(backward));
    }

    /** 导出文件里写的短码必须与「从内容重算」的结果一致——否则报上来的码对不上。 */
    @Test
    public void writtenShareCodeMatchesTheRecomputedOne() {
        String json = ConfigBackup.serialize(sample());
        ConfigBackup.Result parsed = ConfigBackup.parse(json);
        String fromFile = json.substring(json.indexOf("\"shareCode\":\"")
                + "\"shareCode\":\"".length());
        fromFile = fromFile.substring(0, fromFile.indexOf('\"'));
        assertEquals(ConfigBackup.shareCodeOf(parsed.settings()), fromFile);
    }

    // ---------------- 白名单 / 脱敏 ----------------

    @Test
    public void whitelistCoversTheDesktopLayoutKeys() {
        assertTrue(ConfigBackup.isSafeKey("desktop_tile_columns"));
        assertTrue("壁纸选择", ConfigBackup.isSafeKey("wallpaper_kind"));
        assertTrue("日夜档", ConfigBackup.isSafeKey("daynight_schedule_mode"));
        assertTrue("底栏", ConfigBackup.isSafeKey("nav_bar_slots"));
    }

    @Test
    public void credentialsAreNeverExportable() {
        assertFalse("云盘整族一概不出门", ConfigBackup.isSafeKey("cloud_webdav_secret"));
        assertFalse(ConfigBackup.isSafeKey("cloud_webdav_url"));
        assertFalse("安装标识不算配置", ConfigBackup.isSafeKey("diagnostic_install_id"));
        assertFalse("音乐库索引是扫出来的结果", ConfigBackup.isSafeKey("music_library_index"));
        assertFalse("不在白名单里的也不出", ConfigBackup.isSafeKey("some_random_key"));
        assertFalse(ConfigBackup.isSafeKey(null));
        assertFalse(ConfigBackup.isSafeKey(""));
    }

    @Test
    public void serializeDropsKeysOutsideTheWhitelist() {
        Map<String, String> values = sample();
        values.put("cloud_webdav_secret", "should-not-leak");
        values.put("diagnostic_install_id", "abc123");

        String json = ConfigBackup.serialize(values);

        assertFalse("凭据不许出现在导出正文里", json.contains("should-not-leak"));
        assertFalse("安装号不许出现在导出正文里", json.contains("abc123"));
        assertTrue("白名单里的项照常导出", json.contains("desktop_tile_columns"));
    }

    @Test
    public void fileNameCarriesTheTimestampSoExportsDoNotOverwrite() {
        assertEquals("desktop-config-1000.json", ConfigBackup.fileNameOf(1000L));
        assertFalse(ConfigBackup.fileNameOf(1000L).equals(ConfigBackup.fileNameOf(2000L)));
    }

    @Test
    public void reasonCodesAreStable() {
        assertEquals(0, ConfigBackup.Reason.EMPTY_FILE.code());
        assertEquals(3, ConfigBackup.Reason.VERSION_TOO_OLD.code());
        assertEquals(4, ConfigBackup.Reason.VERSION_TOO_NEW.code());
        assertNotNull(ConfigBackup.Reason.valueOf("IO_FAILED"));
    }
}
