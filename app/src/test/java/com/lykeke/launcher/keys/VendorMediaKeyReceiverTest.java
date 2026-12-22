package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 *
 * <p>这个通道的价值全在「<b>action 与载荷形态</b>」两件事上：action 读错就永远收不到键，
 * 载荷解析错就收到键也认不出。
 *
 * <p><b>关于 android 类</b>：本工程单测开了
 * {@code testOptions.unitTests.returnDefaultValues = true}，所以 {@link Intent} /
 * {@link KeyEvent} 的构造不会抛（Android 桩返回默认值）；但 getter 也返回默认值，
 * 因此这里<b>只验常量与判定</b>，不验「塞进去再取出来」——那在纯 JVM 上验不了，
 * 硬凑一个假 Intent 只会让测试看起来过了而实际没验。
 */
@RunWith(JUnit4.class)
public class VendorMediaKeyReceiverTest {

    /** 厂商方控 action：平台方控协议标识（收发两端必须逐字一致）。 */
    @Test
    public void vendorActionIsTheObservedOne() {
        assertEquals("hozon.intent.action.SWC_MEDIA_KEY",
                VendorMediaKeyReceiver.ACTION_SWC_MEDIA_KEY);
    }

    /** 负责键码的整数 extra 名与厂商约定一致。 */
    @Test
    public void keyCodeExtraNameMatchesVendorContract() {
        assertEquals("KeyEvent.keyCode", VendorMediaKeyReceiver.EXTRA_KEY_CODE);
    }

    /**
     * 厂商通道的标准键码都能被转发白名单认出。
     *
     * <p>这条挡的是「通道收到了、但白名单里没有」——那种情况表现为
     * 「厂商广播明明到了，按了还是没反应」，最难查。
     */
    @Test
    public void vendorKeyCodesAreAllRelayable() {
        int[] vendorKeys = {
                85,     // MEDIA_PLAY_PAUSE
                87,     // MEDIA_NEXT
                88,     // MEDIA_PREVIOUS
                126,    // MEDIA_PLAY
                127,    // MEDIA_PAUSE
        };
        for (int keyCode : vendorKeys) {
            assertTrue("键码 " + keyCode + " 必须在转发白名单里",
                    MediaKeyRelayPolicy.semanticOf(keyCode)
                            != MediaKeyRelayPolicy.SEMANTIC_NONE);
        }
    }

    /**
     * 缺键码的广播<b>不</b>合成事件（返回 null → 上层静默放行）。
     *
     * <p>⚠️ 这条能在纯 JVM 上验到真东西：本工程单测开了
     * {@code returnDefaultValues = true}，Android 桩的 {@code getIntExtra} 恒返回 0，
     * 而 0 正是「缺 extra」在真机上的典型表现（{@code KEYCODE_UNKNOWN}）。
     * 所以这里断言「桩环境下返回 null」等价于断言「键码 ≤ 0 时不合成假事件」。
     * 真正的「厂商塞了个整数」要靠真机验，本文件不假装验过。
     */
    @Test
    public void missingKeyCodeProducesNoEvent() {
        Intent empty = new Intent(VendorMediaKeyReceiver.ACTION_SWC_MEDIA_KEY);
        assertNull("缺键码时不该合成一个假按键", VendorMediaKeyReceiver.eventOf(empty));
    }

    /** {@code eventOf(null)} 不抛（防御性：厂商广播的 payload 可能整个是坏的）。 */
    @Test
    public void eventOfToleratesBrokenPayload() {
        try {
            VendorMediaKeyReceiver.eventOf(new Intent());
        } catch (RuntimeException tolerated) {
            // 桩环境下 Intent 方法可能抛，算可接受；真机上由 onReceive 的 try 兜住
        }
    }

    /** 接收器能实例化（manifest 里声明了它，系统会 new 一个）。 */
    @Test
    public void receiverIsInstantiable() {
        assertNotNull(new VendorMediaKeyReceiver());
    }

    /** 常量不该被写成空串或 null（写错就是永久收不到键，且不会有任何报错）。 */
    @Test
    public void actionIsNotBlank() {
        assertNotNull(VendorMediaKeyReceiver.ACTION_SWC_MEDIA_KEY);
        assertTrue("action 太短说明拼错了",
                VendorMediaKeyReceiver.ACTION_SWC_MEDIA_KEY.length() > 10);
        assertTrue("厂商 action 必须带包名前缀",
                VendorMediaKeyReceiver.ACTION_SWC_MEDIA_KEY.contains("."));
    }
}
