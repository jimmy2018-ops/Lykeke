package com.lykeke.launcher.music.source;

/**
 *
 * <p>把「取一段 JSON」抽成一个方法的接口，是为了让 {@link SourceSync} 的编排规则
 * （超时怎么报、401 怎么报、取消怎么停、一个来源坏了会不会带垮其余的）能在 JVM 上
 * 用假实现逐条钉死，而不必起一台真的 Navidrome。
 *
 * <p><b>实现只允许有一个</b>：{@code net/HttpJsonFetcher}。生产代码不另写第二条网络路径
 * ——超时 / 体积 / 重定向三道上限只在一处设，改也只改一处。
 *
 * <p>零 {@code android.*}，纯 Java 接口。
 */
public interface JsonFetcher {

    /**
     * GET 一个地址并读回正文。
     *
     * <p>契约：<b>不抛异常</b>。网络层失败（连不上、超时、非 2xx、超出体积上限）
     * 一律用 {@link Reply#error} 表达，由调用方决定怎么显示——把异常抛给编排层，
     * 每加一种失败就得多一个 catch，迟早漏掉一种。
     *
     * @param url     完整地址（已由 {@link SourceUrl} 拼好）
     * @param headers 额外请求头（可为 {@code null} 或空表）
     * @return 结果，永不为 {@code null}
     */
    Reply get(String url, java.util.Map<String, String> headers);

    /** 一次请求的结果。 */
    final class Reply {
        /** 正文；失败时为空串。 */
        public final String body;
        /** HTTP 状态码；网络层失败时为 0。 */
        public final int status;
        /** 失败原因（人话）；成功时为空串。 */
        public final String error;

        /**
         * @param body   正文，{@code null} 视为空串
         * @param status 状态码
         * @param error  失败原因，{@code null} 视为成功
         */
        public Reply(String body, int status, String error) {
            this.body = body == null ? "" : body;
            this.status = status;
            this.error = error == null ? "" : error;
        }

        /** 造一个成功结果。 */
        public static Reply ok(String body) {
            return new Reply(body, 200, "");
        }

        /** 造一个失败结果（网络层失败，无状态码）。 */
        public static Reply fail(String error) {
            return new Reply("", 0, error);
        }

        /** 造一个 HTTP 错误结果。 */
        public static Reply httpError(int status, String error) {
            return new Reply("", status, error);
        }

        /** 是否成功。 */
        public boolean ok() {
            return error.isEmpty() && status >= 200 && status < 300;
        }
    }
}
