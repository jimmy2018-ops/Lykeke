package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.BluetoothTitle;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.DockProgress;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.motion.FocusBreathMotion;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * Dock 媒体信息段（ui 层）。
 *
 * <p>把 {@link NowPlaying} 渲染成「封面占位 + 歌名 + 歌手」一条横排。
 * 数据由宿主经 {@link #update(NowPlaying)} 传入，本类<b>不持有监听器、不读系统服务</b>，
 * 播放态的唯一真相仍在 data 层的 {@code PlayingListener}。
 *
 * <p><b>无播放时显示占位图标</b>（§9.2 第 3 条）：以前媒体区在没歌时是一块空色块，
 * 看不出这里是干什么的；现在固定画音符占位 + 「未播放 / 暂无媒体信息」两行，
 * 空状态也是可读状态。
 *
 * <p><b>封面不拉网络图</b>：离线优先，也不引入任何外部封面资产，
 * 本类只画一个音符占位图标，配色随播放态变化。
 *
 * 判定全在 {@code music/DockProgress}（纯函数，可 JVM 单测），本类只负责把
 * {@link NowPlaying#realPositionMs()} / {@link NowPlaying#realDurationMs()} 的原始值喂进去——
 * 那两个字段只在 API 21+ 的媒体会话路径上才有值，API 19 恒为 {@code NO_POSITION}，
 * 于是同一段代码在两类车机上各自走对的那条路，本类不需要判断系统版本。
 *
 * <p><b>没有自己的定时器</b>：进度刷新跟着既有的
 * {@code MusicPageController.TICK_INTERVAL_MS}（500ms）节拍走——它在音乐页/桌面那边本来就在跑，
 * 宿主每拍调一次 {@link DockBarView#bindMedia}。本类再起一个定时器只会在老车机上多一份空转。
 *
 * {@code setClickable(false)} 的纯展示段，于是落在这一格上的触摸<b>穿了过去</b>，
 * 打到桌面底下的模式容器上——用户点「音乐」那一块，弹出的是桌面快捷菜单，
 * 音乐页一次都没开过（用户实报「点 Dock 栏音乐按钮没反应」）。
 * 现在它与相邻的空调格同一个规格：可聚焦（旋钮 / 方向键走到它，确认键即打开）、
 * 可点击（手指点它即打开），动作由宿主经 {@link #setActivateListener} 注入——
 * 本类仍然不认识音乐页，只负责把「这一格被按了」报出去。
 */
public class DockMediaInfo extends View {

    /** 封面占位方块的边长占视图高度的比例。 */
    private static final float COVER_RATIO = 0.62f;

    /** 文字区在视图内的横向起始比例（封面之后）。 */
    private static final float TEXT_START_RATIO = 0.42f;

    /**
     *
     * <p><b>判据</b>：字的<b>上缘</b>与<b>下缘</b>离 Dock 胶囊内壁都 ≥ {@link #TEXT_PADDING}
     * （4dp）。只保下缘不保上缘不行——实拍里出问题的那一条正是<b>上</b>缘
     * 被上边框压住。
     *
     * <p><b>怎么算</b>：先取一条「上下各留 4dp」的带子（可用高度 = 带子高 − 字高），
     * 字在这条带子里<b>居中</b>；带子装不下字（窄档）时退回到「按字高顶到上内壁」。
     *
     * @return 文字基线 y
     */
    private float idleBaseline() {
        float padding = textPadding();
        float top = box.top + padding;
        float bottom = box.bottom - padding;
        float textHeight = titlePaint.descent() - titlePaint.ascent();
        // 带子居中：基线 = 上内壁 + (可用高 − 字高) / 2 − ascent
        float bandHeight = bottom - top;
        float offset = bandHeight - textHeight;
        if (offset < 0f) {
            // 装不下：贴着上内壁放（窄档），至少不越出上边框
            return top - titlePaint.ascent();
        }
        return top + offset / 2f - titlePaint.ascent();
    }

    /**
     * 文字上下内边距（px）：{@link #TEXT_PADDING_DP} dp。
     *
     * @return 内边距像素值
     */
    private float textPadding() {
        return getResources().getDisplayMetrics().density * TEXT_PADDING_DP;
    }

    /**
     *
     * <p>派单的验收值是 4dp：Dock 媒体格里的「未播放」离胶囊上下边框都至少 4dp。
     * 改前那一行是按 {@code box.centerY()} 居中的，而这一格纵向要塞「一行字 + 一条进度条」，
     * 居中之后字的上缘离上边框只剩 1~2px —— 实拍里看着就是「字被边框压住了」。
     */
    private static final float TEXT_PADDING_DP = 4f;

    /**
     * 进度条高度比例。
     */
    private static final float PROGRESS_RATIO = 0.045f;

    /**
     * 进度文本字号相对歌手行的比例。
     *
     * <p>不新增 dimens 条目：那一行只有 {@code 1:23} 五六个字符，
     * 为它往四档分辨率各加一条 {@code text_*} 是纯维护成本。比例随之母行自动跟着分档走。
     */
    private static final float PROGRESS_TEXT_RATIO = 0.72f;

    /**
     * 画文字所需的最小可用宽度（按字号倍数）：不足就不画文字，只留封面 / 音符。
     *
     * 可用宽不到 30dp，而「未播放」三个字 14sp 就要 42dp——原来硬画，
     * 结果被 {@code ellipsize} 截成「未…」，看着像乱码。窄档只显示音符图标，
     * 语义仍在（有音符就是媒体区），可读名挂在 {@code contentDescription} 上。</p>
     */
    private static final float MIN_TEXT_WIDTH_RATIO = 4f;

    static final float PLACEHOLDER_PLAYING = 0.45f;

    /** 没有可信进度、已暂停时的静态占位比例。 */
    static final float PLACEHOLDER_PAUSED = 0.18f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artistPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyphPath = new Path();
    private final RectF box = new RectF();

    /** 歌名 / 歌手字号：§9.1 红线 16sp，取 dimens 那一档。 */
    private float titleTextSize;
    private float artistTextSize;

    /** 进度文本字号：比歌手行再小一档，压在底槽上方不抢歌名。 */
    private float progressTextSize;

    private String title = "";
    private String artist = "";
    private boolean playing;
    private boolean hasTrack;

    /**
     *
     * <p>只用来决定「歌手为空时说什么」：蓝牙音乐在放但没报元数据时说「蓝牙音乐」，
     * 其它来源仍说「未知歌手」。为此多存一个字符串是划算的——否则界面得再查一次会话。
     */
    private String pkg = "";

    /** 进度条填充比例；{@code < 0} 表示拿不到可信进度，退回静态占位。 */
    private float progressFraction = DockProgress.UNKNOWN;

    /** 进度文本（{@code 1:23}）；不可信时为 {@code --}。 */
    private String progressText = "--";

    private int colorFg;
    private int colorMuted;
    private int colorAccent;
    private int colorDivider;
    private int colorCardBg;
    private int colorFocusBorder;

    public DockMediaInfo(Context context) {
        super(context);
        init();
    }

    public DockMediaInfo(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DockMediaInfo(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // 焦点必须在：「点 Dock 音乐能进音乐页」这条验收要能只用旋钮走完。
        setFocusable(true);
        // 自己重写 performClick 当出口，是可点条目。设了 touchFocus 之后手指第一下
        // 只抢焦点、performClick 不被调用（framework：View.onTouchEvent 的 focusTaken
        // 分支），点 Dock 音乐段进不了音乐页；方控不受影响（focusable=true 即可）。
        setClickable(true);
        titlePaint.setTextAlign(Paint.Align.LEFT);
        artistPaint.setTextAlign(Paint.Align.LEFT);
        strokePaint.setStyle(Paint.Style.STROKE);
        titleTextSize = getResources().getDimension(R.dimen.text_card_body);
        artistTextSize = getResources().getDimension(R.dimen.text_card_body);
        // 进度文本再小一档：dimens 里没有更小的正文档，按歌手行折算——
        // 为一行几字符的时间去新增一条 dimens，会让四档分辨率各自再维护一份
        progressTextSize = artistTextSize * PROGRESS_TEXT_RATIO;
        // 配色取本工程 Dock 色档：深底胶囊上的浅色文字，不用页面主题色（页面底色与 Dock 底不同）
        colorFg = ContextCompat.getColor(getContext(), R.color.dock_icon_primary);
        colorMuted = ContextCompat.getColor(getContext(), R.color.dock_text_tertiary);
        colorAccent = ContextCompat.getColor(getContext(), R.color.dock_accent);
        colorDivider = ContextCompat.getColor(getContext(), R.color.dock_divider);
        colorCardBg = ContextCompat.getColor(getContext(), R.color.dock_icon_secondary);
        colorFocusBorder = ContextCompat.getColor(getContext(), R.color.focus_border);
        FocusBreathMotion.bind(this);
        setContentDescription(getContext().getString(R.string.dock_media_idle_hint));
    }

    // ---------------- 绑定数据 ----------------

    /**
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档（{@code dock_icon_primary} 等）是给
     * 「深色胶囊底」配的；SmartBar 的底是<b>近透明</b>的，两套色的亮度档不同。
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.colorFg = primary;
        this.colorMuted = muted;
        this.colorAccent = SoftGlassCardLook.accentColor(getResources(), mode);
        this.colorDivider = SoftGlassCardLook.textColor(getResources(), SoftGlassScheme.ROLE_DIVIDER, mode);
        this.colorCardBg = SoftGlassCardLook.focusHaloColor(getResources(), mode);
        this.colorFocusBorder = SoftGlassCardLook.focusColor(getResources(), mode);
        FocusBreathMotion.setFocusColor(this, this.colorFocusBorder);
        invalidate();
    }

    /**
     *
     * <p>触摸的点击与确认键两条路都汇到 {@link #performClick()}，所以出口只有一个方法。
     */
    public interface OnActivate {

        /** 用户点了媒体格 / 在焦点上按了确认键。 */
        void onMediaActivate();
    }

    private OnActivate activateListener;

    /**
     * 接上激活出口；传 null 即摘掉（此时格子仍可聚焦，按下去不做事）。
     *
     * @param listener 宿主实现
     */
    public void setActivateListener(OnActivate listener) {
        this.activateListener = listener;
    }

    /**
     * 单击 / 确认键：交给宿主打开音乐页。
     *
     * <p>为什么不在这里直接开页：本类不认识音乐页、不持有 {@code LauncherPages}，
     * 也不该认识——它只是 Dock 上的一格。与 {@link DockClimateCell#onKeyDown}
     * 把动作交回宿主的做法一致。
     */
    @Override
    public boolean performClick() {
        super.performClick();
        if (activateListener != null) {
            activateListener.onMediaActivate();
        }
        return true;
    }

    /**
     *
     * <p>方向键一律交还父容器：底栏的焦点遍历由系统几何搜索做，本格不自己算邻居。
     */
    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
            return performClick();
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 刷新媒体信息。可重复调用；{@code null} 或无效记录按「未播放」占位显示。
     *
     * <p>进度按能力门当前状态自行判定（{@code EffectiveGate} 的门是进程单例，
     * 用户改车型档后下一次刷新即生效）。本方法不会抛异常：{@link NowPlaying} 的读口
     * 全是静态字段访问，拿不到就是哨兵值。
     *
     * <p>内容未变化时跳过重绘，避免播放通知频繁刷新导致老车机反复重绘整条 Dock。
     *
     * @param nowPlaying 当前播放信息，可为 null
     */
    public void update(NowPlaying nowPlaying) {
        update(nowPlaying, EffectiveGate.get().can(ICapabilityGate.FEATURE_MEDIA_SESSION));
    }

    /**
     * 带能力门入参的刷新：把「这条路通不通」与「这次有没有数据」分开。
     *
     * <p>抽成两个参数是为了能 JVM 单测——直接注入一个门对象会让本类依赖整个
     * {@code ICapabilityGate}，而这里只需要一个布尔。
     *
     * @param nowPlaying 当前播放信息，可为 null
     * @param sessionGate 媒体会话能力是否可用（API 21+ 且未被车型档收窄）
     */
    public void update(NowPlaying nowPlaying, boolean sessionGate) {
        boolean valid = nowPlaying != null && nowPlaying.isValid();
        String newTitle = valid && nowPlaying.title != null ? nowPlaying.title : "";
        String newArtist = valid && nowPlaying.artist != null ? nowPlaying.artist : "";
        String newPkg = valid && nowPlaying.pkg != null ? nowPlaying.pkg : "";
        boolean newPlaying = valid && Boolean.TRUE.equals(nowPlaying.playing);
        float newFraction = sessionGate
                ? DockProgress.fractionOf(true, NowPlaying.realPositionMs(),
                        NowPlaying.realDurationMs())
                : DockProgress.UNKNOWN;
        String newText = newFraction < 0f ? "--" : DockProgress.clockText(NowPlaying.realPositionMs());
        if (valid == hasTrack && newTitle.equals(title) && newArtist.equals(artist)
                && newPkg.equals(pkg) && newPlaying == playing
                && newFraction == progressFraction && newText.equals(progressText)) {
            return;
        }
        this.hasTrack = valid;
        this.title = newTitle;
        this.artist = newArtist;
        this.pkg = newPkg;
        this.playing = newPlaying;
        this.progressFraction = newFraction;
        this.progressText = newText;
        // 每个格子都要有可读名（验收标准）：媒体格只读展示、不获焦，但读屏要能读出
        // 「正在播什么」，空态也要有话说。
        setContentDescription(describe());
        invalidate();
    }

    /**
     * 本格的可读文案：有曲目读「歌名 - 歌手」，没有曲目读占位文案。
     *
     * <p>拼在这里而不是 {@link #drawTexts} 里，是为了让「画什么」和「读什么」共用同一份数据，
     * 不会出现屏幕上写着歌名、读屏却说「未播放」。
     */
    private String describe() {
        if (!hasTrack) {
            return getContext().getString(R.string.dock_media_idle_hint);
        }
        String song = title.isEmpty()
                ? getContext().getString(R.string.dock_media_idle) : title;
        String who = BluetoothTitle.display(pkg, artist,
                getContext().getString(R.string.dock_media_unknown_artist));
        return song + " - " + who;
    }

    /**
     *
     * <p><b>为什么要有它</b>：进度条画错时用户直接看到「歌放到一半就满了」，
     * 而判断这一格的正确性只需要三个入参——却在 {@code onDraw} 里被 Android 的
     * {@code Canvas} 挡住了，JVM 上一条都测不了。抽出来之后五种输入
     * （0% / 50% / 100% / 超过 100% / 负时长）可以逐格钉死。
     *
     * <p><b>三段降级，逐条对应</b>：
     * <ol>
     *   <li>{@link #progressFraction} ≥ 0（有可信进度）→ 直接用它，且钳在 {@code [0, 1]}；</li>
     *   <li>没有可信进度且在播 → {@link #PLACEHOLDER_PLAYING}；</li>
     *   <li>没有可信进度且暂停 → {@link #PLACEHOLDER_PAUSED}。</li>
     * </ol>
     *
     * @param fraction 当前进度比例；{@code < 0} 表示不可信
     * @param playing  是否正在播放
     * @return {@code [0, 1]} 内的填充比例
     */
    static float fillRatio(float fraction, boolean playing) {
        if (fraction < 0f) {
            return playing ? PLACEHOLDER_PLAYING : PLACEHOLDER_PAUSED;
        }
        if (fraction > 1f) {
            return 1f;
        }
        return fraction;
    }

    /**
     * 一句话说明「这一格显示的进度可不可信」。
     *
     * <p>只服务单测与可读名：{@code true} 时右端会补 {@code 1:23}，
     * {@code false} 时是静态占位条（不写字，写 {@code 0:00} 会让人以为播放器卡住了）。
     *
     * @param fraction 当前进度比例
     * @return true 表示有可信进度
     */
    static boolean hasRealProgress(float fraction) {
        return fraction >= 0f;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float inset = Math.min(w, h) * 0.10f;
        box.set(inset, inset, w - inset, h - inset);
        drawFocusRing(canvas);
        drawCover(canvas);
        drawTexts(canvas);
        drawProgress(canvas);
    }

    /**
     *
     * <p>只在获焦时画。这一格从「纯展示」变成「可操作」之后，没有焦点反馈的话
     * 无触摸屏用户走到这里等于没有任何提示——相邻两格都有环，唯独它没有，看起来就像坏了。
     */
    private void drawFocusRing(Canvas canvas) {
        if (!isFocused()) {
            return;
        }
        float radius = DockCellChrome.cornerRadius(box.width(), box.height());
        // FocusBreathMotion 的呼吸环同一支令牌）——2.5px 硬编码已收口。
        DockCellChrome.applyFocusRing(strokePaint, getResources(), colorFocusBorder);
        canvas.drawRoundRect(box, radius, radius, strokePaint);
    }

    /** 封面占位：圆角方块 + 音符（无播放时也画，作为媒体段的可辨识占位图标）。 */
    private void drawCover(Canvas canvas) {
        float size = box.height() * COVER_RATIO;
        float left = box.left;
        float top = box.centerY() - size / 2f;
        RectF cover = new RectF(left, top, left + size, top + size);
        float radius = size * 0.22f;

        fillPaint.setColor(colorCardBg);
        canvas.drawRoundRect(cover, radius, radius, fillPaint);
        if (playing) {
            strokePaint.setStrokeWidth(1.5f);
            strokePaint.setColor(colorAccent);
            canvas.drawRoundRect(cover, radius, radius, strokePaint);
        }
        drawNote(canvas, cover);
    }

    /** 封面里的音符：符头 + 符干，与快捷按钮的音符同源但更小。 */
    private void drawNote(Canvas canvas, RectF cover) {
        float s = cover.width() * 0.52f;
        float cx = cover.centerX();
        float cy = cover.centerY();
        glyphPaint.setColor(hasTrack ? colorFg : colorMuted);
        glyphPaint.setStyle(Paint.Style.FILL);
        glyphPath.reset();
        glyphPath.addOval(new RectF(cx - s * 0.5f, cy, cx - s * 0.02f, cy + s * 0.4f),
                Path.Direction.CW);
        glyphPath.addRect(cx - s * 0.14f, cy - s * 0.5f, cx + s * 0.02f, cy + s * 0.22f,
                Path.Direction.CW);
        glyphPath.moveTo(cx - s * 0.14f, cy - s * 0.5f);
        glyphPath.lineTo(cx + s * 0.46f, cy - s * 0.34f);
        glyphPath.lineTo(cx + s * 0.46f, cy - s * 0.14f);
        glyphPath.lineTo(cx - s * 0.14f, cy - s * 0.3f);
        glyphPath.close();
        canvas.drawPath(glyphPath, glyphPaint);
    }

    /** 歌名 + 歌手两行（16sp）；无播放时只画一行「未播放」，窄段里不硬塞会截断的第二行。 */
    private void drawTexts(Canvas canvas) {
        float left = box.left + box.width() * TEXT_START_RATIO;
        float avail = box.right - left;
        if (avail <= 0f || avail < titleTextSize * MIN_TEXT_WIDTH_RATIO) {
            return;
        }
        if (!hasTrack) {
            // 未播放：占位图标 + 一行「未播放」，这是媒体段的可读空状态
            titlePaint.setColor(colorMuted);
            titlePaint.setTextSize(titleTextSize);
            // 改前它按 box.centerY() 垂直居中，而这一格只有两行高（标题 + 进度条），
            // 居中之后字的上下缘离胶囊内壁只剩 1~2px —— 实拍里「未播放」的上沿
            // 正好压在 Dock 上边框那条线上，看着像「字被边框切了一刀」。
            // 现在改成：在「留够 TEXT_PADDING 内边距的那条带子里」居中。
            float baseline = idleBaseline();
            canvas.drawText(ellipsize(getContext().getString(R.string.dock_media_idle),
                    titlePaint, avail), left, baseline, titlePaint);
            return;
        }
        String titleText = title.isEmpty()
                ? getContext().getString(R.string.dock_media_idle) : title;
        String artistText = BluetoothTitle.display(pkg, artist,
                getContext().getString(R.string.dock_media_unknown_artist));

        titlePaint.setColor(colorFg);
        titlePaint.setTextSize(titleTextSize);
        artistPaint.setColor(colorMuted);
        artistPaint.setTextSize(artistTextSize);

        float titleBaseline = box.top + box.height() * 0.44f;
        float artistBaseline = box.top + box.height() * 0.78f;
        canvas.drawText(ellipsize(titleText, titlePaint, avail), left, titleBaseline, titlePaint);
        canvas.drawText(ellipsize(artistText, artistPaint, avail), left, artistBaseline, artistPaint);
    }

    /**
     * 进度条：底槽 + 一段填充，播放中给强调色，暂停给灰。
     *
     * 并在右端补一行 {@link #progressText}（如 {@code 1:23}）。
     * 不画一条会动的假进度。两个分支共用同一套几何，切换时不跳动。
     */
    private void drawProgress(Canvas canvas) {
        float left = box.left + box.width() * TEXT_START_RATIO;
        float right = box.right;
        if (right <= left) {
            return;
        }
        float thickness = Math.max(2f, box.height() * PROGRESS_RATIO);
        float cy = box.bottom - thickness;
        float radius = thickness / 2f;
        RectF track = new RectF(left, cy, right, cy + thickness);
        fillPaint.setColor(colorDivider);
        canvas.drawRoundRect(track, radius, radius, fillPaint);

        boolean real = hasRealProgress(progressFraction);
        float ratio = fillRatio(progressFraction, playing);
        float filled = left + (right - left) * ratio;
        RectF bar = new RectF(left, cy, Math.max(left, filled), cy + thickness);
        fillPaint.setColor(playing ? colorAccent : colorMuted);
        canvas.drawRoundRect(bar, radius, radius, fillPaint);
        if (real) {
            drawProgressText(canvas, right, cy);
        }
    }

    /**
     * 进度文本（右下角，{@code 1:23}）。
     *
     * <p>只画在「有真进度」时：占位状态下写一个 {@code 0:00} 会让人以为播放器卡住了。
     * 文本右对齐压在底槽上方，宽度不够就整条不画（不截成「1:…」）。
     */
    private void drawProgressText(Canvas canvas, float right, float barTop) {
        titlePaint.setColor(colorMuted);
        titlePaint.setTextSize(progressTextSize);
        titlePaint.setTextAlign(Paint.Align.RIGHT);
        float width = titlePaint.measureText(progressText);
        if (width > box.width() * 0.4f) {
            titlePaint.setTextAlign(Paint.Align.LEFT);      // 复位：其余绘制都按左对齐
            return;
        }
        canvas.drawText(progressText, right, barTop - progressTextSize * 0.35f, titlePaint);
        titlePaint.setTextAlign(Paint.Align.LEFT);
    }

    /** 按可用宽度截断文本，末尾补省略号；不做文本测量缓存，段内文字极短。 */
    private static String ellipsize(String text, Paint paint, float maxWidth) {
        if (text == null || text.isEmpty() || paint.measureText(text) <= maxWidth) {
            return text != null ? text : "";
        }
        int len = text.length();
        String ellipsis = "…";
        float ellipsisWidth = paint.measureText(ellipsis);
        int end = len;
        while (end > 0 && paint.measureText(text, 0, end) + ellipsisWidth > maxWidth) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }
}
