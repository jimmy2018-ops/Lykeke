package com.lykeke.launcher.navi;

/**
 * 车机导航快捷动作契约（domain 层，纯 Java，不依赖 Android）。
 *
 * <p>4 个动作都是「发一条指令就返回」的写操作：不等结果、不回传状态、不注册回调。
 * 返回 true 只代表指令已交给系统，<b>不代表导航 App 真的动了</b>——广播没有 ack。
 *
 * <p>契约不变量：
 * <ul>
 *   <li><b>无参</b>：不传目的地、不传坐标，「家 / 公司」由导航 App 自己的收藏夹决定，
 *       本工程不落盘任何位置；</li>
 *   <li><b>返回 boolean</b>：true = 指令已交给系统；false = 没发出去（异常或 Context 缺失）；</li>
 *   <li><b>不抛异常</b>：4 个方法内部各自兜住异常，任何情况下不向上抛；</li>
 *   <li><b>不阻塞</b>：只调一次发送即返回，不等待、不 sleep、不做 IO；</li>
 *   <li><b>无状态</b>：不缓存「当前是否静音」「当前是否在导航」，没有 getter；</li>
 *   <li><b>幂等性</b>：前 3 个幂等，{@link #toggleMute()} 不幂等（连点两次回到原状态），
 *       UI 因此不做「已静音」状态显示；</li>
 *   <li><b>线程</b>：只在主线程调用，实现内部不加锁、不开线程。</li>
 * </ul>
 */
public interface INaviCommander {

    /** 发起回家导航。@return true 指令已发出；false 未能发出 */
    boolean goHome();

    /** 发起去公司导航。@return true 指令已发出；false 未能发出 */
    boolean goCompany();

    /** 停止当前导航。@return true 指令已发出；false 未能发出 */
    boolean stopNavi();

    /** 切换导航播报静音（切换语义，不是「设为静音」）。@return true 指令已发出；false 未能发出 */
    boolean toggleMute();
}
