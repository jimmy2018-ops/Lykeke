package com.lykeke.launcher.camera360;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import com.lykeke.launcher.data.ParkingState;

/**
 * 原车信号广播监听器。
 * 捕获档位广播并交由 Camera360Controller 进行倒车信号防抖与状态流转。
 *
 * {@code RADAR}，值为 true 即触发）：雷达图形是倒车/低速行驶时叠加在环影上的画面，
 * 它出现往往意味着用户正要看影像，所以与档位走同一个入口、同一条防抖管线。
 */
public class CarSignalReceiver extends BroadcastReceiver {

    /**
     * 原车档位广播的 action（领克）。
     *
     * 这是<b>原车系统发出的广播标识</b>，我们只是接收方：改掉它就收不到原车档位信号，
     * 倒车环影、档位联动全部失效。它不是「本软件的自称」，而是「别人的协议名」。
     */
    public static final String ACTION_LYNKCO_GEAR = "com.lynkco.action.GEAR_CHANGED";
    public static final String ACTION_GEELY_GEAR = "com.geely.action.GEAR_CHANGED";
    public static final String ACTION_ECARX_GEAR = "com.ecarx.action.GEAR_CHANGED";
    public static final String ACTION_ECARX_INTENT_GEAR = "com.ecarx.intent.action.GEAR";

    /** 雷达图形出现：extras 里认这两个布尔键（大小写两种写法都见过，两个都收）。 */
    public static final String EXTRA_RADAR = "radar";

    /** 雷达图形出现：全大写写法。 */
    public static final String EXTRA_RADAR_UPPER = "RADAR";

    private final ICamera360Controller controller;

    public CarSignalReceiver() {
        this.controller = null;
    }

    public CarSignalReceiver(ICamera360Controller controller) {
        this.controller = controller;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getAction();
        if (action == null) {
            return;
        }
        Bundle extras = intent.getExtras();
        if (extras == null) {
            return;
        }
        ICamera360Controller target = controller != null ? controller
                : Camera360Controller.getInstance(context);
        // 雷达先判：同一条广播可能既报档位又报雷达，两件事各做一次，互不吞掉
        if (parseRadar(extras)) {
            target.onRadarAppeared();
        }
        String gear = parseGear(extras);
        if (gear != null && !gear.isEmpty()) {
            // 这条静态桥只收一个档位字符串，不入库、不落盘，见 data/ParkingState。
            ParkingState.observe(gear);
            target.onGearChanged(gear);
        }
    }

    public static String parseGear(Bundle extras) {
        if (extras == null) {
            return null;
        }
        String[] keys = {"gear", "GEAR", "gear_state", "gear_level"};
        for (String k : keys) {
            if (extras.containsKey(k)) {
                Object val = extras.get(k);
                if (val instanceof String) {
                    return (String) val;
                } else if (val instanceof Integer) {
                    return mapIntGear((Integer) val);
                }
            }
        }
        return null;
    }

    /**
     * 该广播是否表示「雷达图形出现」。
     *
     * <p>只认布尔 true：{@code false} 表示雷达消失，而雷达消失<b>不关</b>环影——驾车时
     * 突然关掉影像比多显示一会儿危险得多。
     *
     * @param extras 广播附加项，null 返回 false
     */
    public static boolean parseRadar(Bundle extras) {
        return extras != null
                && (extras.getBoolean(EXTRA_RADAR) || extras.getBoolean(EXTRA_RADAR_UPPER));
    }

    private static String mapIntGear(int gearCode) {
        switch (gearCode) {
            case 1:
                return Camera360Controller.GEAR_P;
            case 2:
                return Camera360Controller.GEAR_R;
            case 3:
                return Camera360Controller.GEAR_N;
            case 4:
                return Camera360Controller.GEAR_D;
            default:
                return null;
        }
    }
}
