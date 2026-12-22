package com.lykeke.launcher.keys;

/**
 * 820A 方控广播协议（keys 包，纯常量 + 纯函数，零 Android import）。
 *
 * <p><b>它补的是什么</b>：本工程原有一条厂商通道 {@code hozon.intent.action.SWC_MEDIA_KEY}
 * （见 {@link VendorMediaKeyReceiver}），那是另一家 OEM 的方控协议。820A 车机上
 * 方控按键走的是 <b>ECARX 自己的有序广播</b>：{@code ecarx.intent.action.ECARX_KEY_*}，
 * 载荷不是 {@code KeyEvent}，而是两个整数 extra（键码 + 事件类型）。
 * 不接这条，820A 上按方控键我方<b>一个都收不到</b>。
 *
 * <p><b>本类只做解析，不做判定</b>：与 {@link VendorMediaKeyReceiver} 同一范式 ——
 * 把一条广播变成「键码 + 单击/长按」，之后怎么用归 {@link GlobalKeyRouter}。
 * 不在这里写任何「哪个键该干什么」的规则（那是 {@code KeyActionCatalog} 与
 * {@code CustomKeyManager} 的事），否则就成了第二份真相。
 *
 * <p><b>来源</b>：已存档的接口实读记录第 128 条（B 类样本，只取接口参数）。
 * 下面每一个 action 名、extra 键名、键码都是<b>收发两端必须逐字一致的通信协议标识</b>，
 * 不是可以改写的实现代码、也不是可以自拟的文案 —— 写错一位就永远收不到。
 * 本类不含参考工程的任何代码、结构或中文说明。
 */
public final class EcarxKeyProtocol {

    // ---------------- action ----------------

    /** 语音键（实车实测就是这条）。 */
    public static final String ACTION_VOICE = "ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT";

    /** 自定义键（{@code *} 键一类）。 */
    public static final String ACTION_CUSTOM = "ecarx.intent.action.ECARX_KEY_CUSTOM_EVENT";

    /** 音源键。 */
    public static final String ACTION_SRC = "ecarx.intent.action.ECARX_KEY_RSRC_EVENT";

    /** 接听 / 挂断键。 */
    public static final String ACTION_CALL = "ecarx.intent.action.ECARX_KEY_RCALL_EVENT";

    /** 多功能键。 */
    public static final String ACTION_MULTI = "ecarx.intent.action.ECARX_KEY_RMULTIFUNCTION_EVENT";

    /**
     * 需要注册进清单的五条 OEM 按键 action。
     *
     * <p>{@code ACTION_MEDIA_BUTTON} 不在这里：那是标准键，本工程
     * {@code GlobalKeyReceiver} 早就接过了，重复注册会让同一条键被收两次。
     */
    static final String[] OEM_ACTIONS = {
            ACTION_VOICE, ACTION_CUSTOM, ACTION_SRC, ACTION_CALL, ACTION_MULTI,
    };

    // ---------------- extra ----------------

    /** OEM 按键广播里承载键码的整数 extra 名。 */
    public static final String EXTRA_KEY_TYPE = "ecarx.extra.ECARX_KEY_EVENT_TYPE";

    /** OEM 按键广播里承载事件类型的整数 extra 名。 */
    public static final String EXTRA_KEY_ACTION = "ecarx.extra.ECARX_KEY_ACTION_TYPE";

    /** {@link #EXTRA_KEY_ACTION} 取值：单击。 */
    public static final int ACTION_TYPE_CLICK = 0;

    /** {@link #EXTRA_KEY_ACTION} 取值：长按（系统判定成立后才发）。 */
    public static final int ACTION_TYPE_LONG = 1;

    // ---------------- 键码 ----------------

    /** 语音键：实车私有码。 */
    public static final int KEY_VOICE_ASSIST_ECARX = 200231;

    /** 语音键：部分固件的另一个私有码。 */
    public static final int KEY_VOICE_ASSIST_FRONT = 400001;

    /** 上一曲：方控私有码。 */
    public static final int KEY_MEDIA_PREV_ECARX = 200088;

    /** 下一曲：方控私有码。 */
    public static final int KEY_MEDIA_NEXT_ECARX = 200087;

    /** 语音键候选码表（含 {@link android.view.KeyEvent} 的标准码）。 */
    private static final int[] VOICE_CODE_CANDIDATES = {
            KEY_VOICE_ASSIST_ECARX, 231, 219, 84, 112, KEY_VOICE_ASSIST_FRONT, 108, 204,
    };

    private EcarxKeyProtocol() {
    }

    /**
     * 这条 action 是不是本协议认识的 OEM 按键广播。
     *
     * @param action 广播 action；可为 null
     * @return true 表示该收
     */
    static boolean isOemAction(String action) {
        if (action == null) {
            return false;
        }
        for (String known : OEM_ACTIONS) {
            if (known.equals(action)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 键码是否语音键。
     *
     * <p><b>为什么是一张候选表而不是一个值</b>：实车实测的语音键私有码是
     * {@code 200231}，但不同固件上还有 {@code 400001}、标准 {@code KEYCODE_ASSIST}
     * 等几个变体 —— 都是「语音键」的同一个语义，只是编码不同。判据是「是不是这个语义」，
     * 不是「是不是这个数」。
     *
     * @param keyCode 键码
     * @return true 表示语音键
     */
    public static boolean isVoiceKey(int keyCode) {
        for (int candidate : VOICE_CODE_CANDIDATES) {
            if (candidate == keyCode) {
                return true;
            }
        }
        return false;
    }

    /**
     * 键码是否「上一曲」（含方控私有码）。
     *
     * @param keyCode 键码
     * @return true 表示上一曲
     */
    static boolean isMediaPrev(int keyCode) {
        return keyCode == 88 || keyCode == KEY_MEDIA_PREV_ECARX;
    }

    /**
     * 键码是否「下一曲」（含方控私有码）。
     *
     * @param keyCode 键码
     * @return true 表示下一曲
     */
    static boolean isMediaNext(int keyCode) {
        return keyCode == 87 || keyCode == KEY_MEDIA_NEXT_ECARX;
    }

    /**
     * 是否本协议认识的按键（语音键或媒体键）。
     *
     * @param keyCode 键码
     * @return true 表示能处理
     */
    static boolean isHandled(int keyCode) {
        return isVoiceKey(keyCode) || isMediaPrev(keyCode) || isMediaNext(keyCode);
    }

    /**
     * 事件类型 → 「是否长按」。
     *
     * <p>系统不提供双击：它把双击当两次单击发，双击由我方的
     * {@code KeyGestureHub} 按时序合成 —— 那是本工程既有的手势层，不在这里再写一遍。
     *
     * @param actionType {@link #EXTRA_KEY_ACTION} 的取值
     * @return true 表示长按
     */
    static boolean isLongPress(int actionType) {
        return actionType == ACTION_TYPE_LONG;
    }
}
