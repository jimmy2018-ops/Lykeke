package com.lykeke.launcher.pip;

/**
 * 「这台车机能把别的应用嵌到多深」的三档判定（纯函数，零 Android import）。
 *
 * <p><b>为什么需要三档，而不是一句「支持 / 不支持」</b>：虚拟屏这条路要三样平台能力，
 * 三样不是同一个版本进来的（证据全部取自
 * {@code $ANDROID_HOME/platforms/android-34/data/api-versions.xml}）：
 * <table>
 *   <tr><th>API</th><th>拿到了什么</th><th>能做什么</th></tr>
 *   <tr><td>&lt;21</td><td>{@code VirtualDisplay} 类在（19），但 {@code resize} /
 *       {@code VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR} 要到 21</td><td>什么都做不了</td></tr>
 *   <tr><td>21~25</td><td>{@code createVirtualDisplay} + {@code resize} 齐了</td>
 *       <td><b>只能把自己的内容</b>（{@code Presentation}）投到那块屏上</td></tr>
 *   <tr><td>26+</td><td>{@code ActivityOptions#setLaunchDisplayId} 也齐了</td>
 *       <td><b>能把别的应用</b>起在那块屏上</td></tr>
 * </table>
 *
 * <p><b>为什么 19~20 判「不支持」而不是「凑合试一下」</b>：19 上建出来的屏改不了尺寸
 * （{@code resize} 不存在），一旦我们的卡片在运行期变宽变高，画面就再也不会跟着变，
 * 用户看到的是一块被拉糊的静止画面。宁可在界面上置灰并说清原因，
 * 也不要给一条「看起来能用、动一下就废」的路——降级交给既有的浮窗 / 全屏兜底。
 *
 * <p><b>与能力门的分工</b>：能力门 {@code ICapabilityGate#FEATURE_VIRTUAL_DISPLAY} 只回答
 * 「能不能建屏」（21+，一个布尔）；本类回答「建出来能装谁」（三档）。两者门口径一致、
 * 职责不重叠：门是开关，本类是路牌。
 */
public final class VirtualDisplayTier {

    /** 19~20：建不了能用的虚拟屏，必须整块置灰。 */
    public static final int TIER_UNSUPPORTED = 0;

    /** 21~25：建得出虚拟屏，但只能投本工程自己的内容（{@code Presentation}）。 */
    public static final int TIER_SELF_CONTENT = 1;

    /** 26+：能把别的应用起在虚拟屏上（{@code setLaunchDisplayId}）。 */
    public static final int TIER_FOREIGN_APP = 2;

    /** 建虚拟屏的最低系统版本（{@code VirtualDisplay#resize} 的 since）。 */
    public static final int MIN_CREATE = 21;

    /** 把别的应用起在指定显示上的最低系统版本（{@code setLaunchDisplayId} 的 since）。 */
    public static final int MIN_LAUNCH_DISPLAY_ID = 26;

    private static final String REASON_UNSUPPORTED =
            "本车机系统版本较低，建不出虚拟屏，这类内嵌用不了";
    private static final String REASON_SELF =
            "本车机能把画面投到虚拟屏，但装不进别的应用";
    private static final String REASON_FOREIGN = "本车机能把别的应用嵌进来";

    private VirtualDisplayTier() {
    }

    /**
     * 按系统版本给出档位。
     *
     * @param sdkInt {@code Build.VERSION.SDK_INT}；调用方从能力门或平台层把值传进来
     * @return {@link #TIER_UNSUPPORTED} / {@link #TIER_SELF_CONTENT} / {@link #TIER_FOREIGN_APP}
     */
    public static int of(int sdkInt) {
        if (!canCreate(sdkInt)) {
            return TIER_UNSUPPORTED;
        }
        return canEmbedForeignApp(sdkInt) ? TIER_FOREIGN_APP : TIER_SELF_CONTENT;
    }

    /**
     * 这个版本能不能建出一块<b>能跟着变尺寸</b>的虚拟屏。
     *
     * @param sdkInt 系统版本
     * @return true 表示 21 及以上
     */
    public static boolean canCreate(int sdkInt) {
        return sdkInt >= MIN_CREATE;
    }

    /**
     * 这个版本能不能把<b>别的应用</b>起在虚拟屏上。
     *
     * @param sdkInt 系统版本
     * @return true 表示 26 及以上
     */
    public static boolean canEmbedForeignApp(int sdkInt) {
        return sdkInt >= MIN_LAUNCH_DISPLAY_ID;
    }

    /**
     * 这一档的人话说明（贴到界面上给用户看，不含 API / SDK 字样）。
     *
     * @param tier {@link #of(int)} 的返回值
     * @return 非空说明文案
     */
    public static String reasonOf(int tier) {
        if (tier == TIER_FOREIGN_APP) {
            return REASON_FOREIGN;
        }
        if (tier == TIER_SELF_CONTENT) {
            return REASON_SELF;
        }
        return REASON_UNSUPPORTED;
    }

    /**
     * 这一档能不能真的把「目标应用」嵌进来（而不是只投自己的内容）。
     *
     * @param tier 档位
     * @return true 仅当 {@link #TIER_FOREIGN_APP}
     */
    public static boolean canEmbedAppOf(int tier) {
        return tier == TIER_FOREIGN_APP;
    }
}
