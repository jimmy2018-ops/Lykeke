package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 桌面 BACK 策略单测（P-车机适配）。
 *
 * <p>为什么值得单测：车机桌面上按 BACK 把应用退掉，用户会以为桌面崩了——而这条策略
 * 有 4 层判定、每加一个叠加层就要改一次，是最容易被后续改动改坏的一处。
 * 这里把「从内到外收」与「全部收起后什么都不做」两条锁死。
 */
public class LauncherBackRouterTest {

    /** 记录被调用了什么的假层。 */
    private static final class Probe {

        boolean open;
        int closed;

        LauncherBackRouter.Layer layer() {
            return new LauncherBackRouter.Layer(() -> open, () -> closed++);
        }
    }

    @Test
    public void innermostOpenLayerIsClosedFirst() {
        Probe inner = new Probe();
        Probe outer = new Probe();
        inner.open = true;
        outer.open = true;

        boolean consumed = new LauncherBackRouter(inner.layer(), outer.layer()).handle();

        assertTrue("最内层开着时必须被消费", consumed);
        assertEquals("最内层先关", 1, inner.closed);
        assertEquals("外层这一轮不该动", 0, outer.closed);
    }

    @Test
    public void skipsClosedLayers() {
        Probe closed = new Probe();
        Probe open = new Probe();
        open.open = true;

        assertTrue(new LauncherBackRouter(closed.layer(), open.layer()).handle());
        assertEquals(0, closed.closed);
        assertEquals(1, open.closed);
    }

    /** 全部收起后什么都不做 —— 桌面绝不能把 BACK 传给系统（会退回原始桌面）。 */
    @Test
    public void nothingOpenReturnsFalseAndClosesNothing() {
        Probe a = new Probe();
        Probe b = new Probe();

        boolean consumed = new LauncherBackRouter(a.layer(), b.layer()).handle();

        assertFalse("没有层开着时不许消费按键", consumed);
        assertEquals(0, a.closed);
        assertEquals(0, b.closed);
    }

    @Test
    public void nullLayersAreSkippedSafely() {
        Probe open = new Probe();
        open.open = true;

        assertTrue(new LauncherBackRouter(null, open.layer(), null).handle());
        assertEquals(1, open.closed);
    }

    @Test
    public void emptyRouterNeverConsumes() {
        assertFalse(new LauncherBackRouter().handle());
        assertFalse(new LauncherBackRouter((LauncherBackRouter.Layer[]) null).handle());
    }

    /** 关闭动作为 null 时仍算「消费了这一层」，只是没法执行（例如宿主字段还没建好）。 */
    @Test
    public void layerWithoutCloseActionStillConsumes() {
        LauncherBackRouter router = new LauncherBackRouter(
                new LauncherBackRouter.Layer(() -> true, null));

        assertTrue(router.handle());
    }

    /**
     *
     * <p><b>为什么这条必须有</b>：用户实报「编辑布局页面没开无障碍就返回不了」。
     * 根因不是返回键坏了，而是<b>编辑态没登记进层清单</b>——悬浮返回钮读到
     * 「没有任何层开着」就不显示，边缘滑动也转发到同一个判据上。少登记一次，
     * 两条退路一起消失。这里用「谁能关、谁先关」的可观测行为钉死，不去断言内部数组下标。
     */
    @Test
    public void designerEditLayerIsRegisteredBeforeDockDesigner() {
        Probe designer = new Probe();
        Probe dockDesign = new Probe();
        designer.open = true;
        dockDesign.open = true;

        LauncherBackRouter router = new LauncherBackRouter(new LauncherBackRouter.Layers(
                null, null,
                null, null,
                () -> designer.open, () -> designer.closed++,
                () -> dockDesign.open, () -> dockDesign.closed++,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null));

        assertTrue("编辑态开着时必须消费返回键", router.handle());
        assertEquals("磁贴编辑先关", 1, designer.closed);
        assertEquals("同一轮不动 Dock 编辑", 0, dockDesign.closed);
    }

    /**
     * 返回钮的判据（{@link LauncherBackRouter#hasOpenLayer()}）与
     * {@link LauncherBackRouter#handle()} 同源：编辑态开着就要显示按钮。
     *
     * <p>防的是「层开着却找不到按钮」——上一轮用户被困住的直接感受。
     */
    @Test
    public void hasOpenLayerSeesDesignerEdit() {
        Probe designer = new Probe();
        designer.open = true;
        LauncherBackRouter router = new LauncherBackRouter(new LauncherBackRouter.Layers(
                null, null,
                null, null,
                () -> designer.open, () -> designer.closed++,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null));

        assertTrue("层开着时返回钮该出现", router.hasOpenLayer());
        designer.open = false;
        assertFalse("编辑退出后返回钮该消失", router.hasOpenLayer());
    }

    /**
     *
     * <p>判据是 §4A.8.2 返回路径第 2 条：「带先收起（焦点回 Dock 最后一站，不掉到桌面）→
     * 再按 BACK 才走既有路由。<b>BACK 一次只做一件事</b>」。所以带与其它层同开时，
     * 一下 BACK 只能收带、不能同时把下面的层也收掉。
     */
    @Test
    public void alertBandRetractsBeforeAnythingElse() {
        Probe band = new Probe();
        Probe designer = new Probe();
        band.open = true;
        designer.open = true;

        LauncherBackRouter router = new LauncherBackRouter(new LauncherBackRouter.Layers(
                () -> band.open, () -> {
                    band.closed++;
                    band.open = false;      // 收掉之后下一次 BACK 才轮到别的层
                },
                null, null,
                () -> designer.open, () -> designer.closed++,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null));

        assertTrue("带在屏上时 BACK 必须被消费掉", router.handle());
        assertEquals("第一下只收带", 1, band.closed);
        assertEquals("第一下不许动编辑态", 0, designer.closed);

        assertTrue("第二下才收下一层", router.handle());
        assertEquals("第二下收编辑态", 1, designer.closed);
    }

    /**
     * 带不在屏上时它不占位：层清单里那一格不能把 BACK 吃掉。
     *
     * <p>防的是「带已收起，BACK 还是被吞掉一次」——那会让用户觉得返回键偶尔失灵。
     */
    /**
     *
     * <p>展开浮卡是盖在壁纸模式之上的浮层，它自己不收就会把 BACK 透给被它遗住的底层
     * （抽屉 / 全屏页 / 菜单），焦点直接从浮卡漏到看不见的地方。这里锁死「同开时
     * appContainer 先收」。
     */
    @Test
    public void appContainerCollapsesBeforeOtherOverlayLayers() {
        Probe appContainer = new Probe();
        Probe drawer = new Probe();
        Probe page = new Probe();
        appContainer.open = true;
        drawer.open = true;
        page.open = true;

        LauncherBackRouter.Layers layers = layersWith(drawer, page);
        layers.withAppContainer(() -> appContainer.open, () -> {
            appContainer.closed++;
            appContainer.open = false;
        });
        LauncherBackRouter router = new LauncherBackRouter(layers);

        assertTrue("浮卡开着时 BACK 必须被消费", router.handle());
        assertEquals("浮卡先收", 1, appContainer.closed);
        assertEquals("这一轮不动抽屉", 0, drawer.closed);
        assertEquals("这一轮不动全屏页", 0, page.closed);
    }

    /**
     * 只挂上抽屉与全屏页两层，其余层留空：用来验「谁先收」。
     *
     * <p>{@code Layers} 的 12 对入参依次是：告警带 / 重排 / 设计器 / Dock 设计 / 歌词 /
     * 菜单 / 快菜单 / 音量 / 引导 / 抽屉 / 全屏页 / 内嵌（共 24 个）。
     */
    private static LauncherBackRouter.Layers layersWith(Probe drawer, Probe page) {
        return new LauncherBackRouter.Layers(
                // 0..7：告警带（2）/ 重排（2）/ 设计器（2）/ Dock 设计（2）
                null, null, null, null, null, null, null, null,
                // 8..15：歌词（2）/ 菜单（2）/ 快菜单（2）/ 音量（2）
                null, null, null, null, null, null, null, null,
                // 16..17：引导（2）
                null, null,
                // 18..19：抽屉
                () -> drawer.open, () -> drawer.closed++,
                // 20..21：全屏页
                () -> page.open, () -> page.closed++,
                // 22..23：主机内嵌
                null, null);
    }

    @Test
    public void absentAlertBandDoesNotSwallowBack() {
        Probe band = new Probe();
        LauncherBackRouter router = new LauncherBackRouter(new LauncherBackRouter.Layers(
                () -> band.open, () -> band.closed++,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null));

        assertFalse("带不在屏上时没有任何层可收", router.handle());
        assertEquals(0, band.closed);
    }
}
