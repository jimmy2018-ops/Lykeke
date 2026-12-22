package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.lykeke.launcher.data.VendorTargetRegistry;

/**
 *
 * <p>蓝牙音乐的真机行为拿不到（模拟器没装 {@code com.ecarx.btphone}，也没有 A2DP 源），
 * 所以这里只钉住三件<b>纯逻辑</b>能钉的事：
 * 真机能不能拉起蓝牙应用，属于**未验证**，不在本测试的证明范围内。
 */
public class BluetoothMusicTest {

    private static final int API_19 = 19;
    private static final int API_LOW = 10;

    /** 桩：只有给的这些包能拉起。 */
    private static MusicApps.InstalledQuery queryOf(final String... launchable) {
        return new MusicApps.InstalledQuery() {
            @Override
            public boolean canLaunch(String packageName) {
                for (String p : launchable) {
                    if (p.equals(packageName)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    @Test
    public void a2dpConnectedAndBtPhoneInstalledIsReady() {
        assertEquals(BluetoothMusic.READY,
                BluetoothMusic.availability(true, true, API_19));
    }

    @Test
    public void btPhoneMissingIsNeedsBtPhoneEvenWhenConnected() {
        assertEquals(BluetoothMusic.NEEDS_BT_PHONE,
                BluetoothMusic.availability(true, false, API_19));
    }

    @Test
    public void notConnectedIsUnavailableEvenWhenBtPhoneInstalled() {
        assertEquals(BluetoothMusic.UNAVAILABLE,
                BluetoothMusic.availability(false, true, API_19));
    }

    @Test
    public void tooOldSystemIsUnavailable() {
        assertEquals(BluetoothMusic.UNAVAILABLE,
                BluetoothMusic.availability(true, true, API_LOW));
    }

    @Test
    public void onlyReadyTakesPriority() {
        assertTrue(BluetoothMusic.takesPriority(BluetoothMusic.READY));
        assertFalse(BluetoothMusic.takesPriority(BluetoothMusic.NEEDS_BT_PHONE));
        assertFalse(BluetoothMusic.takesPriority(BluetoothMusic.UNAVAILABLE));
        assertFalse(BluetoothMusic.takesPriority(999));
    }

    @Test
    public void describeNeverThrowsOnUnknownValue() {
        assertEquals("READY", BluetoothMusic.describe(BluetoothMusic.READY));
        assertEquals("NEEDS_BT_PHONE", BluetoothMusic.describe(BluetoothMusic.NEEDS_BT_PHONE));
        assertEquals("UNAVAILABLE", BluetoothMusic.describe(BluetoothMusic.UNAVAILABLE));
        assertNotNull(BluetoothMusic.describe(77));
    }

    @Test
    public void btPhoneWinsWhenItIsLaunchable() {
        MusicApps.InstalledQuery q = queryOf(
                BluetoothMusic.BT_PHONE_PACKAGE, "com.tencent.qqmusic");
        assertEquals(BluetoothMusic.BT_PHONE_PACKAGE,
                MusicApps.firstInstalled(q, true));
    }

    @Test
    public void withoutBluetoothFirstTheOrderIsUnchanged() {
        MusicApps.InstalledQuery q = queryOf(
                BluetoothMusic.BT_PHONE_PACKAGE, "com.tencent.qqmusic");
        assertEquals("com.tencent.qqmusic", MusicApps.firstInstalled(q, false));
        assertEquals("com.tencent.qqmusic", MusicApps.firstInstalled(q));
    }

    @Test
    public void bluetoothFirstFallsBackToNormalOrderWhenBtPhoneMissing() {
        MusicApps.InstalledQuery q = queryOf("com.netease.cloudmusic");
        assertEquals("com.netease.cloudmusic", MusicApps.firstInstalled(q, true));
    }

    @Test
    public void bluetoothFirstWithNothingInstalledReturnsNull() {
        assertEquals(null, MusicApps.firstInstalled(queryOf(), true));
        assertEquals(null, MusicApps.firstInstalled(null, true));
    }

    /** 静态守卫：蓝牙包名必须在通知监听白名单里，否则蓝牙在播时桌面显示不出歌名。 */
    @Test
    public void btPhonePackageIsWhitelistedForNotifications() {
        assertTrue(PlayingListener.isMusicPackage(BluetoothMusic.BT_PHONE_PACKAGE));
        // 原来的 14 个包名一个都不能少
        String[] legacy = {
                "com.tencent.qqmusic", "com.tencent.qqmusiccar",
                "com.netease.cloudmusic", "com.netease.cloudmusic.car",
                "com.kugou.android", "com.kugou.android.auto",
                "cn.kuwo.player", "cn.kuwo.timewidget", "com.xiami.fm",
                "com.android.music", "com.android.mediacenter",
                "com.ecarx.music", VendorTargetRegistry.PKG_VENDOR_A_WEBVIEW,
        };
        for (String pkg : legacy) {
            assertTrue("白名单丢了 " + pkg, PlayingListener.isMusicPackage(pkg));
        }
    }
}
