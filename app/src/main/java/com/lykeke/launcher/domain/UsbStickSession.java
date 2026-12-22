package com.lykeke.launcher.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * U 盘插拔的用途会话（domain 层，纯逻辑 + 注入探针，可 JVM 单测）。
 *
 * <p><b>本类只做四件事</b>（读写 U 盘一概不做——那是既有 {@code data/StorageRoots}
 * 与 {@code music/LocalMusicScanner} 的地盘）：
 * <ol>
 *   <li><b>插入 → 决定问不问</b>：{@link UsbStickMemory} 记过这块盘就直接按记着的档位执行，
 *       没记过才产生一次「选择请求」；</li>
 *   <li><b>用户选了 → 交给既有能力</b>：{@code MUSIC} 走 {@link Port#startMusicScan()}，
 *       {@code GALLERY} 走 {@link Port#registerGalleryRoot(String)}，{@code IGNORE} 什么都不做；</li>
 *   <li><b>记住选择</b>：写回 {@link UsbStickMemory}，「同一块盘下次不再问」；</li>
 *   <li><b>拔出 → 优雅停下</b>：正在用这块盘时发停止信号（{@link Port#stopUsing(String)}），
 *       绝不因为设备消失而崩。</li>
 * </ol>
 *
 * <p><b>为什么不阻塞主线程</b>：本类<b>不做任何 IO</b>，也不枚举卷——卷标识与「这块盘能不能
 * 打开」由调用方在后台线程探好之后作为参数传进来（见 {@link Stick}）。这样「枚举可能慢」
 * 这件事永远不落在这个状态机的调用栈上。
 *
 * <p><b>为什么「无权限 / 打不开」要给一句提示而不是静默</b>：装上一块 NTFS 或加密盘时，
 * 用户看到的是「插了没反应」；那和「本应用坏了」在体感上无法区分。所以
 * {@link Stick#readable} 为 false 时一律 {@link Port#reportUnsupported(Stick)}，什么都不扫。
 *
 * <p><b>线程</b>：调用方保证同一个时刻只有一个线程进本类（生产实现全部走主线程广播回调）；
 * 本类不做同步，也不持有线程。
 */
public final class UsbStickSession {

    /** 一块盘的最小信息（由后台探测好后传进来）。 */
    public static final class Stick {

        /** 稳定的卷标识：优先 UUID，取不到时用卷根路径。用于记忆与「正在用哪块盘」。 */
        public final String volumeKey;

        /** 卷根目录绝对路径（交给既有扫盘用）。 */
        public final String root;

        /** 给用户看的名字（卷标签，取不到用「U 盘」）。 */
        public final String displayName;

        /** 这块盘能不能读（挂上了、有权限、目录存在）。false 时只提示不支持，不扫。 */
        public final boolean readable;

        public Stick(String volumeKey, String root, String displayName, boolean readable) {
            this.volumeKey = volumeKey == null ? "" : volumeKey.trim();
            this.root = root == null ? "" : root;
            this.displayName = displayName == null || displayName.trim().isEmpty()
                    ? "" : displayName.trim();
            this.readable = readable;
        }

        /** 这个卷标识有效吗（空 key 无法记忆，也就无法「下次不再问」）。 */
        public boolean hasKey() {
            return !volumeKey.isEmpty();
        }
    }

    /**
     * 会话要外部做的事——全部是「把选择交给既有能力」，本包不实现读写。
     *
     * <p>生产实现在 {@code data/UsbStickHost}，测试实现只记账。
     */
    public interface Port {

        /** 把这块盘交给既有的本地音乐扫盘（{@code music/LocalLibrary#rescan} 那一路）。 */
        void startMusicScan(Stick stick);

        /** 把这块盘登记成图片根（本工程暂无独立图库页，此口先记下用途供后续使用）。 */
        void registerGalleryRoot(String root);

        /** 这块盘正在被使用时要求「优雅停」：停扫描 / 切断正在读的文件句柄。 */
        void stopUsing(Stick stick);

        /** 这块盘读不了（无权限 / 格式不支持 / 打不开）：提示用户，不崩、不扫。 */
        void reportUnsupported(Stick stick);
    }

    /** 用户要回答什么。 */
    public enum Request {
        /** 没记过：该弹「当音乐源 / 看图库 / 忽略」。 */
        ASK,

        /** 记过且是音乐档：已直接开始扫，不再问。 */
        RESUMED_MUSIC,

        /** 记过且是图库档：已直接登记，不再问。 */
        RESUMED_GALLERY,

        /** 记过且是忽略档：什么都没做，不再问。 */
        RESUMED_IGNORE,

        /** 这块盘读不了：已提示不支持，什么都没扫。 */
        UNSUPPORTED,

        /** 卷标识无效（空 key）：无法记忆，按「问一次」处理。 */
        ASK_UNREMEMBERABLE
    }

    private final UsbStickMemory memory;
    private final Port port;

    /** 正在问用户的那块盘；null 表示没有待答的选择。 */
    private Stick asking;

    /** 正在使用的盘（已选过档位、已交给既有能力）；null 表示没在用。 */
    private Stick inUse;

    /** 曾经产生过的选择请求次数（供单测与诊断核对「同一设备不再问」）。 */
    private final List<String> askedKeys = new ArrayList<String>();

    /**
     * @param memory 记忆表；null 时退化成「每次都问」
     * @param port   把选择交给既有能力的出口；null 时所有动作静默丢弃（不崩）
     */
    public UsbStickSession(UsbStickMemory memory, Port port) {
        this.memory = memory;
        this.port = port;
    }

    /**
     * U 盘插入。
     *
     * <p><b>不阻塞主线程</b>：入参已经是在后台探好的 {@link Stick}，本方法只做判定与派发。
     *
     * @param stick 这块盘；null 时什么都不做
     * @return 本次插入的处置结果，永不为 null
     */
    public Request onAttached(Stick stick) {
        if (stick == null) {
            return Request.UNSUPPORTED;
        }
        if (!stick.readable) {
            asking = null;
            inUse = null;
            if (port != null) {
                port.reportUnsupported(stick);
            }
            return Request.UNSUPPORTED;
        }
        if (!stick.hasKey()) {
            // 没有稳定标识就没法记忆：宁可按「问一次」处理，也不拿空 key 去覆盖别人的记忆
            askedKeys.add("");
            asking = stick;
            inUse = null;
            return Request.ASK_UNREMEMBERABLE;
        }
        UsbStickChoice remembered = memory == null ? null : memory.recall(stick.volumeKey);
        if (remembered == null) {
            askedKeys.add(stick.volumeKey);
            asking = stick;
            inUse = null;
            return Request.ASK;
        }
        asking = null;
        inUse = trackable(remembered) ? stick : null;
        use(stick, remembered);
        return rememberedOf(remembered);
    }

    /**
     * 用户回答了「用途」。
     *
     * <p>只有真的回答过 {@link Request#ASK} 过的那块盘才处理；没在问的时候调它返回 false，
     * 不误记任何东西（迟到的一次点击不该改变记忆表）。
     *
     * @param volumeKey 回答针对哪块盘
     * @param choice    用户选择；null 视为「忽略」
     * @param alwaysRemember 「总是这样」是否为真；false 时<b>只在本次生效、不落盘</b>
     * @return true 表示这是一次有效的回答并被处理了
     */
    public boolean answer(String volumeKey, UsbStickChoice choice, boolean alwaysRemember) {
        Stick pending = asking;
        if (pending == null || volumeKey == null || !volumeKey.trim().equals(pending.volumeKey)) {
            return false;
        }
        UsbStickChoice picked = choice == null ? UsbStickChoice.defaultChoice() : choice;
        asking = null;
        inUse = trackable(picked) ? pending : null;
        if (alwaysRemember && pending.hasKey() && memory != null) {
            memory.remember(pending.volumeKey, picked);
        }
        use(pending, picked);
        return true;
    }

    /**
     * U 盘拔出。
     *
     * @param volumeKey 拔的是哪块盘；null 表示「不知道是哪块」（按全部停处理）
     * @return true 表示这次拔出停掉了一个正在使用的盘（界面该给一句提示）
     */
    public boolean onDetached(String volumeKey) {
        Stick askingStick = asking;
        if (askingStick != null && matches(askingStick, volumeKey)) {
            asking = null;              // 盘都没了，选择框该收掉
        }
        Stick current = inUse;
        if (current == null || !matches(current, volumeKey)) {
            return false;
        }
        inUse = null;
        if (port != null) {
            try {
                port.stopUsing(current);
            } catch (RuntimeException ignored) {
                // 盘已经没了，停不下来也只是句柄跟着失效；绝不因此崩
            }
        }
        return true;
    }

    /** 有没有待答的选择（界面据此决定要不要弹框）。 */
    public boolean isAsking() {
        return asking != null;
    }

    /** 正在问的那块盘；没有时返回 null。 */
    public Stick pendingStick() {
        return asking;
    }

    /** 正在使用的盘；没有时返回 null。 */
    public Stick inUse() {
        return inUse;
    }

    /** 产生过的选择请求的卷标识清单（只读快照，供单测核对「只问一次」）。 */
    public List<String> askedKeys() {
        return new ArrayList<String>(askedKeys);
    }

    // ---------------- 派发 ----------------

    /** 把已定的档位交给既有能力；{@code IGNORE} 什么都不做（不扫描是它的全部语义）。 */
    private void use(Stick stick, UsbStickChoice choice) {
        if (port == null) {
            return;
        }
        if (choice.wantsMusicScan()) {
            port.startMusicScan(stick);
            return;
        }
        if (choice.wantsGalleryRoot()) {
            port.registerGalleryRoot(stick.root);
        }
        // IGNORE：不触发任何扫描，也不登记任何根
    }

    /** 记忆命中时的返回码。 */
    private static Request rememberedOf(UsbStickChoice choice) {
        if (choice == UsbStickChoice.MUSIC) {
            return Request.RESUMED_MUSIC;
        }
        return choice == UsbStickChoice.GALLERY
                ? Request.RESUMED_GALLERY : Request.RESUMED_IGNORE;
    }

    /** volumeKey 为 null 时视为「不知道是哪块」，一律匹配（按全部停处理）。 */
    private static boolean matches(Stick stick, String volumeKey) {
        return volumeKey == null || volumeKey.trim().equals(stick.volumeKey);
    }

    /**
     * 这一档算不算「正在用这块盘」。
     *
     * <p>{@code IGNORE} 不算：什么都没起，拔出时也不需要停任何东西——把它当「在用」
     * 会让拔一块本来就被忽略的盘发出停止信号，正在播的本机歌会被莫名打断。
     */
    private static boolean trackable(UsbStickChoice choice) {
        return choice == UsbStickChoice.MUSIC || choice == UsbStickChoice.GALLERY;
    }
}
