package com.lykeke.launcher.desktop;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.domain.MediaKeys;
import com.lykeke.launcher.music.BluetoothTitle;
import com.lykeke.launcher.music.CardSourceCycle;
import com.lykeke.launcher.music.CoverLoader;
import com.lykeke.launcher.music.CoverSearch;
import com.lykeke.launcher.music.DesktopLyricController;
import com.lykeke.launcher.music.LyricWindowListener;
import com.lykeke.launcher.music.LyricWipeTextView;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.motion.MarqueeMotion;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.CardPressFeedback;
import com.lykeke.launcher.ui.CoverGlowPainter;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 桌面正在播放音乐磁贴。
 *
 * <p>封面 + 歌名/歌手 + <b>当前歌词行</b> + 三键播放控制。歌词就在桌面上，
 * 用户不必进全屏页才看得到；点封面/歌名仍可进全屏页看三行大歌词。
 *
 * <p>歌词由 {@link DesktopLyricController}（domain 层）取词与计时，本类只把回调结果
 * 画到 {@link LyricWipeTextView} 上，自己不读文件、不联网、不起线程。
 * 磁贴不可见时自动冻结歌词计时并停表，老车机上不空转。
 *
 * <p>封面（P0-1）：外部音乐应用的通知里没有封面地址，按歌名 / 歌手查一次三源封面，
 * 再交 {@link CoverLoader} 下载解码；加载中 / 失败 / 无封面一律回落
 * {@code ic_vinyl_cover} 占位。
 *
 * （本地 → 云盘 → 已装音乐 App）。为什么不做一排 chip 也不弹选择层、以及为什么
 * 切完必须回读来源确认，全写在 {@link CardSourceCycle} 的类注释里。本类只负责
 * 「把片画对、把点按转成一次 cycle、把结果说一句人话」。
 */
public class MusicCardView extends LinearLayout implements DesktopLyricController.Listener,
        CoverLoader.Observer, AdaptiveGlassCard {

    /** 点击封面 / 歌名区域时由宿主打开音乐全屏页（宿主走能力门，卡片不自己开页面）。 */
    public interface OnOpenPageListener {
        void onOpenPage();
    }

    /**
     * 没有歌词时的提示文案，与全屏页保持同一句（取自 {@code R.string.music_card_no_lyric}）。
     *
     * <p>为什么留一个字段而不是每次读资源：整个类有 5 处要用它，且构造期就要先填一次占位，
     * 每次 {@code getString} 在多处重复读同一份资源没有意义。
     */
    private String noLyricHint;

    private TextView tvTitle;
    private TextView tvArtist;
    private LyricWipeTextView tvLyric;
    private View btnPrev;
    private View btnPlay;
    private View btnNext;
    private ImageView ivPlayIcon;
    private ImageView ivPrevIcon;
    private ImageView ivNextIcon;
    private com.lykeke.launcher.ui.VinylCoverView ivCover;
    private TextView tvBtnPlay;
    private TextView tvBtnPrev;
    private TextView tvBtnNext;
    /** inflate 进来的根布局：卡片背景与选中描边设在它身上（焦点在它上，外层收不到焦点态）。 */
    private View contentRoot;
    private CardChrome chrome;
    /** 当前是否日间档，默认与桌面出厂浅色档一致；重复切同一档时整条上色链不再跑。 */
    private boolean day = true;
    /** 上色链跑过没有：init 不预刷字色，首次推「日间档」不能被同档短路吃掉。 */
    private boolean paletteApplied;

    private OnOpenPageListener openPageListener;
    private DesktopLyricController lyric;
    private LyricWindowListener windowListener;
    /**
     *
     */
    private int windowRadius = com.lykeke.launcher.music.DesktopLyricController.WINDOW_RADIUS;
    private OnClickListener stageRequested;
    /** 最近一次播放态：磁贴从隐藏变可见时据此把歌词接回来。 */
    private NowPlaying lastNow;
    /** 上一次校准来源片时所依据的播放包名，用来跳过同一条通知的重发。 */
    private String lastPlayingPackage;
    /** 当前封面请求的归属曲目，用来丢弃晚到的旧结果。 */
    private String coverOwner;
    /** 封面外圈径向辉光（#29），算法全在 {@link CoverGlowPainter}。 */
    private CoverGlowPainter glow;
    private TextView tvSource;
    /** 来源片的渲染与动作副手；{@link #wireSourceChip} 之后恒非 null。 */
    private com.lykeke.launcher.music.CardSourceChip sourceChip = null;

    public MusicCardView(Context context) {
        super(context);
        init(context);
    }

    public MusicCardView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(final Context context) {
        LayoutInflater.from(context).inflate(R.layout.view_music_card, this, true);
        contentRoot = getChildAt(0);
        chrome = CardChrome.of(contentRoot);      // 早期迭代：卡片底只缓存一份，切档不重建
        tvTitle = findViewById(R.id.tv_music_title);
        tvArtist = findViewById(R.id.tv_music_artist);
        tvLyric = findViewById(R.id.tv_music_card_lyric);
        btnPrev = findViewById(R.id.btn_music_prev);
        btnPlay = findViewById(R.id.btn_music_play);
        btnNext = findViewById(R.id.btn_music_next);
        ivPlayIcon = findViewById(R.id.iv_music_play_icon);
        ivPrevIcon = findViewById(R.id.iv_music_prev);
        ivNextIcon = findViewById(R.id.iv_music_next);
        ivCover = findViewById(R.id.iv_music_cover);
        tvBtnPlay = findViewById(R.id.tv_btn_play);
        tvBtnPrev = findViewById(R.id.tv_btn_prev);
        tvBtnNext = findViewById(R.id.tv_btn_next);
        tvSource = findViewById(R.id.tv_music_card_source);
        sourceChip = new com.lykeke.launcher.music.CardSourceChip(tvSource);
        noLyricHint = context.getString(R.string.music_card_no_lyric);
        glow = new CoverGlowPainter(getResources().getColor(R.color.accent));
        if (tvLyric != null) {
            tvLyric.setText(noLyricHint);
            tvLyric.setWipeColors(getResources().getColor(R.color.text_primary_light),
                    getResources().getColor(R.color.text_muted_light));
            wireLyricRow();
        }
        wireMediaButtons(context);
        wireOpenFullButton();
        wireSourceChip(context);
        CardPressFeedback.attach(this);            // 21+ 水波纹 / 19~20 强调色闪烁，不抢事件
        CoverLoader.get(context).addObserver(this);
    }

    /**
     *
     * <p><b>为什么点一下就循环</b>：见 {@code music/CardSourceCycle} 的类注释（卡片放不下
     * chip 条，也不许再加一层覆盖层）。{@code setOnClickListener} 同时把 {@code clickable}
     * 打开，于是方向键走到片上按确认键走的也是同一条 {@code performClick()}。
     */
    private void wireSourceChip(final Context context) {
        if (tvSource == null) {
            return;
        }
        tvSource.setFocusable(true);
        tvSource.setFocusableInTouchMode(false);
        // 先挂一个空的编排：宿主接线前片上文字保持布局里的默认文案，点了也不动作
        sourceChip.bind(null);
    }

    /**
     * 挂上来源切换的编排。
     *
     * <p>宿主在装配时调一次。{@code host} 为 null 时片上什么都不做（布局缺件 / 未接线的安全降级）。
     *
     * @param host 真正执行换源的对象
     */
    public void bindSourceHost(com.lykeke.launcher.music.MusicSourceHost host) {
        if (sourceChip != null) {
            sourceChip.bind(host);
        }
    }

    /**
     *
     * <p><b>为什么这样就不抢入口</b>：卡片自己的根 {@code contentRoot} 在
     * {@code view_music_card.xml} 里就是 {@code focusable="true"}，而 ViewGroup 默认的
     * {@code descendantFocusability} 是 {@code FOCUS_BEFORE_DESCENDANTS}——焦点从卡片外面
     * 进来时先落在 {@code contentRoot} 本身（也就是卡），只有再按方向键才往下走到歌词行。
     * 所以这里只把歌词行标成可获焦，<b>不改任何 {@code nextFocus*}、不改挂载顺序</b>，
     * 既有「卡 → 封面区 → 三键」的走法一个字都没动；歌词行只是插在「封面区」与「三键」
     * 之间的一站，几何位置上它本来就在那儿。
     *
     * <p><b>触摸屏之外的路径</b>：{@code clickable} 由 {@code setOnClickListener} 打开，
     * Android 的 {@code View.onKeyDown} 对可点的视图会把确认键 / ENTER 转成
     * {@code performClick()}，因此旋钮与方向键走到歌词行按确认，效果与手指点它完全一样。
     */
    private void wireLyricRow() {
        tvLyric.setFocusable(true);
        tvLyric.setFocusableInTouchMode(false);
        tvLyric.setClickable(true);
        tvLyric.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (stageRequested != null) {
                    stageRequested.onClick(v);
                }
            }
        });
    }

    private void wireMediaButtons(final Context context) {
        bindMediaKey(btnPrev, KeyEvent.KEYCODE_MEDIA_PREVIOUS, context);
        bindMediaKey(btnPlay, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, context);
        bindMediaKey(btnNext, KeyEvent.KEYCODE_MEDIA_NEXT, context);
    }

    /**
     *
     * <p><b>为什么在 super 之前画</b>：辉光是「封面<b>后面</b>那一层」。原来写在
     * {@code super.dispatchDraw(canvas)} 之后，等于把一圈 30% 不透明的光晕<b>糊在封面上面</b>，
     * 观感是「封面发绿」而不是「封面背后有光」。顺序反过来之后：
     * 卡片底 → 辉光 → 封面与文字，光晕从封面四周透出来，这正是要的那一层。
     *
     * <p><b>为什么还是 dispatchDraw 而不是 onDraw</b>：本类是 {@code LinearLayout}，
     * {@code onDraw} 在卡片背景<b>之前</b>执行，画上去会被卡片底整个盖住。
     * {@code dispatchDraw} 里 {@code super} 之前的那一帧位于「卡片底已画、子 View 未画」，
     * 正是辉光该待的位置。
     */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (glow != null) {
            glow.draw(canvas, ivCover, glow.color());
        }
        super.dispatchDraw(canvas);
    }

    private void bindMediaKey(final View button, final int keyCode, final Context context) {
        if (button == null) {
            return;
        }
        button.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                sendMediaKey(context, keyCode);
            }
        });
    }

    private void wireOpenFullButton() {
        View openFull = findViewById(R.id.btn_music_open_full);
        if (openFull == null) {
            return;
        }
        openFull.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (openPageListener != null) {
                    openPageListener.onOpenPage();
                }
            }
        });
    }

    public void setOnOpenPageListener(OnOpenPageListener listener) {
        this.openPageListener = listener;
    }

    /**
     *
     * <p>取词器懒建（第一次有歌才建），所以先把回调存下来，{@link #followLyric}
     * 建出取词器时再补挂一次——否则先接线后有歌就会漏挂。
     */
    public void setWindowListener(LyricWindowListener listener) {
        this.windowListener = listener;
        if (lyric != null) {
            lyric.setWindowListener(listener);
        }
    }

    /**
     *
     * <p>半径存在本卡上并在取词器懒建时补推一次，与 {@link #setWindowListener} 同一套
     * 「先接线后有歌」的处理——否则用户在取词器建出来之前切形态，那一次切换会丢。
     *
     * @param radius 邻行半径；负数按 0 处理
     */
    public void setWindowRadius(int radius) {
        this.windowRadius = Math.max(0, radius);
        if (lyric != null) {
            lyric.setWindowRadius(windowRadius);
        }
    }

    public void setOnLyricStageRequested(OnClickListener listener) {
        this.stageRequested = listener;
    }

    /**
     * 刷新曲目信息并让歌词跟着走。
     *
     * <p>取词器按需懒建：没有在播的歌就不建，启动路径上不碰歌词缓存目录。
     *
     * <p>不管当前可不可见都要接上：宿主是「先 updateNowPlaying、后 applyVisibility」，
     * 磁贴此刻多半还是 GONE；这里若按可见性跳过，等它变可见时就没人再把歌词接回来。
     * 可见性只决定「要不要走时」，由 {@link #setActive} 收口。
     */
    public void updateNowPlaying(NowPlaying now) {
        lastNow = now;
        syncSourceFromPlaying(now);
        if (now == null || !now.isValid()) {
            if (tvTitle != null) {
                tvTitle.setText(R.string.music_card_idle_title);
            }
            if (tvArtist != null) {
                tvArtist.setText(R.string.music_card_idle_artist);
            }
            updatePlayPauseState(false);
            stopLyric();
            showLyricHint();
            showCover(null);
            return;
        }
        String title = BluetoothTitle.display(now.pkg, now.title,
                getContext().getString(R.string.music_unknown_track));
        String artist = BluetoothTitle.display(now.pkg, now.artist,
                getContext().getString(R.string.music_unknown_artist));
        if (tvTitle != null) {
            tvTitle.setText(title);
            MarqueeMotion.apply(tvTitle);
        }
        if (tvArtist != null) {
            tvArtist.setText(artist);
        }
        boolean playing = now.playing != null && now.playing.booleanValue();
        updatePlayPauseState(playing);
        followLyric(title, artist, playing);
        resolveCover(now.title, now.artist);
        if (lyric != null) {
            lyric.setActive(isShown());
        }
    }

    /**
     * 显隐切换（版式重排、设计器隐藏、切走模式）时冻结或接回歌词。
     *
     * <p>挂在视图自身而不是让宿主转告：隐藏的路径有好几条（配置收敛、编辑态、
     * 磁贴被搬到别的容器），任何一条漏掉都会留下一个空转的定时器。
     * 隐藏只冻结、不清空——切走模式再回来歌词还停在第几句。
     *
     * <p>构造期 inflate 子视图时也会回调到这里，此时取词器还没建，
     * 直接返回即可：{@link #updateNowPlaying} 会用当前播放态重新接上。
     *
     * <p>{@code changedView} 可能是父容器：磁贴自身可见但父容器 GONE 时，
     * 本视图的 getVisibility() 仍是 VISIBLE，必须按传入的 visibility 判。
     */
    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (lyric == null) {
            return;
        }
        boolean visible = visibility == VISIBLE && getVisibility() == VISIBLE;
        lyric.setActive(visible);
        if (visible) {
            resumeLyric();
        }
    }

    /**
     * 挂上窗口后补一次可见性判定：某些系统版本上「从 GONE 变 VISIBLE」不一定
     * 触发 onVisibilityChanged，这里兜一次底，避免歌词一直停在冻结态。
     *
     * <p>封面观察者也在这里补注册：磁贴被设计器搬走、切模式重建容器时会先摘再挂，
     * 只摘不挂会让卡片永远停在占位图。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CoverLoader.get(getContext()).addObserver(this);
        if (lyric != null) {
            boolean visible = getVisibility() == VISIBLE && isShown();
            lyric.setActive(visible);
            if (visible) {
                resumeLyric();
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopLyric();
        if (lyric != null) {
            lyric.close();
            lyric = null;
        }
        CoverLoader.get(getContext()).removeObserver(this);
        super.onDetachedFromWindow();
    }

    // ---------------- DesktopLyricController.Listener ----------------

    @Override
    public void onLyricLine(String text, float progress, boolean hasLyric) {
        if (tvLyric == null) {
            return;
        }
        if (!hasLyric || text == null || text.isEmpty()) {
            tvLyric.setText(noLyricHint);
            tvLyric.setProgress(1f);
            return;
        }
        tvLyric.setText(text);
        tvLyric.setProgress(progress);
    }

    // ---------------- 内部 ----------------

    /** 让歌词跟着当前曲目走；取词器懒建，只建一次。 */
    private void followLyric(String title, String artist, boolean playing) {
        if (tvLyric == null) {
            return;
        }
        if (lyric == null) {
            lyric = new DesktopLyricController(getContext());
            lyric.setListener(this);
            lyric.setWindowListener(windowListener);   // 先接线后有歌：建出来时补挂一次
            lyric.setWindowRadius(windowRadius);       // 半径同理：建出来时补推一次
        }
        lyric.track(title, artist, playing);
    }

    /** 磁贴重新可见：把当前曲目接回歌词（没有在播的歌就保持提示）。 */
    private void resumeLyric() {
        NowPlaying now = lastNow;
        if (now == null || !now.isValid()) {
            return;
        }
        String title = BluetoothTitle.display(now.pkg, now.title,
                getContext().getString(R.string.music_unknown_track));
        String artist = BluetoothTitle.display(now.pkg, now.artist,
                getContext().getString(R.string.music_unknown_artist));
        followLyric(title, artist, now.playing != null && now.playing.booleanValue());
    }

    /** 停掉歌词跟随；取词器留着复用，下次有歌直接接着用。 */
    private void stopLyric() {
        if (lyric != null) {
            lyric.clear();
        }
    }

    /**
     *
     * <p><b>为什么以播放态为准</b>：桌面上同时在响的可能是用户在别的入口（Dock、全屏页、
     * 甚至直接点了别人的应用）换过去的来源，卡片自己记的那一份会过期。播放态是系统的真值，
     * 片上文字必须跟它对上，否则用户看到「本地文件」而其实 QQ 音乐在响。
     *
     * <p>只在包名变化时才动：同一条通知会反复重发（进度刷新），每次都刷一遍片是白做。
     */
    private void syncSourceFromPlaying(NowPlaying now) {
        if (sourceChip == null || now == null || !now.isValid()) {
            return;
        }
        if (now.pkg == null || now.pkg.trim().isEmpty()) {
            return;                        // 本工程自己出声时通知里的包名可能为空，保持原样
        }
        if (now.pkg.equals(lastPlayingPackage)) {
            return;
        }
        lastPlayingPackage = now.pkg;
        sourceChip.syncFromPlaying(now.pkg);
    }

    private void showLyricHint() {
        if (tvLyric != null) {
            tvLyric.setText(noLyricHint);
            tvLyric.setProgress(1f);
        }
    }

    // ---------------- 封面（P0-1） ----------------

    /** 按曲目查三源封面地址；查不到就回落占位，不阻塞桌面刷新。 */
    private void resolveCover(final String songTitle, final String songArtist) {
        final String owner = "now|" + songTitle + "|" + songArtist;
        if (owner.equals(coverOwner)) {
            return;                              // 同一首歌的进度刷新，不重复查
        }
        coverOwner = owner;
        showCover(null);                         // 换歌先回占位，别让上一首封面停在新歌名旁
        CoverSearch.resolve(songTitle, songArtist, new CoverSearch.Callback() {
            @Override
            public void onResolved(String coverUrl) {
                if (!owner.equals(coverOwner)) {
                    return;                      // 已经切到别的歌，晚到的结果直接丢
                }
                if (coverUrl == null || coverUrl.isEmpty()) {
                    showCover(null);
                    return;
                }
                CoverLoader.get(getContext()).load(coverUrl);
            }
        });
    }

    @Override
    public void onCoverChanged(Bitmap cover) {
        showCover(cover);
    }

    /** 贴图；null 回落占位图（按日夜档），保证任何时候都有画面。 */
    private void showCover(Bitmap cover) {
        if (ivCover == null) {
            return;
        }
        glow.onCoverChanged(cover);
        if (cover == null) {
            // 单独一轮重做。这里不再按档换图。
            ivCover.setImageResource(R.drawable.ic_vinyl_cover);
            invalidate();
            return;
        }
        ivCover.setImageBitmap(cover);
        invalidate();
    }

    private void updatePlayPauseState(boolean isPlaying) {
        if (ivPlayIcon != null) {
            ivPlayIcon.setImageResource(isPlaying ? R.drawable.ic_music_pause : R.drawable.ic_music_play);
        }
        if (tvBtnPlay != null) {
            tvBtnPlay.setText(isPlaying ? R.string.music_pause : R.string.music_play);
        }
        // 这里只报「在不在播」——判定不该有两份。
        if (ivCover != null) {
            ivCover.setPlaying(isPlaying);
        }
    }

    /**
     * 日夜主题切换：日间档为浅色档（默认），夜间档保持深色。
     * 浅色卡片上白色矢量图标改染主文字色，夜间清除滤镜恢复原色。
     *
     * 推同一档，每次都重设一遍背景与六处字色，等于把 {@code setBackground} 的重建代价
     * 白白付好几遍。{@link CardChrome#setNight} 自身也有同档短路，这里再早退一层，
     * 连字色遍历一起省掉。</p>
     */
    public void setDayNightMode(int dayNightMode) {
        boolean next = DayNightHelper.isDayMode(dayNightMode);
        if (paletteApplied && next == day) {
            return;                    // 档没变：整条上色链一次都不走
        }
        day = next;
        paletteApplied = true;
        if (chrome != null && chrome.isSoftGlassLook()) {
            setSoftGlassLook(dayNightMode);
            return;
        }
        if (chrome != null) {
            chrome.setNight(!day);     // 只换引用，不重建 drawable
        }
        PagePanelStyle.applyGlassBackground(contentRoot, !day);   // 玻璃只盖一层背景，开关关时零动作
        applyTextColor(tvTitle, day ? R.color.text_primary_light : R.color.fg_night);
        applyTextColor(tvArtist, day ? R.color.text_secondary_light : R.color.muted_fg_night);
        applyTextColor(tvBtnPrev, day ? R.color.text_primary_light : R.color.fg_night);
        applyTextColor(tvBtnNext, day ? R.color.text_primary_light : R.color.fg_night);
        applyTextColor(tvBtnPlay, day ? R.color.text_primary_light : R.color.fg);
        if (sourceChip != null) {
            sourceChip.applyTextColor(getResources().getColor(
                    day ? R.color.text_primary_light : R.color.fg));
        }
        if (tvLyric != null) {
            tvLyric.setWipeColors(getResources().getColor(day ? R.color.text_primary_light : R.color.fg_night),
                    getResources().getColor(day ? R.color.text_muted_light : R.color.muted_fg_night));
        }
        applyIconTint(ivPlayIcon, day);
        applyIconTint(ivPrevIcon, day);
        applyIconTint(ivNextIcon, day);
    }

    /** 空视图跳过，避免布局缺件时空指针。 */
    private void applyTextColor(TextView view, int colorRes) {
        if (view != null) {
            view.setTextColor(getResources().getColor(colorRes));
        }
    }


    /**
     * 切到 柔和玻璃 外观：近透明玻璃底 + 柔和玻璃 三档文字 + 柔和玻璃 强调色（按档）。
     *
     * 用户口径「白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int mode) {
        SoftGlassCardLook.applySoftGlassLook(contentRoot, chrome, mode);
        Resources res = getResources();
        SoftGlassCardLook.applyText(tvTitle, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvArtist, res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        SoftGlassCardLook.applyText(tvBtnPrev, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvBtnNext, res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        SoftGlassCardLook.applyText(tvBtnPlay, res, SoftGlassScheme.ROLE_ACCENT, mode);
        if (sourceChip != null) {
            sourceChip.applyTextColor(SoftGlassCardLook.accentColor(res, mode));
        }
        if (tvLyric != null) {
            tvLyric.setWipeColors(SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode),
                    SoftGlassCardLook.textColor(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode));
        }
        applySoftGlassIconTint(ivPlayIcon, mode);
        applySoftGlassIconTint(ivPrevIcon, mode);
        applySoftGlassIconTint(ivNextIcon, mode);
    }

    /**
     *
     * @return 卡片底所在的视图；布局缺件时返回 null
     */
    public View glassSurface() {
        return contentRoot;
    }

    /**
     *
     * @return 歌名视图；布局缺件时返回 null
     */
    public TextView primaryText() {
        return tvTitle;
    }

    /**
     *
     * <p>次文字档（{@code sg_text_secondary_*}）是按白底调的；照片壁纸上卡片底是中灰，
     * 那一档压上去可能低于次文字的 3.0 门槛。
     * 登记给 {@link CardBackdropHost}，由宿主按可读性底线兜底。
     *
     * @return 歌手视图；布局缺件时返回 null
     */
    public TextView secondaryText() {
        return tvArtist;
    }

    @Override
    public boolean isSoftGlassLook() {
        return chrome != null && chrome.isSoftGlassLook();
    }

    @Override
    public void setBackdrop(int alpha, Drawable blurredBase) {
        if (chrome != null) {
            chrome.setBackdrop(alpha, blurredBase);
        }
    }

    /**
     * 图标染色：柔和玻璃 外观下图标一律主文字档（按档取色）。
     *
     * @param view 目标图标；为 null 时忽略
     * @param mode 日夜档（未判定按日间）
     */
    private void applySoftGlassIconTint(ImageView view, int mode) {
        if (view == null) {
            return;
        }
        view.setColorFilter(SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
    }

    /** 浅色档染主文字色，夜间清除滤镜恢复白色图标。 */
    private void applyIconTint(ImageView view, boolean day) {
        if (view == null) {
            return;
        }
        if (day) {
            view.setColorFilter(getResources().getColor(R.color.text_primary_light));
        } else {
            view.clearColorFilter();
        }
    }

    private void sendMediaKey(Context context, int keyCode) {
        // 全局方控接收器据此忽略本应用自己发出的键）
        MediaKeys.sendKey(context, keyCode);
    }
}
