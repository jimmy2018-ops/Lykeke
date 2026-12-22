package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.FactoryResetRunner;
import com.lykeke.launcher.domain.FactoryResetPlan;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么要单独一个套件</b>：执行器单测只能验「调了 {@code perform()} 之后删得对不对」；
 * 而本轮最要紧的那条红线是「<b>未二次确认 → 零改动</b>」——点「开始重置」时
 * <b>什么都不删</b>，只弹确认框。这条只有把「弹框」与「执行」拆成两个方法、
 * 并且让弹框可注入，才能在 JVM 上断言（本工程无 Robolectric，{@code AlertDialog} 造不出来）。
 *
 * <p>页面实例化时不传 {@code Context}：布局不加载，但
 * {@code requestReset()} / {@code executeReset()} 的行为照旧可验。
 */
public class FactoryResetPageTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private ISettingsStore store;
    private FactoryResetRunner runner;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);
        store = SettingsStores.adapt(repository);
        runner = new FactoryResetRunner(store, new FactoryResetRunner.KeyLister() {
            @Override
            public List<String> all() {
                return repository.keys();
            }
        });
        store.putString("designer_tiles_wallpaper", "weather:1:3");
        store.putString("cloud_webdav_url", "https://nas.local:5006/dav");
    }

    // ---------------- 第 2 条：未二次确认 → 零改动 ----------------

    /**
     * 点「开始重置」只弹确认框：一个键都不许删、一次写盘都不许有。
     *
     * <p>注入的确认动作除了计数什么都不做 —— 等价于用户在弹框上按了「不重置」。
     */
    @Test
    public void pressingStartWithoutConfirmingChangesNothing() {
        int commitsBefore = prefs.getCommitCount();
        Counter counter = new Counter();
        FactoryResetPage page = newPage(counter);

        page.requestReset();

        assertEquals("点一次只弹一次确认框", 1, counter.shown);
        assertEquals("未确认时不许有任何写盘", commitsBefore, prefs.getCommitCount());
        assertEquals("版式键必须原样还在", "weather:1:3",
                store.getString("designer_tiles_wallpaper", null));
        assertEquals("云盘键必须原样还在", "https://nas.local:5006/dav",
                store.getString("cloud_webdav_url", null));
        assertFalse("未确认时不该留下未完成标记", runner.pending());
    }

    /** 连点五次也不许有一次悄悄执行。 */
    @Test
    public void repeatedStartPressesNeverSilentlyReset() {
        Counter counter = new Counter();
        FactoryResetPage page = newPage(counter);

        for (int i = 0; i < 5; i++) {
            page.requestReset();
        }

        assertEquals(5, counter.shown);
        assertNotNull(store.getString("designer_tiles_wallpaper", null));
        assertFalse(runner.pending());
    }

    /**
     * 确认之后才真的删；且删的是清单内、留的是清单外。
     *
     * <p>这里模拟「用户按了确认」：先 {@code requestReset()} 拿到页面递给确认框的那个动作
     * （{@link Landing#confirm}），再手动执行它——这与 {@code AlertDialog} 的
     * PositiveButton 回调是同一条路。
     */
    @Test
    public void confirmingActuallyResets() {
        Landing landing = new Landing();
        FactoryResetPage page = newPage(landing);

        page.requestReset();
        assertNotNull("确认前必须先弹出来", landing.confirm);
        assertNotNull("弹框之后、确认之前，仍然一个键都不许删",
                store.getString("designer_tiles_wallpaper", null));

        landing.confirm.run();

        assertNull("清单内该被删掉", store.getString("designer_tiles_wallpaper", null));
        assertEquals("清单外必须留着", "https://nas.local:5006/dav",
                store.getString("cloud_webdav_url", null));
    }

    /** 确认之后的返回结果必须是「已完成」，否则界面会让用户接着点。 */
    @Test
    public void executeResetReportsCompletion() {
        FactoryResetPage page = newPage(new Counter());
        FactoryResetRunner.Report report = page.executeReset();
        assertNotNull(report);
        assertTrue(report.completed());
        assertTrue(report.removed > 0);
    }

    // ---------------- 极端情况 ----------------

    /** 执行器为 null（存储层没装配好）：如实报「不可用」，不崩。 */
    @Test
    public void nullRunnerReportsUnavailableInsteadOfCrashing() {
        Counter counter = new Counter();
        FactoryResetPage page = new FactoryResetPage(null, null, null, counter);
        assertNull(page.executeReset());
        page.requestReset();            // 再点一次入口也不该崩
        assertEquals(1, counter.shown);
    }

    /** 有未完成的重置时标识必须能被读出来（不靠人工猜测）。 */
    @Test
    public void pendingResetIsDetected() {
        store.putBoolean(FactoryResetPlan.MARKER_KEY, true);
        assertTrue(runner.pending());

        FactoryResetPage page = newPage(new Counter());
        page.executeReset();            // 用户确认后补完

        assertFalse("补完之后不该再有未完成标记", runner.pending());
        assertNull(store.getString("designer_tiles_wallpaper", null));
    }

    // ---------------- 工具 ----------------

    /** 只计数的确认动作（等价于用户按「不重置」）。 */
    private FactoryResetPage newPage(Counter counter) {
        return new FactoryResetPage(null, runner, null, counter);
    }

    /** 会把「确认」交给测试的确认动作（等价于弹出了对话框，等用户按）。 */
    private FactoryResetPage newPage(final Landing landing) {
        final FactoryResetPage[] holder = new FactoryResetPage[1];
        FactoryResetPage page = new FactoryResetPage(null, runner, null, new Runnable() {
            @Override
            public void run() {
                landing.confirm = new Runnable() {
                    @Override
                    public void run() {
                        holder[0].executeReset();
                    }
                };
            }
        });
        holder[0] = page;
        return page;
    }

    /** 计数用，同时兼作「什么都不做的确认动作」。 */
    private static final class Counter implements Runnable {
        int shown;

        @Override
        public void run() {
            shown++;
        }
    }

    /** 把「点确认」这个动作交出去，由测试决定何时执行。 */
    private static final class Landing {
        Runnable confirm;
    }
}
