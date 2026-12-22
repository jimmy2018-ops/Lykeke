package com.lykeke.launcher.music;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.tag.Id3Frames;
import com.lykeke.launcher.music.tag.Id3Reader;
import com.lykeke.launcher.music.tag.Id3Tag;
import com.lykeke.launcher.music.tag.Id3Writer;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageGlassSurface;
import com.lykeke.launcher.ui.PageNightMode;

import java.io.File;
import java.io.InputStream;

/**
 *
 * <p><b>入口</b>：曲库页<b>本机歌曲行</b>行尾的第三枚动作片「改标签」。
 * 远端行**没有**这枚片——远端歌没有本机文件可写（与 §8.14.4 同一纪律：
 * 画出来按了必然静默 no-op）。
 *
 * <p><b>输入方式（§8.14.6，硬规矩）</b>：标题 / 艺术家 / 专辑三栏全是
 * {@link EditText}，点了弹**系统输入法**；<b>禁止自造字符盘</b>。
 * 封面那一栏不是输入框：它是「当前封面 + 一枚『换封面』按钮」，
 * 换封面走**系统文件选择器**。
 *
 * <p><b>写盘在后台线程</b>：{@link Id3Writer#write} 要搬动整首歌的字节，
 * 那是 IO —— 主线程调它会卡住界面（老车机更明显）。因此保存走一条后台线程，
 * 结果回主线程刷状态行。
 *
 * <p><b>保存中禁用按钮</b>：写盘期间那枚「保存」不可点（防连点写两遍）。
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌与既有的
 * {@code bg_music_library_row_*} / {@code bg_music_sources_input_*} 两族 drawable。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code music.tag} 的公开类型
 * 与本包的 UI 类，不 import {@code domain} / {@code data} / {@code net}。
 */
public class MusicTagEditPageView extends android.widget.LinearLayout
        implements IThemeApplier.Listener {

    /** 页面出口（宿主注入）。 */
    public interface Host {
        /** 用户按了返回（BACK 键）。 */
        void onClosed();

        /**
         *
         * <p><b>为什么不是写完就通知</b>：曲库读的是 MediaStore，而
         * {@code MediaScannerConnection.scanFile} 是异步的——写完立刻让曲库重扫
         * 拿到的还是旧行（实测：写完马上重扫，界面仍是旧名；等扫描回调后再重扫才变新名）。
         * 所以这个回调挂在扫描完成那一下。
         */
        void onTagScanned();
    }

    /** 页面出口。 */
    private final Host host;

    /** 正在改的那首歌（null 时页面只显示错误态）。 */
    private final LocalSong song;

    /** 目标文件。 */
    private final File file;

    /** 标题栏。 */
    private final TextView fileLabel;

    /** 三个输入框。 */
    private final EditText titleField;
    private final EditText artistField;
    private final EditText albumField;

    /** 封面位。 */
    private final ImageView coverView;

    /** 「换封面」按钮。 */
    private final TextView coverButton;

    /** 状态行（一句人话）。 */
    private final TextView statusLine;

    /** 「保存」按钮。 */
    private final TextView saveButton;

    /** 当前是否夜间档。 */
    private boolean night;

    /** 选出来的新封面字节；null = 不换封面（沿用原封面）。 */
    private byte[] pendingCover;

    /** 正在写盘（保存中禁用按钮）。 */
    private boolean saving;

    /** 主线程转发。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /**
     * @param context 宿主上下文
     * @param song    正在改的那一首；null 时页面显示错误态
     * @param host    出口；null 时本页只显示、不关页
     */
    public MusicTagEditPageView(Context context, LocalSong song, Host host) {
        super(context);
        this.song = song;
        this.host = host;
        this.file = song == null || song.path == null ? null : new File(song.path);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.page_music_tag_edit, this, true);

        fileLabel = findViewById(R.id.tv_music_tag_file);
        titleField = findViewById(R.id.et_music_tag_title);
        artistField = findViewById(R.id.et_music_tag_artist);
        albumField = findViewById(R.id.et_music_tag_album);
        coverView = findViewById(R.id.iv_music_tag_cover);
        coverButton = findViewById(R.id.btn_music_tag_cover_pick);
        statusLine = findViewById(R.id.tv_music_tag_status);
        saveButton = findViewById(R.id.btn_music_tag_save);

        bindActions();
        loadTag();
        applyPalette();
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
    }

    /** 接上三个动作：换封面 / 保存 / 封面位本身可点。 */
    private void bindActions() {
        coverButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestCoverPick();
            }
        });
        coverView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                requestCoverPick();
            }
        });
        saveButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
    }

    /**
     * 读原标签灌进三个输入框，并显示当前封面。
     *
     * <p><b>读不到不是错误</b>：文件没了 / 不是 MP3 / 没有标签，一律灌空值，
     * 让用户从头填（这正是「改标签」在裸文件上的用法）。
     */
    private void loadTag() {
        if (song == null || file == null) {
            setStatus(R.string.music_tag_status_no_file);
            setFieldsEnabled(false);
            return;
        }
        fileLabel.setText(song.path);
        Id3Tag tag = Id3Reader.read(file);
        titleField.setText(tag.title());
        artistField.setText(tag.artist());
        albumField.setText(tag.album());
        showCover(tag.cover());
    }

    /** 显示封面字节；没有封面时那块留空（框还在）。 */
    private void showCover(byte[] cover) {
        if (cover == null || cover.length == 0) {
            coverView.setImageBitmap(null);
            return;
        }
        coverView.setImageBitmap(decodeCover(cover));
    }

    /** 封面字节 → 位图；解不出来返回 null（不抛）。 */
    private static Bitmap decodeCover(byte[] cover) {
        try {
            return BitmapFactory.decodeByteArray(cover, 0, cover.length);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 「换封面」：走**系统文件选择器**（ACTION_GET_CONTENT，image/*）。
     *
     * <p><b>不自造选图控件</b>：与 §8.14.6 同一纪律——系统选择器已经能翻目录、
     * 认缩略图、兼容各家 ROM 的 SAF；自造一个只是把那些坑重做一遍。
     *
     * <p>本方法只**发起**请求，结果由宿主经 {@link #onCoverPicked(android.net.Uri)} 交回来。
     */
    void requestCoverPick() {
        android.app.Activity activity = asActivity(getContext());
        if (activity == null) {
            setStatus(R.string.music_tag_status_cover_failed);
            return;
        }
        try {
            activity.startActivityForResult(MusicTagCoverPicker.buildIntent(getContext()),
                    MusicTagCoverPicker.REQUEST_PICK_COVER);
        } catch (RuntimeException noPicker) {
            // 车机固件把文件选择器裁掉了：明确提示，不做假成功
            setStatus(R.string.music_tag_status_cover_failed);
        }
    }

    /**
     * 顺着 {@link android.content.ContextWrapper} 往上找 Activity（选择器的宿主）。
     *
     * @param context 任意 Context
     * @return Activity；找不到返回 null
     */
    private static android.app.Activity asActivity(android.content.Context context) {
        if (context instanceof android.app.Activity) {
            return (android.app.Activity) context;
        }
        android.content.Context current = context;
        while (current instanceof android.content.ContextWrapper) {
            android.content.Context base = ((android.content.ContextWrapper) current)
                    .getBaseContext();
            if (base == current) {
                break;
            }
            if (base instanceof android.app.Activity) {
                return (android.app.Activity) base;
            }
            current = base;
        }
        return null;
    }

    /**
     * 宿主把选好的图交回来（{@link android.net.Uri} → 字节）。
     *
     * @param uri 用户选中的图片；null 表示用户取消
     */
    public void onCoverPicked(android.net.Uri uri) {
        if (uri == null) {
            return;
        }
        byte[] bytes = MusicTagCoverPicker.readBytes(getContext(), uri);
        if (bytes == null || bytes.length == 0) {
            setStatus(R.string.music_tag_status_cover_failed);
            return;
        }
        pendingCover = bytes;
        showCover(bytes);
        setStatus(R.string.music_tag_status_cover_picked);
    }

    /**
     * 「保存」：把三个输入框与封面写回文件。
     *
     * <p><b>写盘在后台线程</b>（IO），结果回主线程刷状态行。
     * **保存期间那枚按钮禁用**——防连点写两遍。
     */
    void save() {
        if (saving) {
            return;
        }
        if (file == null || !file.isFile()) {
            setStatus(R.string.music_tag_status_no_file);
            return;
        }
        setSaving(true);
        setStatus(R.string.music_tag_status_saving);
        final Id3Tag tag = new Id3Tag(textOf(titleField), textOf(artistField),
                textOf(albumField), pendingCover);
        startWrite(tag);
    }

    /**
     * 后台线程写盘 + 回主线程。
     *
     * <p><b>版本只写 v2.3 / v2.4</b>：{@link Id3Writer#write} 只认这两档，
     * 其余一律失败（因此「不支持该格式」这句人话有真实的落点）。
     */
    private void startWrite(final Id3Tag tag) {
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = Id3Writer.write(file, tag, Id3Frames.V24);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        finishWrite(ok);
                    }
                });
            }
        }, "music-tag-write");
        worker.setDaemon(true);
        worker.start();
    }

    /** 写盘收口：解禁按钮 + 给一句人话。 */
    private void finishWrite(boolean ok) {
        setSaving(false);
        if (ok) {
            //
            // 改标签写的是文件里的 ID3 帧（实测已真的写进去了：拉文件回来
            // TIT2 帧确实是新标题），而曲库读的是 MediaStore——两者中间缺少
            // 这一次通知，MediaStore 里的旧行不会自己变。
            // 于是页面说完「保存好了。回到曲库就能看到新的名字」，
            // 回到曲库看到的仍是旧名字（实测 G02_tagedit_saved.png 与
            // 返回后的曲库页对照）——提示与事实相反，属最重的那一类。
            notifyMediaStore();
            setStatus(R.string.music_tag_status_saved);
            return;
        }
        setStatus(R.string.music_tag_status_failed);
    }

    /**
     * 通知系统重扫刚写完的文件。
     *
     * <p>只扫这一个文件（不是整卡重扫）：改标签只改了一个文件的元数据。
     * 回调不用（后续刷新由曲库页自己重新扫描接管）。
     */
    private void notifyMediaStore() {
        if (file == null) {
            return;
        }
        MediaScannerConnection.scanFile(getContext().getApplicationContext(),
                new String[]{file.getAbsolutePath()}, null,
                new MediaScannerConnection.OnScanCompletedListener() {
                    @Override
                    public void onScanCompleted(String path, android.net.Uri uri) {
                        if (host != null) {
                            host.onTagScanned();
                        }
                    }
                });
    }

    /** 保存中禁用那枚按钮。 */
    private void setSaving(boolean busy) {
        saving = busy;
        saveButton.setEnabled(!busy);
        saveButton.setAlpha(busy ? 0.4f : 1f);
    }

    /** 文件读不到时：禁掉全部输入与按钮（不让用户对着一个不存在的文件填）。 */
    private void setFieldsEnabled(boolean enabled) {
        titleField.setEnabled(enabled);
        artistField.setEnabled(enabled);
        albumField.setEnabled(enabled);
        coverButton.setEnabled(enabled);
        saveButton.setEnabled(enabled);
    }

    /** 一个输入框的文本（去首尾空白）。 */
    private static String textOf(EditText field) {
        return field == null || field.getText() == null ? "" : field.getText().toString().trim();
    }

    /** 状态行写一句人话。 */
    private void setStatus(int resId) {
        if (statusLine != null) {
            statusLine.setText(resId);
        }
    }

    // ---------------- 配色 ----------------

    /** 日夜档变了：重刷整页。 */
    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyPalette();
    }

    /** 按当前档刷一遍（全部走 {@code sg_*} 双档令牌）。 */
    private void applyPalette() {
        int mode = PageNightMode.mode();
        night = mode == 1;
        PageGlassSurface.apply(this, getChildCount() > 0 ? getChildAt(0) : null, night);
        tint(findViewById(R.id.tv_music_tag_title), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        tint(fileLabel, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        tint(findViewById(R.id.tv_music_tag_label_title), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tint(findViewById(R.id.tv_music_tag_label_artist), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tint(findViewById(R.id.tv_music_tag_label_album), SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tint(statusLine, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        tintActionChip(coverButton, mode);
        tintActionChip(saveButton, mode);
        tintField(titleField, mode);
        tintField(artistField, mode);
        tintField(albumField, mode);
        coverView.setBackgroundResource(night
                ? R.drawable.bg_music_library_chip_night : R.drawable.bg_music_library_chip_day);
        MusicGlassInk.adapt(this, night);
    }

    private void tintActionChip(View view, int mode) {
        if (view != null) {
            view.setBackgroundResource(night
                    ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day);
            int pad = (int) (16f * getResources().getDisplayMetrics().density + 0.5f);
            view.setPadding(pad, 0, pad, 0);
        }
        tint(view, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
    }

    /** 给一个视图按档取文字色。 */
    private void tint(View view, int role, int mode) {
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(
                    SoftGlassScheme.color(getResources(), role, mode));
        }
    }

    /**
     * 输入框的字色 / hint 色 / 底（按档）。
     *
     * <p><b>底用既有那一族</b>（{@code bg_music_sources_input_day/_night}）——
     * 那是 §7「近透明表面」的正规做法（近透明 + 1dp 发丝边 + 极弱顶高光），
     * 不新增任何色值或 drawable。
     */
    private void tintField(EditText field, int mode) {
        if (field == null) {
            return;
        }
        field.setBackgroundResource(night
                ? R.drawable.bg_music_sources_input_night
                : R.drawable.bg_music_sources_input_day);
        field.setTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        field.setHintTextColor(SoftGlassScheme.color(getResources(),
                SoftGlassScheme.ROLE_TEXT_MUTED, mode));
    }

    // ---------------- 方向键 ----------------

    /**
     * BACK 收页（回曲库页）。
     *
     * <p>其余方向键由焦点树与各控件自己的链决定。
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (host != null) {
                host.onClosed();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** 页面卸载：摘掉日夜档监听。 */
    @Override
    protected void onDetachedFromWindow() {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
        super.onDetachedFromWindow();
    }

    /** 进页面时把焦点交给标题栏（第一站）。 */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        titleField.post(new Runnable() {
            @Override
            public void run() {
                // 本页由触摸点开，系统在 touch mode；EditText 默认不带 touchFocus，
                // 普通 requestFocus() 会返回 false，焦点落空、方向键出不去。
                titleField.requestFocusFromTouch();
            }
        });
    }

    /**
     * 三个输入框的 {@code inputType}（**全部是普通文本**）。
     *
     * <p>标题 / 艺术家 / 专辑都是自由文本，{@code text} 即可；
     * **不提供**「字符盘」「九宫格」任何自造输入控件（§8.14.6）。
     *
     * @return 输入类型常量
     */
    public static int fieldInputType() {
        return InputType.TYPE_CLASS_TEXT;
    }
}
