package com.lykeke.launcher.keys;

import android.content.Context;

import com.lykeke.launcher.dashboard.IDashboardMediaCast;
import com.lykeke.launcher.data.DimMediaCastClient;
import com.lykeke.launcher.data.MediaKeyRelayLink;
import com.lykeke.launcher.data.MediaSessionPicker;
import com.lykeke.launcher.domain.ICapabilityGate;

/**
 *
 * <p><b>为什么要有这个文件</b>：本工程的分层红线是「{@code keys/} 不 import
 * {@code data/}」与「UI 不直接 new data 类」。但 B1/B2 的两个实现都在 data 层
 * （{@code DimMediaCastClient} 要反射 OEM 类、{@code MediaKeyRelayLink} 要碰
 * {@code android.media.session}），而它们的消费方一个在 {@code keys/}
 * （方控转发）、一个在 {@code desktop/}（仪表卡）。
 *
 * <p>两条既有出口已经各有自己的工厂：{@link com.lykeke.launcher.domain.NaviClientFactory}
 * （导航 / 投屏）与 {@code domain/SettingsStores}（存储）。本类补上媒体这两条，
 * 形态与 {@code NaviClientFactory} 完全一致——<b>只做构造，不做生命周期</b>，
 * 能力判定与「支持才使用」仍归调用方。
 *
 * 装配代码各不到 20 行，分成两个文件只会多一个没人记得住的名字。
 *
 * <p><b>版本门在这里判一次</b>：{@code MediaSessionPicker} 的类只在 API 21+ 才有，
 * 所以 {@link #mediaKeyRelay(Context, ICapabilityGate)} 先问能力门再决定要不要
 * 加载那个类——API 19 车机上这一句之后什么都不加载。
 */
public final class MediaCapabilityFactory {

    private MediaCapabilityFactory() {
    }

    /**
     * 仪表多媒体卡客户端。
     *
     * <p>不看能力门：{@code DimInteraction} 在不在是<b>运行期反射</b>的结果，
     * 与系统版本无关（820A 与 E03 都高于 API 19，但装不装得上 OEM 类不一定）。
     * 客户端自己用 {@code isSupported()} 回答「这台机器有没有」，
     * 在这里提前判版本只会多一处可能判错的地方。
     *
     * @param context 任意 Context
     * @return 客户端；不支持时 {@code isSupported()} 为 false，调用方据此不接线
     */
    public static IDashboardMediaCast dashboardMediaCast(Context context) {
        return new DimMediaCastClient(context);
    }

    /**
     * 媒体键转发的会话通道。
     *
     * @param context 任意 Context
     * @param gate    能力门；null 时按「不支持」处理（宁可不转发，也不在 API 19 上加载
     *                不存在的类）
     * @return 会话通道；本机不支持时 null（{@link MediaKeyRelay} 对 null 视为「全部放行」）
     */
    public static MediaKeyRelay.SessionLink mediaKeyRelay(Context context, ICapabilityGate gate) {
        if (context == null || gate == null || !gate.can(ICapabilityGate.FEATURE_MEDIA_SESSION)) {
            return null;
        }
        return new MediaKeyRelayLink(context);
    }

    /**
     * 这个系统版本能不能查媒体会话（透传给 data 层，业务层不必认识
     * {@code android.media.session} 的门槛常量）。
     *
     * @param sdkInt 系统版本号
     * @return true 表示会话查询可用
     */
    public static boolean sessionQueryAvailable(int sdkInt) {
        return MediaSessionPicker.available(sdkInt);
    }
}
