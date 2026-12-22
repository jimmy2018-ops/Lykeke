package com.lykeke.launcher.radio;

import java.util.List;

/**
 * 收音机的业务操作集（业务领域层，零 {@code android.*}）。
 *
 * <p><b>它是什么</b>：「把一次意图翻成协议调用」的唯一一处。上下调频要先算出合法频率，
 * 切波段要先取当前频率再决定落点，开关机要带一个回调 Binder——这些规则全部在这里，
 * 界面与 data 层都不许各自再算一遍。底层只有 {@link RadioWire} 那几句话，
 * 所以本类能在 JVM 上用假线缆整段跑通。
 *
 * <p><b>每个方法都返回结果而不是抛</b>：服务被系统回收、对方回了异常码、频率越界，
 * 一律是 {@link RadioResult}，调用方不需要 try/catch，也就不会漏。
 *
 * <p><b>读操作是三连读再判</b>：波段、频率、状态各一次 transact。三次之间服务可能被
 * 别的应用改过（原车桌面也有收音机控件），所以三个值都是 {@code -1}（读失败）
 * 时整条快照判无效，而不是拼一个半真半假的 {@link RadioSnapshot}。
 *
 * Parcel 字段顺序之后，搜台（码 5）、扫描（6）、停扫（7）、微调（8）、下一存台（9）、
 * 三张站点表（14 / 15 / 16）与收藏（19）全部接上。搜台接上之后，
 * 「上一首 / 下一首」不再把频率挪一格，而是真的发码 5。
 */
public final class RadioSession {

    private final RadioWire wire;

    /**
     * @param wire 底层线缆；null 时所有方法返回「未连接」，不抛
     */
    public RadioSession(RadioWire wire) {
        this.wire = wire;
    }

    /** 底层线缆是否可用（null 视为不可用）。 */
    public boolean connected() {
        return wire != null;
    }

    // ---------------- 读 ----------------

    /**
     * 读一次完整快照（波段 + 频率 + 状态）。
     *
     * @return 完整快照；任一读取失败返回 {@link RadioSnapshot#unavailable()}
     */
    public RadioSnapshot readSnapshot() {
        if (wire == null) {
            return RadioSnapshot.unavailable();
        }
        int band = readInt(RadioProtocol.TX_GET_BAND);
        int frequency = readInt(RadioProtocol.TX_GET_FREQUENCY);
        int status = readInt(RadioProtocol.TX_GET_STATUS);
        if (band < 0 || frequency < 0 || status < 0) {
            return RadioSnapshot.unavailable();
        }
        return RadioSnapshot.of(band, frequency, status);
    }

    /** 读一个取值型接口；失败返回 -1（协议里频率 / 波段 / 状态都是非负）。 */
    private int readInt(int code) {
        RadioReply reply = wire.transact(RadioCall.of(code));
        return reply == null ? -1 : reply.intValue();
    }

    // ---------------- 站点列表（码 14 / 15 / 16）----------------

    /** 搜到的台（码 14）；读不到给空表，不给 null。 */
    public List<RadioStation> scanStations() {
        return readStations(RadioProtocol.TX_GET_SCAN_STATIONS);
    }

    /** 收藏的台（码 15）。 */
    public List<RadioStation> collectionStations() {
        return readStations(RadioProtocol.TX_GET_COLLECTION_STATIONS);
    }

    /** 带名字的台表（码 16）。 */
    public List<RadioStation> namedStations() {
        return readStations(RadioProtocol.TX_GET_NAME_STATIONS);
    }

    /** 读一张站点表；线缆不在或读取失败时是空表。 */
    private List<RadioStation> readStations(int code) {
        if (wire == null) {
            return java.util.Collections.emptyList();
        }
        List<RadioStation> stations = wire.transactStations(RadioCall.of(code));
        return stations == null ? java.util.Collections.<RadioStation>emptyList() : stations;
    }

    /**
     * 收藏 / 取消收藏一个频点（码 19）。
     *
     * <p><b>先本地校验频率</b>：服务端收到越界或不合步进的值不会报错，而是往它的收藏库里
     * 塞一条谁也调不到的记录。本地先按 {@link RadioBand#isValidBand} 拦一道，
     * 不合法就一次 transact 都不发。
     *
     * @param bandId    波段（用来校验频率是否落在该波段的格里）
     * @param frequency 频率（kHz）
     * @param add       true 加收藏、false 取消
     * @return 结果；频率不合法时 {@link RadioResult#rejected} 并说明原因
     */
    public RadioResult setCollection(int bandId, int frequency, boolean add) {
        if (!RadioBand.isValidFrequency(bandId, frequency)) {
            return RadioResult.rejected(RadioBand.rejectReason(bandId, frequency));
        }
        return evaluate(wire == null
                ? null : wire.transact(RadioCall.addCollection(frequency, add)));
    }

    /**
     * 加收藏（码 19 的常用方向）。
     *
     * @param bandId    波段
     * @param frequency 频率（kHz）
     */
    public RadioResult addCollection(int bandId, int frequency) {
        return setCollection(bandId, frequency, true);
    }

    // ---------------- 基本操作 ----------------

    /**
     * 切波段。
     *
     * <p><b>切过去之后要不要顺手设一次频率</b>：要。原服务切波段只换波段，
     * 保留原来那个频率值——从 FM 98.0 切到 AM 时那个 98000 在 AM 区间外，
     * 界面就会显示一个 AM 不可能有的频率。所以切成功后立刻把频率落到新波段的默认点。
     *
     * @param bandId 目标波段（{@link RadioBand#FM_ID} / {@link RadioBand#AM_ID}）
     * @return 结果；波段非法时返回 {@link RadioResult#REJECTED}，一次 transact 都不发
     */
    public RadioResult setBand(int bandId) {
        if (!RadioBand.isValidBand(bandId)) {
            return RadioResult.rejected("不支持的波段");
        }
        RadioResult switched = fire(RadioProtocol.TX_SET_BAND, bandId);
        if (!switched.ok) {
            return switched;
        }
        return fire(RadioProtocol.TX_SET_FREQUENCY, RadioBand.defaultOf(bandId));
    }

    /**
     * 设一个绝对频率。
     *
     * 结果「设了 87.55」显示成 87.5，用户以为自己调对了。现在按取证文档 §9.1 的
     * 服务端判据 {@code freq % step == 0} 本地先校验，不合法的直接拒并说明是
     * 「低于下限」/「高于上限」/「不在格上」中的哪一种，一次 transact 都不发。
     *
     * @param bandId    当前波段
     * @param frequency 目标频率（kHz）
     * @return 结果；波段或频率非法时 {@link RadioResult#rejected}
     */
    public RadioResult setFrequency(int bandId, int frequency) {
        if (!RadioBand.isValidFrequency(bandId, frequency)) {
            return RadioResult.rejected(RadioBand.rejectReason(bandId, frequency));
        }
        return fire(RadioProtocol.TX_SET_FREQUENCY, frequency);
    }

    /**
     * 上下调频一格（界面上下键）。
     *
     * <p>频率从当前快照读，不信任界面缓存——原车桌面也可能刚改过。
     *
     * <p><b>为什么这一步不做成码 8 {@code tuneAsync}</b>：码 8 让服务端按方向微调，
     * 我们则完全不知道它调到了哪个频点（要再读一次才知道）。界面上「按一下跳一格」
     * 需要的是可预期的结果，而本地算出的 {@code 当前 + step} 就是那个结果；
     * 到底端时还能明确停住而不是让底层绕回。码 8 仍然接上了（{@link #tune}），
     * 用在「只想让车机自己动一格」的场合。
     *
     * @param delta 步数，正数向上、负数向下
     * @return 结果；读不到当前频率时 {@link RadioResult#FAILED}
     */
    public RadioResult stepFrequency(int delta) {
        if (wire == null) {
            return RadioResult.failed("收音机未连接");
        }
        int band = readInt(RadioProtocol.TX_GET_BAND);
        int current = readInt(RadioProtocol.TX_GET_FREQUENCY);
        if (!RadioBand.isValidBand(band) || current < 0) {
            return RadioResult.failed("读不到当前频率");
        }
        return setFrequency(band, RadioBand.step(band, current, delta));
    }

    /**
     * 左右切波段（界面左右键）：在 {@link RadioBand#BAND_IDS} 里循环。
     *
     * @param delta 正数下一个、负数上一个
     * @return 结果；读不到当前波段时 {@link RadioResult#FAILED}
     */
    public RadioResult cycleBand(int delta) {
        if (wire == null) {
            return RadioResult.failed("收音机未连接");
        }
        int current = readInt(RadioProtocol.TX_GET_BAND);
        if (!RadioBand.isValidBand(current)) {
            return RadioResult.failed("读不到当前波段");
        }
        return setBand(nextBand(current, delta));
    }

    /** 在 {@link RadioBand#BAND_IDS} 里取相邻的一档（循环）。 */
    static int nextBand(int current, int delta) {
        int size = RadioBand.BAND_IDS.length;
        int index = 0;
        for (int i = 0; i < size; i++) {
            if (RadioBand.BAND_IDS[i] == current) {
                index = i;
                break;
            }
        }
        int next = ((index + delta) % size + size) % size;
        return RadioBand.BAND_IDS[next];
    }

    // ---------------- 搜台 / 扫描 / 微调（码 5 / 6 / 7 / 8 / 9）----------------

    /**
     * 搜台（码 5）：真实搜下一个 / 上一个有信号的台。
     *
     * <p><b>这是「上一首 / 下一首」现在走的路径</b>。搜到哪由底层调谐器决定，
     * 本工程不去猜——搜完重读码 13 就知道落在哪里。
     *
     * @param direction 正数搜下一台（{@link RadioProtocol#DIRECTION_FORWARD}），
     *                  负数搜上一台
     * @return 结果
     */
    public RadioResult seek(int direction) {
        return fire(RadioProtocol.TX_SEEK, RadioProtocol.directionOf(direction));
    }

    /**
     * 全频段扫描（码 6）：扫完的台表在码 14 里。
     *
     * <p>扫描是长动作，期间状态码会进 {@link RadioStatus#SCANNING}；
     * 要中途停请调 {@link #stopSeekOrScan()}。
     *
     * @return 结果
     */
    public RadioResult scan() {
        return fire(RadioProtocol.TX_SCAN);
    }

    /** 停止正在进行的搜台 / 扫描（码 7）。 */
    public RadioResult stopSeekOrScan() {
        return fire(RadioProtocol.TX_STOP_SEEK_OR_SCAN);
    }

    /**
     * 按方向微调（码 8）：让服务端自己挪一格，本工程不去算目标频率。
     *
     * @param direction 正数向上（{@link RadioProtocol#DIRECTION_FORWARD}），负数向下
     * @return 结果
     */
    public RadioResult tune(int direction) {
        return fire(RadioProtocol.TX_TUNE, RadioProtocol.directionOf(direction));
    }

    /**
     * 跳到下一个 / 上一个<b>已存</b>台（码 9）。
     *
     * <p><b>本车机固件上它是个空实现</b>（观察到的实现只有一句
     * {@code "toNextStation not implement"} 再 {@code return false}）。
     * 协议仍按观察到的方式接上；被拒时 {@link #nextStationReason()} 给出专属说明，
     * 让用户知道「这个功能车机没做」，而不是以为信号不好反复按。
     *
     * @param direction 正数向后（{@link RadioProtocol#DIRECTION_FORWARD}），负数向前
     * @return 结果
     */
    public RadioResult toNextStation(int direction) {
        RadioResult result = fire(RadioProtocol.TX_NEXT_STATION,
                RadioProtocol.directionOf(direction));
        if (result.ok) {
            return result;
        }
        return RadioResult.rejected(nextStationReason());
    }

    /**
     * 码 9 被拒时的人话说明。
     *
     * <p>为什么单独一句：观察到的固件里这个方法压根没实现，返回 0 是<b>必然</b>的，
     * 与「正在打电话被拒」不是一回事。用同一句「车机拒绝了该操作」会让用户
     * 去等电话挂断，而问题根本不在那儿。
     *
     * @return 固定说明
     */
    public static String nextStationReason() {
        return "车机固件没有实现『跳到下一个已存台』，请用搜台或频率列表选台";
    }

    // ---------------- 播放 / 暂停 ----------------

    /**
     * 播放（码 17）。
     *
     * <p>观察到的服务实现里 {@code play()} 在「已经播着」时只做一次状态回调；
     * 其余情况它自己会重新按当前频率起播，因此本工程不额外补一次 setFrequency。
     *
     * @return 结果
     */
    public RadioResult play() {
        return fire(RadioProtocol.TX_PLAY);
    }

    /** 暂停（码 18）。 */
    public RadioResult pause() {
        return fire(RadioProtocol.TX_PAUSE);
    }

    /** 播放 / 暂停切换：按当前状态决定调哪个。 */
    public RadioResult togglePlay() {
        if (wire == null) {
            return RadioResult.failed("收音机未连接");
        }
        int status = readInt(RadioProtocol.TX_GET_STATUS);
        if (RadioStatus.isPlaying(status)) {
            return pause();
        }
        return play();
    }

    // ---------------- 开关机（码 1 / 2）----------------

    /**
     * 打开收音机（码 1）。
     *
     * <p>写的是一个 <b>null 回调 Binder</b>（见 {@link RadioProtocol#TX_OPEN_RADIO}），
     * 不实现厂商回调接口，因此收不到任何事件、也不需要回调线程。
     * 代价是拿不到「真的开好了」的异步确认，只能看返回的 0/1 与紧随其后的
     * {@link #readSnapshot()} 状态码——这一条在界面上的表现是「开关机后需再读一次状态」。
     *
     * @return 结果
     */
    public RadioResult openRadio() {
        return fireWithCallback(RadioProtocol.TX_OPEN_RADIO);
    }

    /** 关闭收音机（码 2）：同样写 null 回调 Binder。 */
    public RadioResult closeRadio() {
        return fireWithCallback(RadioProtocol.TX_CLOSE_RADIO);
    }

    // ---------------- 内部 ----------------

    /** 发一条无参布尔调用。 */
    private RadioResult fire(int code) {
        return evaluate(wire == null ? null : wire.transact(RadioCall.of(code)));
    }

    /** 发一条单 int 布尔调用。 */
    private RadioResult fire(int code, int arg) {
        return evaluate(wire == null ? null : wire.transact(RadioCall.of(code, arg)));
    }

    /**
     * 发一条带回调位的调用。
     *
     * <p>回调位写什么由 {@link RadioWire} 的实现决定（生产实现写 null，见
     * {@link RadioProtocol#TX_OPEN_RADIO}），本层只表达「这次调用要带回调位」，
     * 不碰 {@code android.os.Binder}。
     */
    private RadioResult fireWithCallback(int code) {
        return evaluate(wire == null ? null : wire.transactWithCallback(code));
    }

    /** 回包 → 结果：null 是失败，1 才成功，其余（含 0）都是被拒。 */
    private static RadioResult evaluate(RadioReply reply) {
        if (reply == null) {
            return RadioResult.failed("收音机没有响应");
        }
        return reply.booleanValue() ? RadioResult.OK : RadioResult.rejected("车机收音机拒绝了该操作");
    }
}
