package com.lykeke.launcher.music;

/**
 * 仲裁结果 → 曲目采纳的闸门（domain 层，纯状态，<b>零 {@code android.*} import</b>）。
 *
 * <p><b>为什么要这一层</b>：{@link SessionArbiter} 只说「该由 key 这个会话占位」，
 * 而真正要改的是 {@link PlayingListener} 里那份当前曲目。两者之间需要一个地方
 * 把「这个会话该不该被采纳」这一个布尔算出来，并保证：
 * <ul>
 *   <li><b>只有仲裁选中的会话能改写当前曲目</b>——否则两个会话各自的元数据回调
 *       会互相覆盖，界面每秒抖一次；</li>
 *   <li><b>本机会话不走这条路</b>——本机播放的显示由既有链路负责，
 *       它进来抢就会出现「自己跟自己抢」；</li>
 *   <li><b>没有候选时不清空</b>——会话列表一时读不到（没授权 / 系统抽风）不该让界面
 *       上的歌名消失。</li>
 * </ul>
 *
 * <p><b>为什么它是纯状态而不是又一个静态工具</b>：它要记住「上一次仲裁选了谁」，
 * 才判得出「这次是不是新占位者」。那份记忆属于业务状态，不该塞进 {@link SessionArbiter}
 * （那会让仲裁器认识曲目），也不该放进 data 层（那是平台适配）。
 *
 * <p><b>线程</b>：不加锁，调用方保证单线程（生产走主线程会话回调）。
 */
public final class SessionSlot {

    /** 上一次仲裁选中的会话 key；空串表示还没有。 */
    private String adopted = SessionArbiter.NONE;

    /**
     * 这个会话此刻能不能改写当前曲目。
     *
     * @param key       会话 key（生产传包名）
     * @param self      是不是本工程自己的会话
     * @param winnerKey 本轮仲裁选中的 key（{@link SessionArbiter#NONE} 表示没有候选）
     * @return true 表示这是被选中的外部会话
     */
    public boolean shouldAdopt(String key, boolean self, String winnerKey) {
        if (self || key == null || key.isEmpty()) {
            return false;
        }
        return key.equals(winnerKey);
    }

    /**
     * 记下本轮选中的会话。
     *
     * @param winnerKey 仲裁结果；空串表示没人占
     * @return true 表示这一次是新占位者换人了（调用方据此可以清掉旧进度）
     */
    public boolean noteWinner(String winnerKey) {
        String next = winnerKey == null ? SessionArbiter.NONE : winnerKey;
        if (next.equals(adopted)) {
            return false;
        }
        adopted = next;
        return true;
    }

    /** 复位（停止跟踪时用）。 */
    public void reset() {
        adopted = SessionArbiter.NONE;
    }
}
