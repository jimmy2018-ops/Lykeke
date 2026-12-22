package com.lykeke.launcher.music;

import com.lykeke.launcher.radio.RadioAvailability;
import com.lykeke.launcher.radio.RadioResult;
import com.lykeke.launcher.radio.RadioSession;
import com.lykeke.launcher.radio.RadioSnapshot;
import com.lykeke.launcher.radio.RadioStation;

import java.util.Collections;
import java.util.List;

/**
 * 收音机界面动作的落点（UI 表现层与业务层之间的适配器）。
 *
 * <p><b>它做什么</b>：把界面上的「搜下一台 / 扫描 / 收藏」翻成一次
 * {@link RadioSession} 调用，并在成功后让界面重读读数与站点表。
 * 「翻成哪个码」「先读快照再收藏」这类判断全在这里，界面只管问结果。
 *
 * 这一段匿名类在页面里涨到一百多行，把那个本已接近 500 行门槛的类顶超了。
 * 更要紧的是它和「歌词 / 封面 / 云盘」没有任何交集——它就是一张
 * 「界面动作 → 协议调用」的对照表，独立成类之后页面只剩一句
 * {@code new RadioPageBinding(this, radioSection)}。
 *
 * <p><b>每次操作都重新取会话</b>：不把会话握在手里。服务断开重连后旧线缆已经作废，
 * 握着它只会得到一串「没有响应」。
 *
 * <p><b>哪些操作要重读整块</b>：搜台、扫描、停止、微调、下一存台、点台、收藏——
 * 它们都会换频率或改车机那边的表，界面手里的旧值立刻过期。只调频一格不走这条路
 * （它已经自己刷过读数了）。
 */
final class RadioPageBinding implements RadioHost {

    private final RadioGateway gateway;
    private final RadioSection section;

    /**
     * @param gateway 会话与读数的来源（音乐页实现）
     * @param section 要刷新的那一块界面
     */
    RadioPageBinding(RadioGateway gateway, RadioSection section) {
        this.gateway = gateway;
        this.section = section;
    }

    // ---------------- 读 ----------------

    @Override
    public int level() {
        return gateway.level();
    }

    @Override
    public RadioSnapshot snapshot() {
        return gateway.snapshot();
    }

    @Override
    public List<RadioStation> stations(int kind) {
        RadioSession session = gateway.session();
        if (session == null) {
            return Collections.emptyList();
        }
        if (kind == LIST_COLLECTION) {
            return session.collectionStations();
        }
        return kind == LIST_NAMED ? session.namedStations() : session.scanStations();
    }

    // ---------------- 面板上的四个动作（只刷读数）----------------

    @Override
    public RadioResult step(int delta) {
        return withSession(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.stepFrequency(delta);
            }
        });
    }

    @Override
    public RadioResult cycleBand(int delta) {
        return withSession(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.cycleBand(delta);
            }
        });
    }

    @Override
    public RadioResult togglePlay() {
        return withSession(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.togglePlay();
            }
        });
    }

    // ---------------- 操作条上的动作（成功后重读整块）----------------

    @Override
    public RadioResult seek(int direction) {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.seek(direction);
            }
        });
    }

    @Override
    public RadioResult scan() {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.scan();
            }
        });
    }

    @Override
    public RadioResult stopSeekOrScan() {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.stopSeekOrScan();
            }
        });
    }

    @Override
    public RadioResult tune(int direction) {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.tune(direction);
            }
        });
    }

    @Override
    public RadioResult nextStation(int direction) {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                return session.toNextStation(direction);
            }
        });
    }

    /**
     * 点一个台：先切波段再设频率。
     *
     * <p>顺序不能反：直接设频率而波段还停在另一个上，服务端会拿旧波段的区间校一遍，
     * 要么拒掉要么落到一个别的台上。{@code setBand} 内部还会顺手把频率落到新波段的
     * 默认点，因此这一步之后必须再发一次 {@code setFrequency}。
     */
    @Override
    public RadioResult tuneTo(final RadioStation station) {
        if (station == null) {
            return RadioResult.rejected("没有选中的台");
        }
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                RadioResult switched = session.setBand(station.bandId);
                if (!switched.ok) {
                    return switched;
                }
                return session.setFrequency(station.bandId, station.frequency);
            }
        });
    }

    /**
     * 收藏 / 取消收藏当前频点（码 19）。
     *
     * <p>先读一次快照拿「当前波段 + 当前频率」，而不是让界面传一个它缓存的值：
     * 搜台之后界面手里的频率已经过期了，拿过期的值去收藏会收藏到隔壁那个台。
     */
    @Override
    public RadioResult toggleCollection() {
        return runAndRefresh(new Action() {
            @Override
            public RadioResult run(RadioSession session) {
                RadioSnapshot snapshot = session.readSnapshot();
                if (!snapshot.valid) {
                    return RadioResult.failed("读不到当前频率");
                }
                boolean collected = isCollected(session, snapshot);
                return session.setCollection(snapshot.bandId, snapshot.frequency, !collected);
            }
        });
    }

    @Override
    public void focusActions() {
        section.focusActions();
    }

    // ---------------- 内部 ----------------

    /** 当前频点是否已在收藏表里（决定码 19 的布尔写 1 还是 0）。 */
    private static boolean isCollected(RadioSession session, RadioSnapshot snapshot) {
        for (RadioStation station : session.collectionStations()) {
            if (station.frequency == snapshot.frequency && station.bandId == snapshot.bandId) {
                return true;
            }
        }
        return false;
    }

    /** 取会话执行一次操作；没有会话时如实返回「未连接」。 */
    private RadioResult withSession(Action action) {
        RadioSession session = gateway.session();
        if (session == null) {
            return RadioResult.failed(RadioAvailability.hintOf(gateway.level()));
        }
        return action.run(session);
    }

    /** 执行一次会改「车机那边的表」的操作，成功后重读读数与站点表。 */
    private RadioResult runAndRefresh(Action action) {
        RadioResult result = withSession(action);
        if (result != null && result.ok) {
            section.refreshAll();
        }
        return result;
    }

    /** 一次会话操作（界面不 import 会话以外的任何东西）。 */
    private interface Action {
        RadioResult run(RadioSession session);
    }
}
