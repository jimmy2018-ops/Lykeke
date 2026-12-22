package com.lykeke.launcher.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * HUD 可调项单测（差距表 #85）：值域钳制、步进、落盘、回读。
 *
 * <p>落盘走内存 SharedPreferences，但写入路径仍是 {@link StorageRepository} 的
 * 同步 commit —— 「熄火即断电也不会丢配置」这条靠它保证。
 */
public class HudPrefsTest {

    private InMemorySharedPreferences prefs;
    private HudPrefsStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = new HudPrefsStore(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    // ================================================================ 默认值

    @Test
    public void defaultsAreUnchangedForExistingUsers() {
        HudPrefs p = HudPrefs.defaults();

        assertEquals(60, p.brightness());
        assertEquals("限速校正默认 0 = 不校正", 0, p.speedAdjust());
        assertFalse("扩展项默认关", p.extended());
    }

    @Test
    public void missingKeysReadAsDefaults() {
        HudPrefs p = store.load();

        assertEquals(HudPrefs.BRIGHTNESS_DEFAULT, p.brightness());
        assertEquals(HudPrefs.SPEED_ADJ_DEFAULT, p.speedAdjust());
        assertFalse(p.extended());
        assertEquals("读不能顺手写盘", 0, prefs.getCommitCount());
    }

    @Test
    public void defaultsIsASharedImmutableInstance() {
        assertSame(HudPrefs.defaults(), HudPrefs.defaults());
    }

    // ================================================================ 钳制

    @Test
    public void brightnessIsClampedToItsRange() {
        assertEquals(HudPrefs.BRIGHTNESS_MIN, HudPrefs.of(-999, 0, false).brightness());
        assertEquals(HudPrefs.BRIGHTNESS_MAX, HudPrefs.of(999, 0, false).brightness());
        assertEquals(HudPrefs.BRIGHTNESS_MIN, HudPrefs.clampBrightness(-1));
        assertEquals(HudPrefs.BRIGHTNESS_MIN, HudPrefs.clampBrightness(0));
        assertEquals(HudPrefs.BRIGHTNESS_MAX, HudPrefs.clampBrightness(101));
    }

    @Test
    public void brightnessNeverReachesZero() {
        assertEquals("0 等于关屏，不允许落进可选范围", HudPrefs.BRIGHTNESS_MIN,
                HudPrefs.of(0, 0, false).brightness());
    }

    @Test
    public void speedAdjustIsClampedToItsRange() {
        assertEquals(HudPrefs.SPEED_ADJ_MIN, HudPrefs.of(60, -999, false).speedAdjust());
        assertEquals(HudPrefs.SPEED_ADJ_MAX, HudPrefs.of(60, 999, false).speedAdjust());
        assertEquals(-10, HudPrefs.clampSpeedAdjust(-11));
        assertEquals(10, HudPrefs.clampSpeedAdjust(11));
        assertEquals(0, HudPrefs.clampSpeedAdjust(0));
    }

    @Test
    public void rangeConstantsMatchTheDoc() {
        assertEquals(10, HudPrefs.BRIGHTNESS_MIN);
        assertEquals(100, HudPrefs.BRIGHTNESS_MAX);
        assertEquals(10, HudPrefs.BRIGHTNESS_STEP);
        assertEquals(60, HudPrefs.BRIGHTNESS_DEFAULT);
        assertEquals(-10, HudPrefs.SPEED_ADJ_MIN);
        assertEquals(10, HudPrefs.SPEED_ADJ_MAX);
        assertEquals(0, HudPrefs.SPEED_ADJ_DEFAULT);
        assertEquals(1, HudPrefs.SPEED_ADJ_STEP);
    }

    // ================================================================ 步进

    @Test
    public void brightnessStepsByTen() {
        HudPrefs p = HudPrefs.of(60, 0, false);

        assertEquals(70, p.brightnessUp().brightness());
        assertEquals(50, p.brightnessDown().brightness());
    }

    @Test
    public void brightnessStopsAtBothEnds() {
        HudPrefs top = HudPrefs.of(HudPrefs.BRIGHTNESS_MAX, 0, false);
        HudPrefs bottom = HudPrefs.of(HudPrefs.BRIGHTNESS_MIN, 0, false);

        assertEquals("到顶再按不变", HudPrefs.BRIGHTNESS_MAX, top.brightnessUp().brightness());
        assertEquals("到底再按不变", HudPrefs.BRIGHTNESS_MIN, bottom.brightnessDown().brightness());
    }

    @Test
    public void repeatedStepsCannotEscapeTheRange() {
        HudPrefs p = HudPrefs.defaults();
        for (int i = 0; i < 50; i++) {
            p = p.brightnessUp();
            assertTrue(p.brightness() <= HudPrefs.BRIGHTNESS_MAX);
            p = p.speedAdjustUp();
            assertTrue(p.speedAdjust() <= HudPrefs.SPEED_ADJ_MAX);
        }
        for (int i = 0; i < 100; i++) {
            p = p.brightnessDown();
            assertTrue(p.brightness() >= HudPrefs.BRIGHTNESS_MIN);
            p = p.speedAdjustDown();
            assertTrue(p.speedAdjust() >= HudPrefs.SPEED_ADJ_MIN);
        }
    }

    @Test
    public void speedAdjustStepsByOne() {
        HudPrefs p = HudPrefs.of(60, 0, false);

        assertEquals(1, p.speedAdjustUp().speedAdjust());
        assertEquals(-1, p.speedAdjustDown().speedAdjust());
    }

    @Test
    public void toggleExtendedFlipsOnlyThatField() {
        HudPrefs p = HudPrefs.of(80, 3, false);

        assertTrue(p.toggleExtended().extended());
        assertFalse(p.toggleExtended().toggleExtended().extended());
        assertEquals("亮度不被顺手改掉", 80, p.toggleExtended().brightness());
        assertEquals(3, p.toggleExtended().speedAdjust());
    }

    // ================================================================ 展示文本

    @Test
    public void speedAdjustTextShowsTheSign() {
        assertEquals("0", HudPrefs.of(60, 0, false).speedAdjustText());
        assertEquals("+5", HudPrefs.of(60, 5, false).speedAdjustText());
        assertEquals("-5", HudPrefs.of(60, -5, false).speedAdjustText());
    }

    // ================================================================ 落盘

    @Test
    public void saveThenLoadRoundTrips() {
        HudPrefs target = HudPrefs.of(80, -3, true);

        assertTrue(store.save(target));

        assertEquals(target, store.load());
    }

    @Test
    public void saveCommitsSynchronously() {
        store.save(HudPrefs.of(70, 0, false));

        assertEquals("三项各一次同步 commit", 3, prefs.getCommitCount());
    }

    @Test
    public void saveAndVerifyDetectsAHappyPath() {
        assertTrue(store.saveAndVerify(HudPrefs.of(90, 10, true)));
    }

    @Test
    public void storageKeysAreStable() {
        store.save(HudPrefs.of(70, 2, true));

        assertEquals(70, prefs.getInt(HudPrefsStore.KEY_BRIGHTNESS, -1));
        assertEquals(2, prefs.getInt(HudPrefsStore.KEY_SPEED_ADJUST, -1));
        assertTrue(prefs.getBoolean(HudPrefsStore.KEY_EXTENDED, false));
        assertEquals("hud_brightness", HudPrefsStore.KEY_BRIGHTNESS);
        assertEquals("hud_speed_adjust", HudPrefsStore.KEY_SPEED_ADJUST);
        assertEquals("hud_extended", HudPrefsStore.KEY_EXTENDED);
    }

    @Test
    public void dirtyStoredValueIsClampedOnRead() {
        prefs.edit().putInt(HudPrefsStore.KEY_BRIGHTNESS, 9999).commit();
        prefs.edit().putInt(HudPrefsStore.KEY_SPEED_ADJUST, -9999).commit();

        HudPrefs p = store.load();

        assertEquals(HudPrefs.BRIGHTNESS_MAX, p.brightness());
        assertEquals(HudPrefs.SPEED_ADJ_MIN, p.speedAdjust());
    }

    @Test
    public void saveNullWritesNothing() {
        store.save(HudPrefs.of(70, 0, false));
        int commits = prefs.getCommitCount();

        assertFalse(store.save(null));

        assertEquals("null 不该顺手清掉配置", commits, prefs.getCommitCount());
        assertEquals(70, store.load().brightness());
    }

    @Test
    public void resetGoesBackToDefaults() {
        store.save(HudPrefs.of(100, 10, true));

        assertTrue(store.reset());

        assertEquals(HudPrefs.defaults(), store.load());
    }

    @Test
    public void aSecondStoreOverTheSamePrefsSeesTheValues() {
        store.save(HudPrefs.of(85, 4, true));

        HudPrefsStore other = new HudPrefsStore(SettingsStores.adapt(new StorageRepository(prefs)));

        assertEquals(HudPrefs.of(85, 4, true), other.load());
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullStorageIsRejected() {
        new HudPrefsStore(null);
    }

    // ================================================================ 帧编码

    @Test
    public void codecRoundTripsEveryExtreme() {
        int[] brightness = {HudPrefs.BRIGHTNESS_MIN, 60, HudPrefs.BRIGHTNESS_MAX};
        int[] speed = {HudPrefs.SPEED_ADJ_MIN, 0, HudPrefs.SPEED_ADJ_MAX};
        for (int b : brightness) {
            for (int s : speed) {
                for (boolean e : new boolean[]{false, true}) {
                    HudPrefs original = HudPrefs.of(b, s, e);
                    assertEquals("往返必须无损：" + original,
                            original, HudPrefsCodec.decode(HudPrefsCodec.encode(original)));
                }
            }
        }
    }

    @Test
    public void encodedPayloadHasTheFixedLengthAndOffset() {
        byte[] payload = HudPrefsCodec.encode(HudPrefs.of(80, -10, true));

        assertEquals(HudPrefsCodec.PAYLOAD_LEN, payload.length);
        assertEquals(80, payload[0] & 0xFF);
        assertEquals("负值加偏移后落在正区", 0, payload[1] & 0xFF);
        assertEquals(HudPrefsCodec.FLAG_EXTENDED, payload[2] & 0xFF);
        assertEquals(0, payload[3]);
    }

    @Test
    public void speedAdjustAllEncodedValuesAreNonNegative() {
        for (int s = HudPrefs.SPEED_ADJ_MIN; s <= HudPrefs.SPEED_ADJ_MAX; s++) {
            int raw = HudPrefsCodec.encode(HudPrefs.of(60, s, false))[1] & 0xFF;
            assertTrue("编码后不该出现负区：" + s, raw >= 0);
            assertEquals("减回偏移必须还原", s, raw - HudPrefsCodec.SPEED_ADJ_OFFSET);
        }
    }

    @Test
    public void nullPrefsEncodesAsDefaults() {
        assertArrayEquals(HudPrefsCodec.encode(HudPrefs.defaults()),
                HudPrefsCodec.encode(null));
    }

    @Test
    public void shortPayloadPadsWithDefaults() {
        assertEquals("空载荷按默认", HudPrefs.defaults(), HudPrefsCodec.decode(null));
        assertEquals(HudPrefs.defaults(), HudPrefsCodec.decode(new byte[0]));

        HudPrefs onlyBrightness = HudPrefsCodec.decode(new byte[]{(byte) 90});
        assertEquals(90, onlyBrightness.brightness());
        assertEquals(HudPrefs.SPEED_ADJ_DEFAULT, onlyBrightness.speedAdjust());
        assertFalse(onlyBrightness.extended());
    }

    @Test
    public void encodedFrameIsAValidSettingsFrame() {
        byte[] frame = HudPrefsCodec.encodeFrame(HudPrefs.of(70, 2, true), 7);

        assertEquals(HudProtocol.TYPE_SETTINGS, HudProtocol.typeAt(frame, 0));
        assertEquals(7, HudProtocol.seqAt(frame, 0));
        assertEquals(HudPrefsCodec.PAYLOAD_LEN, HudProtocol.payloadLenAt(frame, 0));
        assertTrue("整帧必须过 CRC", HudProtocol.verify(frame, 0, frame.length));
    }

    // ================================================================ 值语义

    @Test
    public void equalsCoversAllThreeFields() {
        HudPrefs base = HudPrefs.of(60, 0, false);

        assertEquals(base, HudPrefs.of(60, 0, false));
        assertEquals(base.hashCode(), HudPrefs.of(60, 0, false).hashCode());
        assertNotEquals(base, HudPrefs.of(61, 0, false));
        assertNotEquals(base, HudPrefs.of(60, 1, false));
        assertNotEquals(base, HudPrefs.of(60, 0, true));
        assertFalse(base.equals(null));
    }

    @Test
    public void replaceRebuildsWithClamping() {
        HudPrefs p = HudPrefs.defaults().replace(999, -999, true);

        assertEquals(HudPrefs.BRIGHTNESS_MAX, p.brightness());
        assertEquals(HudPrefs.SPEED_ADJ_MIN, p.speedAdjust());
        assertTrue(p.extended());
    }

    @Test
    public void toStringNamesEveryField() {
        String text = HudPrefs.of(70, 3, true).toString();

        assertTrue(text.contains("brightness=70"));
        assertTrue(text.contains("speedAdjust=3"));
        assertTrue(text.contains("extended=true"));
    }
}
