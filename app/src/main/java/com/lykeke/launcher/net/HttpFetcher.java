package com.lykeke.launcher.net;

import com.lykeke.launcher.music.source.JsonFetcher;

import java.util.Map;

/**
 * {@link JsonFetcher} 的唯一生产实现：把请求交给 {@link HttpJsonFetcher}。
 *
 * <p><b>为什么还要这一层壳</b>：三道上限（8 s / 2 MB / 3 次重定向）写死在
 * {@link HttpJsonFetcher} 里，而 {@code music/source} 包只认 {@link JsonFetcher} 这个接口——
 * 接口让编排层能在 JVM 上用假实现单测，壳让「接口 → 真实网络」这一步只有一处接线，
 * 且那处接线落在 {@code net} 包（分层纪律：业务层不 new 数据层实现，由工厂给）。
 *
 * <p>无状态、可复用；每次 {@link #get} 都是一次独立请求。
 */
public final class HttpFetcher implements JsonFetcher {

    @Override
    public Reply get(String url, Map<String, String> headers) {
        HttpJsonFetcher.Result result = HttpJsonFetcher.get(url, headers);
        return new Reply(result.body, result.status, result.error);
    }
}
