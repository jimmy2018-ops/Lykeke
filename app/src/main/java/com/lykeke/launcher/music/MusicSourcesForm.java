package com.lykeke.launcher.music;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnFocusChangeListener;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.SourceConfig;
import com.lykeke.launcher.music.source.SourceKind;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.List;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code MusicSourcesPageView} 要管「已添加列表 + 四态 +
 * 焦点链 + 同步状态」，表单只是其中一块；两者混在一起页面会撞 500 行纯代码门槛
 * （{@code check_thresholds.py}）。
 *
 * <p><b>输入方式（本轮最要紧的一条）</b>：地址 / 端口 / 用户名 / 密码四栏全是
 * {@link EditText}，<b>点了弹系统输入法</b>；密码用 {@code inputType=textPassword}。
 * 「我们车机是触摸屏，没有按钮，只有方控，输入东西调用输入法触摸啊」。
 * 方控只管移动焦点与确认，打字一律交给系统输入法。
 *
 * <p><b>两排片（类型三选一 + 认证方式二选一）</b>：两排用的是<b>同一套造法</b>
 * （{@link #buildChips}）：点一下选中、<b>焦点落到哪一片就选中哪一片</b>、
 * 左右键在片间走。<b>不为认证方式另造控件</b>——另造一套就会出现两种片、
 * 两种焦点口径，而用户分不出为什么同样是「一片」却行为不同。
 *
 * <p><b>零新增色值</b>：全部走 {@code sg_*} 双档令牌与既有的 {@code input} drawable。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicSourcesForm {

    /** 片高（dp）：车规可聚焦控件 ≥48dp（界面规范 §5）。 */
    private static final int CHIP_HEIGHT_DP = 48;

    /** 片与片之间的间距（dp）：8dp 基准档（§3）。 */
    private static final int CHIP_GAP_DP = 8;

    /** 片的字号（sp）：正文档（§2）。 */
    private static final float CHIP_SP = 16f;

    /** 类型三选一（{@link SourceKind#all()} 的顺序）。 */
    private final TextView[] kindChips;

    /** 认证方式二选一（{@link SourceConfig.AuthMode} 的顺序：令牌 → 明文 hex）。 */
    private final TextView[] authChips;

    /** 当前选中的类型下标。 */
    private int kindIndex;

    /** 当前选中的认证方式下标。 */
    private int authIndex;

    private final EditText nameField;
    private final EditText addressField;
    private final EditText portField;
    private final EditText userField;
    private final EditText passwordField;
    private final LinearLayout kindRow;
    private final LinearLayout authRow;

    /** 宿主上下文（造片与取尺寸用）。 */
    private final Context context;

    /** 正在编辑的那一条（null = 新增）。 */
    private SourceConfig editing;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * @param root 布局根（表单那几栏在里面）
     */
    MusicSourcesForm(View root) {
        context = root.getContext();
        kindRow = root.findViewById(R.id.ll_music_sources_kind);
        authRow = root.findViewById(R.id.ll_music_sources_auth);
        nameField = root.findViewById(R.id.et_music_sources_name);
        addressField = root.findViewById(R.id.et_music_sources_address);
        portField = root.findViewById(R.id.et_music_sources_port);
        userField = root.findViewById(R.id.et_music_sources_user);
        passwordField = root.findViewById(R.id.et_music_sources_password);
        kindChips = buildChips(kindRow, kindLabels(), new ChipPick() {
            @Override
            public void pick(int index) {
                selectKind(index);
            }
        });
        authChips = buildChips(authRow, authLabels(), new ChipPick() {
            @Override
            public void pick(int index) {
                selectAuth(index);
            }
        });
        selectKind(0);
        selectAuth(0);
    }

    // ---------------- 造片（两排共用一套造法） ----------------

    /**
     * 造一整排片并接上「点击 / 获焦都选中」。
     *
     * <p><b>左右键在片间走、焦点落到哪一片就选中哪一片</b>（与曲库页的分类片同一口径：
     * 焦点框与屏幕内容必须对得上）。
     *
     * @param row    横排容器；{@code null} 时返回空表
     * @param labels 每片的文案
     * @param pick   「用户选中了第几片」
     * @return 造出来的片（顺序与 labels 一致）
     */
    private TextView[] buildChips(LinearLayout row, String[] labels, final ChipPick pick) {
        if (row == null) {
            return new TextView[0];
        }
        row.removeAllViews();
        TextView[] chips = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView chip = new TextView(context);
            chip.setText(labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, CHIP_SP);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(CHIP_HEIGHT_DP), 1f);
            if (i > 0) {
                lp.leftMargin = dp(CHIP_GAP_DP);
            }
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick.pick(index);
                }
            });
            chip.setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (hasFocus) {
                        pick.pick(index);
                    }
                }
            });
            chips[i] = chip;
            row.addView(chip);
        }
        linkHorizontally(chips);
        return chips;
    }

    /** 左右键在片与片之间走（显式接，不靠几何搜索）。 */
    private static void linkHorizontally(TextView[] chips) {
        for (int i = 0; i < chips.length; i++) {
            if (i > 0 && chips[i - 1] != null) {
                chips[i].setNextFocusLeftId(chips[i - 1].getId());
            }
            if (i + 1 < chips.length && chips[i + 1] != null) {
                chips[i].setNextFocusRightId(chips[i + 1].getId());
            }
        }
    }

    /** 类型三选一的文案。 */
    private String[] kindLabels() {
        List<SourceKind> kinds = SourceKind.all();
        String[] labels = new String[kinds.size()];
        for (int i = 0; i < kinds.size(); i++) {
            labels[i] = kinds.get(i).label();
        }
        return labels;
    }

    /**
     * 认证方式两片的文案。
     *
     * <p><b>不用 {@link SourceConfig.AuthMode#label()} 那两个短词</b>：
     * 「令牌」太短（读起来像半个词），而「密码」与下面那栏「密码」输入框撞名——
     * 用户会以为第二片是「密码这一栏填什么」。这里写全：「令牌认证」/「明文 hex」。
     */
    private String[] authLabels() {
        return new String[]{
                context.getString(R.string.music_sources_auth_token),
                context.getString(R.string.music_sources_auth_password)};
    }

    // ---------------- 类型三选一 ----------------

    /** 选中第几类（并刷外观）。 */
    void selectKind(int index) {
        if (index < 0 || index >= kindChips.length) {
            return;
        }
        kindIndex = index;
        applyKindLook();
    }

    /** 当前选中的类型。 */
    SourceKind selectedKind() {
        List<SourceKind> kinds = SourceKind.all();
        return kinds.get(Math.max(0, Math.min(kindIndex, kinds.size() - 1)));
    }

    // ---------------- 认证方式二选一 ----------------

    /** 选中第几档认证方式（并刷外观）。 */
    void selectAuth(int index) {
        if (index < 0 || index >= authChips.length) {
            return;
        }
        authIndex = index;
        applyAuthLook();
    }

    /**
     * 当前选中的认证方式。
     *
     * <p>默认是 {@link SourceConfig.AuthMode#TOKEN}（令牌）：协议 1.13.0 起推荐的那一档，
     * 也是绝大多数服务器认的那一档。错误码 41（LDAP 不支持令牌）才需要用户手动切到
     * 「明文 hex」——所以说明那一行把这条成因写给用户看。
     *
     * @return 认证档位；永不为 {@code null}
     */
    SourceConfig.AuthMode selectedAuthMode() {
        SourceConfig.AuthMode[] modes = SourceConfig.AuthMode.values();
        if (modes.length == 0) {
            return SourceConfig.AuthMode.TOKEN;
        }
        return modes[Math.max(0, Math.min(authIndex, modes.length - 1))];
    }

    // ---------------- 灌表单 ----------------

    /**
     * 灌成「新增一台」的初值（表单清空、类型回到第一档、认证方式回到令牌、端口留空按类型默认）。
     */
    void resetForNew() {
        editing = null;
        selectKind(0);
        selectAuth(0);
        setText(nameField, "");
        setText(addressField, "");
        setText(portField, "");
        setText(userField, "");
        setText(passwordField, "");
    }

    /**
     * 灌成「改这一台」（端口按配置原值，用户名 / 密码也回填，认证方式回到它落盘的那一档）。
     *
     * @param config 要编辑的那一条
     */
    void fillForEdit(SourceConfig config) {
        if (config == null) {
            return;
        }
        editing = config;
        List<SourceKind> kinds = SourceKind.all();
        for (int i = 0; i < kinds.size(); i++) {
            if (kinds.get(i) == config.kind()) {
                selectKind(i);
                break;
            }
        }
        selectAuth(authIndexOf(config.authMode()));
        setText(nameField, config.name());
        setText(addressField, config.address());
        setText(portField, config.port() > 0 ? String.valueOf(config.port()) : "");
        setText(userField, config.user());
        setText(passwordField, config.password());
    }

    /** 认证档位 → 片下标（认不出一律回落到令牌那一档）。 */
    private static int authIndexOf(SourceConfig.AuthMode mode) {
        SourceConfig.AuthMode[] modes = SourceConfig.AuthMode.values();
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == mode) {
                return i;
            }
        }
        return 0;
    }

    /** 正在编辑的那一条（null = 新增）。 */
    SourceConfig editing() {
        return editing;
    }

    // ---------------- 读表单 ----------------

    /**
     * 把表单读成一份配置（**不校验**——校验是页面那一层的事，它要给出人话）。
     *
     * <p><b>认证档位也在这里带上</b>：它与用户名 / 密码是一组凭据的两种形态，
     * 少带一档就等于「界面上选了、落盘时又回到令牌」——那正是用户会遇到的
     * 「明明选了明文 hex，还是报 41」。
     *
     * @return 配置；地址为空时 {@code SourceConfig#configured()} 为假
     */
    SourceConfig toConfig() {
        return new SourceConfig(selectedKind(),
                textOf(nameField),
                textOf(addressField),
                portOf(portField),
                textOf(userField),
                textOf(passwordField),
                selectedAuthMode());
    }

    /**
     * 端口那一栏读成整数。
     *
     * <p>读不出数字时返回 {@code 0}——{@code 0} 在 {@link SourceConfig} 里的含义是
     * 「没写，按类型默认」，而「写了但不是数字」由页面单独判并给一句人话。
     *
     * @param field 端口输入框
     * @return 端口；空白或非法时返回 0
     */
    static int portOf(EditText field) {
        String raw = textOf(field);
        if (raw.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 一栏的文本（去首尾空白）。 */
    private static String textOf(EditText field) {
        return field == null || field.getText() == null ? "" : field.getText().toString().trim();
    }

    /** 给一栏设文本（null 视作空串）。 */
    private static void setText(EditText field, String value) {
        if (field != null) {
            field.setText(value == null ? "" : value);
        }
    }

    // ---------------- 配色 ----------------

    /** 按当前档刷一遍（两排片 + 五个输入框的 hint / 字色 / 底）。 */
    void applyLook(boolean isNight) {
        night = isNight;
        applyKindLook();
        applyAuthLook();
        int inputBg = isNight ? R.drawable.bg_music_sources_input_night
                : R.drawable.bg_music_sources_input_day;
        tintField(nameField, inputBg);
        tintField(addressField, inputBg);
        tintField(portField, inputBg);
        tintField(userField, inputBg);
        tintField(passwordField, inputBg);
    }

    /** 三枚类型片的底与字色（选中片用强调底，与曲库页的分类片同一张脸）。 */
    private void applyKindLook() {
        applyChipsLook(kindChips, kindIndex);
    }

    /** 两枚认证方式片的底与字色（与类型片同一张脸）。 */
    private void applyAuthLook() {
        applyChipsLook(authChips, authIndex);
    }

    /**
     * 一排片的底与字色。
     *
     * <p><b>选中片用「强调底 + 焦点框」那一张</b>（选择器）：因为「焦点落到哪一片就选中哪一片」，
     * 选中片永远同时是焦点所在的那一片——若选中底不带焦点框，这一排片就<b>永远没有
     * 可见的焦点框</b>（§6.1 的硬指标：焦点框必须始终看得见）。
     *
     * <p><b>但焦点环只画在「获焦的那一片」上</b>（选择器的 state_focused 分支）：
     * 若把环直接画进「选中底」里，两排片会**同时**带着焦点环，
     * 画面上出现三个「像焦点的地方」，用户分不出焦点到底在哪一格。
     *
     * @param chips    一排片
     * @param selected 选中下标
     */
    private void applyChipsLook(TextView[] chips, int selected) {
        int mode = night ? 1 : 0;
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) {
                continue;
            }
            boolean on = i == selected;
            chip.setBackgroundResource(on
                    ? (night ? R.drawable.bg_music_sources_selected_night
                            : R.drawable.bg_music_sources_selected_day)
                    : (night ? R.drawable.bg_music_library_row_night
                            : R.drawable.bg_music_library_row_day));
            chip.setTextColor(SoftGlassScheme.color(chip.getResources(),
                    on ? SoftGlassScheme.ROLE_TEXT_PRIMARY : SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /**
     * 一个输入框的字色、hint 色与底。
     *
     * <p><b>底按档换</b>：日间是近透明白 + 1dp 发丝边，夜间是近透明黑 + 1dp 发丝边
     * （与曲库页的行底同一族，§7「近透明表面」）。
     *
     * @param field   输入框
     * @param inputBg 底 drawable
     */
    private static void tintField(EditText field, int inputBg) {
        if (field == null) {
            return;
        }
        int mode = nightOf(field);
        field.setBackgroundResource(inputBg);
        field.setTextColor(SoftGlassScheme.color(field.getResources(),
                SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
        field.setHintTextColor(SoftGlassScheme.color(field.getResources(),
                SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
    }

    /** 输入框按当前档取色（夜间档 = 1，其余 = 0）。 */
    private static int nightOf(View view) {
        return com.lykeke.launcher.ui.PageNightMode.mode() == 1 ? 1 : 0;
    }

    // ---------------- 焦点链 ----------------

    /** 类型三选一里的第一枚（横向链的起点）。 */
    View firstKindChip() {
        return kindChips.length == 0 ? null : kindChips[0];
    }

    /** 类型三选一里的第三枚（横向链的尾）。 */
    View lastKindChip() {
        return kindChips.length == 0 ? null : kindChips[kindChips.length - 1];
    }

    /** 认证方式两片里的第一枚。 */
    View firstAuthChip() {
        return authChips.length == 0 ? null : authChips[0];
    }

    /** 认证方式两片里的第二枚（横向链的尾）。 */
    View lastAuthChip() {
        return authChips.length == 0 ? null : authChips[authChips.length - 1];
    }

    /** 名称栏（表单的第一个输入框；焦点链的下一站）。 */
    View nameView() {
        return nameField;
    }

    /** 端口栏。 */
    View portView() {
        return portField;
    }

    /** 用户名栏。 */
    View userView() {
        return userField;
    }

    /** 密码栏。 */
    View passwordView() {
        return passwordField;
    }

    /** 地址栏。 */
    View addressView() {
        return addressField;
    }

    /** dp → px。 */
    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 「用户选中了第几片」的回调。 */
    private interface ChipPick {
        /**
         * @param index 片下标
         */
        void pick(int index);
    }
}
