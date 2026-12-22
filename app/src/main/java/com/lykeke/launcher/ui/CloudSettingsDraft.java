package com.lykeke.launcher.ui;

import com.lykeke.launcher.cloud.CloudConfig;
import com.lykeke.launcher.cloud.WebDavAuth;
import com.lykeke.launcher.cloud.WebDavPath;

/**
 * 云盘设置页的编辑草稿与校验（纯 Java，零 {@code android.*}，可在 JVM 单测里直验）。
 *
 * <p>照 {@link Camera360SettingsDraft} / {@link HudSettingsDraft} 的范式：把「填了什么、
 * 够不够格保存、地址该规范成什么样」这些判定从 View 里搬出来，页面类只做绑事件 + 刷界面。
 *
 * <p><b>为什么要有草稿</b>：用户每敲一个字就写一次闪存？老车机熄火即断电，写入次数越少越好；
 * 而且中途放弃要能原样丢弃。草稿让整页只在按「保存」时落盘一次。
 *
 * <p><b>协议怎么表达</b>：页面给的是「http / https 二选一」两个按钮，而
 * {@link WebDavAuth#normalizeBaseUrl} 要的是完整 scheme。本类只负责把用户在地址框里敲的
 * 内容（带也可能不带 scheme）与按钮选择拼成一份完整地址——<b>拼与校验都交给
 * {@link WebDavAuth}</b>，这里不重写一遍 URL 规则（重写必然漏掉一处 scheme 检查）。
 *
 * <p><b>密码不在这里</b>：本类不持有、也不接收任何明文密码。明文只在页面
 * {@code save()} 的作用域里以局部 {@code char[]} 存在一遍，用完立即清零。
 */
public final class CloudSettingsDraft {

    /** 地址当前处于哪一档，直接决定状态行给哪一句人话。 */
    public enum UrlState {
        /** 地址为空：还没填。 */
        EMPTY,
        /** 地址合法，{@link #normalizedUrl()} 可用。 */
        OK,
        /** 地址非法（非 http(s) / 没有主机 / 明文未放行）。 */
        INVALID
    }

    /** 默认起始目录：服务器根。 */
    public static final String DEFAULT_ROOT = "/";

    private String address = "";
    private String userName = "";
    private String rootPath = DEFAULT_ROOT;
    private boolean allowPlainHttp;

    /**
     * 按已落盘配置建草稿。
     *
     * @param config 已落盘配置；null 视为未配置（https + 根目录）
     */
    public static CloudSettingsDraft from(CloudConfig config) {
        CloudSettingsDraft draft = new CloudSettingsDraft();
        if (config == null) {
            return draft;
        }
        draft.address = config.baseUrl == null ? "" : config.baseUrl;
        draft.userName = config.userName == null ? "" : config.userName;
        draft.rootPath = WebDavPath.normalize(config.rootPath);
        // 地址里已经带着 http:// 时协议按钮要落在 http 上，否则一进页面「保存」就判非法
        draft.allowPlainHttp = config.allowPlainHttp || startsWith(draft.address, "http://");
        return draft;
    }

    // ---------------- 读 ----------------

    /** 地址框原文（未规范化）。 */
    public String address() {
        return address;
    }

    public String userName() {
        return userName;
    }

    /** 起始目录（已规范化，恒以 {@code /} 开头）。 */
    public String rootPath() {
        return rootPath;
    }

    /** 是否选了明文 http。 */
    public boolean allowPlainHttp() {
        return allowPlainHttp;
    }

    // ---------------- 改 ----------------

    /** 换地址原文；null 当空串。 */
    public void setAddress(String raw) {
        address = raw == null ? "" : raw.trim();
    }

    /** 换用户名；null 当空串。空白用户名按匿名处理（服务端不接受带空白的 Basic 用户名）。 */
    public void setUserName(String raw) {
        userName = raw == null ? "" : raw.trim();
    }

    /**
     * 换起始目录：交给 {@link WebDavPath#normalize} 规范化（消 {@code .} / {@code ..}、
     * 补前导 {@code /}、去尾斜杠）。
     *
     * <p>不在这里报错：用户还在敲，下一格可能就对了；真正判定在保存那一次。
     */
    public void setRootPath(String raw) {
        rootPath = WebDavPath.normalize(raw);
    }

    /** 选协议：{@code true} = 允许明文 http。 */
    public void setAllowPlainHttp(boolean allow) {
        allowPlainHttp = allow;
    }

    // ---------------- 判定 ----------------

    /**
     * 把地址框原文补上协议后交给 {@link WebDavAuth} 校验。
     *
     * <p><b>为什么要补前缀</b>：车机上敲 {@code nas.local:5006/dav} 是常态，逼用户先打
     * {@code https://} 只是多一次虚拟键盘往返。补的是用户<b>已经选好</b>的那个协议，
     * 不是「猜一个能过的协议」——选 http 就必须真的放行明文，否则照样判非法。
     *
     * @return 规范化后的基地址；不合法返回 null
     */
    public String normalizedUrl() {
        return WebDavAuth.normalizeBaseUrl(withScheme(), allowPlainHttp);
    }

    /** 地址当前处于哪一档。 */
    public UrlState urlState() {
        if (address.isEmpty()) {
            return UrlState.EMPTY;
        }
        return normalizedUrl() == null ? UrlState.INVALID : UrlState.OK;
    }

    /** 草稿是否可以保存：地址非空且能规范化成合法基地址。 */
    public boolean canSave() {
        return urlState() == UrlState.OK;
    }

    /**
     * 地址里写死了 {@code http://}、但协议按钮选的是 https。
     *
     * <p>这是「地址格式不对」里最常见的一种，分开成一句更具体的话告诉用户该改哪边；
     * 判定本身仍由 {@link WebDavAuth} 做，本方法只用于挑状态行文案。
     */
    public boolean schemeMismatch() {
        return !allowPlainHttp && startsWith(address, "http://");
    }

    /** 地址框原文补上协议之后的形态（只补前缀，不做其它改写）。 */
    private String withScheme() {
        if (address.isEmpty()) {
            return "";
        }
        if (hasScheme()) {
            // 已经带着 scheme 的原样交出去：合法的是 http(s)，不合法的让 WebDavAuth 拒掉。
            // **不能**在这里补前缀——`ftp://nas.local/dav` 补成 `https://ftp://nas.local/dav`
            // 之后，主机段会变成 `ftp:`，宽松的主机校验会把它当成一个可连的主机放过去。
            return address;
        }
        return (allowPlainHttp ? "http://" : "https://") + address;
    }

    /** 地址里是否已经写了 scheme（形如 {@code xxx://}）。 */
    private boolean hasScheme() {
        int cut = address.indexOf("://");
        if (cut <= 0) {
            return false;
        }
        for (int i = 0; i < cut; i++) {
            char c = address.charAt(i);
            boolean legal = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.';
            if (!legal) {
                return false;
            }
        }
        return true;
    }

    private static boolean startsWith(String text, String prefix) {
        return text != null && text.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
