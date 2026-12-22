package com.lykeke.launcher.tire;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.desktop.CardTextSource;
import com.lykeke.launcher.desktop.TireAlertTexts;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * 胎压告警适配器单测（纯 JVM，零 android 依赖）。
 *
 * <p>验三件事：
 * <ol>
 *   <li><b>判级口径</b>：{@code TIRE_WARN → warn}、{@code TIRE_DANGER → danger}、
 *       {@code TIRE_OFFLINE / TIRE_NORMAL → 不浮带}；</li>
 *   <li><b>接进聚合器后仍是同一套语义</b>：改读数 → 带跟着变，聚合器的滞回照旧生效；</li>
 *   <li><b>文案不编造</b>：离线不给数值，单位跟着卡走。</li>
 * </ol>
 */
public class TireAlertSourceTest {

    private TireModel model;
    private AlertAggregator aggregator;

    @Before
    public void setUp() {
        AlertFeature.setEnabled(true);
        model = new TireModel();
        aggregator = new AlertAggregator();
        aggregator.register(new TireAlertSource(model, null));
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    // ---------------- 判级 ----------------

    @Test
    public void levelMappingIsExactlyTheContract() {
        assertEquals(AlertState.WARN, TireAlertSource.levelOf(CardStateMapper.TIRE_WARN));
        assertEquals(AlertState.DANGER, TireAlertSource.levelOf(CardStateMapper.TIRE_DANGER));
        assertEquals("离线不浮带", AlertState.NONE, TireAlertSource.levelOf(CardStateMapper.TIRE_OFFLINE));
        assertEquals("正常不浮带", AlertState.NONE, TireAlertSource.levelOf(CardStateMapper.TIRE_NORMAL));
    }

    @Test
    public void warnReadingProducesWarnAlarm() {
        model.applyReadings(new float[]{2.4f, 1.9f, 2.4f, 2.4f}, 1000L);

        AlertState state = aggregator.refresh(1000L);
        assertEquals(AlertState.WARN, state.level());
        assertEquals(TireAlertSource.ID, state.source());
        assertEquals("有「查看」动作才可获焦", TireAlertSource.ACTION_OPEN, state.action());
        assertTrue(state.focusable());
    }

    @Test
    public void dangerReadingProducesDangerAlarm() {
        model.applyReadings(new float[]{2.4f, 1.7f, 2.4f, 2.4f}, 1000L);

        assertEquals(AlertState.DANGER, aggregator.refresh(1000L).level());
    }

    @Test
    public void offlineReadingsNeverRaiseAnAlarm() {
        // 从未读到：四轮全离线
        assertFalse(aggregator.refresh(1000L).isAlarm());

        // 读到过、随后进演示态（OBD 断开）：读数被清空，带必须收起，不留半个数字
        model.applyReadings(new float[]{1.7f, 1.7f, 1.7f, 1.7f}, 1000L);
        assertEquals(AlertState.DANGER, aggregator.refresh(1000L).level());
        model.enterDemoState();
        aggregator.refresh(2000L);
        aggregator.refresh(2000L);          // 降级需两次确认
        assertFalse("读数中途丢失，灰告警不许留在带上",
                aggregator.tick(9000L).isAlarm());
    }

    @Test
    public void normalReadingsNeverRaiseAnAlarm() {
        model.applyReadings(new float[]{2.4f, 2.5f, 2.3f, 2.2f}, 1000L);

        assertFalse(aggregator.refresh(1000L).isAlarm());
    }

    // ---------------- 与聚合器的滞回联动 ----------------

    @Test
    public void pressureDropUpgradesImmediatelyAndRecoveryNeedsTwoSamples() {
        model.applyReadings(new float[]{2.4f, 1.9f, 2.4f, 2.4f}, 1000L);
        assertEquals(AlertState.WARN, aggregator.refresh(1000L).level());

        model.applyReadings(new float[]{2.4f, 1.7f, 2.4f, 2.4f}, 2000L);
        assertEquals("升级立即生效", AlertState.DANGER, aggregator.refresh(2000L).level());

        model.applyReadings(new float[]{2.4f, 2.4f, 2.4f, 2.4f}, 3000L);
        assertEquals("降级第一次不改判", AlertState.DANGER, aggregator.refresh(3000L).level());
        assertEquals(AlertState.DANGER, aggregator.confirmedLevel(TireAlertSource.ID));

        assertEquals("降级第二次才落到无告警", AlertState.NONE, aggregator.refresh(4000L).level());
        assertEquals(AlertState.NONE, aggregator.confirmedLevel(TireAlertSource.ID));
    }

    @Test
    public void worstWheelDrivesTheText() {
        int[] levels = {
                CardStateMapper.TIRE_NORMAL,
                CardStateMapper.TIRE_DANGER,
                CardStateMapper.TIRE_WARN,
                CardStateMapper.TIRE_NORMAL,
        };
        assertEquals(1, TireAlertSource.worstWheelOf(levels, CardStateMapper.TIRE_DANGER));
        assertEquals(2, TireAlertSource.worstWheelOf(levels, CardStateMapper.TIRE_WARN));
        assertEquals(0, TireAlertSource.worstWheelOf(null, CardStateMapper.TIRE_WARN));
    }

    // ---------------- 文案 ----------------

    @Test
    public void textShowsNumberWithUnitAndWheelName() {
        TireAlertTexts texts = new TireAlertTexts(TestTexts.source(), CardStateMapper.UNIT_BAR);
        assertEquals("1.7 bar", texts.value(TireAlertSource.ID, 1.7f));
        assertEquals("右前", texts.wheel(1));
        assertEquals("右前 · 胎压 危险", texts.detail(TireAlertSource.ID, AlertState.DANGER, 1));

        texts.setUnit(CardStateMapper.UNIT_PSI);
        assertEquals("1.7 bar 换成 psi 后一位小数", "24.7 psi", texts.value(TireAlertSource.ID, 1.7f));

        texts.setUnit(99);                       // 非法单位整笔丢弃
        assertEquals("24.7 psi", texts.value(TireAlertSource.ID, 1.7f));
    }

    @Test
    public void textNeverInventsAValueWhenOffline() {
        TireAlertTexts texts = new TireAlertTexts(TestTexts.source(), CardStateMapper.UNIT_BAR);
        assertEquals("", texts.value(TireAlertSource.ID, Float.NaN));
        assertEquals("", texts.value(TireAlertSource.ID, 0f));
        assertEquals("", texts.wheel(9));
    }

    @Test
    public void emptyTextSourceStillProducesAnAlarm() {
        AlertAggregator bare = new AlertAggregator();
        bare.register(new TireAlertSource(model, null));
        model.applyReadings(new float[]{1.7f, 1.7f, 1.7f, 1.7f}, 1000L);

        AlertState state = bare.refresh(1000L);
        assertEquals("文案缺失不影响判定", AlertState.DANGER, state.level());
        assertEquals("", state.title());
        assertEquals("", state.detail());
    }

    @Test
    public void nullModelIsSilent() {
        AlertAggregator bare = new AlertAggregator();
        bare.register(new TireAlertSource(null, null));

        assertFalse(bare.refresh(1000L).isAlarm());
        assertNull(bare.current().action());
    }

    /** 内存文案源：只提供胎压摘要那一条格式化串与四轮名，与 strings.xml 逐字一致。 */
    private static final class TestTexts implements CardTextSource {

        private static final Map<Integer, String> STATIC = new HashMap<Integer, String>();
        private static final Map<Integer, String> FORMATTED = new HashMap<Integer, String>();

        static {
            STATIC.put(com.lykeke.launcher.R.string.card_tire_normal, "正常");
            STATIC.put(com.lykeke.launcher.R.string.card_tire_warn, "警告");
            STATIC.put(com.lykeke.launcher.R.string.card_tire_danger, "危险");
            STATIC.put(com.lykeke.launcher.R.string.card_tire_offline, "离线");
            STATIC.put(com.lykeke.launcher.R.string.card_wheel_front_left, "左前");
            STATIC.put(com.lykeke.launcher.R.string.card_wheel_front_right, "右前");
            STATIC.put(com.lykeke.launcher.R.string.card_wheel_rear_left, "左后");
            STATIC.put(com.lykeke.launcher.R.string.card_wheel_rear_right, "右后");
            FORMATTED.put(com.lykeke.launcher.R.string.card_tire_summary, "胎压 %1$s");
        }

        private static CardTextSource source() {
            return new TestTexts();
        }

        @Override
        public String get(int resId) {
            String value = STATIC.get(resId);
            return value != null ? value : "--";
        }

        @Override
        public String get(int resId, Object... args) {
            String pattern = FORMATTED.get(resId);
            return pattern == null ? "--" : String.format(pattern, args);
        }
    }
}
