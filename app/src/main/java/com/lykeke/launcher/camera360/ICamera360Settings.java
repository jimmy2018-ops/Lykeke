package com.lykeke.launcher.camera360;

/**
 *
 * <p>补的是这一段缺口：原实现只有「挂 R 档自动开」一个开关，触发源与延时都写死在
 * {@link Camera360Controller} 里，用户没法按自己的车改。本契约把四路触发源与一档延时
 * 收成一份不可变快照，读写实现见 {@link Camera360SettingsStore}。
 *
 * <p><b>零 Android import</b>：本文件与内部两个嵌套类都是纯 Java，可在 JVM 单测里直跑。
 */
public interface ICamera360Settings {

    /** 读当前配置快照，永不返回 null。 */
    Camera360Config load();

    /** 保存并同步落盘（车机熄火即断电）。 */
    boolean save(Camera360Config config);

    /** 清空全部 360 触发配置（恢复出厂语义），同步落盘。 */
    void clear();

    /** 配置快照（不可变）。 */
    final class Camera360Config {
        public final boolean autoTriggerEnabled; // 挂 R 档自动开（沿用既有键）
        public final boolean openOnD;            // 挂 D 档自动开
        public final boolean closeOnNp;          // 挂 N / P 档自动关
        public final boolean openOnRadar;        // 雷达图形出现自动开
        public final int     triggerDelayMs;     // 触发延时毫秒，取值见 TriggerDelay
        public final boolean openOnTurnSignal;   // 转向灯亮起自动开（早期迭代 #23）

        /**
         *
         * <p>保留它是因为既有调用点（控制器、落盘实现、界面草稿、单测）都只关心
         * 五路已知配置；新增的第六项另有一个显式构造，老调用方因此零改动、
         * 也不会因为漏传一个参数把转向灯莫名其妙打开。
         */
        public Camera360Config(boolean autoTriggerEnabled, boolean openOnD,
                               boolean closeOnNp, boolean openOnRadar, int triggerDelayMs) {
            this(autoTriggerEnabled, openOnD, closeOnNp, openOnRadar, triggerDelayMs, false);
        }

        /**
         *
         * @param openOnTurnSignal 转向灯亮起时打开环影；本机没有信号源时该值仍会落盘
         *                         （用户意愿不该丢），只是不会生效，界面据此置灰并说明
         */
        public Camera360Config(boolean autoTriggerEnabled, boolean openOnD,
                               boolean closeOnNp, boolean openOnRadar, int triggerDelayMs,
                               boolean openOnTurnSignal) {
            this.autoTriggerEnabled = autoTriggerEnabled;
            this.openOnD = openOnD;
            this.closeOnNp = closeOnNp;
            this.openOnRadar = openOnRadar;
            this.triggerDelayMs = triggerDelayMs;
            this.openOnTurnSignal = openOnTurnSignal;
        }

        /** 该配置允许触发打开环影（R / D / 雷达 / 转向灯任一为真）；与档位无关，供界面提示用。 */
        public boolean canOpenAnyWay() {
            return autoTriggerEnabled || openOnD || openOnRadar || openOnTurnSignal;
        }

        /** 换掉转向灯开关，其余五项原样带走（界面与控制器都用它做单字段更新）。 */
        public Camera360Config withOpenOnTurnSignal(boolean enabled) {
            return new Camera360Config(autoTriggerEnabled, openOnD, closeOnNp, openOnRadar,
                    triggerDelayMs, enabled);
        }
    }

    /** 延时候选档位值与文案资源，顺序即界面顺序（0 / 300 / 800 / 1500 ms）。 */
    final class TriggerDelay {
        public static final int[] VALUES_MS = {0, 300, 800, 1500};

        /** 不在表里 → 返回最近的一档，纯函数。 */
        public static int indexOf(int delayMs) {
            int best = 0;
            int bestGap = Math.abs(VALUES_MS[0] - delayMs);
            for (int i = 1; i < VALUES_MS.length; i++) {
                int gap = Math.abs(VALUES_MS[i] - delayMs);
                if (gap < bestGap) {
                    best = i;
                    bestGap = gap;
                }
            }
            return best;
        }

        /** 越界 → 钳到合法下标，纯函数。 */
        public static int valueAt(int index) {
            return VALUES_MS[clampIndex(index)];
        }

        /** 下标钳制：[0, VALUES_MS.length-1]。 */
        public static int clampIndex(int index) {
            if (index < 0) {
                return 0;
            }
            return index >= VALUES_MS.length ? VALUES_MS.length - 1 : index;
        }
    }
}
