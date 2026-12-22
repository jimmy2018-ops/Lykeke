package com.lykeke.launcher.drive;

/**
 *
 * <p>{@link DriveModeController} 原来只维护一个本地开关（关动画），一行都没碰车控。
 * 本接口给业务侧一个「真的下发车机场景模式」的落点：能写就写，写不了就如实说
 * 写不了——<b>不假装成功</b>。
 *
 * <p><b>为什么不直接依赖 data 层实现</b>：{@code domain} 层只认接口，具体反射实现
 * （{@code data/EcarxScenemodWriter}）由 {@code domain/VehicleSignalSources} 工厂
 * 在能力门 {@code FEATURE_CAR_CONTROL} 判过后注入；非 820A 拿到 {@link #UNAVAILABLE}
 * （恒不可用，调用方退化为纯本地语义，不崩）。
 *
 * {@code EcarxAudioService.apk}）。只暴露驾驶模式相关的三个场景 + 关闭：
 * <ul>
 *   <li>{@link #SCENE_NONE} = 0（{@code PatSeld.NoSeld}，关闭驾驶模式）</li>
 *   <li>{@link #SCENE_ECO} = 10（{@code PatSeld.EcoPatseld}，经济模式）</li>
 *   <li>{@link #SCENE_KING} = 11（{@code PatSeld.KingPatseld}，尊享模式）</li>
 *   <li>{@link #SCENE_CUSTOM} = 12（{@code PatSeld.CustomizationPatseld}，自定义模式）</li>
 * </ul>
 * 别的场景（浪漫 / 宠物 / 洗车 等）不是驾驶模式，本接口不暴露，也不假借。
 */
public interface DriveSceneWriter {

    /** 无场景（关闭驾驶模式）。 */
    int SCENE_NONE = 0;

    /** 经济模式。 */
    int SCENE_ECO = 10;

    /** 尊享模式。 */
    int SCENE_KING = 11;

    /** 自定义模式。 */
    int SCENE_CUSTOM = 12;

    /** 失败原因：写通路未开启（拿不到车控场景服务）。 */
    String REASON_CHANNEL_CLOSED = "写通路未开启：本机拿不到车控场景服务";

    /** 失败原因：调用车控接口抛异常。 */
    String REASON_CALL_FAILED = "调用车控场景接口失败";

    /** 失败原因：车控回了非 SUCCEED 的 ApiResult。 */
    String REASON_REJECTED = "车控拒绝了这个场景";

    /** 失败原因：场景值不在驾驶模式范围内。 */
    String REASON_BAD_SCENE = "场景值不在驾驶模式范围内";

    /** 成功时 person 话原因占位。 */
    String REASON_OK = "已写入";

    /**
     * 本机是否真有这条写通路（Binder 拿得到 + manager 拿得到 + 写方法在）。
     *
     * <p>只读探测，不试写。
     *
     * @return true 表示可以尝试 {@link #writeScene(int)}
     */
    boolean isAvailable();

    /**
     * 写一个驾驶模式场景到车控。
     *
     * @param scene 场景值（只接受本接口暴露的四个值）
     * @return 结果；{@link Result#isOk()} 为真表示车控回了 SUCCEED
     */
    Result writeScene(int scene);

    /** 一次写的结果：成功或带人话原因失败。 */
    final class Result {

        private final boolean ok;
        private final String reason;

        private Result(boolean ok, String reason) {
            this.ok = ok;
            this.reason = reason;
        }

        /** 成功（车控真回了 SUCCEED）。 */
        public static Result ok() {
            return new Result(true, REASON_OK);
        }

        /** 失败 + 人话原因。 */
        public static Result fail(String reason) {
            return new Result(false, reason);
        }

        /** 是否真写成。 */
        public boolean isOk() {
            return ok;
        }

        /** 人话原因；成功时是 {@link #REASON_OK}。 */
        public String reason() {
            return reason;
        }
    }

    /**
     * 本批次默认源：本机没有车控场景写通路，任何写都如实回答失败。
     *
     * <p>这是「非 820A / 服务未起来」时的收口；调用方拿到它就该走纯本地语义，
     * 不假装写成功。
     */
    DriveSceneWriter UNAVAILABLE = new DriveSceneWriter() {
        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Result writeScene(int scene) {
            return Result.fail(REASON_CHANNEL_CLOSED);
        }
    };
}
