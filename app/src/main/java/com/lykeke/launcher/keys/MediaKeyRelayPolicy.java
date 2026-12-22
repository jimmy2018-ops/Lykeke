package com.lykeke.launcher.keys;

/**
 * 媒体键转发的唯一判定处（业务领域层，<b>零 android import</b>）。
 *
 * <p><b>它解决什么问题</b>：本机把某个方控键配成了「本机动作」，{@link GlobalKeyPolicy} 判为
 * CONSUME 并自己执行；但用户<b>没配</b>这个键时，我方现在的做法是「原样放行给音乐 App」
 * ——那是<b>让系统自己去猜</b>，在车机上猜错是常态（系统把媒体键送给已注册的
 * {@code RemoteControlClient}，而用户想切的那首歌在另一个 App 里）。
 * 该转发的做法是：<b>找准当前活跃的播放会话，把这一个键定向送给它，然后消费掉</b>。
 *
 * <p><b>判定顺序（派单硬约束，顺序不可调换）</b>：
 * <ol>
 *   <li>没有映射（{@link GlobalKeyPolicy} 已经 PASS）才算本条路的候选；</li>
 *   <li>有活跃的外部会话 → 转发 + <b>消费</b>；</li>
 *   <li>没有活跃会话 → <b>放行</b>（绝不吞掉，否则用户按键没反应）；</li>
 *   <li>只认 {@code ACTION_DOWN} 且 {@code repeatCount == 0}；<b>{@code ACTION_UP} 一律不转发</b>
 *       ——这是「down/up 成对只转发一次」的实现方式：UP 根本不进转发路径；</li>
 *   <li>去重窗口内同键再按 → 放行，避免「按一下切两首」。</li>
 * </ol>
 *
 * <p><b>为什么不跟 {@link GlobalKeyPolicy} 合成一个类</b>：那条是「这个键要不要被本机接管」，
 * 这条是「不接管时该交给谁」。合成一处会让 CONSUME 的两条来源（本机动作 / 转发）互相
 * 影响判定，而它们的正确行为是<b>互斥</b>的：本机有映射就绝不转发（验收第 3 条）。
 * 分成两个纯函数类，{@code GlobalKeyRouter} 按顺序问两遍，问的顺序本身就是规则。
 *
 * <p><b>为什么不包含 android</b>：同 {@link GlobalKeyPolicy}——这类「会吃掉用户按键」的规则
 * 必须能在没有设备的 JVM 上把每条边界跑一遍。
 */
public final class MediaKeyRelayPolicy {

    /** 转发判定结果：只有三种，没有「可能」。 */
    public enum Decision {
        /** 有活跃外部会话：转给它，并消费这一下按键。 */
        RELAY,
        /** 没有活跃会话：不消费，原样放行给系统。 */
        PASS,
        /** 本机已经接管这个键（有映射 / UP / 连发 / 去重窗口内）：转发这条路上什么都不做。 */
        SKIP
    }

    /**
     * 允许转发的媒体键语义（对应 {@code MediaKeyRelay} 的语义常量）。
     *
     * <p>只在白名单里的键才转发：方控上的非媒体键（例如自定义的空调键）不该被送给播放器。
     */
    public static final int SEMANTIC_NONE = 0;
    /** 播放 / 暂停切换。 */
    public static final int SEMANTIC_TOGGLE = 1;
    /** 播放。 */
    public static final int SEMANTIC_PLAY = 2;
    /** 暂停。 */
    public static final int SEMANTIC_PAUSE = 3;
    /** 下一首。 */
    public static final int SEMANTIC_NEXT = 4;
    /** 上一首。 */
    public static final int SEMANTIC_PREV = 5;
    /** 快退。 */
    public static final int SEMANTIC_REWIND = 6;
    /** 快进。 */
    public static final int SEMANTIC_FORWARD = 7;
    /** 停止。 */
    public static final int SEMANTIC_STOP = 8;

    /**
     * 双击 / 双通道去重窗口（毫秒）。
     *
     * <p>取 250 而不是 {@link GlobalKeyPolicy#DEDUP_WINDOW_MS} 的 350：本条路只处理
     * 「一次物理按键」，两条通道（广播 + 无障碍）到达间隔实测不到 20ms，
     * 250 足够挡住同一次按键；取太大反而会把用户「快速按两下换两首」吃掉一下。
     */
    public static final long RELAY_DEDUP_WINDOW_MS = 250L;

    private MediaKeyRelayPolicy() {
    }

    /**
     * 一次转发判定的入参（全原始值，调用方各自填）。
     *
     * <p>{@code hasMapping} 是「本机有没有给这个键配动作」——它就是验收第 3 条
     * 「本机已有映射的键 → 走原逻辑、不转发」的唯一依据。
     */
    public static final class Input {
        /** 「这个键还没转发过」的哨兵值。 */
        public static final long NEVER = -1L;

        /** 本机方控开关是否打开（关着就整条路不存在）。 */
        public final boolean enabled;
        /** 本机是否在前台（前台由桌面自己的按键入口处理，不在这里重复消费）。 */
        public final boolean appForeground;
        /** 这个键在本机是否已有映射动作（{@code actionId != ACTION_NONE}）。 */
        public final boolean hasMapping;
        /** 这条广播是不是本应用自己发的（自家发的绝不回灌）。 */
        public final boolean fromSelf;
        /** 键语义：{@link #SEMANTIC_NONE} 表示不是可转发的媒体键。 */
        public final int semantic;
        /** {@code KeyEvent.getAction()}。 */
        public final int eventAction;
        /** {@code KeyEvent.getRepeatCount()}。 */
        public final int repeatCount;
        /** 当前有没有活跃的外部播放会话。 */
        public final boolean hasExternalSession;
        /** 距上次转发同一个键过去的毫秒数；从没转发过传 {@link #NEVER}。 */
        public final long sinceLastRelayMs;

        /**
         * @param enabled           方控开关
         * @param appForeground     本应用是否前台
         * @param hasMapping        该键本机是否已有映射
         * @param fromSelf          是否自家广播
         * @param semantic          键语义
         * @param eventAction       KeyEvent 动作
         * @param repeatCount       重复次数
         * @param hasExternalSession 有没有活跃外部会话
         * @param sinceLastRelayMs  距上次转发同键毫秒；没转过传 {@link #NEVER}
         */
        public Input(boolean enabled, boolean appForeground, boolean hasMapping, boolean fromSelf,
                     int semantic, int eventAction, int repeatCount, boolean hasExternalSession,
                     long sinceLastRelayMs) {
            this.enabled = enabled;
            this.appForeground = appForeground;
            this.hasMapping = hasMapping;
            this.fromSelf = fromSelf;
            this.semantic = semantic;
            this.eventAction = eventAction;
            this.repeatCount = repeatCount;
            this.hasExternalSession = hasExternalSession;
            this.sinceLastRelayMs = sinceLastRelayMs;
        }
    }

    /**
     * 判定这一次按键该不该转发。
     *
     * @param input 入参；null 返回 {@link Decision#PASS}（拿不到就按最保守方向）
     * @return 转发 / 放行 / 跳过；永不返回 null
     */
    public static Decision decide(Input input) {
        if (input == null) {
            return Decision.PASS;
        }
        if (shouldSkip(input)) {
            return Decision.SKIP;
        }
        return input.hasExternalSession ? Decision.RELAY : Decision.PASS;
    }

    /**
     * 本机是否已经「认领」了这次按键——认领了就必须走原逻辑，转发绝不插手。
     *
     * <p>抽成公开方法是因为 {@code GlobalKeyRouter} 要在执行完原动作后也用同一个判据记账，
     * 两处必须一致。
     */
    public static boolean shouldSkip(Input input) {
        if (input == null) {
            return true;
        }
        if (!input.enabled || input.fromSelf || input.appForeground) {
            return true;
        }
        if (input.semantic == SEMANTIC_NONE) {
            return true;
        }
        if (input.hasMapping) {
            return true;        // 本机有映射：原逻辑的，转发不碰（验收第 3 条）
        }
        if (input.eventAction != GlobalKeyPolicy.ACTION_DOWN || input.repeatCount > 0) {
            return true;        // 只转 DOWN 且非连发（验收第 4 条：UP 不进转发路径）
        }
        return withinDedupWindow(input.sinceLastRelayMs);
    }

    /**
     * 键码 → 语义（<b>与 {@code android.view.KeyEvent} 同值，此处不 import</b>）。
     *
     * <p>为什么键码只是一个白名单、不带「这个键该发什么」的映射：发送形态由
     * {@code data/MediaKeyRelay} 决定（{@code TransportControls} 的哪个方法），
     * 本类只回答「这个键算不算媒体键、算哪一类」。
     *
     * @param keyCode 物理键码
     * @return 语义；不是可转发的媒体键时 {@link #SEMANTIC_NONE}
     */
    public static int semanticOf(int keyCode) {
        switch (keyCode) {
            case 79:    // KEYCODE_HEADSETHOOK
            case 85:    // KEYCODE_MEDIA_PLAY_PAUSE
            case 86:    // KEYCODE_MEDIA_STOP
                return keyCode == 86 ? SEMANTIC_STOP : SEMANTIC_TOGGLE;
            case 87:    // KEYCODE_MEDIA_NEXT
                return SEMANTIC_NEXT;
            case 88:    // KEYCODE_MEDIA_PREVIOUS
                return SEMANTIC_PREV;
            case 89:    // KEYCODE_MEDIA_REWIND
                return SEMANTIC_REWIND;
            case 90:    // KEYCODE_MEDIA_FAST_FORWARD
                return SEMANTIC_FORWARD;
            case 126:   // KEYCODE_MEDIA_PLAY
                return SEMANTIC_PLAY;
            case 127:   // KEYCODE_MEDIA_PAUSE
                return SEMANTIC_PAUSE;
            default:
                return SEMANTIC_NONE;
        }
    }

    /** 距上次转发同一个键是否仍在去重窗口内。 */
    public static boolean withinDedupWindow(long sinceLastRelayMs) {
        return sinceLastRelayMs != Input.NEVER
                && sinceLastRelayMs >= 0L
                && sinceLastRelayMs < RELAY_DEDUP_WINDOW_MS;
    }
}
