package com.lykeke.launcher.domain;

import com.lykeke.launcher.update.UpdateChecker;

/**
 * 项目对外地址（domain 层，纯 Java）：车主往哪提问题，全工程只在这一处拼。
 *
 * <p><b>为什么不把地址写进 strings.xml</b>：仓库地址由构建期从
 * {@code -PgithubOwner} / {@code gradle.properties} 注入 {@code BuildConfig}，
 * {@link UpdateChecker#GITHUB_OWNER} 是它在这一层唯一的一次读取。再抄一份到文案资源，
 * 发布时要改两处，漏一处就会把车主导到一个不存在的页面。所以文案里只留一个
 * {@code %1$s} 占位，由本类填进去。
 *
 * <p><b>未配置时的诚实表达</b>：构建里没传 {@code githubOwner}（默认占位）时，
 * 这里返回一句「尚未配置」而不是拼一个形如 {@code https://github.com/user/...} 的假地址——
 * 车主点了打不开，还会以为是自己网络的问题。
 *
 * <p><b>只拼字符串，不联网</b>：本类没有任何网络调用，也不打开浏览器。地址交给界面显示，
 * 让车主自己在手机或电脑上敲——车机上不发起任何外连。
 */
public final class CommunityLinks {

    /** 构建期没配置仓库时给车主看的话，替代一整个假地址。 */
    static final String NOT_CONFIGURED = "（本项目尚未配置公开仓库地址）";

    private CommunityLinks() {
    }

    /**
     * 本项目的 GitHub 仓库主页。
     *
     * @return 形如 {@code https://github.com/<owner>/<repo>}；未配置时返回
     *         {@link #NOT_CONFIGURED} 这句话，<b>不拼假地址</b>
     */
    public static String repositoryUrl() {
        if (!UpdateChecker.endpointConfigured()) {
            return NOT_CONFIGURED;
        }
        return "https://github.com/" + UpdateChecker.GITHUB_OWNER
                + "/" + UpdateChecker.GITHUB_REPO;
    }

    /**
     * 提问题的页面（issue 列表，车主在这里点「New issue」）。
     *
     * <p>给列表页而不是 {@code /issues/new}：列表页上已有别人提过的问题，车主可能一眼就
     * 找到同样的现象，省得重复提一条。
     *
     * @return 形如 {@code https://github.com/<owner>/<repo>/issues}；未配置时同上
     */
    public static String issuesUrl() {
        if (!UpdateChecker.endpointConfigured()) {
            return NOT_CONFIGURED;
        }
        return repositoryUrl() + "/issues";
    }
}
