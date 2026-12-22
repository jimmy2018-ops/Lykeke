package com.lykeke.launcher.keepalive;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Test;

/**
 * 覆盖安装广播接收器单测（纯 JVM）。
 *
 * <p>本工程只有 JUnit 4，没有 Robolectric：{@code Intent} 在单测里是返回默认值的桩
 * （{@code getAction()} 恒为 null），真造一个 {@code Context} 去跑 {@code onReceive}
 * 只会测出「桩不工作」。所以按派单书 §5 的推荐做法，测的是被抽出来的 action 判定——
 * 「是不是 MY_PACKAGE_REPLACED」，这正是本类唯一的判断逻辑；真正的转接动作
 * （KeepAliveController / TaskScheduler）在真机上由系统触发，见 ARCHITECTURE 的设备验证节。
 */
public class PackageReplacedReceiverTest {

    @Test
    public void nullIntentIsNotPackageReplaced() {
        assertFalse(PackageReplacedReceiver.isPackageReplaced(null));
    }

    @Test
    public void nullActionIsNotPackageReplaced() {
        assertFalse(PackageReplacedReceiver.isPackageReplacedAction(null));
        assertFalse(PackageReplacedReceiver.isPackageReplacedAction(""));
    }

    @Test
    public void onlyMyPackageReplacedActionAccepted() {
        assertTrue(PackageReplacedReceiver.isPackageReplacedAction(
                PackageReplacedReceiver.ACTION_MY_PACKAGE_REPLACED));
        assertFalse("系统里另一个相似名不能认", PackageReplacedReceiver.isPackageReplacedAction(
                "android.intent.action.PACKAGE_REPLACED"));
        assertFalse("开机广播归 KeepAliveReceiver，别在这里双触发",
                PackageReplacedReceiver.isPackageReplacedAction(Intent.ACTION_BOOT_COMPLETED));
        assertFalse(PackageReplacedReceiver.isPackageReplacedAction(
                "com.lykeke.launcher.action.KEEPALIVE_CHECK"));
    }

    @Test
    public void actionConstantMatchesPlatformString() {
        // 写死平台字符串：常量若被改成自定义串，清单里那条 intent-filter 就再也匹配不上了
        assertTrue("android.intent.action.MY_PACKAGE_REPLACED".equals(
                PackageReplacedReceiver.ACTION_MY_PACKAGE_REPLACED));
    }

    @Test
    public void repeatedBroadcastsAreIdempotent() {
        // 连续多次判定必须给出同一结论：本类不带任何跨调用状态
        for (int i = 0; i < 5; i++) {
            assertTrue(PackageReplacedReceiver.isPackageReplacedAction(
                    PackageReplacedReceiver.ACTION_MY_PACKAGE_REPLACED));
            assertFalse(PackageReplacedReceiver.isPackageReplaced(null));
        }
    }

    @Test
    public void caseSensitiveComparison() {
        assertFalse("action 比对区分大小写，不做模糊匹配",
                PackageReplacedReceiver.isPackageReplacedAction(
                        "android.intent.action.my_package_replaced"));
        assertFalse("首尾空白不放过",
                PackageReplacedReceiver.isPackageReplacedAction(
                        " " + PackageReplacedReceiver.ACTION_MY_PACKAGE_REPLACED));
    }
}
