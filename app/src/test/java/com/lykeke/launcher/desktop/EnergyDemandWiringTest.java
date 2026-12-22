package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么要静态断言</b>：{@code WallpaperModeView} 是 {@code FrameLayout}，
 * 纯 JVM 上起不来（本工程无 Robolectric，也没有设备）。而这一半的错法恰好都是
 * <b>编译期看不见</b>的：</p>
 * <ul>
 *   <li>只改了 {@code EnergyHost}，视图侧压根没记账 → 冷启动进壁纸模式的用户照旧空白；</li>
 *   <li>记了账但记在编辑回调上 → 编辑态退出的重绘与排布收敛都不经过编辑动作，需求永远是旧值；</li>
 *   <li>摘挂时不清账 → 线程被已销毁的视图钉住，进程活多久跑多久，
 *       而且 {@code release()} 永远等不到调用，厂商 PHEV 回调整机泄漏。</li>
 * </ul>
 *
 * <p>需求记账本身的分支（出厂 / 打开 / 关掉 / 进出车辆模式 / release 次数 / 线程唯一）
 * 由 {@link EnergyHostDemandTest} 用真线程验，本类只钉「视图这一侧真的接上了」。
 */
public class EnergyDemandWiringTest {

    private static final String MODE =
            "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java";
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/EnergyHost.java";

    /** 显隐变化处必须真的把需求报给驱动器。 */
    @Test
    public void theModeViewReportsDemandFromRealVisibility() throws Exception {
        String mode = read(MODE);
        assertTrue("必须调 setWallpaperDemand",
                mode.contains("EnergyHost.get(getContext()).setWallpaperDemand("));
        assertTrue("能量那一路只看能量小卡自己（与里程那一路解耦）",
                mode.contains("isShown(energyTile)"));
    }

    /** 记账点必须挂在 applyTile 的显隐收口上，而不是只挂在编辑回调里。 */
    @Test
    public void demandIsRecomputedInTheVisibilitySink() throws Exception {
        String mode = read(MODE);
        int applyTile = mode.indexOf("private void applyTile(View tile, String tileId, boolean contentOn)");
        assertTrue("applyTile 必须存在", applyTile > 0);
        int methodEnd = mode.indexOf("\n    }", applyTile);
        int guard = mode.indexOf("if (tile == energyTile) {", applyTile);
        int recompute = mode.indexOf("syncEnergyDemand();", applyTile);
        assertTrue("只有能量小卡变了才重算（其余磁贴不必每次都问一遍）",
                guard > applyTile && guard < methodEnd);
        assertTrue("applyTile 里必须在显隐落地后重算能量需求",
                recompute > guard && recompute < methodEnd);
    }

    /** 视图摘下时必须把需求销掉，否则线程被销毁的视图钉住、release 永不到来。 */
    @Test
    public void detachingClearsTheDemand() throws Exception {
        String mode = read(MODE);
        int detach = mode.indexOf("protected void onDetachedFromWindow()");
        assertTrue("必须有 onDetachedFromWindow", detach > 0);
        int clear = mode.indexOf("EnergyHost.get(getContext()).setWallpaperDemand(false)", detach);
        int methodEnd = mode.indexOf("super.onDetachedFromWindow();", detach);
        assertTrue("摘下时必须清账，且清在 super 之前", clear > detach && clear < methodEnd);
        assertTrue("摘下后要真的把绑定也解开（既有两步都不能漏）",
                mode.indexOf("EnergyHost.get(getContext()).unbind(energyTile);", detach) > detach);
    }

    /** 出厂态（小卡隐藏）挂载：挂载时按真显隐记一次，记出来必须是 false。 */
    @Test
    public void attachingRecordsTheFactoryState() throws Exception {
        String mode = read(MODE);
        int attach = mode.indexOf("protected void onAttachedToWindow()");
        int recompute = mode.indexOf("syncEnergyDemand();", attach);
        int methodEnd = mode.indexOf("protected void onDetachedFromWindow()", attach);
        assertTrue("挂载后要按当前真显隐记一次账（重挂时不会沿用摘除前留下的 false/true）",
                recompute > attach && recompute < methodEnd);
    }

    /**
     * 车辆模式那两条调用点一字未动：本轮只许改驱动器的语义，不许改调用方。
     *
     * <p>顺带钉住「{@code start()} 仍是全工程唯一的车辆模式入口」——
     * 若有人图省事在壁纸模式里直接调 {@code start()}，冷启动就会起 5 秒轮询，撞极简启动约定。
     */
    @Test
    public void theVehicleModeCallSitesAreUnchanged() throws Exception {
        String vehicle = read("app/src/main/java/com/lykeke/launcher/desktop/VehicleModeView.java");
        assertTrue("进车辆模式仍然是 bind + start",
                vehicle.contains("EnergyHost.get(getContext()).bind(vehicleCard());")
                        && vehicle.contains("EnergyHost.get(getContext()).start();"));
        assertTrue("退车辆模式仍然是 stop + unbind",
                vehicle.contains("EnergyHost.get(getContext()).stop();")
                        && vehicle.contains("EnergyHost.get(getContext()).unbind();"));
        assertFalse("不许把 start 改成某个带副作用的新名字（调用语义是边界）",
                vehicle.contains("EnergyHost.get(getContext()).setVehicleDemand("));

        String mode = read(MODE);
        assertFalse("壁纸模式不许直接 start：要不要花电只由需求记账决定",
                mode.contains("EnergyHost.get(getContext()).start()"));
    }

    /** 驱动器的两路账各自独立：start / stop 只碰车辆那一路。 */
    @Test
    public void theHostAccountsEachRouteSeparately() throws Exception {
        String host = read(HOST);
        int start = host.indexOf("void start() {");
        int startEnd = host.indexOf("\n    }", start);
        String startBody = host.substring(start, startEnd);
        assertTrue("start() 只记车辆那一路", startBody.contains("vehicleDemand = true;"));
        assertFalse("start() 不许直接起线程（线程归 sync 裁决）", startBody.contains("startPolling();"));
        assertFalse("start() 不许碰壁纸那一路", startBody.contains("wallpaperDemand"));

        int stop = host.indexOf("void stop() {");
        int stopEnd = host.indexOf("\n    }", stop);
        String stopBody = host.substring(stop, stopEnd);
        assertTrue("stop() 只销车辆那一路", stopBody.contains("vehicleDemand = false;"));
        assertFalse("stop() 不许直接停线程——壁纸小卡可能还看得见", stopBody.contains("stopPolling();"));
        assertFalse("stop() 更不许直接 release（还有一方要时释放＝提前解注册）",
                stopBody.contains("release()"));

        assertTrue("裁决的判据就一句：两路取或",
                host.contains("boolean want = vehicleDemand || wallpaperDemand;"));
    }

    /**
     * {@code release()} 必须落在「线程真停」那一条唯一路径上，且只在那里。
     *
     * <p>这条是静态侧的安全带：把 release 挪进 {@code stop()} 就会在还有壁纸需求时解注册；
     * 挪进 {@code pollLoop} 的 finally 则会随线程反复进出多次解注册。
     */
    @Test
    public void releaseOnlyHappensOnTheSingleStopPath() throws Exception {
        String host = read(HOST);
        int stopPolling = host.indexOf("private void stopPolling() {");
        assertTrue("必须有 stopPolling", stopPolling > 0);
        int methodEnd = host.indexOf("\n    }", stopPolling);
        assertTrue("release() 要在 stopPolling 里",
                host.indexOf("current.release();", stopPolling) > stopPolling
                        && host.indexOf("current.release();", stopPolling) < methodEnd);

        int sync = host.indexOf("private synchronized void sync() {");
        int syncEnd = host.indexOf("\n    }", sync);
        String syncBody = host.substring(sync, syncEnd);
        assertTrue("只有「不要且在跑」这一支才停（其余三支不许走到 release）",
                syncBody.contains("} else if (!want && running) {")
                        && syncBody.contains("stopPolling();"));
    }

    // ---------------- 工具 ----------------

    private static String read(String path) throws Exception {
        java.io.File file = new java.io.File(repoRoot(), path);
        assertTrue("找不到文件：" + path, file.isFile());
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 工程根：从当前目录往上找 {@code settings.gradle}（单测的工作目录随任务而变）。 */
    private static java.io.File repoRoot() {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new java.io.File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new java.io.File(".").getAbsoluteFile();
    }
}
