package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>本测试回答取证文档 §6 那两个未验证项</b>：
 * <ol>
 *   <li>状态是<b>枚举值不是位域</b>——11 个常量互不重叠，按位解读必错；</li>
 *   <li>频率单位是 <b>kHz 整数</b>——FM 87500 显示成 "87.50 MHz"、AM 531 显示成 "531 kHz"。</li>
 * </ol>
 *
 * <p>这两点如果错了，界面上不会报错，只会显示一个看着挺像其实全错的值。
 * 所以每一条都钉在具体的数字上，不留「大概是这个意思」的余地。
 */
public class RadioStatusTest {

    // ---------------- 1. 状态码与观察值一致 ----------------

    @Test
    public void statusCodesMatchTheObservedValues() {
        assertEquals(4097, RadioStatus.PLAYING);
        assertEquals(4096, RadioStatus.PAUSED);
        assertEquals(4098, RadioStatus.INTERRUPT);
        assertEquals(8192, RadioStatus.SEEKING_NEXT);
        assertEquals(8193, RadioStatus.SEEKING_PREV);
        assertEquals(16384, RadioStatus.SCANNING);
        assertEquals(20480, RadioStatus.MUTE);
        assertEquals(24576, RadioStatus.IDLE);
        assertEquals(28672, RadioStatus.CLOSED);
        assertEquals(12288, RadioStatus.CAROUSELING);
        assertEquals(12289, RadioStatus.CAROUSEL_WAITING);
    }

    /** 11 个状态码互不相同：撞号就等于同一读数有两种解释。 */
    @Test
    public void everyStatusHasItsOwnDescription() {
        for (int i = 0; i < RadioStatus.ALL_STATES.length; i++) {
            for (int j = i + 1; j < RadioStatus.ALL_STATES.length; j++) {
                assertNotEquals("状态码撞号", RadioStatus.ALL_STATES[i], RadioStatus.ALL_STATES[j]);
                assertNotEquals("两条状态文案不许相同",
                        RadioStatus.describe(RadioStatus.ALL_STATES[i]),
                        RadioStatus.describe(RadioStatus.ALL_STATES[j]));
            }
        }
        assertEquals(11, RadioStatus.ALL_STATES.length);
    }

    /**
     * 状态是枚举值、不是位域：按位解读会出现「既是播放又是暂停」。
     *
     * <p>这条用一个反证固定住：{@code PLAYING & PAUSED} 在按位语义下应当非 0
     * （4097 & 4096 = 4096），而本类从不做按位判断，因此
     * 「状态是不是暂停」只由等值比较回答。
     */
    @Test
    public void statusIsAnEnumNotABitfield() {
        assertNotEquals("两个状态按位与出来非 0，说明它们不是互斥的位",
                0, RadioStatus.PLAYING & RadioStatus.PAUSED);
        assertFalse("4096 恰好是按位与的结果，但它不是一个「状态码」的组合",
                RadioStatus.isPlaying(RadioStatus.PLAYING & RadioStatus.PAUSED));
    }

    // ---------------- 2. 分类 ----------------

    @Test
    public void onlyPlayingCountsAsAudible() {
        assertTrue(RadioStatus.isPlaying(RadioStatus.PLAYING));
        assertFalse(RadioStatus.isPlaying(RadioStatus.PAUSED));
        assertFalse(RadioStatus.isPlaying(RadioStatus.MUTE));
        assertFalse(RadioStatus.isPlaying(RadioStatus.UNKNOWN));
    }

    /**
     * 「已打开」= 播放 / 暂停 / 静音三档。
     *
     * <p>静音也是开着（用户按了静音键而不是关机）；IDLE 与 CLOSED 算没开——
     * 开关机走码 1 / 2，本工程另有一套处置。
     */
    @Test
    public void openedCoversPlayingPausedAndMuteOnly() {
        assertTrue(RadioStatus.isOpened(RadioStatus.PLAYING));
        assertTrue(RadioStatus.isOpened(RadioStatus.PAUSED));
        assertTrue("静音是开着而不是关着", RadioStatus.isOpened(RadioStatus.MUTE));

        assertFalse(RadioStatus.isOpened(RadioStatus.IDLE));
        assertFalse(RadioStatus.isOpened(RadioStatus.CLOSED));
        assertFalse(RadioStatus.isOpened(RadioStatus.SCANNING));
        assertFalse(RadioStatus.isOpened(RadioStatus.UNKNOWN));
    }

    /** 过渡态（搜台 / 扫描 / 轮播）要能被识别：界面据此把调频键置灰。 */
    @Test
    public void busyStatesAreRecognized() {
        assertTrue(RadioStatus.isBusy(RadioStatus.SEEKING_NEXT));
        assertTrue(RadioStatus.isBusy(RadioStatus.SEEKING_PREV));
        assertTrue(RadioStatus.isBusy(RadioStatus.SCANNING));
        assertTrue(RadioStatus.isBusy(RadioStatus.CAROUSELING));
        assertTrue(RadioStatus.isBusy(RadioStatus.CAROUSEL_WAITING));

        assertFalse(RadioStatus.isBusy(RadioStatus.PLAYING));
        assertFalse(RadioStatus.isBusy(RadioStatus.PAUSED));
    }

    /** 不认识的码：不猜成播放中，也不猜成已关闭。 */
    @Test
    public void unknownStatusIsNeverGuessedIntoAKnownOne() {
        int code = 2621;
        assertFalse(RadioStatus.isPlaying(code));
        assertFalse(RadioStatus.isOpened(code));
        assertFalse(RadioStatus.isBusy(code));

        String text = RadioStatus.describe(code);
        assertNotNull(text);
        assertTrue("未知码要把原始值带出来便于排查: " + text, text.contains("2621"));
        assertNotEquals("未知码不许显示成播放中", "播放中", text);
    }

    @Test
    public void everyKnownStatusHasANonEmptyDescription() {
        for (int status : RadioStatus.ALL_STATES) {
            String text = RadioStatus.describe(status);
            assertNotNull(text);
            assertFalse("状态 " + status + " 没有文案", text.trim().isEmpty());
            assertFalse("描述里不该出现原始数字: " + text, text.contains(String.valueOf(status)));
        }
    }

    // ---------------- 3. 快照显示 ----------------

    /**
     *
     * <p>FM 步进 100 kHz 就是 0.1 MHz，一位小数正好是全部精度；原来的两位小数
     * 恒定多一个 0（"87.50"），而且与站点列表的每一行对不齐。换算现在只有
     * {@code RadioFrequency} 一处实现，两处显示共用同一份。
     */
    @Test
    public void fmFrequencyIsShownInMegahertzWithOneDecimal() {
        assertEquals("87.5 MHz", RadioSnapshot.of(RadioBand.FM_ID, 87500, RadioStatus.PLAYING)
                .frequencyText());
        assertEquals("98.0 MHz", RadioSnapshot.of(RadioBand.FM_ID, 98000, RadioStatus.PLAYING)
                .frequencyText());
        assertEquals("108.0 MHz", RadioSnapshot.of(RadioBand.FM_ID, 108000, RadioStatus.PLAYING)
                .frequencyText());
    }

    @Test
    public void amFrequencyIsShownInKilohertzWithoutDecimals() {
        assertEquals("531 kHz", RadioSnapshot.of(RadioBand.AM_ID, 531, RadioStatus.PLAYING)
                .frequencyText());
        assertEquals("1629 kHz", RadioSnapshot.of(RadioBand.AM_ID, 1629, RadioStatus.PLAYING)
                .frequencyText());
    }

    /**
     * 频率为 0 的读数仍然按波段格式显示，但「没读到」必须是破折号。
     *
     * <p>服务没起来时 {@code getFrequency()} 会回 0；0 不在 FM 的格上，但它是
     * 服务返回的真值，按 FM 格式显示成 "0.0 MHz"（而不是拼一个看着像真值的假频率）。
     * 与「压根没读到」区分开：后者是 {@link RadioSnapshot#NO_FREQUENCY}，显示「—」。
     */
    @Test
    public void zeroFrequencyIsNotRenderedAsARealValue() {
        RadioSnapshot zero = RadioSnapshot.of(RadioBand.FM_ID, 0, RadioStatus.IDLE);
        assertEquals("0 不在 FM 的格上，但它是服务返回的真值，仍然按 FM 格式显示",
                "0.0 MHz", zero.frequencyText());

        RadioSnapshot missing = RadioSnapshot.unavailable();
        assertEquals("读不到必须是破折号", "—", missing.frequencyText());
    }

    @Test
    public void unavailableSnapshotExposesPlaceholders() {
        RadioSnapshot snapshot = RadioSnapshot.unavailable();
        assertFalse(snapshot.valid);
        assertEquals(RadioSnapshot.NO_FREQUENCY, snapshot.bandId);
        assertEquals(RadioSnapshot.NO_FREQUENCY, snapshot.frequency);
        assertEquals(RadioStatus.UNKNOWN, snapshot.status);
        assertFalse(snapshot.statusText().isEmpty());
    }

    @Test
    public void validSnapshotCarriesAllThreeReadings() {
        RadioSnapshot snapshot = RadioSnapshot.of(RadioBand.AM_ID, 999, RadioStatus.PLAYING);
        assertTrue(snapshot.valid);
        assertEquals(RadioBand.AM_ID, snapshot.bandId);
        assertEquals(999, snapshot.frequency);
        assertEquals(RadioStatus.PLAYING, snapshot.status);
        assertEquals("AM", snapshot.bandName());
        assertEquals("播放中", snapshot.statusText());
    }

    /** 未知波段的频率原样显示数字，不猜成 FM 也不丢信息。 */
    @Test
    public void unknownBandFrequencyFallsBackToRawNumber() {
        RadioSnapshot snapshot = RadioSnapshot.of(7, 12345, RadioStatus.IDLE);
        assertEquals("12345", snapshot.frequencyText());
        assertFalse("未知波段也要有名字", snapshot.bandName().trim().isEmpty());
    }

    @Test
    public void toStringNeverThrowsOnAnySnapshot() {
        assertNotNull(RadioSnapshot.unavailable().toString());
        assertNotNull(RadioSnapshot.of(RadioBand.FM_ID, 98000, RadioStatus.PLAYING).toString());
        assertNotNull(RadioSnapshot.of(7, 0, RadioStatus.UNKNOWN).toString());
    }
}
