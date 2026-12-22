package com.lykeke.launcher.music;

/**
 *
 * <p><b>为什么单独一个文件</b>：与 {@link MusicPageListener} 同一理由——
 * {@code MusicPageView} 已经贴着 500 行门槛，接口声明连同注释占掉十几行，
 * 而那十几行与播放编排无关。搬出来之后，页面只剩「收到调用就转发」。
 *
 * <p><b>为什么是注入而不是本页 new 那一页</b>：队列页要挂在桌面的 overlay 上，
 * 而 overlay 与 BACK 路由由 {@code desktop/LauncherPages} 掌握。
 * 与 {@code MusicPageView.LibraryLauncher}（曲库页出口）同一口径：
 * 页面只认「按下去做一件事」。
 */
public interface MusicQueueLauncher {

    /** 用户按了「队列」。 */
    void openQueue();
}
