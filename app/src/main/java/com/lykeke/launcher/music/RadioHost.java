package com.lykeke.launcher.music;

import com.lykeke.launcher.radio.RadioResult;
import com.lykeke.launcher.radio.RadioSnapshot;
import com.lykeke.launcher.radio.RadioStation;

import java.util.List;

/**
 * 收音机界面需要的全部动作（UI 表现层与业务层之间的窄接口）。
 *
 * <p><b>为什么是接口而不是直接 import {@code RadioSession}</b>：本工程的 UI 层不许
 * 自己去 {@code new} 客户端、也不许碰 {@code Parcel}。界面只说「我要搜下一台」，
 * 到底发哪个码、要不要先读一次当前频率，属于业务层的规则（{@code radio/RadioSession}）。
 *
 * 每一项都要有一个界面上按得到的入口——只接协议不给入口，等于功能没做。
 * 这些方法一一对应取证文档 §3 的调用序号，不额外发明动作。
 *
 * <p><b>每个动作都返回 {@link RadioResult} 而不是抛</b>：服务被回收、车机正在打电话
 * 都会让车机回 0，那是常态而不是异常。界面拿到 {@code ok == false} 就弹一句
 * {@code result.reason}，不需要 try/catch。
 */
interface RadioHost {

    /** 三张站点表的三种取法（对应码 14 / 15 / 16）。 */
    int LIST_SCAN = 0;
    int LIST_COLLECTION = 1;
    int LIST_NAMED = 2;

    /** 当前可用性等级（{@link com.lykeke.launcher.radio.RadioAvailability} 的四档）。 */
    int level();

    /** 读一次快照；没绑上时返回不可用快照。 */
    RadioSnapshot snapshot();

    /**
     * 读一张站点表。
     *
     * @param kind {@link #LIST_SCAN} / {@link #LIST_COLLECTION} / {@link #LIST_NAMED}
     * @return 站点表；读不到时是空表（不是 null）
     */
    List<RadioStation> stations(int kind);

    /** 调频一格（正数向上）。 */
    RadioResult step(int delta);

    /** 切波段（正负一档）。 */
    RadioResult cycleBand(int delta);

    /** 播放或暂停。 */
    RadioResult togglePlay();

    /** 搜台（码 5）：正数下一台、负数上一台。 */
    RadioResult seek(int direction);

    /** 全频段扫描（码 6）。 */
    RadioResult scan();

    /** 停止搜台 / 扫描（码 7）。 */
    RadioResult stopSeekOrScan();

    /** 按方向微调一格（码 8）。 */
    RadioResult tune(int direction);

    /** 跳到下一个 / 上一个已存台（码 9）。 */
    RadioResult nextStation(int direction);

    /** 点了一个台：先切到它的波段，再设它的频率。 */
    RadioResult tuneTo(RadioStation station);

    /** 收藏 / 取消收藏当前频点（码 19）。 */
    RadioResult toggleCollection();

    /**
     * 把焦点交给操作条（读数面板的「长按下键 / Tab」出路）。
     *
     * <p>它不返回任何东西：焦点给不到（操作条还没建好 / 已被隐藏）时界面自己会
     * 留在原处，不需要调用方补救。放在本接口里是因为只有页面知道操作条在哪。
     */
    void focusActions();
}
