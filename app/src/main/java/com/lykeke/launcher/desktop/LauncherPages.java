package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.music.LocalSong;
import com.lykeke.launcher.music.MusicLibraryPageView;
import com.lykeke.launcher.music.MusicPageController;
import com.lykeke.launcher.music.MusicPageView;
import com.lykeke.launcher.music.MusicQueueLauncher;
import com.lykeke.launcher.music.MusicQueuePageView;
import com.lykeke.launcher.music.MusicSourcesPageView;
import com.lykeke.launcher.music.MusicStores;
import com.lykeke.launcher.ui.CloudSettingsPage;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.ui.RecentTaskPage;
import com.lykeke.launcher.ui.WeatherDetailPage;
import com.lykeke.launcher.wallpaper.WallpaperController;
import com.lykeke.launcher.wallpaper.WallpaperImagePicker;
import com.lykeke.launcher.wallpaper.WallpaperPage;
import com.lykeke.launcher.weather.Weather;

/**
 * 桌面全屏页宿主：内置音乐全屏页、天气详情页与壁纸选择页的开关。
 *
 * <p>从 {@link LauncherActivity} 抽出的纯编排逻辑：只依赖 Activity 与页面容器，
 * 不碰窗口调度与存储细节；音乐页与天气详情页经<b>同一个</b> overlay 承载
 * （重复打开只保留一个，随 Activity 一起销毁），壁纸页经 Dialog 承载
 * （静态 / 动态 / 视频三类选择在 {@link WallpaperPage} 内部闭环）。</p>
 */
public class LauncherPages {

    private final Activity activity;
    private final FrameLayout overlay;
    /**
     * 与桌面卡片切源共用同一份播放状态。允许为 null（单测 / 无桌面的入口）。
     */
    private final DesktopMusicHost musicHost;
    /**
     *
     * <p>最近任务页那一行点下去问的就是这一件事。为 null 时退回旧行为
     * （只走 {@code LauncherManager#launchApp}），单测与无桌面的入口因此不受影响。
     */
    private IAppOpener opener;

    private MusicPageView musicPage;
    private MusicLibraryPageView libraryPage;
    private MusicQueuePageView queuePage;
    private WeatherDetailPage weatherPage;
    private RecentTaskPage recentPage;
    private Dialog wallpaperDialog;
    /**
     *
     * <p>为什么不用桌面那个 {@code PageOverlay}：那个是 {@code MainActivity}（工具箱）建的，
     * 桌面（{@code LauncherActivity}）手上没有。而音乐页就长在桌面的 overlay 里，
     * 从这里开配置页必须自己有一个承载点。两处都用 {@code PageOverlay} 同一套实现
     * （能力门、置灰、返回按钮都一致），差别只是实例。
     */
    private PageOverlay cloudSetupOverlay;
    /**
     *
     * <p>与云盘配置页同一口径：它是<b>另一个页</b>（要占满 overlay、要接 BACK 路由），
     * 由 {@code PageOverlay} 承载；而曲库页只是「一个入口」。
     */
    private PageOverlay musicSourcesOverlay;
    /**
     *
     * <p>与「音乐服务器」页同一口径：它是<b>另一个页</b>（要占满 overlay、要接 BACK 路由），
     * 由 {@code PageOverlay} 承载；曲库页只是「一个入口」。
     */
    private PageOverlay musicTagOverlay;
    /** 当前开着的「编辑标签」页（收页时要把它摘掉）。 */
    private com.lykeke.launcher.music.MusicTagEditPageView musicTagPage;

    /**
     *
     * <p><b>修的是什么</b>：右上角的悬浮返回钮（{@code desktop/BackButton}）平时 {@code GONE}，
     * 显隐由宿主的层清单现算（{@code LauncherNavigation#syncBackButton}）。可它只在
     * {@code LauncherActivity} 自己那几个出口（Dock 媒体格、菜单、抽屉…）里被调过——
     * 而本类（{@link LauncherPages}）是<b>另一条</b>打开全屏页的路：
     * {@code OpenIntentHost#consumeMusic}、桌面音乐卡的 {@code setMusicOpenListener}、
     * {@code AppDrawerHost} 里点音乐类应用，三条都直接调 {@link #openMusic()}。
     * {@code OPEN_MUSIC} 广播进页后 {@code view_back_button} 在 uiautomator 里根本不存在），
     * 触摸用户全屏看歌，右上角什么也没有——这就是用户说的「别人怎么返回」。
     *
     * <p><b>为什么放在本类而不是逐个补调用点</b>：三个调用点各有各的来处，
     * 补一处漏两处才是这个缺陷的成因。「页开了 / 页关了」这件事只有本类知道，
     * 所以出口也放这里：<b>任何一条入口打开 / 关闭全屏页，宿主都被通知到一次</b>。
     */
    public interface PageStateListener {
        /** 全屏页的开关状态可能变了（打开 / 关闭都算）。 */
        void onPageStateChanged();
    }

    /** 页开关的出口；null 时本类退化成旧行为（不通知，单测与无宿主场景照旧）。 */
    private PageStateListener pageStateListener;

    /**
     *
     * <p>页开着时它的后代不许再拿焦点，否则方向键会从全屏页漏回桌面（见
     * {@link #syncOutsideFocus()}）。由宿主注入；为 null 时本类不动焦点策略，
     * 旧调用点与单测因此一个字都不用改。
     */
    private android.view.ViewGroup outside;

    public LauncherPages(Activity activity, FrameLayout overlay) {
        this(activity, overlay, null);
    }

    /**
     * @param activity  宿主页面
     * @param overlay   全屏页容器
     * @param musicHost 桌面音乐宿主；null 时音乐页退回自建控制器（旧行为）
     */
    public LauncherPages(Activity activity, FrameLayout overlay, DesktopMusicHost musicHost) {
        this.activity = activity;
        this.overlay = overlay;
        this.musicHost = musicHost;
        // 只有真的点了那枚按钮才会 show）
        this.cloudSetupOverlay = activity == null ? null : new PageOverlay(activity);
        this.musicSourcesOverlay = activity == null ? null : new PageOverlay(activity);
        this.musicTagOverlay = activity == null ? null : new PageOverlay(activity);
    }

    /**
     *
     * <p>与 {@code AppDrawerHost} / {@code AppPickerHost} 同一条契约：四个入口都问
     * {@link IAppOpener#open(String)}，于是「抽屉里能嵌、最近任务里不能嵌」不会发生。
     *
     * @param opener 策略出口；null 时退回直接 {@code launchApp}
     */
    public void setAppOpener(IAppOpener opener) {
        this.opener = opener;
    }

    /**
     *
     * <p>注入后，本类每打开 / 关闭一个全屏页都会通知一次，宿主据此刷新右上角返回钮的显隐。
     * 不注入时什么都不发生（单测与无宿主场景照旧）。
     *
     * @param listener 出口；null 表示不通知
     */
    public void setPageStateListener(PageStateListener listener) {
        this.pageStateListener = listener;
    }

    /**
     *
     * <p>合成一个入口只为一件事：{@code LauncherActivity} 已贴 500 行纯代码上限，
     * 多一行就撞穿。两件事本来就是同一件事的两半——
     * 「页开了要告诉宿主」与「页开了页外不许拿焦点」都在 {@link #notifyPageStateChanged()} 里落地，
     * 分成两个 setter 只是让调用方多写一行。
     *
     * @param listener 页开关出口；null 表示不通知
     * @param outside  页外那一层容器；null 表示不管焦点策略
     */
    public void attachHost(PageStateListener listener, android.view.ViewGroup outside) {
        this.pageStateListener = listener;
        this.outside = outside;
        syncOutsideFocus();
    }

    /**
     *
     * @param outside 页外那一层（桌面模式容器 / Dock 所在的容器）；null 表示不管
     */
    public void setOutsideFocusHost(android.view.ViewGroup outside) {
        this.outside = outside;
        syncOutsideFocus();
    }

    /** 通知宿主「页开关可能变了」：出口没接时静默跳过。 */
    private void notifyPageStateChanged() {
        // 全屏页盖满整块屏，底下的桌面不该再是该页的下一站。
        syncOutsideFocus();
        if (pageStateListener != null) {
            pageStateListener.onPageStateChanged();
        }
    }

    /**
     *
     * <p><b>修的是什么</b>：全屏页是 {@code overlay} 里一个 {@code MATCH_PARENT} 的子视图，
     * 而 {@code overlay} 是 {@code FrameLayout} 的<b>兄弟</b>——底下的模式容器
     * （{@code fl_mode_container}，它 {@code focusable=true}、里面还有一排可获焦的磁贴）
     * 焦点直接落到底下那张<b>胎压卡</b>上；再按几次就停在桌面，页里的控件一格都到不了。
     * 触摸用户看不出这件事，方控 / 方向键用户则完全用不了这一页。
     *
     * <p><b>做法</b>：页出口那一个容器（{@code fl_page_overlay} 与它底下的兄弟一起看）
     * 由宿主给；本类只在「页开着」时把它设成 {@code FOCUS_BLOCK_DESCENDANTS}，
     * 页关掉再还成 {@code FOCUS_AFTER_DESCENDANTS}。
     * 这样焦点遍历只在页里打转——这与 {@code music/RadioPanel} 收住内部控件用的是同一个手段。
     *
     * <p><b>为什么不逐个把磁贴设成不可聚焦</b>：那要改桌面所有磁贴的显隐链，
     * 而「谁在页里、谁在页外」只有页容器知道；改容器一处，加多少磁贴都不用再管。
     */
    private void syncOutsideFocus() {
        if (outside == null) {
            return;
        }
        boolean open = isPageOpen();
        outside.setDescendantFocusability(open
                ? android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                : android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    // ---------------- 音乐全屏页 ----------------

    public boolean isMusicOpen() {
        return musicPage != null;
    }

    /** 打开内置音乐页。 */
    public void openMusic() {
        if (musicPage != null || overlay == null) {
            return;
        }
        // 复用桌面那一份控制器：卡片切了来源，这一页看到的就是那一个来源
        musicPage = new MusicPageView(activity,
                musicHost == null ? null : musicHost.controller());
        // 出口在这里接——音乐页不认识 ui/CloudSettingsPage，本类也不认识它的内部。
        musicPage.setCloudSetupLauncher(new MusicPageView.CloudSetupLauncher() {
            @Override
            public void openCloudSetup() {
                openCloudSetupPage();
            }
        });
        musicPage.setLibraryLauncher(new MusicPageView.LibraryLauncher() {
            @Override
            public void openLibrary() {
                openMusicLibrary();
            }
        });
        musicPage.setQueueLauncher(new MusicQueueLauncher() {
            @Override
            public void openQueue() {
                openMusicQueue();
            }
        });
        overlay.setVisibility(android.view.View.VISIBLE);
        overlay.addView(musicPage,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        // **必须放在 addView 之后**：宿主现算层清单，页还没挂时它读到的是「没有层」。
        notifyPageStateChanged();
    }


    /**
     *
     * <p><b>从音乐页进，按返回回音乐页</b>：曲库页与音乐页共用同一个 overlay，
     * 同一时刻只显示一个；关掉曲库页时把音乐页重新挂回去（用户正好回到来处）。
     *
     * <p><b>共用同一份控制器</b>：曲库页里起的播就是音乐页那一首，
     * 封面 / 歌词 / 进度沿用既有回调——不新建第二个播放器。
     */
    public void openMusicLibrary() {
        if (libraryPage != null || overlay == null || activity == null) {
            return;
        }
        libraryPage = new MusicLibraryPageView(activity,
                musicHost == null ? null : musicHost.controller(), libraryHost());
        // **先把音乐页摘掉再挂曲库页**。
        // 实测漏这一步的后果：两层都是 MATCH_PARENT 全屏，曲库页盖在音乐页上但音乐页
        // 仍在底下绘制——两张页的控件同时出现在界面上（页签、播放键、来源片混在一起），
        // 而且曲库页的背景是近透明的，底下的音乐页整块透出来，看着像布局坏了。
        // 本方法的注释本来就写着「同一时刻只显示一个」，这里把它落实到代码上。
        if (musicPage != null && musicPage.getParent() == overlay) {
            overlay.removeView(musicPage);
        }
        overlay.setVisibility(android.view.View.VISIBLE);
        overlay.addView(libraryPage,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        // 曲库页打开时 setListener 已被调用，此处不再需要额外动作。
    }

    /**
     * 曲库页的宿主出口（返回 / 重扫 / 音乐服务器 / 改标签四件事）。
     *
     * <p><b>为什么单独一个方法</b>：{@link #openMusicLibrary()} 已经贴着 50 行门槛，
     * 而这四件事与「怎么把曲库页挂上去」是两条互不相干的话。
     *
     * @return 出口（永远非 null）
     */
    private MusicLibraryPageView.Host libraryHost() {
        return new MusicLibraryPageView.Host() {
            @Override
            public void onLibraryClosed() {
                closeMusicLibrary();
            }

            @Override
            public void onRescanRequested() {
                rescanLocalLibraryNow();
            }

            /**
             * 开「添加来源」页。
             */
            @Override
            public void onMusicSourcesRequested() {
                openMusicSources();
            }

            /**
             * 开「编辑标签」页。
             */
            @Override
            public void onTagEditRequested(com.lykeke.launcher.music.LocalSong song) {
                openMusicTagEdit(song);
            }
        };
    }

    /**
     * 关闭曲库页：摘掉曲库页，把音乐页挂回 overlay。
     *
     * <p><b>音乐页原来就在 overlay 里吗</b>：不一定——本页是覆盖在音乐页之上的，
     * 所以关掉它时要把音乐页重新 {@code addView} 回去，否则用户看到的是空屏。
     */
    public void closeMusicLibrary() {
        if (libraryPage == null) {
            return;
        }
        if (overlay != null) {
            overlay.removeView(libraryPage);
            overlay.setVisibility(android.view.View.VISIBLE);
            if (musicPage != null && musicPage.getParent() == null) {
                overlay.addView(musicPage,
                        new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT));
            }
        }
        libraryPage = null;
    }


    /**
     *
     * <p><b>与曲库页同一套路由</b>：从音乐页进、按返回回音乐页、共用同一个 overlay，
     * 同一时刻只显示一个。队列本体由控制器持有（{@code MusicPageController#queue()}），
     * 本页只负责渲染与发动作。
     */
    public void openMusicQueue() {
        if (queuePage != null || overlay == null || activity == null) {
            return;
        }
        final MusicPageController controller = musicHost == null ? null : musicHost.controller();
        queuePage = new MusicQueuePageView(activity,
                controller == null ? null : controller.queue());
        queuePage.setCommand(new MusicQueuePageView.Command() {
            @Override
            public void run(int command, int index) {
                applyQueueCommand(controller, command, index);
            }
        });
        queuePage.setPlayRequest(new MusicQueuePageView.PlayRequest() {
            @Override
            public void onPlayRequested(String path) {
                playQueueItem(controller, path);
            }
        });
        queuePage.setCloseRequest(new MusicQueuePageView.CloseRequest() {
            @Override
            public void run() {
                closeMusicQueue();
            }
        });
        // **先把音乐页摘掉再挂队列页**（与曲库页同一口径：两层都是 MATCH_PARENT，
        if (musicPage != null && musicPage.getParent() == overlay) {
            overlay.removeView(musicPage);
        }
        overlay.setVisibility(android.view.View.VISIBLE);
        overlay.addView(queuePage,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        //
        // 队列页是覆盖在音乐页之上的，音乐页被摘走时焦点跟着它一起没了，
        // 而焦点不会自动落到覆盖页的第一枚控件上。
        // 不显式交的话：打开队列页之后**没有任何视图持焦**——
        // 首按方向键无处可去，除 BACK 外整页是死的。
        // （实测佐证：队列页截图里动作条四枚片全无焦点环，
        //   而同一份代码的曲库页「新建歌单」片持焦时环清晰。）
        queuePage.takeFocus();
    }

    /**
     * 把队列动作转给控制器（队列的宿主）。
     *
     * <p><b>为什么动作不在页面里直接改队列</b>：队列要落盘，还要让当前曲跟着走。
     * 那两件事都在控制器那一侧（{@code PlayQueue} + {@code QueueHolder}）。
     * 页面自己改一份队列等于多了一个真相，落盘的那份与显示的那份迟早对不上。
     *
     * @param controller 控制器；null 时什么都不做
     * @param command    动作码
     * @param index      作用的行下标
     */
    private void applyQueueCommand(MusicPageController controller, int command, int index) {
        if (controller == null || queuePage == null) {
            return;
        }
        switch (command) {
            case MusicQueuePageView.COMMAND_MOVE_UP:
                controller.moveQueueTrack(index, index - 1);
                break;
            case MusicQueuePageView.COMMAND_MOVE_DOWN:
                controller.moveQueueTrack(index, index + 1);
                break;
            case MusicQueuePageView.COMMAND_REMOVE:
                controller.removeQueueTrack(index);
                break;
            case MusicQueuePageView.COMMAND_CLEAR:
                controller.clearQueue();
                break;
            default:
                return;
        }
        queuePage.reload();
    }

    /** 关闭队列页：摘掉队列页，把音乐页挂回 overlay。 */
    public void closeMusicQueue() {
        if (queuePage == null) {
            return;
        }
        if (overlay != null) {
            overlay.removeView(queuePage);
            overlay.setVisibility(android.view.View.VISIBLE);
            if (musicPage != null && musicPage.getParent() == null) {
                overlay.addView(musicPage,
                        new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT));
            }
        }
        queuePage = null;
    }

    /**
     * 点队列里的某一首：起播它。
     *
     * <p><b>为什么不走 {@code playAt(int)}</b>：那条路的语义是「点歌 = 按曲库顺序
     * 整条重建队列」。用户在队列页上排好的顺序会被一次点击冲掉——
     * 队列页存在的前提就是「顺序是用户自己定的」。
     * 所以走控制器的「按路径起播队列项」那条口（队列顺序不动，只挪游标）。
     *
     * @param controller 控制器；null 时什么都不做
     * @param path       曲目路径
     */
    private void playQueueItem(MusicPageController controller, String path) {
        if (controller == null || path == null) {
            return;
        }
        controller.playQueuePath(path);
    }
    /**
     *
     * <p><b>两个页面同时存在的处理</b>：音乐页是嵌在本 Activity 的 overlay 里的视图，
     * 云盘设置页走的是 {@code PageOverlay}（Dialog）。两个都开着的话，Dialog 关掉后
     * 用户正好回到音乐页——这正是我们要的：填完地址按返回，人还在音乐页，再点一次云盘就通了。
     *
     * <p><b>为什么保存完要重连</b>：{@code MusicPageController} 在切源那一次已经把凭据读进
     * 内存，用户新填的地址不重连是读不到的。这里接它的既有入口 {@code reloadCloudConfig()}。
     */
    private void openCloudSetupPage() {
        if (activity == null || activity.isFinishing() || cloudSetupOverlay == null) {
            return;
        }
        cloudSetupOverlay.open(FeatureFlags.FEATURE_CLOUD_SETTINGS,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        return new CloudSettingsPage(activity, new CloudCredentialStore(activity),
                                new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        cloudSetupOverlay.close();
                                        reloadMusicCloudConfig();
                                    }
                                });
                    }
                }, false);
    }

    /**
     *
     * <p><b>入口唯一</b>：曲库页顶部那枚「音乐服务器」——
     * 本页<b>不进</b>音乐页来源片（那是「正在放哪一路」），
     * 也<b>不进</b>搜索页来源下拉（那是「用哪个搜索服务找歌」）——
     * 三处「来源」语义互不借用（界面规范 §8.14.1 / §8.14.2）。
     *
     * <p><b>承载走 {@code PageOverlay}</b>：与云盘配置页同一口径——
     * 它是<b>另一个页</b>，要占满 overlay、要接 BACK 路由；
     * 曲库页只是「一个入口」，它自己不开页（那会重复写一遍显隐 / 返回 / 焦点交接）。
     */
    public void openMusicSources() {
        if (activity == null || activity.isFinishing() || musicSourcesOverlay == null) {
            return;
        }
        musicSourcesOverlay.open(FeatureFlags.FEATURE_MUSIC_SOURCES,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        return new MusicSourcesPageView(activity,
                                MusicStores.sources(activity),
                                new MusicSourcesPageView.Host() {
                                    @Override
                                    public void onClosed() {
                                        musicSourcesOverlay.close();
                                    }
                                });
                    }
                }, true);
    }

    /**
     *
     * <p><b>入口唯一</b>：曲库页<b>本机歌曲行</b>行尾的第三枚动作片「改标签」。
     * 远端行没有那枚片——远端歌没有本机文件可写。
     *
     * <p><b>承载走 {@code PageOverlay}</b>：与「音乐服务器」页同一口径——
     * 它是<b>另一个页</b>，要占满 overlay、要接 BACK 路由；
     * 曲库页只是「一个入口」，它自己不开页。
     *
     * @param song 要改标签的那一首本机曲
     */
    public void openMusicTagEdit(final com.lykeke.launcher.music.LocalSong song) {
        if (activity == null || activity.isFinishing() || musicTagOverlay == null
                || song == null) {
            return;
        }
        musicTagOverlay.open(FeatureFlags.FEATURE_MUSIC_TAG_EDIT,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        musicTagPage = new com.lykeke.launcher.music.MusicTagEditPageView(activity,
                                song, new com.lykeke.launcher.music.MusicTagEditPageView.Host() {
                                    @Override
                                    public void onClosed() {
                                        closeMusicTagEdit();
                                    }

                                    @Override
                                    public void onTagScanned() {
                                        rescanLocalLibraryNow();
                                    }
                                });
                        return musicTagPage;
                    }
                }, true);
    }

    /** 关闭「编辑标签」页。 */
    public void closeMusicTagEdit() {
        if (musicTagOverlay != null) {
            musicTagOverlay.close();
        }
        musicTagPage = null;
    }

    /** 云盘配置可能变了：让音乐页那份控制器重读一次（幂等，没在云盘态时什么都不做）。 */
    private void reloadMusicCloudConfig() {
        if (musicPage != null && musicController() != null) {
            musicController().reloadCloudConfig();
        }
    }

    /** 桌面音乐控制器；没装好时 null（曲库重扫 / 云盘配置重读都用这一个入口）。 */
    private MusicPageController musicController() { return musicHost == null ? null : musicHost.controller(); }

    /** 让曲库重新拉一次（MediaStore 里已经有新数据）。 */
    private void rescanLocalLibraryNow() {
        MusicPageController controller = musicController();
        if (controller != null) {
            controller.rescanLocalLibrary();
        }
    }

    /** 关闭音乐页：摘除视图，MusicPageView.onDetachedFromWindow 里释放播放器与线程。 */
    public void closeMusic() {
        // 叠在音乐页之上的队列页一并摘掉：不摘的话队列页的视图会留在 overlay 里，
        // 而 musicPage 字段已置 null——下次开音乐页就会两张全屏页叠在一起
        closeMusicQueue();
        if (musicPage != null && overlay != null) {
            overlay.removeView(musicPage);
            overlay.setVisibility(android.view.View.GONE);
        }
        musicPage = null;
        notifyPageStateChanged();
    }

    // ---------------- 天气详情页 ----------------

    /** 是否有任一全屏页开着（音乐页 / 曲库页 / 天气详情页 / 最近任务页）。BACK 路由与手势拦截都看这一句。 */
    public boolean isPageOpen() {
        return musicPage != null || libraryPage != null || queuePage != null
                || weatherPage != null || recentPage != null;
    }

    /** 打开天气详情页（与音乐页共用同一个 overlay，重复打开只保留一个）。 */
    public void openWeatherDetail(Weather weather) {
        if (weatherPage != null || overlay == null || activity == null) {
            return;
        }
        weatherPage = new WeatherDetailPage(activity, weather, v -> closeWeatherDetail());
        overlay.setVisibility(android.view.View.VISIBLE);
        overlay.addView(weatherPage,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        weatherPage.requestInitialFocus();
        notifyPageStateChanged();
    }

    /** 关闭天气详情页：摘除视图；播放器与线程不归本页管，无额外释放。 */
    public void closeWeatherDetail() {
        if (weatherPage != null) {
            if (overlay != null) {
                overlay.removeView(weatherPage);
                if (musicPage == null) {
                    overlay.setVisibility(android.view.View.GONE);
                }
            }
            weatherPage = null;
        }
        notifyPageStateChanged();
    }

    /**
     * 关掉当前打开的那一个全屏页：优先最近任务页，再天气详情页，最后音乐页。
     *
     * <p>三页共用同一个 overlay，同一时刻最多只有一个；BACK 与 Dock「主页」都走这里，
     * 各自的行为与只此一页时完全一致。
     */
    public void closeTopPage() {
        if (recentPage != null) {
            closeRecentTasks();
            return;
        }
        if (queuePage != null) {
            //
            // 之前这里没有 queuePage 分支：队列页开着时 page 字段 musicPage 仍非 null，
            // 于是 BACK 一路走到 closeMusic()——把整个音乐页关掉回到桌面，
            // 而队列页的视图还挂在 overlay 上（overlay 被置 GONE），musicPage 字段却被置 null。
            // 实测：队列页按 BACK 直接回到桌面（G02_after_queue_back.png）。
            closeMusicQueue();
            return;
        }
        if (libraryPage != null) {
            if (libraryPage.closeInnerLayer()) {
                return;
            }
            closeMusicLibrary();
            return;
        }
        if (weatherPage != null) {
            closeWeatherDetail();
            return;
        }
        closeMusic();
    }


    /** 最近任务页是否开着。DPAD 左右与 BACK 的拦截都靠这一句。 */
    public boolean isRecentTasksOpen() { return recentPage != null; }

    /**
     * 打开最近任务页。
     *
     * <p>内容来自 {@link RecentAppHistory} 自记的历史（零权限方案 A），显示名与打开动作
     * 经 {@link RecentTaskPage.Host} 回调交给本类：{@code ui/} 不认识 {@code AppItem}，
     * 也不认识 {@link LauncherManager}。
     *
     * <p>与音乐页 / 天气页共用同一个 overlay，重复打开只保留一个。
     */
    public void openRecentTasks() {
        if (recentPage != null || overlay == null || activity == null) {
            return;
        }
        recentPage = new RecentTaskPage(activity, SettingsStores.recentHistory(activity),
                new RecentTaskHost());
        overlay.setVisibility(android.view.View.VISIBLE);
        overlay.addView(recentPage,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        recentPage.requestInitialFocus();
        notifyPageStateChanged();
    }

    /** 关闭最近任务页：摘除视图；不落盘、不释放别的资源。 */
    public void closeRecentTasks() {
        if (recentPage == null) {
            return;
        }
        if (overlay != null) {
            overlay.removeView(recentPage);
            if (musicPage == null && weatherPage == null) {
                overlay.setVisibility(android.view.View.GONE);
            }
        }
        // 用户在设置里改一次时段，进程里所有早就关掉的页面都被翻一遍配色。
        recentPage.unbindGlass();
        recentPage = null;
        notifyPageStateChanged();
    }

    /**
     * 页面对宿主的三个问题：叫什么名字 / 打开它 / 关页。
     *
     * <p>名字取 {@link LauncherManager#queryApps()} 同一份清单（别名已覆盖），查不到回落包名；
     * {@link LauncherManager#launchApp} 那条唯一收口），于是从本页打开应用会顺带把自己置顶，
     * 不需要本页再记一次。
     */
    private final class RecentTaskHost implements RecentTaskPage.Host {

        @Override
        public String labelOf(String packageName) {
            if (packageName == null) {
                return "";
            }
            LauncherManager manager = activity == null
                    ? null : LauncherManager.getInstance(activity);
            if (manager != null) {
                for (AppItem item : manager.queryApps()) {
                    if (packageName.equals(item.getPackageName())) {
                        return item.getLabel();
                    }
                }
            }
            return packageName;     // 查不到（已卸载 / 没有启动入口）如实显示包名
        }

        @Override
        public void openApp(String packageName) {
            if (activity == null) {
                return;
            }
            // 该出口内部落的仍是 LauncherManager#launchApp，历史记录点没变。
            if (opener != null) {
                if (opener.open(packageName)) {
                    closeRecentTasks();
                }
                return;
            }
            LauncherManager manager = LauncherManager.getInstance(activity);
            if (manager != null && manager.launchApp(activity, packageName, null)) {
                closeRecentTasks();
            }
        }

        @Override
        public void dismiss() {
            closeRecentTasks();
        }
    }

    // ---------------- 壁纸选择页 ----------------

    /** 壁纸选择页：Dialog 承载 {@link WallpaperPage}，重复打开只保留一个。 */
    public void openWallpaper() {
        if (activity == null) {
            return;
        }
        if (wallpaperDialog != null && wallpaperDialog.isShowing()) {
            return;
        }
        wallpaperDialog = new Dialog(activity);
        wallpaperDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        wallpaperDialog.setContentView(new WallpaperPage(activity,
                WallpaperController.getInstance(activity)));
        wallpaperDialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                wallpaperDialog = null;
            }
        });
        wallpaperDialog.show();
        //
        // 系统 {@code Dialog} 的默认窗口是「宽 = 屏宽 × 62%、高 = 内容自适应」，
        // 而本页是 {@code match_parent} 的两份 weight 布局（预览 / 网格·视频清单）。
        // 窗口被压成 401×393 之后，两份 weight 平分下来的槽位只剩 135px：
        // 视频清单段（标题 36 + 取消按钮 56）占完就只剩 11px 的列表视口，
        // 行明明在（MediaStore 里 3 条 mp4 已加载），用户一条都看不见。
        // 与 {@code ui/PageOverlay} 同一套窗口属性：铺满屏、底透明、背后压一点点暗。
        Window window = wallpaperDialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            // Dialog 窗口默认带一层不透明的 windowBackground，
            // 会把 PageGlassBinder 铺的玻璃整个盖成一块黑板。
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            // 底透明之后，玻璃后面直接透出下层页面（实测透了整个设置页）：
            // 要像 PageOverlay 那样给窗口补一层极轻的暗场，
            // 把「后面有东西」交代清楚，而不是让两张页叠在一起。
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.18f);
        }
    }

    /**
     * 系统图片选择器结果转发（壁纸自选图，P1-4）。
     *
     * <p>只转交，不解析：URI 存成私有副本与合法性判定都在壁纸模块内完成，
     * 本类只把结果递给 {@link WallpaperImagePicker} 那层静态桥，页面下次挂载时自取。
     *
     * （{@link com.lykeke.launcher.music.MusicTagCoverPicker}）——
     * 两个模块各占一个请求码，不会串。
     *
     * @return true 表示是本模块的请求码，调用方不必再往下传
     */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (WallpaperImagePicker.deliver(requestCode, resultCode, data)) {
            return true;
        }
        if (com.lykeke.launcher.music.MusicTagCoverPicker.deliver(requestCode, resultCode, data)) {
            deliverCoverToTagPage();
            return true;
        }
        return false;
    }

    /**
     *
     * <p><b>为什么用静态桥而不是直接把 URI 传给页面</b>：选择器可能把页面所在的
     * Activity 重建（页面被摘掉），结果就无处可送。静态桥暂存一枚 URI，
     * 页面重建后自己取走（与 {@code WallpaperImagePicker} 同一副骨架）。
     */
    private void deliverCoverToTagPage() {
        android.net.Uri uri = com.lykeke.launcher.music.MusicTagCoverPicker.consume();
        if (uri == null || musicTagPage == null) {
            return;
        }
        musicTagPage.onCoverPicked(uri);
    }
}
