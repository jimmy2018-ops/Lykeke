package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 告警聚合器单测（纯 JVM，零 android 依赖）。
 *
 * <p>覆盖派单点名的五条，外加两条机制护栏：
 * <ol>
 *   <li>升级立即生效；</li>
 *   <li>降级需连续 2 次采样；</li>
 *   <li>清除需满 3s（且条件消失）；</li>
 *   <li>{@code danger} 压 {@code warn}；</li>
 *   <li>{@code null} 状态不浮；</li>
 *   <li>同级按来源表、再按 {@code since} 早者优先；</li>
 *   <li>feature flag 关时恒为「无告警」，与加入本功能之前一致。</li>
 * </ol>
 *
 * <p><b>时间一律显式传</b>：聚合器不读系统时钟，全部由 {@code nowMs} 入参决定，
 * 所以这里的 3s / 2 次确认都是可复现的断言，不靠 {@code sleep}。
 */
public class AlertAggregatorTest {

    private AlertAggregator aggregator;

    @Before
    public void setUp() {
        AlertFeature.setEnabled(true);
        aggregator = new AlertAggregator();
    }

    @After
    public void tearDown() {
        AlertFeature.reset();
    }

    // ---------------- ① 升级立即 ----------------

    @Test
    public void upgradeTakesEffectOnTheFirstSample() {
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        aggregator.register(tire);

        AlertState first = aggregator.refresh(1000L);

        assertEquals(AlertState.WARN, first.level());
        assertEquals("tire", first.source());

        // 升级到 danger：同一轮就生效，不许等确认（升级是安全诉求）
        tire.level = AlertState.DANGER;
        AlertState upgraded = aggregator.refresh(2000L);
        assertEquals(AlertState.DANGER, upgraded.level());
    }

    @Test
    public void upgradeFromNothingIsImmediateToo() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);

        assertEquals(AlertState.DANGER, aggregator.refresh(500L).level());
        assertEquals(500L, aggregator.current().since());
    }

    // ---------------- ② 降级需 2 次 ----------------

    @Test
    public void downgradeNeedsTwoConsecutiveSamples() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);
        assertEquals(AlertState.DANGER, aggregator.refresh(1000L).level());

        tire.level = AlertState.WARN;
        assertEquals("第一次降级采样不改判", AlertState.DANGER, aggregator.refresh(2000L).level());
        assertEquals("第二次连续降级才改判", AlertState.WARN, aggregator.refresh(3000L).level());
        assertEquals(AlertState.WARN, aggregator.confirmedLevel("tire"));
    }

    @Test
    public void transientDropDoesNotDowngrade() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);
        aggregator.refresh(1000L);

        tire.level = AlertState.WARN;
        aggregator.refresh(2000L);          // 第一次落在 warn，还没确认
        tire.level = AlertState.DANGER;
        aggregator.refresh(3000L);          // 又回到 danger：待确认计数清零

        assertEquals(AlertState.DANGER, aggregator.current().level());
        assertEquals(AlertState.DANGER, aggregator.confirmedLevel("tire"));
    }

    @Test
    public void differentPendingLevelRestartsTheCounter() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);
        aggregator.refresh(1000L);

        tire.level = AlertState.WARN;
        aggregator.refresh(2000L);          // warn 计 1
        tire.level = AlertState.NONE;
        aggregator.refresh(3000L);          // 换成 none：重新从 1 数

        assertEquals(AlertState.DANGER, aggregator.current().level());
    }

    // ---------------- ③ 清除需满 3s ----------------

    @Test
    public void clearWaitsForFullTtl() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);
        assertEquals(AlertState.DANGER, aggregator.refresh(1000L).level());

        tire.level = AlertState.NONE;
        aggregator.refresh(1500L);          // 条件消失第 1 次：仍要 confirm
        aggregator.refresh(2000L);          // 第 2 次：已确认消失，但还没满 3s
        assertEquals("条件消失但未满 3s，带仍在",
                AlertState.DANGER, aggregator.current().level());

        assertEquals("差 1ms 也不收起",
                AlertState.DANGER, aggregator.tick(3999L).level());
        assertEquals("满 3s 才收起", AlertState.NONE, aggregator.tick(4000L).level());
        assertFalse(aggregator.current().isAlarm());
    }

    @Test
    public void alarmStillPresentIsNeverCleared() {
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        aggregator.register(tire);
        aggregator.refresh(1000L);

        // 告警一直没消失，时间过去很久也不许收起（带是常驻提醒，不是通知横幅）
        assertEquals(AlertState.WARN, aggregator.tick(60000L).level());
    }

    @Test
    public void alarmValueChangeKeepsOriginalSince() {
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        aggregator.register(tire);
        aggregator.refresh(1000L);

        tire.level = AlertState.DANGER;
        AlertState updated = aggregator.refresh(2500L);

        assertEquals("数值变化不重新计时", 1000L, updated.since());
        assertEquals(AlertState.DANGER, updated.level());
    }

    // ---------------- ④ danger 压 warn ----------------

    @Test
    public void dangerBeatsWarnEvenFromLaterSource() {
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        FakeSource door = new FakeSource("door", AlertState.NONE);
        aggregator.register(tire);
        aggregator.register(door);
        aggregator.refresh(1000L);
        assertEquals("tire", aggregator.current().source());

        // 胎压的 warn 先出现很久，也不许压住后来的 danger
        door.level = AlertState.DANGER;
        AlertState state = aggregator.refresh(9000L);
        assertEquals(AlertState.DANGER, state.level());
        assertEquals("door", state.source());
        assertEquals(9000L, state.since());
    }

    @Test
    public void sameLevelFollowsSourceTable() {
        FakeSource door = new FakeSource("door", AlertState.WARN);
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        // door 先登记，但来源表里 tire 在前：同级时 tire 拿走那条带
        aggregator.register(door);
        aggregator.register(tire);

        assertEquals("tire", aggregator.refresh(1000L).source());
    }

    @Test
    public void sameLevelSameRankFallsBackToEarlierSince() {
        // 两个来源都落在「其它」档（不在 tire / door / battery / speed 表里），
        // 优先级相同，只能靠 since 早者优先。
        FakeSource climate = new FakeSource("climate", AlertState.WARN);
        aggregator.register(climate);
        aggregator.refresh(1000L);              // climate 的 since = 1000

        FakeSource lighting = new FakeSource("lighting", AlertState.WARN);
        aggregator.register(lighting);
        AlertState state = aggregator.refresh(2000L);

        assertEquals("先出现的同档告警不被后出现的顶掉", "climate", state.source());
        assertEquals(1000L, state.since());
    }

    // ---------------- ⑤ null 状态不浮 ----------------

    @Test
    public void nullSampleIsNotAnAlarm() {
        FakeSource broken = new FakeSource("tire", AlertState.WARN);
        broken.returnNull = true;
        aggregator.register(broken);

        assertFalse(aggregator.refresh(1000L).isAlarm());
        assertSame(AlertState.none(), aggregator.current());
    }

    @Test
    public void throwingSourceIsTreatedAsSilent() {
        aggregator.register(new AlertSource() {
            @Override
            public String id() {
                return "tire";
            }

            @Override
            public AlertState sample(long nowMs) {
                throw new IllegalStateException("数据源坏了");
            }
        });

        assertFalse("来源抛异常不许把调用方打挂", aggregator.refresh(1000L).isAlarm());
    }

    @Test
    public void noneStateHasNoTextOrSince() {
        AlertState none = aggregator.refresh(1000L);

        assertFalse(none.isAlarm());
        assertEquals(AlertState.NONE, none.level());
        assertEquals("", none.source());
        assertEquals("", none.title());
        assertEquals("", none.detail());
        assertEquals(0L, none.since());
        assertEquals(0L, none.ttl());
        assertFalse(none.focusable());
    }

    // ---------------- feature flag ----------------

    @Test
    public void disabledFlagNeverShowsAnything() {
        AlertFeature.setEnabled(false);
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);

        assertFalse(aggregator.refresh(1000L).isAlarm());
        assertFalse(aggregator.tick(9000L).isAlarm());
        assertSame(AlertState.none(), aggregator.current());
    }

    @Test
    public void defaultFlagIsOnSoTheBandIsLive() {
        AlertFeature.reset();
        assertTrue("早期迭代起默认开启（用户批准的发版决策）", AlertFeature.enabled());
    }

    /**
     * 「关」这条路仍然可走、且仍然零成本。
     *
     * {@link AlertFeature#setEnabled(boolean)} 与 {@link #reset()} 两个写口保留着，
     * 单测靠它们在同一个 JVM 里分别验「开」与「关」两条路。
     * 本用例把「关」这一条钉住——将来谁把写口删了，这道闸立刻红。
     */
    @Test
    public void theOffPathIsStillAvailableAndStillCostsNothing() {
        AlertFeature.setEnabled(false);
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);

        assertFalse(aggregator.refresh(1000L).isAlarm());
        assertSame(AlertState.none(), aggregator.current());
    }

    // ---------------- 监听 ----------------

    @Test
    public void listenerSeesOnlyRealChanges() {
        FakeSource tire = new FakeSource("tire", AlertState.WARN);
        aggregator.register(tire);
        List<AlertState> seen = new ArrayList<AlertState>();
        aggregator.addListener(new AlertAggregator.Listener() {
            @Override
            public void onAlertChanged(AlertState state) {
                seen.add(state);
            }
        });

        aggregator.refresh(1000L);
        aggregator.refresh(1500L);      // 内容没变：不许重复通知

        assertEquals(1, seen.size());
        assertEquals(AlertState.WARN, seen.get(0).level());
    }

    @Test
    public void unregisterDropsTheAlarmOnceTtlElapses() {
        FakeSource tire = new FakeSource("tire", AlertState.DANGER);
        aggregator.register(tire);
        aggregator.refresh(1000L);
        assertTrue(aggregator.current().isAlarm());

        assertTrue(aggregator.unregister("tire"));
        assertEquals(0, aggregator.sourceCount());
        // 来源撤走等于「条件消失」，但带已经显示出去了，仍要走满最短 3s（§4A.7）。
        assertEquals(AlertState.DANGER, aggregator.tick(3999L).level());
        assertFalse("满 3s 后必须收掉，不能留一条谁也更新不了的带",
                aggregator.tick(4000L).isAlarm());
    }

    // ---------------- 结构护栏 ----------------

    /**
     * 聚合器与契约对象<b>一个 android import 都不许有</b>。
     *
     * <p>这不是形式主义：上面那些断言全部依赖「这些类能在 JVM 里直接 new」；
     * 一旦有人给 {@link AlertAggregator} 加一个 {@code Context}，整套判定就再也测不了。
     * 同理不许 import {@code desktop} / {@code ui}——判定散到视图层就违反单一所有者。
     */
    @Test
    public void domainAlertFilesStayPureJava() throws IOException {
        String[] files = {
                "app/src/main/java/com/lykeke/launcher/domain/AlertState.java",
                "app/src/main/java/com/lykeke/launcher/domain/AlertAggregator.java",
                "app/src/main/java/com/lykeke/launcher/domain/AlertSource.java",
                "app/src/main/java/com/lykeke/launcher/domain/AlertTextSource.java",
                "app/src/main/java/com/lykeke/launcher/domain/AlertFeature.java",
        };
        for (String path : files) {
            String source = read(path);
            for (String line : source.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("import ")) {
                    continue;
                }
                assertFalse(path + " 不许 import android：" + trimmed,
                        trimmed.startsWith("import android"));
                assertFalse(path + " 不许 import 表现层：" + trimmed,
                        trimmed.contains("com.lykeke.launcher.ui")
                                || trimmed.contains("com.lykeke.launcher.desktop"));
            }
        }
    }

    /**
     * 胎压适配器同样不许碰 {@code android} 与 {@code ui}。
     *
     * <p>它<b>允许</b> import {@code desktop.CardStateMapper}——那是判级常量的唯一出处，
     * {@code tire/TireModel} / {@code tire/TireUnitOrder} 早已按同一口径引它；
     * 禁掉就等于复制一份阈值，反而更糟。它不许碰的是 {@code View} / {@code Context}
     * 与整个 {@code ui} 包：一旦沾上，这层判定就再也跑不了 JVM 单测。
     */
    @Test
    public void tireAlertAdapterStaysFreeOfAndroidAndViews() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/tire/TireAlertSource.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("import ")) {
                continue;
            }
            assertFalse("不许 import android：" + trimmed, trimmed.startsWith("import android"));
            assertFalse("不许 import UI 表现层：" + trimmed,
                    trimmed.contains("com.lykeke.launcher.ui"));
        }
    }

    /** 读工程内文件（UTF-8，仓库根兜一层父目录）。 */
    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(repoRoot(), path).toPath()),
                Charset.forName("UTF-8"));
    }

    /** 仓库根：单测工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }

    /** 可控的假来源：等级由测试直接改，采样时刻由聚合器给。 */
    private static final class FakeSource implements AlertSource {

        private final String id;
        private int level;
        private long since;
        private boolean returnNull;

        private FakeSource(String id, int level) {
            this.id = id;
            this.level = level;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public AlertState sample(long nowMs) {
            if (returnNull) {
                return null;
            }
            if (level == AlertState.NONE) {
                return AlertState.none();
            }
            return AlertState.of(level, id, "值", "说明", "open:" + id,
                    since > 0L ? since : nowMs, AlertState.DEFAULT_TTL_MS);
        }
    }
}
