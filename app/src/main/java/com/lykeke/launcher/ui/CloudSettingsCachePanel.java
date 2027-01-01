package com.lykeke.launcher.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudConfig;
import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.cloud.CloudFileCache;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 云盘设置页「音频缓存」段控制器：占用展示、五档上限切换、一键清空与方向键左右链。
 *
 * <p><b>只经 cloud 公开 API</b>：读上限走 {@link CloudCredentialStore#load()} 的
 * {@link CloudConfig#cacheLimitMb}，写上限走 {@link CloudCredentialStore#saveCacheLimit(int)}
 * （五档取自 {@link CloudConfig#CACHE_LIMIT_CHOICES_MB}），占用与清空走
 * {@link CloudFileCache#create(File)} 的 {@code totalBytes()} / {@code clear()}。
 * 缓存目录与 {@code CloudBrowser} 同一根（应用 {@code getCacheDir()}），不 import
 * {@code music/}、不碰 {@code SharedPreferences}、不打日志。
 *
 * <p><b>线程与晚到回调</b>：扫盘与删文件放在本面板自建的单线程池串行执行，与页面
 * 「测试连接」的网络请求互不排队；结果用主线程 {@link Handler} 投回，并过 {@link CloudCacheFormat.Tickets}
 * 与 {@code detached} 两道闸。{@link #detach()} 停收新任务、撤掉未跑回调并 {@code shutdownNow()}
 * 线程池，晚到的后台结果不再碰任何 View。
 */
final class CloudSettingsCachePanel {

    private static final int[] LIMIT_BUTTON_IDS = {
            R.id.btn_cloud_settings_cache_limit_0,
            R.id.btn_cloud_settings_cache_limit_100,
            R.id.btn_cloud_settings_cache_limit_200,
            R.id.btn_cloud_settings_cache_limit_500,
            R.id.btn_cloud_settings_cache_limit_1024
    };

    private final View root;
    private final CloudCredentialStore store;
    private final CloudFileCache cache;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Button[] limitButtons = new Button[CloudConfig.CACHE_LIMIT_CHOICES_MB.length];
    private final CloudCacheFormat.Tickets tickets = new CloudCacheFormat.Tickets();

    private TextView usageView;
    private TextView statusView;
    private Button clearButton;
    private ExecutorService cacheWorker;
    private int currentLimitMb;
    private boolean night;
    private volatile boolean detached;

    CloudSettingsCachePanel(View root, CloudCredentialStore store) {
        this.root = root;
        this.store = store;
        this.cache = CloudFileCache.create(cacheRootOf(root == null ? null : root.getContext()));
        this.night = PageNightMode.isNight();
        this.currentLimitMb = store != null
                ? store.load().cacheLimitMb : CloudConfig.DEFAULT_CACHE_LIMIT_MB;
        collectViews();
        bindActions();
        paint(night);
        submitTask(false);
    }

    /** 日夜切档或重铺玻璃时刷选中态（选中＝强调底加粗，未选＝常规玻璃片）。 */
    void paint(boolean isNight) {
        night = isNight;
        int selected = CloudCacheFormat.choiceIndexOf(currentLimitMb);
        for (int i = 0; i < limitButtons.length; i++) {
            FrostedPageChrome.styleGlassButton(limitButtons[i], night, i == selected);
        }
        FrostedPageChrome.styleGlassButton(clearButton, night, false);
    }

    /** 页面 {@code onDetachedFromWindow} 时调用：此后一切回调都不再碰界面。 */
    void detach() {
        detached = true;
        tickets.next();
        main.removeCallbacksAndMessages(null);
        if (cacheWorker != null) {
            cacheWorker.shutdownNow();
            cacheWorker = null;
        }
    }

    // ---------------- 装配 ----------------

    private void collectViews() {
        usageView = (TextView) root.findViewById(R.id.tv_cloud_settings_cache_usage);
        statusView = (TextView) root.findViewById(R.id.tv_cloud_settings_cache_status);
        clearButton = (Button) root.findViewById(R.id.btn_cloud_settings_cache_clear);
        for (int i = 0; i < LIMIT_BUTTON_IDS.length; i++) {
            limitButtons[i] = (Button) root.findViewById(LIMIT_BUTTON_IDS[i]);
        }
    }

    private void bindActions() {
        for (int i = 0; i < limitButtons.length; i++) {
            final int limitMb = CloudConfig.CACHE_LIMIT_CHOICES_MB[i];
            if (limitButtons[i] != null) {
                limitButtons[i].setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        chooseLimit(limitMb);
                    }
                });
            }
        }
        if (clearButton != null) {
            clearButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    clearCache();
                }
            });
        }
        bindHorizontalFocus();
    }

    /**
     * 同一排五个档位按钮的 LEFT / RIGHT 显式串联（两端封口自指）。
     * {@link FocusChain#link} 只动 UP / DOWN 不碰左右，这条横排链在重接链后依然有效。
     */
    private void bindHorizontalFocus() {
        for (int i = 0; i < limitButtons.length; i++) {
            Button button = limitButtons[i];
            if (button == null) {
                continue;
            }
            int left = limitButtons[Math.max(0, i - 1)] != null
                    ? limitButtons[Math.max(0, i - 1)].getId() : button.getId();
            int right = limitButtons[Math.min(limitButtons.length - 1, i + 1)] != null
                    ? limitButtons[Math.min(limitButtons.length - 1, i + 1)].getId() : button.getId();
            button.setNextFocusLeftId(left);
            button.setNextFocusRightId(right);
        }
    }

    // ---------------- 交互 ----------------

    private void chooseLimit(int limitMb) {
        if (detached || !CloudCacheFormat.isChoice(limitMb)) {
            return;
        }
        boolean saved = store != null && store.saveCacheLimit(limitMb);
        if (!saved) {
            setStatus(R.string.cloud_settings_cache_status_failed);
            return;
        }
        currentLimitMb = store.load().cacheLimitMb;
        paint(night);
        if (limitMb == 0) {
            setStatus(R.string.cloud_settings_cache_status_limit_zero);
        } else {
            setStatusText(getString(R.string.cloud_settings_cache_status_limit, limitMb));
        }
    }

    private void clearCache() {
        if (detached) {
            return;
        }
        setStatus(R.string.cloud_settings_cache_status_clearing);
        submitTask(true);
    }

    // ---------------- 后台磁盘任务与主线程回写 ----------------

    private void submitTask(final boolean clearFirst) {
        if (detached) {
            return;
        }
        final int ticket = tickets.next();
        if (usageView != null && !clearFirst) {
            usageView.setText(R.string.cloud_settings_cache_usage_loading);
        }
        try {
            executor().execute(new Runnable() {
                @Override
                public void run() {
                    runDiskTask(ticket, clearFirst);
                }
            });
        } catch (RuntimeException rejected) {
            if (tickets.valid(ticket, detached)) {
                setStatus(R.string.cloud_settings_cache_status_failed);
            }
        }
    }

    /** 后台线程：先清（若是清空动作）再量占用，同一线程池串行保证先旧后新。 */
    private void runDiskTask(int ticket, boolean clearFirst) {
        long used;
        try {
            if (clearFirst) {
                cache.clear();
            }
            used = cache.totalBytes();
        } catch (RuntimeException failed) {
            used = -1L;
        }
        final long result = used;
        main.post(new Runnable() {
            @Override
            public void run() {
                applyDiskResult(ticket, clearFirst, result);
            }
        });
    }

    private void applyDiskResult(int ticket, boolean clearFirst, long used) {
        if (!tickets.valid(ticket, detached)) {
            return;
        }
        if (used < 0L) {
            if (usageView != null) {
                usageView.setText(R.string.cloud_settings_cache_usage_unknown);
            }
            setStatus(R.string.cloud_settings_cache_status_failed);
            return;
        }
        if (usageView != null) {
            usageView.setText(getString(R.string.cloud_settings_cache_usage_format,
                    CloudCacheFormat.formatBytes(used)));
        }
        if (clearFirst) {
            setStatus(used == 0L
                    ? R.string.cloud_settings_cache_status_cleared
                    : R.string.cloud_settings_cache_status_partial);
        }
    }

    private ExecutorService executor() {
        if (cacheWorker == null) {
            cacheWorker = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread thread = new Thread(r, "lykeke-cloud-cache");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                }
            });
        }
        return cacheWorker;
    }

    /** 与 {@code CloudBrowser} 同一缓存根：应用级 {@code getCacheDir()}（{@code CloudFileCache} 自拼子目录）。 */
    private static File cacheRootOf(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getCacheDir();
    }

    private String getString(int resId, Object... args) {
        Context context = root == null ? null : root.getContext();
        return context == null ? "" : context.getString(resId, args);
    }

    private void setStatus(int resId) {
        if (statusView != null) {
            statusView.setText(resId);
        }
    }

    private void setStatusText(String text) {
        if (statusView != null) {
            statusView.setText(text);
        }
    }
}
