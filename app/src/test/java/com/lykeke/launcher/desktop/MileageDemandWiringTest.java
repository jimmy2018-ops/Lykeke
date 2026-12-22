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
 *   <li>只改了 {@code MileageHost}，视图侧压根没记账 → 冷启动进壁纸模式的用户照旧空白；</li>
 *   <li>记了账但记在编辑回调上 → 组合卡从一段涨到两段时不经过编辑动作，需求永远是旧值；</li>
 *   <li>摘挂时不清账 → 线程被已销毁的视图钉住，进程活多久跑多久。</li>
 * </ul>
 *
 * <p>需求记账本身的四条分支（8~12 条）由 {@link MileageHostDemandTest} 用真线程验，
 * 本类只钉「视图这一侧真的接上了」。
 */
public class MileageDemandWiringTest {

    private static final String MODE =
            "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java";
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/MileageHost.java";

    /** 显隐变化处必须真的把需求报给驱动器，且口径是「两块任一块可见」。 */
    @Test
    public void theModeViewReportsDemandFromRealVisibility() throws Exception {
        String mode = read(MODE);
        assertTrue("必须调 setWallpaperDemand",
                mode.contains("MileageHost.get(getContext()).setWallpaperDemand("));
        assertTrue("两块里程消费方必须都参与判定（里程小磁贴 / 组合卡）",
                mode.contains("isShown(mileageTile) || isShown(combinedCard)"));
    }

    /** 记账点必须挂在 applyTile 的显隐收口上，而不是只挂在编辑回调里。 */
    @Test
    public void demandIsRecomputedInTheVisibilitySink() throws Exception {
        String mode = read(MODE);
        int applyTile = mode.indexOf("private void applyTile(View tile, String tileId, boolean contentOn)");
        int recompute = mode.indexOf("syncMileageDemand();", applyTile);
        int methodEnd = mode.indexOf("\n    }", applyTile);
        assertTrue("applyTile 必须存在", applyTile > 0);
        assertTrue("applyTile 里必须在显隐落地后重算需求", recompute > applyTile && recompute < methodEnd);
        assertTrue("只对两块里程磁贴重算（其余磁贴不必每次都问一遍）",
                mode.contains("if (tile == mileageTile || tile == combinedCard) {"));

        // 组合卡内容态变化走 syncCombinedCard → applyTile，因此这条路径也被覆盖；
        // 若有人把 hasContent 的判定绕开 applyTile 直接 setVisibility，这里会失守。
        int syncCombined = mode.indexOf("private void syncCombinedCard()");
        int tail = mode.indexOf("applyTile(combinedCard", syncCombined);
        assertTrue("组合卡内容态变化仍要经过 applyTile（需求因此跟着变）",
                syncCombined > 0 && tail > syncCombined);
    }

    /** 视图摘下时必须把需求销掉，否则线程被销毁的视图钉住。 */
    @Test
    public void detachingClearsTheDemand() throws Exception {
        String mode = read(MODE);
        int detach = mode.indexOf("protected void onDetachedFromWindow()");
        assertTrue("必须有 onDetachedFromWindow", detach > 0);
        int clear = mode.indexOf("setWallpaperDemand(false)", detach);
        int methodEnd = mode.indexOf("super.onDetachedFromWindow();", detach);
        assertTrue("摘下时必须清账，且清在 super 之前", clear > detach && clear < methodEnd);
        assertTrue("摘下后要真的把绑定也解开（既有两步都不能漏）",
                mode.indexOf("MileageHost.get(getContext()).unbind(combinedCard);", detach) > detach);
    }

    /** 出厂态（两块都隐藏）挂载：挂载时按真显隐记一次，记出来必须是 false。 */
    @Test
    public void attachingRecordsTheFactoryState() throws Exception {
        String mode = read(MODE);
        int attach = mode.indexOf("protected void onAttachedToWindow()");
        int recompute = mode.indexOf("syncMileageDemand();", attach);
        int methodEnd = mode.indexOf("protected void onDetachedFromWindow()", attach);
        assertTrue("挂载后要按当前真显隐记一次账（重挂时不会沿用摘除前留下的 false/true）",
                recompute > attach && recompute < methodEnd);
    }

    /** 车辆模式那两条调用点一字未动：追裁只许改驱动器的语义，不许改调用方。 */
    @Test
    public void theVehicleModeCallSitesAreUnchanged() throws Exception {
        String vehicle = read("app/src/main/java/com/lykeke/launcher/desktop/VehicleModeView.java");
        assertTrue("进车辆模式仍然是 bind + start",
                vehicle.contains("MileageHost.get(getContext()).bind(vehicleCard());")
                        && vehicle.contains("MileageHost.get(getContext()).start();"));
        assertTrue("退车辆模式仍然是 stop + unbind",
                vehicle.contains("MileageHost.get(getContext()).stop();")
                        && vehicle.contains("MileageHost.get(getContext()).unbind();"));
        assertFalse("不许把 start 改成某个带副作用的新名字（调用语义是裁决的边界）",
                vehicle.contains("MileageHost.get(getContext()).setVehicleDemand("));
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
        assertFalse("stop() 不许直接停线程——壁纸组合卡可能还看得见", stopBody.contains("stopPolling();"));

        assertTrue("裁决的判据就一句：两路取或",
                host.contains("boolean want = vehicleDemand || wallpaperDemand;"));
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
