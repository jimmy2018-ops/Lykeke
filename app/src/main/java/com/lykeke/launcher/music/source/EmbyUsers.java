package com.lykeke.launcher.music.source;

/**
 *
 * <p><b>为什么必须单独取一次</b>：{@code /emby/Items} 的响应里<b>没有</b> {@code UserId}。
 * 官方 OpenAPI（{@code https://swagger.emby.media/openapi.json}）里 {@code BaseItemDto}
 * 共 138 个属性，与用户相关的只有 {@code UserData}；而 {@code UserData} 的类型
 * {@code UserItemDataDto} 的字段是 {@code Rating / PlayedPercentage / … / ItemId}，
 * 也<b>没有</b>用户 id。所以用户 id 只能另外取。
 *
 * <p><b>取哪条接口</b>（同一份 OpenAPI 的 {@code paths}）：
 * <ul>
 *   <li>{@code /Users}：summary「Gets a list of users」，description
 *       「Requires authentication as user」，200 返回 {@code array<UserDto>}；</li>
 *   <li>{@code /Users/Public}：summary「Gets a list of publicly visible users for display
 *       on a login screen.」，description「No authentication required」，同形返回；</li>
 *   <li>{@code /Users/{Id}}：要已知 id，不能用来自举；</li>
 *   <li>{@code /Users/Me}：<b>不存在</b>——那份 OpenAPI 的 paths 里查不到，
 *       所以本类不调它（查不到的东西不写进代码）。</li>
 * </ul>
 * 因此顺序是 <b>Public → Users</b>：先走免认证那条，失败再走带认证那条。
 *
 * 可见」的用户，多用户服务器上常常摆不全。若名单里有人、却没有本配置的用户名，
 * {@link SourceUrl#embyUserId} 会拒绝猜（多候选时不拿第一个人顶替），本类据此再打
 * 带认证的 {@code /Users}——那条返回全部用户。只有「名单里恰好只有一个候选」时
 * 才不再多打一次：单用户服务器是最常见的情形，不该为它多付一次往返。
 *
 * <p><b>只取一次并缓存</b>：用户 id 在一次会话里不会变。每个来源只在第一次同步时发请求，
 * 结果记在 {@link #id()}；失败的那次不记，下次重试。缓存落在本类而不是
 * {@code EmbyCatalog}——解析器要保持纯函数、不持有状态。
 *
 * <p><b>线程</b>：同步过程只在一个后台线程里跑，{@code volatile} 够用；
 * 界面只读 {@link #id()}。
 */
public final class EmbyUsers {

    /** 取不到用户时的兜底文案（与 {@link SourcePlayable} 的提示同一句口径）。 */
    static final String NO_USER_ID = "取不到 Emby 用户 id，请核对用户名后重新同步曲库";

    private final SourceConfig config;
    private final JsonFetcher fetcher;

    /** 已取到的用户 id；没取到为 {@code null}。 */
    private volatile String cached;

    /** 最近一次取用户失败的原因（人话）；成功时为空串。 */
    private volatile String lastError = "";

    /**
     * 最近一次成功取到的用户名单是不是来自 {@code /Users/Public}。
     *
     * <p>诊断用：Public 只列「登录界面可见」的用户，若最终是从它里面按名匹配到的，
     * 说明这份配置的用户恰好是公开可见的；若走了 {@code /Users}，说明需要认证那条
     * 才认得本配置的用户。两种都是正常路径，但排查「播不了」时要能区分。
     */
    private volatile boolean fromPublic;

    /** 本对象累计发出的请求数（供诊断与单测断言「只取一次」）。 */
    private volatile int requests;

    /**
     * @param config  来源配置（用它的地址、端口、用户名与认证头）
     * @param fetcher 网络出口；不可为 {@code null}
     */
    public EmbyUsers(SourceConfig config, JsonFetcher fetcher) {
        if (fetcher == null) {
            throw new IllegalArgumentException("fetcher 不能为 null");
        }
        this.config = config;
        this.fetcher = fetcher;
    }

    /** 已缓存的用户 id；还没取到返回 {@code null}。 */
    public String id() {
        return cached;
    }

    /** 是否已经取到。 */
    public boolean resolved() {
        return cached != null && !cached.isEmpty();
    }

    /** 最近一次成功的用户名单是否来自 {@code /Users/Public}（诊断用）。 */
    public boolean fromPublicList() {
        return fromPublic;
    }

    /** 累计请求数。 */
    public int requests() {
        return requests;
    }

    /**
     * 最近一次取用户失败的原因。
     *
     * @return 一句话；没失败过返回空串
     */
    public String lastError() {
        return lastError;
    }

    /**
     * 取用户 id（已取到则直接返回缓存，不发请求）。
     *
     * {@code /Users/Public} 只列「登录界面可见」的用户，多用户服务器上常常摆不全。
     * 若本机这份配置的用户不在那张名单里，{@link SourceUrl#embyUserId} 会按名字匹配失败、
     * 且候选不唯一——此时<b>不能</b>拿名单里的第一个人顶替：{@code UserId} 是服务端做
     * 权限判定与播放归属的身份，用别人的 id 去请求，轻则播到别人的权限范围，
     * 重则把播放记录记到别人头上。所以退回带认证的 {@code /Users}（返回全部用户）再匹配一次。
     *
     * @return 用户 id；取不到返回空串
     */
    public String resolve() {
        if (resolved()) {
            return cached;
        }
        lastError = "";
        String id = tryPath(true);
        if (!id.isEmpty()) {
            fromPublic = true;
            cached = id;
            return id;
        }
        // Public 那条的失败原因先留着：Users 也失败时，报的是两条里更有信息量的那条。
        String publicError = lastError;
        String authenticated = tryPath(false);
        if (!authenticated.isEmpty()) {
            fromPublic = false;
            cached = authenticated;
            lastError = "";
            return authenticated;
        }
        lastError = publicError.isEmpty() ? lastError : publicError + "；" + lastError;
        if (lastError.isEmpty()) {
            lastError = "带认证的用户列表也取不到";
        }
        return "";
    }

    /**
     * 打一条路径；取不到时把原因记进 {@link #lastError}。
     *
     * <p>「拿到名单但挑不出人」与「名单都没拿到」是两件事，文案必须分开：
     * 前者是<b>用户名填错或这个账号不在该服务器的可见名单里</b>，用户改配置就能解决；
     * 后者要查地址与口令。混成一句，用户会去改口令却怎么都不对。
     */
    private String tryPath(boolean publicOnly) {
        String url = SourceUrl.embyUsers(config, publicOnly);
        if (url.isEmpty()) {
            lastError = "地址没填完";
            return "";
        }
        requests++;
        JsonFetcher.Reply reply = fetcher.get(url, SourceUrl.embyHeaders(config));
        if (!reply.ok()) {
            lastError = reply.error;
            return "";
        }
        String id = SourceUrl.embyUserId(reply.body, config.user());
        if (id.isEmpty()) {
            lastError = SourceUrl.hasUsers(reply.body)
                    ? "服务器上有多个用户，但都对不上配置里的用户名「" + config.user() + "」"
                    : "服务器没返回用户列表";
        }
        return id;
    }
}
