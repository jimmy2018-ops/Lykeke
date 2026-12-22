package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 *
 * <p>这个协议的价值全在「<b>action 名与 extra 键名逐字一致</b>」上：写错一位
 * 就永远收不到那条广播，而运行期发现不了（发现之前根本收不到）。
 * 所以本类第一组测试就是<b>把常量与协议字面量钉死</b> —— 它们不是可以改写的
 * 实现细节，是收发两端必须一致的通信标识。
 *
 * <p>第二组测的是解析判定：五条 action 都认、其它 action 一律不认、
 * 语音键候选表覆盖了实车私有码与标准码、媒体键私有码也认。
 *
 * <p>纯 JVM，不构造 Intent（Android 桩的 getter 恒返回默认值，凑假 Intent 只会
 * 让测试看起来过了而实际没验，口径同 {@link VendorMediaKeyReceiverTest}）。
 */
@RunWith(JUnit4.class)
public class EcarxKeyProtocolTest {

    // ---------------- action 名逐字钉死 ----------------

    @Test
    public void voiceActionIsTheObservedOne() {
        assertEquals("ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT",
                EcarxKeyProtocol.ACTION_VOICE);
    }

    @Test
    public void allFiveOemActionsMatchTheProtocol() {
        assertEquals("ecarx.intent.action.ECARX_KEY_CUSTOM_EVENT", EcarxKeyProtocol.ACTION_CUSTOM);
        assertEquals("ecarx.intent.action.ECARX_KEY_RSRC_EVENT", EcarxKeyProtocol.ACTION_SRC);
        assertEquals("ecarx.intent.action.ECARX_KEY_RCALL_EVENT", EcarxKeyProtocol.ACTION_CALL);
        assertEquals("ecarx.intent.action.ECARX_KEY_RMULTIFUNCTION_EVENT",
                EcarxKeyProtocol.ACTION_MULTI);
    }

    @Test
    public void extraNamesMatchTheProtocol() {
        assertEquals("ecarx.extra.ECARX_KEY_EVENT_TYPE", EcarxKeyProtocol.EXTRA_KEY_TYPE);
        assertEquals("ecarx.extra.ECARX_KEY_ACTION_TYPE", EcarxKeyProtocol.EXTRA_KEY_ACTION);
    }

    @Test
    public void actionTypeValuesAreClickZeroLongOne() {
        assertEquals(0, EcarxKeyProtocol.ACTION_TYPE_CLICK);
        assertEquals(1, EcarxKeyProtocol.ACTION_TYPE_LONG);
    }

    // ---------------- action 判定 ----------------

    @Test
    public void everyRegisteredActionIsRecognised() {
        for (String action : EcarxKeyProtocol.OEM_ACTIONS) {
            assertTrue("清单里注册的 action 必须被认出：" + action,
                    EcarxKeyProtocol.isOemAction(action));
        }
        assertEquals("清单必须恰好五条", 5, EcarxKeyProtocol.OEM_ACTIONS.length);
    }

    @Test
    public void standardMediaButtonIsNotAnOemAction() {
        assertFalse("标准 MEDIA_BUTTON 由 GlobalKeyReceiver 接，这条通道不许抢",
                EcarxKeyProtocol.isOemAction("android.intent.action.MEDIA_BUTTON"));
    }

    @Test
    public void unknownAndNullActionsAreRejected() {
        assertFalse(EcarxKeyProtocol.isOemAction(null));
        assertFalse(EcarxKeyProtocol.isOemAction(""));
        assertFalse(EcarxKeyProtocol.isOemAction("ecarx.intent.action.ECARX_KEY_UNKNOWN"));
        // 与白名单只差一个字符的近似名也必须不认（防止「差不多就行」的写法）
        assertFalse(EcarxKeyProtocol.isOemAction(
                "ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT2"));
    }

    // ---------------- 键码判定 ----------------

    @Test
    public void voiceKeyPrivateCodeIsRecognised() {
        assertTrue(EcarxKeyProtocol.isVoiceKey(EcarxKeyProtocol.KEY_VOICE_ASSIST_ECARX));
        assertEquals("实车私有码", 200231, EcarxKeyProtocol.KEY_VOICE_ASSIST_ECARX);
    }

    @Test
    public void voiceKeyCoversStandardAndVariantCodes() {
        int[] candidates = {231, 219, 84, 112, 400001, 108, 204};
        for (int code : candidates) {
            assertTrue("语音键候选码 " + code + " 必须被认出",
                    EcarxKeyProtocol.isVoiceKey(code));
        }
    }

    @Test
    public void nonVoiceKeysAreNotVoiceKeys() {
        assertFalse(EcarxKeyProtocol.isVoiceKey(0));
        assertFalse(EcarxKeyProtocol.isVoiceKey(87));
        assertFalse(EcarxKeyProtocol.isVoiceKey(88));
        assertFalse("播放/暂停不是语音键（它走媒体键转发）",
                EcarxKeyProtocol.isVoiceKey(85));
    }

    @Test
    public void mediaPrevAndNextRecognisePrivateCodes() {
        assertTrue(EcarxKeyProtocol.isMediaPrev(88));
        assertTrue(EcarxKeyProtocol.isMediaPrev(200088));
        assertTrue(EcarxKeyProtocol.isMediaNext(87));
        assertTrue(EcarxKeyProtocol.isMediaNext(200087));
        assertFalse(EcarxKeyProtocol.isMediaPrev(87));
        assertFalse(EcarxKeyProtocol.isMediaNext(88));
    }

    @Test
    public void handledCoversVoiceAndBothMediaKeys() {
        assertTrue(EcarxKeyProtocol.isHandled(200231));
        assertTrue(EcarxKeyProtocol.isHandled(200088));
        assertTrue(EcarxKeyProtocol.isHandled(200087));
        assertFalse("不认识的键放行，不猜它是什么", EcarxKeyProtocol.isHandled(3));
    }

    @Test
    public void onlyActionTypeOneIsLongPress() {
        assertTrue(EcarxKeyProtocol.isLongPress(EcarxKeyProtocol.ACTION_TYPE_LONG));
        assertFalse(EcarxKeyProtocol.isLongPress(EcarxKeyProtocol.ACTION_TYPE_CLICK));
        assertFalse("未知事件类型按单击处理（不猜）", EcarxKeyProtocol.isLongPress(7));
    }

    // ---------------- 与既有媒体键转发白名单的关系 ----------------

    /**
     * 私有方控码<b>不在</b>转发白名单的既有语义里：它们是厂商私码，不是标准
     * {@code KEYCODE_MEDIA_*}。转发白名单只认标准码，本协议自己认这两条私有码
     * （见 {@link EcarxKeyProtocol#isMediaPrev(int)} / {@link EcarxKeyProtocol#isMediaNext(int)}）。
     *
     * <p>这条把「协议自己的识别」与「系统标准码表」分开钉死：如果哪天有人把
     * 私有码往白名单里塞，就会连带改变系统媒体键的语义分类，那是第二份真相。
     */
    @Test
    public void ecarxPrivateMediaCodesAreNotStandardWhitelistCodes() {
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NONE,
                MediaKeyRelayPolicy.semanticOf(EcarxKeyProtocol.KEY_MEDIA_PREV_ECARX));
        assertEquals(MediaKeyRelayPolicy.SEMANTIC_NONE,
                MediaKeyRelayPolicy.semanticOf(EcarxKeyProtocol.KEY_MEDIA_NEXT_ECARX));
    }
}
